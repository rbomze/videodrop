package com.rbomze.videodropper;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * The client side of a WebSocket (RFC 6455): the handshake key and the framing of text messages.
 * Plain Java (no Android classes), so it can be tested on a PC. It mirrors the class of the same name in the
 * VideoDrop TV app: here the frames we send are masked and the frames we receive must not be.
 *
 * Supported: text messages (also in fragments), ping/pong, close. Not supported: binary messages and extensions.
 */
final class WebSocket {
    static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    /** The bytes of the connection. read() blocks, returns -1 at the end, and may throw SocketTimeoutException. */
    interface Io {
        int read() throws IOException;
        void write(byte[] b) throws IOException;
    }

    /** Nothing arrived within the read timeout while waiting for the next frame (a normal "idle"). */
    static final class IdleException extends IOException {}

    /** The peer broke the protocol; code is the WebSocket close code to answer with. */
    static final class ProtocolException extends IOException {
        final int code;
        ProtocolException(int code, String message) { super(message); this.code = code; }
    }

    private final Io io;
    private final int maxPayload;
    private final java.security.SecureRandom random = new java.security.SecureRandom();
    private final Object writeLock = new Object();
    private volatile boolean closeSent;
    private volatile long frames;

    WebSocket(Io io, int maxPayload) { this.io = io; this.maxPayload = maxPayload; }

    /** The Sec-WebSocket-Key to send in the handshake: 16 random bytes, base64. */
    static String newKey() {
        byte[] k = new byte[16];
        new java.security.SecureRandom().nextBytes(k);
        return base64(k);
    }

    /** The value of the Sec-WebSocket-Accept header for the client's Sec-WebSocket-Key. */
    static String acceptKey(String clientKey) {
        try {
            return base64(MessageDigest.getInstance("SHA-1").digest((clientKey.trim() + GUID).getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    static String base64(byte[] d) {
        final String a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i += 3) {
            int n = (d[i] & 0xFF) << 16 | (i + 1 < d.length ? (d[i + 1] & 0xFF) << 8 : 0) | (i + 2 < d.length ? d[i + 2] & 0xFF : 0);
            sb.append(a.charAt(n >> 18 & 63)).append(a.charAt(n >> 12 & 63))
              .append(i + 1 < d.length ? a.charAt(n >> 6 & 63) : '=').append(i + 2 < d.length ? a.charAt(n & 63) : '=');
        }
        return sb.toString();
    }

    /** How many frames have arrived so far (any kind, pongs included): a sign that the peer is alive. */
    long framesReceived() { return frames; }

    // ---- reading ----

    private int next() throws IOException {
        int c = io.read();
        if (c < 0) throw new EOFException("connection closed in the middle of a frame");
        return c;
    }

    /**
     * The next text message, or null when the peer has closed the connection. Pings are answered and
     * pongs ignored on the way. Throws IdleException when nothing arrives within the read timeout.
     */
    String readText() throws IOException {
        ByteArrayOutputStream message = null; // a fragmented message in progress
        while (true) {
            int b0;
            try { b0 = io.read(); } catch (SocketTimeoutException e) { throw new IdleException(); }
            if (b0 < 0) return null;
            frames++;
            boolean fin = (b0 & 0x80) != 0;
            int opcode = b0 & 0x0F;
            if ((b0 & 0x70) != 0) throw new ProtocolException(1002, "reserved bits are set");
            int b1 = next();
            if ((b1 & 0x80) != 0) throw new ProtocolException(1002, "server frames must not be masked");
            long len = b1 & 0x7F;
            if (len == 126) len = next() << 8 | next();
            else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) len = len << 8 | next();
                if (len < 0) throw new ProtocolException(1009, "frame too large");
            }
            boolean control = opcode >= 8;
            if (control && (len > 125 || !fin)) throw new ProtocolException(1002, "bad control frame");
            if (len > maxPayload) throw new ProtocolException(1009, "frame too large");
            byte[] p = new byte[(int) len];
            for (int i = 0; i < p.length; i++) p[i] = (byte) next();

            switch (opcode) {
                case 0: // continuation
                    if (message == null) throw new ProtocolException(1002, "unexpected continuation");
                    if (message.size() + p.length > maxPayload) throw new ProtocolException(1009, "message too large");
                    message.write(p, 0, p.length);
                    if (fin) return new String(message.toByteArray(), StandardCharsets.UTF_8);
                    break;
                case 1: // text
                    if (message != null) throw new ProtocolException(1002, "new message before the last one ended");
                    if (fin) return new String(p, StandardCharsets.UTF_8);
                    message = new ByteArrayOutputStream();
                    message.write(p, 0, p.length);
                    break;
                case 2: throw new ProtocolException(1003, "binary messages are not supported");
                case 8: // close: answer with the same code, then we are done
                    if (!closeSent) { closeSent = true; send(0x8, p.length >= 2 ? new byte[]{p[0], p[1]} : new byte[0]); }
                    return null;
                case 9: send(0xA, p); break; // ping: answer with a pong carrying the same data
                case 10: break;              // pong
                default: throw new ProtocolException(1002, "unknown opcode " + opcode);
            }
        }
    }

    // ---- writing (from any thread) ----

    void sendText(String text) throws IOException { send(0x1, text.getBytes(StandardCharsets.UTF_8)); }

    void sendPing() throws IOException { send(0x9, new byte[0]); }

    /** Tells the peer we are closing; errors are ignored since the connection is going away anyway. */
    void close(int code, String reason) {
        if (closeSent) return;
        closeSent = true;
        byte[] r = reason == null ? new byte[0] : reason.getBytes(StandardCharsets.UTF_8);
        int n = Math.min(r.length, 123);
        byte[] p = new byte[2 + n];
        p[0] = (byte) (code >> 8); p[1] = (byte) code;
        System.arraycopy(r, 0, p, 2, n);
        try { send(0x8, p); } catch (IOException ignored) {}
    }

    private void send(int opcode, byte[] p) throws IOException {
        byte[] head;
        if (p.length < 126) head = new byte[]{(byte) (0x80 | opcode), (byte) (0x80 | p.length)};
        else if (p.length < 65536) head = new byte[]{(byte) (0x80 | opcode), (byte) (0x80 | 126), (byte) (p.length >> 8), (byte) p.length};
        else head = new byte[]{(byte) (0x80 | opcode), (byte) (0x80 | 127), 0, 0, 0, 0, (byte) (p.length >> 24), (byte) (p.length >> 16), (byte) (p.length >> 8), (byte) p.length};
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        byte[] frame = new byte[head.length + 4 + p.length];
        System.arraycopy(head, 0, frame, 0, head.length);
        System.arraycopy(mask, 0, frame, head.length, 4);
        for (int i = 0; i < p.length; i++) frame[head.length + 4 + i] = (byte) (p[i] ^ mask[i & 3]);
        synchronized (writeLock) { io.write(frame); } // one write per frame, so frames from different threads never mix
    }
}
