package com.rbomze.videodrop;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.Spanned;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.net.*;
import java.util.*;

/**
 * Two tabs: Config (settings, address, recent drops) and Services (every service with its status:
 * installed / not found). Selecting a service opens its details; Back returns to the list.
 */
public class MainActivity extends Activity {
    private static final int ACCENT = 0xFFFF6B75, TAB_ON = 0xFF3A4180, GOOD = 0xFF6BE08A, WARN = 0xFFFFB86B, DIM = 0xFFAAAAAA;

    private SharedPreferences p;
    private ServiceConfig cfg;
    private LinearLayout tabBar, body;
    private final List<Button> tabs = new ArrayList<>();
    private int current = 0; // 0 = Config, 1 = Services
    private int detail = -1;  // index of the service whose details are shown on the Services tab, or -1 for the list

    // home tab
    private EditText port, token;
    private TextView status, addrView, nameView, certView, logView;
    private static final String PHONE_APP_URL = "https://github.com/rbomze/videodrop/releases/latest/download/video_dropper.apk";
    private ImageView qrView, appQrView;
    private Button permBtn, listenerBtn;   // "Display over other apps" and "Notification access"
    private TextView permHint;
    private static String cachedIp, cachedName; // reverse-DNS name of this TV, looked up once per address
    // service tab
    private TextView svcStatus;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 0);
        p = getSharedPreferences("cfg", MODE_PRIVATE);
        try { TlsSupport.ensureKey(); } catch (Exception ignored) {} // generate the certificate on first launch

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(32);
        root.setPadding(pad, dp(20), pad, dp(8));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        tabBar = new LinearLayout(this);
        hs.addView(tabBar);
        root.addView(hs);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(this);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        // start automatically on first launch / whenever it was left enabled
        if (p.getBoolean("enabled", true)) startForegroundService(new Intent(this, ServerService.class));
        reload();
    }

    @Override protected void onResume() {
        super.onResume();
        DropLog.setListener(() -> runOnUiThread(this::showLogs));
        reload(); // the user may have installed an app, or edited services.json
    }
    @Override protected void onPause() { DropLog.setListener(null); super.onPause(); }

    /** Re-reads services.json and rebuilds the tab strip and the current tab. */
    private void reload() {
        cfg = ServiceConfig.load(this);
        for (String pr : cfg.problems) DropLog.add("⚠ " + pr);
        if (detail >= cfg.services.size()) detail = -1;
        tabBar.removeAllViews();
        tabs.clear();
        addTab("Config", 0);
        addTab("Services", 1);
        select(current, detail);
    }

    private void addTab(String label, int index) {
        Button t = button(label);
        t.setOnClickListener(v -> select(index, -1));
        tabs.add(t);
        tabBar.addView(t);
    }

    private void select(int index, int serviceDetail) {
        current = index;
        detail = serviceDetail;
        for (int i = 0; i < tabs.size(); i++) {
            Button t = tabs.get(i);
            t.setTypeface(null, i == index ? Typeface.BOLD : Typeface.NORMAL);
            t.setBackground(focusable(i == index ? TAB_ON : 0xFF2A2F55));
        }
        // inside a service's details the second tab reads "◀ Services" and has the focus: one press returns to the list
        tabs.get(1).setText(serviceDetail >= 0 ? "◀ Services" : "Services");
        body.removeAllViews();
        logView = null;
        if (index == 0) buildHome();
        else if (detail < 0) buildServiceList();
        else { buildService(cfg.services.get(detail)); tabs.get(1).requestFocus(); }
        showLogs();
    }

    /** Back from a service's details returns to the list instead of leaving the app. */
    @Override public void onBackPressed() {
        if (current == 1 && detail >= 0) select(1, -1); else super.onBackPressed();
    }

    // ---- home tab ----

    private void buildHome() {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(16), 0, 0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        head.addView(logo, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView title = text("VideoDrop", 28, true);
        title.setPadding(dp(16), 0, 0, 0);
        head.addView(title);
        body.addView(head);
        body.addView(text("Opens links from your phone or computer in the right streaming app on this TV.", 15, false));

        status = text("", 15, true);
        status.setPadding(0, dp(12), 0, 0);
        body.addView(status);
        Button start = button("Save & (re)start"), stop = button("Stop");
        LinearLayout row = new LinearLayout(this);
        row.addView(start); row.addView(stop);
        permBtn = button("");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.leftMargin = dp(16);
        row.addView(permBtn, plp);
        listenerBtn = button("");
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
        llp.leftMargin = dp(16);
        row.addView(listenerBtn, llp);
        body.addView(row);
        permHint = text("", 12, false);
        body.addView(permHint);

        body.addView(heading("This TV"));
        LinearLayout tv = new LinearLayout(this);
        tv.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        addrView = text("", 18, true);
        addrView.setTypeface(Typeface.MONOSPACE);
        info.addView(addrView);
        nameView = text("", 14, false);
        nameView.setTypeface(Typeface.MONOSPACE);
        info.addView(nameView);
        certView = text("", 12, false);
        certView.setTypeface(Typeface.MONOSPACE);
        certView.setPadding(0, dp(10), 0, 0);
        info.addView(certView);
        tv.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
        // two QR codes: the download of the phone app (always the latest release), then the setup link
        appQrView = new ImageView(this);
        qrView = new ImageView(this);
        LinearLayout appBlock = qrBlock(R.drawable.ic_phone, "Get the phone app", appQrView);
        LinearLayout setupBlock = qrBlock(R.drawable.ic_setup, "Set up VideoDropper\n(contains the password)", qrView);
        // a fixed width gives the captions room, so they wrap predictably
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(140), -2);
        alp.rightMargin = dp(56);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(150), -2);
        slp.rightMargin = dp(40);
        tv.addView(appBlock, alp);
        tv.addView(setupBlock, slp);
        body.addView(tv);

        body.addView(heading("Settings"));
        body.addView(text("Port", 14, true));
        port = new EditText(this);
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        port.setSingleLine();
        port.setText(String.valueOf(p.getInt("port", 8765)));
        body.addView(port);
        body.addView(text("Password", 14, true));
        token = new EditText(this);
        token.setSingleLine();
        token.setText(p.getString("token", "changeme"));
        body.addView(token);
        body.addView(text("Change the default password. Anyone on your network who knows it can open videos on this TV.", 12, false));

        body.addView(heading("How to use"));
        body.addView(text("1. Install VideoDropper on your phone.\n"
          + "2. Enter this TV's address and password there, and trust its certificate once.\n"
          + "3. In any app, tap Share and pick VideoDropper.", 14, false));

        body.addView(heading("Recent drops"));
        logView = text("", 13, false);
        logView.setTypeface(Typeface.MONOSPACE);
        body.addView(logView);

        start.setOnClickListener(v -> saveAndRestart());
        // Enter (Done) on the on-screen keyboard applies a new port or password right away
        TextView.OnEditorActionListener applyOnEnter = (v, actionId, ev) -> {
            boolean enter = actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO
                || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN);
            if (enter) saveAndRestart();
            return enter;
        };
        port.setImeOptions(EditorInfo.IME_ACTION_DONE);
        token.setImeOptions(EditorInfo.IME_ACTION_DONE);
        port.setOnEditorActionListener(applyOnEnter);
        token.setOnEditorActionListener(applyOnEnter);
        stop.setOnClickListener(v -> {
            p.edit().putBoolean("enabled", false).apply();
            stopService(new Intent(this, ServerService.class));
            reload();
        });
        permBtn.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
            catch (Exception e) { status.setText("Enable “Display over other apps” for VideoDrop in system settings"); status.setTextColor(WARN); }
        });
        listenerBtn.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
            catch (Exception e) {
                permHint.setText("This TV has no screen for “Notification access”. From a computer: adb shell cmd notification allow_listener "
                    + getPackageName() + "/" + MediaListenerService.class.getName());
                permHint.setVisibility(View.VISIBLE);
            }
        });
        updatePermButton();

        boolean on = p.getBoolean("enabled", true);
        status.setText(on ? "● Running" : "○ Stopped");
        status.setTextColor(on ? GOOD : DIM);
        addrView.setText(localIp() + ":" + p.getInt("port", 8765));
        showName();
        certView.setText("Certificate fingerprint (SHA-256):\n" + wrapFingerprint(TlsSupport.fingerprint()));
        updateQr();
    }

    // ---- services tab ----

    /** Every service with its status; select one for details. */
    private void buildServiceList() {
        PackageManager pm = getPackageManager();
        body.addView(heading("Services"));
        if (cfg.services.isEmpty()) body.addView(text("No services defined.", 14, false));
        for (int i = 0; i < cfg.services.size(); i++) {
            final int idx = i;
            VideoService sv = cfg.services.get(i);
            boolean found = !ServiceConfig.installed(pm, sv).isEmpty();
            String status = found ? "installed" : "not found";
            SpannableString label = new SpannableString(sv.name + "    " + (found ? "●" : "○") + " " + status);
            int from = sv.name.length();
            label.setSpan(new ForegroundColorSpan(found ? GOOD : WARN), from, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            Button row = button("");
            row.setText(label);
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            row.setBackground(focusable(0xFF2A2F55));
            row.setOnClickListener(v -> select(1, idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            body.addView(row, lp);
        }
    }

    /** Details of one service: status, package, link patterns. */
    private void buildService(VideoService s) {
        PackageManager pm = getPackageManager();
        body.addView(heading(s.name));
        svcStatus = text("", 16, true);
        body.addView(svcStatus);
        List<String> installed = ServiceConfig.installed(pm, s);
        if (installed.isEmpty()) {
            svcStatus.setText("○ Not found");
            svcStatus.setTextColor(WARN);
            body.addView(text("Looks for: " + String.join(", ", s.apps), 13, false));
        } else {
            String v = ServiceConfig.version(pm, installed.get(0));
            svcStatus.setText("● Installed");
            svcStatus.setTextColor(GOOD);
            body.addView(text(installed.get(0) + (v == null ? "" : "  (version " + v + ")"), 13, false));
            if (installed.size() > 1) body.addView(text("Also installed, used if the first cannot open a link: " + installed.subList(1, installed.size()), 12, false));
        }

        body.addView(heading("Links it opens"));
        for (java.util.regex.Pattern pt : s.patterns) {
            TextView t = text(pt.pattern(), 13, false);
            t.setTypeface(Typeface.MONOSPACE);
            body.addView(t);
        }
        if (!s.extras.isEmpty()) {
            body.addView(heading("Launch extras"));
            TextView t = text(s.extras.toString().replaceAll("^\\{|\\}$", ""), 13, false);
            t.setTypeface(Typeface.MONOSPACE);
            body.addView(t);
        }
        if (!s.rewrites.isEmpty()) {
            body.addView(heading("Rewrite rules"));
            for (VideoService.Rewrite r : s.rewrites) {
                TextView t = text(r.match.pattern() + "\n→ " + r.to, 13, false);
                t.setTypeface(Typeface.MONOSPACE);
                t.setPadding(0, 0, 0, dp(8));
                body.addView(t);
            }
        }
    }

    private void showLogs() {
        if (current == 0 && logView != null) {
            String all = DropLog.text(null);
            logView.setText(all.isEmpty() ? "(nothing yet)" : all);
        }
    }

    /** Stores the port and password from the fields, restarts the server and redraws the screen (and the QR code). */
    private void saveAndRestart() {
        int pn;
        try { pn = Integer.parseInt(port.getText().toString().trim()); } catch (Exception e) { pn = 0; }
        if (pn < 1024 || pn > 65535) { status.setText("Port must be between 1024 and 65535"); status.setTextColor(WARN); return; }
        String tk = token.getText().toString().trim();
        if (tk.isEmpty()) { status.setText("Password must not be empty"); status.setTextColor(WARN); return; }
        boolean changed = pn != p.getInt("port", 8765) || !tk.equals(p.getString("token", "changeme")) || !p.getBoolean("enabled", true);
        p.edit().putInt("port", pn).putString("token", tk).putBoolean("enabled", true).apply();
        startForegroundService(new Intent(this, ServerService.class));
        reload();
        if (changed) Toast.makeText(this, "Saved. VideoDrop restarted on port " + pn + ".", Toast.LENGTH_SHORT).show();
    }

    /**
     * The two permissions VideoDrop asks for, one button each: "Display over other apps" (to open other apps from the
     * background) and "Notification access" (so that the phone's remote control can see what is playing and seek).
     * A normal button: orange with a black cross until it is granted, then grey with a green tick.
     */
    private void updatePermButton() {
        boolean overlay = Settings.canDrawOverlays(this), listener = Playback.accessGranted(this);
        styleButton(permBtn, overlay, "Background", "Grant background permission");
        styleButton(listenerBtn, listener, "Remote", "Grant notification permission for remote");
        StringBuilder hint = new StringBuilder();
        if (!overlay) hint.append("Background permissions: Android needs “Display over other apps” to let VideoDrop open other apps while it runs in the background.");
        if (!listener) hint.append(hint.length() > 0 ? "\n" : "")
            .append("Remote access: the phone's remote control needs “Notification access” to show what is playing and to seek. VideoDrop never reads notifications.");
        permHint.setText(hint);
        permHint.setVisibility(hint.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void styleButton(Button b, boolean granted, String grantedText, String missingText) {
        if (granted) {
            SpannableString t = new SpannableString("✔ " + grantedText);
            t.setSpan(new ForegroundColorSpan(GOOD), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setText(t);
            b.setTextColor(0xFFFFFFFF);
            // nothing else to do: a new button already has the same grey as the other buttons
        } else {
            b.setText("✖ " + missingText);
            b.setTextColor(0xFF000000);
            // the normal button shape, tinted orange (a lighter orange while the D-pad has it selected)
            b.setBackgroundTintList(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}}, new int[]{0xFFFFC266, 0xFFFF9800}));
        }
    }

    /** The fingerprint on four lines of eight bytes each, so that it takes little width. */
    private static String wrapFingerprint(String fp) {
        String[] b = fp.split(":");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length; i++) sb.append(b[i]).append(i == b.length - 1 ? "" : (i % 8 == 7 ? "\n" : ":"));
        return sb.toString();
    }

    /**
     * The QR code next to the address: a videodrop://setup link with the name (or IP), port, password and
     * certificate fingerprint, which any camera app can open on the phone.
     */
    private void updateQr() {
        if (qrView == null) return;
        boolean[][] setup = null;
        final String ip = localIp();
        if (!ip.startsWith("<")) {
            String host = ip.equals(cachedIp) && cachedName != null ? cachedName : ip;
            try {
                setup = QrCode.encode("videodrop://setup?h=" + URLEncoder.encode(host, "UTF-8") + "&p=" + p.getInt("port", 8765)
                    + "&t=" + URLEncoder.encode(p.getString("token", "changeme"), "UTF-8") + "&f=" + TlsSupport.fingerprint().replace(":", ""));
            } catch (Exception e) { setup = null; } // e.g. a password too long for a QR code
        }
        boolean[][] app = QrCode.encode(PHONE_APP_URL);
        // both codes sit on the same size of white square: the smaller code just gets a wider margin
        int outer = Math.max(app.length, setup == null ? 0 : setup.length) + 6;
        showCode(appQrView, app, outer);
        if (setup == null) qrView.setImageDrawable(null); else showCode(qrView, setup, outer);
    }

    /** Draws the QR code, dark on a white square of outer x outer modules (the code is centred). */
    private void showCode(ImageView view, boolean[][] m, int outer) {
        int quiet = (outer - m.length) / 2;
        int scale = Math.max(4, dp(128) / outer); // big enough to scan easily from a metre or two
        int size = outer * scale;
        int[] px = new int[size * size];
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                int mx = x / scale - quiet, my = y / scale - quiet;
                boolean dark = mx >= 0 && my >= 0 && mx < m.length && my < m.length && m[my][mx];
                px[y * size + x] = dark ? 0xFF000000 : 0xFFFFFFFF;
            }
        view.setImageBitmap(Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888));
    }

    /** A small icon above a QR code, with a short caption below it. */
    private LinearLayout qrBlock(int icon, String caption, ImageView code) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView ic = new ImageView(this);
        ic.setImageResource(icon);
        ic.setColorFilter(0xFFAAAAAA);
        b.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.topMargin = dp(6);
        b.addView(code, cp);
        TextView t = text(caption, 12, false);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = dp(4);
        b.addView(t, tp);
        return b;
    }

    /** The name your router's DNS has for this TV (e.g. "sonytv.lan"), shown under the address if there is one. */
    private void showName() {
        final String ip = localIp();
        if (ip.startsWith("<")) return;
        if (ip.equals(cachedIp)) { setName(cachedName); return; }
        new Thread(() -> {
            String n = null;
            try {
                String h = InetAddress.getByName(ip).getCanonicalHostName();
                if (h != null && !h.isEmpty() && !h.equals(ip)) n = h.replaceAll("\\.$", "");
            } catch (Exception ignored) {}
            final String name = n;
            runOnUiThread(() -> { cachedIp = ip; cachedName = name; setName(name); });
        }).start();
    }

    private void setName(String name) {
        if (nameView != null && current == 0) { nameView.setText(name == null ? "" : "also: " + name + ":" + p.getInt("port", 8765)); updateQr(); }
    }

    // ---- helpers ----

    private static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces()))
                if (ni.isUp() && !ni.isLoopback())
                    for (InetAddress a : Collections.list(ni.getInetAddresses()))
                        if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
        } catch (Exception ignored) {}
        return "<tv-ip>";
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }
    private TextView heading(String s) {
        TextView t = text(s, 20, true);
        t.setPadding(0, dp(24), 0, dp(4));
        t.setTextColor(ACCENT);
        return t;
    }
    /** A background that shows clearly which item the remote's D-pad has selected. */
    private android.graphics.drawable.Drawable focusable(int color) {
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.GradientDrawable on = new android.graphics.drawable.GradientDrawable();
        on.setColor(0xFF5A66C8);
        on.setStroke(dp(3), 0xFFFFFFFF);
        sl.addState(new int[]{android.R.attr.state_focused}, on);
        sl.addState(new int[]{android.R.attr.state_pressed}, on);
        sl.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(color));
        return sl;
    }
    private Button button(String s) { Button b = new Button(this); b.setText(s); b.setAllCaps(false); return b; }
}
