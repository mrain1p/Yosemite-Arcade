package com.yosemite.arcade;

/**
 * Which picture a game is streamed at: 720p (8 Mbps) or 1080p (16 Mbps). Plain Java, no Android.
 *
 * A TV, and any guest, follow the Stream picture setting alone, as they always did (a guest's size is the host's
 * anyway: it never sends r,). A phone or tablet starting its own game also takes 720p on a metered network
 * (mobile data, a phone's hotspot) unless "On mobile data" says 1080p. That is decided at the game's first connect
 * and kept for its reconnects: r, resizes the seat's display for everyone in the game, and a 1080p picture at
 * 8 Mbps would only look worse.
 *
 * Also the keys SETTINGS ends with: the seat's Turbo, and a Debug mode trial's (trialKeys).
 */
final class StreamPicture {
    private StreamPicture() { }

    /** Settings > Streaming & picture > Picture quality. */
    static final int LIGHTER = 0, STANDARD = 1, SHARPER = 2;

    /**
     * The video bitrate asked of the seat, in kbps: 16000 at 1080p and 8000 at 720p, five eighths of it for
     * Lighter and half as much again for Sharper. The seat has one encoder per game and takes the rate from the
     * player who started it; a guest's SETTINGS are ignored there (stream server source, "Ignoring SETTINGS
     * payload from viewer"), so a guest sends what it always sent. On a metered network the standard rate stays:
     * the data an hour that "On mobile data" names is that rate's. The seat's own congestion control still lowers
     * the rate under this ceiling when the path carries less.
     */
    static int kbps(boolean small, int quality, boolean guest, boolean metered) {
        int base = small ? 8000 : 16000;
        if (guest || metered) return base;
        return quality == LIGHTER ? base * 5 / 8 : quality == SHARPER ? base * 3 / 2 : base;
    }

    /**
     * True for 720p. first: this game's earlier decision (null at its first connect); a TV and a guest ignore it.
     */
    static boolean small(boolean tv, boolean guest, boolean picked720, boolean metered, int mobileHeight, Boolean first) {
        if (tv || guest) return picked720;
        if (first != null) return first;
        return picked720 || metered && mobileHeight != 1080;
    }

    /** The seat's Turbo: every frame sent, a still picture's copies too (the seat's own setting is off). */
    static final String TURBO = "video_streaming_mode";

    /**
     * SETTINGS' last keys, over everything the app put in: Turbo off, then a Debug mode trial's own keys (trial: a JSON
     * object's text, null for none; StreamActivity.debugSettings). Turbo is said on every connect because the seat keeps
     * a key a client sent until a client sends it again (its session seeds): a trial's Turbo ends with the next ordinary
     * game. video_crf and use_paint_over_quality are not sent ordinarily, so they stay the seat's own (a trial that
     * changes video_crf is followed by a restart of the seat); rate_control_mode is the app's on every connect, so a
     * crf trial ends by itself too. Throws when trial is not a JSON object, with Turbo off already in and nothing of
     * the trial.
     */
    static void trialKeys(org.json.JSONObject s, String trial) throws org.json.JSONException {
        s.put(TURBO, false);
        if (trial == null || trial.trim().isEmpty()) return;
        org.json.JSONObject t = new org.json.JSONObject(trial);
        for (java.util.Iterator<String> k = t.keys(); k.hasNext(); ) {
            String name = k.next();
            s.put(name, t.get(name));
        }
    }

    /** These SETTINGS turn the seat's Turbo on (only a trial does). */
    static boolean turbo(org.json.JSONObject s) { return s.optBoolean(TURBO, false); }

    /**
     * A phone's player stepped away from the game (the 5-minute wait): does the picture keep coming, acked, though
     * nobody here looks at it? Only for a host whose game others may be watching: whether a controller's STOP_VIDEO
     * or missing frame acks would stop or slow the picture they share isn't known. A guest, or a host alone, stops it.
     */
    static boolean keepWhileAway(boolean guest, boolean openToOthers, boolean partyGame, boolean opennessUnknown, boolean roomHasOthers) {
        return !guest && (openToOthers || partyGame || opennessUnknown || roomHasOthers);
    }
}
