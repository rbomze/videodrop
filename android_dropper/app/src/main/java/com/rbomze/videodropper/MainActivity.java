package com.rbomze.videodropper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.widget.*;
import java.util.Locale;
import org.json.JSONObject;

public class MainActivity extends Activity {
    static final String EXTRA_WARNING = "warning";

    private SharedPreferences p;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private EditText ip, port, token;
    private CheckBox https;
    private TextView warn, certStatus, result;
    private Button trust;
    private DropClient.Config cfg;

    // the two tabs
    private static final int TAB_REMOTE = 0, TAB_CONFIG = 1;
    private int tab = -1;
    private boolean resumed;
    private Button tabRemote, tabConfig;
    private ScrollView configScroll, remoteScroll;

    // remote control
    private RemoteClient remote;
    private RemoteClient.State connState = RemoteClient.State.CONNECTING;
    private String connDetail = "";
    private TextView rStatus, rHint, rApp, rTitle, rSub, rElapsed, rTotal, rVolText, rSetup;
    private SeekBar rSeek, rVol;
    private ImageButton rPlay, rPrev, rNext, rStop, rVolDown, rVolUp, rMute;
    private Button rBack, rFwd, rClip, rOpenConfig;
    private View rControls;
    private boolean pAccess = true, pActive, pCanSeek, dragging;
    private String pApp = "", pTitle = "", pSub = "", pState = "";
    private long pPos, pDur, pStamp, ignorePushUntil;
    private int vLevel, vMax = 100;
    private boolean vMuted, volDragging;
    private final Runnable tick = new Runnable() {
        @Override public void run() { updateProgress(); if (resumed && tab == TAB_REMOTE) ui.postDelayed(this, 250); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = Store.prefs(this);
        cfg = Store.load(this);

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(20), dp(20), dp(28));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        head.addView(logo, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView title = text("VideoDropper", 24, true);
        title.setPadding(dp(14), 0, 0, 0);
        head.addView(title);
        l.addView(head);

        warn = text("", 14, true);
        warn.setTextColor(0xFFFFB3B8);
        warn.setBackgroundColor(0xFF4A1C26);
        warn.setPadding(dp(12), dp(10), dp(12), dp(10));
        warn.setVisibility(View.GONE);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, -2);
        wl.topMargin = dp(14);
        l.addView(warn, wl);

        l.addView(text("Share a link from any app and pick “VideoDropper”: it opens on your TV in the matching app.", 14, false));

        l.addView(heading("Target"));
        ip = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, cfg.ip, "e.g. 192.168.1.50");
        port = field(InputType.TYPE_CLASS_NUMBER, String.valueOf(cfg.port), "8765");
        token = field(InputType.TYPE_CLASS_TEXT, cfg.token, "changeme");
        addField(l, "TV IP address", "Shown in VideoDrop on the TV. Give the TV a fixed IP in your router.", ip);
        addField(l, "Port", "Shown in VideoDrop on the TV (default 8765).", port);
        addField(l, "Password", "Must match the password in VideoDrop on the TV.", token);

        https = new CheckBox(this);
        https.setText("Use HTTPS (recommended)");
        https.setChecked(cfg.https);
        l.addView(https);

        certStatus = text("", 14, true);
        l.addView(certStatus);
        trust = button("Trust certificate…");
        l.addView(trust);
        l.addView(text("Tap the button, compare the fingerprint with the one in VideoDrop on the TV and confirm. Needed once.", 12, false));

        Button test = button("Test connection");
        l.addView(test);
        result = text("", 14, true);
        l.addView(result);

        configScroll = new ScrollView(this);
        configScroll.addView(l);
        remoteScroll = new ScrollView(this);
        remoteScroll.addView(buildRemote());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        tabRemote = tabButton("Remote");
        tabConfig = tabButton("Config");
        bar.addView(tabRemote, new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(tabConfig, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(bar);
        FrameLayout pages = new FrameLayout(this);
        pages.addView(remoteScroll);
        pages.addView(configScroll);
        root.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        tabRemote.setOnClickListener(v -> select(TAB_REMOTE));
        tabConfig.setOnClickListener(v -> select(TAB_CONFIG));

        TextWatcher watch = new SimpleWatcher(this::onEdit);
        ip.addTextChangedListener(watch); port.addTextChangedListener(watch); token.addTextChangedListener(watch);
        https.setOnCheckedChangeListener((v, on) -> onEdit());
        trust.setOnClickListener(v -> trustCertificate());
        test.setOnClickListener(v -> run(DropClient.TEST_URL));

        refresh();
        String w = getIntent().getStringExtra(EXTRA_WARNING);
        if (w != null) showWarning(w);
        else if (cfg.https && DropClient.validHost(cfg.ip) && DropClient.needsTrust(cfg)) showWarning("The TV's certificate isn't trusted yet. Tap “Trust certificate…” to continue.");
        select(w == null && configured() ? TAB_REMOTE : TAB_CONFIG); // not set up yet: start on Config
    }

    /** The TV's address is entered and, with HTTPS, its certificate is trusted. */
    private boolean configured() {
        return DropClient.validHost(cfg.ip) && DropClient.validPort(cfg.port) && !(cfg.https && DropClient.needsTrust(cfg));
    }

    @Override protected void onResume() { super.onResume(); resumed = true; if (tab == TAB_REMOTE) startRemote(); }

    /** Leaving the app (or the screen) disconnects the remote control. */
    @Override protected void onPause() { resumed = false; stopRemote(); super.onPause(); }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        String w = i.getStringExtra(EXTRA_WARNING);
        if (w != null) { cfg = Store.load(this); refresh(); showWarning(w); select(TAB_CONFIG); }
    }

    // ---- editing ----

    private void onEdit() {
        cfg.ip = ip.getText().toString().trim();
        try { cfg.port = Integer.parseInt(port.getText().toString().trim()); } catch (Exception e) { cfg.port = 0; }
        cfg.token = token.getText().toString().trim();
        cfg.https = https.isChecked();
        p.edit().putString("ip", cfg.ip).putInt("port", cfg.port).putString("token", cfg.token).putBoolean("https", cfg.https).apply();
        result.setText("");
        showWarning(cfg.https && DropClient.validHost(cfg.ip) && DropClient.needsTrust(cfg)
            ? "The TV's certificate isn't trusted yet. Tap “Trust certificate…” to continue." : "");
        refresh();
    }

    private void refresh() {
        box(ip, !cfg.ip.isEmpty() && !DropClient.validHost(cfg.ip));
        box(port, !DropClient.validPort(cfg.port));
        box(token, false);
        boolean show = cfg.https;
        certStatus.setVisibility(show ? View.VISIBLE : View.GONE);
        trust.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            if (!DropClient.validHost(cfg.ip)) { certStatus.setText("Enter the TV's IP address first."); certStatus.setTextColor(0xFFAAAAAA); }
            else if (DropClient.needsTrust(cfg)) { certStatus.setText("✗ Certificate of " + DropClient.trustKey(cfg) + " not trusted yet"); certStatus.setTextColor(0xFFFFB86B); }
            else { certStatus.setText("✓ Certificate of " + DropClient.trustKey(cfg) + " trusted"); certStatus.setTextColor(0xFF6BE08A); }
            trust.setEnabled(DropClient.validHost(cfg.ip) && DropClient.validPort(cfg.port));
        }
    }

    private void showWarning(String msg) {
        warn.setText("⚠ " + msg);
        warn.setVisibility(msg == null || msg.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---- actions ----

    /** Connects, shows the certificate fingerprint and lets the user pin it. */
    private void trustCertificate() {
        final String host = cfg.ip; final int pt = cfg.port;
        result.setText("Connecting…"); result.setTextColor(0xFFAAAAAA);
        new Thread(() -> {
            String fp = null, err = null;
            try { fp = DropClient.fetchFingerprint(host, pt); } catch (Exception e) { err = e.getMessage(); }
            final String f = fp, e = err;
            ui.post(() -> {
                if (f == null) {
                    result.setText("✗ No secure connection to " + host + ":" + pt + ". Is the TV on and VideoDrop running? " + (e == null ? "" : "(" + e + ")"));
                    result.setTextColor(0xFFFF8A92);
                    return;
                }
                result.setText("");
                new AlertDialog.Builder(this)
                    .setTitle("Trust this certificate?")
                    .setMessage(host + ":" + pt + "\n\nSHA-256 fingerprint:\n" + f
                        + "\n\nOnly continue if it matches the fingerprint shown in VideoDrop on your TV.")
                    .setPositiveButton("Trust", (d, w) -> {
                        p.edit().putString("pinKey", host + ":" + pt).putString("pinFp", f).apply();
                        cfg = Store.load(this);
                        showWarning("");
                        refresh();
                        run(DropClient.TEST_URL);
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            });
        }).start();
    }

    private void sendClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        String link = null;
        if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            link = LinkExtractor.extract(t == null ? null : t.toString());
        }
        if (link == null) { Toast.makeText(this, "No link found in the clipboard.", Toast.LENGTH_SHORT).show(); return; }
        sendLink(link);
    }

    /** Sends a link from the Remote tab and reports the outcome in a message. */
    private void sendLink(String link) {
        cfg = Store.load(this);
        final DropClient.Config c = cfg;
        Toast.makeText(this, "Sending to TV…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            DropClient.Result r = DropClient.send(c, link);
            ui.post(() -> {
                Toast.makeText(this, (r.ok() ? "✓ " : "⚠ ") + r.msg, Toast.LENGTH_LONG).show();
                if (r.kind == DropClient.Kind.CERT_CHANGED) { p.edit().remove("pinKey").remove("pinFp").apply(); cfg = Store.load(this); refresh(); showWarning(r.msg); select(TAB_CONFIG); }
                else if (r.kind == DropClient.Kind.TRUST || r.kind == DropClient.Kind.CONFIG || r.kind == DropClient.Kind.AUTH) { showWarning(r.msg); select(TAB_CONFIG); }
            });
        }).start();
    }

    /** Sends a link (or the test placeholder) and shows the outcome here. */
    private void run(String link) {
        cfg = Store.load(this);
        result.setText("Sending…"); result.setTextColor(0xFFAAAAAA);
        final DropClient.Config c = cfg;
        new Thread(() -> {
            DropClient.Result r = DropClient.send(c, link);
            ui.post(() -> {
                setResult(r.ok(), r.msg);
                if (r.kind == DropClient.Kind.CERT_CHANGED) {
                    p.edit().remove("pinKey").remove("pinFp").apply();
                    cfg = Store.load(this); refresh();
                    showWarning(r.msg);
                } else if (r.kind == DropClient.Kind.TRUST || r.kind == DropClient.Kind.CONFIG || r.kind == DropClient.Kind.AUTH) showWarning(r.msg);
                else if (r.ok()) showWarning("");
            });
        }).start();
    }

    private void setResult(boolean ok, String msg) {
        result.setText((ok ? "✓ " : "✗ ") + msg);
        result.setTextColor(ok ? 0xFF6BE08A : 0xFFFF8A92);
    }

    // ---- tabs ----

    private Button tabButton(String label) {
        Button b = button(label);
        b.setTextSize(15);
        return b;
    }

    private void select(int which) {
        if (tab == which) { if (which == TAB_REMOTE && resumed && remote == null) startRemote(); return; }
        tab = which;
        tabRemote.setBackgroundColor(which == TAB_REMOTE ? 0xFF3A4180 : 0xFF2A2F55);
        tabConfig.setBackgroundColor(which == TAB_CONFIG ? 0xFF3A4180 : 0xFF2A2F55);
        tabRemote.setTypeface(null, which == TAB_REMOTE ? Typeface.BOLD : Typeface.NORMAL);
        tabConfig.setTypeface(null, which == TAB_CONFIG ? Typeface.BOLD : Typeface.NORMAL);
        remoteScroll.setVisibility(which == TAB_REMOTE ? View.VISIBLE : View.GONE);
        configScroll.setVisibility(which == TAB_CONFIG ? View.VISIBLE : View.GONE);
        if (which == TAB_REMOTE) { if (resumed) startRemote(); } else stopRemote(); // only connected while the Remote tab is in front
    }

    // ---- remote control ----

    // colours of the remote
    private static final int PANEL = 0xFF262A3F, SCREEN = 0xFF14161F, KEY = 0xFF353B57, KEY_DOWN = 0xFF5560A0, ACCENT_KEY = 0xFFFF3B47, ACCENT_DOWN = 0xFFFF7078, ACCENT_TEXT = 0xFFFF6B75;

    private LinearLayout buildRemote() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(16), dp(12), dp(16), dp(28));

        rStatus = text("", 14, true);
        rStatus.setPadding(dp(4), 0, 0, dp(6));
        r.addView(rStatus);
        rHint = text("", 12, false);
        rHint.setPadding(dp(4), 0, dp(4), dp(8));
        r.addView(rHint);

        // shown when the TV is not set up yet
        rSetup = text("Set up your TV first: enter its address and trust its certificate, or scan the QR code shown by VideoDrop on the TV.", 15, false);
        rSetup.setPadding(dp(4), dp(16), dp(4), dp(8));
        r.addView(rSetup);
        rOpenConfig = button("Open Config");
        rOpenConfig.setOnClickListener(v -> select(TAB_CONFIG));
        r.addView(rOpenConfig);

        rControls = new LinearLayout(this);
        LinearLayout c = (LinearLayout) rControls;
        c.setOrientation(LinearLayout.VERTICAL);

        // the body of the remote
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(16), dp(16), dp(16), dp(22));
        body.setBackground(rounded(PANEL, 30));
        c.addView(body, new LinearLayout.LayoutParams(-1, -2));

        // the display: what is playing, and the progress bar (drag it to seek)
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(16), dp(14), dp(16), dp(10));
        screen.setBackground(rounded(SCREEN, 18));
        body.addView(screen, new LinearLayout.LayoutParams(-1, -2));
        rApp = text("", 12, true);
        rApp.setTextColor(ACCENT_TEXT);
        screen.addView(rApp);
        rTitle = text("", 20, true);
        screen.addView(rTitle);
        rSub = text("", 13, false);
        screen.addView(rSub);
        LinearLayout prog = new LinearLayout(this);
        prog.setGravity(Gravity.CENTER_VERTICAL);
        rElapsed = text("0:00", 12, false);
        rTotal = text("0:00", 12, false);
        rSeek = new SeekBar(this);
        tint(rSeek);
        prog.addView(rElapsed);
        prog.addView(rSeek, new LinearLayout.LayoutParams(0, -2, 1f));
        prog.addView(rTotal);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2);
        pl.topMargin = dp(10);
        screen.addView(prog, pl);
        rSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) { if (fromUser) rElapsed.setText(fmt(progress)); }
            public void onStartTrackingTouch(SeekBar sb) { dragging = true; }
            public void onStopTrackingTouch(SeekBar sb) {
                dragging = false;
                sb.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                pPos = sb.getProgress(); pStamp = SystemClock.elapsedRealtime();
                ignorePushUntil = pStamp + 1500; // do not jump back to a push that was sent before the seek
                command("{\"cmd\":\"seek\",\"pos\":" + sb.getProgress() + "}");
            }
        });

        // the keys: a big play/pause in the middle with ten seconds back and forward at its sides,
        // and previous / stop / next below
        rBack = roundText("−10", 58, KEY, KEY_DOWN);
        rPlay = roundIcon(R.drawable.ic_play, 96, ACCENT_KEY, ACCENT_DOWN);
        rFwd = roundText("+10", 58, KEY, KEY_DOWN);
        LinearLayout k1 = keyRow(rBack, rPlay, rFwd, 18);
        LinearLayout.LayoutParams k1l = new LinearLayout.LayoutParams(-2, -2);
        k1l.topMargin = dp(24);
        body.addView(k1, k1l);
        rPrev = roundIcon(R.drawable.ic_prev, 58, KEY, KEY_DOWN);
        rStop = roundIcon(R.drawable.ic_stop, 58, KEY, KEY_DOWN);
        rNext = roundIcon(R.drawable.ic_next, 58, KEY, KEY_DOWN);
        LinearLayout k2 = keyRow(rPrev, rStop, rNext, 18);
        LinearLayout.LayoutParams k2l = new LinearLayout.LayoutParams(-2, -2);
        k2l.topMargin = dp(16);
        body.addView(k2, k2l);
        key(rPrev, () -> command("{\"cmd\":\"prev\"}"));
        key(rNext, () -> command("{\"cmd\":\"next\"}"));
        key(rPlay, () -> command("{\"cmd\":\"toggle\"}"));
        key(rStop, () -> command("{\"cmd\":\"stop\"}"));
        // ten seconds: through the media session when the app allows seeking, otherwise with the rewind / fast-forward keys
        key(rBack, () -> command(pCanSeek ? "{\"cmd\":\"skip\",\"delta\":-10000}" : "{\"cmd\":\"rew\"}"));
        key(rFwd, () -> command(pCanSeek ? "{\"cmd\":\"skip\",\"delta\":10000}" : "{\"cmd\":\"ff\"}"));

        // volume: a rocker (plus on top, minus below, the level between) and a mute key; held keys repeat
        LinearLayout rocker = new LinearLayout(this);
        rocker.setOrientation(LinearLayout.VERTICAL);
        rocker.setGravity(Gravity.CENTER_HORIZONTAL);
        rocker.setBackground(rounded(SCREEN, 40));
        rVolUp = rockerKey(R.drawable.ic_vol_up);
        rVolDown = rockerKey(R.drawable.ic_vol_down);
        rVolText = text("0", 18, true);
        rVolText.setGravity(Gravity.CENTER);
        rocker.addView(rVolUp, new LinearLayout.LayoutParams(dp(76), dp(66)));
        rocker.addView(rVolText, new LinearLayout.LayoutParams(dp(76), -2));
        rocker.addView(rVolDown, new LinearLayout.LayoutParams(dp(76), dp(66)));
        rMute = roundIcon(R.drawable.ic_mute, 58, KEY, KEY_DOWN);
        LinearLayout vrow = new LinearLayout(this);
        vrow.setGravity(Gravity.CENTER_VERTICAL);
        vrow.addView(rocker, new LinearLayout.LayoutParams(dp(76), dp(200)));
        View gap = new View(this);
        vrow.addView(gap, new LinearLayout.LayoutParams(dp(40), 1));
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER_HORIZONTAL);
        side.addView(rMute, new LinearLayout.LayoutParams(dp(58), dp(58)));
        TextView ml = text("Mute", 11, false);
        ml.setGravity(Gravity.CENTER);
        side.addView(ml);
        vrow.addView(side);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(-2, -2);
        vl.topMargin = dp(26);
        body.addView(vrow, vl);
        hold(rVolUp, () -> command("{\"cmd\":\"volume\",\"delta\":" + volumeStep() + "}"));
        hold(rVolDown, () -> command("{\"cmd\":\"volume\",\"delta\":-" + volumeStep() + "}"));
        key(rMute, () -> command("{\"cmd\":\"mute\"}"));
        rVol = new SeekBar(this);
        rVol.setMax(100);
        tint(rVol);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(18);
        body.addView(rVol, sl);
        rVol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) { if (fromUser) rVolText.setText(String.valueOf(Math.round(progress * 100f / vMax))); }
            public void onStartTrackingTouch(SeekBar sb) { volDragging = true; }
            public void onStopTrackingTouch(SeekBar sb) { volDragging = false; command("{\"cmd\":\"volume\",\"set\":" + Math.round(sb.getProgress() * 100f / vMax) + "}"); }
        });

        // a link from the clipboard: just a button
        rClip = button("Send link from clipboard");
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = dp(20);
        c.addView(rClip, cl);
        rClip.setOnClickListener(x -> sendClipboard());

        r.addView(rControls);
        renderRemote();
        return r;
    }

    // ---- the look and feel of the keys ----

    private android.graphics.drawable.GradientDrawable shape(int color, boolean oval, int radiusDp) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(oval ? android.graphics.drawable.GradientDrawable.OVAL : android.graphics.drawable.GradientDrawable.RECTANGLE);
        d.setColor(color);
        if (!oval) d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private android.graphics.drawable.Drawable rounded(int color, int radiusDp) { return shape(color, false, radiusDp); }

    /** A key's background: the colour, a lighter one while pressed. */
    private android.graphics.drawable.Drawable keyBackground(int fill, int pressed, boolean oval) {
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, shape(pressed, oval, 40));
        sl.addState(new int[]{}, shape(fill, oval, 40));
        return sl;
    }

    private ImageButton roundIcon(int icon, int sizeDp, int fill, int pressed) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setColorFilter(0xFFFFFFFF);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setBackground(keyBackground(fill, pressed, true));
        int pad = dp(sizeDp * 28 / 100);
        b.setPadding(pad, pad, pad, pad);
        b.setStateListAnimator(null);
        return b;
    }

    private Button roundText(String label, int sizeDp, int fill, int pressed) {
        Button b = new Button(this);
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

    /** One of the two halves of the volume rocker: no background of its own, a lighter patch while pressed. */
    private ImageButton rockerKey(int icon) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setColorFilter(0xFFFFFFFF);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, shape(KEY_DOWN, false, 34));
        sl.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(0x00000000));
        b.setBackground(sl);
        int pad = dp(16);
        b.setPadding(pad, pad, pad, pad);
        b.setStateListAnimator(null);
        return b;
    }

    /** Three round keys side by side. */
    private LinearLayout keyRow(View a, View b, View c, int gapDp) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        for (View v : new View[]{a, b, c}) {
            int size = v == rPlay ? 96 : 58;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(size), dp(size));
            if (v != a) lp.leftMargin = dp(gapDp);
            row.addView(v, lp);
        }
        return row;
    }

    /** Every key press gives a small vibration, like pressing a button. */
    private void key(View v, Runnable action) {
        v.setOnClickListener(x -> { x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); action.run(); });
    }

    /** A key that repeats while it is held (the volume keys): once at once, then after a short pause about six times a second. */
    private void hold(View v, Runnable action) {
        final Runnable repeat = new Runnable() { @Override public void run() { action.run(); v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); ui.postDelayed(this, 160); } };
        v.setOnTouchListener((x, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    x.setPressed(true);
                    x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (x.isEnabled()) { action.run(); ui.postDelayed(repeat, 450); }
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    x.setPressed(false);
                    ui.removeCallbacks(repeat);
                    return true;
                default: return true;
            }
        });
    }

    /** The red of the app for the sliders. */
    private void tint(SeekBar sb) {
        android.content.res.ColorStateList red = android.content.res.ColorStateList.valueOf(ACCENT_TEXT);
        sb.setProgressTintList(red);
        sb.setThumbTintList(red);
    }

    private void startRemote() {
        if (remote != null) return;
        cfg = Store.load(this);
        pActive = false; pState = ""; pAccess = true;
        if (!configured()) { connState = RemoteClient.State.STOPPED_CONFIG; connDetail = ""; renderRemote(); return; }
        connState = RemoteClient.State.CONNECTING; connDetail = "";
        renderRemote();
        remote = new RemoteClient(cfg, new RemoteClient.Listener() {
            public void onState(RemoteClient.State st, String detail) { ui.post(() -> onRemoteState(st, detail)); }
            public void onMessage(String json) { ui.post(() -> onRemoteMessage(json)); }
        });
        remote.start();
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    private void stopRemote() {
        ui.removeCallbacks(tick);
        if (remote != null) { remote.stop(); remote = null; }
    }

    private void onRemoteState(RemoteClient.State st, String detail) {
        if (remote == null) return; // stopped meanwhile
        connState = st; connDetail = detail;
        if (st == RemoteClient.State.STOPPED_CERT && detail.contains("changed")) { // the TV has a new certificate: the old trust is void
            p.edit().remove("pinKey").remove("pinFp").apply();
            cfg = Store.load(this); refresh();
            showWarning(detail);
        }
        if (st != RemoteClient.State.CONNECTED) { pActive = false; pState = ""; }
        renderRemote();
    }

    private void onRemoteMessage(String json) {
        try {
            JSONObject o = new JSONObject(json);
            switch (o.optString("type")) {
                case "hello":
                    pAccess = o.optBoolean("access", true);
                    command("{\"cmd\":\"state\"}");
                    command("{\"cmd\":\"playback\"}");
                    break;
                case "playback":
                    pAccess = o.optBoolean("access", true);
                    pActive = o.optBoolean("active", false);
                    if (SystemClock.elapsedRealtime() < ignorePushUntil && pActive) { /* a seek is under way: keep the position we set */ }
                    else if (pActive) { pPos = o.optLong("pos", -1); pStamp = SystemClock.elapsedRealtime(); }
                    if (pActive) {
                        pApp = o.optString("app"); pTitle = o.optString("title"); pSub = o.optString("subtitle");
                        pState = o.optString("state"); pDur = o.optLong("dur", 0); pCanSeek = o.optBoolean("canSeek", false);
                    }
                    break;
                case "volume":
                    vMax = Math.max(1, o.optInt("max", 100)); vLevel = o.optInt("level"); vMuted = o.optBoolean("muted", false);
                    break;
                default: return;
            }
            renderRemote();
        } catch (org.json.JSONException ignored) {}
    }

    private void command(String json) { if (remote != null) remote.send(json); }

    /** One step per press, like the TV's own remote (the same for the on-screen buttons and the phone's volume buttons). */
    private int volumeStep() { return 1; }

    private static String fmt(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60) : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** The position now: the last one the TV reported plus the time that has passed while playing. */
    private long position() {
        long pos = pPos;
        if ("playing".equals(pState) && pos >= 0) pos += SystemClock.elapsedRealtime() - pStamp;
        return pDur > 0 ? Math.max(0, Math.min(pos, pDur)) : Math.max(0, pos);
    }

    private void updateProgress() {
        if (!pActive || dragging || rSeek == null) return;
        long pos = position();
        rSeek.setProgress((int) pos);
        rElapsed.setText(fmt(pos));
    }

    /** Draws everything on the Remote tab from the current state. */
    private void renderRemote() {
        if (rStatus == null) return;
        boolean unset = connState == RemoteClient.State.STOPPED_CONFIG && !configured();
        boolean ok = connState == RemoteClient.State.CONNECTED;
        rSetup.setVisibility(unset ? View.VISIBLE : View.GONE);
        rOpenConfig.setVisibility(unset || connState == RemoteClient.State.STOPPED_CERT || connState == RemoteClient.State.STOPPED_AUTH ? View.VISIBLE : View.GONE);
        rControls.setVisibility(unset ? View.GONE : View.VISIBLE);
        switch (connState) {
            case CONNECTED: rStatus.setText("● Connected"); rStatus.setTextColor(0xFF6BE08A); break;
            case CONNECTING: rStatus.setText("Connecting to the TV…"); rStatus.setTextColor(0xFFAAAAAA); break;
            case RETRYING: rStatus.setText("○ " + connDetail + " Trying again…"); rStatus.setTextColor(0xFFFFB86B); break;
            default: rStatus.setText(unset ? "" : "✗ " + connDetail); rStatus.setTextColor(0xFFFF8A92); break;
        }
        rHint.setText(ok && !pAccess ? "Progress and seeking need “Remote access” on the TV (Notification access for VideoDrop). The buttons and the volume work without it." : "");
        rHint.setVisibility(rHint.getText().length() == 0 ? View.GONE : View.VISIBLE);

        rApp.setText(pActive ? pApp.toUpperCase(Locale.ROOT) : "");
        rTitle.setText(pActive ? pTitle : ok ? (pAccess ? "Nothing is playing" : "") : "");
        rSub.setText(pActive ? pSub : "");
        rSub.setVisibility(pActive && !pSub.isEmpty() ? View.VISIBLE : View.GONE);
        boolean seekable = ok && pActive && pCanSeek && pDur > 0;
        rSeek.setEnabled(seekable);
        rSeek.setMax((int) Math.max(1, pDur));
        rTotal.setText(pActive && pDur > 0 ? fmt(pDur) : "–:––");
        if (!pActive) { rSeek.setProgress(0); rElapsed.setText("0:00"); } else updateProgress();
        rPlay.setImageResource("playing".equals(pState) || "buffering".equals(pState) ? R.drawable.ic_pause : R.drawable.ic_play);
        for (View b : new View[]{rPrev, rBack, rPlay, rFwd, rNext, rStop, rVolDown, rVolUp, rMute, rVol}) { b.setEnabled(ok); b.setAlpha(ok ? 1f : 0.4f); }
        rMute.setBackground(keyBackground(vMuted ? ACCENT_KEY : KEY, vMuted ? ACCENT_DOWN : KEY_DOWN, true)); // lit while muted
        if (!volDragging) { rVol.setMax(vMax); rVol.setProgress(vLevel); rVolText.setText(String.valueOf(Math.round(vLevel * 100f / vMax))); }
        rClip.setEnabled(configured());
    }

    // the phone's volume buttons control the TV's volume while the Remote tab is open
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (tab == TAB_REMOTE && remote != null && remote.connected() && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            command("{\"cmd\":\"volume\",\"delta\":" + (keyCode == KeyEvent.KEYCODE_VOLUME_UP ? "" : "-") + volumeStep() + "}");
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (tab == TAB_REMOTE && remote != null && remote.connected() && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) return true;
        return super.onKeyUp(keyCode, event);
    }

    // ---- small view helpers ----

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private TextView heading(String s) {
        TextView t = text(s, 18, true);
        t.setPadding(0, dp(22), 0, dp(4));
        t.setTextColor(0xFFFF6B75);
        return t;
    }

    private EditText field(int type, String value, String hint) {
        EditText e = new EditText(this);
        e.setInputType(type); e.setSingleLine(); e.setText(value); e.setHint(hint);
        e.setHintTextColor(0xFF6E7497);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        box(e, false);
        return e;
    }

    private void addLabel(LinearLayout l, String label, String description) {
        TextView t = text(label, 15, true);
        t.setPadding(0, dp(14), 0, 0);
        l.addView(t);
        l.addView(text(description, 12, false));
    }

    /** Label + short description above a field. */
    private void addField(LinearLayout l, String label, String description, EditText field) {
        addLabel(l, label, description);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(4);
        l.addView(field, lp);
    }

    /** A visible, rounded text box; red outline when the value is invalid. */
    private void box(EditText e, boolean bad) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(0xFF1E2342);
        d.setCornerRadius(dp(8));
        d.setStroke(dp(bad ? 2 : 1), bad ? 0xFFFF3B47 : 0xFF4B5390);
        e.setBackground(d);
    }

    private Button button(String s) { Button b = new Button(this); b.setText(s); b.setAllCaps(false); return b; }

    private static class SimpleWatcher implements TextWatcher {
        private final Runnable r;
        SimpleWatcher(Runnable r) { this.r = r; }
        public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
        public void onTextChanged(CharSequence s, int a, int b, int c) {}
        public void afterTextChanged(Editable e) { r.run(); }
    }
}
