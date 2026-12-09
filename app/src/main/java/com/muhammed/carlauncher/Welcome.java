package com.muhammed.carlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.SystemClock;
import android.view.View;

/**
 * Welcome screen when the car starts (about 6.5 seconds): light beams, a blue ring that draws itself,
 * the MZ CARS logo, the greeting, and a soft chord with bell notes.
 */
class Welcome extends View {
    private static final long LENGTH = 6500;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private long start;
    private AudioTrack track;

    Welcome(Context c) {
        super(c);
        setVisibility(GONE);
        setClickable(false); // never blocks touches: the app works at once while the welcome plays
        setFocusable(false);
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        return false;
    }

    void play() {
        start = SystemClock.uptimeMillis();
        setVisibility(VISIBLE);
        bringToFront();
        invalidate();
        chime();
    }

    private static float part(float t, float from, float to) {
        return Math.max(0f, Math.min(1f, (t - from) / (to - from)));
    }

    @Override
    protected void onDraw(Canvas c) {
        float t = (SystemClock.uptimeMillis() - start) / (float) LENGTH;
        if (t >= 1f) {
            setVisibility(GONE);
            release();
            return;
        }
        int w = getWidth(), h = getHeight();
        float out = 1f - part(t, 0.86f, 1f); // everything fades away at the end
        int bg = (int) (255 * Math.min(1f, out * 2f));
        c.drawColor((bg << 24) | 0x05070C);
        float cx = w / 2f, cy = h * 0.42f;
        float r = h * 0.2f;

        // soft blue glow behind the logo
        float glow = part(t, 0.1f, 0.4f) * out;
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, r * 2.6f, (int) (90 * glow) << 24 | 0x2E6BFF, 0, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 2.6f, p);
        p.setShader(null);

        // two headlight beams that meet in the middle
        float beam = part(t, 0.0f, 0.22f);
        int ba = (int) (255 * out * (1f - part(t, 0.22f, 0.5f) * 0.6f));
        p.setShader(new LinearGradient(0, 0, cx, 0, new int[]{0, 0xFFFFFFFF}, null, Shader.TileMode.CLAMP));
        p.setAlpha(ba);
        c.drawRect(0, cy - h * 0.004f, cx * beam, cy + h * 0.004f, p);
        p.setShader(new LinearGradient(cx, 0, w, 0, new int[]{0xFFFFFFFF, 0}, null, Shader.TileMode.CLAMP));
        p.setAlpha(ba);
        c.drawRect(w - cx * beam, cy - h * 0.004f, w, cy + h * 0.004f, p);
        p.setShader(null);

        // ring that draws itself
        float ring = part(t, 0.15f, 0.5f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(h * 0.012f);
        p.setColor(0xFF3E8BFF);
        p.setAlpha((int) (255 * out));
        oval.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(oval, -90, 360 * ring, false, p);

        // MZ
        float logo = part(t, 0.3f, 0.5f);
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(0xFFFFFFFF);
        p.setAlpha((int) (255 * logo * out));
        p.setTextSize(r * (0.95f + 0.1f * logo));
        c.drawText("MZ", cx, cy + r * 0.34f, p);

        // CARS, letters spread apart
        float cars = part(t, 0.42f, 0.62f);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        p.setTextSize(h * 0.05f);
        if (Build_SDK() >= 21) p.setLetterSpacing(0.5f - 0.3f * cars);
        p.setAlpha((int) (230 * cars * out));
        c.drawText("CARS", cx, cy + r + h * 0.1f, p);
        if (Build_SDK() >= 21) p.setLetterSpacing(0f);

        // greeting
        float hello = part(t, 0.58f, 0.78f);
        p.setTextSize(h * 0.075f);
        p.setColor(0xFFBFD6FF);
        p.setAlpha((int) (255 * hello * out));
        c.drawText("أهلاً محمد", cx, cy + r + h * 0.24f - 6 * h * 0.01f * (1f - hello), p);

        // light line sweeping under everything
        float x = -w + 3f * w * part(t, 0.3f, 0.85f);
        p.setShader(new LinearGradient(x - w / 3f, 0, x + w / 3f, 0,
                new int[]{0, 0xFF3E8BFF, 0}, null, Shader.TileMode.CLAMP));
        p.setAlpha((int) (255 * out));
        p.setStyle(Paint.Style.FILL);
        c.drawRect(0, h * .9f, w, h * .905f, p);
        p.setShader(null);

        invalidate();
    }

    private static int Build_SDK() {
        return android.os.Build.VERSION.SDK_INT;
    }

    private void release() {
        try {
            if (track != null) track.release();
        } catch (RuntimeException ignored) {
        }
        track = null;
    }

    /** About 5.5 seconds: a soft low chord that swells, then bell notes, then a bright final chord. */
    private void chime() {
        try {
            final int rate = 22050;
            float[] mix = new float[rate * 55 / 10];
            // pad: A2, E3, A3, C#4 swelling in and out
            double[] pad = {110.0, 164.81, 220.0, 277.18};
            for (int n = 0; n < pad.length; n++) {
                for (int i = 0; i < mix.length; i++) {
                    double s = i / (double) rate;
                    double env = Math.min(1, s / 1.4) * Math.max(0, 1 - Math.max(0, s - 3.8) / 1.7);
                    mix[i] += (float) (Math.sin(2 * Math.PI * pad[n] * s) * env * 0.16);
                }
            }
            // bell notes: A4 C#5 E5 A5, then a final chord
            double[] bells = {440.0, 554.37, 659.25, 880.0, 880.0, 1108.7, 1318.5};
            double[] at = {0.45, 0.85, 1.25, 1.65, 2.5, 2.5, 2.5};
            for (int n = 0; n < bells.length; n++) {
                int from = (int) (at[n] * rate);
                for (int i = from; i < mix.length; i++) {
                    double s = (i - from) / (double) rate;
                    double v = Math.sin(2 * Math.PI * bells[n] * s)
                            + 0.35 * Math.sin(2 * Math.PI * bells[n] * 2.0 * s) * Math.exp(-2 * s);
                    mix[i] += (float) (v * Math.exp(-1.6 * s) * Math.min(1, s * 200) * 0.18);
                }
            }
            short[] pcm = new short[mix.length];
            for (int i = 0; i < pcm.length; i++) {
                pcm[i] = (short) (Math.max(-1f, Math.min(1f, mix[i])) * 20000);
            }
            release();
            track = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, pcm.length * 2, AudioTrack.MODE_STATIC);
            track.write(pcm, 0, pcm.length);
            track.play();
        } catch (RuntimeException ignored) {
        }
    }
}
