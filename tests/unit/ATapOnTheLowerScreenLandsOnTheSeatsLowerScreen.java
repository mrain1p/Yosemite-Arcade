package com.yosemite.arcade;

/**
 * Phone mode, DS / 3DS by finger: a finger on the lower screen of the picture goes to the seat as an absolute mouse
 * point on the same spot of the seat's display (StreamTouchPad.touchScreen, gameIn, desk). The seats draw the DS as
 * 256x384 (both screens, no gap) and the 3DS as a 400x240 top screen over a centred 320x240 lower one, each as large
 * as fits in the middle of a 16:9 display.
 */
public class ATapOnTheLowerScreenLandsOnTheSeatsLowerScreen {
    private static final float WIDE = 16 / 9f;

    private static int[] tap(String slug, float u, float v, int dw, int dh) {
        float game = StreamTouchPad.shape(slug, false)[0];
        return StreamTouchPad.desk(u, v, StreamTouchPad.gameIn(game, WIDE), StreamTouchPad.touchScreen(slug), dw, dh);
    }

    public static void testTheMiddleOfADsLowerScreen() {
        T.eq(new int[]{960, 810}, tap("nds", .5f, .5f, 1920, 1080), "1080p: the DS drawn 720 wide in the middle, its lower half");
        T.eq(new int[]{640, 540}, tap("nds", .5f, .5f, 1280, 720), "720p: the same spot");
    }

    public static void testTheCornersOfADsLowerScreen() {
        T.eq(new int[]{600, 540}, tap("nds", 0f, 0f, 1920, 1080), "top left: where the top screen ends");
        T.eq(new int[]{1320, 1079}, tap("nds", 1f, 1f, 1920, 1080), "bottom right: kept on the display");
        T.eq(new int[]{1320, 1079}, tap("nds", 1.4f, 2f, 1920, 1080), "a finger slid off the zone stays on the lower screen");
        T.eq(new int[]{600, 540}, tap("nintendo-dsi", -.3f, -1f, 1920, 1080), "and the DSi is laid out as the DS");
    }

    public static void testA3dsLowerScreenIsTheCentredPart() {
        T.eq(new int[]{960, 810}, tap("3ds", .5f, .5f, 1920, 1080), "1080p: the middle");
        T.eq(new int[]{600, 540}, tap("3ds", 0f, 0f, 1920, 1080), "its left edge: 90 of the game's 900 px in");
        T.eq(new int[]{1320, 1079}, tap("new-nintendo-3ds", 1f, 1f, 1920, 1080), "its right edge: 90 px short of the game's");
        T.eq(new int[]{640, 540}, tap("3ds", .5f, .5f, 1280, 720), "720p: the middle");
    }

    public static void testOnlyTheTwoTouchScreenConsolesHaveOne() {
        T.yes(StreamTouchPad.touchScreen("nds") != null, "DS");
        T.yes(StreamTouchPad.touchScreen("3ds") != null, "3DS");
        T.eq(null, StreamTouchPad.touchScreen("nes"), "NES has none");
        T.eq(null, StreamTouchPad.touchScreen("wiiu"), "Wii U's GamePad screen is the seat's own layout, not this");
        T.eq(null, StreamTouchPad.touchScreen(null), "no console");
    }

    public static void testTheGameSitsInTheMiddleOfThePicture() {
        float[] g = StreamTouchPad.gameIn(4 / 3f, WIDE);
        T.eq(.125f, g[0], "a 4:3 game: an eighth of the width each side");
        T.eq(0f, g[1], "full height");
        float[] w = StreamTouchPad.gameIn(21 / 9f, WIDE);
        T.eq(0f, w[0], "a game wider than the picture: full width");
        T.yes(w[1] > 0f && Math.abs(w[1] + w[3] - 1f) < 1e-6, "and bars above and below, the same");
    }
}
