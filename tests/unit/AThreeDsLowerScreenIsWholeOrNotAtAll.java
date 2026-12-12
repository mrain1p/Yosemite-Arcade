package com.yosemite.arcade;

/**
 * Upright with Touch off, a DS or 3DS's lower screen showed its top cut off by the controller where the upper screen
 * alone left room under it (P24, 2026-12-10: "a message there can only be half read"). Now both screens show where
 * there is that room and they are not too small; otherwise the upper screen sits on the controller and nothing of the
 * lower screen is left to see.
 */
public final class AThreeDsLowerScreenIsWholeOrNotAtAll {
    private static final float D = 2.625f, BOTH = 400 / 480f;

    /** The game's part of a 16:9 stream picture, as StreamActivity.gamePart works it out. */
    private static float[] part(float game, float y0, float y1) {
        float f = 16 / 9f, cw = game < f ? game / f : 1f, ch = game > f ? f / game : 1f;
        float x0 = (1 - cw) / 2, x1 = x0 + cw, top = (1 - ch) / 2 + y0 * ch, bottom = (1 - ch) / 2 + y1 * ch;
        return new float[]{x0, top, x1, bottom, (x1 - x0) * f / (bottom - top), game};
    }

    private static GameLayout.Plan threeDs(int w, int h) { return GameLayout.plan(in(w, h)); }

    private static GameLayout.In in(int w, int h) {
        GameLayout.In in = new GameLayout.In();
        in.w = w; in.h = h; in.d = D; in.k = Math.max(w, h) / 1920f;
        in.live = true; in.pad = true; in.shown = true;
        in.partUnder = part(BOTH, 0, .5f);  // Touch off: the upper screen
        in.partAlone = part(BOTH, 0, 1);    // both screens
        in.room = TouchFace.stackedHeight(D, w, h, 0, 370, in.partUnder[4]);
        in.kb = Math.round(TouchFace.KEYBOARD_DP * D);
        return in;
    }

    /** The same in a game's room (the normal case: others' cameras, or none yet), friends' tiles and "You" or not. */
    private static GameLayout.Plan withCameras(int w, int h, int friends, boolean self, boolean overGame) {
        GameLayout.In in = in(w, h);
        in.cameras = true;
        in.friends = friends;
        in.self = self;
        in.overGame = overGame;
        return GameLayout.plan(in);
    }

    /** px of the stream's picture that show between the game's picture and the controller. */
    private static float leftShowing(GameLayout.Plan p, int h) {
        float foot = p.picture[1] + p.picture[3], streamFoot = p.surface[1] + p.surface[3];
        return Math.max(0, Math.min(streamFoot, h - p.under) - foot);
    }

    public static void testATallPhoneShowsBothScreens() {
        GameLayout.Plan p = threeDs(1080, 2400);
        T.yes(Math.abs(p.picture[2] / p.picture[3] - BOTH) < .02f, "both screens: " + p.picture[2] + "x" + p.picture[3]);
        T.yes(leftShowing(p, 2400) <= 1, "nothing cut off under them: " + leftShowing(p, 2400));
    }

    public static void testAShortPhoneShowsTheUpperScreenAloneAndNothingElse() {
        GameLayout.Plan p = threeDs(1080, 1920);
        T.yes(p.picture[2] / p.picture[3] > 1.5f, "the upper screen alone: " + p.picture[2] + "x" + p.picture[3]);
        T.yes(leftShowing(p, 1920) <= 1, "and no strip of the lower screen: " + leftShowing(p, 1920));
    }

    /** 2026-12-12 review: in a game's room the camera plan placed the upper screen at the top again, over a strip of the lower. */
    public static void testInAGamesRoomTheUpperScreenStillSitsOnTheController() {
        GameLayout.Plan p = withCameras(1080, 1920, 0, false, true);
        T.yes(p.picture[2] / p.picture[3] > 1.5f, "the upper screen alone: " + p.picture[2] + "x" + p.picture[3]);
        T.yes(leftShowing(p, 1920) <= 1, "and no strip of the lower screen: " + leftShowing(p, 1920));
        same(threeDs(1080, 1920).picture, p.picture, "where it is with no room");
    }

    /** With others' cameras the tiles take the room above the upper screen, which still sits on the controller. */
    public static void testOthersCamerasGoAboveTheUpperScreen() {
        int above = 0;
        for (boolean over : new boolean[]{true, false}) for (int friends = 1; friends <= 3; friends++) {
            String what = friends + " friends, " + (over ? "over the game" : "a strip");
            GameLayout.Plan p = withCameras(1080, 1920, friends, true, over);
            T.yes(leftShowing(p, 1920) <= 1, what + ": no strip of the lower screen: " + leftShowing(p, 1920));
            T.yes(p.tiles != null && p.tiles.s.length > 0, what + ": tiles shown");
            if (p.tiles.where == CameraPlace.CORNER) continue;
            above++;
            for (int i = 0; i < p.tiles.s.length; i++)
                T.yes(p.tiles.y[i] + p.tiles.s[i] * CameraPlace.TILE_H * (1920 / 1920f) <= p.picture[1] + .5f, what + ": tile " + i + " above the picture: " + p.tiles.y[i] + " against " + p.picture[1]);
        }
        T.yes(above > 0, "some in the free room above it, not all in the corner");
    }

    /** A tall phone in a game's room shows both screens as it does without, the tiles under them as before. */
    public static void testATallPhoneInAGamesRoomShowsBothScreensAsBefore() {
        GameLayout.Plan p = withCameras(1080, 2400, 1, true, true);
        same(threeDs(1080, 2400).picture, p.picture, "both screens, at the top");
        T.yes(leftShowing(p, 2400) <= 1, "nothing cut off under them: " + leftShowing(p, 2400));
    }

    private static void same(float[] a, float[] b, String why) {
        for (int i = 0; i < 4; i++) T.yes(Math.abs(a[i] - b[i]) < .01f, why + " (" + i + "): " + a[i] + " against " + b[i]);
    }

    public static void testAnOlderPhoneShowsBothWhereTheyAreNotTooSmall() {
        GameLayout.Plan p = threeDs(1080, 2160);
        T.yes(Math.abs(p.picture[2] / p.picture[3] - BOTH) < .02f && p.picture[2] >= 810, "18:9: both, 3/4 wide: " + p.picture[2]);
    }

    public static void testSomethingNotADsIsAsBefore() {
        T.eq(false, GameLayout.bothFit(1080, 2400, 0, 1400, 0, 0), "no shape");
        T.eq(false, GameLayout.bothFit(1080, 2400, 0, 1400, 16 / 9f, 16 / 9f), "one picture, nothing to add");
    }

    public static void testSelectAndStartRiseIntoThePadsPlace() {
        // pad_3DS_tall: the pad from 236 to 344 on the right, Select's top at 358
        T.eq(108.0, TouchFace.risesBy(true, 358, 236, 344), "under the pad on its side");
        T.eq(0.0, TouchFace.risesBy(false, 358, 236, 344), "on the other side");
        T.eq(0.0, TouchFace.risesBy(true, 197, 236, 344), "beside or above it");
    }
}
