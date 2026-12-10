package com.yosemite.arcade;

/**
 * Lowest delay's one-frame hold (plain Java): a frame is never thrown away just because another came for the same
 * screen refresh.
 *
 * The screen takes a frame at a cut-off once per refresh: a frame handed over before the cut-off is shown at that
 * refresh, and of two handed over before the same cut-off only the newer is shown. Lowest delay hands each frame over
 * the moment it is decoded, so frames that come in a bunch were lost there, unseen by the app's own counters.
 * Measured on a Google TV Streamer on Wi-Fi (2026-12-10, Pikmin 2's title, 60 new frames a second): for seconds at a
 * time frames came in pairs, 28 ms then 5 ms apart; both of a pair made the same cut-off and the screen showed 30 of
 * 60; 40% of the frames that arrived were never shown, while the app counted 9 "dropped".
 *
 * The rule:
 *  - A frame that will be alone at its cut-off is handed over at once, as always: no delay.
 *  - A frame that comes while one handed over at once still waits for the same cut-off (two arrived for one refresh:
 *    a bunch) waits until just after that cut-off, so it is shown one refresh later instead of being lost.
 *  - Never more than one waits, never more than one refresh: if another comes meanwhile, the newest wins (the waiting
 *    one is let go and counted as dropped).
 *  - A held frame can make the next, evenly arriving one collide with it, and so on: a standing line, one refresh of
 *    delay on every frame. While arrivals still bunch (one within {@link #HOLD_ON_NS}) the line is kept, since it is
 *    what keeps those frames; once they have come evenly that long, the next collision is not held: the newest frame
 *    goes at once and the screen lets the held one go (one frame dropped, counted), and the delay is back to none.
 *    A late frame ends a line by itself, at no cost.
 * Smooth pacing is not this: it holds one or two frames on every refresh, bunch or not.
 *
 * Where the cut-off is: the refresh thread tells it at every refresh ({@link #refresh}): from Android 13 the screen's
 * own deadline for the next picture (Choreographer's frame timeline), before that the display's presentation deadline
 * and app vsync offset (one value per display, {@link #leadBefore}). It is taken {@link #LATE_NS} later than said: a
 * cut-off judged too late only costs a frame that would have been alone a short wait, judged too early it changes
 * nothing (the held frame still meets the first frame's cut-off; as before, the newer is shown). On the Streamer the
 * deadline is 0.7 ms before the cut-off measured from the frames the screen reported shown.
 *
 * Not thread-safe by itself: the caller (FrameShow) holds one lock for all calls.
 */
final class FrameHold {

    /** After the last bunch, a line of held frames is kept this long, then let go. */
    static final long HOLD_ON_NS = 250_000_000L;
    /** The cut-off is taken this much later than the screen says (see the class comment). */
    static final long LATE_NS = 1_500_000L;
    /** A held frame is handed over this long after the cut-off it waited for. */
    static final long MARGIN_NS = 1_500_000L;
    /** Refreshes older than this (the refresh thread stopped, the picture hidden): nothing is held. */
    static final long STALE_NS = 100_000_000L;

    /** What to do with a decoded frame. */
    static final int SHOW = 0,        // hand it over now
            HOLD = 1,                 // keep it; hand it over at {@link #holdUntil()}
            SHOW_HELD_GOES = 2,       // hand it over now; the held one is let go
            HOLD_HELD_GOES = 3,       // keep it in place of the held one (same time); the held one is let go
            SHOW_CATCH_UP = 4;        // hand it over now; the screen lets the frame handed before it go

    private long period = 16_666_667L; // the screen's refresh, ns: the shortest of the last refreshes' spacings
    private final long[] spacing = new long[16];
    private int spacings;
    private long lastRefresh;          // the last refresh's time (0: none yet)
    private long cutoff;               // one cut-off (any refresh's), with LATE_NS added; 0: unknown

    private long lastSlot;     // the cut-off the last frame handed over waits for (0: none)
    private boolean lastHeld;  // that frame was a held one
    private long bunchAt = Long.MIN_VALUE / 2;
    private boolean holding;
    private long heldSlot, holdUntil;

    /** Frames held a refresh and handed over; let go (newest wins, or a line let go). */
    long held, letGo, caughtUp;

    /**
     * The refresh thread, at every screen refresh: its time and the cut-off for a picture (0: not known), both on
     * System.nanoTime's clock.
     */
    void refresh(long frameNanos, long cutoffNanos) {
        long d = frameNanos - lastRefresh;
        if (lastRefresh != 0 && d > 3_000_000L && d < 200_000_000L) {
            // the shortest recent spacing: a refresh the thread was too late for makes two periods, not a new rate
            spacing[spacings++ % spacing.length] = d;
            long p = Long.MAX_VALUE;
            for (int i = 0; i < Math.min(spacings, spacing.length); i++) p = Math.min(p, spacing[i]);
            period = p;
        }
        lastRefresh = frameNanos;
        cutoff = cutoffNanos == 0 ? 0 : cutoffNanos + LATE_NS;
    }

    /**
     * Before Android 13: the cut-off from the display's own numbers. A refresh's vsync time comes {@code appVsyncOffset}
     * after the display's vsync, and a frame must be handed over {@code presentationDeadline} before the vsync it is
     * shown at: the cut-off is that far before a vsync. 0 if either is unknown.
     */
    static long leadBefore(long frameNanos, long appVsyncOffset, long presentationDeadline) {
        if (presentationDeadline <= 0) return 0;
        return frameNanos - Math.max(0, appVsyncOffset) - presentationDeadline;
    }

    /** The hold can work: the screen's refreshes and cut-off are known and fresh. */
    boolean ready(long now) {
        return cutoff != 0 && lastRefresh != 0 && now - lastRefresh < STALE_NS;
    }

    /** The cut-off a frame handed over at {@code t} makes (it is shown at the refresh after it). */
    long slotOf(long t) {
        return cutoff + ceilDiv(t - cutoff, period) * period;
    }

    private static long ceilDiv(long a, long b) {
        return -Math.floorDiv(-a, b);
    }

    private boolean sameSlot(long a, long b) {
        return Math.abs(a - b) < period / 2;
    }

    /** A decoded frame at {@code now}: what to do with it (one of the constants above). Call only when {@link #ready}. */
    int decide(long now) {
        long slot = slotOf(now);
        if (holding) {
            letGo++;
            if (slot >= heldSlot - period / 2) { // its own cut-off is the held one's: it goes now, in its place
                holding = false;
                lastSlot = slot;
                lastHeld = false;
                return SHOW_HELD_GOES;
            }
            return HOLD_HELD_GOES; // still before the first one's cut-off: it waits in the held one's place
        }
        // alone at its cut-off (or what was handed over before is from another cut-off reckoning): it goes now
        if (lastSlot == 0 || !sameSlot(slot, lastSlot)) {
            lastSlot = slot;
            lastHeld = false;
            return SHOW;
        }
        // a frame handed over already waits for this same cut-off
        boolean bunch = !lastHeld;
        if (bunch) bunchAt = now;
        if (bunch || now - bunchAt < HOLD_ON_NS) {
            holding = true;
            heldSlot = lastSlot + period;
            holdUntil = lastSlot + MARGIN_NS;
            return HOLD;
        }
        // arrivals have been even a while: the line ends here, this frame goes now and the held one before it is let go
        caughtUp++;
        lastSlot = slot;
        lastHeld = false;
        return SHOW_CATCH_UP;
    }

    /** A frame is held. */
    boolean holding() { return holding; }

    /** When the held frame is handed over (System.nanoTime). */
    long holdUntil() { return holdUntil; }

    /** The held frame was handed over at {@code now}. */
    void handedHeld(long now) {
        holding = false;
        held++;
        lastSlot = Math.max(slotOf(now), heldSlot);
        lastHeld = true;
    }

    /** The held frame is gone without being handed over (a flush, the decoder released). */
    void forget() {
        holding = false;
        lastSlot = 0;
        lastHeld = false;
    }

    /** For the stream's end line. */
    String summary() {
        if (held == 0 && letGo == 0 && caughtUp == 0) return "no frames held (none came two for one refresh)";
        return held + " frames held a refresh (two came for one), " + (letGo + caughtUp) + " let go (" + caughtUp
                + " to end a line)";
    }
}
