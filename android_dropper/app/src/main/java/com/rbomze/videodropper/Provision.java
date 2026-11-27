package com.rbomze.videodropper;

import java.net.URI;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;

/**
 * The setup link the TV shows as a QR code: videodrop://setup?h=<host>&p=<port>&t=<password>&f=<fingerprint>.
 * Plain Java (no Android classes). A link is only accepted when every part is valid.
 */
public final class Provision {
    public final String host;
    public final int port;
    public final String token;
    /** The certificate's SHA-256 fingerprint as upper-case hex pairs separated by colons. */
    public final String fingerprint;

    private Provision(String host, int port, String token, String fingerprint) {
        this.host = host; this.port = port; this.token = token; this.fingerprint = fingerprint;
    }

    /** The parsed link, or null; error[0] then says what is wrong. */
    public static Provision parse(String link, String[] error) {
        try {
            URI u = new URI(link == null ? "" : link.trim());
            if (!"videodrop".equalsIgnoreCase(u.getScheme()) || !"setup".equalsIgnoreCase(u.getHost())) return fail(error, "This is not a VideoDrop setup link.");
            Map<String, String> q = new HashMap<>();
            String raw = u.getRawQuery();
            if (raw != null) for (String pair : raw.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) q.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            }
            String host = q.get("h"), p = q.get("p"), token = q.get("t"), f = q.get("f");
            if (!DropClient.validHost(host)) return fail(error, "The TV's address in the link is not valid.");
            int port;
            try { port = Integer.parseInt(p); } catch (Exception e) { port = 0; }
            if (!DropClient.validPort(port)) return fail(error, "The port in the link is not valid.");
            if (token == null || token.isEmpty() || token.length() > 200) return fail(error, "The password in the link is missing or too long.");
            if (f == null || !f.matches("[0-9A-Fa-f]{64}")) return fail(error, "The certificate fingerprint in the link is not valid.");
            StringBuilder fp = new StringBuilder();
            for (int i = 0; i < 64; i += 2) fp.append(i > 0 ? ":" : "").append(f, i, i + 2);
            return new Provision(host, port, token, fp.toString().toUpperCase());
        } catch (Exception e) {
            return fail(error, "The setup link could not be read.");
        }
    }

    private static Provision fail(String[] error, String msg) { if (error != null && error.length > 0) error[0] = msg; return null; }
}
