package com.yosemite.arcade;

/** Review S10: the "who is playing" poll backs off from a slow server, and comes back once it answers quickly. */
public final class ASlowServerIsAskedWhoIsPlayingLessOften {
    public static void testSlowRoundsDoubleTheWaitUpToEightTimes() {
        T.eq(1, PlayingWatch.slowAfter(0, 6000), "one slow round");
        T.eq(2, PlayingWatch.slowAfter(1, 9000), "two");
        T.eq(3, PlayingWatch.slowAfter(3, 30_000), "never past 8 times");
    }

    public static void testAQuickRoundPutsItBack() {
        T.eq(0, PlayingWatch.slowAfter(3, 300), "quick again");
        T.eq(0, PlayingWatch.slowAfter(0, PlayingWatch.SLOW_MS), "exactly the limit is not slow");
    }
}
