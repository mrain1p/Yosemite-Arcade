package com.yosemite.arcade;

/**
 * The bitrate a game's stream opens at (plain Java).
 *
 * The seat's congestion control opens every connection at 4000 kbps and climbs to the rate asked in SETTINGS, so a
 * game's first seconds are soft. The seat's own web client remembers the last rate the seat steered it to (CC_RATE)
 * for a day and names it in its next SETTINGS as ccStartKbps; the seat then opens there. The app does the same,
 * for the host only (the seat ignores a guest's SETTINGS):
 *  - the rate kept is the highest the seat named in a game that ran long enough to have settled (the seat names a
 *    rate only once the stream held it for 10 s; the last one is often low, because a still screen sends little and
 *    players quit from still screens), per kind of network: a rate found on the home Wi-Fi says nothing about mobile
 *    data, or about the route through the web address;
 *  - a reconnect inside a game opens at that game's own highest rate on the same kind of network; one on another kind
 *    (Wi-Fi to mobile data) opens at the rate kept for that kind;
 *  - never under the seat's own 4000 (a game that ended in a bad patch must not make the next one start worse than
 *    it does today), never over what is asked now, and not once it is a day old.
 */
final class StartRate {
    private StartRate() { }

    /** The seat's own opening rate: under it nothing is named. */
    static final int SEAT_START_KBPS = 4000;
    /** As the web client: a kept rate is good for a day. */
    static final long FRESH_MS = 24L * 60 * 60 * 1000;
    /** A game shorter than this has not settled: its rate is not kept. */
    static final int SETTLED_SECS = 30;

    /**
     * What SETTINGS names as ccStartKbps; 0: nothing, the seat opens at its own rate.
     *
     * @param thisGameHighest the highest CC_RATE of the game being reconnected to on this kind of network, 0 at its first connect there
     * @param keptKbps     the rate kept for this kind of network, 0 for none
     * @param keptAt       when it was kept (System.currentTimeMillis)
     * @param askedKbps    video_bitrate in this SETTINGS
     */
    static int open(int thisGameHighest, int keptKbps, long keptAt, long now, int askedKbps) {
        int k = thisGameHighest > 0 ? thisGameHighest : keptKbps > 0 && now - keptAt >= 0 && now - keptAt < FRESH_MS ? keptKbps : 0;
        k = Math.min(k, askedKbps);
        return k > SEAT_START_KBPS ? k : 0;
    }

    /** What a game that ends keeps for the next; 0: nothing (too short, or the seat never said a rate). */
    static int keep(int highestKbps, long playedSecs) {
        return highestKbps > 0 && playedSecs >= SETTLED_SECS ? highestKbps : 0;
    }

    /** One kept rate per kind of network and route. Mobile data reaches the server through its web address, whatever the last address check said. */
    static String kind(boolean wired, boolean cellular, boolean homeRoute) {
        return (wired ? "ethernet" : cellular ? "mobile" : "wifi") + (homeRoute && !cellular ? "-home" : "-away");
    }
}
