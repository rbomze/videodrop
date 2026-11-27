package com.rbomze.videodrop;

import java.util.List;
import java.util.Locale;

/**
 * Removes tracking / referrer parameters (utm_*, fbclid, ...) from a link's query string, for
 * privacy and so that an app is handed only what it needs. Everything else is left exactly as it was.
 * Plain Java (no Android classes).
 */
public final class LinkCleaner {
    private LinkCleaner() {}

    /** Names are matched case-insensitively; a trailing * matches any ending ("utm_*"). */
    public static String strip(String url, List<String> names) {
        if (url == null || names == null || names.isEmpty()) return url;
        int q = url.indexOf('?');
        if (q < 0) return url;
        int hash = url.indexOf('#', q);
        String base = url.substring(0, q);
        String query = url.substring(q + 1, hash < 0 ? url.length() : hash);
        String fragment = hash < 0 ? "" : url.substring(hash);
        StringBuilder kept = new StringBuilder();
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = (eq < 0 ? pair : pair.substring(0, eq)).toLowerCase(Locale.ROOT);
            if (matches(key, names)) continue;
            if (kept.length() > 0) kept.append('&');
            kept.append(pair);
        }
        return base + (kept.length() > 0 ? "?" + kept : "") + fragment;
    }

    private static boolean matches(String key, List<String> names) {
        for (String n : names) {
            String p = n.toLowerCase(Locale.ROOT);
            if (p.endsWith("*") ? key.startsWith(p.substring(0, p.length() - 1)) : key.equals(p)) return true;
        }
        return false;
    }
}
