package com.muhammed.carlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.os.SystemClock;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Top-down white Honda Accord (2007 sedan) drawn with plain canvas shapes: no images, very light.
 * Open doors / hood / trunk / fuel cap show in red, windows that are down in blue, lights glow,
 * turn signals blink, an unbuckled driver seat shows red. The car faces up; left = driver (LHD).
 */
public class CarView extends View {

    static final String[] DOOR_KEYS = {"door_fl", "door_fr", "door_rl", "door_rr"};
    static final String[] DOOR_NAMES = {"باب السائق", "باب الراكب", "الباب الخلفي اليسار", "الباب الخلفي اليمين"};
    static final String[] WIN_KEYS = {"window_fl", "window_fr", "window_rl", "window_rr"};
    static final String[] WIN_NAMES = {"شباك السائق", "شباك الراكب", "الشباك الخلفي اليسار", "الشباك الخلفي اليمين"};

    private static final int BODY = 0xFFF4F5F7;
    private static final int BODY_SHADE = 0xFFD9DBE0;
    private static final int GLASS = 0xFF2B3038;
    private static final int OPEN = 0xFFFF4D52;
    private static final int WIN_DOWN = 0xFF4C8DFF;
    private static final int OUTLINE = 0xFF9A9CA3;
    private static final int AMBER = 0xFFFFB020;

    private final boolean[] door = new boolean[4];
    private final boolean[] win = new boolean[4];
    private boolean hood, trunk, lights, fuelCap, belt, sigL, sigR, highBeam, brake;
    private boolean blinkOn;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();
    private final Runnable blinker = new Runnable() {
        public void run() {
            blinkOn = !blinkOn;
            invalidate();
            if (sigL || sigR) postDelayed(this, 450);
        }
    };

    public CarView(Context context) {
        super(context);
    }

    /** @return true if any door, the hood or the trunk is open */
    boolean anyOpen() {
        for (boolean b : door) if (b) return true;
        return hood || trunk;
    }

    /**
     * Updates one part of the car.
     * @return a readable event text, or null if the key is unknown
     */
    String set(String key, boolean on) {
        if (key == null) return null;
        for (int i = 0; i < 4; i++) {
            if (key.equals(DOOR_KEYS[i])) {
                door[i] = on;
                invalidate();
                return "\uD83D\uDEAA " + DOOR_NAMES[i] + (on ? " انفتح" : " تسكر");
            }
            if (key.equals(WIN_KEYS[i])) {
                win[i] = on;
                invalidate();
                return "\uD83D\uDD32 " + WIN_NAMES[i] + (on ? " نزل" : " طلع");
            }
        }
        String text = null;
        if (key.equals("hood")) {
            hood = on;
            text = "\uD83D\uDE97 الكبوت " + (on ? "مفتوح" : "مسكر");
        } else if (key.equals("trunk")) {
            trunk = on;
            text = "\uD83D\uDCBC الصندوق " + (on ? "مفتوح" : "مسكر");
        } else if (key.equals("lights")) {
            lights = on;
            text = "\uD83D\uDCA1 الأضواء " + (on ? "شغالة" : "طافية");
        } else if (key.equals("highbeam")) {
            highBeam = on;
            text = "\uD83D\uDD26 الضو العالي " + (on ? "شغال" : "طافي");
        } else if (key.equals("fuelcap")) {
            fuelCap = on;
            text = "\u26FD غطا البنزين " + (on ? "مفتوح" : "مسكر");
        } else if (key.equals("seatbelt")) {
            belt = on; // on = driver belt NOT fastened
            text = on ? "\u26A0 حزام السائق مو مربوط" : "\u2705 حزام السائق مربوط";
        } else if (key.equals("handbrake")) {
            brake = on;
            text = "\uD83C\uDD7F فرامل اليد " + (on ? "مشدودة" : "مفكوكة");
        } else if (key.equals("signal_hazard")) {
            sigL = on;
            sigR = on;
            removeCallbacks(blinker);
            if (on) post(blinker);
            text = "\u26A0";
        } else if (key.equals("signal_left") || key.equals("signal_right")) {
            if (key.equals("signal_left")) sigL = on; else sigR = on;
            removeCallbacks(blinker);
            if (sigL || sigR) post(blinker);
            text = key.equals("signal_left") ? "\u2B05" : "\u27A1";
        } else {
            return null;
        }
        invalidate();
        return text;
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(blinker);
        super.onDetachedFromWindow();
    }

    private Shader roadShader;
    private float roadShaderH;
    private float speedKmh = 0f;
    private float roadOffset = 0f;
    private long lastFrame = 0;
    private final Matrix tilt = new Matrix();

    /** Speed of the car; the road under it scrolls faster as the speed goes up. */
    void setSpeed(int kmh) {
        boolean wasStill = speedKmh < 1f;
        speedKmh = kmh;
        if (wasStill && kmh >= 1) {
            lastFrame = 0;
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        long now = SystemClock.uptimeMillis();
        if (lastFrame != 0) roadOffset += speedKmh * 0.9f * (now - lastFrame) / 1000f * (h / 300f);
        lastFrame = now;

        // view from behind and above: the far end (top) is narrower and a little higher
        float[] src = {0, 0, w, 0, w, h, 0, h};
        float[] dst = {w * 0.14f, h * 0.12f, w * 0.86f, h * 0.12f, w, h, 0, h};
        tilt.setPolyToPoly(src, 0, dst, 0, 4);
        c.save();
        c.concat(tilt);
        drawRoad(c, w, h);
        drawCar(c);
        c.restore();

        if (speedKmh >= 1f) postInvalidateDelayed(100); // light: 10 frames a second while driving
        else lastFrame = 0;
    }

    private void drawRoad(Canvas c, float w, float h) {
        p.setStyle(Paint.Style.FILL);
        if (roadShader == null || roadShaderH != h) {
            roadShader = new LinearGradient(0, 0, 0, h, 0xFF101217, 0xFF23262D, Shader.TileMode.CLAMP);
            roadShaderH = h;
        }
        p.setShader(roadShader);
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setColor(0xFFE9EAEE); // solid edge lines
        c.drawRect(w * 0.035f, 0, w * 0.05f, h, p);
        c.drawRect(w * 0.95f, 0, w * 0.965f, h, p);
        float dash = h * 0.12f, period = h * 0.24f;
        float off = roadOffset % period;
        p.setColor(0xB0FFFFFF); // dashed lane lines, moving down
        for (float y = -period + off; y < h; y += period) {
            c.drawRect(w * 0.19f, y, w * 0.205f, y + dash, p);
            c.drawRect(w * 0.795f, y, w * 0.81f, y + dash, p);
        }
    }

    private void drawCar(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float cl = h * 0.60f;                 // car length (shorter, so the car does not look stretched)
        float cw = Math.min(w * 0.50f, cl / 2.15f); // car width
        cl = Math.min(cl, cw * 2.15f);
        float cx = w / 2f;
        float top = (h - cl) / 2f + h * 0.02f;
        float left = cx - cw / 2f;
        float right = cx + cw / 2f;
        float bottom = top + cl;

        // ground shadow
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x44000000);
        r.set(left - cw * 0.04f, top + cl * 0.03f, right + cw * 0.04f, bottom + cl * 0.02f);
        c.drawRoundRect(r, cw * 0.4f, cw * 0.4f, p);

        // head-light beams
        if (lights) {
            p.setColor(highBeam ? 0x33BFD7FF : 0x33FFE9A0);
            for (int s = -1; s <= 1; s += 2) {
                path.reset();
                float x0 = cx + s * cw * 0.33f;
                path.moveTo(x0 - cw * 0.08f, top + cl * 0.02f);
                path.lineTo(x0 + cw * 0.08f, top + cl * 0.02f);
                path.lineTo(x0 + s * cw * 0.45f + cw * 0.18f, top - cl * 0.10f);
                path.lineTo(x0 + s * cw * 0.45f - cw * 0.18f, top - cl * 0.10f);
                path.close();
                c.drawPath(path, p);
            }
        }

        // wheels
        p.setColor(0xFF111114);
        float wl = cl * 0.15f;
        float wwid = cw * 0.11f;
        float[] wy = {top + cl * 0.13f, top + cl * 0.74f};
        for (float y : wy) {
            r.set(left - wwid * 0.55f, y, left + wwid * 0.6f, y + wl);
            c.drawRoundRect(r, wwid * 0.4f, wwid * 0.4f, p);
            r.set(right - wwid * 0.6f, y, right + wwid * 0.55f, y + wl);
            c.drawRoundRect(r, wwid * 0.4f, wwid * 0.4f, p);
        }

        // body
        path.reset();
        path.moveTo(cx, top);
        path.cubicTo(right - cw * 0.05f, top, right + cw * 0.01f, top + cl * 0.05f, right, top + cl * 0.20f);
        path.lineTo(right, top + cl * 0.80f);
        path.cubicTo(right, top + cl * 0.95f, right - cw * 0.08f, bottom, cx, bottom);
        path.cubicTo(left + cw * 0.08f, bottom, left, top + cl * 0.95f, left, top + cl * 0.80f);
        path.lineTo(left, top + cl * 0.20f);
        path.cubicTo(left - cw * 0.01f, top + cl * 0.05f, left + cw * 0.05f, top, cx, top);
        path.close();
        for (int k = 7; k >= 1; k--) { // thickness of the body (side of the car)
            c.save();
            c.translate(0, k * cw * 0.014f);
            p.setColor(k > 4 ? 0xFF8E929B : 0xFFB3B7BF);
            c.drawPath(path, p);
            c.restore();
        }
        p.setShader(new LinearGradient(left, 0, right, 0,
                new int[]{0xFFCFD2D9, 0xFFFFFFFF, 0xFFCFD2D9}, null, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, cw * 0.012f));
        p.setColor(OUTLINE);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);

        // hood and trunk panels
        p.setColor(hood ? OPEN : BODY_SHADE);
        r.set(left + cw * 0.10f, top + cl * 0.04f, right - cw * 0.10f, top + cl * 0.30f);
        c.drawRoundRect(r, cw * 0.18f, cw * 0.18f, p);
        p.setColor(trunk ? OPEN : BODY_SHADE);
        r.set(left + cw * 0.10f, top + cl * 0.80f, right - cw * 0.10f, bottom - cl * 0.03f);
        c.drawRoundRect(r, cw * 0.18f, cw * 0.18f, p);

        // glass: windscreen, roof, rear window
        p.setColor(GLASS);
        path.reset();
        path.moveTo(left + cw * 0.12f, top + cl * 0.31f);
        path.lineTo(right - cw * 0.12f, top + cl * 0.31f);
        path.lineTo(right - cw * 0.05f, top + cl * 0.42f);
        path.lineTo(left + cw * 0.05f, top + cl * 0.42f);
        path.close();
        c.drawPath(path, p);
        path.reset();
        path.moveTo(left + cw * 0.05f, top + cl * 0.68f);
        path.lineTo(right - cw * 0.05f, top + cl * 0.68f);
        path.lineTo(right - cw * 0.13f, top + cl * 0.79f);
        path.lineTo(left + cw * 0.13f, top + cl * 0.79f);
        path.close();
        c.drawPath(path, p);
        p.setColor(0xFFE9EBEE);
        r.set(left + cw * 0.06f, top + cl * 0.43f, right - cw * 0.06f, top + cl * 0.67f);
        c.drawRect(r, p);

        // seats (driver seat turns red when the belt is not fastened)
        p.setColor(belt ? OPEN : 0xFFB8BBC2);
        r.set(left + cw * 0.14f, top + cl * 0.46f, left + cw * 0.42f, top + cl * 0.55f);
        c.drawRoundRect(r, cw * 0.05f, cw * 0.05f, p);
        p.setColor(0xFFB8BBC2);
        r.set(right - cw * 0.42f, top + cl * 0.46f, right - cw * 0.14f, top + cl * 0.55f);
        c.drawRoundRect(r, cw * 0.05f, cw * 0.05f, p);
        r.set(left + cw * 0.14f, top + cl * 0.57f, right - cw * 0.14f, top + cl * 0.65f);
        c.drawRoundRect(r, cw * 0.05f, cw * 0.05f, p);

        // doors: front doors y 0.31..0.54, rear doors 0.54..0.72
        float[] dy0 = {top + cl * 0.43f, top + cl * 0.43f, top + cl * 0.56f, top + cl * 0.56f};
        float[] dy1 = {top + cl * 0.56f, top + cl * 0.56f, top + cl * 0.69f, top + cl * 0.69f};
        p.setStrokeWidth(Math.max(1.5f, cw * 0.012f));
        for (int i = 0; i < 4; i++) {
            boolean isLeft = (i % 2 == 0);
            float x = isLeft ? left : right;
            float dir = isLeft ? -1f : 1f;
            if (door[i]) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xAAFF4D52);
                path.reset();
                path.moveTo(x, dy0[i]);
                path.lineTo(x + dir * cw * 0.34f, dy0[i] - (dy1[i] - dy0[i]) * 0.35f);
                path.lineTo(x + dir * cw * 0.34f, dy1[i] - (dy1[i] - dy0[i]) * 0.35f);
                path.lineTo(x, dy1[i]);
                path.close();
                c.drawPath(path, p);
                p.setStyle(Paint.Style.STROKE);
                p.setColor(OPEN);
                c.drawPath(path, p);
            } else {
                p.setStyle(Paint.Style.STROKE);
                p.setColor(OUTLINE);
                c.drawLine(x, dy0[i], x + dir * cw * 0.0f + (isLeft ? cw * 0.10f : -cw * 0.10f), dy0[i], p);
                c.drawLine(x, dy1[i], x + (isLeft ? cw * 0.10f : -cw * 0.10f), dy1[i], p);
            }
            if (win[i]) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(WIN_DOWN);
                float bx = isLeft ? left + cw * 0.02f : right - cw * 0.06f;
                r.set(bx, dy0[i] + (dy1[i] - dy0[i]) * 0.12f, bx + cw * 0.04f, dy1[i] - (dy1[i] - dy0[i]) * 0.12f);
                c.drawRoundRect(r, cw * 0.02f, cw * 0.02f, p);
            }
        }
        p.setStyle(Paint.Style.FILL);

        // mirrors
        p.setColor(BODY_SHADE);
        r.set(left - cw * 0.10f, top + cl * 0.35f, left + cw * 0.02f, top + cl * 0.40f);
        c.drawRoundRect(r, cw * 0.03f, cw * 0.03f, p);
        r.set(right - cw * 0.02f, top + cl * 0.35f, right + cw * 0.10f, top + cl * 0.40f);
        c.drawRoundRect(r, cw * 0.03f, cw * 0.03f, p);

        // fuel cap (right rear quarter panel)
        p.setColor(fuelCap ? OPEN : 0xFFB0B3BA);
        c.drawCircle(right - cw * 0.07f, top + cl * 0.76f, cw * (fuelCap ? 0.07f : 0.045f), p);

        // head / tail lights
        p.setColor(lights ? 0xFFFFF2B0 : 0xFFCFD3DA);
        r.set(left + cw * 0.05f, top + cl * 0.015f, left + cw * 0.27f, top + cl * 0.065f);
        c.drawRoundRect(r, cw * 0.03f, cw * 0.03f, p);
        r.set(right - cw * 0.27f, top + cl * 0.015f, right - cw * 0.05f, top + cl * 0.065f);
        c.drawRoundRect(r, cw * 0.03f, cw * 0.03f, p);
        p.setColor(lights || brake ? 0xFFFF3B3B : 0xFFA03030);
        r.set(left + cw * 0.04f, bottom - cl * 0.065f, left + cw * 0.27f, bottom - cl * 0.02f);
        c.drawRoundRect(r, cw * 0.03f, cw * 0.03f, p);
        r.set(right - cw * 0.27f, bottom - cl * 0.065f, right - cw * 0.04f, bottom - cl * 0.02f);
        c.drawRoundRect(r, cw * 0.03f, cw * 0.03f, p);

        // grille
        p.setColor(0xFF2A2D33);
        r.set(cx - cw * 0.18f, top + cl * 0.008f, cx + cw * 0.18f, top + cl * 0.045f);
        c.drawRoundRect(r, cw * 0.03f, cw * 0.03f, p);

        // turn signals (blink)
        if (blinkOn) {
            p.setColor(AMBER);
            if (sigL) {
                c.drawCircle(left - cw * 0.06f, top + cl * 0.05f, cw * 0.05f, p);
                c.drawCircle(left - cw * 0.06f, bottom - cl * 0.05f, cw * 0.05f, p);
            }
            if (sigR) {
                c.drawCircle(right + cw * 0.06f, top + cl * 0.05f, cw * 0.05f, p);
                c.drawCircle(right + cw * 0.06f, bottom - cl * 0.05f, cw * 0.05f, p);
            }
        }
    }
}
