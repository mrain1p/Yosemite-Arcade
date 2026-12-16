package com.yosemite.arcade;

/**
 * While a game is being ended (Save and quit: the save, its retries, then the release), who or where the device is
 * must not change: a profile switch, sign-out or Reset replaces the sign-in and restarts the app, which ended the
 * save's retries (review 2026-12-15, S1). Who.stillInGame asks Lockout.anyEnding.
 */
public final class ASaveOnItsWayHoldsOffAChangeOfPerson {

    public static void testAnEndUnderWayIsSeenUntilItIsOver() {
        T.no(Lockout.anyEnding(), "nothing is ending");
        Lockout.ending("2026-12-15T10:00:00", "nes");
        T.yes(Lockout.anyEnding(), "a save is on its way");
        Lockout.ending("2026-12-15T10:05:00", "snes");
        Lockout.ended("2026-12-15T10:00:00");
        T.yes(Lockout.anyEnding(), "the other one still is");
        Lockout.ended("2026-12-15T10:05:00");
        T.no(Lockout.anyEnding(), "both over: the change may go on");
    }

    public static void testAnEndWithoutAClaimHoldsNothing() {
        Lockout.ending(null, "nes"); // (a game that never got its console: nothing to save)
        T.no(Lockout.anyEnding(), "nothing to wait for");
    }
}
