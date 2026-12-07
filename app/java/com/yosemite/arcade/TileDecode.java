package com.yosemite.arcade;

/**
 * A friend's camera tile (RoomMedia) never gives up on its picture decoder: one that failed to start, broke while
 * decoding or was let go is made again with a later frame (at most every RETRY_MS), and then waits for that friend's
 * next full picture (asked for) before it decodes anything. Plain Java; the caller keeps it under its own lock.
 */
final class TileDecode {
    static final long RETRY_MS = 500;

    /** What to do with a frame: drop it; make the decoder again (and drop this one); ask for a full picture (and drop it); decode it. */
    static final int DROP = 0, MAKE = 1, WAIT_KEY = 2, FEED = 3;

    private boolean surface, decoder, key;
    private long lastTry;
    private boolean tried;

    /** The tile's picture surface is there (true) or gone (false: the decoder goes with it). */
    void surface(boolean has) {
        surface = has;
        if (!has) decoder = key = false;
    }

    /** A decoder may be made now (counts as a try); false when the last try was under RETRY_MS ago or there's no surface. */
    boolean mayMake(long now) {
        if (!surface || decoder || tried && now - lastTry < RETRY_MS) return false;
        tried = true;
        lastTry = now;
        return true;
    }

    /** A try to make the decoder ended: ok, it waits for a full picture; else the next try is after RETRY_MS. */
    void made(boolean ok) {
        decoder = ok && surface;
        key = false;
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
