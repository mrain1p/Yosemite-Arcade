package com.yosemite.arcade;

/**
 * DecoderHold: a decoder that gives each frame out only after a few later ones went in, at any frame rate, is not
 * behind. Only frames beyond that depth count as backlog (the gate and the pace), so such a TV is not paced down to
 * 10 fps or made to let frames go.
 */
public final class FramesADecoderAlwaysHoldsAreNotBacklog {

    /** A decoder that keeps up but holds `depth` frames: frame n comes out when frame n + depth goes in. */
    private static DecoderHold keepingUpHolding(int depth, int frames) {
        DecoderHold h = new DecoderHold();
        for (long fed = 1; fed <= frames; fed++) if (fed > depth) h.turnedOut(fed - depth, fed);
        return h;
    }

    public static void testNothingKnownCountsEverythingInside() {
        DecoderHold h = new DecoderHold();
        T.eq(0, h.held(), "nothing turned out yet");
        T.eq(5, h.behind(5), "all 5 inside count");
    }

    public static void testADecoderHoldingFourIsNotBehindWithFourOrFiveInside() {
        DecoderHold h = keepingUpHolding(4, 60);
        T.eq(4, h.held(), "it holds 4");
        T.eq(0, h.behind(4), "4 inside: keeping up");
        T.eq(1, h.behind(5), "5 inside: one being decoded");
        T.eq(6, h.behind(10), "10 inside: 6 behind");
    }

    public static void testADecoderThatHoldsNothingCountsEveryFrame() {
        DecoderHold h = keepingUpHolding(0, 60);
        T.eq(0, h.held(), "it holds none");
        T.eq(7, h.behind(7), "7 inside: 7 behind");
    }

    public static void testTheLowestSeenIsTheDepth() {
        DecoderHold h = new DecoderHold();
        h.turnedOut(1, 9);  // the first frame is slow (the decoder starting)
        T.eq(8, h.held(), "first look");
        h.turnedOut(2, 6);
        h.turnedOut(3, 7);
        T.eq(4, h.held(), "then it shows its real depth");
        h.turnedOut(4, 12); // falling behind later doesn't raise it
        T.eq(4, h.held(), "still 4");
    }

    public static void testAFrameOutLaterThanH264CanHoldIsLateNotHeld() {
        DecoderHold h = new DecoderHold();
        h.turnedOut(1, 1 + DecoderHold.MOST + 1);
        T.eq(0, h.held(), "17 frames after: the decoder was behind");
        T.eq(17, h.behind(17), "so all of them count");
    }

    public static void testANewDecoderLearnsAgain() {
        DecoderHold h = keepingUpHolding(4, 30);
        h.reset();
        T.eq(0, h.held(), "a new decoder: not known");
        T.eq(4, h.behind(4), "all count until a frame comes out");
    }
}
