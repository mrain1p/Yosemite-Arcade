package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Plain tips about the player's own setup when it costs them delay: 2.4 GHz Wi-Fi, sound the TV box re-encodes for
 * surround, a TV that doesn't go to its Game mode by itself. The app can't change those for them (system settings), so it
 * says what to change. Picked when a stream ends, shown on the screen it returns to; one tip per session, at most one
 * a day, each tip only a few times.
 */
final class SetupTips {
    private static final long DAY_MS = 20L * 3600_000L;
    private static volatile String pending;

    private SetupTips() { }

    /** After a stream: picks the tip that fits (if any) for the next of our screens. Main thread or not. */
    static void afterStream(Context c, long secs, int outputMs, long underruns, long framesIn, long framesDropped, int fastSoundLostMs) {
        if (secs < 30) return; // a quick look isn't enough to judge
        SharedPreferences p = c.getSharedPreferences(Prefs.SETUP_TIPS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (now - p.getLong("last", 0) < DAY_MS) return;
        boolean rough = underruns > 3 || (framesIn > 0 && framesDropped * 50 > framesIn); // > 2 % of frames
        boolean fire = DeviceCheckActivity.isFireTv(c);
        String key = null, text = null;
        if (NetState.now(c).slowWifi() && p.getInt("wifi", 0) < (rough ? 3 : 1)) {
            key = "wifi";
            text = slowWifi(c);
        } else if (fastSoundLostMs > 0 && p.getInt("fastsound", 0) < 5) { // (it comes back: more often than the others)
            key = "fastsound";
            text = fastSoundLost(c, fastSoundLostMs);
        } else if (Device.tv(c) && outputMs > 100 && surroundEncoded(c) && p.getInt("sound", 0) < 3) { // TV boxes only
            key = "sound";
            text = fire ? "Sound runs about " + outputMs + " ms late on this Fire TV. " + soundFix(true)
                    : "This TV box adds about " + outputMs + " ms to sound. " + soundFix(false);
        } else if (Device.tv(c) && !tvSwitchesGameMode(c) && p.getInt("game", 0) < 1) { // a TV's own Game mode
            key = "game";
            text = Build.VERSION.SDK_INT < 30
                    ? "Turn on your TV's Game mode for this input: this " + (fire ? "Fire TV" : "TV box")
                    + " can't switch it on by itself, and it makes controls feel quicker."
                    : "Turn on your TV's Game mode for this input: the TV doesn't switch to it when a game starts, "
                    + "and it makes controls feel quicker.";
        }
        if (key == null) return;
        p.edit().putInt(key, p.getInt(key, 0) + 1).putLong("last", now).apply();
        pending = text;
        DebugLog.add(c, DebugLog.EVENT, "Setup tip: " + text);
    }

    /** Said when the device is on 2.4 GHz Wi-Fi (the tip after a game, first run's Check). */
    static String slowWifi(Context c) {
        return Device.tv(c) ? "This TV is on 2.4 GHz Wi-Fi, which stalls streams now and then. A 5 GHz network or a network cable "
                + "makes games smoother."
                : Device.hereCap(c) + " is on 2.4 GHz Wi-Fi, which stalls streams now and then. Its router's 5 GHz network "
                + "makes games smoother.";
    }

    /** What to change when a TV box encodes its sound for surround (surroundEncoded): Fire TV's own menu, or any box's. */
    static String soundFix(boolean fire) {
        return fire ? "Settings › Display & Sounds › Audio › Surround Sound › PCM makes it quicker."
                : "If its sound settings offer Stereo or PCM instead of surround / Dolby, pick it.";
    }

    /**
     * Whether the TV goes to its Game mode by itself when a game streams: Android 11+ asks it
     * (StreamActivity: setPreferMinimalPostProcessing), and the display says whether it takes the ask (HDMI ALLM or
     * the game content type). Older Android can't ask; a display that can't tell is taken at its word.
     */
    static boolean tvSwitchesGameMode(Context c) {
        if (Build.VERSION.SDK_INT < 30) return false;
        try {
            android.hardware.display.DisplayManager dm =
                    (android.hardware.display.DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
            android.view.Display d = dm == null ? null : dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
            return d == null || d.isMinimalPostProcessingSupported();
        } catch (Exception e) { return true; } // unknown: no tip
    }

    /**
     * The device's fast sound output was taken when the game started (AudioEngine): the same words in the stats and
     * as the tip after the game.
     */
    static String fastSoundLost(Context c, int lateMs) {
        return "Sound is about " + lateMs + " ms late: " + Device.here(c) + "'s quick sound output is taken. Restarting "
                + (Device.tv(c) ? "the TV" : "it") + " frees it";
    }

    /** On our screens' onResume: the tip waiting from the last stream. */
    static void show(Activity a) {
        String t = pending;
        if (t == null) return;
        pending = null;
        Toasts.show(a, t, Toasts.INFO, 12_000);
    }

    /**
     * True unless the box is set to never encode its sound for surround (Fire TV: Surround Sound › PCM). Main thread,
     * instant. Also first run's Check (WelcomeCheck), before any game.
     */
    static boolean surroundEncoded(Context c) {
        try {
            return android.provider.Settings.Global.getInt(c.getContentResolver(), "encoded_surround_output", 0) != 1;
        } catch (Exception e) { return true; }
    }
}
