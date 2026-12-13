package com.yosemite.arcade;

/**
 * VideoPipe: the stream is always 60 frames a second; a 30 fps game shows as every second frame being a copy.
 * The player tells that from the frame sizes alone, two ways, and only after two seconds agree.
 * Incident (0.9.5, 2026-11-30): this server's encoder is constant-bitrate, so a copy is NOT tiny (Mario 64's demo:
 * about 18 KB copy / 30 KB new, alternating). The first detector (tiny copies) read every 30 fps game as 60.
 */
public final class ThirtyFpsGamesAreToldFromSixty {

    /** A paced player (Smooth, the player's choice) with no screen behind it. */
    private static VideoPipe pipe() {
        VideoPipe p = new VideoPipe(new VideoPipe.Listener() {
            @Override public void needKeyframe(String why) { }
            @Override public void lostFrame(int id) { }
            @Override public void onFirstFrame(int width, int height) { }
            @Override public void decodePace(int fps, String why) { }
        }, true, 0, 0);
        android.os.Handler.forget(); // its start on the screen's refresh clock: there is no screen here
        return p;
    }

    /** One stream frame of this many bytes (an H.264 frame header; there is no screen, so nothing is decoded). */
    private static void frame(VideoPipe p, int bytes) {
        byte[] d = new byte[12];
        d[0] = 0x04;
        d[1] = 0x10;
        p.onFrame(d, bytes);
    }

    /** `seconds` of a 60 fps stream whose frames alternate between two sizes (with a little wobble). */
    private static void play(VideoPipe p, int seconds, int even, int odd) {
        for (int i = 0; i < seconds * 60; i++) {
            int base = i % 2 == 0 ? even : odd;
            frame(p, base + (i * 37 % 11) * base / 400); // up to 2.5% bigger
        }
    }

    public static void testASixtyFpsGameIsNotCalledThirty() {
        VideoPipe p = pipe();
        play(p, 5, 30_000, 30_000);
        T.no(p.game30(), "every frame is a new picture");
        T.eq(300L, p.framesNew(), "new pictures counted");
    }

    /** An encoder that spends nothing on a copy: big, tiny, big, tiny. */
    public static void testTinyCopiesMeanThirty() {
        VideoPipe p = pipe();
        play(p, 1, 30_000, 400);
        T.no(p.game30(), "one second isn't enough to say");
        play(p, 1, 30_000, 400);
        T.yes(p.game30(), "two seconds of 30 new pictures each");
        T.eq(60L, p.framesNew(), "the copies aren't counted as pictures");
        T.yes(p.evenCadence(), "and can be left out, so each picture stays two refreshes");
    }

    /** The Mario 64 case: copies are 18 KB, new pictures 30 KB. Only the small/big rhythm gives it away. */
    public static void testASteadySmallBigRhythmMeansThirtyOnAConstantBitrateEncoder() {
        VideoPipe p = pipe();
        play(p, 1, 30_000, 18_000);
        T.no(p.game30(), "one second isn't enough to say");
        play(p, 1, 30_000, 18_000);
        T.yes(p.game30(), "two seconds of the rhythm");
        T.eq(120L, p.framesNew(), "such copies sharpen the picture, so they are shown like any frame");
        T.no(p.evenCadence(), "and nothing is left out to even the pace");
    }

    /** A still screen (pause, a menu: every frame a few hundred bytes) says nothing about the game's rate. */
    public static void testAStillScreenChangesNothing() {
        VideoPipe fresh = pipe();
        play(fresh, 5, 480, 480);
        T.no(fresh.game30(), "nothing known yet stays 60");

        VideoPipe p = pipe();
        play(p, 3, 30_000, 18_000);
        T.yes(p.game30(), "a 30 fps game");
        play(p, 5, 480, 480);
        T.yes(p.game30(), "is still one after its pause screen");
    }

    public static void testAGameThatGoesToSixtyIsSeenAgain() {
        VideoPipe p = pipe();
        play(p, 3, 30_000, 400);
        T.yes(p.game30(), "30 with tiny copies");
        play(p, 3, 30_000, 30_000);
        T.no(p.game30(), "then 60");

        VideoPipe q = pipe();
        play(q, 3, 30_000, 18_000);
        T.yes(q.game30(), "30 by the rhythm");
        play(q, 3, 30_000, 30_000);
        T.no(q.game30(), "then 60");
    }

    /** FrameRate on its own, without a pipe: the network thread's count is plain Java. */
    public static void testTheCountWorksWithoutAPipe() {
        FrameRate r = new FrameRate();
        for (int i = 0; i < 120; i++) T.eq(i % 2 == 1, r.count(i % 2 == 0 ? 30_000 : 400), "frame " + i + ": a tiny copy or a picture");
        T.yes(r.game30(), "two seconds of 30 new pictures each");
        T.yes(r.copiesTiny30(), "with tiny copies");
        T.eq(60L, r.framesNew, "pictures counted");
    }

    /** Streamed at 30 for us (GamePace: FrameRate held), every frame is a new picture: that is not a 60 fps game. */
    public static void testWhileTheSeatStreams30TheGameStays30() {
        FrameRate r = new FrameRate();
        for (int i = 0; i < 180; i++) r.count(i % 2 == 0 ? 30_000 : 18_000);
        T.yes(r.game30(), "a 30 fps game (the rhythm)");
        long costly = r.costly30Windows;
        r.held = true;
        for (int i = 0; i < 300; i++) r.count(30_000 + (i * 37 % 11) * 75);
        T.yes(r.game30(), "still one while every frame is new at 30");
        T.eq(costly, r.costly30Windows, "those windows aren't costly-copy 30");
        r.held = false;
        for (int i = 0; i < 180; i++) r.count(30_000 + (i * 37 % 11) * 75);
        T.no(r.game30(), "the same frames at the stream's 60: a 60 fps game");
    }

    /** Each window of 60 frames is counted by kind (GamePace reads the counts), held or not. */
    public static void testEachSecondIsCountedByKind() {
        FrameRate r = new FrameRate();
        for (int i = 0; i < 60; i++) r.count(i % 2 == 0 ? 30_000 : 18_000);
        T.eq(1L, r.costly30Windows, "30 KB / 18 KB in turn, every frame new: a 30 fps game whose copies cost bits");
        for (int i = 0; i < 60; i++) r.count(30_000 + (i * 37 % 11) * 75);
        T.eq(1L, r.sixtyWindows, "every frame new, no rhythm: 60");
        for (int i = 0; i < 60; i++) r.count(i % 2 == 0 ? 30_000 : 400);
        T.eq(1L, r.tiny30Windows, "big, tiny: 30 with tiny copies");
        for (int i = 0; i < 60; i++) r.count(480);
        T.eq(1L, r.stillWindows, "all tiny: a still screen");
        T.eq(0L, r.twiceAt30, "nothing caught twice while not held");
        r.held = true;
        r.count(30_000);
        r.count(12_000);
        r.count(30_000);
        T.eq(1L, r.twiceAt30, "held: a small frame between two big ones is one game frame caught twice");
    }

    /** Sizes that jump around without a steady rhythm (a busy 60 fps game) are not 30. */
    public static void testUnevenSizesWithoutARhythmAreNotThirty() {
        VideoPipe p = pipe();
        int[] sizes = {30_000, 29_000, 21_000, 22_000, 34_000, 35_000, 26_000, 25_000, 24_000, 31_000};
        for (int i = 0; i < 300; i++) frame(p, sizes[i % sizes.length]);
        T.no(p.game30(), "ups and downs, but not every other frame");
    }
}
