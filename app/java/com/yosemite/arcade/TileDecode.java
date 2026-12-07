package com.yosemite.arcade;

/**
 * A friend's camera tile (RoomMedia) never gives up on its picture decoder: one that failed to start, broke while
 * decoding or was let go is made again with a later frame, and then waits for that friend's next full picture (asked
 * for) before it decodes anything. Made on the main thread, so one that keeps failing (every decoder taken) is tried
 * less and less often: RETRY_MS after a failure, the gap doubling with each failure in a row up to MAX_RETRY_MS; a
 * decoder that starts, or a new picture surface, brings it back to RETRY_MS. Plain Java; the caller keeps it under its
 * own lock.
 */
final class TileDecode {
    static final long RETRY_MS = 500, MAX_RETRY_MS = 4_000;

    /** What to do with a frame: drop it; make the decoder again (and drop this one); ask for a full picture (and drop it); decode it. */
    static final int DROP = 0, MAKE = 1, WAIT_KEY = 2, FEED = 3;

    private boolean surface, decoder, key;
    private long lastTry;
    private boolean tried;
    private int fails; // tries in a row that failed to make a decoder

    /** The tile's picture surface is there (true) or gone (false: the decoder goes with it). */
    void surface(boolean has) {
        surface = has;
        if (!has) decoder = key = false;
        else fails = 0;
    }

    /** How long after the last try the next may be: RETRY_MS, doubled for each failure in a row after the first, at most MAX_RETRY_MS. */
    long gap() {
        long g = RETRY_MS;
        for (int i = 1; i < fails && g < MAX_RETRY_MS; i++) g *= 2;
        return Math.min(g, MAX_RETRY_MS);
    }

    /** A decoder may be made now (counts as a try); false when the last try was too recent (gap) or there's no surface. */
    boolean mayMake(long now) {
        if (!surface || decoder || tried && now - lastTry < gap()) return false;
        tried = true;
        lastTry = now;
        return true;
    }

    /** A try to make the decoder ended: ok, it waits for a full picture; else the next try is after gap(). */
    void made(boolean ok) {
        decoder = ok && surface;
        key = false;
        fails = ok ? 0 : fails + 1;
    }

    /** The decoder broke (failed while decoding, or found released): let go, made again with a later frame. */
    void broke() { decoder = key = false; }

    boolean hasDecoder() { return decoder; }

    /** A frame came (isKey: a full picture). */
    int frame(boolean isKey, long now) {
        if (!surface) return DROP;
        if (!decoder) return mayMake(now) ? MAKE : DROP;
        if (!key && !isKey) return WAIT_KEY;
        key = true;
        return FEED;
    }
}
