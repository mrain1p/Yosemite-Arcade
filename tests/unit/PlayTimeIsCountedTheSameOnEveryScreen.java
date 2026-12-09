package com.yosemite.arcade;

/**
 * PlaySessions: one session's length and what it adds to a total, the same on the game page, Home and a console's
 * page. Up to 0.27.34 each read RomM's sessions its own way: Home took duration_ms only, the console page counted a
 * session that never ended, so the same games added up to different times on different screens.
 */
public final class PlayTimeIsCountedTheSameOnEveryScreen {

    public static void testTheLengthRommWroteFirst() {
        T.eq(90_000L, PlaySessions.length(90_000, 5, 7, 1_000, 2_000), "duration_ms before anything else");
        T.eq(5_000L, PlaySessions.length(-1, 5, 7, 1_000, 2_000), "then duration_seconds");
        T.eq(7_500L, PlaySessions.length(-1, -1, 7.5, 1_000, 2_000), "then duration, in seconds");
        T.eq(1_000L, PlaySessions.length(-1, -1, -1, 1_000, 2_000), "then its end minus its start");
        T.eq(-1L, PlaySessions.length(-1, -1, -1, 2_000, 1_000), "an end before its start says nothing");
        T.eq(-1L, PlaySessions.length(-1, -1, -1, 0, 2_000), "no start says nothing");
    }

    public static void testABrokenSessionCountsNothing() {
        T.eq(60_000L, PlaySessions.counted(60_000), "a minute");
        T.eq(0L, PlaySessions.counted(-1), "not known");
        T.eq(0L, PlaySessions.counted(0), "nothing");
        T.eq(0L, PlaySessions.counted(PlaySessions.LONGEST_MS), "a day or more is a session that never ended");
        T.eq(PlaySessions.LONGEST_MS - 1, PlaySessions.counted(PlaySessions.LONGEST_MS - 1), "just under a day counts");
    }
}
