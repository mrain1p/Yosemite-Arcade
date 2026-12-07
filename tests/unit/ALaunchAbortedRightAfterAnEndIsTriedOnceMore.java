package com.yosemite.arcade;

/**
 * RomM can give up on a launch when the seat still runs the game just ended there ("the stream server still ran an
 * earlier game that never shut down"). Within a minute of this app ending a game on that console, such a launch is
 * claimed once more instead of ending at "The game didn't start".
 */
public class ALaunchAbortedRightAfterAnEndIsTriedOnceMore {

    private static Lockout.Over endOn(String console, long at) {
        Lockout.over("2026-12-06T13:00:" + at % 60, console, "New Pokemon Snap", at);
        return Lockout.recent(console, at + 10_000, Lockout.ABORT_AFTER_END_MS);
    }

    public static void testRightAfterAnEndItIsTriedOnceMore() {
        Lockout.Over last = endOn("abort-a", 11_000_000L);
        T.yes(last != null, "an end 10 s ago on this console");
        T.yes(Lockout.claimOnceMore(false, last, false), "the seat was likely still closing it: once more");
    }

    public static void testNeverTwice() {
        Lockout.Over last = endOn("abort-b", 11_100_000L);
        T.no(Lockout.claimOnceMore(true, last, false), "tried once already: say it didn't start");
    }

    public static void testWithoutARecentEndItIsAnsweredAsBefore() {
        T.no(Lockout.claimOnceMore(false, null, false), "nothing ended here a moment ago");
        long t = 11_200_000L;
        Lockout.over("2026-12-06T13:10:00", "abort-c", "Tetris", t);
        T.yes(Lockout.recent("abort-c", t + Lockout.ABORT_AFTER_END_MS + 1, Lockout.ABORT_AFTER_END_MS) == null,
                "over a minute after the end: not put down to it");
    }

    public static void testAMissingFileIsTheAnswer() {
        Lockout.Over last = endOn("abort-d", 11_300_000L);
        T.no(Lockout.claimOnceMore(false, last, true), "the game's file is gone: no second try, the player hears why");
    }
}
