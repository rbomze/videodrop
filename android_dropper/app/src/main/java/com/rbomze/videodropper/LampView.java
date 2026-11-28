package com.rbomze.videodropper;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/** An LED lamp: green when on, a slow amber blink while something is under way, dark red when off. */
final class LampView extends View {
    private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int state; // 0 off, 1 on, 2 blinking
    private boolean attached;
    private final Runnable animate = new Runnable() { @Override public void run() { invalidate(); if (state == 2 && attached) postDelayed(this, 60); } };

    LampView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        glow.setMaskFilter(new BlurMaskFilter(6 * c.getResources().getDisplayMetrics().density, BlurMaskFilter.Blur.NORMAL));
        rim.setStyle(Paint.Style.STROKE); rim.setColor(0xFF3A3A44);
        rim.setStrokeWidth(2 * c.getResources().getDisplayMetrics().density);
    }

    void setState(int s) {
        if (s == state) return;
        state = s;
        if (s == 2 && attached) post(animate); else invalidate();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); attached = true; if (state == 2) post(animate); }
    @Override protected void onDetachedFromWindow() { attached = false; super.onDetachedFromWindow(); }

    @Override protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) * 0.6f;
        float level = state == 1 ? 1f : state == 2 ? (float) (0.5 + 0.5 * Math.sin(SystemClock.elapsedRealtime() / 220.0)) : 0f;
        int color = state == 2 ? 0xFFFFA21A : 0xFF2BFF6A;
        if (level > 0) {
            glow.setColor(color); glow.setAlpha((int) (0xE0 * level));
            c.drawCircle(cx, cy, r * 1.5f, glow);
            core.setColor(SegmentText.blend(0xFF3A1010, SegmentText.blend(color, 0xFFFFFFFF, 0.45f), level));
        } else core.setColor(0xFF3A1010);
        c.drawCircle(cx, cy, r, core);
        c.drawCircle(cx, cy, r, rim);
    }
}
