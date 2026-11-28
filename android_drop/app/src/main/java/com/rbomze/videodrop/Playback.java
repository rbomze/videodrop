package com.rbomze.videodrop;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** What is playing on the TV, and seeking in it, through the media sessions of the playing apps. */
final class Playback {
    private Playback() {}

    private static ComponentName listener(Context c) { return new ComponentName(c, MediaListenerService.class); }

    /** True when VideoDrop is enabled under "Notification access", which is what allows reading the media sessions. */
    static boolean accessGranted(Context c) {
        String enabled = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.contains(listener(c).flattenToString());
    }

    /** The session to show: a playing one first, then a paused or buffering one. Null when there is none. */
    private static MediaController current(Context c) {
        MediaSessionManager msm = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
        List<MediaController> all;
        try { all = msm.getActiveSessions(listener(c)); } catch (SecurityException e) { return null; }
        MediaController other = null;
        for (MediaController mc : all) {
            PlaybackState ps = mc.getPlaybackState();
            if (ps == null) continue;
            int s = ps.getState();
            if (s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING) return mc;
            if (s == PlaybackState.STATE_PAUSED && other == null) other = mc;
        }
        return other;
    }

    /** The position now, in milliseconds: the reported one plus the time that has passed while playing (or -1). */
    private static long position(PlaybackState ps, long duration) {
        long pos = ps.getPosition();
        if (pos < 0) return -1;
        if (ps.getState() == PlaybackState.STATE_PLAYING)
            pos += (long) ((SystemClock.elapsedRealtime() - ps.getLastPositionUpdateTime()) * ps.getPlaybackSpeed());
        return duration > 0 ? Math.max(0, Math.min(pos, duration)) : Math.max(0, pos);
    }

    private static String stateName(int s) {
        switch (s) {
            case PlaybackState.STATE_PLAYING: return "playing";
            case PlaybackState.STATE_PAUSED: return "paused";
            case PlaybackState.STATE_BUFFERING: return "buffering";
            case PlaybackState.STATE_STOPPED: return "stopped";
            default: return "other";
        }
    }

    /** {"type":"playback", access, active, app, title, subtitle, state, pos, dur, canSeek} */
    static String json(Context c) {
        try {
            JSONObject o = new JSONObject().put("type", "playback");
            boolean access = accessGranted(c);
            o.put("access", access);
            MediaController mc = access ? current(c) : null;
            if (mc == null) return o.put("active", false).toString();
            PlaybackState ps = mc.getPlaybackState();
            MediaMetadata md = mc.getMetadata();
            long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            String title = null, subtitle = null;
            if (md != null) {
                title = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                if (title == null) title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                subtitle = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
                if (subtitle == null) subtitle = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            }
            String app = mc.getPackageName();
            try { PackageManager pm = c.getPackageManager(); app = pm.getApplicationLabel(pm.getApplicationInfo(mc.getPackageName(), 0)).toString(); }
            catch (PackageManager.NameNotFoundException ignored) {}
            return o.put("active", true).put("app", app).put("title", title == null ? "" : title).put("subtitle", subtitle == null ? "" : subtitle)
                .put("state", stateName(ps.getState())).put("pos", position(ps, dur)).put("dur", dur)
                .put("canSeek", (ps.getActions() & PlaybackState.ACTION_SEEK_TO) != 0).toString();
        } catch (JSONException e) { return "{\"type\":\"playback\",\"access\":false}"; }
    }

    /** Seeks to a time in milliseconds (absolute). Returns false when nothing seekable is playing. */
    static boolean seek(Context c, long posMs) {
        if (!accessGranted(c)) return false;
        MediaController mc = current(c);
        if (mc == null || mc.getPlaybackState() == null || (mc.getPlaybackState().getActions() & PlaybackState.ACTION_SEEK_TO) == 0) return false;
        MediaMetadata md = mc.getMetadata();
        long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        mc.getTransportControls().seekTo(dur > 0 ? Math.max(0, Math.min(posMs, dur)) : Math.max(0, posMs));
        return true;
    }

    /** Seeks relative to where it is now (e.g. -10000 for ten seconds back). */
    static boolean skip(Context c, long deltaMs) {
        if (!accessGranted(c)) return false;
        MediaController mc = current(c);
        if (mc == null || mc.getPlaybackState() == null) return false;
        MediaMetadata md = mc.getMetadata();
        long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long now = position(mc.getPlaybackState(), dur);
        return now >= 0 && seek(c, now + deltaMs);
    }
}
