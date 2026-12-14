package com.yosemite.arcade;

/**
 * Frame rate Auto, the host: a game that runs at 30 fps on a seat whose encoder spends bits on each copy (constant
 * bitrate) is streamed at 30 (`DECODE_PACE 30`), so half the frames, each worth sending, cross the network. Plain Java;
 * VideoPipe calls it once a second under its pace lock and puts the lower of this pace and the decoder's
 * ({@link DecodePace}) on the wire as one.
 *
 * It works on FrameRate's window counts, never on its sticky votes: it asks after {@link #ASK_WINDOWS} windows of a
 * costly-copy 30 with no 60 or tiny-copy window between. It counts as streaming 30 only once the seat obeyed: 2 s of
 * at most {@link #CONFIRM_FPS} frames arriving (only then, under Smooth, does VideoPipe hold each frame 2 refreshes). A seat that
 * still sends over {@link #REFUSED_FPS} a second for {@link #REFUSE_S} s is not asked again this game (another
 * server's seats may allow only 60).
 *
 * Now and then it takes the pace off to see whether the game runs at 60 again (a still screen, at least
 * {@link #MIN_CHECK_GAP_S} s after the ask; else the timer, {@link #CHECK_FIRST_S} s then doubling up to
 * {@link #CHECK_MAX_S}). A check skips {@link #SETTLE_S} s (a window that mixes both rates), then reads
 * {@link #CHECK_WINDOWS} windows in motion: 30 asks again, tiny copies leave it off (left out under Smooth), 60
 * leaves it off; the {@link #MAX_BACK}th time back to 60 it stops asking this game (a rate that keeps changing would
 * toggle everyone's capture). One per game: a new game has a new VideoPipe.
 */
final class GamePace {

    /** Costly-copy 30 windows in a row (no 60 or tiny window between) before asking. */
    static final int ASK_WINDOWS = 5;
    /** Seconds skipped after a change (the seat follows about a round trip later; a window mixes both rates). */
    static final int SETTLE_S = 2;
    /** Windows in motion a check reads. */
    static final int CHECK_WINDOWS = 3;
    /**
     * The timer's first check, its cap, and the least time from an ask to a still screen's check, in seconds. Long:
     * whether the seat sends every viewer a keyframe at a rate change isn't known (read 2026-12-13: it seems to
     * reconfigure the capture's rate in place and to rebuild only when that fails), and a keyframe costs everyone.
     */
    static final int CHECK_FIRST_S = 60, CHECK_MAX_S = 240, MIN_CHECK_GAP_S = 40;
    /** Frames arriving in a second: at most this, the seat streams 30; over {@link #REFUSED_FPS}, it kept 60. */
    static final int CONFIRM_FPS = 36, REFUSED_FPS = 45;
    /** Seconds over {@link #REFUSED_FPS} (after {@link #SETTLE_S}) before giving up for the game. */
    static final int REFUSE_S = 3;
    /** Checks that find 60 before it stops asking this game. */
    static final int MAX_BACK = 3;
    /** The pace asked for. */
    static final int FPS = 30;

    static final int OFF = 0, ASKED = 1, CHECKING = 2, DONE = 3;

    int state = OFF;
    /** Checks made, and those that found the game at 60. */
    int checks, backTo60;
    private int seen, sinceAsk, waitS = CHECK_FIRST_S, settle, fast, slow;
    private boolean confirmed;
    private long c30, cTiny, c60, cStill;      // FrameRate's counts at the last second
    private long base30, baseTiny, base60;     // ... at the start of a check

    /** The pace this asks of the server: {@link #FPS} or 0 (nothing). */
    int wanted() { return state == ASKED ? FPS : 0; }

    /** The seat streams 30 for us (it was asked, and about 30 frames a second arrive). */
    boolean streaming30() { return state == ASKED && confirmed; }

    /** It stopped asking this game because the seat kept 60 (not because the game's rate kept changing). */
    boolean refused() { return state == DONE && backTo60 < MAX_BACK; }

    /**
     * Once a second. Returns why the pace changed (VideoPipe adds what went to the server), or null.
     * @param auto Frame rate is Auto
     * @param decoding the host decodes its picture (not stepped away, the picture not hidden)
     * @param decoderPaced the decoder's own pace holds (DecodePace)
     * @param framesIn frames that arrived this second
     */
    String second(boolean auto, boolean decoding, boolean decoderPaced, int framesIn, FrameRate r) {
        long n30 = r.costly30Windows, nTiny = r.tiny30Windows, n60 = r.sixtyWindows, nStill = r.stillWindows;
        long d30 = n30 - c30, dTiny = nTiny - cTiny, d60 = n60 - c60, dStill = nStill - cStill;
        c30 = n30; cTiny = nTiny; c60 = n60; cStill = nStill;
        if (!auto) { seen = 0; return autoOff(); }
        if (!decoding) { seen = 0; return null; } // (VideoPipe.restPace took it off already)
        switch (state) {
            case OFF:
                if (decoderPaced) { seen = 0; return null; }
                if (d60 > 0 || dTiny > 0) seen = 0;
                else seen += d30;
                if (seen < ASK_WINDOWS) return null;
                seen = 0;
                state = ASKED; sinceAsk = 0; confirmed = false; fast = 0; slow = 0;
                return "the game runs at 30 fps and its copies cost data";
            case ASKED:
                sinceAsk++;
                if (framesIn <= CONFIRM_FPS) { slow++; fast = 0; }
                else { slow = 0; fast = framesIn > REFUSED_FPS ? fast + 1 : 0; }
                if (!confirmed && slow >= 2) confirmed = true;
                if (sinceAsk > SETTLE_S && fast >= REFUSE_S) {
                    state = DONE;
                    return "the server still sends 60 after asking for 30; not asked again this game";
                }
                if (decoderPaced) return null; // (no check while the decoder's pace holds)
                if (confirmed && dStill > 0 && sinceAsk >= MIN_CHECK_GAP_S) return check("a still screen, checking the game's frame rate");
                if (sinceAsk >= waitS) return check("checking the game's frame rate after " + waitS + " s");
                return null;
            case CHECKING:
                if (settle > 0) {
                    if (--settle == 0) { base30 = c30; baseTiny = cTiny; base60 = c60; }
                    return null;
                }
                long k30 = c30 - base30, kTiny = cTiny - baseTiny, k60 = c60 - base60;
                if (k30 + kTiny + k60 < CHECK_WINDOWS) return null; // (a still screen waits; the pace is off already)
                if (k30 >= 2) {
                    state = ASKED; sinceAsk = 0; confirmed = false; fast = 0; slow = 0;
                    waitS = Math.min(CHECK_MAX_S, waitS * 2);
                    return "the game still runs at 30 fps (next check in " + waitS + " s)";
                }
                seen = 0;
                waitS = CHECK_FIRST_S;
                if (kTiny >= 2) {
                    state = OFF;
                    return "the game's copies are tiny now (left out under Smooth)";
                }
                backTo60++;
                if (backTo60 >= MAX_BACK) {
                    state = DONE;
                    return "the game's frame rate keeps changing; not asked again this game";
                }
                state = OFF;
                return "the game runs at 60 fps again";
            default: // DONE
                return null;
        }
    }

    /** Frame rate set to 60: an ask (or a check) ends. Returns why, or null when nothing was asked. */
    String autoOff() {
        if (state != ASKED && state != CHECKING) return null;
        state = OFF;
        seen = 0; confirmed = false; waitS = CHECK_FIRST_S;
        return "Frame rate set to 60";
    }

    /**
     * The host stops decoding (VideoPipe.restPace): the pace comes off, and is asked for again after {@link #ASK_WINDOWS}
     * windows once the picture is back. A game given up on stays so. True when the server held this pace.
     */
    boolean rest() {
        boolean held = state == ASKED;
        if (state != DONE) state = OFF;
        seen = 0; waitS = CHECK_FIRST_S; confirmed = false;
        return held;
    }

    private String check(String why) {
        state = CHECKING;
        settle = SETTLE_S;
        checks++;
        return why;
    }
}
