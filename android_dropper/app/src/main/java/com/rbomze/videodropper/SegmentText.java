package com.rbomze.videodropper;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/**
 * Digits drawn as glowing seven-segment LCD/LED cells. The template (e.g. "8:88:88") fixes the number of cells
 * and where the colons are; the text is right-aligned in it. Unlit segments stay faintly visible, like on a real display.
 */
final class SegmentText extends View {
    private static final String[] SEG = {"abcdef", "bc", "abdeg", "abcdg", "bcfg", "acdfg", "acdefg", "abc", "abcdefg", "abcdfg"};
    private final String template;
    private final int color;
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float pad;
    private String text = "";

    SegmentText(Context c, String template, int color) {
        super(c);
        this.template = template; this.color = color;
        pad = 6 * c.getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null); // the glow (blur) is drawn in software
        dim.setColor(color); dim.setAlpha(0x22);
        glow.setColor(color); glow.setAlpha(0xB0);
        core.setColor(blend(color, 0xFFFFFFFF, 0.35f));
    }

    static int blend(int a, int b, float t) {
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t), g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t), bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }

    void set(String s) { if (!s.equals(text)) { text = s; invalidate(); } }

    private float cellW(char t, float h) { return t == ':' ? h * 0.22f : h * 0.52f; }

    @Override protected void onMeasure(int w, int h) {
        int height = MeasureSpec.getSize(h);
        float inner = height - 2 * pad, width = 2 * pad;
        for (char t : template.toCharArray()) width += cellW(t, inner) + inner * 0.16f;
        setMeasuredDimension((int) width, height);
    }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight() - 2 * pad, t = h * 0.11f, gap = h * 0.16f;
        glow.setMaskFilter(new BlurMaskFilter(Math.max(2f, h * 0.12f), BlurMaskFilter.Blur.NORMAL));
        String s = text;
        while (s.length() < template.length()) s = " " + s;
        if (s.length() > template.length()) s = s.substring(s.length() - template.length());
        c.save();
        c.translate(0, getHeight() / 2f); c.skew(-0.1f, 0); c.translate(0, -getHeight() / 2f); // the slant of an LCD
        float x = pad;
        for (int i = 0; i < template.length(); i++) {
            char tc = template.charAt(i), ch = s.charAt(i);
            float w = cellW(tc, h);
            if (tc == ':') {
                boolean on = ch == ':';
                for (float fy : new float[]{0.3f, 0.7f}) dot(c, x + w / 2, pad + h * fy, t * 0.62f, on);
            } else {
                String on = ch >= '0' && ch <= '9' ? SEG[ch - '0'] : ch == '-' ? "g" : "";
                digit(c, x, pad, w, h, t, on);
            }
            x += w + gap;
        }
        c.restore();
    }

    private void dot(Canvas c, float cx, float cy, float r, boolean on) {
        c.drawCircle(cx, cy, r, dim);
        if (on) { c.drawCircle(cx, cy, r * 1.3f, glow); c.drawCircle(cx, cy, r, core); }
    }

    private void digit(Canvas c, float x, float y, float w, float h, float t, String on) {
        for (char seg = 'a'; seg <= 'g'; seg++) {
            Path p = segment(seg, x, y, w, h, t);
            c.drawPath(p, dim);
            if (on.indexOf(seg) >= 0) { c.drawPath(p, glow); c.drawPath(p, core); }
        }
    }

    private static Path segment(char s, float x, float y, float w, float h, float t) {
        float m = t * 0.6f, mid = y + h / 2;
        switch (s) {
            case 'a': return hbar(x + m, x + w - m, y + t / 2, t);
            case 'g': return hbar(x + m, x + w - m, mid, t);
            case 'd': return hbar(x + m, x + w - m, y + h - t / 2, t);
            case 'f': return vbar(x + t / 2, y + m, mid - m, t);
            case 'b': return vbar(x + w - t / 2, y + m, mid - m, t);
            case 'e': return vbar(x + t / 2, mid + m, y + h - m, t);
            default:  return vbar(x + w - t / 2, mid + m, y + h - m, t); // c
        }
    }

    private static Path hbar(float x1, float x2, float yc, float t) {
        Path p = new Path();
        p.moveTo(x1, yc); p.lineTo(x1 + t / 2, yc - t / 2); p.lineTo(x2 - t / 2, yc - t / 2);
        p.lineTo(x2, yc); p.lineTo(x2 - t / 2, yc + t / 2); p.lineTo(x1 + t / 2, yc + t / 2); p.close();
        return p;
    }

    private static Path vbar(float xc, float y1, float y2, float t) {
        Path p = new Path();
        p.moveTo(xc, y1); p.lineTo(xc + t / 2, y1 + t / 2); p.lineTo(xc + t / 2, y2 - t / 2);
        p.lineTo(xc, y2); p.lineTo(xc - t / 2, y2 - t / 2); p.lineTo(xc - t / 2, y1 + t / 2); p.close();
        return p;
    }
}
