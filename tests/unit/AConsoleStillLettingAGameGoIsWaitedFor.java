package com.yosemite.arcade;

/**
 * "Save and quit it, then start this one" claimed the console again within seconds of RomM answering the save, and a
 * 409 then said the console was in use (or offered the game just quit back). A 409 that only says the console is
 * still letting a game go is now waited out and claimed again; one for a game still running is answered as before.
 */
public class AConsoleStillLettingAGameGoIsWaitedFor {

    public static void testDrainingIsWaitedFor() {
        T.yes(Lockout.transitional(true, "", Lockout.NO_ANSWER, false, false), "RomM says its seat is still shutting down");
        T.yes(Lockout.transitional(true, "2026-12-06T10:00:00", Lockout.NO_ANSWER, false, false), "draining, with a game named");
    }

    public static void testSomeoneElsesGameStillSaysInUse() {
        // their claim is never yours to RomM's status route: a 404, read as ENDED, says nothing about them
        T.no(Lockout.transitional(false, "2026-12-06T10:00:00", Lockout.ENDED, false, false), "another player's game: in use");
        T.no(Lockout.transitional(false, "2026-12-06T10:00:00", Lockout.NO_ANSWER, false, false), "not asked: in use");
    }

    public static void testYourOwnRunningGameStillOffersTheBusyScreen() {
        T.no(Lockout.transitional(false, "2026-12-06T10:00:00", Lockout.MINE, true, false), "yours and running: the busy screen");
        T.no(Lockout.transitional(false, "2026-12-06T10:00:00", Lockout.STARTING, true, false), "yours and starting: still starting");
        T.no(Lockout.transitional(false, "2026-12-06T10:00:00", Lockout.NO_ANSWER, true, false), "no answer about it: nothing known");
    }

    public static void testAGameJustEndedHereIsWaitedFor() {
        T.yes(Lockout.transitional(false, "2026-12-06T10:00:00", Lockout.MINE, true, true),
                "RomM answered its end a moment ago: a status still saying running only lags");
        T.yes(Lockout.transitional(false, "2026-12-06T10:00:00", Lockout.ENDED, true, true), "just ended, and RomM says so");
    }

    public static void testYourGameRommCallsOverIsWaitedFor() {
        T.yes(Lockout.transitional(false, "2026-12-06T10:00:00", Lockout.ENDED, true, false),
                "a 409 for your game that the status route calls over: only RomM's count lags");
    }

    public static void testTwoOfYourClaimsAtOnceAreNotThisCase() {
        T.no(Lockout.transitional(false, "", Lockout.NO_ANSWER, true, false), "no game named: the claim's own case (still starting)");
    }

    public static void testAnEndIsKeptAMinute() {
        long t = 5_000_000L;
        Lockout.over("2026-12-06T11:00:00", "switch", "New Pokemon Snap", t);
        T.yes(Lockout.endedRecently("2026-12-06T11:00:00", t + 3_000, Lockout.KEPT_MS), "3 s later: just ended");
        T.no(Lockout.endedRecently("2026-12-06T11:00:00", t + Lockout.KEPT_MS + 1, Lockout.KEPT_MS), "over a minute later: not any more");
        T.no(Lockout.endedRecently("2026-12-06T11:00:01", t + 3_000, Lockout.KEPT_MS), "another claim: not ended here");
        T.no(Lockout.endedRecently(null, t, Lockout.KEPT_MS), "no claim");
    }
}
