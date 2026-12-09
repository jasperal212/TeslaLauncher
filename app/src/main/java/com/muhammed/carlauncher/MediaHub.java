package com.muhammed.carlauncher;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.provider.Settings;
import android.view.KeyEvent;

import java.util.List;

/**
 * Now-playing info and controls for whatever plays on the unit (phone over Bluetooth, USB, apps).
 * Uses media sessions (needs notification access) and falls back to the old music broadcasts and key events.
 */
class MediaHub {

    private final Context ctx;
    private String title = "";
    private String artist = "";
    private boolean playing = false;
    private boolean sessionSeen = false;
    private Bitmap art;
    private long broadcastTime = 0;

    private final BroadcastReceiver legacy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (i == null) return;
            String t = i.getStringExtra("track");
            String a = i.getStringExtra("artist");
            if (t != null && t.length() > 0) title = t;
            if (a != null) artist = a;
            if (i.hasExtra("playing")) playing = i.getBooleanExtra("playing", playing);
            broadcastTime = System.currentTimeMillis();
        }
    };

    MediaHub(Context ctx) {
        this.ctx = ctx;
        IntentFilter f = new IntentFilter();
        f.addAction("com.android.music.metachanged");
        f.addAction("com.android.music.playstatechanged");
        f.addAction("com.android.music.playbackcomplete");
        try {
            ctx.registerReceiver(legacy, f);
        } catch (RuntimeException ignored) {
        }
    }

    void release() {
        try {
            ctx.unregisterReceiver(legacy);
        } catch (RuntimeException ignored) {
        }
    }

    boolean hasAccess() {
        String s = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(ctx.getPackageName());
    }

    String title() { return title; }
    String artist() { return artist; }
    boolean playing() { return playing; }
    Bitmap art() { return art; }

    /** Reads the active media session (cheap; call every ~2 s). */
    void poll() {
        sessionSeen = false;
        if (!hasAccess()) return;
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return;
            List<MediaController> list = msm.getActiveSessions(new ComponentName(ctx, MediaListener.class));
            MediaController pick = null;
            for (MediaController mc : list) {
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                    pick = mc;
                    break;
                }
                if (pick == null) pick = mc;
            }
            if (pick == null) return;
            sessionSeen = true;
            MediaMetadata md = pick.getMetadata();
            if (md != null) {
                String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (t != null) title = t;
                if (a != null) artist = a;
                art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            PlaybackState ps = pick.getPlaybackState();
            if (ps != null) playing = ps.getState() == PlaybackState.STATE_PLAYING;
        } catch (SecurityException e) {
            // access not granted yet
        } catch (RuntimeException ignored) {
        }
    }

    private MediaController controller() {
        if (!hasAccess()) return null;
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> list = msm.getActiveSessions(new ComponentName(ctx, MediaListener.class));
            for (MediaController mc : list) {
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) return mc;
            }
            return list.isEmpty() ? null : list.get(0);
        } catch (RuntimeException e) {
            return null;
        }
    }

    void next() { send(KeyEvent.KEYCODE_MEDIA_NEXT); }
    void previous() { send(KeyEvent.KEYCODE_MEDIA_PREVIOUS); }
    void playPause() { send(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); }

    private void send(int code) {
        MediaController mc = controller();
        if (mc != null && Unit.isMtc(ctx)) {
            PlaybackState now = mc.getPlaybackState();
            if (now == null || now.getState() != PlaybackState.STATE_PLAYING) mc = null; // phone: use the unit
        }
        if (mc != null) {
            try {
                MediaController.TransportControls tc = mc.getTransportControls();
                if (code == KeyEvent.KEYCODE_MEDIA_NEXT) { tc.skipToNext(); return; }
                if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) { tc.skipToPrevious(); return; }
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) tc.pause(); else tc.play();
                return;
            } catch (RuntimeException ignored) {
            }
        }
        Unit.media(ctx, code);
    }

    /** Text line for the player strip. */
    String line() {
        if (title.length() == 0) {
            return "\uD83C\uDFB5";
        }
        return artist.length() > 0 ? title + "  -  " + artist : title;
    }
}
