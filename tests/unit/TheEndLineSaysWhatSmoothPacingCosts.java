package com.yosemite.arcade;

/**
 * QueueWait: the stream's end line says how long frames stood in smooth pacing's queue, how often a second one stood
 * behind, and how often a refresh found nothing, so a change to the pacing can be measured instead of guessed.
 */
public final class TheEndLineSaysWhatSmoothPacingCosts {

    static final int REFRESH = 17;

    static void run(QueueWait q, long[] clock, int refreshes, int depth, int oldestAge) {
        for (int i = 0; i < refreshes; i++) { clock[0] += REFRESH; q.refresh(depth, oldestAge, clock[0]); }
    }

    public static void testTheWaitIsWhatFramesReallyWaited() {
        QueueWait q = new QueueWait();
        long[] t = { 1000 };
        run(q, t, 100, 1, 6);
        T.eq("frames waited 6 ms for their refresh, two waiting 0%, 0 refreshes found none", q.summary(), "one in line, 6 ms each");
        run(q, t, 100, 2, 23);
        T.yes(q.summary().startsWith("frames waited 14 ms for their refresh, two waiting 50%"), "half of them a refresh longer: " + q.summary());
    }

    public static void testARefreshWithNothingCountsWhileTheStreamFlows() {
        QueueWait q = new QueueWait();
        long[] t = { 1000 };
        run(q, t, 60, 1, 6);
        run(q, t, 2, 0, 0); // a frame came late: the screen repeats one
        run(q, t, 60, 1, 6);
        T.yes(q.summary().endsWith(" 2 refreshes found none"), q.summary());
    }

    public static void testAStreamThatStoodStillIsNotCounted() {
        QueueWait q = new QueueWait();
        long[] t = { 1000 };
        run(q, t, 60, 1, 6);
        t[0] += 3_000; // the connection dropped: no frames for three seconds
        run(q, t, 120, 0, 0);
        T.yes(q.summary().endsWith(" 0 refreshes found none"), "a stopped stream is not a late frame: " + q.summary());
    }

    public static void testNothingPacedSaysSo() {
        T.eq("no frames paced", new QueueWait().summary(), "a stream that never showed a frame");
    }
}
