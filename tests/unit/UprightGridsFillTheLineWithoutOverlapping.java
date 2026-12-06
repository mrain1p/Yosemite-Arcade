package com.yosemite.arcade;

/**
 * Phone mode, upright library screens: every grid and line of tiles is counted by one rule (Device.grid) from a few
 * tile families (Device.COVER, WIDE_COVER, CARD, WIDE_CARD), so the count no longer falls wherever a TV tile's width
 * happens to divide the phone's. Seen on a 360 dp phone (0.27.17, 2026-12): the Consoles tab showed one huge banner
 * a line, the games grids two covers with a wide gap between them, and wide boxes and collection banners would overlap.
 * Rooms here are design px: a 360 dp phone is 720 wide, a 411 dp one 822 (the emulator); a games grid has the letter
 * slider's 100 and the ring's room off its width (573 / 675), a line of cards the two 40 edges (640 / 742).
 */
public class UprightGridsFillTheLineWithoutOverlapping {

    public static void testThreeCoversALineOnEveryPhone() {
        T.eq(3, Device.grid(573, Device.COVER, 1f)[0], "360 dp: three, not two with a gap");
        T.eq(3, Device.grid(675, Device.COVER, 1f)[0], "411 dp: three");
        T.eq(3, Device.grid(640, Device.COVER, 1f)[0], "search results, 360 dp");
        T.eq(175, Device.grid(573, Device.COVER, 1f)[1], "each about the TV's 194");
    }

    public static void testTwoCardsALineOnEveryPhone() {
        T.eq(2, Device.grid(640, Device.CARD, 1f)[0], "consoles, 360 dp");
        T.eq(2, Device.grid(742, Device.CARD, 1f)[0], "consoles, 411 dp");
        T.eq(2, Device.grid(573, Device.CARD, 1f)[0], "collection banners beside the slider, 360 dp: still two");
        T.eq(1, Device.grid(742, Device.WIDE_CARD, 1f)[0], "a card laid out sideways: one a line");
    }

    public static void testWideBoxesGoTwoALine() {
        T.eq(Device.WIDE_COVER, Device.coverFamily(1.37f), "N64, SNES");
        T.eq(Device.COVER, Device.coverFamily(1.1f), "DS: three");
        T.eq(Device.COVER, Device.coverFamily(5f / 7f), "an upright box: three");
        T.eq(2, Device.grid(573, Device.coverFamily(1.37f), 1f)[0], "N64 on a 360 dp phone");
    }

    public static void testAWiderScreenTakesMore() {
        T.eq(6, Device.grid(1230, Device.COVER, 1f)[0], "about an open Fold's width: six covers");
        T.eq(4, Device.grid(1230, Device.CARD, 1f)[0], "and four cards");
    }

    public static void testTilesFillTheLineAndNeverOverlap() {
        int[][] families = {Device.COVER, Device.WIDE_COVER, Device.CARD, Device.WIDE_CARD};
        for (int[] f : families) {
            for (int room = 200; room <= 2000; room += 7) {
                int[] g = Device.grid(room, f, 1f);
                int used = g[0] * g[1] + (g[0] - 1) * f[1];
                T.yes(used <= room, "family " + f[0] + " in " + room + ": " + used + " used");
                T.yes(room - used < g[0], "family " + f[0] + " in " + room + ": the line is filled (" + (room - used) + " left)");
                T.yes(g[0] >= f[2], "family " + f[0] + " in " + room + ": at least " + f[2]);
                if (g[0] > f[2]) T.yes(g[1] >= f[0], "family " + f[0] + " in " + room + ": no tile under its narrowest unless the fewest force it");
            }
        }
    }

    public static void testDesignPxScaleToRealPx() {
        int[] dp = Device.grid(573, Device.COVER, 1f), px = Device.grid(Math.round(573 * 1.5f), Device.COVER, 1.5f);
        T.eq(dp[0], px[0], "the same count in real px on a 1.5 px-per-design-px screen");
    }
}
