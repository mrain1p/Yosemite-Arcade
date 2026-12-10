package com.yosemite.arcade;

/**
 * DecodePace: after 3 seconds behind in a row the host asks the server for 93% of the frames its decoder turned out
 * (never under 10 a second), rises 10% after 20 s keeping up, takes a rise back that fell behind within 10 s, and asks
 * for nothing once it rises to the stream's own 60. The numbers are the stream seat's own web client's.
 */
public final class ADecoderThatCantKeepUpAsksForFewerFrames {

    /** One second of the stream: 60 frames decided on with this backlog each, `drops` of them let go. */
    private static int second(DecodePace p, int backlog, int drops, int decoded) {
        for (int i = 0; i < 60; i++) p.decided(backlog, i < drops);
        for (int i = 0; i < decoded; i++) p.decoded();
        return p.second();
    }

    private static int behind(DecodePace p, int decoded) { return second(p, 5, 0, decoded); }

    private static int keepingUp(DecodePace p) { return second(p, 1, 0, 60); }

    /** A pace of 37 (three seconds behind, 40 frames a second decoded). */
    private static DecodePace pacedAt37() {
        DecodePace p = new DecodePace(60);
        behind(p, 40);
        behind(p, 40);
        T.eq(37, behind(p, 40), "93% of 40, rounded down");
        return p;
    }

    public static void testThreeSecondsBehindAsksFor93PercentOfWhatWasDecoded() {
        DecodePace p = new DecodePace(60);
        T.eq(DecodePace.UNCHANGED, behind(p, 40), "one second behind");
        T.eq(DecodePace.UNCHANGED, behind(p, 40), "two");
        T.eq(37, behind(p, 40), "three: 93% of 40 a second");
        T.eq(37, p.stated(), "and that is the pace the server holds");
    }

    public static void testTheAverageOverTheThreeSecondsCounts() {
        DecodePace p = new DecodePace(60);
        behind(p, 30);
        behind(p, 40);
        T.eq(37, behind(p, 50), "93% of the 40 a second they average");
    }

    public static void testFourFramesWaitingIsNotBehind() {
        DecodePace p = new DecodePace(60);
        for (int i = 0; i < 10; i++) T.eq(DecodePace.UNCHANGED, second(p, 4, 0, 30), "4 frames waiting on average");
        T.eq(0, p.stated(), "nothing asked for");
    }

    public static void testAnyFrameLetGoIsBehind() {
        DecodePace p = new DecodePace(60);
        second(p, 0, 1, 50);
        second(p, 0, 1, 50);
        T.eq(46, second(p, 0, 1, 50), "one frame let go a second, 50 decoded");
    }

    public static void testNeverUnderTenFrames() {
        DecodePace p = new DecodePace(60);
        behind(p, 4);
        behind(p, 4);
        T.eq(10, behind(p, 4), "the floor");
    }

    public static void testAStillSecondCountsNeitherWay() {
        DecodePace p = new DecodePace(60);
        behind(p, 40);
        behind(p, 40);
        T.eq(DecodePace.UNCHANGED, p.second(), "a second with no frames (a paused or still screen)");
        T.eq(37, behind(p, 40), "the third second behind");
    }

    public static void testItFallsFurtherWhileStillBehindButNeverRisesThatWay() {
        DecodePace p = pacedAt37();
        behind(p, 30);
        behind(p, 30);
        T.eq(27, behind(p, 30), "still behind at the lower rate: lower again");
        behind(p, 40);
        behind(p, 40);
        T.eq(DecodePace.UNCHANGED, behind(p, 40), "behind, but 37 is not under 27");
    }

    public static void testTwentySecondsKeepingUpRaisesItTenPercent() {
        DecodePace p = pacedAt37();
        for (int i = 1; i < 20; i++) T.eq(DecodePace.UNCHANGED, keepingUp(p), i + " s keeping up");
        T.eq(41, keepingUp(p), "20 s: 37 x 1.1, rounded up");
    }

    public static void testFallingBehindSoonAfterARiseTakesItBackAndWaitsLonger() {
        DecodePace p = pacedAt37();
        for (int i = 0; i < 20; i++) keepingUp(p);
        T.eq(41, p.stated(), "risen");
        behind(p, 41);
        behind(p, 41);
        T.eq(37, behind(p, 41), "behind within 10 s of the rise: back to 37");
        for (int i = 1; i < 40; i++) T.eq(DecodePace.UNCHANGED, keepingUp(p), i + " s keeping up (the wait doubled)");
        T.eq(41, keepingUp(p), "40 s");
    }

    public static void testRisingToTheStreamsOwnRateAsksForNothing() {
        DecodePace p = new DecodePace(60);
        behind(p, 60);
        behind(p, 60);
        T.eq(55, behind(p, 60), "behind at 60 decoded a second (frames let go)");
        for (int i = 0; i < 19; i++) keepingUp(p);
        T.eq(0, keepingUp(p), "55 x 1.1 is past 60: ask for nothing");
    }

    public static void testAResetAsksForNothing() {
        DecodePace p = pacedAt37();
        p.reset();
        T.eq(0, p.stated(), "a new picture size");
        behind(p, 40);
        T.eq(DecodePace.UNCHANGED, behind(p, 40), "and it counts three seconds again");
    }
}
