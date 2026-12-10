package com.yosemite.arcade;

/**
 * DecodeGate: a frame is let go only once the decoder has stood more than 6 frames behind for 250 ms; a keyframe is
 * never let go, and one that finds the decoder behind is decoded in place of the backlog.
 * Incident (0.27.17, 2026-12-06): every frame that found no free decoder input within 8 ms was called lost, keyframes
 * too; a slow emulator sent about 57 LOST_FRAMEs a second and the seat's shared encoder sent about 23 keyframes a
 * second to everyone.
 */
public final class ASlowDecoderLetsFramesGoOnlyWhenItStaysBehind {

    /** A gate that has had its first keyframe (id 0) at 1000 ms. */
    private static DecodeGate started() {
        DecodeGate g = new DecodeGate();
        T.eq(DecodeGate.DECODE, g.decide(true, 0, 0, 0, 1000), "the first keyframe is decoded");
        return g;
    }

    public static void testAShortClumpIsDecodedLateNotLost() {
        DecodeGate g = started();
        for (int i = 1; i <= 12; i++) {
            T.eq(DecodeGate.DECODE, g.decide(false, i, i - 1, 10, 1000 + i * 20), "10 frames behind for " + i * 20 + " ms");
        }
    }

    public static void testABacklogStandingPastAQuarterSecondLetsAFrameGo() {
        DecodeGate g = started();
        T.eq(DecodeGate.DECODE, g.decide(false, 1, 0, 7, 1100), "behind: the hold starts");
        T.eq(DecodeGate.DECODE, g.decide(false, 2, 1, 7, 1350), "250 ms is not past the hold");
        T.eq(DecodeGate.DROP, g.decide(false, 3, 2, 7, 1351), "past the hold: let go, and told to the server");
    }

    public static void testSixFramesBehindIsNotBehind() {
        DecodeGate g = started();
        for (int i = 1; i <= 30; i++) T.eq(DecodeGate.DECODE, g.decide(false, i, i - 1, 6, 1000 + i * 50), "6 frames waiting");
    }

    public static void testCatchingUpStartsTheHoldOver() {
        DecodeGate g = started();
        g.decide(false, 1, 0, 9, 1100);
        T.eq(DecodeGate.DECODE, g.decide(false, 2, 1, 2, 1300), "caught up");
        T.eq(DecodeGate.DECODE, g.decide(false, 3, 2, 9, 1400), "behind again: a new hold");
        T.eq(DecodeGate.DECODE, g.decide(false, 4, 3, 9, 1600), "200 ms into the new hold");
        T.eq(DecodeGate.DROP, g.decide(false, 5, 4, 9, 1651), "past the new hold");
    }

    public static void testAKeyframeIsNeverLetGo() {
        DecodeGate g = started();
        g.decide(false, 1, 0, 20, 1100);
        T.eq(DecodeGate.DROP, g.decide(false, 2, 1, 20, 1400), "a frame is let go");
        T.eq(DecodeGate.FLUSH, g.decide(true, 3, 3, 20, 1410), "a keyframe while behind takes the backlog's place");
        T.eq(DecodeGate.DECODE, g.decide(true, 4, 4, 3, 1420), "a keyframe while keeping up is just decoded");
        T.eq(DecodeGate.DECODE, g.decide(false, 5, 4, 0, 1430), "and what follows it");
    }

    public static void testAKeyframeAfterAFlushIsFollowedByItsOwnFrames() {
        DecodeGate g = started();
        g.decide(false, 1, 0, 20, 1100);
        g.decide(false, 2, 1, 20, 1400);
        g.decide(true, 3, 3, 20, 1410);
        // the frame let go before the keyframe is forgotten: nothing after the keyframe is lost because of it
        T.eq(DecodeGate.DECODE, g.decide(false, 4, 3, 1, 1420), "built on the keyframe");
        T.eq(DecodeGate.DECODE, g.decide(false, 5, 4, 1, 1430), "and on");
    }

    public static void testAFrameBuiltOnALostOneIsLostToo() {
        DecodeGate g = started();
        g.decide(false, 1, 0, 9, 1100);
        T.eq(DecodeGate.DROP, g.decide(false, 2, 1, 9, 1400), "let go");
        T.eq(DecodeGate.DEPENDENT, g.decide(false, 3, 2, 2, 1410), "built on the one let go");
        T.eq(DecodeGate.DECODE, g.decide(false, 4, 1, 2, 1420), "the server predicted past it: built on an older one");
        // SP-D8: that frame cleared the clock; one built on the lost one after it waits its second, no keyframe at once
        T.eq(DecodeGate.DEPENDENT, g.decide(false, 5, 2, 2, 1430), "built on the lost one again: still waits");
        T.eq(DecodeGate.DECODE, g.decide(false, 6, 4, 2, 1440), "no keyframe asked yet: a frame on a kept one decodes");
    }

    public static void testAFrameThatDoesntSayWhatItBuildsOnAsksForAKeyframe() {
        DecodeGate g = started();
        g.decide(false, 1, 1, 9, 1100);
        T.eq(DecodeGate.DROP_FOR_KEY, g.decide(false, 2, 2, 9, 1400), "no reference to report: a keyframe instead");
        T.eq(DecodeGate.NO_KEY, g.decide(false, 3, 3, 0, 1410), "nothing decodes until it comes");
        T.eq(DecodeGate.DECODE, g.decide(true, 4, 4, 0, 1450), "the keyframe");
        T.eq(DecodeGate.DECODE, g.decide(false, 5, 4, 0, 1460), "and on");
    }

    public static void testFramesBuiltOnLostOnesForASecondAskForAKeyframe() {
        DecodeGate g = started();
        g.decide(false, 1, 0, 9, 1100);
        T.eq(DecodeGate.DROP, g.decide(false, 2, 1, 9, 1400), "let go at 1400");
        int id = 3;
        for (long t = 1450; t <= 2400; t += 50, id++) {
            T.eq(DecodeGate.DEPENDENT, g.decide(false, id, id - 1, 2, t), "still built on lost frames at " + t);
        }
        T.eq(DecodeGate.STALE, g.decide(false, id, id - 1, 2, 2401), "a second of it: ask for a keyframe");
        T.eq(DecodeGate.NO_KEY, g.decide(false, id + 1, id, 2, 2410), "then wait for it");
    }

    public static void testTheSecondIsNotStartedOverByAFrameThatSkipsTheLostOnes() {
        // the bug before: any frame that didn't build on a lost one set the 1 s clock back, so it never ran out
        DecodeGate g = started();
        g.decide(false, 1, 0, 9, 1100);
        T.eq(DecodeGate.DROP, g.decide(false, 2, 1, 9, 1400), "let go at 1400");
        T.eq(DecodeGate.DROP, g.decide(false, 3, 1, 9, 1500), "still behind: built on a kept frame, let go all the same");
        T.eq(DecodeGate.DEPENDENT, g.decide(false, 4, 3, 9, 2000), "built on a lost one");
        T.eq(DecodeGate.STALE, g.decide(false, 5, 4, 9, 2401), "the clock ran from 1400");
    }

    public static void testANewDecoderTakesOnlyAKeyframe() {
        DecodeGate g = started();
        g.configured();
        T.eq(DecodeGate.NO_KEY, g.decide(false, 1, 0, 0, 1100), "a delta frame before the keyframe");
        T.eq(DecodeGate.DECODE, g.decide(true, 2, 2, 0, 1200), "the keyframe");
        T.eq(DecodeGate.DECODE, g.decide(false, 3, 2, 0, 1210), "then the frames built on it");
    }

    public static void testFrameIdsComeRound() {
        DecodeGate g = new DecodeGate();
        g.decide(true, 65530, 65530, 0, 1000);
        g.decide(false, 65531, 65530, 9, 1100);
        T.eq(DecodeGate.DROP, g.decide(false, 65535, 65531, 9, 1400), "let go: id 65535");
        T.eq(DecodeGate.DEPENDENT, g.decide(false, 0, 65535, 2, 1410), "id 0 built on 65535");
    }

    public static void testALostIdHalfTheIdsAgoIsForgotten() {
        DecodeGate g = started();
        g.decide(false, 1, 0, 9, 1100);
        T.eq(DecodeGate.DROP, g.decide(false, 5, 1, 9, 1400), "let go: id 5");
        T.eq(DecodeGate.DECODE, g.decide(false, 5 + 32768, 5, 0, 1500), "an id this far on is not the lost one");
    }
}
