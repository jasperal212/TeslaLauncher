package com.muhammed.carlauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.IBinder;
import android.os.Parcel;
import android.provider.Settings;
import android.view.KeyEvent;

import java.io.File;

/**
 * Talks to a Microntek (MTCE) head unit. The volume is set through the unit's "av_volume=" parameter and
 * the phone's music is controlled through the unit's own Bluetooth service. The method follows open source
 * projects for these units (RK3066-Headunit-service, MtcDialer, ediabaslib); verify it on the real unit.
 */
final class Unit {
    private static final String BT_PACKAGE = "android.microntek.mtcser";
    private static final String BT_TOKEN = "android.microntek.mtcser.BTServiceInf";
    private static final String[] BT_APPS = {"com.microntek.btmusic", "com.microntek.btMusic", "com.microntek.bluetooth"};

    private static IBinder bt;
    private static int btApi = 0;

    private static final ServiceConnection BT_CONNECTION = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder service) {
            bt = service;
            if (name.getClassName().endsWith("BTSerialService")) btApi = 1;
            else if (btApi == 0) btApi = 2;
            transact(1); // init
        }

        public void onServiceDisconnected(ComponentName name) {
            bt = null;
        }
    };

    private Unit() {
    }

    static boolean isMtc(Context c) {
        for (String p : new String[]{"com.microntek.bluetooth", "com.microntek.radio", "com.microntek.music", BT_PACKAGE}) {
            try {
                c.getPackageManager().getPackageInfo(p, 0);
                return true;
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        return false;
    }

    /** Connects to the unit's Bluetooth service once, at app start. */
    static void connectBluetooth(Context c) {
        if (!isMtc(c)) return;
        try {
            for (ApplicationInfo a : c.getPackageManager().getInstalledApplications(0)) {
                if (a.packageName.contains("microntek") && a.publicSourceDir != null) {
                    btApi = Math.max(btApi, MtcMath.apiFromFileName(new File(a.publicSourceDir).getName()));
                }
            }
        } catch (RuntimeException ignored) {
        }
        for (String cls : new String[]{".BlueToothService", ".BTSerialService"}) {
            try {
                Intent i = new Intent().setComponent(new ComponentName(BT_PACKAGE, BT_PACKAGE + cls));
                if (c.getApplicationContext().bindService(i, BT_CONNECTION, Context.BIND_AUTO_CREATE)) return;
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static boolean transact(int code) {
        IBinder b = bt;
        if (b == null) return false;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(BT_TOKEN);
            boolean ok = b.transact(code, data, reply, 0);
            reply.readException();
            return ok;
        } catch (Exception e) {
            return false;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /** One step up or down. Returns a short text to show, or null when Android shows its own bar. */
    static String volume(Context c, boolean up, boolean useUnit) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (!useUnit) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
            return null;
        }
        int max = Settings.System.getInt(c.getContentResolver(), "cfg_maxvolume=", 30);
        if (max <= 0) max = 30;
        int level = Settings.System.getInt(c.getContentResolver(), "av_volume=", max / 3);
        level = Math.max(0, Math.min(max, level + (up ? 1 : -1)));
        try {
            Settings.System.putInt(c.getContentResolver(), "av_volume=", level);
        } catch (RuntimeException ignored) {
        }
        setParameters(c, "av_volume=" + MtcMath.realVolume(level, max));
        try { // also move the normal Android volume, so something changes even if the unit ignores av_volume
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        } catch (RuntimeException ignored) {
        }
        return "🔊 " + level + " / " + max;
    }

    private static void setParameters(Context c, String value) {
        try { // the unit's own manager, present only on these units
            Class<?> manager = Class.forName("android.microntek.CarManager");
            manager.getMethod("setParameters", String.class).invoke(manager.newInstance(), value);
            return;
        } catch (Exception ignored) {
        }
        ((AudioManager) c.getSystemService(Context.AUDIO_SERVICE)).setParameters(value);
    }

    /** Next / previous / play for the phone's music. */
    static void media(Context c, int androidKey) {
        int[] codes = MtcMath.btCodes(btApi);
        if (transact(androidKey == KeyEvent.KEYCODE_MEDIA_NEXT ? codes[2]
                : androidKey == KeyEvent.KEYCODE_MEDIA_PREVIOUS ? codes[1] : codes[0])) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, androidKey));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, androidKey));
    }

    /** For the diagnostics screen. */
    static String state() {
        return "MTC BT service: " + (bt == null ? "not connected" : "connected, API " + btApi);
    }

    /** The unit's own Bluetooth music screen, or null. */
    static Intent bluetoothApp(Context c) {
        for (String p : BT_APPS) {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) return i;
        }
        return null;
    }
}
