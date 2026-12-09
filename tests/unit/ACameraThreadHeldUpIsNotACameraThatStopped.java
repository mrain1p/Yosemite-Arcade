package com.yosemite.arcade;

/**
 * CameraState.watch: the camera thread draws and encodes each picture and also runs the watch every 10 ms. When the
 * device is so busy that this thread itself is held up, no picture could come out meanwhile; that time is not the
 * camera's fault and is not counted against it (up to HELD_CAP_MS). A camera that truly stops, its thread running on
 * time, is still noticed after GAP_MS, and one held up for good is noticed all the same once the cap is used up.
 * 2026-12-09, an emulator on a busy computer: the camera thread ran 0.8 to 5.4 s late, and the camera was reopened
 * for it again and again (and, twice in 30 s, switched off), in the old camera code as in the new.
 */
public final class ACameraThreadHeldUpIsNotACameraThatStopped {

    /** A start whose capture was asked for at cfg, its pictures coming until last. */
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
            T.eq(CameraState.FINE, st.watch(r, t + 10), "pictures coming");
        }
        return r;
    }

    /** Watches every 10 ms, on time, from..to (both included): the first answer that isn't FINE, else FINE. */
    private static int onTime(CameraState st, CameraState.Run r, long from, long to) {
        for (long t = from; t <= to; t += 10) {
            int k = st.watch(r, t);
            if (k != CameraState.FINE) return k;
        }
        return CameraState.FINE;
    }

    public static void testAThreadHeldUpForSecondsIsNotAStoppedCamera() {
        CameraState st = new CameraState();
        CameraState.Run r = live(st, 10_000, 20_000);
        T.eq(CameraState.FINE, onTime(st, r, 20_020, 20_500), "on time, half a second without one");
        T.eq(CameraState.FINE, st.watch(r, 25_900), "the thread came back 5.4 s late: not the camera's fault");
        T.eq(CameraState.FINE, onTime(st, r, 25_910, 25_990), "and on time again");
        T.eq(CameraState.MORE, st.pictured(r, 26_000), "its pictures come again");
        T.eq(CameraState.FINE, onTime(st, r, 26_010, 28_990), "short of three seconds since");
        T.eq(CameraState.NO_MORE, st.watch(r, 29_000), "three seconds on time without one: stopped");
    }

    public static void testACameraThatStopsWhileItsThreadRunsOnTimeIsNoticedAsBefore() {
        CameraState st = new CameraState();
        CameraState.Run r = live(st, 10_000, 20_000);
        T.eq(CameraState.FINE, onTime(st, r, 20_020, 22_990), "a short gap");
        T.eq(CameraState.NO_MORE, st.watch(r, 23_000), "three seconds without one, the thread on time: stopped");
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
        T.eq(CameraState.FINE, onTime(st, r, 5_010, 6_000), "capturing");
        T.eq(CameraState.FINE, st.watch(r, 6_800), "the thread held up 0.8 s");
        T.eq(CameraState.FINE, onTime(st, r, 6_810, 7_000), "on time");
        T.eq(CameraState.FINE, st.watch(r, 8_400), "held up 1.4 s more");
        T.eq(CameraState.FINE, onTime(st, r, 8_410, 9_100), "four seconds since the capture, but 2.2 s of them held up");
        T.eq(CameraState.FIRST, st.pictured(r, 9_150), "its first picture came after all: no reopen");
        st = new CameraState();
        st.switched(true);
        st.next();
        r = st.begin(1_000);
        st.asked(r);
        st.answered(r);
        st.opened(r);
        st.configured(r, 5_000);
        T.eq(CameraState.FINE, onTime(st, r, 5_010, 8_990), "the thread on time: waited for as before");
        T.eq(CameraState.NO_FIRST, st.watch(r, 9_000), "four seconds and nothing: opened again, as before");
    }

    public static void testAPictureTakenOutByALateWatchExcusesNothingAfterIt() {
        CameraState st = new CameraState();
        CameraState.Run r = live(st, 10_000, 20_000);
        T.eq(CameraState.MORE, st.pictured(r, 21_500), "the late watch takes out a picture first");
        T.eq(CameraState.FINE, st.watch(r, 21_500), "then watches");
        T.eq(CameraState.FINE, onTime(st, r, 21_510, 24_490), "on time since");
        T.eq(CameraState.NO_MORE, st.watch(r, 24_500), "three seconds after that picture: stopped, nothing let off");
    }

    public static void testAThreadHeldUpForGoodStillEndsTheWait() {
        CameraState st = new CameraState();
        CameraState.Run r = live(st, 10_000, 20_000);
        long t = 20_010;
        int seen = CameraState.FINE;
        while (seen == CameraState.FINE && t < 60_000) { t += 600; seen = st.watch(r, t); }
        T.eq(CameraState.NO_MORE, seen, "every watch late and no picture: stopped all the same");
        T.yes(t <= 20_010 + CameraState.GAP_MS + CameraState.HELD_CAP_MS + 600, "within the cap and one gap");
    }
}
