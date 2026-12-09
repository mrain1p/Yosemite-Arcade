package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Plain tips about the player's own setup when it costs them delay: 2.4 GHz Wi-Fi, sound the TV box re-encodes for
 * surround, a TV that can't be asked for its game mode. The app can't change those for them (system settings), so it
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
        boolean fire = c.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv");
        String key = null, text = null;
        int mhz = wifiMhz(c);
        if (mhz > 0 && mhz < 3000 && p.getInt("wifi", 0) < (rough ? 3 : 1)) {
            key = "wifi";
            text = Device.tv(c) ? "This TV is on 2.4 GHz Wi-Fi, which stalls streams now and then. A 5 GHz network or a network cable "
                    + "makes games smoother."
                    : Device.hereCap(c) + " is on 2.4 GHz Wi-Fi, which stalls streams now and then. Its router's 5 GHz network "
                    + "makes games smoother.";
        } else if (fastSoundLostMs > 0 && p.getInt("fastsound", 0) < 5) { // (it comes back: more often than the others)
            key = "fastsound";
            text = fastSoundLost(c, fastSoundLostMs);
        } else if (Device.tv(c) && outputMs > 100 && surroundEncoded(c) && p.getInt("sound", 0) < 3) { // TV boxes only
            key = "sound";
            text = fire ? "Sound runs about " + outputMs + " ms late on this Fire TV. Settings › Display & Sounds › Audio › "
                    + "Surround Sound › PCM makes it quicker."
                    : "This TV box adds about " + outputMs + " ms to sound. If its sound settings offer Stereo or PCM "
                    + "instead of surround / Dolby, pick it.";
        } else if (Device.tv(c) && Build.VERSION.SDK_INT < 30 && p.getInt("game", 0) < 1) { // a TV's own Game mode
            key = "game";
            text = "Turn on your TV's Game mode for this input: this " + (fire ? "Fire TV" : "TV box")
                    + " can't switch it on by itself, and it makes controls feel quicker.";
        }
        if (key == null) return;
        p.edit().putInt(key, p.getInt(key, 0) + 1).putLong("last", now).apply();
        pending = text;
        DebugLog.add(c, DebugLog.EVENT, "Setup tip: " + text);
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

    /** The Wi-Fi band in MHz when the active network is Wi-Fi, else 0 (cable, unknown). */
    @SuppressWarnings("deprecation")
    private static int wifiMhz(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities nc = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc == null || !nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return 0;
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            android.net.wifi.WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
            return wi == null ? 0 : Math.max(0, wi.getFrequency());
        } catch (Exception e) { return 0; }
    }

    /** True unless the box is set to never encode its sound for surround (Fire TV: Surround Sound › PCM). */
    private static boolean surroundEncoded(Context c) {
        try {
            return android.provider.Settings.Global.getInt(c.getContentResolver(), "encoded_surround_output", 0) != 1;
        } catch (Exception e) { return true; }
    }
}
