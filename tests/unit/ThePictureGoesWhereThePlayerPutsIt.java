package com.yosemite.arcade;

/**
 * Held upright the game's picture is at the top of the room above the controller, in its middle or down on the
 * controller, as the player chose (Store.picPlace, the game menu's Picture &amp; sound; Michael, 2026-12-15). Others'
 * camera tiles keep to the room left: under a picture at the top or in the middle, above one at the bottom.
 */
public final class ThePictureGoesWhereThePlayerPutsIt {
    private static final int W = 1080, H = 2400, TOP = 80, UNDER = 1000;

    private static CameraPlace.Plan at(int place, int friends) {
        return CameraPlace.stackedPicture(W, H, TOP, UNDER, 4f / 3, 1f, friends, false, true, place);
    }

    public static void testTopMiddleBottom() {
        float[] t = at(CameraPlace.AT_TOP, 0).picture, m = at(CameraPlace.AT_MIDDLE, 0).picture, b = at(CameraPlace.AT_BOTTOM, 0).picture;
        T.eq((float) TOP, t[1], "top: under the camera cut-out");
        T.eq((float) (H - UNDER), b[1] + b[3], "bottom: its foot on the controller");
        T.yes(Math.abs((m[1] - TOP) - (H - UNDER - (m[1] + m[3]))) <= 1, "middle: as much room above as under");
        T.eq(t[2], m[2], "the same size in the middle");
        T.eq(t[3], b[3], "the same size at the bottom");
        T.eq(t[0], b[0], "the same place across");
    }

    public static void testThePlayersChoiceReachesThePlan() {
        GameLayout.In in = new GameLayout.In();
        in.w = W; in.h = H; in.top = TOP; in.d = 2.625f; in.live = true; in.pad = true; in.shown = true; in.room = UNDER;
        in.partUnder = new float[]{0, 0, 1, 1, 4f / 3, 4f / 3};
        in.partAlone = in.partUnder;
        float top = GameLayout.plan(in).picture[1];
        in.picAt = CameraPlace.AT_BOTTOM;
        GameLayout.Plan low = GameLayout.plan(in);
        T.yes(low.picture[1] > top, "lower than at the top");
        T.eq((float) (H - UNDER), low.picture[1] + low.picture[3], "on the controller");
        in.menu = true; in.menuSheet = true; in.sheetH = UNDER;
        T.eq(low.picture[1], GameLayout.plan(in).picture[1], "the game menu does not move it");
    }

    public static void testTilesKeepToTheRoomLeft() {
        CameraPlace.Plan m = CameraPlace.stackedTiles(at(CameraPlace.AT_MIDDLE, 1), W, H, TOP, UNDER, UNDER, 1f, 1, false, 0, null);
        T.yes(m.y[0] >= m.picture[1] + m.picture[3] - 1, "middle: the tile is under the picture");
        T.yes(m.y[0] + m.s[0] * CameraPlace.TILE_H <= H - UNDER + 1, "and above the controller");
        CameraPlace.Plan b = CameraPlace.stackedTiles(at(CameraPlace.AT_BOTTOM, 1), W, H, TOP, UNDER, UNDER, 1f, 1, false, 0, null);
        T.yes(b.y[0] + b.s[0] * CameraPlace.TILE_H <= b.picture[1] + 1, "bottom: the tile is above the picture");
    }
}
