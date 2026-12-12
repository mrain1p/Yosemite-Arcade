package com.yosemite.arcade;

/**
 * 2026-12-12 review: upright on a tablet a DS or 3DS shows both screens where they fit (GameLayout.bothFit), but the
 * game menu's height was worked out for the upper screen alone, so the sheet, up to half the screen, lay over the
 * lower one. The menu now reads the picture from the same place as the plan (GameLayout.part / stackedPicture).
 */
public final class ATabletsGameMenuNeverCoversADsLowerScreen {
    private static final float D = 2f, BOTH = 400 / 480f;

    /** The game's part of a 16:9 stream picture, as StreamActivity.gamePart works it out. */
    private static float[] part(float game, float y0, float y1) {
        float f = 16 / 9f, cw = game < f ? game / f : 1f, ch = game > f ? f / game : 1f;
        float x0 = (1 - cw) / 2, x1 = x0 + cw, top = (1 - ch) / 2 + y0 * ch, bottom = (1 - ch) / 2 + y1 * ch;
        return new float[]{x0, top, x1, bottom, (x1 - x0) * f / (bottom - top), game};
    }

    private static GameLayout.In tablet(int w, int h, boolean cameras) {
        GameLayout.In in = new GameLayout.In();
        in.w = w; in.h = h; in.d = D; in.k = Math.max(w, h) / 1920f;
        in.tablet = true;
        in.live = true; in.pad = true; in.shown = true;
        in.partUnder = part(BOTH, 0, .5f);  // Touch off: the upper screen
        in.partAlone = part(BOTH, 0, 1);    // both screens
        in.room = TouchFace.stackedHeight(D, w, h, 0, 370, in.partUnder[4]);
        in.kb = Math.round(TouchFace.KEYBOARD_DP * D);
        if (cameras) { in.cameras = true; in.friends = 1; in.self = true; in.overGame = true; }
        return in;
    }

    private static float foot(GameLayout.Plan p) { return p.picture[1] + p.picture[3]; }

    public static void testTheMenuSheetEndsUnderBothScreens() {
        for (int[] s : new int[][]{{1600, 2560}, {1200, 1920}, {1440, 2560}}) for (boolean cams : new boolean[]{false, true}) {
            String what = s[0] + "x" + s[1] + (cams ? " with cameras" : "");
            GameLayout.Plan closed = GameLayout.plan(tablet(s[0], s[1], cams));
            GameLayout.In in = tablet(s[0], s[1], cams);
            int sheet = GameLayout.menuHeight(in);
            in.menu = true;
            in.menuSheet = true;
            in.sheetH = sheet;
            GameLayout.Plan open = GameLayout.plan(in);
            for (int i = 0; i < 4; i++) T.yes(Math.abs(closed.picture[i] - open.picture[i]) < .01f, what + ": the picture stays (" + i + ")");
            T.yes(open.faceTop >= foot(open) - .5f, what + ": the menu under the picture: " + open.faceTop + " against " + foot(open));
        }
    }

    /** The case the review worked through: a 16:10 tablet shows both screens with the controller up. */
    public static void testA16By10TabletShowsBothScreens() {
        GameLayout.Plan p = GameLayout.plan(tablet(1600, 2560, false));
        T.yes(Math.abs(p.picture[2] / p.picture[3] - BOTH) < .02f, "both screens: " + p.picture[2] + "x" + p.picture[3]);
    }
}
