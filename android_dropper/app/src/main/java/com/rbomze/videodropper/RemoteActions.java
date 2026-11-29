package com.rbomze.videodropper;

/** What a skin can ask the app to do when a key is pressed. */
interface RemoteActions {
    void toggle();
    void stop();
    void next();
    void previous();
    /** Ten seconds back / forward. */
    void back();
    void forward();
    /** Seeks to a time in milliseconds (the app remembers it so that the position does not jump back). */
    void seek(long ms);
    /** One volume step up (+1) or down (-1). */
    void volume(int delta);
    /** The volume as a percentage. */
    void volumeSet(int percent);
    void mute();
    /** Sends the link on the clipboard to the TV. */
    void clipboard();
    /** Opens the Config tab. */
    void openConfig();
    /** Switches the phone's flashlight on or off. */
    void flashlight();
}
