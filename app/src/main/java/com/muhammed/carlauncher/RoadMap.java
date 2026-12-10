package com.muhammed.carlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.util.JsonReader;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Our own map. The roads come from OpenStreetMap (Overpass API) and are saved on the unit in small squares
 * ("tiles", about 5 km each), so a download is small, can fail and resume without losing anything, and the
 * app keeps only the few squares on screen in memory (the unit has 1 GB of RAM).
 * Long-press the map to drop a pin; a saved place keeps the squares around it on the unit for good.
 */
class RoadMap extends View {

    interface Done {
        void onDone(String message);
    }

    interface Listener {
        void onPin(double lat, double lon);

        void onPlace(int index);
    }

    /** Size of one square, in degrees (about 5.5 km). */
    private static final double TILE = 0.05;
    /** Squares around the car that are kept on the unit while it drives, and around a saved place. */
    private static final double RING = 0.06, AREA = 0.05;
    /** South, west, north, east: the Ajman - Sharjah - Dubai coast. */
    private static final double[] CORRIDOR = {25.15, 55.15, 25.45, 55.60};
    private static final int COAST = 4, STREET = 3, MAX_TILES = 40;
    /** A queue key with this bit is a 0.5 degree block of main roads, not a 0.05 degree square of everything. */
    private static final long BLOCK = 1L << 62;
    private static final double BLOCK_SIZE = 0.5;
    /** The whole country: south, west, north, east. */
    private static final double[] UAE = {22.6, 51.5, 26.1, 56.4};
    /** Where the streets, names and shops are also saved: Abu Dhabi, Al Ain, Ras Al Khaimah, Fujairah, Umm Al Quwain, Khor Fakkan. */
    private static final double[][] CITY_CENTRES = {{24.4539, 54.3773}, {24.2075, 55.7447}, {25.7895, 55.9432},
            {25.1288, 56.3265}, {25.5647, 55.5552}, {25.3393, 56.3569}};
    private static final int[] ORDER = {COAST, STREET, 2, 1, 0};
    private static final String[] SERVERS = {
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"};
    private static final double[][] CITY_POS = {{25.2048, 55.2708}, {25.3463, 55.4209}, {25.4052, 55.5136}};
    private static final String[][] CITIES = {
            {"دبي", "25.2048", "55.2708"}, {"الشارقة", "25.3463", "55.4209"}, {"عجمان", "25.4052", "55.5136"}};

    private static class Way {
        int type; // 0 motorway/trunk, 1 primary, 2 secondary/tertiary, 3 street, 4 coast
        int speed; // km/h limit, 0 = not in the map
        float[] pts; // x,y pairs (longitude, mercator latitude)
        float x0, x1, y0, y1; // bounding box
        String name = "";
        int oneway;
    }

    private static class Tile {
        final Way[][] by = new Way[5][];
        boolean full;

        Tile() {
            for (int i = 0; i < 5; i++) by[i] = new Way[0];
        }
    }

    private static int tx(double lon) {
        return (int) Math.floor(lon / TILE);
    }

    private static int ty(double lat) {
        return (int) Math.floor(lat / TILE);
    }

    private static long key(int ix, int iy) {
        return ((long) ix << 32) | (iy & 0xffffffffL);
    }

    private final File dir;
    /** Squares that have a file (main roads only or everything), squares that have everything, and finished blocks. */
    private final Set<Long> have = Collections.synchronizedSet(new HashSet<Long>());
    private final Set<Long> haveFull = Collections.synchronizedSet(new HashSet<Long>());
    private final Set<Long> haveBlocks = Collections.synchronizedSet(new HashSet<Long>());
    private Router.Route route;
    private final LinkedHashMap<Long, Tile> cache = new LinkedHashMap<Long, Tile>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Tile> e) {
            return size() > MAX_TILES;
        }
    };
    private final Set<Long> loading = new HashSet<Long>();
    private final ExecutorService loader = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable r) {
            Thread t = new Thread(new Runnable() {
                public void run() {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                    r.run();
                }
            });
            t.setDaemon(true);
            return t;
        }
    });
    private final LinkedHashSet<Long> queue = new LinkedHashSet<Long>();
    private volatile boolean busy;
    private int dlDone, dlTotal;
    private Done doneCb;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final ScaleGestureDetector pinch;
    private final GestureDetector gestures;
    private final List<Tile> shown = new ArrayList<Tile>();
    private float density = 1;

    private double centerLat = 25.4052, centerLon = 55.5136, zoom = 15;
    private double meLat = 25.4052, meLon = 55.5136;
    private float bearing = 0;
    private boolean haveDest = false, havePin = false;
    private double destLat, destLon, pinLat, pinLon;
    private boolean dark = true;
    private float lastX, lastY;
    private long touchedAt = 0;
    private Listener listener;
    private final List<String> placeNames = new ArrayList<String>();
    private final List<double[]> places = new ArrayList<double[]>();

    RoadMap(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        dir = new File(c.getFilesDir(), "tiles2");
        dir.mkdirs();
        new File(c.getFilesDir(), "roads2.bin").delete(); // old one-piece map, replaced by tiles
        new File(c.getFilesDir(), "streets2.bin").delete();
        File old = new File(c.getFilesDir(), "tiles"); // first tile format (no names), replaced
        String[] oldNames = old.list();
        if (oldNames != null) {
            for (String n : oldNames) new File(old, n).delete();
            old.delete();
        }
        String[] names = dir.list();
        if (names != null) {
            java.util.regex.Pattern tilePattern = java.util.regex.Pattern.compile("^t_(-?\\d+)_(-?\\d+)\\.bin$");
            java.util.regex.Pattern blockPattern = java.util.regex.Pattern.compile("^b_(\\d+)_(\\d+)\\.done$");
            for (String n : names) {
                java.util.regex.Matcher m = tilePattern.matcher(n);
                if (m.find()) {
                    long k = key(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
                    have.add(k);
                    if (levelOf(new File(dir, n)) == 1) haveFull.add(k);
                    continue;
                }
                m = blockPattern.matcher(n);
                if (m.find()) haveBlocks.add(blockKey(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))));
            }
        }
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                setZoom(zoom + Math.log(d.getScaleFactor()) / Math.log(2));
                return true;
            }
        });
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public void onLongPress(MotionEvent e) {
                if (pinch.isInProgress() || listener == null) return;
                double[] p = at(e.getX(), e.getY());
                setPin(p[0], p[1]);
                listener.onPin(p[0], p[1]);
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (listener == null) return false;
                for (int i = 0; i < places.size(); i++) {
                    float[] sp = screen(places.get(i)[0], places.get(i)[1]);
                    if (Math.abs(sp[0] - e.getX()) < 28 * density && Math.abs(sp[1] - e.getY()) < 28 * density) {
                        listener.onPlace(i);
                        return true;
                    }
                }
                return false;
            }
        });
    }

    // ---------------------------------------------------------------- position

    void setListener(Listener l) {
        listener = l;
    }

    void setZoom(double z) {
        zoom = Math.max(12, Math.min(18, z));
        postInvalidate();
    }

    void zoomBy(double d) {
        setZoom(zoom + d);
    }

    /** New GPS position. The map follows unless the driver moved it in the last 15 seconds. */
    void setMe(double lat, double lon, float heading, boolean haveHeading) {
        meLat = lat;
        meLon = lon;
        if (haveHeading) bearing = heading;
        if (System.currentTimeMillis() - touchedAt > 15000) {
            centerLat = lat;
            centerLon = lon;
        }
        long now = System.currentTimeMillis();
        if (now - lastMeDraw >= (light ? 900 : 450)) { // a slow head unit cannot redraw thousands of roads every GPS fix
            lastMeDraw = now;
            invalidate();
        }
    }

    private long lastMeDraw = 0;
    /** Set while the car is moving: the map redraws less often so the whole screen stays smooth. */
    static volatile boolean light = false;

    void followMe() {
        touchedAt = 0;
        centerLat = meLat;
        centerLon = meLon;
        invalidate();
    }

    double centerLat() {
        return centerLat;
    }

    double centerLon() {
        return centerLon;
    }

    /** Moves the map to a place and keeps it there for a minute. */
    void jumpTo(double lat, double lon) {
        touchedAt = System.currentTimeMillis() + 45000;
        centerLat = lat;
        centerLon = lon;
        setZoom(15);
    }

    void setDestination(double lat, double lon) {
        haveDest = true;
        destLat = lat;
        destLon = lon;
        jumpTo(lat, lon);
    }

    void setPin(double lat, double lon) {
        havePin = true;
        pinLat = lat;
        pinLon = lon;
        invalidate();
    }

    void clearPin() {
        havePin = false;
        invalidate();
    }

    /** The saved places: names and {lat, lon}. They are drawn on the map and their squares are kept on the unit. */
    void setPlaces(List<String> names, List<double[]> positions) {
        placeNames.clear();
        places.clear();
        placeNames.addAll(names);
        places.addAll(positions);
        invalidate();
    }

    void setDark(boolean d) {
        dark = d;
        invalidate();
    }

    /** Screen position to {latitude, longitude}. */
    private double[] at(float x, float y) {
        double s = MapMath.scale(zoom);
        double lon = centerLon + (x - getWidth() / 2.0) / s;
        double my = MapMath.mercator(centerLat) - (y - getHeight() / 2.0) / s;
        return new double[]{MapMath.latitude(my), lon};
    }

    private float[] screen(double lat, double lon) {
        double s = MapMath.scale(zoom);
        return new float[]{(float) (getWidth() / 2.0 + (lon - centerLon) * s),
                (float) (getHeight() / 2.0 - (MapMath.mercator(lat) - MapMath.mercator(centerLat)) * s)};
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1 && !pinch.isInProgress()) {
            double s = MapMath.scale(zoom);
            centerLon -= (e.getX() - lastX) / s;
            centerLat = MapMath.latitude(MapMath.mercator(centerLat) + (e.getY() - lastY) / s);
            touchedAt = System.currentTimeMillis();
            invalidate();
        }
        int index = e.getActionMasked() == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == 0 ? 1 : 0;
        lastX = e.getX(index);
        lastY = e.getY(index);
        return true;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawColor(dark ? 0xFF171A21 : 0xFFE9EAEC);
        double s = MapMath.scale(zoom);
        double cx = centerLon, cy = MapMath.mercator(centerLat);
        double left = cx - w / 2.0 / s, right = cx + w / 2.0 / s;
        double bottom = cy - h / 2.0 / s, top = cy + h / 2.0 / s;
        boolean full = zoom >= 14;

        shown.clear();
        int n = 0;
        int ya = ty(MapMath.latitude(bottom)), yb = ty(MapMath.latitude(top));
        outer:
        for (int x = tx(left); x <= tx(right); x++) {
            for (int y = ya; y <= yb; y++) {
                if (++n > MAX_TILES - 4) break outer;
                Tile t = tile(key(x, y), full);
                if (t != null) shown.add(t);
            }
        }

        paint.setStyle(Paint.Style.STROKE);
        float k = (float) Math.max(0.6, Math.min(2.2, Math.pow(2, (zoom - 15) / 2))) * density;
        // draw small roads first so the big ones end up on top
        for (int type : ORDER) {
            if (type == STREET && !full) continue;
            paint.setColor(color(type));
            paint.setStrokeWidth(k * (type == 0 ? 8 : type == 1 ? 6 : type == 2 ? 4 : type == COAST ? 3 : 2.5f));
            for (Tile t : shown) {
                for (Way way : t.by[type]) {
                    if (way.x1 < left || way.x0 > right || way.y1 < bottom || way.y0 > top) continue;
                    if ((way.x1 - way.x0) * s < 2 && (way.y1 - way.y0) * s < 2) continue;
                    path.rewind();
                    float px = 0, py = 0;
                    for (int i = 0; i < way.pts.length; i += 2) {
                        float x = (float) ((way.pts[i] - left) * s);
                        float y = (float) ((top - way.pts[i + 1]) * s);
                        if (i == 0) {
                            path.moveTo(x, y);
                        } else if (i == way.pts.length - 2 || Math.abs(x - px) + Math.abs(y - py) > 3) {
                            path.lineTo(x, y);
                        } else {
                            continue;
                        }
                        px = x;
                        py = y;
                    }
                    c.drawPath(path, paint);
                }
            }
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        if (!have.contains(key(tx(centerLon), ty(centerLat)))) {
            paint.setColor(0xFFB0B4BC);
            paint.setTextSize(16 * density);
            c.drawText(busy ? "⬇  عم تنزل خريطة المنطقة..."
                    : "🗺  ما في خريطة لهاي المنطقة بعد", w / 2f, h / 2f - 12 * density, paint);
            paint.setTextSize(13 * density);
            c.drawText(busy ? dlDone + " / " + dlTotal
                    : "شغّل النت وراح تنزل لوحدها", w / 2f, h / 2f + 14 * density, paint);
        }
        paint.setTextSize(20 * density);
        paint.setColor(dark ? 0xFFB9C0CF : 0xFF3A3F4A);
        for (int ci = 0; ci < CITIES.length; ci++) {
            c.drawText(CITIES[ci][0], (float) ((CITY_POS[ci][1] - left) * s),
                    (float) ((top - MapMath.mercator(CITY_POS[ci][0])) * s), paint);
        }

        float meX = (float) ((meLon - left) * s), meY = (float) ((top - MapMath.mercator(meLat)) * s);
        if (haveDest) {
            float dx = (float) ((destLon - left) * s), dy = (float) ((top - MapMath.mercator(destLat)) * s);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0x883E8BFF);
            paint.setStrokeWidth(3 * density);
            c.drawLine(meX, meY, dx, dy, paint); // straight line to the place, not a route
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFE82127);
            c.drawCircle(dx, dy, 9 * density, paint);
        }
        // the route to follow
        Router.Route rt = route;
        if (rt != null) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xDD3E8BFF);
            paint.setStrokeWidth(k * 2.6f);
            path.rewind();
            float px = 0, py = 0;
            int np = rt.pts.length / 2;
            for (int i = 0; i < np; i++) {
                float x = (float) ((rt.pts[2 * i] - left) * s);
                float y = (float) ((top - rt.pts[2 * i + 1]) * s);
                if (i == 0) {
                    path.moveTo(x, y);
                } else if (i == np - 1 || Math.abs(x - px) + Math.abs(y - py) > 3) {
                    path.lineTo(x, y);
                } else {
                    continue;
                }
                px = x;
                py = y;
            }
            c.drawPath(path, paint);
        }
        // saved places
        paint.setTextSize(12 * density);
        for (int i = 0; i < places.size(); i++) {
            float[] p = screen(places.get(i)[0], places.get(i)[1]);
            if (p[0] < -60 || p[1] < -30 || p[0] > w + 60 || p[1] > h + 30) continue;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFB020);
            c.drawCircle(p[0], p[1], 9 * density, paint);
            paint.setColor(0xFF171A21);
            c.drawCircle(p[0], p[1], 3.5f * density, paint);
            paint.setColor(dark ? 0xFFFFE2A8 : 0xFF5A3A00);
            c.drawText(placeNames.get(i), p[0], p[1] - 14 * density, paint);
        }
        // the pin the driver just dropped
        if (havePin) {
            float[] p = screen(pinLat, pinLon);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFE82127);
            c.drawCircle(p[0], p[1] - 18 * density, 11 * density, paint);
            path.rewind();
            path.moveTo(p[0] - 7 * density, p[1] - 12 * density);
            path.lineTo(p[0] + 7 * density, p[1] - 12 * density);
            path.lineTo(p[0], p[1]);
            path.close();
            c.drawPath(path, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(p[0], p[1] - 18 * density, 4 * density, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x553E8BFF);
        c.drawCircle(meX, meY, 22 * density, paint);
        c.save();
        c.rotate(bearing, meX, meY);
        path.rewind();
        path.moveTo(meX, meY - 15 * density);
        path.lineTo(meX + 11 * density, meY + 12 * density);
        path.lineTo(meX, meY + 6 * density);
        path.lineTo(meX - 11 * density, meY + 12 * density);
        path.close();
        paint.setColor(0xFF3E8BFF);
        c.drawPath(path, paint);
        c.restore();

        paint.setTextAlign(Paint.Align.RIGHT);
        paint.setTextSize(9 * density);
        paint.setColor(0xFF7D8494);
        c.drawText("© OpenStreetMap", w - 6 * density, h - 5 * density, paint);
        if (busy) {
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(11 * density);
            paint.setColor(0xFF9CC7FF);
            c.drawText("⬇ " + dlDone + " / " + dlTotal, 60 * density, h - 5 * density, paint);
        }
    }

    private int color(int type) {
        if (type == COAST) return dark ? 0xFF1F5E8C : 0xFF8CC4EA;
        if (type == 0) return dark ? 0xFFE8A04A : 0xFFF2A33A;
        if (type == 1) return dark ? 0xFFD5D9E2 : 0xFFFFFFFF;
        if (type == 2) return dark ? 0xFF7C8496 : 0xFFFFFFFF;
        return dark ? 0xFF3D4453 : 0xFFFFFFFF;
    }

    // ---------------------------------------------------------------- squares in memory

    private File file(long k) {
        return new File(dir, "t_" + (int) (k >> 32) + "_" + (int) k + ".bin");
    }

    /** The square if it is in memory; otherwise starts loading it in the background and returns null (or the old copy). */
    private Tile tile(long k, boolean full) {
        Tile t;
        synchronized (cache) {
            t = cache.get(k);
        }
        if (t != null && (t.full || !full)) return t;
        if (have.contains(k)) load(k, full);
        return t;
    }

    private void load(final long k, final boolean full) {
        synchronized (cache) {
            if (!loading.add(k)) return;
        }
        loader.execute(new Runnable() {
            public void run() {
                Tile t;
                try {
                    t = read(file(k), full);
                } catch (IOException e) {
                    t = new Tile();
                    t.full = true;
                } catch (OutOfMemoryError e) {
                    synchronized (cache) {
                        cache.clear();
                    }
                    t = null;
                }
                synchronized (cache) {
                    loading.remove(k);
                    if (t != null) cache.put(k, t);
                }
                postInvalidate();
            }
        });
    }

    private static void skip(DataInputStream in, long bytes) throws IOException {
        while (bytes > 0) {
            int s = in.skipBytes((int) Math.min(bytes, 1 << 20));
            if (s <= 0) {
                in.readByte();
                s = 1;
            }
            bytes -= s;
        }
    }

    /** 0 = main roads only, 1 = everything, -1 = unreadable. */
    private static int levelOf(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                return in.read();
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return -1;
        }
    }

    /**
     * File: one byte "level", then records. A road is: type (low 3 bits) + one-way flags, speed, name, point count,
     * points. A named place or shop is: 7, kind, name, latitude, longitude.
     */
    private static Tile read(File f, boolean full) throws IOException {
        List<List<Way>> lists = new ArrayList<List<Way>>();
        for (int i = 0; i < 5; i++) lists.add(new ArrayList<Way>());
        DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 16384));
        try {
            in.readByte();
            while (true) {
                int b = in.read();
                if (b < 0) break;
                int type = b & 7;
                if (type == 7) {
                    in.readByte();
                    in.readUTF();
                    in.readFloat();
                    in.readFloat();
                    continue;
                }
                if (type > 4) throw new IOException("bad file");
                int speed = in.readUnsignedByte();
                String name = in.readUTF();
                int count = in.readInt();
                if (count < 0 || count > 200000) throw new IOException("bad file");
                if (type == STREET && !full) {
                    skip(in, count * 8L);
                    continue;
                }
                Way w = new Way();
                w.type = type;
                w.speed = speed;
                w.name = name;
                w.oneway = (b & 8) != 0 ? 1 : (b & 16) != 0 ? -1 : 0;
                w.pts = new float[count * 2];
                w.x0 = w.y0 = 1e9f;
                w.x1 = w.y1 = -1e9f;
                for (int i = 0; i < w.pts.length; i++) {
                    float v = in.readFloat();
                    w.pts[i] = v;
                    if ((i & 1) == 0) {
                        w.x0 = Math.min(w.x0, v);
                        w.x1 = Math.max(w.x1, v);
                    } else {
                        w.y0 = Math.min(w.y0, v);
                        w.y1 = Math.max(w.y1, v);
                    }
                }
                lists.get(type).add(w);
            }
        } catch (EOFException ignored) {
        } finally {
            in.close();
        }
        Tile t = new Tile();
        t.full = full;
        for (int i = 0; i < 5; i++) t.by[i] = lists.get(i).toArray(new Way[0]);
        return t;
    }

    // ---------------------------------------------------------------- what the map knows

    boolean hasData() {
        return !have.isEmpty();
    }

    boolean hasDataAt(double lat, double lon) {
        return have.contains(key(tx(lon), ty(lat)));
    }

    /** Speed limit of the nearest road within 30 m; 0 = no road here; negative = no posted limit, typical value for that road type. */
    int speedLimitAt(double lat, double lon) {
        Tile t = tile(key(tx(lon), ty(lat)), true);
        if (t == null) return 0;
        double x = lon, y = MapMath.mercator(lat);
        double near = 30 / (111320.0 * Math.cos(Math.toRadians(lat)));
        double best = near;
        int speed = 0, bestType = -1;
        for (int type = 0; type < 4; type++) {
            for (Way w : t.by[type]) {
                if (w.x1 < x - near || w.x0 > x + near || w.y1 < y - near || w.y0 > y + near) continue;
                for (int i = 0; i + 3 < w.pts.length; i += 2) {
                    double d = MapMath.distance(x, y, w.pts[i], w.pts[i + 1], w.pts[i + 2], w.pts[i + 3]);
                    if (d < best) {
                        best = d;
                        speed = w.speed;
                        bestType = w.type;
                    }
                }
            }
        }
        if (speed == 0 && bestType >= 0) { // road without a posted limit in the map: typical UAE value, returned negative
            return -(bestType == 0 ? 100 : bestType == 1 ? 80 : bestType == 2 ? 60 : 40);
        }
        return speed;
    }

    // ---------------------------------------------------------------- download

    boolean busy() {
        return busy;
    }

    /** How many map squares are saved on the unit (0 = no offline map yet). */
    int savedSquares() {
        return have.size();
    }

    boolean online() {
        ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo n = cm == null ? null : cm.getActiveNetworkInfo();
        return n != null && n.isConnected();
    }

    /** The car's surroundings and every saved place; only squares that are still missing are fetched. Returns how many. */
    int autoFill(Done done) {
        int n = fetchBox(meLat - RING, meLon - RING, meLat + RING, meLon + RING, done);
        for (double[] a : places) n += fetchBox(a[0] - AREA, a[1] - AREA, a[0] + AREA, a[1] + AREA, done);
        return n;
    }

    /** All of Ajman, Sharjah and Dubai (about 50 squares, some minutes). */
    int downloadCorridor(Done done) {
        return fetchBox(CORRIDOR[0], CORRIDOR[1], CORRIDOR[2], CORRIDOR[3], done);
    }

    /** Fetches the saved area around a place; returns how many squares were missing. */
    int downloadAround(double lat, double lon, Done done) {
        return fetchBox(lat - AREA, lon - AREA, lat + AREA, lon + AREA, done);
    }

    private int fetchBox(double south, double west, double north, double east, Done done) {
        List<Long> keys = new ArrayList<Long>();
        for (int x = tx(west); x <= tx(east); x++) {
            for (int y = ty(south); y <= ty(north); y++) {
                long k = key(x, y);
                if (!haveFull.contains(k)) keys.add(k);
            }
        }
        return enqueue(keys, done);
    }

    private static long blockKey(int bx, int by) {
        return BLOCK | ((long) (bx & 0xffff) << 16) | (by & 0xffff);
    }

    /** Main roads and big towns of the whole country, then the streets, names and shops of the main cities. */
    int downloadCountry(Done done) {
        List<Long> keys = new ArrayList<Long>();
        for (int x = (int) Math.floor(UAE[1] / BLOCK_SIZE); x <= (int) Math.floor(UAE[3] / BLOCK_SIZE); x++) {
            for (int y = (int) Math.floor(UAE[0] / BLOCK_SIZE); y <= (int) Math.floor(UAE[2] / BLOCK_SIZE); y++) {
                long k = blockKey(x, y);
                if (!haveBlocks.contains(k)) keys.add(k);
            }
        }
        int n = enqueue(keys, done);
        n += downloadCorridor(done);
        for (double[] c : CITY_CENTRES) n += fetchBox(c[0] - 0.1, c[1] - 0.1, c[0] + 0.1, c[1] + 0.1, done);
        return n;
    }

    private int enqueue(List<Long> keys, Done done) {
        int added = 0;
        synchronized (queue) {
            for (long k : keys) if (queue.add(k)) added++;
            if (added == 0) return 0;
            dlTotal += added;
            if (done != null) doneCb = done;
            if (busy) return added;
            busy = true;
        }
        new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                worker();
            }
        }).start();
        invalidate();
        return added;
    }

    private void worker() {
        int ok = 0, failed = 0, strikes = 0;
        Done cb = null;
        while (true) {
            long k = 0;
            boolean finished = false;
            synchronized (queue) {
                if (queue.isEmpty()) {
                    // decided under the lock, so a download queued right now is never left waiting
                    cb = doneCb;
                    doneCb = null;
                    dlDone = 0;
                    dlTotal = 0;
                    busy = false;
                    finished = true;
                } else {
                    k = queue.iterator().next();
                    queue.remove(k);
                }
            }
            if (finished) break;
            boolean saved = false;
            for (int attempt = 0; attempt < 4 && !saved; attempt++) {
                try {
                    if ((k & BLOCK) != 0) fetchBlock(k, SERVERS[attempt % SERVERS.length]);
                    else fetchTile(k, SERVERS[attempt % SERVERS.length]);
                    saved = true;
                } catch (IOException e) {
                    sleep(3000L * (attempt + 1));
                } catch (OutOfMemoryError e) {
                    break;
                }
            }
            if (saved) {
                ok++;
                strikes = 0;
                synchronized (cache) {
                    if ((k & BLOCK) == 0) {
                        have.add(k);
                        haveFull.add(k);
                        cache.remove(k);
                    } else {
                        cache.clear(); // a block touches many squares
                    }
                }
            } else {
                failed++;
                if (++strikes >= 2) { // the server or the internet is down: stop, the next check tries again
                    synchronized (queue) {
                        queue.clear();
                    }
                }
            }
            synchronized (queue) {
                dlDone++;
            }
            postInvalidate();
            sleep(1200); // be gentle with the free server
        }
        postInvalidate();
        if (cb != null) {
            cb.onDone(failed == 0 ? "\uD83D\uDDFA \u2705 \u0646\u0632\u0651\u0644\u062A \u0627\u0644\u062E\u0631\u064A\u0637\u0629 (" + ok + ")"
                    : ok == 0 ? "\uD83D\uDDFA \u274C \u0645\u0627 \u0646\u0632\u0644\u062A \u0627\u0644\u062E\u0631\u064A\u0637\u0629. \u062A\u0623\u0643\u062F \u0645\u0646 \u0627\u0644\u0646\u062A \u0648\u0631\u0627\u062D \u062A\u062C\u0631\u0628 \u062A\u0644\u0642\u0627\u0626\u064A"
                    : "\uD83D\uDDFA \u0646\u0632\u0644\u062A " + ok + " \u0645\u0646\u0637\u0642\u0629\u060C \u0627\u0644\u0628\u0627\u0642\u064A \u0631\u0627\u062D \u064A\u0643\u0645\u0644 \u0644\u0648\u062D\u062F\u0647");
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private static final String ROADS = "^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|"
            + "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$";
    private static final String MAIN_ROADS = "^(motorway|trunk|primary|secondary|motorway_link|trunk_link|primary_link|secondary_link)$";

    /** One 0.05 degree square: every road with its name, plus named places, shops, fuel stations and so on. */
    private void fetchTile(long k, String server) throws IOException {
        // the low half of k is the latitude square, the high half the longitude one
        double south = (int) k * TILE, west = (int) (k >> 32) * TILE;
        String box = String.format(Locale.US, "(%.4f,%.4f,%.4f,%.4f)", south, west, south + TILE, west + TILE);
        File f = file(k);
        File tmp = new File(f.getPath() + ".tmp");
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)));
        boolean good = false;
        try {
            out.writeByte(1);
            fetch("way[\"highway\"~\"" + ROADS + "\"]" + box
                    + ";way[\"natural\"=\"coastline\"]" + box
                    + ";node[\"name\"][\"place\"~\"^(city|town|village|suburb|neighbourhood|quarter|hamlet|island)$\"]" + box
                    + ";node[\"name\"][\"amenity\"~\"^(restaurant|cafe|fast_food|fuel|hospital|clinic|pharmacy|bank|atm|"
                    + "mosque|school|university|police|cinema|marketplace|car_wash|car_repair|parking)$\"]" + box
                    + ";node[\"name\"][\"shop\"~\"^(mall|supermarket|department_store|car_repair|car)$\"]" + box
                    + ";node[\"name\"][\"tourism\"]" + box, server, new Sink() {
                public void take(El e) throws IOException {
                    writeElement(out0, e);
                }
            }.with(out));
            good = true;
        } finally {
            out.close();
            if (!good) tmp.delete();
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IOException("cannot save");
        }
    }

    /**
     * A 0.5 degree block of main roads and big towns (for the whole country). Each road is copied into every
     * 0.05 degree square it passes through, unless that square already holds everything.
     */
    private void fetchBlock(long k, String server) throws IOException {
        int bx = (int) ((k >> 16) & 0xffff), by = (int) (k & 0xffff);
        double south = by * BLOCK_SIZE, west = bx * BLOCK_SIZE;
        String box = String.format(Locale.US, "(%.4f,%.4f,%.4f,%.4f)", south, west, south + BLOCK_SIZE, west + BLOCK_SIZE);
        final HashMap<Long, ByteArrayOutputStream> raw = new HashMap<Long, ByteArrayOutputStream>();
        final HashMap<Long, DataOutputStream> outs = new HashMap<Long, DataOutputStream>();
        Sink sink = new Sink() {
            public void take(El e) throws IOException {
                List<Long> cells = new ArrayList<Long>();
                if (e.isNode) {
                    cells.add(key(tx(e.lon), ty(e.lat)));
                } else {
                    for (int i = 0; i < e.pts.size(); i++) {
                        float[] p = e.pts.get(i);
                        double lat = MapMath.latitude(p[1]);
                        addCell(cells, key(tx(p[0]), ty(lat)));
                        if (i > 0) { // long straight roads can jump over squares: sample the gap
                            float[] q = e.pts.get(i - 1);
                            double lat0 = MapMath.latitude(q[1]);
                            int steps = (int) (Math.max(Math.abs(p[0] - q[0]), Math.abs(lat - lat0)) / 0.02);
                            for (int j = 1; j <= steps; j++) {
                                double t = (double) j / (steps + 1);
                                addCell(cells, key(tx(q[0] + (p[0] - q[0]) * t), ty(lat0 + (lat - lat0) * t)));
                            }
                        }
                    }
                }
                for (long c : cells) {
                    DataOutputStream o = outs.get(c);
                    if (o == null) {
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        raw.put(c, bytes);
                        o = new DataOutputStream(bytes);
                        outs.put(c, o);
                    }
                    writeElement(o, e);
                }
            }

            private void addCell(List<Long> cells, long c) {
                if (!cells.contains(c)) cells.add(c);
            }
        };
        fetch("way[\"highway\"~\"" + MAIN_ROADS + "\"]" + box
                + ";way[\"natural\"=\"coastline\"]" + box
                + ";node[\"name\"][\"place\"~\"^(city|town|village)$\"]" + box, server, sink);
        for (Map.Entry<Long, ByteArrayOutputStream> en : raw.entrySet()) {
            long c = en.getKey();
            File f = file(c);
            if (f.exists() && levelOf(f) == 1) continue; // already has everything
            File tmp = new File(f.getPath() + ".tmp");
            FileOutputStream fo = new FileOutputStream(tmp);
            try {
                fo.write(0);
                en.getValue().writeTo(fo);
            } finally {
                fo.close();
            }
            if (tmp.renameTo(f)) have.add(c);
            else tmp.delete();
        }
        new File(dir, "b_" + bx + "_" + by + ".done").createNewFile();
        haveBlocks.add(k);
    }

    private abstract static class Sink {
        DataOutputStream out0;

        Sink with(DataOutputStream o) {
            out0 = o;
            return this;
        }

        abstract void take(El e) throws IOException;
    }

    /** A road, or a named point, as Overpass describes it. */
    private static class El {
        boolean isNode;
        String name = "";
        int speed, oneway, type, kind;
        double lat, lon;
        List<float[]> pts = new ArrayList<float[]>();
    }

    private void fetch(String selection, String server, Sink sink) throws IOException {
        String q = "[out:json][timeout:90];(" + selection + ";);out geom qt;";
        HttpURLConnection c = (HttpURLConnection) new URL(server).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(120000);
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", getContext().getPackageName());
        OutputStream o = c.getOutputStream();
        o.write(("data=" + URLEncoder.encode(q, "UTF-8")).getBytes("UTF-8"));
        o.close();
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        JsonReader r = new JsonReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
        try {
            r.beginObject();
            while (r.hasNext()) {
                String name = r.nextName();
                if (name.equals("remark")) throw new IOException(r.nextString()); // server gave up part way
                if (!name.equals("elements")) {
                    r.skipValue();
                    continue;
                }
                r.beginArray();
                while (r.hasNext()) {
                    El e = parse(r);
                    if (e != null) sink.take(e);
                }
                r.endArray();
            }
            r.endObject();
        } finally {
            r.close();
            c.disconnect();
        }
    }

    private static El parse(JsonReader r) throws IOException {
        El e = new El();
        String name = "", ar = "", en = "", highway = "", place = "", junction = "", oneway = "";
        r.beginObject();
        while (r.hasNext()) {
            String k = r.nextName();
            if (k.equals("type")) {
                e.isNode = r.nextString().equals("node");
            } else if (k.equals("lat")) {
                e.lat = r.nextDouble();
            } else if (k.equals("lon")) {
                e.lon = r.nextDouble();
            } else if (k.equals("tags")) {
                r.beginObject();
                while (r.hasNext()) {
                    String tag = r.nextName();
                    if (tag.equals("highway")) highway = r.nextString();
                    else if (tag.equals("maxspeed")) e.speed = MapMath.speed(r.nextString());
                    else if (tag.equals("name")) name = r.nextString();
                    else if (tag.equals("name:ar")) ar = r.nextString();
                    else if (tag.equals("name:en")) en = r.nextString();
                    else if (tag.equals("place")) place = r.nextString();
                    else if (tag.equals("oneway")) oneway = r.nextString();
                    else if (tag.equals("junction")) junction = r.nextString();
                    else r.skipValue();
                }
                r.endObject();
            } else if (k.equals("geometry")) {
                r.beginArray();
                while (r.hasNext()) {
                    double lat = 0, lon = 0;
                    r.beginObject();
                    while (r.hasNext()) {
                        String n = r.nextName();
                        if (n.equals("lat")) lat = r.nextDouble();
                        else if (n.equals("lon")) lon = r.nextDouble();
                        else r.skipValue();
                    }
                    r.endObject();
                    e.pts.add(new float[]{(float) lon, (float) MapMath.mercator(lat)});
                }
                r.endArray();
            } else {
                r.skipValue();
            }
        }
        r.endObject();
        // Arabic first, then the local name, then English, without repeating
        StringBuilder sb = new StringBuilder();
        for (String n : new String[]{ar, name, en}) {
            if (n.length() > 0 && sb.indexOf(n) < 0) sb.append(sb.length() > 0 ? " / " : "").append(n);
        }
        e.name = sb.length() > 150 ? sb.substring(0, 150) : sb.toString();
        e.kind = place.length() > 0 ? 0 : 1;
        e.oneway = oneway.equals("yes") || oneway.equals("1") || oneway.equals("true") || junction.equals("roundabout") ? 1
                : oneway.equals("-1") ? -1 : 0;
        e.type = highway.length() == 0 ? COAST
                : highway.startsWith("motorway") || highway.startsWith("trunk") ? 0
                : highway.startsWith("primary") ? 1
                : highway.startsWith("secondary") || highway.startsWith("tertiary") ? 2 : STREET;
        return e;
    }

    private static void writeElement(DataOutputStream out, El e) throws IOException {
        if (e.isNode) {
            if (e.name.length() == 0) return;
            out.writeByte(7);
            out.writeByte(e.kind);
            out.writeUTF(e.name);
            out.writeFloat((float) e.lat);
            out.writeFloat((float) e.lon);
            return;
        }
        if (e.pts.size() < 2) return;
        out.writeByte(e.type | (e.oneway == 1 ? 8 : e.oneway == -1 ? 16 : 0));
        out.writeByte(e.speed);
        out.writeUTF(e.type == COAST ? "" : e.name);
        out.writeInt(e.pts.size());
        for (float[] p : e.pts) {
            out.writeFloat(p[0]);
            out.writeFloat(p[1]);
        }
    }

    // ---------------------------------------------------------------- search and route

    static class Hit {
        String name;
        double lat, lon, dist;
        int kind; // 0 place, 1 shop / station / building, 2 road
    }

    /** Arabic and English spelling made comparable: no marks, one form of alef, ya and ta marbuta. */
    private static String norm(String s) {
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toLowerCase(Locale.ROOT).toCharArray()) {
            if (ch >= 0x064B && ch <= 0x065F || ch == 0x0640) continue;
            if (ch == 0x0623 || ch == 0x0625 || ch == 0x0622) ch = 0x0627;
            else if (ch == 0x0629) ch = 0x0647;
            else if (ch == 0x0649) ch = 0x064A;
            sb.append(ch);
        }
        return sb.toString();
    }

    /** Looks for a road, place or shop by name in everything saved on the unit; nearest to the car first. Run it off the main thread. */
    List<Hit> search(String query, double nearLat, double nearLon) {
        String[] words = norm(query.trim()).split("\\s+");
        HashMap<String, Hit> found = new HashMap<String, Hit>();
        File[] files = dir.listFiles();
        if (files == null || words.length == 0 || words[0].length() == 0) return new ArrayList<Hit>();
        for (File f : files) {
            if (!f.getName().endsWith(".bin")) continue;
            DataInputStream in = null;
            try {
                in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 16384));
                in.readByte();
                while (true) {
                    int b = in.read();
                    if (b < 0) break;
                    int type = b & 7;
                    Hit h = null;
                    if (type == 7) {
                        int kind = in.readUnsignedByte();
                        String name = in.readUTF();
                        float lat = in.readFloat(), lon = in.readFloat();
                        if (matches(name, words)) {
                            h = new Hit();
                            h.name = name;
                            h.kind = kind;
                            h.lat = lat;
                            h.lon = lon;
                        }
                    } else {
                        in.readUnsignedByte();
                        String name = in.readUTF();
                        int count = in.readInt();
                        if (count < 0 || count > 200000) break;
                        boolean hit = type != COAST && name.length() > 0 && matches(name, words);
                        float[] mid = new float[2];
                        for (int i = 0; i < count; i++) {
                            float x = in.readFloat(), y = in.readFloat();
                            if (i == count / 2) {
                                mid[0] = x;
                                mid[1] = y;
                            }
                        }
                        if (hit) {
                            h = new Hit();
                            h.name = name;
                            h.kind = 2;
                            h.lon = mid[0];
                            h.lat = MapMath.latitude(mid[1]);
                        }
                    }
                    if (h == null) continue;
                    h.dist = Math.hypot((h.lat - nearLat) * 110540, (h.lon - nearLon) * 111320 * Math.cos(Math.toRadians(nearLat)));
                    String id = h.kind == 2 ? h.name : h.name + "@" + Math.round(h.lat * 100) + "," + Math.round(h.lon * 100);
                    Hit old = found.get(id);
                    if (old == null || h.dist < old.dist) found.put(id, h);
                }
            } catch (IOException ignored) {
            } finally {
                try {
                    if (in != null) in.close();
                } catch (IOException ignored) {
                }
            }
        }
        List<Hit> list = new ArrayList<Hit>(found.values());
        Collections.sort(list, new Comparator<Hit>() {
            public int compare(Hit a, Hit b) {
                return Double.compare(a.dist, b.dist);
            }
        });
        return list.size() > 12 ? new ArrayList<Hit>(list.subList(0, 12)) : list;
    }

    private static boolean matches(String name, String[] words) {
        String n = norm(name);
        for (String w : words) if (!n.contains(w)) return false;
        return true;
    }

    interface RouteDone {
        void onRoute(boolean ok, String message);
    }

    boolean hasRoute() {
        return route != null;
    }

    void clearRoute() {
        route = null;
        invalidate();
    }

    /** Text for the next manoeuvre, or null when there is no route. */
    String guidance(double lat, double lon) {
        Router.Route r = route;
        return r == null ? null : r.guide(lat, lon);
    }

    /** True when the car has left the route (time to work out a new one). */
    boolean offRoute() {
        Router.Route r = route;
        return r != null && r.off;
    }

    /** Works out the quickest route from the car to a place, over the saved roads. Runs in the background. */
    void routeTo(final double toLat, final double toLon, final RouteDone cb) {
        new Thread(new Runnable() {
            public void run() {
                String message;
                boolean ok = false;
                try {
                    Router.Route r = buildRoute(meLat, meLon, toLat, toLon);
                    if (r == null) {
                        message = "\u0645\u0627 \u0644\u0642\u064A\u062A \u0637\u0631\u064A\u0642. \u0646\u0632\u0651\u0644 \u062E\u0631\u064A\u0637\u0629 \u0627\u0644\u0645\u0646\u0637\u0642\u0629 (\uD83D\uDDFA)";
                    } else {
                        route = r;
                        ok = true;
                        message = String.format(Locale.US, "\u27A4 %.1f \u0643\u0645 - %d \u062F\u0642\u064A\u0642\u0629", r.meters / 1000.0,
                                Math.max(1, Math.round(r.seconds / 60f)));
                        postInvalidate();
                    }
                } catch (OutOfMemoryError e) {
                    message = "\u0627\u0644\u0630\u0627\u0643\u0631\u0629 \u0645\u0627 \u0628\u062A\u0643\u0641\u064A \u0644\u0647\u0627\u064A \u0627\u0644\u0645\u0633\u0627\u0641\u0629";
                }
                cb.onRoute(ok, message);
            }
        }).start();
    }

    private Router.Route buildRoute(double fromLat, double fromLon, double toLat, double toLon) {
        double span = Math.max(Math.abs(toLat - fromLat), Math.abs(toLon - fromLon));
        boolean far = span > 0.2; // long trips use the main roads, except near both ends
        double margin = far ? 0.1 : 0.05;
        double south = Math.min(fromLat, toLat) - margin, north = Math.max(fromLat, toLat) + margin;
        double west = Math.min(fromLon, toLon) - margin, east = Math.max(fromLon, toLon) + margin;
        List<Router.Seg> segs = new ArrayList<Router.Seg>();
        for (int x = tx(west); x <= tx(east); x++) {
            for (int y = ty(south); y <= ty(north); y++) {
                long k = key(x, y);
                if (!have.contains(k)) continue;
                boolean end = (Math.abs(x - tx(fromLon)) <= 1 && Math.abs(y - ty(fromLat)) <= 1)
                        || (Math.abs(x - tx(toLon)) <= 1 && Math.abs(y - ty(toLat)) <= 1);
                try {
                    Tile t = read(file(k), !far || end);
                    for (int type = 0; type < 4; type++) {
                        for (Way w : t.by[type]) {
                            Router.Seg sg = new Router.Seg();
                            sg.pts = w.pts;
                            sg.type = w.type;
                            sg.speed = w.speed;
                            sg.name = w.name.indexOf(" / ") > 0 ? w.name.substring(0, w.name.indexOf(" / ")) : w.name;
                            sg.oneway = w.oneway;
                            segs.add(sg);
                        }
                    }
                } catch (IOException ignored) {
                }
            }
        }
        return Router.find(segs, fromLat, fromLon, toLat, toLon);
    }
}
