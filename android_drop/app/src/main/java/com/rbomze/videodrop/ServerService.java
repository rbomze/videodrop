package com.rbomze.videodrop;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.util.*;

public class ServerService extends Service {
    static final String TEST_URL = "testurl";
    static final String TEST_PAGE = "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
        + "<title>Video Drop</title><style>body{font:18px system-ui,sans-serif;background:#161a2e;color:#e8eaf5;display:flex;min-height:100vh;margin:0;align-items:center;justify-content:center;text-align:center}"
        + "div{max-width:30em;padding:1.5em}h1{color:#6be08a;margin:0 0 .4em}p{margin:.4em 0;color:#9aa0c0}</style></head><body><div>"
        + "<h1>\u2713 Video Drop is reachable</h1><p>This browser now trusts the connection to your TV.</p>"
        + "<p>You can close this tab now.</p></div></body></html>";

    // rate limiting: 3 failures within 60 s -> silently ignore that IP for 240 s
    static final int MAX_FAILS = 3;
    static final long WINDOW_MS = 60_000, BLOCK_MS = 240_000;
    private final Map<String, ArrayDeque<Long>> fails = new HashMap<>();
    private final Map<String, Long> blockedUntil = new HashMap<>();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile ServerSocket server;
    private SharedPreferences prefs;
    private String token;
    private volatile List<VideoService> services = new ArrayList<>();
    private volatile List<String> stripParams = new ArrayList<>();

    @Override public int onStartCommand(Intent i, int flags, int id) {
        prefs = getSharedPreferences("cfg", MODE_PRIVATE);
        int port = prefs.getInt("port", 8765);
        token = prefs.getString("token", "changeme");
        ServiceConfig cfg = ServiceConfig.load(this);
        services = cfg.services;
        stripParams = cfg.stripParams;
        for (String p : cfg.problems) DropLog.add("⚠ " + p);
        startForeground(1, notification(port));
        stopServer();
        new Thread(() -> run(port), "http").start();
        return START_STICKY;
    }

    private Notification notification(int port) {
        String ch = "videodrop";
        if (Build.VERSION.SDK_INT >= 26)
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(ch, "Video Drop", NotificationManager.IMPORTANCE_LOW));
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ch) : new Notification.Builder(this);
        return b.setContentTitle("Video Drop is running").setContentText("Listening on port " + port)
            .setSmallIcon(R.drawable.ic_stat).setOngoing(true).build();
    }

    private void run(int port) {
        try (ServerSocket s = new ServerSocket()) {
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(port));
            server = s;
            while (!s.isClosed()) {
                Socket c = s.accept();
                new Thread(() -> handle(c)).start();
            }
        } catch (IOException e) { /* closed or bind failure */ }
    }

    private synchronized boolean isBlocked(String ip) {
        Long until = blockedUntil.get(ip);
        if (until == null) return false;
        if (System.currentTimeMillis() < until) return true;
        blockedUntil.remove(ip);
        return false;
    }

    /** Records a failure; returns true if this failure triggers a block. */
    private synchronized boolean recordFailure(String ip) {
        long now = System.currentTimeMillis();
        ArrayDeque<Long> q = fails.get(ip);
        if (q == null) { q = new ArrayDeque<>(); fails.put(ip, q); }
        q.add(now);
        while (!q.isEmpty() && now - q.peekFirst() > WINDOW_MS) q.removeFirst();
        if (q.size() >= MAX_FAILS) {
            blockedUntil.put(ip, now + BLOCK_MS);
            fails.remove(ip);
            return true;
        }
        return false;
    }

    private void toast(String msg) {
        ui.post(() -> Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show());
    }

    private void handle(Socket c) {
        try (Socket sock = c) {
            String ip = sock.getInetAddress().getHostAddress();
            if (isBlocked(ip)) return; // silent: close without any response

            sock.setSoTimeout(5000);
            BufferedInputStream bin = new BufferedInputStream(sock.getInputStream());
            bin.mark(1);
            int first = bin.read();
            if (first < 0) return;
            bin.reset();
            Conn conn;
            if (first == 0x16) { // TLS ClientHello: serve https on the same port
                try {
                    Conn.Tls t = new Conn.Tls(TlsSupport.context(), bin, sock.getOutputStream());
                    t.handshake();
                    conn = t;
                } catch (Exception e) {
                    // typically the browser rejected the self-signed certificate; not a failed login
                    DropLog.add(ip + "  ⚠ TLS handshake failed (certificate not accepted yet?)");
                    return;
                }
            } else if (first < 0x20 || first > 0x7E) {
                DropLog.add(ip + "  ⚠ ignored non-HTTP data");
                return;
            } else {
                conn = new Conn.Plain(bin, sock.getOutputStream());
            }
            String line = conn.readLine(); // POST / HTTP/1.1
            if (line == null) { conn.close(); return; }
            String[] parts = line.split(" ");
            String method = parts.length >= 1 ? parts[0].toUpperCase(Locale.ROOT) : "";
            int code = 405; String body = "method not allowed", ctype = "text/plain";
            if (method.equals("OPTIONS")) {
                // CORS preflight from a browser extension sending the X-Token header: not a drop, not a failure
                conn.write(("HTTP/1.1 204 No Content\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: POST\r\n"
                    + "Access-Control-Allow-Headers: X-Token, Content-Type\r\nAccess-Control-Max-Age: 600\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                conn.close();
                return;
            }
            if (method.equals("GET") && parts.length >= 2) {
                // Never a drop. A static page, so that a browser can open the address once and accept the certificate.
                if (parts[1].startsWith("/favicon")) { code = 404; body = ""; }
                else { code = 200; ctype = "text/html; charset=utf-8"; body = TEST_PAGE; }
            } else if (method.equals("POST")) {
                // the link is the request body (no escaping needed), the password is in the X-Token header
                int len = 0; String t = null; String h;
                while ((h = conn.readLine()) != null && !h.isEmpty()) {
                    String lh = h.toLowerCase(Locale.ROOT);
                    if (lh.startsWith("x-token:")) t = h.substring(8).trim();
                    else if (lh.startsWith("content-length:")) {
                        try { len = Integer.parseInt(h.substring(15).trim()); } catch (NumberFormatException ignored) {}
                    }
                }
                String url = new String(conn.readBody(Math.max(0, Math.min(len, 4096))).getBytes("ISO-8859-1"), "UTF-8").trim();
                if (!token.equals(t)) {
                    code = 403; body = "bad password";
                    boolean blocked = recordFailure(ip);
                    DropLog.add(ip + "  ✗ wrong password" + (blocked ? " – blocked for 4 min" : ""));
                    toast("Video Drop: rejected request from " + ip);
                } else if (TEST_URL.equals(url)) {
                    // connection/password/certificate check: never opens anything
                    code = 200; body = "ok";
                    DropLog.add(ip + "  ✓ connection test");
                } else {
                    String[] r = drop(ip, url);
                    code = Integer.parseInt(r[0]); body = r[1];
                }
            }
            String status = code == 200 ? "OK" : code == 204 ? "No Content" : code == 403 ? "Forbidden" : code == 404 ? "Not Found" : code == 405 ? "Method Not Allowed" : "Error";
            byte[] payload = body.getBytes("UTF-8");
            conn.write(("HTTP/1.1 " + code + " " + status + "\r\nAccess-Control-Allow-Origin: *\r\nContent-Type: " + ctype
                + "\r\nContent-Length: " + payload.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            if (payload.length > 0) conn.write(payload);
            conn.close();
        } catch (IOException ignored) {}
    }

    /** Finds the service for this link and opens it in that service's app. Returns {HTTP status, body}. */
    private String[] drop(String ip, String link) {
        String url = LinkCleaner.strip(link, stripParams); // no tracking parameters, before matching and opening
        VideoService svc = VideoService.find(services, url);
        if (svc == null) {
            DropLog.add(ip + "  ✗ no service for " + VideoService.redact(url));
            return new String[]{"404", "unsupported link"};
        }
        String target = svc.target(url);
        PackageManager pm = getPackageManager();
        List<String> installed = ServiceConfig.installed(pm, svc);
        if (installed.isEmpty()) {
            DropLog.add(svc.name, ip + "  ✗ " + svc.name + " is not installed");
            toast("Video Drop: " + svc.name + " is not installed");
            return new String[]{"503", "not installed: " + svc.name};
        }
        // the first installed app that actually handles this link (an app can be installed but not ready, e.g. archived)
        for (String pkg : installed) {
            Intent in = new Intent(Intent.ACTION_VIEW, Uri.parse(target)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (pm.resolveActivity(in, 0) == null) continue;
            for (Map.Entry<String, String> e : svc.extras.entrySet()) in.putExtra(e.getKey(), e.getValue());
            try {
                startActivity(in);
                DropLog.add(svc.name, ip + "  ▶ " + VideoService.redact(url));
                toast("Video Drop: opening in " + svc.name);
                return new String[]{"200", "ok " + svc.name};
            } catch (Exception e) {
                DropLog.add(svc.name, ip + "  ✗ could not launch " + pkg);
                return new String[]{"500", "launch failed: " + svc.name};
            }
        }
        DropLog.add(svc.name, ip + "  ✗ " + svc.name + " cannot open this link");
        toast("Video Drop: " + svc.name + " cannot open this link");
        return new String[]{"422", "cannot open this link: " + svc.name};
    }

    private void stopServer() {
        try { if (server != null) server.close(); } catch (IOException ignored) {}
    }

    @Override public void onDestroy() { stopServer(); super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}
