package com.rbomze.videodrop;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.Spanned;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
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
        body.addView(row);

        body.addView(heading("This TV"));
        addrView = text("", 18, true);
        addrView.setTypeface(Typeface.MONOSPACE);
        body.addView(addrView);
        nameView = text("", 14, false);
        nameView.setTypeface(Typeface.MONOSPACE);
        body.addView(nameView);
        certView = text("", 12, false);
        certView.setTypeface(Typeface.MONOSPACE);
        certView.setPadding(0, dp(6), 0, 0);
        body.addView(certView);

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

        body.addView(heading("Launch permission"));
        body.addView(text("Android only lets background apps open other apps if “Display over other apps” is allowed for VideoDrop. Required once.", 14, false));
        Button overlay = button("Open permission settings");
        body.addView(overlay);

        start.setOnClickListener(v -> {
            int pn;
            try { pn = Integer.parseInt(port.getText().toString().trim()); } catch (Exception e) { pn = 0; }
            if (pn < 1024 || pn > 65535) { status.setText("Port must be between 1024 and 65535"); status.setTextColor(WARN); return; }
            String tk = token.getText().toString().trim();
            if (tk.isEmpty()) { status.setText("Password must not be empty"); status.setTextColor(WARN); return; }
            p.edit().putInt("port", pn).putString("token", tk).putBoolean("enabled", true).apply();
            startForegroundService(new Intent(this, ServerService.class));
            reload();
        });
        stop.setOnClickListener(v -> {
            p.edit().putBoolean("enabled", false).apply();
            stopService(new Intent(this, ServerService.class));
            reload();
        });
        overlay.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
            catch (Exception e) { status.setText("Enable “Display over other apps” for VideoDrop in system settings"); }
        });

        boolean on = p.getBoolean("enabled", true);
        status.setText(on ? "● Running" : "○ Stopped");
        status.setTextColor(on ? GOOD : DIM);
        addrView.setText(localIp() + ":" + p.getInt("port", 8765));
        showName();
        certView.setText("Certificate fingerprint (SHA-256):\n" + TlsSupport.fingerprint());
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
        if (nameView != null && current == 0) nameView.setText(name == null ? "" : "also: " + name + ":" + p.getInt("port", 8765));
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
