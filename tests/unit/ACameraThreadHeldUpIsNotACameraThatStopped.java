package com.yosemite.arcade;

/**
 * CameraState.watch: the camera thread takes out each picture and also runs the watch every WATCH_MS (once a second:
 * the pictures come out by the encoder's own callback, not by a poll every 10 ms, review 2026-12-08 RM-C12). When the
 * device is so busy that this thread itself is held up, no picture could come out meanwhile; that time (how late a
 * watch is past its WATCH_MS) is not the camera's fault and is not counted against it (up to HELD_CAP_MS). A camera that
 * truly stops, its thread running on time, is still noticed after GAP_MS, and one held up for good is noticed all the
 * same once the cap is used up.
 * 2026-12-09, an emulator on a busy computer: the camera thread ran 0.8 to 5.4 s late, and the camera was reopened
 * for it again and again (and, twice in 30 s, switched off), in the old camera code as in the new.
 */
public final class ACameraThreadHeldUpIsNotACameraThatStopped {

    private static final long W = CameraState.WATCH_MS;

    /** A start whose capture was asked for at cfg, its pictures coming every 100 ms until last, watched on time. */
    private static CameraState.Run live(CameraState st, long cfg, long last) {
        st.switched(true);
        st.next();
        CameraState.Run r = st.begin(cfg - 500);
        st.asked(r);
        st.answered(r);
        st.opened(r);
        st.configured(r, cfg);
        for (long t = cfg + 100; t <= last; t += 100) {
            st.pictured(r, t);
            if ((t - cfg) % W == 0) T.eq(CameraState.FINE, st.watch(r, t + 10), "pictures coming");
        }
        return r;
    }

    /** Watches every WATCH_MS, on time, from..to (both included): the first answer that isn't FINE, else FINE. */
    private static int onTime(CameraState st, CameraState.Run r, long from, long to) {
        for (long t = from; t <= to; t += W) {
            int k = st.watch(r, t);
            if (k != CameraState.FINE) return k;
        }
        return CameraState.FINE;
    }

    public static void testTheWatchIsOnceASecondNotAPoll() {
        T.eq(1_000L, CameraState.WATCH_MS, "once a second (it was every 10 ms for the camera's whole life)");
        T.yes(CameraState.WATCH_MS < CameraState.GAP_MS, "a stopped camera is still seen within a gap and a watch");
    }

    public static void testAThreadHeldUpForSecondsIsNotAStoppedCamera() {
        CameraState st = new CameraState();
        CameraState.Run r = live(st, 10_000, 20_000); // (the last watch at 20 010)
        T.eq(CameraState.FINE, onTime(st, r, 21_010, 21_010), "on time, a second without one");
        T.eq(CameraState.FINE, st.watch(r, 26_410), "the thread came back 4.4 s late: not the camera's fault");
        T.eq(CameraState.MORE, st.pictured(r, 26_500), "its pictures come again");
        T.eq(CameraState.FINE, onTime(st, r, 27_410, 29_410), "short of three seconds since");
        T.eq(CameraState.NO_MORE, st.watch(r, 29_500 + 10), "three seconds on time without one: stopped");
    }

    public static void testACameraThatStopsWhileItsThreadRunsOnTimeIsNoticedAsBefore() {
        CameraState st = new CameraState();
        CameraState.Run r = live(st, 10_000, 20_000);
        T.eq(CameraState.FINE, onTime(st, r, 21_010, 22_010), "a short gap");
        T.eq(CameraState.NO_MORE, st.watch(r, 23_010), "three seconds without one, the thread on time: stopped");
    }

    public static void testTheFirstPictureIsGivenTheTimeTheThreadWasHeldUp() {
        CameraState st = new CameraState();
        st.switched(true);
        st.next();
        CameraState.Run r = st.begin(1_000);
        st.asked(r);
        st.answered(r);
        st.opened(r);
        st.configured(r, 5_000);
        T.eq(CameraState.FINE, onTime(st, r, 6_000, 7_000), "capturing");
        T.eq(CameraState.FINE, st.watch(r, 9_500), "the thread held up 1.5 s past its watch");
        T.eq(CameraState.FINE, st.watch(r, 10_400), "on time: over five seconds since the capture, 1.5 s of them held up");
        T.eq(CameraState.FIRST, st.pictured(r, 10_450), "its first picture came after all: no reopen");
        st = new CameraState();
        st.switched(true);
        st.next();
        r = st.begin(1_000);
        st.asked(r);
        st.answered(r);
        st.opened(r);
        st.configured(r, 5_000);
        T.eq(CameraState.FINE, onTime(st, r, 6_000, 8_000), "the thread on time: waited for as before");
        T.eq(CameraState.NO_FIRST, st.watch(r, 9_000), "four seconds and nothing: opened again, as before");
    }

    public static void testAPictureTakenOutLateExcusesNothingAfterIt() {
        CameraState st = new CameraState();
        CameraState.Run r = live(st, 10_000, 20_000);
        T.eq(CameraState.MORE, st.pictured(r, 21_500), "a picture shows the thread running");
        T.eq(CameraState.FINE, st.watch(r, 21_510), "a watch right after counts nothing as held up");
        T.eq(CameraState.FINE, onTime(st, r, 22_510, 24_490), "on time since");
        T.eq(CameraState.NO_MORE, st.watch(r, 24_510), "three seconds after that picture: stopped, nothing let off");
    }

    public static void testAThreadHeldUpForGoodStillEndsTheWait() {
        CameraState st = new CameraState();
        CameraState.Run r = live(st, 10_000, 20_000);
        long t = 20_010;
        int seen = CameraState.FINE;
        while (seen == CameraState.FINE && t < 60_000) { t += W + 600; seen = st.watch(r, t); }
        T.eq(CameraState.NO_MORE, seen, "every watch late and no picture: stopped all the same");
        T.yes(t <= 20_010 + CameraState.GAP_MS + CameraState.HELD_CAP_MS + W + 600, "within the cap and one gap");
    }
}
