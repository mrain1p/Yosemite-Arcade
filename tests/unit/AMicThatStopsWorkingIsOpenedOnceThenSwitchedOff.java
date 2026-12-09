package com.yosemite.arcade;

/**
 * Review 2026-12-08 (room-media D4): after Android's audio server restarted, the recorder returned an error on every
 * read for good; the mic loop went round every 5 ms for the rest of the game, the switch still on and nobody hearing.
 * Now a few bad reads in a row open the recorder again once; failing again soon after, the mic is given up on (off,
 * and the player told: LocalMedia.micFailed).
 */
public final class AMicThatStopsWorkingIsOpenedOnceThenSwitchedOff {

    public static void testAFewBadReadsAreWaitedOut() {
        MicWatch w = new MicWatch();
        for (int i = 1; i < MicWatch.BAD_READS; i++) T.eq(MicWatch.READ_ON, w.failed(false, i * 5), "bad read " + i);
        T.eq(MicWatch.REOPEN, w.failed(false, 100), "the " + MicWatch.BAD_READS + "th in a row: opened again");
    }

    public static void testAGoodReadStartsTheCountAgain() {
        MicWatch w = new MicWatch();
        for (int i = 1; i < MicWatch.BAD_READS; i++) w.failed(false, i);
        w.read(new byte[640], 640, 200, false);
        T.eq(MicWatch.READ_ON, w.failed(false, 210), "a sound read in between: not in a row");
    }

    public static void testARecorderAndroidSaysIsGoneIsOpenedAgainAtOnce() {
        MicWatch w = new MicWatch();
        T.eq(MicWatch.REOPEN, w.failed(true, 1000), "dead: no point in waiting");
    }

    public static void testFailingAgainSoonAfterGivesUp() {
        MicWatch w = new MicWatch();
        T.eq(MicWatch.REOPEN, w.failed(true, 1000), "first time: opened again");
        T.eq(MicWatch.GIVE_UP, w.failed(true, 1500), "again right after: given up");
    }

    public static void testFailingLongAfterIsOpenedAgainOnceMore() {
        MicWatch w = new MicWatch();
        T.eq(MicWatch.REOPEN, w.failed(true, 1000), "first time");
        T.eq(MicWatch.REOPEN, w.failed(true, 1000 + MicWatch.REOPEN_GAP_MS), "much later: a new hiccup, opened again");
    }
}
