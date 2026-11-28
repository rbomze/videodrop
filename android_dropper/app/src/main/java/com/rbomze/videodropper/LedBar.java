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
    private final boolean vertical;
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG), lit = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float value;
    private boolean touchable, dragging;
    private int lastCell = -1;
    private Listener listener;

    LedBar(Context c, int cells, int color, boolean vertical) {
        super(c);
        this.cells = cells; this.color = color; this.vertical = vertical;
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
        float cell = (vertical ? h : w) / cells, gap = cell * 0.22f;
        int lit = Math.round(value * cells);
        for (int i = 0; i < cells; i++) {
            RectF r;
            if (vertical) { float y = pad + h - (i + 1) * cell; r = new RectF(pad, y + gap / 2, pad + w, y + cell - gap / 2); } // the first cell is at the bottom
            else { float x = pad + i * cell; r = new RectF(x + gap / 2, pad, x + cell - gap / 2, pad + h); }
            float round = Math.min(r.width(), r.height()) * 0.25f;
            c.drawRoundRect(r, round, round, dim);
            if (i >= lit) continue;
            boolean head = i == lit - 1 && touchable;
            glow.setColor(color); glow.setAlpha(0xC0);
            c.drawRoundRect(r, round, round, glow);
            lit_(head);
            c.drawRoundRect(r, round, round, this.lit);
        }
    }

    private void lit_(boolean head) { lit.setColor(SegmentText.blend(color, 0xFFFFFFFF, head ? 0.7f : 0.3f)); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!touchable || !isEnabled()) return false;
        float frac = vertical ? 1f - e.getY() / Math.max(1, getHeight()) : e.getX() / Math.max(1, getWidth());
        frac = Math.max(0f, Math.min(1f, frac));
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
