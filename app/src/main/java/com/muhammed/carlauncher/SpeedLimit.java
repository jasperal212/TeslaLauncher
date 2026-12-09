package com.muhammed.carlauncher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Looks up the posted speed limit of the road you are on from OpenStreetMap (Overpass).
 * Needs internet (for example the phone's hotspot). Result is cached and the lookup is throttled.
 */
class SpeedLimit {

    interface Listener {
        void onLimit(int kmh); // 0 = unknown
    }

    private final Listener listener;
    private long lastTry = 0;
    private double lastLat = 0, lastLon = 0;
    private boolean busy = false;

    SpeedLimit(Listener l) {
        this.listener = l;
    }

    /** Call with every GPS fix; does a lookup at most every 20 s and only after moving 60 m. */
    void update(final double lat, final double lon) {
        long now = System.currentTimeMillis();
        if (busy || now - lastTry < 20000) return;
        float[] d = new float[1];
        android.location.Location.distanceBetween(lastLat, lastLon, lat, lon, d);
        if (lastTry != 0 && d[0] < 60f) return;
        lastTry = now;
        lastLat = lat;
        lastLon = lon;
        busy = true;
        new Thread(new Runnable() {
            public void run() {
                int v = 0;
                try {
                    String q = "[out:json][timeout:8];way(around:25," + lat + "," + lon
                            + ")[\"highway\"][\"maxspeed\"];out tags 3;";
                    URL u = new URL("https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(q, "UTF-8"));
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(9000);
                    c.setRequestProperty("User-Agent", "com.muhammed.carlauncher");
                    BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    JSONArray els = new JSONObject(sb.toString()).getJSONArray("elements");
                    for (int i = 0; i < els.length() && v == 0; i++) {
                        String ms = els.getJSONObject(i).getJSONObject("tags").optString("maxspeed", "");
                        v = parse(ms);
                    }
                } catch (Exception ignored) {
                }
                busy = false;
                listener.onLimit(v);
            }
        }).start();
    }

    private static int parse(String s) {
        if (s == null) return 0;
        s = s.trim().toLowerCase();
        try {
            if (s.endsWith("mph")) return Math.round(Float.parseFloat(s.replace("mph", "").trim()) * 1.609f);
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
