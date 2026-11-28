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

    private SegmentText elapsed, total, volNum;
    private LedBar progress, volBar;
    private Ticker title;
    private TextView app, sub, annPlay, annPause, annMute, annLink;
    private ImageButton play, prev, next, stop, volUp, volDown, mute;
    private Button back, fwd;
    private ImageButton clip;
    private boolean dragging, volDragging;
    private RemoteModel last = new RemoteModel();
    private android.os.Handler ui;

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
        TextView model = mono("VIDEODROP   VD-1000", 11, 0xFF8A8A99);
        model.setLetterSpacing(0.2f);
        body.addView(model);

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

        LinearLayout ann = new LinearLayout(ctx);
        annPlay = mono("PLAY", 10, DIM); annPause = mono("PAUSE", 10, DIM); annMute = mono("MUTE", 10, DIM); annLink = mono("LINK", 10, DIM);
        for (TextView t : new TextView[]{annPlay, annPause, annMute, annLink}) {
            t.setLetterSpacing(0.1f);
            ann.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        lcd.addView(ann);

        LinearLayout times = new LinearLayout(ctx);
        times.setGravity(Gravity.CENTER_VERTICAL);
        elapsed = new SegmentText(ctx, "8:88:88", RED);
        total = new SegmentText(ctx, "8:88:88", RED);
        times.addView(elapsed, new LinearLayout.LayoutParams(-2, dp(54)));
        View spacer = new View(ctx);
        times.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        LinearLayout tcol = new LinearLayout(ctx);
        tcol.setOrientation(LinearLayout.VERTICAL);
        tcol.setGravity(Gravity.END);
        TextView len = mono("LENGTH", 9, DIM);
        len.setGravity(Gravity.END);
        tcol.addView(len);
        tcol.addView(total, new LinearLayout.LayoutParams(-2, dp(26)));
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

        progress = new LedBar(ctx, 36, RED);
        progress.setListener((f, done) -> {
            long ms = (long) (f * last.dur);
            dragging = !done;
            elapsed.set(hms(ms));
            if (done) a.seek(ms);
        });
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, dp(30)); pl.topMargin = dp(8);
        lcd.addView(progress, pl);

        // keys: the transport keys over the full width
        back = textKey("−10"); fwd = textKey("+10");
        play = iconKey(R.drawable.ic_play, true);
        prev = iconKey(R.drawable.ic_prev, false); next = iconKey(R.drawable.ic_next, false); stop = iconKey(R.drawable.ic_stop, false);
        addKeys(body, 18, 74, 1.3f, prev, play, next);
        addKeys(body, 10, 56, 1f, back, stop, fwd);
        key(prev, a::previous); key(next, a::next); key(play, a::toggle); key(stop, a::stop); key(back, a::back); key(fwd, a::forward);

        // the volume level
        TextView vl = mono("VOLUME", 10, DIM);
        LinearLayout.LayoutParams vll = new LinearLayout.LayoutParams(-2, -2); vll.topMargin = dp(18);
        body.addView(vl, vll);
        LinearLayout vrow = new LinearLayout(ctx);
        vrow.setGravity(Gravity.CENTER_VERTICAL);
        volBar = new LedBar(ctx, 20, ORANGE);
        volNum = new SegmentText(ctx, "888", ORANGE);
        volBar.setListener((f, done) -> {
            volDragging = !done;
            int pct = Math.round(f * 100);
            volNum.set(String.valueOf(pct));
            if (done) a.volumeSet(pct);
        });
        vrow.addView(volBar, new LinearLayout.LayoutParams(0, dp(34), 1f));
        vrow.addView(volNum, new LinearLayout.LayoutParams(-2, dp(34)));
        body.addView(vrow, new LinearLayout.LayoutParams(-1, -2));

        // below: four keys on the left (two by two), volume up over volume down on the right, like a real remote
        mute = iconKey(R.drawable.ic_mute, false);
        clip = iconKey(R.drawable.ic_clipboard, false);
        ImageButton cfgKey = iconKey(R.drawable.ic_settings, false);
        ImageButton spare = iconKey(0, false);
        spare.setEnabled(false); spare.setAlpha(0.35f);
        volUp = iconKey(R.drawable.ic_vol_up, false); volDown = iconKey(R.drawable.ic_vol_down, false);
        hold(volUp, () -> a.volume(1)); hold(volDown, () -> a.volume(-1));
        key(mute, a::mute); key(clip, a::clipboard); key(cfgKey, a::openConfig);

        LinearLayout lower = new LinearLayout(ctx);
        lower.setMinimumHeight(dp(2 * 56 + 10));
        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(pair(mute, clip), new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(-1, 0, 1f); l2.topMargin = dp(10);
        left.addView(pair(cfgKey, spare), l2);
        lower.addView(left, new LinearLayout.LayoutParams(0, -1, 2f));
        LinearLayout right = new LinearLayout(ctx);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(volUp, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout.LayoutParams rd = new LinearLayout.LayoutParams(-1, 0, 1f); rd.topMargin = dp(10);
        right.addView(volDown, rd);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -1, 1f); rl.leftMargin = dp(10);
        lower.addView(right, rl);
        LinearLayout.LayoutParams lw = new LinearLayout.LayoutParams(-1, 0, 2.2f); lw.topMargin = dp(8);
        body.addView(lower, lw);
        return body;
    }

    @Override void render(RemoteModel m) {
        last = m;
        boolean ok = m.connected;
        annPlay.setTextColor(m.active && "playing".equals(m.state) ? RED : DIM);
        annPause.setTextColor(m.active && "paused".equals(m.state) ? RED : DIM);
        annMute.setTextColor(m.muted ? RED : DIM);
        annLink.setTextColor(ok ? ORANGE : DIM);
        clip.setEnabled(m.configured); clip.setAlpha(m.configured ? 1f : 0.4f);
        app.setText(m.active ? m.app.toUpperCase(Locale.ROOT) : "");
        title.setText(m.active ? m.title.toUpperCase(Locale.ROOT) : ok && m.access ? "NOTHING PLAYING" : ok ? "" : "NO LINK");
        sub.setText(m.active ? m.subtitle.toUpperCase(Locale.ROOT) : "");
        sub.setVisibility(View.VISIBLE); // an empty line keeps its place, so nothing moves
        total.set(m.active && m.dur > 0 ? hms(m.dur) : "-:--:--");
        if (!m.active) elapsed.set("-:--:--"); else tick(m);
        progress.setEnabled(ok && m.active && m.canSeek && m.dur > 0);
        play.setImageResource(m.playing() ? R.drawable.ic_pause : R.drawable.ic_play);
        for (View v : new View[]{prev, back, play, fwd, next, stop, volDown, volUp, mute, volBar}) { v.setEnabled(ok); v.setAlpha(ok ? 1f : 0.4f); }
        mute.setBackground(neon(m.muted ? 0x66FF2B2B : 0x00000000, 0xFFFF2B2B, m.muted ? 0xFFFF8A8A : 0xFFFF2B2B));
        if (!volDragging) { volBar.setValue(m.percent() / 100f); volNum.set(String.valueOf(m.percent())); }
    }

    @Override void tick(RemoteModel m) {
        last = m;
        if (!m.active || dragging) return;
        long pos = m.position();
        elapsed.set(hms(pos));
        progress.setValue(m.dur > 0 ? pos / (float) m.dur : 0f);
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
        b.setBackground(keyBackground(big));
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

    /** Two keys side by side. */
    private LinearLayout pair(View a, View b) {
        LinearLayout row = new LinearLayout(ctx);
        row.addView(a, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f); lp.leftMargin = dp(10);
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
