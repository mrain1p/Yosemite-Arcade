package com.yosemite.arcade;

/**
 * A friend's camera tile (RoomMedia) never gives up on its picture decoder: one that failed to start, broke while
 * decoding or was let go is made again with a later frame, and then waits for that friend's next full picture (asked
 * for) before it decodes anything. One that keeps failing (every decoder taken) is tried less and less often:
 * RETRY_MS after a failure, the gap doubling with each failure in a row up to MAX_RETRY_MS; a decoder that starts, or
 * a new picture surface, brings it back to RETRY_MS.
 *
 * A decoder is made on a thread of its own, never the main thread (making one took 0.4-3 s on a phone): mayMake
 * starts a try and gives its number, made says how it ended. A try that ends after its surface went (the tile was
 * removed) or a newer surface came is stale: its decoder is not taken (the caller lets it go). Frames meanwhile are
 * dropped. Plain Java; the caller keeps it under its own lock.
 */
final class TileDecode {
    static final long RETRY_MS = 500, MAX_RETRY_MS = 4_000;

    /** What to do with a frame: drop it; make the decoder again (and drop this one); ask for a full picture (and drop it); decode it. */
    static final int DROP = 0, MAKE = 1, WAIT_KEY = 2, FEED = 3;

    private boolean surface, decoder, key;
    private int making;  // the try under way (0: none)
    private int tries;   // numbers the tries; a surface change makes the one under way stale
    private long lastTry;
    private boolean tried;
    private int fails;   // tries in a row that failed to make a decoder

    /** The tile's picture surface is there (true) or gone (false: the decoder goes with it). A try under way is stale. */
    void surface(boolean has) {
        surface = has;
        making = 0;
        if (!has) decoder = key = false;
        else fails = 0;
    }

    /** How long after the last try the next may be: RETRY_MS, doubled for each failure in a row after the first, at most MAX_RETRY_MS. */
    long gap() {
        long g = RETRY_MS;
        for (int i = 1; i < fails && g < MAX_RETRY_MS; i++) g *= 2;
        return Math.min(g, MAX_RETRY_MS);
    }

    /**
     * A decoder may be made now: the number of the try that starts (give it to made), or 0 when there's no surface, one
     * is there or being made, or the last try was too recent (gap).
     */
    int mayMake(long now) {
        if (!surface || decoder || making != 0 || tried && now - lastTry < gap()) return 0;
        tried = true;
        lastTry = now;
        return making = ++tries;
    }

    /** The try under way (0: none): the one a MAKE from frame() started. */
    int making() { return making; }

    /**
     * Try n ended: ok, a decoder was made. True when it is taken (it waits for a full picture); false when the try is
     * stale (its surface went or a newer one came) and its decoder must be let go. A failure makes the next try wait gap().
     */
    boolean made(int n, boolean ok) {
        if (n == 0 || n != making) return false; // stale: whatever it made is not this tile's now
        making = 0;
        decoder = ok && surface;
        key = false;
        fails = ok ? 0 : fails + 1;
        return decoder;
    }

    /** The decoder broke (failed while decoding, or found released): let go, made again with a later frame. */
    void broke() { decoder = key = false; }

    boolean hasDecoder() { return decoder; }

    /** A frame came (isKey: a full picture). MAKE has started a try already (making()). */
    int frame(boolean isKey, long now) {
        if (!surface) return DROP;
        if (!decoder) return mayMake(now) != 0 ? MAKE : DROP;
        if (!key && !isKey) return WAIT_KEY;
        key = true;
        return FEED;
    }
}
