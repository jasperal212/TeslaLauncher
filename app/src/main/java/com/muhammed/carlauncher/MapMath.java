package com.muhammed.carlauncher;

/** Web Mercator helpers (no Android code, tested on a computer). x = longitude, y = projected latitude, in degrees. */
final class MapMath {
    private MapMath() {
    }

    static double mercator(double lat) {
        return Math.toDegrees(Math.log(Math.tan(Math.PI / 4 + Math.toRadians(lat) / 2)));
    }

    static double latitude(double y) {
        return Math.toDegrees(2 * Math.atan(Math.exp(Math.toRadians(y))) - Math.PI / 2);
    }

    /** Screen pixels per degree of longitude at a zoom level. */
    static double scale(double zoom) {
        return 256 * Math.pow(2, zoom) / 360;
    }

    /** "80", "80 km/h" or "50 mph" as km/h; 0 when unreadable. */
    static int speed(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(\\d{1,3})\\s*(mph)?").matcher(s);
        if (!m.find()) return 0;
        int v = Integer.parseInt(m.group(1));
        if (m.group(2) != null) v = (int) Math.round(v * 1.609);
        return v > 200 ? 0 : v;
    }

    /** Distance from a point to a line segment. */
    static double distance(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay;
        double len = dx * dx + dy * dy;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len));
        return Math.hypot(px - ax - t * dx, py - ay - t * dy);
    }
}
