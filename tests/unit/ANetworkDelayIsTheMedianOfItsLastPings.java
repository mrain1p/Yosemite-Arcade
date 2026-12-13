package com.yosemite.arcade;

/**
 * The stats overlay's "delay N ms" and the end line's network delay (NetDelay): a ping on the stream socket every 2 s,
 * its pong timed. A Fold on mobile data (2026-12-13) had no number for the stream path's own round trip: the seat
 * works its out but never sends it, and the Connection test times RomM's API, not the seat. A pong that comes late
 * still counts with its real time (it carries the time its ping was queued), so the spikes show in the end line.
 */
public final class ANetworkDelayIsTheMedianOfItsLastPings {
    private static final long S = 1_000_000_000L, MS = 1_000_000L;

    public static void testOnePingEveryTwoSecondsWhileAnswered() {
        NetDelay n = new NetDelay();
        T.eq(true, n.due(0), "the first ping goes at once");
        T.eq(false, n.due(S), "waiting for its answer");
        n.answered(40 * MS);
        T.eq(false, n.due(1900 * MS), "answered: the next one 2 s after the last");
        T.eq(true, n.due(2 * S), "2 s after the last: the next ping");
    }

    public static void testTheOverlayShowsTheLastFifteen() {
        NetDelay n = new NetDelay();
        n.answered(10 * MS);
        n.answered(11 * MS);
        T.eq(-1, n.recentMedian(), "two answers: nothing shown yet");
        for (int ms = 12; ms <= 29; ms++) n.answered(ms * MS);
        T.eq(22, n.recentMedian(), "the median of 15..29");
        T.eq(15, n.recentLow(), "the lowest of the last 15");
        T.eq(29, n.recentHigh(), "the highest of the last 15");
    }

    public static void testALateAnswerCountsWithItsRealTime() {
        NetDelay n = new NetDelay();
        T.eq(true, n.due(0), "a ping");
        T.eq(false, n.due(4 * S), "still waiting at 4 s");
        T.eq(true, n.due(5 * S), "no answer for 5 s: the next ping goes anyway");
        n.answered(7 * S);    // the first one's answer, 7 s late (a mobile-data stall)
        n.answered(2 * S);    // and the second's, right behind it
        String s = n.summary();
        T.yes(s.contains("worst 7000 ms"), "the stall is the worst: " + s);
        T.no(s.contains("unanswered"), "both were answered: " + s);
    }

    public static void testAServerThatAnswersNoPingsIsAskedThreeTimes() {
        NetDelay n = new NetDelay();
        n.newConnection();
        T.eq(true, n.due(0), "1st");
        T.eq(true, n.due(5 * S), "2nd");
        T.eq(true, n.due(10 * S), "3rd");
        T.eq(false, n.due(15 * S), "none answered 5 s after the 3rd: no more");
        T.eq(false, n.due(60 * S), "nor later");
        T.eq(true, n.gaveUpNow(), "said once");
        T.eq(false, n.gaveUpNow(), "only once");
        n.newConnection();
        T.eq(true, n.due(61 * S), "a new connection asks again");
        T.eq(", network delay not measured (no answer to pings)", n.summary(), "the end line");
    }

    public static void testTheEndLineReadsLikeTheTouchDelay() {
        NetDelay n = new NetDelay();
        T.eq("", n.summary(), "never asked: nothing in the end line");
        int[] ms = { 30, 50, 40, 200, 45, 35, 60, 42, 38, 48 };
        long t = 0;
        for (int v : ms) { T.eq(true, n.due(t), "a ping at " + t); n.answered(v * MS); t += 2 * S; }
        int[] sorted = ms.clone();
        java.util.Arrays.sort(sorted);
        T.eq(", network delay over 10 pings: " + TouchDelay.median(sorted) + " ms median / " + TouchDelay.slowestTenth(sorted)
                + " ms for the slowest tenth, worst 200 ms", n.summary(), "the end line");
        T.eq(true, n.due(t), "one more ping, not answered yet");
        T.no(n.summary().contains("unanswered"), "one still on its way is not unanswered");
        n.newConnection();
        T.yes(n.summary().endsWith(" (1 unanswered)"), "lost with its connection: " + n.summary());
    }

    public static void testAnythingButOurOwnTimeIsIgnored() {
        NetDelay n = new NetDelay();
        T.eq(false, n.answered(-1), "a time from the future");
        T.eq(false, n.answered(61 * S), "over a minute");
        T.eq(-1, n.recentMedian(), "nothing counted");
        T.eq("", n.summary(), "nothing in the end line");
    }

    public static void testTheFifthAnswerOfAConnectionIsLogged() {
        NetDelay n = new NetDelay();
        for (int i = 1; i <= 4; i++) T.eq(false, n.answered(40 * MS), "answer " + i);
        T.eq(true, n.answered(40 * MS), "the 5th");
        T.eq(false, n.answered(40 * MS), "not again");
        n.newConnection();
        for (int i = 1; i <= 4; i++) n.answered(40 * MS);
        T.eq(true, n.answered(40 * MS), "the next connection's 5th");
    }
}
