package com.muhammed.carlauncher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;

/**
 * Finds a driving route over the saved roads (A*) and turns it into spoken-style steps.
 * No Android code in here, so it is tested on a computer (see tools/RouterTest.java).
 * Coordinates are the map's own: x = longitude, y = Mercator latitude (see MapMath).
 */
final class Router {
    private Router() {
    }

    static final class Seg {
        float[] pts;   // x,y pairs
        int type;      // 0 motorway/trunk, 1 primary, 2 secondary/tertiary, 3 street, 4 coast (ignored)
        int speed;     // km/h, 0 = unknown
        String name = "";
        int oneway;    // 0 both ways, 1 only in the drawn direction, -1 only against it
    }

    static final class Step {
        int idx;       // index of the route point where it happens
        String text;
        int meters;    // distance from here to the next step
    }

    static final class Route {
        float[] pts;       // x,y pairs
        double[] cum;      // metres from the start to each point
        final List<Step> steps = new ArrayList<Step>();
        int meters, seconds;
        int progress;
        boolean off;       // the last guide() call found the car away from the route

        /** Text for the next manoeuvre, from the car's position. */
        String guide(double lat, double lon) {
            int np = pts.length / 2;
            double kx = 111320 * Math.cos(Math.toRadians(lat));
            double best = Double.MAX_VALUE;
            int bi = progress;
            double bt = 0;
            for (int i = Math.max(0, progress - 1); i < Math.min(np - 1, progress + 300); i++) {
                double ax = (pts[2 * i] - lon) * kx, ay = (MapMath.latitude(pts[2 * i + 1]) - lat) * 110540;
                double bx = (pts[2 * i + 2] - lon) * kx, by = (MapMath.latitude(pts[2 * i + 3]) - lat) * 110540;
                double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
                double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2));
                double d = Math.hypot(ax + t * dx, ay + t * dy);
                if (d < best) {
                    best = d;
                    bi = i;
                    bt = t;
                }
            }
            off = best > 80;
            if (!off) progress = bi;
            double here = cum[bi] + bt * (cum[bi + 1] - cum[bi]);
            for (Step s : steps) {
                if (s.idx > bi) {
                    double left = cum[s.idx] - here;
                    boolean last = s == steps.get(steps.size() - 1);
                    if (last && left < 30) return "🏁 " + s.text;
                    return (last ? "🏁 " : "➤ ") + "بعد " + dist(left) + ": " + s.text;
                }
            }
            return "🏁 وصلت";
        }

        /** Metres left on the route from the car's last known place. */
        int remaining() {
            return (int) Math.max(0, cum[cum.length - 1] - cum[Math.min(progress, cum.length - 1)]);
        }
    }

    static String dist(double m) {
        if (m < 1000) return (Math.max(10, Math.round(m / 10.0) * 10)) + " م";
        return String.format(Locale.US, "%.1f كم", m / 1000);
    }

    // ------------------------------------------------------------------ graph

    private static final class Ints {
        int[] a = new int[1024];
        int n;

        void add(int v) {
            if (n == a.length) a = Arrays.copyOf(a, n * 2);
            a[n++] = v;
        }
    }

    private static final class Floats {
        float[] a = new float[1024];
        int n;

        void add(float v) {
            if (n == a.length) a = Arrays.copyOf(a, n * 2);
            a[n++] = v;
        }
    }

    private static double metres(float x1, double lat1, float x2, double lat2) {
        double dx = (x2 - x1) * 111320 * Math.cos(Math.toRadians((lat1 + lat2) / 2));
        double dy = (lat2 - lat1) * 110540;
        return Math.sqrt(dx * dx + dy * dy);
    }

    private static int defaultSpeed(int type) {
        return type == 0 ? 100 : type == 1 ? 80 : type == 2 ? 60 : 40;
    }

    /** The quickest route, or null when the saved roads do not connect the two places. */
    static Route find(List<Seg> segs, double fromLat, double fromLon, double toLat, double toLon) {
        HashMap<Long, Integer> ids = new HashMap<Long, Integer>();
        float[] nx = new float[1024], ny = new float[1024];
        double[] nlat = new double[1024];
        int n = 0;
        Ints ef = new Ints(), et = new Ints(), es = new Ints();
        Floats ec = new Floats(), el = new Floats();

        for (int si = 0; si < segs.size(); si++) {
            Seg s = segs.get(si);
            if (s.type == 4 || s.pts.length < 4) continue;
            double speed = (s.speed > 0 ? s.speed : defaultSpeed(s.type)) / 3.6;
            int prev = -1;
            for (int i = 0; i < s.pts.length; i += 2) {
                long key = ((long) Float.floatToIntBits(s.pts[i]) << 32) | (Float.floatToIntBits(s.pts[i + 1]) & 0xffffffffL);
                Integer id = ids.get(key);
                if (id == null) {
                    if (n == nx.length) {
                        nx = Arrays.copyOf(nx, n * 2);
                        ny = Arrays.copyOf(ny, n * 2);
                        nlat = Arrays.copyOf(nlat, n * 2);
                    }
                    nx[n] = s.pts[i];
                    ny[n] = s.pts[i + 1];
                    nlat[n] = MapMath.latitude(s.pts[i + 1]);
                    id = n++;
                    ids.put(key, id);
                }
                if (prev >= 0 && prev != id) {
                    float len = (float) metres(nx[prev], nlat[prev], nx[id], nlat[id]);
                    float cost = (float) (len / speed);
                    if (s.oneway >= 0) {
                        ef.add(prev); et.add(id); es.add(si); ec.add(cost); el.add(len);
                    }
                    if (s.oneway <= 0) {
                        ef.add(id); et.add(prev); es.add(si); ec.add(cost); el.add(len);
                    }
                }
                prev = id;
            }
        }
        if (n < 2) return null;

        int[] start = new int[n + 1];
        for (int i = 0; i < ef.n; i++) start[ef.a[i] + 1]++;
        for (int i = 0; i < n; i++) start[i + 1] += start[i];
        int[] fill = Arrays.copyOf(start, n);
        int[] eto = new int[ef.n], eseg = new int[ef.n];
        float[] ecost = new float[ef.n], elen = new float[ef.n];
        for (int i = 0; i < ef.n; i++) {
            int p = fill[ef.a[i]]++;
            eto[p] = et.a[i];
            eseg[p] = es.a[i];
            ecost[p] = ec.a[i];
            elen[p] = el.a[i];
        }

        int src = nearest(nx, nlat, n, fromLat, fromLon), dst = nearest(nx, nlat, n, toLat, toLon);
        if (src < 0 || dst < 0) return null;

        double[] g = new double[n];
        Arrays.fill(g, Double.MAX_VALUE);
        int[] from = new int[n], fromEdge = new int[n];
        Arrays.fill(from, -1);
        PriorityQueue<double[]> open = new PriorityQueue<double[]>(256, new java.util.Comparator<double[]>() {
            public int compare(double[] a, double[] b) {
                return Double.compare(a[0], b[0]);
            }
        });
        g[src] = 0;
        open.add(new double[]{metres(nx[src], nlat[src], nx[dst], nlat[dst]) / 33.3, src});
        boolean[] done = new boolean[n];
        while (!open.isEmpty()) {
            int u = (int) open.poll()[1];
            if (done[u]) continue;
            done[u] = true;
            if (u == dst) break;
            for (int e = start[u]; e < start[u + 1]; e++) {
                int v = eto[e];
                double ng = g[u] + ecost[e];
                if (ng < g[v]) {
                    g[v] = ng;
                    from[v] = u;
                    fromEdge[v] = e;
                    open.add(new double[]{ng + metres(nx[v], nlat[v], nx[dst], nlat[dst]) / 33.3, v});
                }
            }
        }
        if (src != dst && from[dst] < 0) return null;

        // path, from start to end
        List<Integer> path = new ArrayList<Integer>(), edges = new ArrayList<Integer>();
        for (int v = dst; v != src; v = from[v]) {
            path.add(0, v);
            edges.add(0, fromEdge[v]);
        }
        path.add(0, src);

        Route r = new Route();
        int m = path.size();
        r.pts = new float[m * 2];
        r.cum = new double[m];
        for (int i = 0; i < m; i++) {
            r.pts[2 * i] = nx[path.get(i)];
            r.pts[2 * i + 1] = ny[path.get(i)];
            if (i > 0) r.cum[i] = r.cum[i - 1] + elen[edges.get(i - 1)];
        }
        r.meters = (int) r.cum[m - 1];
        double secs = 0;
        for (int e : edges) secs += ecost[e];
        r.seconds = (int) secs;

        // steps
        String name0 = m > 1 ? segs.get(eseg[edges.get(0)]).name : "";
        Step first = new Step();
        first.idx = 0;
        first.text = "ابدأ" + (name0.length() > 0 ? " على " + name0 : "");
        r.steps.add(first);
        for (int k = 1; k < m - 1; k++) {
            String in = segs.get(eseg[edges.get(k - 1)]).name, out = segs.get(eseg[edges.get(k)]).name;
            double b1 = bearing(nx, nlat, path.get(k - 1), path.get(k));
            double b2 = bearing(nx, nlat, path.get(k), path.get(k + 1));
            double diff = ((b2 - b1 + 540) % 360) - 180;
            int node = path.get(k);
            boolean junction = start[node + 1] - start[node] > 2;
            boolean renamed = out.length() > 0 && !out.equals(in);
            String text = null;
            double a = Math.abs(diff);
            String side = diff > 0 ? "يمين" : "يسار";
            if (a > 150) text = "ارجع للوراء";
            else if (a > 60) text = "انعطف " + side;
            else if (a > 28 && junction) text = "انعطف قليلاً " + side;
            else if (renamed && junction) text = "استمر";
            if (text == null) continue;
            if (out.length() > 0) text += " على " + out;
            Step s = new Step();
            s.idx = k;
            s.text = text;
            r.steps.add(s);
        }
        Step last = new Step();
        last.idx = m - 1;
        last.text = "وصلت للوجهة";
        r.steps.add(last);
        for (int i = 0; i + 1 < r.steps.size(); i++) {
            r.steps.get(i).meters = (int) (r.cum[r.steps.get(i + 1).idx] - r.cum[r.steps.get(i).idx]);
        }
        return r;
    }

    private static double bearing(float[] nx, double[] nlat, int a, int b) {
        double dx = (nx[b] - nx[a]) * Math.cos(Math.toRadians(nlat[a]));
        double dy = nlat[b] - nlat[a];
        return (Math.toDegrees(Math.atan2(dx, dy)) + 360) % 360;
    }

    private static int nearest(float[] nx, double[] nlat, int n, double lat, double lon) {
        int best = -1;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double d = metres((float) lon, lat, nx[i], nlat[i]);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return bd > 3000 ? -1 : best; // no saved road within 3 km
    }
}
