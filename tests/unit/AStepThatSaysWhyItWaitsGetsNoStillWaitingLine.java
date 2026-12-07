package com.yosemite.arcade;

/**
 * 2026-12-07: while a start waited for the last game on the console to close ("Closing Mario Bros", "Waiting for the
 * console to free up"), the loading screen also said "Still waiting for <server>. Some games take longer to start.":
 * the step already said why it waited, and the line blamed the game. That line is only for a step that doesn't.
 */
public class AStepThatSaysWhyItWaitsGetsNoStillWaitingLine {

    private static final long LONG = StreamScreens.Launch.LONG_WAIT, LAST = StreamScreens.Launch.LAST_WAIT;

    public static void testALongPlainStepShowsTheLine() {
        T.yes(StreamScreens.Launch.showLongWait(true, false, false, LONG), "a step that ran long");
        T.yes(StreamScreens.Launch.showLongWait(true, false, true, LAST), "the last step, sooner");
    }

    public static void testNotBeforeItRanLong() {
        T.no(StreamScreens.Launch.showLongWait(true, false, false, LONG - 1), "not yet");
        T.no(StreamScreens.Launch.showLongWait(true, false, false, -1), "a step not started");
    }

    public static void testAStepThatSaysWhyNeverShowsIt() {
        T.no(StreamScreens.Launch.showLongWait(true, true, false, LONG * 3), "Closing <game>: the step says why");
        T.no(StreamScreens.Launch.showLongWait(true, true, true, LAST * 5), "on any step");
    }

    public static void testNoWordsNoLine() {
        T.no(StreamScreens.Launch.showLongWait(false, false, false, LONG * 3), "no line set (the game runs)");
    }
}
