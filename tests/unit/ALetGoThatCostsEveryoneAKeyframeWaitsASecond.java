package com.yosemite.arcade;

/**
 * DecodeGate: with others in the game, where a frame let go costs everyone a keyframe (a guest, Android's software
 * decoder, a frame that doesn't say what it builds on), the backlog may stand 1 s before a frame goes, not 250 ms. A
 * hardware-decoder host's frame let go costs nobody a keyframe (LOST_FRAME), so it keeps the quarter second; and alone
 * nothing changes.
 */
public final class ALetGoThatCostsEveryoneAKeyframeWaitsASecond {

    /** A gate that has had its first keyframe (id 0) at 1000 ms. */
    private static DecodeGate started(boolean shared, boolean host, boolean chainOnly) {
        DecodeGate g = new DecodeGate();
        g.shared = shared;
        g.host = host;
        g.chainOnly = chainOnly;
        T.eq(DecodeGate.DECODE, g.decide(true, 0, 0, 0, 1000), "the first keyframe is decoded");
        return g;
    }

    /** Frames each built on the one before, 10 behind from 1100 ms: decoded through 1100 + holdMs, let go after. */
    private static void holds(DecodeGate g, long holdMs, String who) {
        int id = 1;
        for (long t = 1100; t <= 1100 + holdMs; t += 50, id++) {
            T.eq(DecodeGate.DECODE, g.decide(false, id, id - 1, 10, t), who + ": decoded late at " + t);
        }
        T.eq(DecodeGate.DROP, g.decide(false, id, id - 1, 10, 1101 + holdMs), who + ": let go past " + holdMs + " ms");
    }

    public static void testASoftwareDecoderHostWithOthersInHoldsASecond() {
        holds(started(true, true, true), DecodeGate.SHARED_HOLD_MS, "a software-decoder host with others in");
    }

    public static void testAGuestHoldsASecond() {
        holds(started(true, false, false), DecodeGate.SHARED_HOLD_MS, "a guest on a hardware decoder");
    }

    public static void testAHardwareDecoderHostKeepsAQuarterSecond() {
        holds(started(true, true, false), DecodeGate.OVERLOAD_HOLD_MS, "a hardware-decoder host with others in");
    }

    public static void testAloneNothingChanges() {
        holds(started(false, false, false), DecodeGate.OVERLOAD_HOLD_MS, "a viewer alone");
        holds(started(false, true, true), DecodeGate.OVERLOAD_HOLD_MS, "a software-decoder host alone");
    }

    public static void testAFrameThatDoesntSayWhatItBuildsOnHoldsASecondWithOthersIn() {
        DecodeGate g = started(true, true, false);
        T.eq(DecodeGate.DECODE, g.decide(false, 1, 1, 10, 1100), "behind: the hold starts");
        T.eq(DecodeGate.DECODE, g.decide(false, 2, 2, 10, 1351), "past a quarter second: still decoded");
        T.eq(DecodeGate.DECODE, g.decide(false, 3, 3, 10, 2100), "a second is not past the hold");
        T.eq(DecodeGate.DROP_FOR_KEY, g.decide(false, 4, 4, 10, 2101), "past it: let go, and a keyframe asked for");
    }
}
