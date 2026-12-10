package com.muhammed.carlauncher;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/** Full-screen control centre: background, brightness, volume, map, shortcuts and car tools. */
class ControlPanel extends FrameLayout {

    private static final int TEXT = 0xFFF4F4F5;
    private static final int MUTED = 0xFF8E8E93;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final MainActivity host;
    private final float density;
    private TextView darkMapBtn;
    private TextView keepOnBtn;
    private TextView autoCpBtn;
    private SeekBar brightBar;
    private TextView volMethodBtn;

    ControlPanel(MainActivity host) {
        super(host);
        this.host = host;
        this.density = host.getResources().getDisplayMetrics().density;
        setBackgroundColor(0xF2101012);
        setClickable(true);
        build();
    }

    private void build() {
        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(10), dp(16), dp(10));
        addView(col, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(header, new LinearLayout.LayoutParams(MATCH, dp(52)));

        TextView title = new TextView(host);
        title.setText("\u2699");
        title.setTextColor(TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        header.addView(title, new LinearLayout.LayoutParams(0, MATCH, 1f));
        title.setGravity(Gravity.CENTER_VERTICAL);

        TextView close = btn("\u2716", new Runnable() {
            public void run() {
                host.closeControls();
            }
        });
        header.addView(close, new LinearLayout.LayoutParams(dp(120), MATCH));

        ScrollView sv = new ScrollView(host);
        col.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        LinearLayout c = new LinearLayout(host);
        c.setOrientation(LinearLayout.VERTICAL);
        sv.addView(c, new ViewGroup.LayoutParams(MATCH, WRAP));

        // ---- background
        c.addView(section("\uD83D\uDDBC"));
        c.addView(row(
                btn("\uD83D\uDEE3", new Runnable() { public void run() { host.chooseTheme("road"); } }),
                btn("\uD83C\uDF07", new Runnable() { public void run() { host.chooseTheme("sunset"); } }),
                btn("\uD83C\uDF0C", new Runnable() { public void run() { host.chooseTheme("night"); } }),
                btn("\uD83C\uDF11", new Runnable() { public void run() { host.chooseTheme("midnight"); } }),
                btn("\u26AB", new Runnable() { public void run() { host.chooseTheme("black"); } }),
                btn("\u26AA", new Runnable() { public void run() { host.chooseTheme("graphite"); } }),
                btn("\uD83D\uDD35", new Runnable() { public void run() { host.chooseTheme("blue"); } }),
                btn("\uD83D\uDCFA", new Runnable() { public void run() { host.chooseTheme("wallpaper"); } }),
                btn("\uD83D\uDC64", new Runnable() { public void run() { host.pickPhoto(); } })));

        // ---- brightness
        c.addView(section("\u2600"));
        brightBar = new SeekBar(host);
        brightBar.setMax(95);
        brightBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) host.setBrightness(p + 5, false);
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
                host.setBrightness(s.getProgress() + 5, true);
            }
        });
        c.addView(brightBar, new LinearLayout.LayoutParams(MATCH, dp(40)));
        c.addView(row(btn("Allow system brightness (if the slider does nothing)", new Runnable() {
            public void run() {
                host.allowSystemBrightness();
            }
        })));

        // ---- sound
        c.addView(section("\uD83D\uDD0A"));
        volMethodBtn = btn("", new Runnable() {
            public void run() {
                host.toggleVolumeMethod();
                refresh();
            }
        });
        c.addView(row(
                btn("\uD83D\uDD09", new Runnable() { public void run() { host.volume(false); } }),
                btn("\uD83D\uDD0A", new Runnable() { public void run() { host.volume(true); } }),
                volMethodBtn));

        // ---- map and screen
        c.addView(section("\uD83D\uDDFA"));
        darkMapBtn = btn("", new Runnable() {
            public void run() {
                host.toggleDarkMap();
                refresh();
            }
        });
        keepOnBtn = btn("", new Runnable() {
            public void run() {
                host.toggleKeepOn();
                refresh();
            }
        });
        autoCpBtn = btn("", new Runnable() {
            public void run() {
                host.toggleAutoCarPlay();
                refresh();
            }
        });
        c.addView(row(darkMapBtn, keepOnBtn, autoCpBtn));

        // ---- shortcuts
        c.addView(section("\uD83D\uDEE0"));
        c.addView(row(
                btn("\uD83D\uDCF6", new Runnable() { public void run() { host.openSystem(Settings.ACTION_WIFI_SETTINGS); } }),
                btBtn(),
                btn("\uD83D\uDCA1", new Runnable() { public void run() { host.openSystem(Settings.ACTION_DISPLAY_SETTINGS); } }),
                btn("\uD83C\uDF9A", new Runnable() { public void run() { host.openSystem(Settings.ACTION_SOUND_SETTINGS); } }),
                btn("\uD83D\uDD52", new Runnable() { public void run() { host.openSystem(Settings.ACTION_DATE_SETTINGS); } }),
                btn("\u2699", new Runnable() { public void run() { host.openSystem(Settings.ACTION_SETTINGS); } })));

        // ---- car tools
        c.addView(section("\uD83D\uDE97"));
        c.addView(row(
                btn("\uD83D\uDD22", new Runnable() { public void run() { host.askOdometer(); } }),
                btn("\uD83D\uDEE2", new Runnable() { public void run() { host.askOilInterval(); } }),
                btn("\uD83D\uDD14", new Runnable() { public void run() { host.testAlert(); } }),
                btn("\uD83D\uDDD1", new Runnable() { public void run() { host.clearEvents(); } }),
                btn("\uD83D\uDCCA", new Runnable() { public void run() { host.showDiagnostics(); } }),
                btn("\u2705", new Runnable() { public void run() { host.closeControls(); host.showSetup(); } })));

        // ---- more
        c.addView(section("\u2795"));
        c.addView(row(
                btn("\uD83D\uDEA8", new Runnable() { public void run() { host.askSpeedLimit(); } }),
                btn("\uD83D\uDE80", new Runnable() { public void run() { host.boost(); } }),
                btn("\uD83D\uDDFA", new Runnable() { public void run() { host.closeControls(); host.downloadOfflineMap(); } }),
                btn("\uD83C\uDFB5", new Runnable() { public void run() { host.askMediaAccess(); } }),
                btn("\uD83D\uDD12", new Runnable() { public void run() { host.homeLockDialog(); } })));
    }

    /** Refreshes toggle labels and slider positions each time the panel opens. */
    void refresh() {
        darkMapBtn.setText("\uD83C\uDF19 " + (host.isDarkMap() ? "\u2705" : "\u2796"));
        keepOnBtn.setText("\uD83D\uDD06 " + (host.isKeepOn() ? "\u2705" : "\u2796"));
        autoCpBtn.setText("\uD83D\uDCF1\uD83D\uDD0C " + (host.isAutoCarPlay() ? "\u2705" : "\u2796"));
        brightBar.setProgress(host.brightness() - 5);
        volMethodBtn.setText("\uD83C\uDF9B " + (host.usesUnitVolume() ? "MCU" : "Android"));
    }

    // ---- helpers

    private TextView section(String s) {
        TextView t = new TextView(host);
        t.setText(s);
        t.setTextColor(MUTED);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(4), dp(14), 0, dp(4));
        return t;
    }

    private LinearLayout row(View... items) {
        LinearLayout r = new LinearLayout(host);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(MATCH, dp(50)));
        for (View v : items) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MATCH, 1f);
            p.setMargins(dp(3), dp(3), dp(3), dp(3));
            r.addView(v, p);
        }
        return r;
    }

    private TextView btBtn() {
        TextView b = btn("", new Runnable() { public void run() { host.openSystem(Settings.ACTION_BLUETOOTH_SETTINGS); } });
        b.setCompoundDrawablesWithIntrinsicBounds(null, new BtIcon(dp(30)), null, null);
        b.setPadding(0, dp(7), 0, 0);
        return b;
    }

    private TextView btn(String label, final Runnable action) {
        TextView b = new TextView(host);
        b.setText(label);
        b.setTextColor(TEXT);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        b.setGravity(Gravity.CENTER);
        b.setMaxLines(2);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setClickable(true);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(0xFF3A3A42));
        s.addState(new int[]{}, rounded(0xFF26262B));
        b.setBackground(s);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                action.run();
            }
        });
        return b;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(12));
        return g;
    }

    private int dp(int v) {
        return (int) (v * density + 0.5f);
    }
}
