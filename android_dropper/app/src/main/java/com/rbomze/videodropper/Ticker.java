package com.rbomze.videodropper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.view.View;

/**
 * One line of text. When it does not fit, it scrolls left at a steady speed and wraps around: the start of the
 * text follows the end after a gap, so nothing jumps when it begins again (it is only drawn twice, the text itself is not changed).
 */
final class Ticker extends View {
    private final TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final float gap, speed; // px, px per second
    private String text = "";
    private float textWidth, offset;
    private long last;
    private boolean attached;
    private final Runnable animate = new Runnable() { @Override public void run() { invalidate(); if (attached && scrolls()) postOnAnimation(this); } };

    Ticker(Context c, int sp, int color) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        paint.setTextSize(sp * c.getResources().getDisplayMetrics().scaledDensity);
        paint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        paint.setColor(color);
        paint.setShadowLayer(4 * d, 0, 0, color);
        gap = 40 * d; speed = 45 * d;
    }

    void setText(String s) {
        if (s.equals(text)) return;
        text = s; textWidth = paint.measureText(s); offset = 0; last = 0;
        invalidate();
        if (attached && scrolls()) postOnAnimation(animate);
    }

    private boolean scrolls() { return textWidth > getWidth() - 2 * pad(); }
    private float pad() { return 4 * getResources().getDisplayMetrics().density; }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); attached = true; postOnAnimation(animate); }
    @Override protected void onDetachedFromWindow() { attached = false; super.onDetachedFromWindow(); }

    @Override protected void onMeasure(int w, int h) {
        Paint.FontMetrics fm = paint.getFontMetrics();
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (fm.descent - fm.ascent + 2 * pad()));
    }

    @Override protected void onDraw(Canvas c) {
        float base = pad() - paint.getFontMetrics().ascent;
        c.clipRect(0, 0, getWidth(), getHeight());
        if (!scrolls()) { c.drawText(text, pad(), base, paint); last = 0; return; }
        long now = android.os.SystemClock.uptimeMillis();
        if (last != 0) offset = (offset + (now - last) / 1000f * speed) % (textWidth + gap);
        last = now;
        float x = pad() - offset;
        c.drawText(text, x, base, paint);
        c.drawText(text, x + textWidth + gap, base, paint); // the start follows the end
    }
}
