package com.muhammed.carlauncher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Debug;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Frees RAM by stopping background apps that are not part of the car's own functions. */
class Booster {

    /** Packages whose name contains one of these are never stopped (bluetooth, CarPlay, GPS, CAN, radio...). */
    private static final String[] KEEP = {
            "carplay", "zlink", "carlink", "carbit", "autokit", "autobox", "easyconn", "androidauto",
            "bluetooth", "navi", "maps", "gps", "location", "canbus", "microntek", "mtc", "mcu", "radio",
            "launcher", "systemui", "inputmethod", "keyboard", "wifi", "settings", "obd", "phone", "telecom",
            "mediatek", "rockchip", "tts", "usb", "audio", "music"
    };

    static class Result {
        int closed;
        long freedMb;
        long freeMb;
        long totalMb;
    }

    private static boolean keep(String pkg, String self) {
        if (pkg.equals(self) || pkg.equals("android") || pkg.startsWith("android.")) return true;
        String p = pkg.toLowerCase(Locale.US);
        for (String k : KEEP) if (p.contains(k)) return true;
        return false;
    }

    static long freeMb(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem / (1024 * 1024);
    }

    static long totalMb(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.totalMem / (1024 * 1024);
    }

    static Result boost(Context c) {
        Result r = new Result();
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        PackageManager pm = c.getPackageManager();
        long before = freeMb(c);
        List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
        if (procs != null) {
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                if (p.importance < ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE) continue; // visible / foreground
                for (String pkg : p.pkgList) {
                    if (keep(pkg, c.getPackageName())) continue;
                    try {
                        ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                        if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue; // leave system apps alone
                        am.killBackgroundProcesses(pkg);
                        r.closed++;
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        try {
            Thread.sleep(400);
        } catch (InterruptedException ignored) {
        }
        r.freeMb = freeMb(c);
        r.totalMb = totalMb(c);
        r.freedMb = Math.max(0, r.freeMb - before);
        return r;
    }

    /** The heaviest running apps, e.g. "Chrome 140 MB". */
    static List<String> heaviest(Context c, int n) {
        List<String> out = new ArrayList<String>();
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            PackageManager pm = c.getPackageManager();
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) return out;
            final List<Object[]> rows = new ArrayList<Object[]>();
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                Debug.MemoryInfo[] mi = am.getProcessMemoryInfo(new int[]{p.pid});
                int mb = mi.length > 0 ? mi[0].getTotalPss() / 1024 : 0;
                String label = p.processName;
                try {
                    label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p.pkgList[0], 0)));
                } catch (Exception ignored) {
                }
                rows.add(new Object[]{label, mb});
            }
            Collections.sort(rows, new Comparator<Object[]>() {
                public int compare(Object[] a, Object[] b) {
                    return (Integer) b[1] - (Integer) a[1];
                }
            });
            for (int i = 0; i < rows.size() && i < n; i++) {
                out.add(rows.get(i)[0] + " " + rows.get(i)[1] + " MB");
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }
}
