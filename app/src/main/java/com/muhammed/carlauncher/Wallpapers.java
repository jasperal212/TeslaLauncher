package com.muhammed.carlauncher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import java.util.Random;

/** Our own dark, minimal car wallpapers, drawn in code (no picture files). */
final class Wallpapers {
    private Wallpapers() {
    }

    static Bitmap draw(String name) {
        int w = 1024, h = 600;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        boolean sunset = "sunset".equals(name), night = "night".equals(name);
        int top = sunset ? 0xFF120A2A : night ? 0xFF02040C : 0xFF0A0C10;
        int mid = sunset ? 0xFFB2455A : night ? 0xFF132A55 : 0xFF3A404A;
        p.setShader(new LinearGradient(0, 0, 0, h * .65f, top, mid, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        if (night) {
            p.setShader(null);
            p.setColor(0xAAFFFFFF);
            Random r = new Random(7);
            for (int i = 0; i < 140; i++) c.drawCircle(r.nextInt(w), r.nextInt(h / 2), r.nextFloat() * 1.4f, p);
        }
        p.setShader(new RadialGradient(w / 2f, h * .62f, 330, sunset ? 0xFFFFB066 : 0x66AFC4E8, 0, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setColor(sunset ? 0xFF2A1230 : 0xFF0E121A);
        Path m = new Path();
        m.moveTo(0, h * .66f);
        float[] xs = {120, 250, 370, 512, 640, 790, 900, 1024};
        float[] ys = {.50f, .63f, .55f, .65f, .52f, .62f, .47f, .60f};
        for (int i = 0; i < xs.length; i++) m.lineTo(xs[i], h * ys[i]);
        m.lineTo(w, h);
        m.lineTo(0, h);
        m.close();
        c.drawPath(m, p);
        p.setColor(0xFF08090C);
        c.drawRect(0, h * .66f, w, h, p);
        Path road = new Path();
        road.moveTo(w * .47f, h * .66f);
        road.lineTo(w * .53f, h * .66f);
        road.lineTo(w * .95f, h);
        road.lineTo(w * .05f, h);
        road.close();
        p.setColor(0xFF15171C);
        c.drawPath(road, p);
        p.setColor(0xFFD8DCE4);
        for (float y = h * .69f; y < h; y += (y - h * .64f) * .55f) {
            float s = (y - h * .66f) / (h * .34f);
            c.drawRect(w / 2f - 1 - 5 * s, y, w / 2f + 1 + 5 * s, y + 4 + 28 * s, p);
        }
        return b;
    }
}
