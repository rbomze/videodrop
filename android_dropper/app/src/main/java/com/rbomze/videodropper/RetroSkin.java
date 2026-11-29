package com.rbomze.videodropper;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import java.util.Locale;

/**
 * An 80s remote with an LCD strip: red glowing seven-segment digits, an LED bar, black keys with thin neon outlines (Tron).
 */
final class RetroSkin extends RemoteSkin {
    private static final int RED = 0xFFFF2B2B, ORANGE = 0xFFFF7A1A, BODY_TOP = 0xFF17171E, BODY_BOTTOM = 0xFF07070A, LCD = 0xFF120406, DIM = 0xFF5A1A1A;

    private SegmentText elapsed, total, remaining, volNum;
    private StateGlyph glyph;
    private LedBar progress, volBar;
    private Ticker title;
    private TextView app, sub, annMute, annLink;
    private ImageButton play, prev, next, stop, volUp, volDown, mute;
    private Button back, fwd;
    private ImageButton clip, flash;
    private boolean dragging, volDragging;
    private RemoteModel last = new RemoteModel();
    private android.os.Handler ui;

    @Override boolean fullScreen() { return true; }

    @Override boolean showsLink() { return true; }

    @Override String label() { return "Retro (LED)"; }

    @Override View build(Context context, RemoteActions a) {
        ctx = context;
        ui = new android.os.Handler(android.os.Looper.getMainLooper());
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(14), dp(16), dp(22));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{BODY_TOP, BODY_BOTTOM});
        // edge to edge, square corners
        body.setBackground(bg);

        // the model label, like on a real remote
        LinearLayout top = new LinearLayout(ctx);
        TextView brand = mono("VIDEODROPPER", 11, 0xFF8A8A99), model = mono("VD-1988", 11, 0xFF8A8A99);
        brand.setLetterSpacing(0.2f); model.setLetterSpacing(0.2f);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(model);
        body.addView(top);

        // stripes of the 80s
        LinearLayout stripes = new LinearLayout(ctx);
        stripes.setOrientation(LinearLayout.VERTICAL);
        for (int c : new int[]{RED, ORANGE, 0xFF7A1010}) {
            View s = new View(ctx); s.setBackgroundColor(c);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, dp(2)); sp.topMargin = dp(2);
            stripes.addView(s, sp);
        }
        LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(-1, -2); stl.topMargin = dp(6); stl.bottomMargin = dp(12);
        body.addView(stripes, stl);

        // the LCD
        LinearLayout lcd = new LinearLayout(ctx);
        lcd.setOrientation(LinearLayout.VERTICAL);
        lcd.setPadding(dp(12), dp(10), dp(12), dp(12));
        GradientDrawable lb = shape(LCD, false, 8); lb.setStroke(dp(2), 0xFF2A2A33);
        lcd.setBackground(lb);
        body.addView(lcd, new LinearLayout.LayoutParams(-1, -2));

        // MUTE and LINK as plain words on the right
        LinearLayout ann = new LinearLayout(ctx);
        ann.setGravity(Gravity.CENTER_VERTICAL);
        ann.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        annMute = mono("MUTE", 10, DIM); annLink = mono("LINK", 10, DIM);
        for (TextView t : new TextView[]{annMute, annLink}) {
            t.setLetterSpacing(0.1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (t == annLink) lp.leftMargin = dp(14);
            ann.addView(t, lp);
        }
        lcd.addView(ann);

        LinearLayout times = new LinearLayout(ctx);
        times.setGravity(Gravity.CENTER_VERTICAL);
        elapsed = new SegmentText(ctx, "8:88:88", RED);
        total = new SegmentText(ctx, "8:88:88", RED);
        glyph = new StateGlyph(ctx, RED, 35); // play / pause, left of the time
        times.addView(glyph);
        times.addView(elapsed, new LinearLayout.LayoutParams(-2, dp(54)));
        View spacer = new View(ctx);
        times.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        remaining = new SegmentText(ctx, "8:88:88", RED);
        LinearLayout tcol = new LinearLayout(ctx);
        tcol.setOrientation(LinearLayout.VERTICAL);
        tcol.setGravity(Gravity.END);
        tcol.addView(smallTime("TOT.", total));
        tcol.addView(smallTime("REM.", remaining));
        times.addView(tcol);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2); tl.topMargin = dp(6);
        lcd.addView(times, tl);

        app = mono("", 11, ORANGE);
        title = new Ticker(ctx, 16, RED);
        sub = mono(" ", 12, 0xFFC04040);
        sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2); al.topMargin = dp(6);
        lcd.addView(app, al);
        lcd.addView(title, new LinearLayout.LayoutParams(-1, -2));
        lcd.addView(sub);

        progress = new LedBar(ctx, 36, RED, false);
        progress.setListener((f, done) -> {
            long ms = (long) (f * last.dur);
            dragging = !done;
            elapsed.set(hms(ms));
            remaining.set(hms(last.dur - ms));
            if (done) a.seek(ms);
        });
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, dp(30)); pl.topMargin = dp(8);
        lcd.addView(progress, pl);

        // keys: the transport keys over the full width
        back = textKey("−10"); fwd = textKey("+10");
        play = iconKey(R.drawable.ic_play, true);
        prev = iconKey(R.drawable.ic_prev, false); next = iconKey(R.drawable.ic_next, false); stop = iconKey(R.drawable.ic_stop, false);
        addKeys(body, 18, 74, 1.3f, prev, play, next);
        addKeys(body, 10, 52, 0.85f, back, stop, fwd);
        key(prev, a::previous); key(next, a::next); key(play, a::toggle); key(stop, a::stop); key(back, a::back); key(fwd, a::forward);

        // below: four keys on the left (two by two), volume up over volume down on the right, like a real remote
        volBar = new LedBar(ctx, 16, ORANGE, true); // the volume level, upright, left of the volume keys
        volBar.setListener((f, done) -> {
            volDragging = !done;
            volNum.set(String.valueOf(Math.round(f * 100)));
            if (done) a.volumeSet(Math.round(f * 100));
        });
        mute = iconKey(R.drawable.ic_mute, false);
        clip = iconKey(R.drawable.ic_clipboard, false);
        ImageButton cfgKey = iconKey(R.drawable.ic_settings, false);
        flash = iconKey(R.drawable.ic_flashlight, false);
        ImageButton spare2 = dummy(), spare3 = dummy();
        volUp = iconKey(R.drawable.ic_vol_up, false); volDown = iconKey(R.drawable.ic_vol_down, false);
        hold(volUp, () -> a.volume(1)); hold(volDown, () -> a.volume(-1));
        key(mute, a::mute); key(flash, a::flashlight); key(clip, a::clipboard); key(cfgKey, a::openConfig);

        // below: the four small keys on the left, then the level bar right next to the volume keys, which are as wide as +10
        LinearLayout lower = new LinearLayout(ctx);
        lower.setMinimumHeight(dp(2 * 56 + 10));
        LinearLayout block = new LinearLayout(ctx); // six keys, two by three, at the left and centred vertically
        block.setOrientation(LinearLayout.VERTICAL);
        View[][] grid = {{clip, mute}, {cfgKey, flash}, {spare2, spare3}}; // mute on the right, next to the volume
        for (int k = 0; k < grid.length; k++) {
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(2 * 76 + 8), dp(62));
            if (k > 0) rp.topMargin = dp(8);
            block.addView(pair(grid[k][0], grid[k][1]), rp);
        }
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.gravity = Gravity.CENTER_VERTICAL;
        lower.addView(block, bp);
        lower.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        LinearLayout barCol = new LinearLayout(ctx); // the level bar with its number small below it
        barCol.setOrientation(LinearLayout.VERTICAL);
        barCol.setGravity(Gravity.CENTER_HORIZONTAL);
        barCol.addView(volBar, new LinearLayout.LayoutParams(dp(30), 0, 1f));
        volNum = new SegmentText(ctx, "888", ORANGE);
        barCol.addView(volNum, new LinearLayout.LayoutParams(-2, dp(30)));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(58), -1); bl.rightMargin = dp(2);
        lower.addView(barCol, bl);
        final LinearLayout right = new LinearLayout(ctx);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(volUp, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout.LayoutParams rd = new LinearLayout.LayoutParams(-1, 0, 1f); rd.topMargin = dp(10);
        right.addView(volDown, rd);
        lower.addView(right, new LinearLayout.LayoutParams(dp(100), -1));
        // the volume keys are exactly as wide as one of the three keys of the rows above
        lower.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int third = (r - l - 2 * dp(10)) / 3;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) right.getLayoutParams();
            if (third > 0 && lp.width != third) { lp.width = third; right.setLayoutParams(lp); }
        });
        LinearLayout.LayoutParams lw = new LinearLayout.LayoutParams(-1, 0, 2.8f); lw.topMargin = dp(10);
        body.addView(lower, lw);
        return body;
    }

    @Override void render(RemoteModel m) {
        last = m;
        boolean ok = m.connected;
        glyph.set(!m.active ? StateGlyph.NONE : m.playing() ? StateGlyph.PLAY : "paused".equals(m.state) ? StateGlyph.PAUSE : StateGlyph.NONE);
        annMute.setTextColor(m.muted ? RED : DIM);
        annLink.setTextColor(ok ? ORANGE : DIM);
        clip.setEnabled(m.configured); clip.setAlpha(m.configured ? 1f : 0.4f);
        app.setText(m.active ? m.app.toUpperCase(Locale.ROOT) : "");
        title.setText(m.active ? m.title.toUpperCase(Locale.ROOT) : ok && m.access ? "NOTHING PLAYING" : ok ? "" : "NO LINK");
        sub.setText(m.active ? m.subtitle.toUpperCase(Locale.ROOT) : "");
        sub.setVisibility(View.VISIBLE); // an empty line keeps its place, so nothing moves
        total.set(m.active && m.dur > 0 ? hms(m.dur) : "-:--:--");
        if (!m.active) { elapsed.set("-:--:--"); remaining.set("-:--:--"); } else tick(m);
        progress.setEnabled(ok && m.active && m.canSeek && m.dur > 0);
        play.setImageResource(m.playing() ? R.drawable.ic_pause : R.drawable.ic_play);
        for (View v : new View[]{prev, back, play, fwd, next, stop, volDown, volUp, mute, volBar}) { v.setEnabled(ok); v.setAlpha(ok ? 1f : 0.4f); }
        flash.setEnabled(m.hasTorch); flash.setAlpha(m.hasTorch ? 1f : 0.35f);
        flash.setBackground(neon(m.torch ? 0x66FF2B2B : 0x00000000, 0xFFFF2B2B, m.torch ? 0xFFFFD0A0 : 0xFFFF2B2B)); // lit while on
        mute.setBackground(neon(m.muted ? 0x66FF2B2B : 0x00000000, 0xFFFF2B2B, m.muted ? 0xFFFF8A8A : 0xFFFF2B2B));
        if (!volDragging) { volBar.setValue(m.percent() / 100f); volNum.set(String.valueOf(m.percent())); }
    }

    @Override void tick(RemoteModel m) {
        last = m;
        if (!m.active || dragging) return;
        long pos = m.position();
        elapsed.set(hms(pos));
        remaining.set(m.dur > 0 ? hms(m.dur - pos) : "-:--:--");
        progress.setValue(m.dur > 0 ? pos / (float) m.dur : 0f);
    }

    /** A small label and seven-segment time on one line (TOT. / REM.). */
    private LinearLayout smallTime(String label, SegmentText value) {
        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = mono(label, 9, DIM);
        l.setPadding(0, 0, dp(6), 0);
        row.addView(l);
        row.addView(value, new LinearLayout.LayoutParams(-2, dp(24)));
        return row;
    }

    private static String hms(long ms) {
        long s = Math.max(0, ms) / 1000;
        return String.format(Locale.US, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60);
    }

    // ---- parts ----

    private TextView mono(String s, int sp, int color) {
        TextView t = text(s, sp, false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextColor(color);
        t.setShadowLayer(color == DIM || color == 0xFF8A8A99 ? 0 : dp(4), 0, 0, color);
        return t;
    }

    /** A thin neon outline whose glow fades inwards, with an optional fill. */
    private Drawable neon(int fill, int edge, int core) {
        GradientDrawable base = shape(fill, false, 10);
        GradientDrawable g1 = shape(0, false, 10), g2 = shape(0, false, 10), g3 = shape(0, false, 10);
        g1.setStroke(dp(6), (edge & 0x00FFFFFF) | 0x30000000);
        g2.setStroke(dp(3), (edge & 0x00FFFFFF) | 0x55000000);
        g3.setStroke(dp(2), core);
        return new LayerDrawable(new Drawable[]{base, g1, g2, g3});
    }

    private Drawable keyBackground(boolean big) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, neon(0x88FF2B2B, 0xFFFF5A5A, 0xFFFFB0B0));
        sl.addState(new int[]{}, neon(big ? 0x33FF2B2B : 0x00000000, RED, big ? 0xFFFF6A5A : RED));
        return sl;
    }

    private ImageButton iconKey(int icon, boolean big) {
        ImageButton b = new ImageButton(ctx);
        b.setImageResource(icon);
        b.setColorFilter(0xFFFF6A5A);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setBackground(keyBackground(false)); // the same outline as every key; only the icon is larger on the big one
        int pad = dp(big ? 18 : 14);
        b.setPadding(pad, pad, pad, pad);
        b.setStateListAnimator(null);
        return b;
    }

    private Button textKey(String label) {
        Button b = new Button(ctx);
        b.setText(label); b.setAllCaps(false); b.setTextSize(16);
        b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        b.setTextColor(0xFFFF6A5A);
        b.setShadowLayer(dp(4), 0, 0, RED);
        b.setBackground(keyBackground(false));
        b.setPadding(0, 0, 0, 0);
        b.setStateListAnimator(null);
        return b;
    }

    /** A row of three keys that takes its share of the free height (at least heightDp). */
    private void addKeys(LinearLayout body, int topDp, int heightDp, float weight, View a, View b, View c) {
        LinearLayout row = new LinearLayout(ctx);
        row.setMinimumHeight(dp(heightDp));
        View[] vs = {a, b, c};
        for (int i = 0; i < 3; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i > 0) lp.leftMargin = dp(10);
            row.addView(vs[i], lp);
        }
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, 0, weight); rl.topMargin = dp(topDp);
        body.addView(row, rl);
    }

    /** A key with no function yet: dimmed, does nothing. */
    private ImageButton dummy() {
        ImageButton b = iconKey(0, false);
        b.setEnabled(false); b.setAlpha(0.35f);
        return b;
    }

    /** Two keys side by side. */
    private LinearLayout pair(View a, View b) {
        LinearLayout row = new LinearLayout(ctx);
        row.addView(a, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f); lp.leftMargin = dp(8);
        row.addView(b, lp);
        return row;
    }

    private void key(View v, Runnable action) {
        v.setOnClickListener(x -> { x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); action.run(); });
    }

    private void hold(View v, Runnable action) {
        final Runnable repeat = new Runnable() { @Override public void run() { action.run(); v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); ui.postDelayed(this, 160); } };
        v.setOnTouchListener((x, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x.setPressed(true);
                    x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (x.isEnabled()) { action.run(); ui.postDelayed(repeat, 450); }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    x.setPressed(false);
                    ui.removeCallbacks(repeat);
                    return true;
                default: return true;
            }
        });
    }
}
