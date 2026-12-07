package com.yosemite.arcade;

import java.util.ArrayDeque;
import java.util.Random;

/**
 * CameraSteps: the camera switch returns at once and LocalMedia's camera thread opens or closes the camera to match
 * the latest wish. However quickly it is switched (on, off, on; pause and resume), it ends as last asked, and never
 * has two cameras open or opening at once.
 */
public final class TheCameraFollowsTheLatestSwitchOffTheMainThread {

    /**
     * The camera thread as a queue of what was posted to it; Android's answer to an open is posted to it whenever
     * Android gets to it (answer()).
     */
    private static final class Model {
        final ArrayDeque<Runnable> q = new ArrayDeque<>();
        Runnable asked; // Android's answer, not posted yet
        boolean camOn, running, opening, devOpen;
        int gen, openingGen, held, mostHeld, opens;

        void setCam(boolean on) { // the main thread: the wish, and a sync posted
            if (on == camOn) return;
            camOn = on;
            q.add(this::sync);
        }

        void sync() {
            int step = CameraSteps.next(camOn, running, opening);
            if (step == CameraSteps.OPEN) {
                running = true;
                opening = true;
                openingGen = ++gen;
                opens++;
                held++;
                mostHeld = Math.max(mostHeld, held);
                asked = this::opened; // Android answers later
            } else if (step == CameraSteps.CLOSE) {
                running = false;
                gen++;
                if (devOpen) { devOpen = false; held--; }
            }
        }

        void opened() {
            opening = false;
            if (openingGen != gen) { held--; sync(); return; } // switched off while it opened: closed, and as asked now
            devOpen = true;
        }

        void answer() { if (asked != null) { q.add(asked); asked = null; } }
        void runOne() { Runnable r = q.poll(); if (r != null) r.run(); }
        void runAll() { do { answer(); while (!q.isEmpty()) runOne(); } while (asked != null); }
    }

    public static void testOnOffOnBeforeTheCameraThreadRuns() {
        Model m = new Model();
        m.setCam(true);
        m.setCam(false);
        m.setCam(true);
        m.runAll();
        T.yes(m.devOpen && m.running, "on, as last asked");
        T.eq(1, m.opens, "opened once");
        T.eq(1, m.held, "one camera");
    }

    public static void testSwitchedOffWhileAndroidOpensIt() {
        Model m = new Model();
        m.setCam(true);
        m.runOne(); // the open is asked for
        m.setCam(false);
        m.runOne(); // off: the start is over, its camera still opening
        m.setCam(true);
        m.runOne(); // on again: waits for the old one
        T.eq(1, m.mostHeld, "no second open while the first is under way");
        T.eq(1, m.opens, "not yet");
        m.runAll();
        T.yes(m.devOpen, "on in the end, with a camera of the newest start");
        T.eq(1, m.held, "the older camera was closed as it opened");
        T.eq(2, m.opens, "opened again for the newest wish");
    }

    public static void testOffAndOnAgainBeforeTheCameraThreadSawTheOff() {
        Model m = new Model();
        m.setCam(true);
        m.runOne();
        m.setCam(false);
        m.setCam(true);
        m.runAll();
        T.eq(1, m.opens, "the camera thread only sees the latest wish: the camera opening stays");
        T.yes(m.devOpen, "on");
    }

    public static void testPauseAndResumeQuickly() {
        Model m = new Model();
        m.setCam(true);
        m.runAll();
        m.setCam(false); // pause
        m.setCam(true);  // resume
        m.runAll();
        T.yes(m.devOpen, "still on");
        T.eq(1, m.held, "one camera");
    }

    public static void testAnyMixEndsAsLastAskedWithOneCamera() {
        Random r = new Random(7);
        for (int round = 0; round < 500; round++) {
            Model m = new Model();
            for (int i = 0; i < 30; i++) {
                int x = r.nextInt(3);
                if (x == 0) m.setCam(r.nextBoolean());
                else if (x == 1) m.runOne();
                else m.answer();
                T.yes(m.held <= 1, "round " + round + ": never two cameras at once");
            }
            m.runAll();
            T.eq(m.camOn, m.devOpen, "round " + round + ": the camera as last asked");
            T.eq(m.camOn ? 1 : 0, m.held, "round " + round + ": nothing left open");
        }
    }

    /**
     * 0.27.20 review: the camera off and on again before its thread reacted. The running start went on sending, but the
     * switch-off had told the others "camera off" and hidden "You", and only a start's first picture says "on": the
     * room kept "off" while pictures went out. The camera thread now says "on" again for it.
     */
    public static void testOffAndOnWhileItSendsSaysOnAgain() {
        T.yes(CameraSteps.sayOnAgain(true, true, true, 3, 5), "off (wish 4) and on (wish 5) while its pictures came: on again");
        T.no(CameraSteps.sayOnAgain(true, true, true, 5, 5), "said for this wish already: once");
        T.no(CameraSteps.sayOnAgain(true, true, false, 3, 5), "no picture yet: its first picture says it");
        T.no(CameraSteps.sayOnAgain(false, true, true, 3, 4), "off: it closes, nothing to say");
        T.no(CameraSteps.sayOnAgain(true, false, false, 3, 5), "not running: it opens, its first picture says it");
    }
}
