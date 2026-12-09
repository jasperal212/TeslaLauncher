package com.muhammed.carlauncher;

import java.util.ArrayList;
import java.util.List;

/** Run: javac -d out app/src/main/java/com/muhammed/carlauncher/{MapMath,Router}.java tools/RouterTest.java && java -cp out com.muhammed.carlauncher.RouterTest */
public class RouterTest {
    static Router.Seg seg(String name, int oneway, double... latLon) {
        Router.Seg s = new Router.Seg();
        s.name = name;
        s.type = 2;
        s.oneway = oneway;
        s.pts = new float[latLon.length];
        for (int i = 0; i < latLon.length; i += 2) {
            s.pts[i] = (float) latLon[i + 1];
            s.pts[i + 1] = (float) MapMath.mercator(latLon[i]);
        }
        return s;
    }

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) System.exit(1);
    }

    public static void main(String[] a) {
        // grid of 6 east-west streets and 6 north-south avenues, 0.01 degrees apart
        List<Router.Seg> segs = new ArrayList<Router.Seg>();
        for (int j = 0; j < 6; j++) {
            double[] p = new double[12];
            for (int i = 0; i < 6; i++) {
                p[2 * i] = 25.30 + 0.01 * j;
                p[2 * i + 1] = 55.40 + 0.01 * i;
            }
            segs.add(seg("Street " + j, 0, p));
        }
        for (int i = 0; i < 6; i++) {
            double[] p = new double[12];
            for (int j = 0; j < 6; j++) {
                p[2 * j] = 25.30 + 0.01 * j;
                p[2 * j + 1] = 55.40 + 0.01 * i;
            }
            segs.add(seg("Avenue " + i, 0, p));
        }
        Router.Route r = Router.find(segs, 25.30, 55.40, 25.35, 55.45);
        check(r != null, "route found on the grid");
        double manhattan = 0.05 * 110540 + 0.05 * 111320 * Math.cos(Math.toRadians(25.32));
        check(Math.abs(r.meters - manhattan) < 200, "length is the shortest grid path: " + r.meters + " m vs " + (int) manhattan);
        for (Router.Step s : r.steps) System.out.println("   " + s.idx + " " + s.text + " (" + s.meters + " m)");
        check(r.steps.get(r.steps.size() - 1).text.startsWith("وصلت"), "last step is arrival");
        System.out.println("   guide at start: " + r.guide(25.30, 55.40));
        check(!r.off, "on route at the start");
        r.guide(25.30, 55.43);
        System.out.println("   guide mid: " + r.guide(25.30, 55.43));
        r.guide(25.30, 55.43);
        r.guide(25.33, 55.46);
        check(r.off, "far from the route is detected");

        // one-way street: Street 0 only eastwards; going west must use another street
        List<Router.Seg> oneway = new ArrayList<Router.Seg>();
        oneway.add(seg("Fast", 1, 25.30, 55.40, 25.30, 55.41));
        oneway.add(seg("Back", 0, 25.30, 55.40, 25.31, 55.40, 25.31, 55.41, 25.30, 55.41));
        Router.Route east = Router.find(oneway, 25.30, 55.40, 25.30, 55.41);
        Router.Route west = Router.find(oneway, 25.30, 55.41, 25.30, 55.40);
        check(east != null && east.meters < 1200, "one way used in its direction: " + east.meters + " m");
        check(west != null && west.meters > 2000, "one way not used against its direction: " + west.meters + " m");

        // not connected, and a destination far from every saved road
        List<Router.Seg> split = new ArrayList<Router.Seg>();
        split.add(seg("A", 0, 25.30, 55.40, 25.30, 55.41));
        split.add(seg("B", 0, 25.31, 55.40, 25.31, 55.41));
        check(Router.find(split, 25.30, 55.40, 25.31, 55.41) == null, "no route between disconnected roads");
        check(Router.find(split, 25.30, 55.40, 24.0, 54.0) == null, "no route to a place far from the saved roads");
        System.out.println("ALL OK");
    }
}
