package com.rbomze.videodrop;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;

/**
 * Tells when something the phone shows has changed, so nothing has to be looked at on a timer: the playing apps'
 * media sessions (play/pause, position jumps, title, which app is playing) and the volume and mute state.
 * onChange may be called from any thread, often, and must be cheap.
 */
final class ChangeWatcher {
    private final Context ctx;
    private final Runnable onChange;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<MediaController> watched = new ArrayList<>();
    private MediaSessionManager.OnActiveSessionsChangedListener sessionsListener;
    private boolean started, volumeRegistered;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { onChange.run(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { onChange.run(); }
        @Override public void onSessionDestroyed() { onChange.run(); }
    };

    private final BroadcastReceiver volume = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { onChange.run(); }
    };

    ChangeWatcher(Context ctx, Runnable onChange) { this.ctx = ctx.getApplicationContext(); this.onChange = onChange; }

    void start() { handler.post(this::attach); }

    void stop() { handler.post(this::detach); }

    /** (Re)attaches to what is not attached yet, e.g. after the notification access was granted. Cheap; safe to call often. */
    void refresh() { handler.post(this::attach); }

    private void attach() {
        started = true;
        if (!volumeRegistered) {
            IntentFilter f = new IntentFilter();
            f.addAction("android.media.VOLUME_CHANGED_ACTION");
            f.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(volume, f, Context.RECEIVER_EXPORTED);
            else ctx.registerReceiver(volume, f);
            volumeRegistered = true;
        }
        if (!Playback.accessGranted(ctx)) return;
        MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        ComponentName listener = new ComponentName(ctx, MediaListenerService.class);
        try {
            if (sessionsListener == null) {
                sessionsListener = list -> { watch(list); onChange.run(); };
                msm.addOnActiveSessionsChangedListener(sessionsListener, listener, handler);
            }
            watch(msm.getActiveSessions(listener));
        } catch (SecurityException ignored) { sessionsListener = null; }
    }

    private void watch(List<MediaController> sessions) {
        for (MediaController old : watched) try { old.unregisterCallback(callback); } catch (RuntimeException ignored) {}
        watched.clear();
        if (sessions == null) return;
        for (MediaController mc : sessions) { mc.registerCallback(callback, handler); watched.add(mc); }
    }

    private void detach() {
        if (!started) return;
        started = false;
        watch(null);
        if (sessionsListener != null) {
            try { ((MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE)).removeOnActiveSessionsChangedListener(sessionsListener); } catch (RuntimeException ignored) {}
            sessionsListener = null;
        }
        if (volumeRegistered) { try { ctx.unregisterReceiver(volume); } catch (RuntimeException ignored) {} volumeRegistered = false; }
    }
}
