package com.yosemite.arcade;

/**
 * RoomMedia.cornerScale: the camera tiles in the top-right corner ("You" and up to four friends) always end above the
 * bottom of the screen. A TV keeps them at full size; a phone held sideways (under 900 design px high) shrinks the
 * column instead of cutting off the last friend's tile.
 */
public final class EveryCameraTileShowsOnASidewaysPhone {

    private static float bottom(int n, float k, float s) { return 28 * k + s * (n * 192 * k + (n - 1) * 14 * k); }

    public static void testATvShowsFiveTilesAtFullSize() {
        T.eq(1f, RoomMedia.cornerScale(5, 1f, 1080), "1080p: You and four friends");
        T.eq(1f, RoomMedia.cornerScale(5, 2f, 2160), "a 4K TV is the same in design px");
        T.eq(1f, RoomMedia.cornerScale(5, 2 / 3f, 720), "a TV drawing at 720p");
    }

    public static void testASidewaysPhoneShrinksFiveTilesToFit() {
        float k = 2400 / 1920f; // a 20:9 phone held sideways: 1080 px high, 864 design px
        float s = RoomMedia.cornerScale(5, k, 1080);
        T.yes(s < 1f, "five tiles don't fit at full size");
        T.yes(bottom(5, k, s) <= 1080 + 0.5f, "the fifth tile ends on the screen");
        T.yes(s > 0.75f, "and no smaller than it needs");
    }

    public static void testFourTilesStillFitThereAtFullSize() {
        T.eq(1f, RoomMedia.cornerScale(4, 2400 / 1920f, 1080), "four friends without You, as before");
    }

    public static void testNoTilesIsNoScale() {
        T.eq(1f, RoomMedia.cornerScale(0, 1f, 500), "nothing to fit");
    }
}
