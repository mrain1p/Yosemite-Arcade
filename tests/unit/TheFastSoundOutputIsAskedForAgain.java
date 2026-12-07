package com.yosemite.arcade;

/**
 * A game that opened on the slow sound output (the fast one was taken) asks for the fast one again while it plays:
 * soon at first, since another app's short sound is the usual reason, then ever less often, and never more than a
 * few times an hour (each ask opens and closes an output on the device).
 */
public final class TheFastSoundOutputIsAskedForAgain {

    public static void testSoonAtFirstThenTwiceTheWait() {
        T.eq(5_000L, AudioEngine.fastRetryMs(0), "first look 5 s into the game");
        T.eq(10_000L, AudioEngine.fastRetryMs(1), "then 10 s later");
        T.eq(20_000L, AudioEngine.fastRetryMs(2), "then 20 s");
        T.eq(160_000L, AudioEngine.fastRetryMs(5), "then 160 s");
    }

    public static void testNeverLongerThanFiveMinutes() {
        T.eq(300_000L, AudioEngine.fastRetryMs(6), "320 s is capped");
        T.eq(300_000L, AudioEngine.fastRetryMs(40), "an evening of play: every five minutes");
        T.eq(5_000L, AudioEngine.fastRetryMs(-1), "never a negative shift");
    }
}
