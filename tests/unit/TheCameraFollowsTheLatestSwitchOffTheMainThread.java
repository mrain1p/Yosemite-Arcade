package com.yosemite.arcade;

import java.util.ArrayDeque;
import java.util.Random;

/**
 * CameraState: the camera switch returns at once and the camera thread (CameraSend) opens or closes the camera to
 * match the latest wish. However quickly it is switched (on, off, on; pause and resume), it ends as last asked, and
 * never has two cameras open or opening at once. Driven here as CameraSend drives it, with Android's answers coming
 * whenever Android gets to them.
 */
public final class TheCameraFollowsTheLatestSwitchOffTheMainThread {

    /** The camera thread as a queue of what was posted to it, and Android's answers to opens, not posted yet. */
    static final class Cam {
        final CameraState st = new CameraState();
        final ArrayDeque<Runnable> q = new ArrayDeque<>();
        final ArrayDeque<CameraState.Run> asked = new ArrayDeque<>();
        CameraState.Run open; // the start whose camera is open now
        int held, mostHeld, opens, saidOn;
        long now = 100_000;

        void setCam(boolean on) { // any thread: the wish, and a sync posted
            synchronized (st) {
                if (on == st.on()) return;
                st.switched(on);
            }
            q.add(this::sync);
        }

        void sync() {
            if (st.onAgain()) saidOn++;
            int step = st.next();
            if (step == CameraState.OPEN && st.gate(now, false) != CameraState.WAIT) {
                CameraState.Run r = st.begin(now);
                opens++;
                st.asked(r);
                asked.add(r);
                held++;
                mostHeld = Math.max(mostHeld, held);
            } else if (step == CameraState.CLOSE) {
                if (open != null) { open = null; held--; }
                st.close();
            }
        }

        void opened(CameraState.Run r) {
            if (!st.answered(r)) { held--; sync(); return; } // switched off while it opened: closed, and as asked now
            open = r;
            st.opened(r);
            st.configured(r, now);
        }

        /** The open camera's encoder put out a picture. */
        void picture() {
            if (open != null && st.pictured(open, now) == CameraState.FIRST) saidOn++;
        }

        void answer() { CameraState.Run r = asked.poll(); if (r != null) q.add(() -> opened(r)); }
        void runOne() { Runnable r = q.poll(); if (r != null) r.run(); }
        void runAll() { do { answer(); while (!q.isEmpty()) runOne(); } while (!asked.isEmpty()); }
    }

    public static void testOnOffOnBeforeTheCameraThreadRuns() {
        Cam m = new Cam();
        m.setCam(true);
        m.setCam(false);
        m.setCam(true);
        m.runAll();
        T.yes(m.open != null && m.st.current(m.open), "on, as last asked");
        T.eq(1, m.opens, "opened once");
        T.eq(1, m.held, "one camera");
    }

    public static void testSwitchedOffWhileAndroidOpensIt() {
        Cam m = new Cam();
        m.setCam(true);
        m.runOne(); // the open is asked for
        m.setCam(false);
        m.runOne(); // off: the start is over, its camera still opening
        T.eq(CameraState.CLOSING, m.st.phase(), "an older start's open is still with Android");
        m.setCam(true);
        m.runOne(); // on again: waits for the old one
        T.eq(1, m.mostHeld, "no second open while the first is under way");
        T.eq(1, m.opens, "not yet");
        m.runAll();
        T.yes(m.open != null, "on in the end, with a camera of the newest start");
        T.eq(1, m.held, "the older camera was closed as it opened");
        T.eq(2, m.opens, "opened again for the newest wish");
    }

    public static void testOffAndOnAgainBeforeTheCameraThreadSawTheOff() {
        Cam m = new Cam();
        m.setCam(true);
        m.runOne();
        m.setCam(false);
        m.setCam(true);
        m.runAll();
        T.eq(1, m.opens, "the camera thread only sees the latest wish: the camera opening stays");
        T.yes(m.open != null, "on");
    }

    public static void testPauseAndResumeQuickly() {
        Cam m = new Cam();
        m.setCam(true);
        m.runAll();
        m.setCam(false); // pause
        m.setCam(true);  // resume
        m.runAll();
        T.yes(m.open != null, "still on");
        T.eq(1, m.held, "one camera");
    }

    public static void testAnyMixEndsAsLastAskedWithOneCamera() {
        Random r = new Random(7);
        for (int round = 0; round < 500; round++) {
            Cam m = new Cam();
            for (int i = 0; i < 30; i++) {
                int x = r.nextInt(4);
                if (x == 0) m.setCam(r.nextBoolean());
                else if (x == 1) m.runOne();
                else if (x == 2) m.answer();
                else m.picture();
                T.yes(m.held <= 1, "round " + round + ": never two cameras at once");
            }
            m.runAll();
            m.picture();
            T.eq(m.st.on(), m.open != null, "round " + round + ": the camera as last asked");
            T.eq(m.st.on() ? 1 : 0, m.held, "round " + round + ": nothing left open");
            T.eq(m.st.on() ? CameraState.LIVE : CameraState.IDLE, m.st.phase(), "round " + round + ": its phase says so");
        }
    }

    /**
     * 0.27.20 review: the camera off and on again before its thread reacted. The running start went on sending, but the
     * switch-off had told the others "camera off" and hidden "You", and only a start's first picture says "on": the
     * room kept "off" while pictures went out. The camera thread now says "on" again for it.
     */
    public static void testOffAndOnWhileItSendsSaysOnAgain() {
        T.yes(CameraState.sayOnAgain(true, true, true, 3, 5), "off (wish 4) and on (wish 5) while its pictures came: on again");
        T.no(CameraState.sayOnAgain(true, true, true, 5, 5), "said for this wish already: once");
        T.no(CameraState.sayOnAgain(true, true, false, 3, 5), "no picture yet: its first picture says it");
        T.no(CameraState.sayOnAgain(false, true, true, 3, 4), "off: it closes, nothing to say");
        T.no(CameraState.sayOnAgain(true, false, false, 3, 5), "not running: it opens, its first picture says it");

        Cam m = new Cam();
        m.setCam(true);
        m.runAll();
        m.picture();
        T.eq(1, m.saidOn, "its first picture says on");
        m.setCam(false);
        m.setCam(true);
        m.runAll();
        T.eq(2, m.saidOn, "off and on before its thread saw the off: on said again");
        m.setCam(false);
        m.setCam(true);
        m.runAll();
        T.eq(3, m.saidOn, "each time");
    }

    /**
     * 2026-12-08 review (C1): a start's first picture that came just as the camera was switched off was used up
     * without saying "on"; switched on again before its thread closed it, nothing ever said it: the others saw no
     * camera and "You" stayed away while pictures went out.
     */
    public static void testAFirstPictureWhileSwitchedOffIsSaidOnceOnAgain() {
        Cam m = new Cam();
        m.setCam(true);
        m.runAll();
        m.setCam(false); // its thread hasn't seen this yet
        T.eq(CameraState.FIRST_UNSAID, m.st.pictured(m.open, m.now), "its first picture, while switched off: not said");
        m.setCam(true);
        m.runAll();
        T.eq(1, m.saidOn, "on again: said now");
        T.eq(CameraState.LIVE, m.st.phase(), "and it is live");
        T.yes(m.st.ran(), "it counts as having run");
    }
}
