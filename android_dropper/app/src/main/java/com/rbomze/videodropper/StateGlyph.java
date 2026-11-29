package com.rbomze.videodropper;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** The play / pause symbol of an LCD: both are drawn faintly, like unlit segments, and the one that applies glows. */
final class StateGlyph extends View {
    static final int NONE = 0, PLAY = 1, PAUSE = 2;
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int state;

    StateGlyph(Context c, int color) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        dim.setColor(color); dim.setAlpha(0x22);
        glow.setColor(color); glow.setAlpha(0xB0);
        glow.setMaskFilter(new BlurMaskFilter(3 * c.getResources().getDisplayMetrics().density, BlurMaskFilter.Blur.NORMAL));
        core.setColor(SegmentText.blend(color, 0xFFFFFFFF, 0.35f));
    }

    void set(int s) { if (s != state) { state = s; invalidate(); } }

    @Override protected void onMeasure(int w, int h) {
        float d = getResources().getDisplayMetrics().density;
        setMeasuredDimension((int) (46 * d), (int) (22 * d));
    }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight() - 8, top = 4, left = 4, tw = h * 0.85f;
        Path play = new Path();
        play.moveTo(left, top); play.lineTo(left + tw, top + h / 2); play.lineTo(left, top + h); play.close();
        float bx = left + tw + h * 0.55f, bw = h * 0.3f;
        Path pause = new Path();
        pause.addRect(bx, top, bx + bw, top + h, Path.Direction.CW);
        pause.addRect(bx + bw * 1.7f, top, bx + bw * 2.7f, top + h, Path.Direction.CW);
        c.drawPath(play, dim); c.drawPath(pause, dim);
        Path on = state == PLAY ? play : state == PAUSE ? pause : null;
        if (on != null) { c.drawPath(on, glow); c.drawPath(on, core); }
    }
}
