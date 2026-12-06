package com.yosemite.arcade;

/**
 * Which picture a game is streamed at: 720p (8 Mbps) or 1080p (16 Mbps). Plain Java, no Android.
 *
 * A TV, and any guest, follow the Stream picture setting alone, as they always did (a guest's size is the host's
 * anyway: it never sends r,). A phone or tablet starting its own game also takes 720p on a metered network
 * (mobile data, a phone's hotspot) unless "On mobile data" says 1080p. That is decided at the game's first connect
 * and kept for its reconnects: r, resizes the seat's display for everyone in the game, and a 1080p picture at
 * 8 Mbps would only look worse.
 */
final class StreamPicture {
    private StreamPicture() { }

    /**
     * True for 720p. first: this game's earlier decision (null at its first connect); a TV and a guest ignore it.
     */
    static boolean small(boolean tv, boolean guest, boolean picked720, boolean metered, int mobileHeight, Boolean first) {
        if (tv || guest) return picked720;
        if (first != null) return first;
        return picked720 || metered && mobileHeight != 1080;
    }

    /**
     * A phone's player stepped away from the game (the 2-minute wait): does the picture keep coming, acked, though
     * nobody here looks at it? Only for a host whose game others may be watching: whether a controller's STOP_VIDEO
     * or missing frame acks would stop or slow the picture they share isn't known. A guest, or a host alone, stops it.
     */
    static boolean keepWhileAway(boolean guest, boolean openToOthers, boolean partyGame, boolean opennessUnknown, boolean roomHasOthers) {
        return !guest && (openToOthers || partyGame || opennessUnknown || roomHasOthers);
    }
}
