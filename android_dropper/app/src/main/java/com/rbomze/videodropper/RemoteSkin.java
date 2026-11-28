package com.rbomze.videodropper;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;

/**
 * The look of the Remote tab. A skin builds the remote (everything between the connection status and the
 * clipboard button) and draws it from the {@link RemoteModel}; it presses keys through {@link RemoteActions}.
 * To add a skin: write a subclass and list it in {@link #IDS} and {@link #create}.
 */
abstract class RemoteSkin {
    /** The skins, in the order of the dropdown in the settings. */
    static final String[] IDS = {"classic", "retro"};
    static final String DEFAULT = "classic";

    static RemoteSkin create(String id) {
        if ("retro".equals(id)) return new RetroSkin();
        return new ClassicSkin();
    }

    protected Context ctx;

    /** The name that appears in the dropdown. */
    abstract String label();

    /** Builds the remote. */
    abstract View build(Context context, RemoteActions actions);

    /** True when the skin uses the whole screen on the Remote tab: the tab bar is hidden there (the skin has a key for Config). */
    boolean fullScreen() { return false; }

    /** True when the skin shows the connection itself (LINK): the app then hides its own "Connecting / Connected" line, which would move the remote. */
    boolean showsLink() { return false; }

    /** Something changed (a message from the TV, the connection): draw it. */
    abstract void render(RemoteModel m);

    /** Time has passed (about four times a second while the tab is open): move the position. */
    void tick(RemoteModel m) {}

    // ---- helpers for the skins ----

    protected int dp(int v) { return (int) (v * ctx.getResources().getDisplayMetrics().density); }

    protected TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s); t.setTextSize(sp);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    protected GradientDrawable shape(int color, boolean oval, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(oval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
        d.setColor(color);
        if (!oval) d.setCornerRadius(dp(radiusDp));
        return d;
    }
}
