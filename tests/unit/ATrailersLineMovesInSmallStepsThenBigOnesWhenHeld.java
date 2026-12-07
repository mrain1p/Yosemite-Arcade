package com.yosemite.arcade;

/**
 * The line under a trailer's video on a TV (TrailerPlayer.scrubTo): ◀ ▶ move its knob STEP_S (about 5 s) a press;
 * held, about every STEP_EVERY_MS, and after about a second FAST_STEP_S (about 30 s) a step. The knob never leaves
 * the video's own length.
 */
public class ATrailersLineMovesInSmallStepsThenBigOnesWhenHeld {

    public static void testAPressMovesFiveSeconds() {
        T.eq(45.0, TrailerPlayer.scrubTo(40, 1, 0, 75), "ahead");
        T.eq(35.0, TrailerPlayer.scrubTo(40, -1, 0, 75), "back");
        T.eq(5, TrailerPlayer.STEP_S, "about 5 s");
    }

    public static void testHeldForASecondItMovesThirty() {
        T.eq(45.0, TrailerPlayer.scrubTo(40, 1, TrailerPlayer.FAST_AFTER_MS - 1, 600), "still small just before");
        T.eq(70.0, TrailerPlayer.scrubTo(40, 1, TrailerPlayer.FAST_AFTER_MS, 600), "big after about a second");
        T.eq(30, TrailerPlayer.FAST_STEP_S, "about 30 s");
        T.yes(TrailerPlayer.FAST_AFTER_MS >= 800 && TrailerPlayer.FAST_AFTER_MS <= 1500, "about a second");
    }

    public static void testItStaysInsideTheVideo() {
        T.eq(0.0, TrailerPlayer.scrubTo(3, -1, 0, 75), "not before the start");
        T.eq(75.0, TrailerPlayer.scrubTo(72, 1, 5000, 75), "not past the end");
    }

    public static void testAHeldKeyStepsAtItsOwnPaceNotTheRemotesRepeat() {
        T.yes(TrailerPlayer.stepsNow(0, 0), "a press always moves it");
        T.no(TrailerPlayer.stepsNow(3, 50), "a remote's repeat 50 ms later doesn't");
        T.yes(TrailerPlayer.stepsNow(3, TrailerPlayer.STEP_EVERY_MS), "after STEP_EVERY_MS it does");
    }
}
