package com.yosemite.arcade;

/**
 * When a starting game counts as running (StreamActivity.waitForGame looks every 200 ms from the first picture): at
 * its first sound, or once its picture moves; a game that stays quiet after {@link #QUIET_MS} of connected time.
 * Only connected time counts: while the stream's connection is down (reconnecting, waiting for the network) nothing
 * can come, and a game still loading taken for a running one would be saved and quit as one later (architecture
 * rule 8), the reconnect page hidden over a dead picture and a party told it started. Never once RomM ended the
 * game: the "ended" page is up or coming. Plain Java, one thread (main).
 */
final class GameShows {

    /** A game that makes no sound and shows no moving picture shows after this much connected time anyway. */
    static final long QUIET_MS = 15_000;

    private long upFor, lastAt;

    /**
     * One look. at: now (ms); sound: the game made a sound; moving: its picture moves; up: the stream's connection is
     * open; rommEnded: RomM ended the game. True: it runs now.
     */
    boolean look(long at, boolean sound, boolean moving, boolean up, boolean rommEnded) {
        if (lastAt != 0 && up) upFor += Math.max(0, at - lastAt);
        lastAt = at;
        if (rommEnded) return false;
        return sound || moving || up && upFor > QUIET_MS;
    }
}
