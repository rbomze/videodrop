package com.rbomze.videodropper;

import android.os.SystemClock;
import java.util.Locale;

/** What the TV last told the phone: the connection, what is playing, and the volume. The skins draw from this. */
final class RemoteModel {
    boolean connected;
    /** The TV is set up (address and trust), so a link can be sent even without a connection. */
    boolean configured;
    /** The state of the link for a lamp: 0 off / failed, 1 connected, 2 connecting or trying again. */
    int link;
    /** The TV may read what is playing (Notification access); without it there is no title, progress or seeking. */
    boolean access = true;
    boolean active, canSeek;
    String app = "", title = "", subtitle = "", state = "";
    /** Position in ms as last reported, when it was reported (SystemClock.elapsedRealtime), and the length. */
    long pos, stamp, dur;
    int level, max = 100;
    boolean muted;

    boolean playing() { return "playing".equals(state) || "buffering".equals(state); }

    /** The position now: the last one reported plus the time that has passed while playing. */
    long position() {
        long p = pos;
        if ("playing".equals(state) && p >= 0) p += SystemClock.elapsedRealtime() - stamp;
        return dur > 0 ? Math.max(0, Math.min(p, dur)) : Math.max(0, p);
    }

    /** The volume as a percentage. */
    int percent() { return Math.round(level * 100f / Math.max(1, max)); }

    /** 3:05 or 1:24:53. */
    static String time(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60) : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
