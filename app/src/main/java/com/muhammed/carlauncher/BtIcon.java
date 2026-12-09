package com.muhammed.carlauncher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** The Bluetooth symbol (there is no emoji for it). */
class BtIcon extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int size;

    BtIcon(int size) {
        this.size = size;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(size / 11f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(0xFF4C8DFF);
    }

    @Override
    public void draw(Canvas c) {
        float x = getBounds().left, y = getBounds().top, w = getBounds().width(), h = getBounds().height();
        Path q = new Path();
        q.moveTo(x + w * .25f, y + h * .30f);
        q.lineTo(x + w * .72f, y + h * .70f);
        q.lineTo(x + w * .50f, y + h * .92f);
        q.lineTo(x + w * .50f, y + h * .08f);
        q.lineTo(x + w * .72f, y + h * .30f);
        q.lineTo(x + w * .25f, y + h * .70f);
        c.drawPath(q, p);
    }

    @Override
    public int getIntrinsicWidth() {
        return size;
    }

    @Override
    public int getIntrinsicHeight() {
        return size;
    }

    @Override
    public void setAlpha(int alpha) {
        p.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        p.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
