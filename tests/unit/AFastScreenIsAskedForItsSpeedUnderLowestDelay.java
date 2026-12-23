package com.yosemite.arcade;

/**
 * ScreenRate: the game's picture asked every screen for 60 Hz. On a 120 Hz phone that cost about 15 ms of press to
 * picture (Galaxy Z Fold, 2026-12-23: 104 ms at 60 Hz, 87 at 120). Under Lowest delay a phone or tablet is now asked
 * for its fastest whole multiple of 60; Smooth, TVs and screens with no such rate keep 60.
 */
public final class AFastScreenIsAskedForItsSpeedUnderLowestDelay {

    private static void same(float want, float got) {
        if (want != got) throw new AssertionError("asked " + got + " Hz, expected " + want);
    }

    public static void testA120HzPhoneIsAskedFor120() {
        same(120f, ScreenRate.ask(true, false, new float[] { 120.00002f, 80.000015f, 60.00001f, 48f, 30f, 24f }));
    }

    public static void testTheFastestWholeMultipleWins() {
        same(240f, ScreenRate.ask(true, false, new float[] { 60f, 120f, 144f, 240f }));
    }

    public static void testA90Or144HzScreenStaysAt60() {
        same(60f, ScreenRate.ask(true, false, new float[] { 60f, 90f }));
        same(60f, ScreenRate.ask(true, false, new float[] { 60f, 144f }));
    }

    public static void testSmoothKeeps60() {
        same(60f, ScreenRate.ask(false, false, new float[] { 60f, 120f }));
    }

    public static void testATvKeeps60() {
        same(60f, ScreenRate.ask(true, true, new float[] { 59.94f, 60f, 119.88f, 120f }));
    }

    public static void testAScreenThatSaysNothingGets60() {
        same(60f, ScreenRate.ask(true, false, null));
        same(60f, ScreenRate.ask(true, false, new float[0]));
    }

    public static void testA59_94FamilyScreenIsNotMistakenFor120() {
        same(120f, ScreenRate.ask(true, false, new float[] { 59.94f, 119.88f, 120f }));
    }
}
