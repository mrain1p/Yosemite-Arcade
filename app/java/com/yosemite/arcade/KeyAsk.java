package com.yosemite.arcade;

/**
 * When a keyframe ask goes out (REQUEST_KEYFRAME; plain Java). A keyframe comes from the seat's one shared encoder,
 * so it reaches everyone in the game who takes the picture: the host, each guest (some on mobile data), each phone
 * showing a lower screen. Alone (phones that only talk or are controllers take no picture), the timing is as it always
 * was. With others taking the picture, every ask from a decoder that had a picture and lost it waits as a guest's
 * 'behind' ask does: 3 s, then 6, then 8; back to that after 30 s with none. Asks that start a picture stay quick.
 * Any thread.
 */
final class KeyAsk {
    /** The shortest time between two asks: the host's, and a viewer's (the seat's own web client's limit for one). */
    static final long HOST_MS = 500, GUEST_MS = 1500;
    /** With others in, a repair ask's gap starts here and doubles at each one sent: 3 s, 6 s, 8 s. */
    static final long SHARED_MS = 1500;
    /** The longest a spaced ask waits, and the quiet after which its wait starts over, in ms. */
    static final long MAX_MS = 8000, QUIET_MS = 30_000;
    /** VideoPipe's once-a-second follow-up while it waits for a keyframe that a repair ask wanted. */
    static final String WAITING = "still no keyframe";

    private long last = Long.MIN_VALUE / 2, lastSpaced = Long.MIN_VALUE / 2, gap;
    private int held;

    /** The asks that wait longer each time even alone (as before): the decoder fell behind. */
    static boolean behind(String why) {
        return "decoder behind".equals(why) || "frames lost for 1 s".equals(why) || VideoPipe.OLDER_ASK.equals(why);
    }

    /** With others in: every ask from a decoder that had a picture and lost it. */
    static boolean repair(String why) {
        return behind(why) || WAITING.equals(why) || why != null && why.startsWith("frame let go");
    }

    /**
     * @param base   the shortest time between two asks ({@link #HOST_MS}, {@link #GUEST_MS})
     * @param shared someone else takes the picture
     * @param now    a clock that never steps back (uptime ms): a wall clock set back would hold every ask until it
     *               passes the last one again
     * @return -1: held back. Else send it now; the number held back since the last one sent.
     */
    synchronized int ask(String why, long base, boolean shared, long now) {
        boolean spaced = shared ? repair(why) : behind(why);
        long floor = spaced && shared ? Math.max(base, SHARED_MS) : base;
        if (gap < floor || now - lastSpaced > QUIET_MS) gap = floor; // (other asks between leave it as it is)
        if (now - last < (spaced ? gap : base)) { held++; return -1; }
        last = now;
        if (spaced) { lastSpaced = now; gap = Math.min(MAX_MS, gap * 2); }
        int h = held;
        held = 0;
        return h;
    }

    /** How long the next spaced ask waits, in ms (the debug line). */
    synchronized long gapMs() { return gap; }
}
