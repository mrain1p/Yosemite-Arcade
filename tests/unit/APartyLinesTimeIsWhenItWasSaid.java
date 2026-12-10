package com.yosemite.arcade;

/**
 * 0.27.51 (2026-12-09, a party between the TV and the phone emulator): the party screen's times beside "left" and
 * "joined" were out of order. They counted from when the screen first drew a line, so lines that came during a game
 * read "now" under older ones. A line's time is when it was said (Party.chat's third field).
 */
public class APartyLinesTimeIsWhenItWasSaid {
    private static final long NOW = 1_000_000_000L;

    private static String[] line(String text, long at) { return new String[]{"", text, Long.toString(at)}; }

    public static void testTheTimeIsWhenItWasSaid() {
        T.eq("now", ChatLog.saidAgo(line("Sam joined the party", NOW - 20_000), NOW), "20 s ago");
        T.eq("5 min", ChatLog.saidAgo(line("Sam left the party", NOW - 5 * 60_000), NOW), "5 minutes ago");
        T.eq("2 h", ChatLog.saidAgo(line("hi", NOW - 2 * 3600_000L - 1), NOW), "two hours ago");
    }

    public static void testLinesDrawnLateKeepTheirOrder() {
        // "left" came first, during a game; "joined" a minute later; the screen draws both afterwards
        String left = ChatLog.saidAgo(line("Sam left the party", NOW - 8 * 60_000), NOW);
        String joined = ChatLog.saidAgo(line("Sam joined the party", NOW - 7 * 60_000), NOW);
        T.eq("8 min", left, "the older line reads older");
        T.eq("7 min", joined, "the newer line reads newer");
    }

    public static void testALineWithNoTimeOrABrokenOneReadsNow() {
        T.eq("now", ChatLog.saidAgo(new String[]{"Sam", "hi"}, NOW), "no time");
        T.eq("now", ChatLog.saidAgo(new String[]{"Sam", "hi", "x"}, NOW), "not a number");
        T.eq("now", ChatLog.saidAgo(line("hi", NOW + 5000), NOW), "a clock that moved back");
    }
}
