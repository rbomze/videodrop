package com.rbomze.videodropper;

import android.content.Context;
import android.graphics.*;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * A row of glowing LED cells: a level or a progress bar that can be dragged.
 */
final class LedBar extends View {
    interface Listener {
        /** The user moves the bar (done = false) or lets go (done = true); fraction is 0..1. */
        void onChange(float fraction, boolean done);
    }

    private final int cells, color;
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG), lit = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float value;
    private boolean touchable, dragging;
    private int lastCell = -1;
    private Listener listener;

    LedBar(Context c, int cells, int color) {
        super(c);
        this.cells = cells; this.color = color;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        dim.setColor(color); dim.setAlpha(0x26);
        glow.setMaskFilter(new BlurMaskFilter(5 * c.getResources().getDisplayMetrics().density, BlurMaskFilter.Blur.NORMAL));
    }

    void setListener(Listener l) { listener = l; touchable = l != null; }

    /** 0..1; ignored while the user drags the bar. */
    void setValue(float v) {
        v = Math.max(0f, Math.min(1f, v));
        if (dragging || v == value) return;
        value = v; invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float pad = 4 * getResources().getDisplayMetrics().density, w = getWidth() - 2 * pad, h = getHeight() - 2 * pad;
        float cw = w / cells, gap = cw * 0.22f;
        for (int i = 0; i < cells; i++) {
            float x = pad + i * cw;
            RectF r = new RectF(x + gap / 2, pad, x + cw - gap / 2, pad + h);
            c.drawRoundRect(r, cw * 0.18f, cw * 0.18f, dim);
            float on = i < Math.round(value * cells) ? 1f : 0f;
            if (on <= 0.02f) continue;
            boolean head = i == Math.round(value * cells) - 1 && touchable;
            int a = (int) (0xFF * on);
            glow.setColor(color); glow.setAlpha((int) (0xC0 * on));
            c.drawRoundRect(r, cw * 0.18f, cw * 0.18f, glow);
            lit.setColor(SegmentText.blend(color, 0xFFFFFFFF, head ? 0.7f : 0.3f * on)); lit.setAlpha(a);
            c.drawRoundRect(r, cw * 0.18f, cw * 0.18f, lit);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!touchable || !isEnabled()) return false;
        float frac = Math.max(0f, Math.min(1f, e.getX() / Math.max(1, getWidth())));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                dragging = true; lastCell = -1;
            case MotionEvent.ACTION_MOVE:
                value = frac; invalidate();
                int cell = Math.round(frac * cells);
                if (cell != lastCell) { lastCell = cell; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); }
                if (listener != null) listener.onChange(frac, false);
                return true;
            case MotionEvent.ACTION_UP:
                dragging = false; value = frac; invalidate();
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (listener != null) listener.onChange(frac, true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false; return true;
            default: return true;
        }
    }
}
