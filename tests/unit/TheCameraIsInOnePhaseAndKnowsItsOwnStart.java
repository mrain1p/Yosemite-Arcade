package com.yosemite.arcade;

/**
 * CameraState: the camera's state is one machine. Each start is a Run of its own; a callback of an older start (an
 * open Android answers late, a picture of a closed encoder) is told apart by being no longer current, never by
 * comparing counters. Its phase says where it is: IDLE, waiting at the gate or for a camera to be free, opening,
 * configuring, starting, live, or closing an older start's late open.
 * 2026-12-08 review (C1): twenty loose fields under three guards and five separate rules; which combinations were
 * legal was said nowhere.
 */
public final class TheCameraIsInOnePhaseAndKnowsItsOwnStart {

    public static void testAStartGoesThroughEachPhaseInTurn() {
        CameraState st = new CameraState();
        T.eq(CameraState.IDLE, st.phase(), "nothing yet");
        st.switched(true);
        T.eq(CameraState.OPEN, st.next(), "on: open");
        T.eq(CameraState.WAIT, st.gate(1_000, true), "another game's camera still closing");
        T.eq(CameraState.WAIT_GATE, st.phase(), "waiting at the gate");
        T.eq(CameraState.GO, st.gate(3_500, false), "it closed");
        T.eq(2_500L, st.waited(), "how long it waited, for the event log");
        CameraState.Run r = st.begin(3_500);
        T.eq(CameraState.OPENING, st.phase(), "its encoder made");
        st.asked(r);
        T.yes(st.opening(), "with Android");
        T.yes(st.answered(r), "opened, and still the current start");
        T.no(st.opening(), "answered");
        st.opened(r);
        T.eq(CameraState.CONFIGURING, st.phase(), "setting up its capture");
        st.configured(r, 4_000);
        T.eq(CameraState.STARTING, st.phase(), "capturing, no picture yet");
        T.no(st.live(), "not live before a picture");
        T.eq(CameraState.FIRST, st.pictured(r, 4_300), "its first picture: said on");
        T.eq(CameraState.LIVE, st.phase(), "live");
        T.yes(st.live() && st.ran(), "live, and it ran");
        T.eq(CameraState.MORE, st.pictured(r, 4_350), "a later picture says nothing");
        st.switched(false);
        T.eq(CameraState.CLOSE, st.next(), "off: closed");
        T.yes(st.close(), "its pictures had come: \"You\" goes");
        T.eq(CameraState.IDLE, st.phase(), "back to nothing");
    }

    public static void testAnOlderStartsCallbacksAreStale() {
        CameraState st = new CameraState();
        st.switched(true);
        st.next();
        CameraState.Run first = st.begin(1_000);
        st.asked(first);
        st.answered(first);
        st.opened(first);
        st.switched(false);
        st.next();
        st.close();
        st.switched(true);
        st.next();
        CameraState.Run second = st.begin(2_000);
        T.no(st.current(first), "the first start is over");
        T.yes(st.current(second), "the second is the one running");
        T.eq(CameraState.STALE, st.pictured(first, 2_100), "a late picture of the first: stale");
        st.configured(first, 2_100);
        T.eq(CameraState.OPENING, st.phase(), "the first's late capture changes nothing of the second");
    }

    public static void testAnOpenAndroidNeverAnswersIsLetGoOnceItsStartIsOver() {
        CameraState st = new CameraState();
        st.switched(true);
        st.next();
        CameraState.Run r = st.begin(1_000);
        st.asked(r);
        T.eq(CameraState.LATER, st.openOverdue(r), "still the current start: its watch fails it, looked at again later");
        st.switched(false);
        st.next();
        st.close();
        T.eq(CameraState.CLOSING, st.phase(), "its open is still with Android");
        st.stop();
        T.no(st.mayQuit(), "the camera thread waits for that open");
        T.eq(CameraState.LET_GO, st.openOverdue(r), "over, and never answered: let go");
        T.no(st.opening(), "no longer holds the gate for others");
        T.eq(CameraState.IDLE, st.phase(), "nothing with Android any more");
        T.no(st.mayQuit(), "but its answer may still come: the thread stays to close it");
        T.no(st.answered(r), "it came, late: not a current start (closed at once)");
        T.yes(st.mayQuit(), "now the thread may end");
        T.eq(CameraState.ANSWERED_ALREADY, st.openOverdue(r), "nothing more to give up");
    }

    public static void testAFailureWaitsForTheCameraToBeFreeThenOpensOnceMore() {
        CameraState st = new CameraState();
        st.switched(true);
        st.next();
        CameraState.Run r = st.begin(10_000);
        T.yes(st.current(r), "running");
        st.close();
        T.eq(CameraState.REOPEN, st.failed(r, 20_000), "the first failure: opened once more");
        st.waitFree(true);
        T.eq(CameraState.WAIT_FREE, st.phase(), "waiting for Android to say the camera is free");
        T.eq(CameraState.NOTHING, st.next(), "not opened meanwhile");
        st.waitFree(false);
        T.eq(CameraState.OPEN, st.next(), "free again: opened");
        CameraState.Run again = st.begin(25_000);
        st.close();
        T.eq(CameraState.OFF, st.failed(again, 30_000), "failing again right after: off");
        T.no(st.on(), "the switch went off");
        T.no(st.ran(), "it never sent a picture: a failed start");
        T.eq(CameraState.NOTHING, st.next(), "nothing to do");
    }

    public static void testAFailureAfterTheSwitchMovedFollowsTheSwitch() {
        CameraState st = new CameraState();
        st.switched(true);
        st.next();
        CameraState.Run r = st.begin(10_000);
        st.switched(false);
        st.switched(true);
        st.close();
        T.eq(CameraState.FOLLOW, st.failed(r, 11_000), "switched off and on since it began: as the switch says");
        T.yes(st.on(), "still on");
        T.eq(CameraState.OPEN, st.next(), "opened again");
    }

    /** Watched every 10 ms, on time (as the camera thread does), from..to: what it says at to; -1 if it failed sooner. */
    private static int watchedTo(CameraState st, CameraState.Run r, long from, long to) {
        for (long t = from; t < to; t += 10) if (st.watch(r, t) != CameraState.FINE) return -1;
        return st.watch(r, to);
    }

    public static void testTheWatchTellsAnOpenThatNeverCameFromACaptureThatSentNothing() {
        CameraState st = new CameraState();
        st.switched(true);
        st.next();
        CameraState.Run r = st.begin(10_000);
        T.eq(CameraState.FINE, watchedTo(st, r, 10_000, 15_000), "still opening");
        T.eq(CameraState.NOT_OPEN, watchedTo(st, r, 15_010, 10_000 + CameraState.OPEN_MS), "never opened: \"not open after 10 s\"");
        st.configured(r, 20_010);
        T.eq(CameraState.NO_FIRST, watchedTo(st, r, 20_010, 20_010 + CameraState.FIRST_MS), "captured, nothing came: \"no picture after 4 s\"");
        st.pictured(r, 24_020);
        T.eq(CameraState.NO_MORE, watchedTo(st, r, 24_020, 24_020 + CameraState.GAP_MS), "came, then stopped");
    }

    public static void testStoppedNothingStartsAgainAndTheThreadMayEnd() {
        CameraState st = new CameraState();
        st.switched(true);
        st.next();
        CameraState.Run r = st.begin(1_000);
        st.switched(false);
        st.stop();
        T.no(st.mayQuit(), "a start still runs");
        T.eq(CameraState.CLOSE, st.next(), "closed");
        st.close();
        T.yes(st.mayQuit(), "then the thread ends");
        T.no(st.current(r), "and its callbacks are stale");
    }
}
