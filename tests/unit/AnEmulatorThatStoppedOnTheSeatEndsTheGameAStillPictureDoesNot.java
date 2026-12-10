package com.yosemite.arcade;

/**
 * EmulatorStop: the seat's emulator died (Dolphin aborting, 2026-12-09): after the desktop's first frame nothing came,
 * no frame and no sound, for 115 s while the connection stayed up, and the app said nothing. A still picture of a
 * running game (a pause, a menu, a loading screen) keeps sending copies: frames in, new 0. Ticks are one a second.
 */
public final class AnEmulatorThatStoppedOnTheSeatEndsTheGameAStillPictureDoesNot {

    /** A connection and its counters, ticked once a second. */
    private static final class Seat {
        final EmulatorStop stop = new EmulatorStop();
        long now = 1_000_000, frames, fresh, sound;
        boolean watching = true;
        String emulator = "dolphin";

        Seat() { stop.connected(now); }

        /** One second: frames arriving (copies included), of them new, and sound packets. True: it stopped. */
        boolean second(int in, int fresh, int sound) {
            now += 1000;
            frames += in;
            this.fresh += fresh;
            this.sound += sound;
            return stop.tick(now, frames, this.fresh, this.sound, watching, emulator);
        }

        /** n seconds alike; the second (1-based) it said stopped, or 0. */
        int seconds(int n, int in, int fresh, int sound) {
            for (int i = 1; i <= n; i++) if (second(in, fresh, sound)) return i;
            return 0;
        }
    }

    public static void testTheCrashOfTonightIsCalledAMinuteAfterTheFirstPicture() {
        Seat s = new Seat();
        T.no(s.second(1, 0, 0), "the desktop's first frame");
        T.eq(60, s.seconds(120, 0, 0, 0), "nothing at all since: stopped at 60 s (the game never showed)");
    }

    public static void testAGameThatRanThenStoppedIsCalledAfterTwentySeconds() {
        Seat s = new Seat();
        T.eq(0, s.seconds(30, 60, 60, 100), "playing: picture and sound");
        T.eq(20, s.seconds(60, 0, 0, 0), "then nothing at all: stopped after 20 s");
        T.yes(s.stop.moved(), "it had shown");
    }

    public static void testItIsSaidOnce() {
        Seat s = new Seat();
        s.seconds(10, 60, 60, 100);
        T.eq(20, s.seconds(25, 0, 0, 0), "stopped");
        T.eq(0, s.seconds(60, 0, 0, 0), "not said again");
    }

    public static void testAPausedGameSendingCopiesNeverStops() {
        Seat s = new Seat();
        s.seconds(10, 60, 60, 100);
        T.eq(0, s.seconds(600, 60, 0, 0), "ten minutes of a still, silent picture: frames in 60, new 0");
    }

    public static void testAStillTitleScreenAtTheStartNeverStops() {
        Seat s = new Seat();
        T.eq(0, s.seconds(300, 60, 0, 0), "a quiet title screen from the start: copies keep coming");
    }

    public static void testSoundAloneKeepsItRunning() {
        Seat s = new Seat();
        s.seconds(10, 60, 60, 100);
        T.eq(0, s.seconds(120, 0, 0, 50), "no frames but sound: the game runs (its picture is someone else's problem)");
    }

    public static void testOneFrameOrOneSoundPacketStartsTheWaitAgain() {
        Seat s = new Seat();
        s.seconds(10, 60, 60, 100);
        T.eq(0, s.seconds(19, 0, 0, 0), "19 s of nothing");
        T.no(s.second(1, 0, 0), "a frame came");
        T.eq(0, s.seconds(19, 0, 0, 0), "19 s again");
        T.no(s.second(0, 0, 1), "a sound packet came");
        T.eq(20, s.seconds(30, 0, 0, 0), "then 20 s of nothing");
    }

    public static void testScummVmDrawsOnlyOnChangeSoItsStillSceneIsNotAStop() {
        Seat s = new Seat();
        s.emulator = "scummvm";
        s.seconds(10, 60, 60, 100);
        T.eq(0, s.seconds(600, 0, 0, 0), "a still, silent scene sends nothing at all");
        T.no(EmulatorStop.drawsEveryFrame("scummvm"), "ScummVM");
        T.yes(EmulatorStop.drawsEveryFrame("retroarch") && EmulatorStop.drawsEveryFrame(""), "everything else (and not known)");
    }

    public static void testNotWatchingNeverCountsAndStartsTheWaitAgain() {
        Seat s = new Seat();
        s.seconds(10, 60, 60, 100);
        s.watching = false; // away, a guest, ending, a problem page
        T.eq(0, s.seconds(120, 0, 0, 0), "not watching: never");
        s.watching = true;
        T.eq(20, s.seconds(30, 0, 0, 0), "back: counted from now");
    }

    public static void testADroppedConnectionIsTheReconnectPathsNotAStop() {
        Seat s = new Seat();
        s.seconds(10, 60, 60, 100);
        s.stop.dropped();
        T.eq(0, s.seconds(120, 0, 0, 0), "between connections: never");
        s.stop.connected(s.now);
        s.frames = s.fresh = s.sound = 0; // a new connection's counters
        T.no(s.second(1, 1, 0), "the new connection's first frame");
        T.eq(20, s.seconds(30, 0, 0, 0), "then nothing: the game had shown, 20 s");
    }

    public static void testTheDesktopsCopiesAreNotTheGameMoving() {
        Seat s = new Seat();
        s.seconds(3, 10, 0, 0); // the desktop: a few copies, never new
        T.no(s.stop.moved(), "copies only");
        s.second(30, 19, 0);
        T.no(s.stop.moved(), "under 20 new frames in a second");
        s.second(60, 20, 0);
        T.yes(s.stop.moved(), "20 new frames in a second: the game's picture moves");
    }

    public static void testTheEndIsOneOfGameEndsWaysAndComesOnce() {
        GameEnd e = new GameEnd();
        T.yes(e.stopped(false), "the emulator stopped: end now");
        T.yes(e.over(), "over: no reconnects, no Connection lost");
        T.no(e.stopped(false), "once");
        T.no(e.ownOver(false), "a heartbeat's 404 after it: nothing more");
        GameEnd f = new GameEnd();
        T.no(f.stopped(true), "this screen is ending it already: nothing");
        GameEnd g = new GameEnd();
        T.yes(g.ownOver(false), "RomM said it is over first");
        T.no(g.stopped(false), "then the picture: nothing more");
    }
}
