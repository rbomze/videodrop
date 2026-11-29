package com.rbomze.videodropper;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** The play / pause symbol of an LCD, glowing; a faint play symbol when nothing is playing. */
final class StateGlyph extends View {
    static final int NONE = 0, PLAY = 1, PAUSE = 2;
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int state;
    private final int heightDp;

    StateGlyph(Context c, int color, int heightDp) {
        super(c);
        this.heightDp = heightDp;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        dim.setColor(color); dim.setAlpha(0x22);
        glow.setColor(color); glow.setAlpha(0xB0);
        glow.setMaskFilter(new BlurMaskFilter(3 * c.getResources().getDisplayMetrics().density, BlurMaskFilter.Blur.NORMAL));
        core.setColor(SegmentText.blend(color, 0xFFFFFFFF, 0.35f));
    }

    void set(int s) { if (s != state) { state = s; invalidate(); } }

    @Override protected void onMeasure(int w, int h) {
        float d = getResources().getDisplayMetrics().density;
        setMeasuredDimension((int) ((heightDp * 0.8f + 12) * d), (int) ((heightDp + 8) * d)); // one symbol at a time, in one place
    }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight() - 12, top = 6, left = 6, w = h * 0.8f;
        Path p = new Path();
        if (state == PAUSE) {
            float bw = w * 0.34f;
            p.addRect(left, top, left + bw, top + h, Path.Direction.CW);
            p.addRect(left + w - bw, top, left + w, top + h, Path.Direction.CW);
        } else { p.moveTo(left, top); p.lineTo(left + w, top + h / 2); p.lineTo(left, top + h); p.close(); }
        c.drawPath(p, dim); // unlit
        if (state != NONE) { c.drawPath(p, glow); c.drawPath(p, core); }
    }
}
