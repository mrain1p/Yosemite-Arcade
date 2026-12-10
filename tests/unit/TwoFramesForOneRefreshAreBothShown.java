package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * FrameHold, Lowest delay's one-frame hold: a frame that comes alone for its refresh goes to the screen at once; the
 * second of two that came for the same refresh waits just past the first one's cut-off and is shown a refresh later
 * instead of being lost; a line of held frames ends once arrivals have been even a while. Measured on a Google TV
 * Streamer (2026-12-10): frames came in pairs 28 ms then 5 ms apart and the screen showed 30 of 60.
 */
public final class TwoFramesForOneRefreshAreBothShown {

    static final long MS = 1_000_000L;
    static final long P = 16_666_667L;
    /** The screen's deadline, said at each refresh: this far after the refresh's own time. */
    static final long SAID = 3_333_333L;
    /** Where the screen really takes its frame (Streamer: 0.7 ms after the said deadline). */
    static final long REAL = SAID + 700_000L;

    /** A screen and the decoder's output thread around a FrameHold, on a made-up clock. */
    static final class Run {
        final FrameHold h = new FrameHold();
        final List<long[]> handed = new ArrayList<>(); // {frame number, time handed over}
        long refreshed = -1; // the last refresh number told
        int heldFrame = -1;
        final List<Integer> decisions = new ArrayList<>();

        void refreshTo(long t) {
            while ((refreshed + 1) * P <= t) { refreshed++; h.refresh(refreshed * P, refreshed * P + SAID); }
        }

        /** What the output thread does before it looks at a frame decoded at t: the held one goes if its time came. */
        void releaseDue(long t) {
            if (h.holding() && h.holdUntil() <= t) {
                long at = h.holdUntil();
                refreshTo(at);
                h.handedHeld(at);
                handed.add(new long[] { heldFrame, at });
            }
        }

        /** Frames decoded at these times (ms from the start, after a second of refreshes). */
        Run frames(double... ms) {
            for (int i = 0; i < ms.length; i++) {
                long t = 1000 * MS + (long) (ms[i] * MS);
                releaseDue(t);
                refreshTo(t);
                T.yes(h.ready(t), "the cut-off is known");
                int d = h.decide(t);
                decisions.add(d);
                if (d == FrameHold.HOLD || d == FrameHold.HOLD_HELD_GOES) heldFrame = i;
                else handed.add(new long[] { i, t });
            }
            releaseDue(Long.MAX_VALUE / 4);
            return this;
        }

        /** Frames the screen shows: of those handed over before the same real cut-off, the last. */
        List<Long> shown() {
            List<Long> out = new ArrayList<>();
            long lastCut = Long.MIN_VALUE;
            for (long[] f : handed) {
                long cut = cutOf(f[1]);
                if (cut == lastCut) out.set(out.size() - 1, f[0]); else out.add(f[0]);
                lastCut = cut;
            }
            return out;
        }

        int count(int decision) {
            int n = 0;
            for (int d : decisions) if (d == decision) n++;
            return n;
        }
    }

    /** The real cut-off a frame handed over at t makes. */
    static long cutOf(long t) {
        return REAL + (long) Math.ceil((t - REAL) / (double) P) * P;
    }

    /** Frames that come one per refresh, at any spacing jitter: all handed over the moment they are decoded. */
    public static void testEvenFramesGoAtOnceAndNoneIsHeld() {
        double[] ms = new double[120];
        for (int i = 0; i < ms.length; i++) ms[i] = 7 + i * 16.667 + (i % 3 - 1) * 1.5;
        Run r = new Run().frames(ms);
        T.eq(120, r.count(FrameHold.SHOW), "each goes at once");
        T.eq(0L, r.h.held, "none held");
        T.eq(120, r.shown().size(), "all shown");
        for (long[] f : r.handed) T.eq((long) (1000 * MS + (long) (ms[(int) f[0]] * MS)), f[1], "with no wait");
    }

    /** Pairs 28 ms then 5 ms apart (the Streamer's Wi-Fi): today the screen showed 30 of 60; held, all 60. */
    public static void testPairsInOneRefreshAreAllShown() {
        double[] ms = new double[60];
        for (int i = 0; i < 30; i++) { ms[2 * i] = 5 + i * 33.333; ms[2 * i + 1] = 10 + i * 33.333; }
        Run r = new Run().frames(ms);
        T.eq(30L, r.h.held, "the second of each pair waited a refresh");
        T.eq(0L, r.h.letGo + r.h.caughtUp, "none let go");
        T.eq(60, r.shown().size(), "every frame on the screen");
        for (long[] f : r.handed) {
            if (f[0] % 2 == 1) {
                long cutFirst = cutOf(1000 * MS + (long) (ms[(int) f[0] - 1] * MS));
                T.yes(f[1] > cutFirst && f[1] < cutFirst + 4 * MS, "the held one goes just after the first one's cut-off");
            }
        }
    }

    /** The same pairs handed over as they come (no hold): the screen shows only the newer of each. */
    public static void testWithoutTheHoldTheScreenShowsHalf() {
        Run r = new Run();
        for (int i = 0; i < 30; i++) {
            r.handed.add(new long[] { 2 * i, 1000 * MS + (long) ((5 + i * 33.333) * MS) });
            r.handed.add(new long[] { 2 * i + 1, 1000 * MS + (long) ((10 + i * 33.333) * MS) });
        }
        T.eq(30, r.shown().size(), "30 of 60: what the Streamer showed");
    }

    /** Three for one refresh: never more than one waits; the newest takes the waiting one's place. */
    public static void testOfThreeTheNewestWaits() {
        Run r = new Run().frames(5, 7, 9);
        T.eq(FrameHold.SHOW, r.decisions.get(0), "the first goes");
        T.eq(FrameHold.HOLD, r.decisions.get(1), "the second waits");
        T.eq(FrameHold.HOLD_HELD_GOES, r.decisions.get(2), "the third waits in its place");
        T.eq(1L, r.h.letGo, "one let go");
        List<Long> s = r.shown();
        T.eq(2, s.size(), "two refreshes, two frames");
        T.eq(2L, s.get(1), "the newest is the one shown second");
    }

    /** A frame that comes for the next refresh while one waits for it: it goes at once, the waiting one is let go. */
    public static void testANewerFrameForTheHeldOnesRefreshGoesAtOnce() {
        Run r = new Run();
        r.frames(); // the refreshes so far
        FrameHold h = r.h;
        long t0 = 1000 * MS + 5 * MS;
        r.refreshTo(t0);
        T.eq(FrameHold.SHOW, h.decide(t0), "first");
        T.eq(FrameHold.HOLD, h.decide(t0 + MS), "second, for the same cut-off, waits");
        long cut = h.slotOf(t0);
        long between = cut + FrameHold.MARGIN_NS / 2; // past the first one's cut-off, before the held one goes
        r.refreshTo(between);
        T.eq(FrameHold.SHOW_HELD_GOES, h.decide(between), "a newer one for that refresh goes now; the held one is let go");
        T.no(h.holding(), "nothing waits");
    }

    /** A line of held frames (a hiccup, then even arrivals) ends a quarter second after the last bunch. */
    public static void testALineEndsOnceArrivalsAreEven() {
        // one frame came late (28 ms), the next on time: a bunch; then even, each landing on the held one's refresh
        double[] ms = new double[60];
        ms[0] = 5;
        ms[1] = 33;
        ms[2] = 38;
        for (int i = 3; i < ms.length; i++) ms[i] = 38 + (i - 2) * 16.667;
        Run r = new Run().frames(ms);
        T.eq(1, r.count(FrameHold.SHOW_CATCH_UP), "the line was let go once");
        T.eq(1L, r.h.caughtUp, "counted");
        int last = r.decisions.lastIndexOf(FrameHold.SHOW_CATCH_UP);
        double lineMs = ms[last] - ms[2];
        T.yes(lineMs >= FrameHold.HOLD_ON_NS / MS && lineMs < FrameHold.HOLD_ON_NS / MS + 20,
                "after a quarter second of even frames: " + lineMs + " ms");
        for (int i = last + 1; i < ms.length; i++) T.eq(FrameHold.SHOW, r.decisions.get(i), "then each goes at once again");
        T.yes(r.shown().size() >= ms.length - 1, "one frame let go at most: " + r.shown().size());
    }

    /** A late frame ends a line by itself: nothing let go. */
    public static void testALateFrameEndsALineForFree() {
        Run r = new Run().frames(5, 33, 38, 55, 72, 105, 122);
        T.eq(0L, r.h.letGo + r.h.caughtUp, "none let go");
        T.eq(FrameHold.SHOW, r.decisions.get(5), "the late one (105 ms) is alone at its refresh");
        T.eq(FrameHold.SHOW, r.decisions.get(6), "and the one after it goes at once again");
        T.eq(7, r.shown().size(), "all shown");
    }

    /** No cut-off said, or no refresh for a while (the picture hidden): nothing is held. */
    public static void testNothingIsHeldWithoutAFreshCutOff() {
        FrameHold h = new FrameHold();
        T.no(h.ready(0), "nothing told yet");
        h.refresh(1000 * MS, 0);
        T.no(h.ready(1001 * MS), "a refresh without a cut-off");
        h.refresh(1000 * MS + P, 1000 * MS + P + SAID);
        T.yes(h.ready(1001 * MS + P), "both known");
        T.no(h.ready(1000 * MS + P + FrameHold.STALE_NS), "the refreshes stopped");
    }

    /** The refresh is the shortest recent spacing: a refresh the thread was too late for is not a slower screen. */
    public static void testASkippedRefreshIsNotASlowerScreen() {
        FrameHold h = new FrameHold();
        long t = 1000 * MS;
        for (int i = 0; i < 40; i++) { t += (i % 5 == 4) ? 2 * 20 * MS : 20 * MS; h.refresh(t, t + SAID); } // a 50 Hz screen
        long a = h.slotOf(t + SAID + FrameHold.LATE_NS + MS);
        long b = h.slotOf(t + SAID + FrameHold.LATE_NS + 21 * MS);
        T.eq(20 * MS, b - a, "cut-offs 20 ms apart");
    }

    /** Before Android 13: the cut-off from the display's numbers (Streamer: app offset 13.7 ms, deadline 34 ms). */
    public static void testTheDisplaysNumbersGiveTheCutOff() {
        long f = 5000 * MS;
        T.eq(f - 13_666_664L - 34 * MS, FrameHold.leadBefore(f, 13_666_664L, 34 * MS), "that far before");
        T.eq(0L, FrameHold.leadBefore(f, 13_666_664L, 0), "no deadline: unknown");
    }

    /** The end line says what the hold did. */
    public static void testTheEndLineSaysWhatWasHeld() {
        T.eq("no frames held (none came two for one refresh)", new FrameHold().summary(), "a calm stream");
        Run r = new Run().frames(5, 7, 9, 40);
        T.eq("1 frames held a refresh (two came for one), 1 let go (0 to end a line)", r.h.summary(), "one held, one let go");
    }
}
