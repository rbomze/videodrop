package com.rbomze.videodrop;

import java.text.SimpleDateFormat;
import java.util.*;

/**
 * The most recent drops/messages, held in memory only (never written to disk).
 * Gone when the app process ends.
 */
public class DropLog {
    static final int SHOWN = 5;      // lines shown per list
    static final int KEPT = 40;      // lines kept in memory in total
    private static final LinkedList<String[]> entries = new LinkedList<>(); // {service or "", line}
    private static Runnable listener;

    /** A message not tied to a service. */
    static void add(String msg) { add(null, msg); }

    static synchronized void add(String service, String msg) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + msg;
        entries.addFirst(new String[]{service == null ? "" : service, line});
        while (entries.size() > KEPT) entries.removeLast();
        if (listener != null) listener.run();
    }

    /** The latest lines of one service, or of everything when service is null. */
    static synchronized String text(String service) {
        List<String> out = new ArrayList<>();
        for (String[] e : entries) {
            if (service != null && !service.equals(e[0])) continue;
            out.add(e[1]);
            if (out.size() >= SHOWN) break;
        }
        return String.join("\n", out);
    }

    static synchronized void setListener(Runnable r) { listener = r; }
}
