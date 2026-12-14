package com.yosemite.arcade;

/**
 * When a phone or tablet's game moves its stream onto Android's new default network (StreamNet, StreamActivity's
 * networkChanged). Plain Java, main thread; times are uptime ms.
 *  - onto Wi-Fi or a cable: once it has settled for SETTLE_MS;
 *  - onto mobile data while the old network is still there: only once the old connection delivers nothing worth
 *    staying for (stalled): no bytes for STALL_MS, or no picture for NO_PICTURE_MS while one is expected (sound alone
 *    keeps bytes coming on a fading Wi-Fi), or the old network goes (StreamActivity.onClosed);
 *  - a move that settles comes no sooner than GAP_MS after the last one; a move off a stalled or gone connection goes
 *    at once (waiting would freeze the game).
 */
final class NetSwitch {
    static final long SETTLE_MS = 2000, STALL_MS = 1000, NO_PICTURE_MS = 3000, GAP_MS = 10_000;

    private long lastMoveAt = Long.MIN_VALUE / 2, stallBytes = -1, stallSince;

    /** ms still to wait before the next move may happen (0: now). */
    long waitBeforeMove(long now) {
        long left = lastMoveAt + GAP_MS - now;
        return left > 0 ? left : 0;
    }

    /** A move happened now. */
    void moved(long now) { lastMoveAt = now; }

    /** The old connection is watched from here: bytes it had taken so far, and when. */
    void watchFrom(long bytes, long now) {
        stallBytes = bytes;
        stallSince = now;
    }

    /**
     * The old connection delivers nothing worth staying for: no bytes for STALL_MS, or no picture for NO_PICTURE_MS
     * while one is expected.
     */
    boolean stalled(long bytes, long now, long msSincePicture, boolean pictureExpected) {
        if (pictureExpected && msSincePicture >= NO_PICTURE_MS) return true;
        if (bytes != stallBytes) { watchFrom(bytes, now); return false; }
        return now - stallSince >= STALL_MS;
    }

    /** Settle time before a move onto this kind: none onto mobile data (stalled decides), SETTLE_MS otherwise. */
    static long settle(boolean ontoMobileData) { return ontoMobileData ? 0 : SETTLE_MS; }
}
