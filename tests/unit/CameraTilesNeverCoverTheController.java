package com.yosemite.arcade;

/**
 * CameraPlace.clearOf: others' camera tiles never lie over the controller on the screen. A phone held sideways has
 * its face over the whole screen, a PSP's R shoulder in the cameras' corner; the page says where a finger works the
 * face (TouchFace.keep) and the tiles go to the top-most clear spot, smaller, or (short of room) fewer.
 */
public final class CameraTilesNeverCoverTheController {

    /** A 20:9 phone held sideways (2400 x 1080 px) and its design px. */
    private static final int W = 2400, H = 1080;
    private static final float K = W / 1920f;

    /** The PSP's sideways face on that phone, as the page says it (px): the bar, L, R, the four buttons, the D-pad. */
    private static final float[][] PSP = {
            {0, 0, 900, 120},          // the bar
            {77, 127, 586, 260},       // L
            {1814, 127, 2323, 260},    // R, in the cameras' corner
            {1844, 324, 2038, 517}, {1994, 473, 2188, 667}, {1844, 623, 2038, 816}, {1695, 473, 1889, 667},
            {200, 380, 700, 880},      // the D-pad and the stick
            {960, 800, 1440, 900}};    // Select, Start, Home

    private static boolean over(CameraPlace.Plan p, float[][] keep) {
        for (int i = 0; i < p.s.length; i++) {
            float x = p.x[i], y = p.y[i], r = x + p.s[i] * CameraPlace.TILE_W * K, b = y + p.s[i] * CameraPlace.TILE_H * K;
            for (float[] k : keep) if (x < k[2] && r > k[0] && y < k[3] && b > k[1]) return true;
        }
        return false;
    }

    private static void onScreen(CameraPlace.Plan p) {
        for (int i = 0; i < p.s.length; i++) {
            T.yes(p.x[i] >= 0 && p.y[i] >= 0, "tile " + i + " starts on the screen");
            T.yes(p.x[i] + p.s[i] * CameraPlace.TILE_W * K <= W && p.y[i] + p.s[i] * CameraPlace.TILE_H * K <= H, "tile " + i + " ends on it");
        }
    }

    public static void testWithoutTheRuleTheCornerCoversR() {
        float[] game = StreamTouchPad.middle(W, H, 16f / 9);
        T.yes(over(CameraPlace.side(W, H, game, K, 1, true, true), PSP), "the case this defends: the corner column lies over R");
    }

    public static void testAPspFaceKeepsItsShoulderAndButtons() {
        float[] game = StreamTouchPad.middle(W, H, 16f / 9);
        for (int friends = 1; friends <= 3; friends++) {
            for (boolean self : new boolean[]{false, true}) {
                CameraPlace.Plan p = CameraPlace.side(W, H, game, K, friends, self, true, PSP);
                T.no(over(p, PSP), friends + " friends" + (self ? " and You" : "") + ": no tile over the controller");
                onScreen(p);
                T.eq(game, p.picture, "the picture stays where it was");
                T.yes(p.s.length >= 1, friends + " friends: at least one tile has room");
            }
        }
    }

    public static void testTheyGoTopMostThenRightMost() {
        float[] game = StreamTouchPad.middle(W, H, 16f / 9);
        CameraPlace.Plan p = CameraPlace.side(W, H, game, K, 1, false, true, PSP);
        T.eq(1, p.s.length, "the one friend");
        T.yes(p.y[0] <= CameraPlace.TOP * K + 0.5f, "at the top, beside R rather than under it");
        T.yes(p.x[0] + p.s[0] * CameraPlace.TILE_W * K <= 1814 && p.x[0] + p.s[0] * CameraPlace.TILE_W * K > 1700, "just left of R");
        T.eq(CameraPlace.CORNER, p.where, "over the picture: see-through, at the camera opacity");
    }

    public static void testAClearPlanStaysAsItWas() {
        float[] game = StreamTouchPad.middle(W, H, 16f / 9);
        CameraPlace.Plan plain = CameraPlace.side(W, H, game, K, 1, true, true);
        float[][] far = {{0, 0, 900, 120}, {200, 380, 700, 880}};
        CameraPlace.Plan p = CameraPlace.side(W, H, game, K, 1, true, true, far);
        T.eq(plain.x, p.x, "nothing in the corner: the same places");
        T.eq(plain.y, p.y, "and heights");
        T.eq(plain.s, p.s, "and sizes");
        T.eq(plain.where, p.where, "and the same kind of place");
        T.eq(plain.x, CameraPlace.side(W, H, game, K, 1, true, true, null).x, "no controller: as before");
    }

    public static void testYouGivesWayFirstThenNoneShows() {
        float[] game = StreamTouchPad.middle(W, H, 16f / 9);
        // all but a slot at the top right one tile (at MIN or more) fits in
        float tw = CameraPlace.TILE_W * K * 0.6f, th = CameraPlace.TILE_H * K * 0.6f, g = CameraPlace.GAP * K;
        float left = W - CameraPlace.RIGHT * K - tw - g, bottom = CameraPlace.TOP * K + th + g;
        float[][] tight = {{0, 0, left, H}, {0, bottom, W, H}};
        CameraPlace.Plan p = CameraPlace.side(W, H, game, K, 1, true, true, tight);
        T.eq(1, p.s.length, "room for one: the friend's tile, \"You\" gave way");
        T.no(over(p, tight), "and it is clear");
        T.yes(p.s[0] >= CameraPlace.MIN, "at MIN or more");
        float[][] full = {{0, 0, W, H}};
        CameraPlace.Plan none = CameraPlace.side(W, H, game, K, 2, true, true, full);
        T.eq(0, none.s.length, "no room at all: none shows");
        T.eq(game, none.picture, "the picture stays");
    }

    public static void testAStripWithNoClearColumnLeavesThePictureAlone() {
        float[] game = StreamTouchPad.middle(W, H, 16f / 9);
        float[][] rightSide = {{W - 700, 0, W, H}}; // the whole right-hand side is controls
        CameraPlace.Plan p = CameraPlace.side(W, H, game, K, 2, false, false, rightSide);
        T.no(over(p, rightSide), "no tile over the controls");
        T.eq(game, p.picture, "no strip the tiles can't use: the picture as it was");
    }

    public static void testTheControllerScreenKeepsItsTilesSolid() {
        float[][] solid = {{0, 0, W, 120}, {1814, 250, 2323, 380}, {1700, 420, 2200, 900}, {150, 300, 800, 900}};
        CameraPlace.Plan p = CameraPlace.box(W, H, null, K, 1, true, solid);
        T.no(over(p, solid), "below the bar strip and off every control");
        onScreen(p);
        T.eq(CameraPlace.FREE, p.where, "nothing under it to see through to: solid");
    }

    public static void testStackedNeverReachesTheFaceBelow() {
        // an open Fold: the corner column over a wide picture, the face's controls under it
        int w = 2208, h = 1840;
        float k = h / 1920f;
        float[][] face = {{0, 1100, w, 1840}};
        CameraPlace.Plan p = CameraPlace.stacked(w, h, 0, 740, 740, 16f / 9, k, 6, true, true, 0, face);
        for (int i = 0; i < p.s.length; i++) T.yes(p.y[i] + p.s[i] * CameraPlace.TILE_H * k <= 1100, "tile " + i + " ends above the face");
    }
}
