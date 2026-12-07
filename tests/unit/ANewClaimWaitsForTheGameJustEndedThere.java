package com.yosemite.arcade;

/**
 * After this app ended a game (save and quit, a release, Try again, Others can join), the next claim on that console
 * went out within seconds, while the seat could still be closing the old game. A claim within 30 s of such an end
 * now waits for it first: which end that is, per console, and for how long it counts.
 */
public class ANewClaimWaitsForTheGameJustEndedThere {

    public static void testTheLastEndOnThatConsoleCounts() {
        long t = 9_000_000L;
        Lockout.over("2026-12-06T12:00:00", "recent-a", "Mario Kart 8", t);
        Lockout.over("2026-12-06T12:05:00", "recent-a", "New Pokemon Snap", t + 5_000);
        Lockout.Over o = Lockout.recent("recent-a", t + 10_000, 30_000);
        T.yes(o != null, "an end 5 s ago on this console");
        T.eq("2026-12-06T12:05:00", o.claimedAt, "the newest end is the one to wait for");
        T.eq("New Pokemon Snap", o.name, "its name goes in \"Closing ...\"");
    }

    public static void testAnotherConsolesEndIsNoReasonToWait() {
        long t = 9_100_000L;
        Lockout.over("2026-12-06T12:10:00", "recent-b", "Super Metroid", t);
        T.yes(Lockout.recent("recent-c", t + 1_000, 30_000) == null, "nothing ended on this console");
        T.yes(Lockout.recent(null, t + 1_000, 30_000) == null, "no console");
    }

    public static void testAnEndStopsCountingAfterItsTime() {
        long t = 9_200_000L;
        Lockout.over("2026-12-06T12:20:00", "recent-d", "A Short Hike", t);
        T.yes(Lockout.recent("recent-d", t + 29_000, 30_000) != null, "29 s later: wait for it");
        T.yes(Lockout.recent("recent-d", t + 31_000, 30_000) == null, "31 s later: a normal claim");
        T.yes(Lockout.recent("recent-d", t + 59_000, 60_000) != null, "a longer look back still finds it");
    }

    public static void testOldEndsAreLetGo() {
        long t = 9_300_000L;
        Lockout.over("2026-12-06T12:30:00", "recent-e", "Tetris", t);
        Lockout.over("2026-12-06T12:31:00", "recent-f", "Zelda", t + Lockout.KEPT_MS + 1); // keeping a new end drops the stale
        T.no(Lockout.endedRecently("2026-12-06T12:30:00", t, Lockout.KEPT_MS), "an end kept past its minute is gone");
    }

    public static void testNoClaimIsKept() {
        Lockout.over(null, "recent-g", "x", 1);
        Lockout.over("", "recent-g", "x", 1);
        T.yes(Lockout.recent("recent-g", 2, 30_000) == null, "an end without a claim isn't one");
    }
}
