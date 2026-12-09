package com.muhammed.carlauncher;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.List;

/**
 * iPhone-style pull-down curtain: swipe down from the top edge of the screen.
 * Quick tiles, brightness and volume sliders, music player and the latest car alerts.
 * Swipe up, tap the dark area, or press Back to close.
 */
class Curtain extends FrameLayout {

    private static final int TEXT = 0xFFFFFFFF;
    private static final int MUTED = 0xFF9A9AA2;
    private static final int TILE = 0xFF2E2E33;
    private static final int ACCENT = 0xFF3E6AE1;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final MainActivity host;
    private final float density;
    private final LinearLayout sheet;
    private TextView tDark, tKeep, tObd, tTitle, tPlay;
    private SeekBar bright;
    private LinearLayout alerts;
    private float downY;
    private boolean open = false;

    Curtain(MainActivity host) {
        super(host);
        this.host = host;
        this.density = host.getResources().getDisplayMetrics().density;
        setBackgroundColor(0x99000000);
        setClickable(true);
        setVisibility(GONE);
        setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                close();
            }
        });

        sheet = new LinearLayout(host);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setPadding(dp(18), dp(14), dp(18), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF01B1B1F);
        bg.setCornerRadii(new float[]{0, 0, 0, 0, dp(28), dp(28), dp(28), dp(28)});
        sheet.setBackground(bg);
        addView(sheet, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP));
        build();
    }

    private void build() {
        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.HORIZONTAL);
        sheet.addView(body, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- left: tiles
        LinearLayout tiles = new LinearLayout(host);
        tiles.setOrientation(LinearLayout.VERTICAL);
        body.addView(tiles, new LinearLayout.LayoutParams(0, WRAP, 1.25f));

        LinearLayout r1 = tileRow();
        r1.addView(icon("\uD83D\uDCF6", new Runnable() { public void run() { host.openSystem(Settings.ACTION_WIFI_SETTINGS); } }), tileLp());
        TextView bt = icon("", new Runnable() { public void run() { host.openSystem(Settings.ACTION_BLUETOOTH_SETTINGS); } });
        bt.setCompoundDrawablesWithIntrinsicBounds(null, new BtIcon(dp(40)), null, null);
        bt.setPadding(0, dp(18), 0, 0);
        r1.addView(bt, tileLp());
        tDark = icon("\uD83C\uDF19", new Runnable() { public void run() { host.toggleDarkMap(); refresh(); } });
        r1.addView(tDark, tileLp());
        tKeep = icon("\uD83D\uDD06", new Runnable() { public void run() { host.toggleKeepOn(); refresh(); } });
        r1.addView(tKeep, tileLp());
        tiles.addView(r1);

        LinearLayout r2 = tileRow();
        r2.addView(icon("\uD83D\uDE80", new Runnable() { public void run() { host.boost(); } }), tileLp());
        tObd = icon("\uD83D\uDD27", new Runnable() { public void run() { host.toggleObd(); refresh(); } });
        r2.addView(tObd, tileLp());
        r2.addView(icon("\uD83D\uDCF1", new Runnable() { public void run() { close(); host.openCarPlay(false); } }), tileLp());
        r2.addView(icon("\u2699", new Runnable() { public void run() { close(); host.openControls(); } }), tileLp());
        tiles.addView(r2);

        LinearLayout r3 = tileRow();
        r3.addView(icon("\uD83D\uDEA8", new Runnable() { public void run() { host.askSpeedLimit(); } }), tileLp());
        r3.addView(icon("\uD83D\uDDFA", new Runnable() { public void run() { close(); host.downloadOfflineMap(); } }), tileLp());
        r3.addView(icon("\uD83D\uDCCA", new Runnable() { public void run() { close(); host.showDiagnostics(); } }), tileLp());
        r3.addView(icon("\uD83D\uDD12", new Runnable() { public void run() { close(); host.homeLockDialog(); } }), tileLp());
        tiles.addView(r3);

        // ---- right: player + sliders
        LinearLayout right = new LinearLayout(host);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        rlp.setMargins(dp(14), 0, 0, 0);
        body.addView(right, rlp);

        LinearLayout player = new LinearLayout(host);
        player.setOrientation(LinearLayout.VERTICAL);
        player.setPadding(dp(14), dp(10), dp(14), dp(10));
        player.setBackground(rounded(TILE, 20));
        right.addView(player, new LinearLayout.LayoutParams(MATCH, WRAP));
        tTitle = new TextView(host);
        tTitle.setTextColor(TEXT);
        tTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tTitle.setSingleLine(true);
        tTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tTitle.setClickable(true);
        tTitle.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                host.askMediaAccess();
            }
        });
        player.addView(tTitle);
        LinearLayout pr = new LinearLayout(host);
        pr.setOrientation(LinearLayout.HORIZONTAL);
        pr.setGravity(Gravity.CENTER);
        player.addView(pr, new LinearLayout.LayoutParams(MATCH, dp(46)));
        pr.addView(small("\u23EE", new Runnable() { public void run() { host.media().previous(); } }), smallLp());
        tPlay = small("\u25B6", new Runnable() { public void run() { host.media().playPause(); } });
        pr.addView(tPlay, smallLp());
        pr.addView(small("\u23ED", new Runnable() { public void run() { host.media().next(); } }), smallLp());

        right.addView(label("\u2600"));
        bright = new SeekBar(host);
        bright.setMax(95);
        bright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { if (u) host.setBrightness(p + 5, false); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { host.setBrightness(s.getProgress() + 5, true); }
        });
        right.addView(bright, new LinearLayout.LayoutParams(MATCH, dp(36)));

        LinearLayout vr = new LinearLayout(host);
        vr.setOrientation(LinearLayout.HORIZONTAL);
        vr.addView(small("\uD83D\uDD09", new Runnable() { public void run() { host.volume(false); } }), smallLp());
        vr.addView(small("\uD83D\uDD0A", new Runnable() { public void run() { host.volume(true); } }), smallLp());
        right.addView(vr, new LinearLayout.LayoutParams(MATCH, dp(52)));

        // ---- alerts
        TextView at = label("\uD83D\uDD14");
        at.setPadding(dp(4), dp(10), 0, dp(2));
        sheet.addView(at);
        alerts = new LinearLayout(host);
        alerts.setOrientation(LinearLayout.VERTICAL);
        sheet.addView(alerts, new LinearLayout.LayoutParams(MATCH, WRAP));

        View handle = new View(host);
        handle.setBackground(rounded(0xFF5A5A62, 3));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(60), dp(5));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.setMargins(0, dp(8), 0, dp(4));
        sheet.addView(handle, hl);
    }

    void refresh() {
        setActive(tDark, host.isDarkMap());
        setActive(tKeep, host.isKeepOn());
        setActive(tObd, host.obdRunning());
        MediaHub m = host.media();
        tTitle.setText(m.line());
        tPlay.setText(m.playing() ? "\u23F8" : "\u25B6");
        bright.setProgress(host.brightness() - 5);
        alerts.removeAllViews();
        List<EventStore.Event> list = host.recentEvents(3);
        if (list.isEmpty()) alerts.addView(line("\u2705", MUTED));
        for (EventStore.Event e : list) {
            alerts.addView(line(e.text, e.severity >= 2 ? 0xFFFF6B70 : (e.severity == 1 ? 0xFFFFB020 : TEXT)));
        }
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        if (open) return;
        open = true;
        refresh();
        setVisibility(VISIBLE);
        sheet.setTranslationY(-dp(600));
        sheet.animate().translationY(0).setDuration(220).start();
        setAlpha(0f);
        animate().alpha(1f).setDuration(200).start();
    }

    void close() {
        if (!open) return;
        open = false;
        sheet.animate().translationY(-sheet.getHeight()).setDuration(180).start();
        animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
            public void run() {
                if (!open) setVisibility(GONE);
            }
        }).start();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) downY = e.getY();
        if (e.getAction() == MotionEvent.ACTION_MOVE && downY - e.getY() > dp(60)) {
            close();
            return true;
        }
        return false;
    }

    // ---- helpers

    private void setActive(TextView t, boolean on) {
        t.setBackground(rounded(on ? ACCENT : TILE, 18));
    }

    private LinearLayout tileRow() {
        LinearLayout r = new LinearLayout(host);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(MATCH, dp(86)));
        return r;
    }

    private LinearLayout.LayoutParams tileLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MATCH, 1f);
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        return p;
    }

    private TextView tile(String label, final Runnable action) {
        TextView t = new TextView(host);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(TILE, 18));
        t.setClickable(true);
        t.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                action.run();
            }
        });
        return t;
    }

    private TextView icon(String emoji, Runnable action) {
        TextView t = tile(emoji, action);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        return t;
    }

    private TextView small(String label, Runnable action) {
        TextView t = tile(label, action);
        t.setBackground(rounded(0xFF3B3B42, 14));
        return t;
    }

    private LinearLayout.LayoutParams smallLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MATCH, 1f);
        p.setMargins(dp(3), dp(4), dp(3), dp(2));
        return p;
    }

    private TextView label(String s) {
        TextView t = new TextView(host);
        t.setText(s);
        t.setTextColor(MUTED);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(4), dp(8), 0, 0);
        return t;
    }

    private TextView line(String s, int color) {
        TextView t = new TextView(host);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(4), dp(2), 0, dp(2));
        return t;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private int dp(int v) {
        return (int) (v * density + 0.5f);
    }
}
