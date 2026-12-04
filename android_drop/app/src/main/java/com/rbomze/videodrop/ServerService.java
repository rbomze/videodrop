package com.rbomze.videodrop;

import android.app.*;
import android.content.*;
import android.media.AudioManager;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.view.KeyEvent;
import android.widget.Toast;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class ServerService extends Service {
    static final String TEST_URL = "testurl";
    static final String TEST_PAGE = "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
        + "<title>VideoDrop</title><style>body{font:18px system-ui,sans-serif;background:#161a2e;color:#e8eaf5;display:flex;min-height:100vh;margin:0;align-items:center;justify-content:center;text-align:center}"
        + "div{max-width:30em;padding:1.5em}h1{color:#6be08a;margin:0 0 .4em}p{margin:.4em 0;color:#9aa0c0}</style></head><body><div>"
        + "<h1>\u2713 VideoDrop is reachable</h1><p>This browser now trusts the connection to your TV.</p>"
        + "<p>You can close this tab now.</p></div></body></html>";

    // wrong passwords: 3 within 60 s -> that IP is ignored for 240 s (see Gate)
    private final Gate gate = new Gate();

    // a request must be complete and answered within this time, however slowly its bytes arrive
    static final int REQUEST_LIMIT_S = 10;
    private static final ScheduledThreadPoolExecutor DEADLINES = new ScheduledThreadPoolExecutor(1);
    static { DEADLINES.setRemoveOnCancelPolicy(true); }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile ServerSocket server;
    private SharedPreferences prefs;
    private String token;
    private volatile List<VideoService> services = new ArrayList<>();
    private volatile List<String> stripParams = new ArrayList<>();

    // the remote control connections (WebSocket on the same port)
    static final int WS_MAX_CONNECTIONS = 4, WS_IDLE_MS = 20_000, WS_MAX_MESSAGE = 16 * 1024;
    private final Set<Socket> remotes = Collections.synchronizedSet(new HashSet<>());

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
                new NotificationChannel(ch, "VideoDrop", NotificationManager.IMPORTANCE_LOW));
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ch) : new Notification.Builder(this);
        return b.setContentTitle("VideoDrop is running").setContentText("Listening on port " + port)
            .setSmallIcon(R.drawable.ic_stat).setOngoing(true).build();
    }

    private void run(int port) {
        try (ServerSocket s = new ServerSocket()) {
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(port));
            server = s;
            while (!s.isClosed()) {
                Socket c = s.accept();
                String ip = c.getInetAddress().getHostAddress();
                if (!gate.enter(ip)) { // too many connections: close it at once
                    try { c.close(); } catch (IOException ignored) {}
                    continue;
                }
                new Thread(() -> { try { handle(c); } finally { gate.leave(ip); } }).start();
            }
        } catch (IOException e) { /* closed or bind failure */ }
    }

    private void toast(String msg) {
        ui.post(() -> Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show());
    }

    private void handle(Socket c) {
        // closing the socket ends a read that is waiting
        ScheduledFuture<?> limit = DEADLINES.schedule(() -> { try { c.close(); } catch (IOException ignored) {} }, REQUEST_LIMIT_S, TimeUnit.SECONDS);
        try (Socket sock = c) {
            String ip = sock.getInetAddress().getHostAddress();
            if (gate.isBlocked(ip, SystemClock.elapsedRealtime())) return; // silent: close without any response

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
            Map<String, String> hdr = readHeaders(conn);
            if (method.equals("GET") && parts.length >= 2) {
                if ("websocket".equalsIgnoreCase(hdr.get("upgrade"))) { remote(sock, conn, ip, hdr, limit); return; }
                // Never a drop. A static page, so that a browser can open the address once and accept the certificate.
                if (parts[1].startsWith("/favicon")) { code = 404; body = ""; }
                else { code = 200; ctype = "text/html; charset=utf-8"; body = TEST_PAGE; }
            } else if (method.equals("POST")) {
                // the link is the request body (no escaping needed), the password is in the X-Token header
                int len = 0;
                try { len = Integer.parseInt(hdr.getOrDefault("content-length", "0")); } catch (NumberFormatException ignored) {}
                String url = new String(conn.readBody(Math.max(0, Math.min(len, 4096))).getBytes("ISO-8859-1"), "UTF-8").trim();
                Gate.Auth auth = authorize(ip, hdr.get("x-token"));
                if (auth == Gate.Auth.BLOCKED) return; // blocked meanwhile: silent, even if this password is right
                if (auth != Gate.Auth.OK) {
                    code = 403; body = "bad password";
                } else if (TEST_URL.equals(url)) {
                    // connection/password/certificate check: never opens anything
                    code = 200; body = "ok";
                    DropLog.add(ip + "  ✓ connection test");
                } else {
                    String[] r = drop(ip, url);
                    code = Integer.parseInt(r[0]); body = r[1];
                }
            }
            respond(conn, code, ctype, body);
            conn.close();
        } catch (IOException ignored) {
        } finally { limit.cancel(false); }
    }

    /** The request headers (names in lower case), up to a blank line. */
    private static Map<String, String> readHeaders(Conn conn) throws IOException {
        Map<String, String> h = new HashMap<>();
        String line;
        // count the LINES: repeating one header would never make the map larger
        for (int n = 0; n < 64 && (line = conn.readLine()) != null && !line.isEmpty(); n++) {
            int colon = line.indexOf(':');
            if (colon > 0) h.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
        }
        return h;
    }

    private static void respond(Conn conn, int code, String ctype, String body) throws IOException {
        String status = code == 200 ? "OK" : code == 204 ? "No Content" : code == 400 ? "Bad Request" : code == 403 ? "Forbidden" : code == 404 ? "Not Found"
            : code == 405 ? "Method Not Allowed" : code == 503 ? "Service Unavailable" : "Error";
        byte[] payload = body.getBytes("UTF-8");
        conn.write(("HTTP/1.1 " + code + " " + status + "\r\nAccess-Control-Allow-Origin: *\r\nContent-Type: " + ctype
            + "\r\nContent-Length: " + payload.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        if (payload.length > 0) conn.write(payload);
    }

    /** Compares the password; a wrong one counts towards the block, is logged and shown. */
    private Gate.Auth authorize(String ip, String given) {
        Gate.Auth auth = gate.check(ip, token, given, SystemClock.elapsedRealtime());
        if (auth == Gate.Auth.WRONG || auth == Gate.Auth.WRONG_NOW_BLOCKED) {
            DropLog.add(ip + "  ✗ wrong password" + (auth == Gate.Auth.WRONG_NOW_BLOCKED ? " – blocked for 4 min" : ""));
            toast("VideoDrop: rejected request from " + ip);
        }
        return auth;
    }

    /**
     * A remote control session: the connection is upgraded to a WebSocket (same port, same password in the
     * X-Token header). The phone sends commands as JSON text messages; the TV answers.
     */
    private void remote(Socket sock, Conn conn, String ip, Map<String, String> h, ScheduledFuture<?> limit) throws IOException {
        String key = h.get("sec-websocket-key");
        boolean valid = h.getOrDefault("connection", "").toLowerCase(Locale.ROOT).contains("upgrade")
            && "13".equals(h.get("sec-websocket-version")) && key != null && key.length() == 24;
        if (!valid) { respond(conn, 400, "text/plain", "bad websocket request"); conn.close(); return; }
        Gate.Auth auth = authorize(ip, h.get("x-token"));
        if (auth == Gate.Auth.BLOCKED) return;
        if (auth != Gate.Auth.OK) { respond(conn, 403, "text/plain", "bad password"); conn.close(); return; }
        boolean room;
        synchronized (remotes) { room = remotes.size() < WS_MAX_CONNECTIONS && remotes.add(sock); }
        if (!room) { respond(conn, 503, "text/plain", "too many connections"); conn.close(); return; }
        limit.cancel(false); // a remote control session stays open; it has its own idle timeout
        try {
            conn.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
                + WebSocket.acceptKey(key) + "\r\n\r\n").getBytes("UTF-8"));
            sock.setSoTimeout(WS_IDLE_MS);
            WebSocket ws = new WebSocket(new WebSocket.Io() {
                public int read() throws IOException { return conn.read(); }
                public void write(byte[] b) throws IOException { conn.write(b); }
            }, WS_MAX_MESSAGE);
            DropLog.add(ip + "  ⇄ remote control connected");
            Thread pusher = null;
            try {
                ws.sendText("{\"type\":\"hello\",\"app\":\"VideoDrop\",\"protocol\":1,\"access\":" + Playback.accessGranted(this) + "}");
                // What is playing and the volume are pushed to the phone when they change, and only then: the media sessions and the
                // system tell us (ChangeWatcher), there is no timer. While it plays nothing is sent: the phone runs the clock itself and
                // only needs to hear about a jump of the position (a seek), which the session reports as a change too.
                final Object signal = new Object();
                final boolean[] dirty = {false};
                final ChangeWatcher watcher = new ChangeWatcher(this, () -> { synchronized (signal) { dirty[0] = true; signal.notifyAll(); } });
                watcher.start();
                pusher = new Thread(() -> {
                    String lastKey = "", lastVolume = "";
                    long sentPos = -1, sentAt = 0;
                    boolean wasPlaying = false;
                    try {
                        try { // what the phone is going to ask for anyway: remember it, send nothing
                            JSONObject o = new JSONObject(Playback.json(this));
                            sentPos = o.optLong("pos", -1); sentAt = android.os.SystemClock.elapsedRealtime();
                            wasPlaying = "playing".equals(o.optString("state")); o.remove("pos"); lastKey = o.toString();
                            lastVolume = volumeState();
                        } catch (JSONException ignored) {}
                        while (!Thread.currentThread().isInterrupted()) {
                            synchronized (signal) {
                                // the 60 s is only a safety net (an app that does not report, access granted later): it checks, it does not send by itself
                                if (!dirty[0]) signal.wait(60000);
                                dirty[0] = false;
                            }
                            watcher.refresh();
                            Thread.sleep(30); // a change usually comes as several callbacks at once: look once
                            synchronized (signal) { dirty[0] = false; }
                            try {
                                String now = Playback.json(this);
                                JSONObject o = new JSONObject(now);
                                long pos = o.optLong("pos", -1);
                                o.remove("pos");
                                String sig = o.toString();
                                long clock = android.os.SystemClock.elapsedRealtime();
                                long expected = wasPlaying ? sentPos + (clock - sentAt) : sentPos; // where the phone's clock is now
                                boolean jumped = pos >= 0 && sentPos >= 0 && Math.abs(pos - expected) > 1500;
                                if (!sig.equals(lastKey) || jumped) { ws.sendText(now); lastKey = sig; sentPos = pos; sentAt = clock; wasPlaying = "playing".equals(o.optString("state")); }
                                String vol = volumeState();
                                if (!vol.equals(lastVolume)) { ws.sendText(vol); lastVolume = vol; }
                            } catch (JSONException ignored) {}
                        }
                    } catch (InterruptedException | IOException ignored) {
                    } finally { watcher.stop(); }
                }, "remote-push");
                pusher.setDaemon(true);
                pusher.start();
                long seen = ws.framesReceived();
                int quiet = 0;
                while (true) {
                    String msg;
                    try { msg = ws.readText(); }
                    catch (WebSocket.IdleException e) {
                        // silence for a whole timeout: ask once; if even that gets no answer, the phone is gone
                        if (ws.framesReceived() != seen) { quiet = 0; seen = ws.framesReceived(); }
                        if (++quiet >= 2) { ws.close(1001, "no answer"); break; }
                        ws.sendPing();
                        continue;
                    }
                    if (msg == null) break; // the phone closed the connection
                    quiet = 0; seen = ws.framesReceived();
                    ws.sendText(command(msg));
                }
            } catch (WebSocket.ProtocolException e) {
                ws.close(e.code, e.getMessage());
            } catch (IOException ignored) {
            } finally {
                if (pusher != null) pusher.interrupt();
                DropLog.add(ip + "  ⇄ remote control disconnected");
            }
        } finally {
            remotes.remove(sock);
        }
    }

    /** The commands that are sent to the playing app as the TV's media keys. */
    private static final Map<String, Integer> MEDIA_KEYS = new HashMap<>();
    static {
        MEDIA_KEYS.put("play", KeyEvent.KEYCODE_MEDIA_PLAY);
        MEDIA_KEYS.put("pause", KeyEvent.KEYCODE_MEDIA_PAUSE);
        MEDIA_KEYS.put("toggle", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        MEDIA_KEYS.put("stop", KeyEvent.KEYCODE_MEDIA_STOP);
        MEDIA_KEYS.put("next", KeyEvent.KEYCODE_MEDIA_NEXT);
        MEDIA_KEYS.put("prev", KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        MEDIA_KEYS.put("ff", KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
        MEDIA_KEYS.put("rew", KeyEvent.KEYCODE_MEDIA_REWIND);
    }

    /**
     * One command from the phone; returns the answer as JSON.
     *   play, pause, toggle, stop, next, prev, ff, rew   media keys for the playing app
     *   volume {delta: -10..10} or {set: 0..100 percent}, mute   the TV's volume; the answer carries the volume
     *   state   the volume;   ping
     */
    private String command(String message) {
        try {
            JSONObject o = new JSONObject(message);
            String cmd = o.optString("cmd", "");
            Integer key = MEDIA_KEYS.get(cmd);
            if (key != null) {
                long t = SystemClock.uptimeMillis();
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, 0));
                am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, key, 0));
                return new JSONObject().put("type", "ack").put("cmd", cmd).toString();
            }
            switch (cmd) {
                case "ping": return "{\"type\":\"pong\"}";
                case "state": return volumeState();
                case "playback": return Playback.json(this);
                case "seek": Playback.seek(this, o.optLong("pos", 0)); return Playback.json(this);
                case "skip": Playback.skip(this, o.optLong("delta", 0)); return Playback.json(this);
                case "mute": {
                    volumeState(); // remembers the current level before the mute hides it
                    ((AudioManager) getSystemService(AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
                    return volumeState();
                }
                case "volume": {
                    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                    if (o.has("set")) {
                        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                        int pct = Math.max(0, Math.min(100, o.optInt("set")));
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(pct / 100f * max), AudioManager.FLAG_SHOW_UI);
                    } else {
                        int delta = Math.max(-10, Math.min(10, o.optInt("delta")));
                        // the TV's own volume bar is shown by the LAST step, so that it displays the level we end up at
                        // (shown by the first one it would stop at the level after one step of the several)
                        int steps = Math.abs(delta);
                        for (int i = 0; i < steps; i++)
                            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, delta > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, i == steps - 1 ? AudioManager.FLAG_SHOW_UI : 0);
                    }
                    return volumeState();
                }
                default: return "{\"type\":\"error\",\"error\":\"unknown command\"}";
            }
        } catch (JSONException e) {
            return "{\"type\":\"error\",\"error\":\"bad message\"}";
        }
    }

    /** The last volume level seen while not muted: Android reports 0 for a muted stream, but the level is still there. */
    private volatile int lastLevel;

    /**
     * The TV's volume as JSON: level out of max, whether it is muted, and whether the TV has a fixed volume (then it
     * cannot be changed). While muted, the level is the one from before the mute, not Android's 0.
     */
    private String volumeState() throws JSONException {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        boolean muted = am.isStreamMute(AudioManager.STREAM_MUSIC);
        int level = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (!muted) lastLevel = level; else level = lastLevel;
        return new JSONObject().put("type", "volume")
            .put("level", level).put("max", am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
            .put("muted", muted).put("fixed", am.isVolumeFixed()).toString();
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
            toast("VideoDrop: " + svc.name + " is not installed");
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
                toast("VideoDrop: opening in " + svc.name);
                return new String[]{"200", "ok " + svc.name};
            } catch (Exception e) {
                DropLog.add(svc.name, ip + "  ✗ could not launch " + pkg);
                return new String[]{"500", "launch failed: " + svc.name};
            }
        }
        DropLog.add(svc.name, ip + "  ✗ " + svc.name + " cannot open this link");
        toast("VideoDrop: " + svc.name + " cannot open this link");
        return new String[]{"422", "cannot open this link: " + svc.name};
    }

    private void stopServer() {
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        synchronized (remotes) { for (Socket r : remotes) try { r.close(); } catch (IOException ignored) {} }
    }

    @Override public void onDestroy() { stopServer(); super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}
