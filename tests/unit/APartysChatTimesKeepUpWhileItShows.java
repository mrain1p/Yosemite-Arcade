package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;

/**
 * 0.27.58 (2026-12-10, the Fire TV left on a party): the times beside the party's chat lines ("17 min", "7 min") were
 * worked out only when the page was drawn, so a party screen left open kept saying "7 min" for a line said an hour
 * ago. PartyActivity redraws the times when the first of them would change (ChatLog.nextChange), only while in front.
 */
public final class APartysChatTimesKeepUpWhileItShows {
    private static final long NOW = 1_000_000_000L;

    private static String[] line(long agoMs) { return new String[]{"Sam", "hi", Long.toString(NOW - agoMs)}; }

    public static void testALineUnderAnHourChangesAtItsNextMinute() {
        T.eq(40_000L, ChatLog.nextChange(Collections.singletonList(line(20_000)), NOW), "\"now\" turns to \"1 min\" 40 s on");
        T.eq(30_000L, ChatLog.nextChange(Collections.singletonList(line(7 * 60_000 + 30_000)), NOW), "\"7 min\" turns to \"8 min\"");
    }

    public static void testTheSoonestLineSetsTheWaitAndAMinuteIsTheLongest() {
        T.eq(5_000L, ChatLog.nextChange(Arrays.asList(line(5 * 60_000 + 10_000), line(55_000)), NOW), "the soonest of two");
        T.eq(60_000L, ChatLog.nextChange(Collections.singletonList(line(2 * 3600_000L + 60_000)), NOW),
                "a line in hours still looks again within a minute");
    }

    public static void testNeverSoonerThanASecond() {
        T.eq(1000L, ChatLog.nextChange(Collections.singletonList(line(59_900)), NOW), "a change 100 ms away waits a second");
    }

    public static void testNothingToKeepUpWithIsNoClock() {
        T.eq(0L, ChatLog.nextChange(Collections.<String[]>emptyList(), NOW), "no lines");
        T.eq(0L, ChatLog.nextChange(null, NOW), "no list");
        T.eq(0L, ChatLog.nextChange(Collections.singletonList(new String[]{"Sam", "hi"}), NOW), "a line with no time reads \"now\" for good");
        T.eq(0L, ChatLog.nextChange(Collections.singletonList(new String[]{"Sam", "hi", "x"}), NOW), "nor a broken one");
    }

    public static void testWhatTheClockShowsIsWhatThePageShows() {
        // the wait ends where saidAgo reads the next number
        String[] l = line(7 * 60_000 + 30_000);
        long in = ChatLog.nextChange(Collections.singletonList(l), NOW);
        T.eq("7 min", ChatLog.saidAgo(l, NOW + in - 1), "just before");
        T.eq("8 min", ChatLog.saidAgo(l, NOW + in), "at the wait's end");
    }
}
