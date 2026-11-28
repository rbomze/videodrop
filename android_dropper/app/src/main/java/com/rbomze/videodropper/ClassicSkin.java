package com.rbomze.videodropper;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import java.util.Locale;

/** The default look: a rounded dark remote with a display, round keys, a red play key and a volume rocker. */
final class ClassicSkin extends RemoteSkin {
    private static final int PANEL = 0xFF262A3F, SCREEN = 0xFF14161F, KEY = 0xFF353B57, KEY_DOWN = 0xFF5560A0,
        ACCENT_KEY = 0xFFFF3B47, ACCENT_DOWN = 0xFFFF7078, ACCENT_TEXT = 0xFFFF6B75;

    private TextView app, title, sub, elapsed, total, vol;
    private SeekBar seek, volBar;
    private ImageButton play, prev, next, stop, volDown, volUp, mute;
    private Button back, fwd;
    private ImageButton clip;
    private boolean dragging, volDragging;
    private android.os.Handler ui;

    @Override String label() { return "Classic"; }

    @Override View build(Context context, RemoteActions a) {
        ctx = context;
        ui = new android.os.Handler(android.os.Looper.getMainLooper());
        LinearLayout whole = new LinearLayout(ctx);
        whole.setOrientation(LinearLayout.VERTICAL);
        LinearLayout body = new LinearLayout(ctx);
        whole.addView(body, new LinearLayout.LayoutParams(-1, -2));
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(16), dp(16), dp(16), dp(22));
        body.setBackground(shape(PANEL, false, 30));

        // the display
        LinearLayout screen = new LinearLayout(ctx);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(16), dp(14), dp(16), dp(10));
        screen.setBackground(shape(SCREEN, false, 18));
        body.addView(screen, new LinearLayout.LayoutParams(-1, -2));
        app = text("", 12, true);
        app.setTextColor(ACCENT_TEXT);
        screen.addView(app);
        title = text("", 20, true);
        screen.addView(title);
        sub = text("", 13, false);
        screen.addView(sub);
        LinearLayout prog = new LinearLayout(ctx);
        prog.setGravity(Gravity.CENTER_VERTICAL);
        elapsed = text("0:00", 12, false);
        total = text("0:00", 12, false);
        seek = new SeekBar(ctx);
        tint(seek);
        prog.addView(elapsed);
        prog.addView(seek, new LinearLayout.LayoutParams(0, -2, 1f));
        prog.addView(total);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2);
        pl.topMargin = dp(10);
        screen.addView(prog, pl);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) { if (fromUser) elapsed.setText(RemoteModel.time(progress)); }
            public void onStartTrackingTouch(SeekBar sb) { dragging = true; }
            public void onStopTrackingTouch(SeekBar sb) {
                dragging = false;
                sb.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                a.seek(sb.getProgress());
            }
        });

        // keys
        back = roundText("−10", KEY, KEY_DOWN);
        play = roundIcon(R.drawable.ic_play, 96, ACCENT_KEY, ACCENT_DOWN);
        fwd = roundText("+10", KEY, KEY_DOWN);
        addRow(body, 24, back, play, fwd);
        prev = roundIcon(R.drawable.ic_prev, 58, KEY, KEY_DOWN);
        stop = roundIcon(R.drawable.ic_stop, 58, KEY, KEY_DOWN);
        next = roundIcon(R.drawable.ic_next, 58, KEY, KEY_DOWN);
        addRow(body, 16, prev, stop, next);
        key(prev, a::previous); key(next, a::next); key(play, a::toggle); key(stop, a::stop);
        key(back, a::back); key(fwd, a::forward);

        // volume rocker and mute
        LinearLayout rocker = new LinearLayout(ctx);
        rocker.setOrientation(LinearLayout.VERTICAL);
        rocker.setGravity(Gravity.CENTER_HORIZONTAL);
        rocker.setBackground(shape(SCREEN, false, 40));
        volUp = rockerKey(R.drawable.ic_vol_up);
        volDown = rockerKey(R.drawable.ic_vol_down);
        vol = text("0", 18, true);
        vol.setGravity(Gravity.CENTER);
        rocker.addView(volUp, new LinearLayout.LayoutParams(dp(76), dp(66)));
        rocker.addView(vol, new LinearLayout.LayoutParams(dp(76), -2));
        rocker.addView(volDown, new LinearLayout.LayoutParams(dp(76), dp(66)));
        mute = roundIcon(R.drawable.ic_mute, 58, KEY, KEY_DOWN);
        LinearLayout vrow = new LinearLayout(ctx);
        vrow.setGravity(Gravity.CENTER_VERTICAL);
        vrow.addView(rocker, new LinearLayout.LayoutParams(dp(76), dp(200)));
        vrow.addView(new View(ctx), new LinearLayout.LayoutParams(dp(40), 1));
        LinearLayout side = new LinearLayout(ctx);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER_HORIZONTAL);
        side.addView(mute, new LinearLayout.LayoutParams(dp(58), dp(58)));
        TextView ml = text("Mute", 11, false);
        ml.setGravity(Gravity.CENTER);
        side.addView(ml);
        vrow.addView(side);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(-2, -2);
        vl.topMargin = dp(26);
        body.addView(vrow, vl);
        hold(volUp, () -> a.volume(1));
        hold(volDown, () -> a.volume(-1));
        key(mute, a::mute);
        volBar = new SeekBar(ctx);
        volBar.setMax(100);
        tint(volBar);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(18);
        body.addView(volBar, sl);
        volBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) { if (fromUser) vol.setText(String.valueOf(Math.round(progress * 100f / Math.max(1, sb.getMax())))); }
            public void onStartTrackingTouch(SeekBar sb) { volDragging = true; }
            public void onStopTrackingTouch(SeekBar sb) { volDragging = false; a.volumeSet(Math.round(sb.getProgress() * 100f / Math.max(1, sb.getMax()))); }
        });
        // send the link on the clipboard: a red key with an icon, full width
        clip = new ImageButton(ctx);
        clip.setImageResource(R.drawable.ic_clipboard);
        clip.setColorFilter(0xFFFFFFFF);
        clip.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        StateListDrawable cb = new StateListDrawable();
        cb.addState(new int[]{android.R.attr.state_pressed}, shape(ACCENT_DOWN, false, 18));
        cb.addState(new int[]{}, shape(ACCENT_KEY, false, 18));
        clip.setBackground(cb);
        clip.setPadding(dp(12), dp(12), dp(12), dp(12));
        clip.setStateListAnimator(null);
        clip.setContentDescription("Send link from clipboard");
        key(clip, a::clipboard);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, dp(60));
        cl.topMargin = dp(16);
        whole.addView(clip, cl);
        return whole;
    }

    @Override void render(RemoteModel m) {
        boolean ok = m.connected;
        app.setText(m.active ? m.app.toUpperCase(Locale.ROOT) : "");
        title.setText(m.active ? m.title : ok && m.access ? "Nothing is playing" : "");
        sub.setText(m.active ? m.subtitle : "");
        sub.setVisibility(m.active && !m.subtitle.isEmpty() ? View.VISIBLE : View.GONE);
        seek.setEnabled(ok && m.active && m.canSeek && m.dur > 0);
        seek.setMax((int) Math.max(1, m.dur));
        total.setText(m.active && m.dur > 0 ? RemoteModel.time(m.dur) : "–:––");
        clip.setEnabled(m.configured); clip.setAlpha(m.configured ? 1f : 0.4f);
        if (!m.active) { seek.setProgress(0); elapsed.setText("0:00"); } else tick(m);
        play.setImageResource(m.playing() ? R.drawable.ic_pause : R.drawable.ic_play);
        for (View b : new View[]{prev, back, play, fwd, next, stop, volDown, volUp, mute, volBar}) { b.setEnabled(ok); b.setAlpha(ok ? 1f : 0.4f); }
        mute.setBackground(keyBackground(m.muted ? ACCENT_KEY : KEY, m.muted ? ACCENT_DOWN : KEY_DOWN, true));
        if (!volDragging) { volBar.setMax(m.max); volBar.setProgress(m.level); vol.setText(String.valueOf(m.percent())); }
    }

    @Override void tick(RemoteModel m) {
        if (!m.active || dragging) return;
        long pos = m.position();
        seek.setProgress((int) pos);
        elapsed.setText(RemoteModel.time(pos));
    }

    // ---- keys ----

    private Drawable keyBackground(int fill, int pressed, boolean oval) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, shape(pressed, oval, 40));
        sl.addState(new int[]{}, shape(fill, oval, 40));
        return sl;
    }

    private ImageButton roundIcon(int icon, int sizeDp, int fill, int pressed) {
        ImageButton b = new ImageButton(ctx);
        b.setImageResource(icon);
        b.setColorFilter(0xFFFFFFFF);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setBackground(keyBackground(fill, pressed, true));
        int pad = dp(sizeDp * 28 / 100);
        b.setPadding(pad, pad, pad, pad);
        b.setStateListAnimator(null);
        return b;
    }

    private Button roundText(String label, int fill, int pressed) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(0xFFFFFFFF);
        b.setBackground(keyBackground(fill, pressed, true));
        b.setPadding(0, 0, 0, 0);
        b.setStateListAnimator(null);
        return b;
    }

    private ImageButton rockerKey(int icon) {
        ImageButton b = new ImageButton(ctx);
        b.setImageResource(icon);
        b.setColorFilter(0xFFFFFFFF);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, shape(KEY_DOWN, false, 34));
        sl.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(0x00000000));
        b.setBackground(sl);
        int pad = dp(16);
        b.setPadding(pad, pad, pad, pad);
        b.setStateListAnimator(null);
        return b;
    }

    private void addRow(LinearLayout body, int topDp, View a, View b, View c) {
        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER);
        for (View v : new View[]{a, b, c}) {
            int size = v == play ? 96 : 58;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(size), dp(size));
            if (v != a) lp.leftMargin = dp(18);
            row.addView(v, lp);
        }
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
        rl.topMargin = dp(topDp);
        body.addView(row, rl);
    }

    private void key(View v, Runnable action) {
        v.setOnClickListener(x -> { x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); action.run(); });
    }

    /** A key that repeats while it is held: once at once, then after a short pause about six times a second. */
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

    private void tint(SeekBar sb) {
        ColorStateList red = ColorStateList.valueOf(ACCENT_TEXT);
        sb.setProgressTintList(red);
        sb.setThumbTintList(red);
    }
}
