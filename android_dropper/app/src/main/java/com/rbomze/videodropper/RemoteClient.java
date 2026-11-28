package com.rbomze.videodropper;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

/**
 * The phone's remote control connection to the TV: one WebSocket to the VideoDrop app (same port as the
 * links, same password, certificate pinned like everywhere else). It reconnects by itself while it is
 * running, and gives up for good on problems that retrying cannot fix (wrong password, changed certificate).
 * Plain Java (no Android classes). The listener is called on a background thread.
 */
final class RemoteClient {
    enum State { CONNECTING, CONNECTED, RETRYING, STOPPED_AUTH, STOPPED_CONFIG, STOPPED_CERT }

    interface Listener {
        void onState(State state, String detail);
        /** A JSON text message from the TV (hello, playback, volume, ...). */
        void onMessage(String json);
    }

    /** A problem that retrying cannot fix. */
    private static final class Fatal extends IOException {
        final State state;
        Fatal(State state, String message) { super(message); this.state = state; }
    }

    private final DropClient.Config cfg;
    private final Listener listener;
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "remote-send"); t.setDaemon(true); return t; });
    private volatile boolean running;
    private volatile Thread worker;
    private volatile Socket socket;
    private volatile WebSocket ws;
    private volatile boolean connectedBefore;

    RemoteClient(DropClient.Config cfg, Listener listener) { this.cfg = cfg; this.listener = listener; }

    void start() {
        running = true;
        worker = new Thread(this::loop, "remote");
        worker.setDaemon(true);
        worker.start();
    }

    /** Disconnects and stops for good (a stopped client is not reused). */
    void stop() {
        running = false;
        sender.shutdownNow();
        final Socket s = socket;
        final Thread w = worker;
        socket = null; ws = null;
        // Closing a TLS socket sends a final message, which Android forbids on the main thread (this is called from there).
        new Thread(() -> {
            if (s != null) try { s.close(); } catch (IOException ignored) {}
            if (w != null) w.interrupt();
        }, "remote-close").start();
    }

    /** Sends a command (a JSON text) to the TV; ignored while not connected. */
    void send(String json) {
        final WebSocket w = ws;
        if (w == null || !running) return;
        try {
            sender.execute(() -> {
                try { w.sendText(json); } catch (IOException e) { closeSocket(); } // the read loop notices and reconnects
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {}
    }

    boolean connected() { return ws != null; }

    private void state(State s, String detail) { if (running || s.name().startsWith("STOPPED")) listener.onState(s, detail); }

    private void closeSocket() {
        Socket s = socket;
        socket = null; ws = null;
        if (s != null) try { s.close(); } catch (IOException ignored) {}
    }

    private void loop() {
        int attempt = 0;
        while (running) {
            state(State.CONNECTING, "");
            String detail;
            connectedBefore = false;
            try {
                connectOnce();
                detail = "The connection to the TV was lost.";
            } catch (Fatal f) {
                state(f.state, f.getMessage());
                return;
            } catch (IOException e) {
                detail = e.getMessage() == null ? "TV not reachable." : e.getMessage();
            }
            closeSocket();
            if (!running) return;
            attempt = connectedBefore ? 0 : attempt + 1;
            state(State.RETRYING, detail);
            try { Thread.sleep(Math.min(15000, 1000L << Math.min(attempt, 4))); } catch (InterruptedException e) { return; }
        }
    }

    /** Connects, upgrades to a WebSocket and reads until the connection ends. Returns normally if it ended after being established. */
    private void connectOnce() throws IOException {
        if (!DropClient.validHost(cfg.ip) || !DropClient.validPort(cfg.port)) throw new Fatal(State.STOPPED_CONFIG, "Enter the TV's address in the Config tab.");
        if (DropClient.needsTrust(cfg)) throw new Fatal(State.STOPPED_CERT, "Trust the TV's certificate in the Config tab (or scan the setup QR code on the TV).");
        Socket s;
        try {
            if (cfg.https) {
                SSLSocket ss = (SSLSocket) DropClient.pinnedContext(cfg.pinFp).getSocketFactory().createSocket();
                ss.connect(new InetSocketAddress(cfg.ip, cfg.port), 5000);
                ss.setSoTimeout(8000);
                ss.startHandshake();
                s = ss;
            } else {
                s = new Socket();
                s.connect(new InetSocketAddress(cfg.ip, cfg.port), 5000);
                s.setSoTimeout(8000);
            }
        } catch (SSLException e) {
            for (Throwable t = e; t != null; t = t.getCause())
                if (t instanceof DropClient.PinMismatch) throw new Fatal(State.STOPPED_CERT, "The TV's certificate changed (VideoDrop reinstalled?). Trust it again in the Config tab, or scan the setup QR code.");
            throw new IOException("Secure connection to the TV failed.");
        } catch (IOException e) {
            throw new IOException("TV not reachable at " + DropClient.trustKey(cfg) + ".");
        } catch (Exception e) {
            throw new IOException("Could not connect: " + e.getMessage());
        }
        socket = s;

        final InputStream in = new BufferedInputStream(s.getInputStream());
        final OutputStream out = s.getOutputStream();
        String key = WebSocket.newKey();
        out.write(("GET / HTTP/1.1\r\nHost: " + cfg.ip + ":" + cfg.port + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            + "Sec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\nX-Token: " + cfg.token + "\r\n\r\n").getBytes("UTF-8"));
        out.flush();

        // the answer: a status line and headers up to a blank line
        StringBuilder head = new StringBuilder();
        int c;
        while (head.length() < 8192 && (c = in.read()) >= 0) {
            head.append((char) c);
            int n = head.length();
            if (n >= 4 && head.charAt(n - 4) == '\r' && head.charAt(n - 3) == '\n' && head.charAt(n - 2) == '\r' && head.charAt(n - 1) == '\n') break;
        }
        String[] lines = head.toString().split("\r\n");
        int code = 0;
        try { code = Integer.parseInt(lines[0].split(" ")[1]); } catch (Exception ignored) {}
        Map<String, String> h = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) h.put(lines[i].substring(0, colon).trim().toLowerCase(), lines[i].substring(colon + 1).trim());
        }
        if (code == 403) throw new Fatal(State.STOPPED_AUTH, "The TV rejected the password. Check it in the Config tab.");
        if (code == 200) throw new Fatal(State.STOPPED_CONFIG, "This TV's VideoDrop does not support the remote control yet. Update it.");
        if (code == 400) throw new Fatal(State.STOPPED_CONFIG, "The TV did not accept the connection.");
        if (code == 503) throw new IOException("The TV has too many remote controls connected.");
        if (code != 101 || !WebSocket.acceptKey(key).equals(h.get("sec-websocket-accept"))) throw new IOException("The TV answered unexpectedly (" + code + ").");

        s.setSoTimeout(15000);
        final WebSocket w = new WebSocket(new WebSocket.Io() {
            public int read() throws IOException { return in.read(); }
            public void write(byte[] b) throws IOException { out.write(b); out.flush(); }
        }, 64 * 1024);
        ws = w;
        connectedBefore = true;
        state(State.CONNECTED, "");

        long seen = w.framesReceived();
        int quiet = 0;
        try {
            while (running) {
                String msg;
                try { msg = w.readText(); }
                catch (WebSocket.IdleException e) {
                    // nothing for a whole timeout: ask once; if even that gets no answer, the TV is gone
                    if (w.framesReceived() != seen) { quiet = 0; seen = w.framesReceived(); }
                    if (++quiet >= 2) throw new IOException("The TV stopped answering.");
                    w.sendPing();
                    continue;
                }
                if (msg == null) return; // the TV closed the connection
                quiet = 0; seen = w.framesReceived();
                listener.onMessage(msg);
            }
        } catch (WebSocket.ProtocolException e) {
            w.close(e.code, e.getMessage());
            throw new IOException("The TV broke the protocol: " + e.getMessage());
        }
    }
}
