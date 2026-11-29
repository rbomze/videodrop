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
    /** Set by the "VideoDropper + Remote" share target after the TV has taken the link: open on the Remote tab. */
    static final String EXTRA_REMOTE = "remote";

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
    private TextView rStatus, rHint, rSetup;
    private Button rOpenConfig;
    private FrameLayout skinHost;
    private android.hardware.camera2.CameraManager camera;
    private String torchId;
    private final android.hardware.camera2.CameraManager.TorchCallback torchCallback = new android.hardware.camera2.CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean enabled) { if (id.equals(torchId)) { model.torch = enabled; renderRemote(); } }
    };
    private LinearLayout bar; // the tabs
    private View rControls;
    private RemoteSkin skin;
    private String skinId;
    private final RemoteModel model = new RemoteModel();
    private long ignorePushUntil;
    private final Runnable tick = new Runnable() {
        @Override public void run() { updateProgress(); if (resumed && tab == TAB_REMOTE) ui.postDelayed(this, 250); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = Store.prefs(this);
        camera = (android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE);
        try { // the camera with a flash (the back one)
            for (String id : camera.getCameraIdList()) {
                android.hardware.camera2.CameraCharacteristics cc = camera.getCameraCharacteristics(id);
                if (Boolean.TRUE.equals(cc.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE))) { torchId = id; break; }
            }
        } catch (android.hardware.camera2.CameraAccessException ignored) {}
        model.hasTorch = torchId != null;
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

        l.addView(heading("Remote skin"));
        l.addView(text("The look of the Remote tab.", 12, false));
        Spinner skins = new Spinner(this);
        String[] labels = new String[RemoteSkin.IDS.length];
        for (int k = 0; k < labels.length; k++) labels[k] = RemoteSkin.create(RemoteSkin.IDS[k]).label();
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        skins.setAdapter(ad);
        String cur = p.getString("skin", RemoteSkin.DEFAULT);
        for (int k = 0; k < RemoteSkin.IDS.length; k++) if (RemoteSkin.IDS[k].equals(cur)) skins.setSelection(k);
        skins.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View v, int pos, long id) {
                String sel = RemoteSkin.IDS[pos];
                if (sel.equals(skinId)) return;
                p.edit().putString("skin", sel).apply();
                applySkin(sel);
            }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        l.addView(skins);

        configScroll = new ScrollView(this);
        configScroll.addView(l);
        remoteScroll = new ScrollView(this);
        remoteScroll.setFillViewport(true); // the remote uses the full height
        remoteScroll.addView(buildRemote());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        bar = new LinearLayout(this);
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

    @Override protected void onResume() {
        super.onResume(); resumed = true;
        if (torchId != null) camera.registerTorchCallback(torchCallback, ui); // tells the state of the flashlight at once, and when it changes
        if (tab == TAB_REMOTE) startRemote();
    }

    /** Leaving the app (or the screen) disconnects the remote control. */
    @Override protected void onPause() { resumed = false; stopRemote(); if (torchId != null) camera.unregisterTorchCallback(torchCallback); super.onPause(); }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        String w = i.getStringExtra(EXTRA_WARNING);
        if (w != null) { cfg = Store.load(this); refresh(); showWarning(w); select(TAB_CONFIG); }
        else if (i.getBooleanExtra(EXTRA_REMOTE, false)) select(TAB_REMOTE); // came from "VideoDropper + Remote" after the TV took the link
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
        updateTabBar();
        tabRemote.setBackgroundColor(which == TAB_REMOTE ? 0xFF3A4180 : 0xFF2A2F55);
        tabConfig.setBackgroundColor(which == TAB_CONFIG ? 0xFF3A4180 : 0xFF2A2F55);
        tabRemote.setTypeface(null, which == TAB_REMOTE ? Typeface.BOLD : Typeface.NORMAL);
        tabConfig.setTypeface(null, which == TAB_CONFIG ? Typeface.BOLD : Typeface.NORMAL);
        remoteScroll.setVisibility(which == TAB_REMOTE ? View.VISIBLE : View.GONE);
        configScroll.setVisibility(which == TAB_CONFIG ? View.VISIBLE : View.GONE);
        if (which == TAB_REMOTE) { if (resumed) startRemote(); } else stopRemote(); // only connected while the Remote tab is in front
    }

    // ---- remote control ----

    private LinearLayout buildRemote() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(12), 0, 0); // the remote itself runs edge to edge

        rStatus = text("", 14, true);
        rStatus.setPadding(dp(20), 0, dp(20), dp(6));
        r.addView(rStatus);
        rHint = text("", 12, false);
        rHint.setPadding(dp(20), 0, dp(20), dp(8));
        r.addView(rHint);

        // shown when the TV is not set up yet
        rSetup = text("Set up your TV first: enter its address and trust its certificate, or scan the QR code shown by VideoDrop on the TV.", 15, false);
        rSetup.setPadding(dp(20), dp(16), dp(20), dp(8));
        r.addView(rSetup);
        rOpenConfig = button("Open Config");
        rOpenConfig.setOnClickListener(v -> select(TAB_CONFIG));
        LinearLayout.LayoutParams ocl = new LinearLayout.LayoutParams(-1, -2);
        ocl.setMargins(dp(16), 0, dp(16), 0);
        r.addView(rOpenConfig, ocl);

        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        rControls = c;
        skinHost = new FrameLayout(this);
        c.addView(skinHost, new LinearLayout.LayoutParams(-1, 0, 1f)); // takes the whole height

        r.addView(c, new LinearLayout.LayoutParams(-1, 0, 1f));

        applySkin(p.getString("skin", RemoteSkin.DEFAULT));
        return r;
    }

    /** Builds the skin with this id into the Remote tab (the look of the remote; chosen in the Config tab). */
    private void applySkin(String id) {
        skinId = id;
        skin = RemoteSkin.create(id);
        skinHost.removeAllViews();
        skinHost.addView(skin.build(this, actions));
        updateTabBar();
        renderRemote();
    }

    /** A full-screen skin has no tab bar on the Remote tab; the Config tab always has one. */
    private void updateTabBar() {
        if (bar != null) bar.setVisibility(tab == TAB_REMOTE && skin != null && skin.fullScreen() ? View.GONE : View.VISIBLE);
    }

    /** What the keys of a skin do. */
    private final RemoteActions actions = new RemoteActions() {
        // an explicit pause or play: Android holds a single play/pause key back for about 0.3 s (it waits for a double tap), pause and play it passes on at once
        public void toggle() { command(model.playing() ? "{\"cmd\":\"pause\"}" : model.state.isEmpty() ? "{\"cmd\":\"toggle\"}" : "{\"cmd\":\"play\"}"); }
        public void stop() { command("{\"cmd\":\"stop\"}"); }
        public void next() { command("{\"cmd\":\"next\"}"); }
        public void previous() { command("{\"cmd\":\"prev\"}"); }
        // ten seconds: through the media session when the app allows seeking, otherwise with the rewind / fast-forward keys
        public void back() { command(model.canSeek ? "{\"cmd\":\"skip\",\"delta\":-10000}" : "{\"cmd\":\"rew\"}"); }
        public void forward() { command(model.canSeek ? "{\"cmd\":\"skip\",\"delta\":10000}" : "{\"cmd\":\"ff\"}"); }
        public void seek(long ms) {
            model.pos = ms; model.stamp = SystemClock.elapsedRealtime();
            ignorePushUntil = model.stamp + 1500; // do not jump back to a push that was sent before the seek
            command("{\"cmd\":\"seek\",\"pos\":" + ms + "}");
        }
        public void volume(int delta) { command("{\"cmd\":\"volume\",\"delta\":" + delta + "}"); }
        public void volumeSet(int percent) { command("{\"cmd\":\"volume\",\"set\":" + percent + "}"); }
        public void mute() { command("{\"cmd\":\"mute\"}"); }
        public void clipboard() { sendClipboard(); }
        public void openConfig() { select(TAB_CONFIG); }
        public void flashlight() {
            if (torchId == null) return;
            try { camera.setTorchMode(torchId, !model.torch); } catch (android.hardware.camera2.CameraAccessException | IllegalArgumentException ignored) {}
        }
    };

    private void startRemote() {
        if (remote != null) return;
        cfg = Store.load(this);
        model.active = false; model.state = ""; model.access = true; model.connected = false;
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
        model.connected = st == RemoteClient.State.CONNECTED;
        if (!model.connected) { model.active = false; model.state = ""; }
        renderRemote();
    }

    private void onRemoteMessage(String json) {
        try {
            JSONObject o = new JSONObject(json);
            switch (o.optString("type")) {
                case "hello":
                    model.access = o.optBoolean("access", true);
                    command("{\"cmd\":\"state\"}");
                    command("{\"cmd\":\"playback\"}");
                    break;
                case "playback":
                    model.access = o.optBoolean("access", true);
                    model.active = o.optBoolean("active", false);
                    if (SystemClock.elapsedRealtime() < ignorePushUntil && model.active) { /* a seek is under way: keep the position we set */ }
                    else if (model.active) { model.pos = o.optLong("pos", -1); model.stamp = SystemClock.elapsedRealtime(); }
                    if (model.active) {
                        model.app = o.optString("app"); model.title = o.optString("title"); model.subtitle = o.optString("subtitle");
                        model.state = o.optString("state"); model.dur = o.optLong("dur", 0); model.canSeek = o.optBoolean("canSeek", false);
                    }
                    break;
                case "volume":
                    model.max = Math.max(1, o.optInt("max", 100)); model.level = o.optInt("level"); model.muted = o.optBoolean("muted", false);
                    break;
                default: return;
            }
            renderRemote();
        } catch (org.json.JSONException ignored) {}
    }

    private void command(String json) { if (remote != null) remote.send(json); }

    private void updateProgress() { if (skin != null) skin.tick(model); }

    /** Draws everything on the Remote tab from the current state. */
    private void renderRemote() {
        if (rStatus == null) return;
        boolean unset = connState == RemoteClient.State.STOPPED_CONFIG && !configured();
        boolean ok = connState == RemoteClient.State.CONNECTED;
        model.connected = ok;
        model.configured = configured();
        rSetup.setVisibility(unset ? View.VISIBLE : View.GONE);
        rOpenConfig.setVisibility(unset || connState == RemoteClient.State.STOPPED_CERT || connState == RemoteClient.State.STOPPED_AUTH ? View.VISIBLE : View.GONE);
        rControls.setVisibility(unset ? View.GONE : View.VISIBLE);
        // a skin that shows LINK itself needs no text line that comes and goes (it would move the remote)
        boolean linkShown = skin != null && skin.showsLink() && (ok || connState == RemoteClient.State.CONNECTING || connState == RemoteClient.State.RETRYING);
        rStatus.setVisibility(linkShown ? View.GONE : View.VISIBLE);
        switch (connState) {
            case CONNECTED: rStatus.setText("● Connected"); rStatus.setTextColor(0xFF6BE08A); break;
            case CONNECTING: rStatus.setText("Connecting to the TV…"); rStatus.setTextColor(0xFFAAAAAA); break;
            case RETRYING: rStatus.setText("○ " + connDetail + " Trying again…"); rStatus.setTextColor(0xFFFFB86B); break;
            default: rStatus.setText(unset ? "" : "✗ " + connDetail); rStatus.setTextColor(0xFFFF8A92); break;
        }
        rHint.setText(ok && !model.access ? "Progress and seeking need “Remote access” on the TV (Notification access for VideoDrop). The buttons and the volume work without it." : "");
        rHint.setVisibility(rHint.getText().length() == 0 ? View.GONE : View.VISIBLE);

        if (skin != null) skin.render(model);
    }

    // the phone's volume buttons control the TV's volume while the Remote tab is open
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (tab == TAB_REMOTE && remote != null && remote.connected() && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            actions.volume(keyCode == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1); // one step per press, like the TV's own remote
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
