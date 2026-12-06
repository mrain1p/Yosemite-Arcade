package com.yosemite.arcade;

/**
 * The frame rate a decoder that can't keep up asks the stream server for (`DECODE_PACE <fps>`; plain Java; the
 * stream seat's own web client's DecodePace, same numbers). The server then captures the game at that rate, so the
 * decoder gets fewer frames instead of falling behind and letting them go.
 *
 * Once a second: a second is behind when any frame was let go or the decoder had more than {@link #BEHIND_QUEUE}
 * frames waiting on average. After {@link #ENGAGE_S} such seconds in a row the pace is {@link #CAP_SHARE} of the
 * frames the decoder turned out over them (rounded down), never under {@link #CAP_FLOOR}, and falls again the same
 * way while it stays behind. After {@link #LIFT_S} seconds keeping up it rises by {@link #LIFT_STEP}; falling behind
 * within {@link #REGRET_S} seconds of a rise takes the rise back and doubles the wait before the next. A pace that
 * rises to the stream's own rate asks for nothing (0). A second with no frames (a paused or still screen) counts
 * neither way.
 *
 * The pace caps the capture of the whole display, everyone's picture. So while the host decodes nothing (stepped away,
 * its picture hidden, the stream ending) it is taken off ({@link #rest()}: the server is told 0), and what was learnt is
 * kept: it is said again only once the decoder is back and has been behind {@link #ENGAGE_S} seconds in a row (the lower
 * of the kept pace and the new one). Never stated before that, also not on a new connection ({@link #stated()}).
 *
 * Its methods are called from three threads (network, decoder output, the 1 s tick): all synchronized.
 */
final class DecodePace {

    /** Mean frames of decode backlog over a second that count as behind. */
    static final int BEHIND_QUEUE = 4;
    /** Seconds behind in a row before the pace falls. */
    static final int ENGAGE_S = 3;
    /** Share of the frames the decoder turned out that the pace asks for. */
    static final double CAP_SHARE = 0.93;
    /** The lowest pace, in frames a second. */
    static final int CAP_FLOOR = 10;
    /** Seconds keeping up before the pace rises (doubled at each regret). */
    static final int LIFT_S = 20;
    /** How far each rise goes. */
    static final double LIFT_STEP = 1.1;
    /** How soon after a rise falling behind takes it back, in seconds. */
    static final int REGRET_S = 10;
    /** {@link #second()}: the pace stayed as it was. */
    static final int UNCHANGED = -1;

    private final int ceiling;
    private int cap;    // the pace learnt; 0: none
    private int stated; // the pace the server holds from us; 0: none (also while resting)
    private boolean resting; // the host stopped decoding: the learnt pace waits until the decoder is behind again
    private int frames, decisions, drops;
    private long backlog;
    private int behind, behindFrames, keeping, waitS = LIFT_S;
    private long second, raisedAt = Long.MIN_VALUE / 2;
    private int beforeRise; // 0: no rise to take back

    /** @param ceiling the stream's own frame rate: a pace that rises to it asks for nothing */
    DecodePace(int ceiling) {
        this.ceiling = ceiling;
    }

    /** A new decoder size or stream: nothing asked for. True when the server held a pace (tell it 0). */
    synchronized boolean reset() {
        boolean held = stated > 0;
        cap = 0;
        stated = 0;
        resting = false;
        frames = 0; decisions = 0; drops = 0; backlog = 0;
        behind = 0; behindFrames = 0; keeping = 0; waitS = LIFT_S;
        second = 0; raisedAt = Long.MIN_VALUE / 2; beforeRise = 0;
        return held;
    }

    /**
     * The host stopped decoding its picture: the pace comes off (everyone's capture goes back to the stream's rate) and
     * the learnt one is kept for when the decoder is back. True when the server held a pace (tell it 0).
     */
    synchronized boolean rest() {
        boolean held = stated > 0;
        stated = 0;
        resting = cap > 0;
        frames = 0; decisions = 0; drops = 0; backlog = 0;
        behind = 0; behindFrames = 0; keeping = 0;
        beforeRise = 0; // a rise made before resting is not taken back after it
        return held;
    }

    /** The pace learnt, also while resting; 0 for none. */
    synchronized int cap() {
        return cap;
    }

    /** The pace the server holds from us now; 0 for none. What a new connection says again. */
    synchronized int stated() {
        return stated;
    }

    /**
     * A frame the gate decided on.
     * @param waiting frames the decoder had yet to turn out then
     * @param dropped it (or the backlog ahead of it) was let go
     */
    synchronized void decided(int waiting, boolean dropped) {
        decisions++;
        backlog += waiting;
        if (dropped) drops++;
    }

    /** A frame the decoder turned out. */
    synchronized void decoded() {
        frames++;
    }

    /** Closes a second. Returns the pace to tell the server where it changed (0: ask for nothing), else {@link #UNCHANGED}. */
    synchronized int second() {
        long now = ++second;
        int made = frames, n = decisions;
        boolean late = drops > 0 || (n > 0 && (double) backlog / n > BEHIND_QUEUE);
        frames = 0; decisions = 0; backlog = 0; drops = 0;
        if (n == 0) return UNCHANGED;
        if (late) {
            keeping = 0;
            behindFrames += made;
            if (++behind >= ENGAGE_S) {
                resting = false; // behind again after a rest: the kept pace (or a lower one) is said again
                int pace = Math.max(CAP_FLOOR, (int) Math.floor(CAP_SHARE * behindFrames / behind));
                behind = 0;
                behindFrames = 0;
                if (beforeRise != 0 && now - raisedAt <= REGRET_S) {
                    cap = beforeRise;
                    waitS *= 2;
                } else if (cap == 0 || pace < cap) {
                    cap = pace;
                }
                beforeRise = 0;
            }
        } else {
            behind = 0;
            behindFrames = 0;
            if (cap != 0 && ++keeping >= waitS) {
                keeping = 0;
                int raised = (int) Math.ceil(cap * LIFT_STEP);
                beforeRise = cap;
                raisedAt = now;
                cap = raised >= ceiling ? 0 : raised;
                if (cap == 0) resting = false; // nothing left to keep
            }
        }
        if (resting || cap == stated) return UNCHANGED; // (resting: a rise is kept, never said: the server holds none)
        stated = cap;
        return cap;
    }
}
