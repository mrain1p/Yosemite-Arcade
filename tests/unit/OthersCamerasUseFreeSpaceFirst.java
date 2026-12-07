package com.yosemite.arcade;

/**
 * CameraPlace: where the camera tiles go. Free space first (under the picture upright, the bar beside a 4:3 game on
 * a TV); only without it does Others' cameras decide (over the game, in a strip; Auto by how many play on this
 * device). Tiles shrink as more people show, "You" is the smallest and last, only the corner is see-through, and
 * opening the game menu never moves the picture.
 */
public final class OthersCamerasUseFreeSpaceFirst {

    /** All tiles' area, in full-size tiles. */
    private static float area(CameraPlace.Plan p) {
        float a = 0;
        for (float s : p.s) a += s * s;
        return a;
    }

    public static void testUprightTheRoomUnderThePictureComesFirst() {
        float k = 1080 / 1080f; // a 1080 x 2400 phone upright
        int under = 1000;
        CameraPlace.Plan p = CameraPlace.stacked(1080, 2400, 80, under, under, 4f / 3, k, 2, true, true);
        T.eq(CameraPlace.FREE, p.where, "a 4:3 game leaves room under it");
        float foot = p.picture[1] + p.picture[3];
        for (int i = 0; i < p.y.length; i++) {
            T.yes(p.y[i] >= foot, "tile " + i + " under the picture");
            T.yes(p.y[i] + p.s[i] * CameraPlace.TILE_H * k <= 2400 - under, "tile " + i + " above the controller");
        }
        T.eq(1f, CameraPlace.alpha(p.where, 25, true, true), "free space is solid");
    }

    public static void testTheMessageStripKeepsItsBandAboveTheBar() {
        float k = 1f;
        int under = 1413, strip = 110, bottom = 2400 - under; // a 16:9 game: about 300 px of room under the picture
        CameraPlace.Plan p = CameraPlace.stacked(1080, 2400, 80, under, under, 16f / 9, k, 1, false, true, strip);
        T.eq(CameraPlace.FREE, p.where, "the room under the picture");
        T.yes(p.y[0] + p.s[0] * CameraPlace.TILE_H * k <= bottom - strip, "the tile ends above the strip's band");
        T.yes(p.s[0] >= CameraPlace.MIN, "at a size it may have");
        CameraPlace.Plan none = CameraPlace.stacked(1080, 2400, 80, under, under, 16f / 9, k, 1, false, true);
        T.yes(none.s[0] > p.s[0], "without a band it is larger");
        // too little room for the band and a tile at MIN: the tile takes the whole room, as before
        int tight = 2400 - (int) (none.picture[1] + none.picture[3]) - 140;
        CameraPlace.Plan t = CameraPlace.stacked(1080, 2400, 80, tight, tight, 16f / 9, k, 1, false, true, strip);
        CameraPlace.Plan t0 = CameraPlace.stacked(1080, 2400, 80, tight, tight, 16f / 9, k, 1, false, true);
        T.eq(t0.where, t.where, "the same place");
        if (t.where == CameraPlace.FREE) T.eq(t0.s[0], t.s[0], "and the same size");
    }

    public static void testATvUsesTheBarBesideA43Game() {
        float k = 1f;
        float[] game = {240, 0, 1440, 1080};
        CameraPlace.Plan p = CameraPlace.side(1920, 1080, game, k, 1, false, true);
        T.eq(CameraPlace.FREE, p.where, "the right-hand bar");
        T.yes(p.x[0] >= 1680, "beside the picture, not over it");
        T.eq(game, p.picture, "the picture stays");
    }

    public static void testAWideGameUsesTheSetting() {
        float k = 1f;
        float[] game = {0, 0, 1920, 1080};
        CameraPlace.Plan over = CameraPlace.side(1920, 1080, game, k, 2, false, true);
        T.eq(CameraPlace.CORNER, over.where, "Over the game: the corner");
        T.eq(game, over.picture, "over the game the picture stays");
        CameraPlace.Plan strip = CameraPlace.side(1920, 1080, game, k, 2, false, false);
        T.eq(CameraPlace.IN_STRIP, strip.where, "In a strip: a column");
        T.yes(strip.picture[0] + strip.picture[2] <= strip.x[0] + 0.5f, "the picture ends left of the column");
        T.yes(strip.picture[2] < 1920 && strip.picture[2] > 1300, "shrunk just enough");
    }

    public static void testAutoIsOverTheGameForOnePlayerAndAStripForTwo() {
        T.yes(CameraPlace.overGame(CameraPlace.AUTO, 1), "one player here");
        T.yes(CameraPlace.overGame(CameraPlace.AUTO, 0), "nobody yet");
        T.yes(!CameraPlace.overGame(CameraPlace.AUTO, 2), "two players here: a strip");
        T.yes(CameraPlace.overGame(CameraPlace.OVER, 4), "Over the game is kept");
        T.yes(!CameraPlace.overGame(CameraPlace.STRIP, 1), "In a strip is kept");
    }

    public static void testManyTilesNeverTakeMoreThanTwo() {
        for (int n = 1; n <= 8; n++) {
            float s = CameraPlace.size(n, true);
            T.yes(n * s + CameraPlace.SELF * s <= 2.001f, n + " people and You: two tiles' length at most");
            T.yes(s <= 1f, "never larger than full size");
        }
        T.eq(1f, CameraPlace.size(1, true), "one person and You at full size");
        CameraPlace.Plan p = CameraPlace.side(1920, 1080, new float[]{0, 0, 1920, 1080}, 1f, 6, true, true);
        T.yes(area(p) <= 2.001f, "six people: two tiles' room at most");
    }

    public static void testYouIsTheSmallestAndLast() {
        CameraPlace.Plan p = CameraPlace.side(1920, 1080, new float[]{0, 0, 1920, 1080}, 1f, 3, true, true);
        int last = p.s.length - 1;
        T.eq(4, p.s.length, "three people and You");
        for (int i = 0; i < last; i++) T.yes(p.s[last] < p.s[i], "You is smaller than tile " + i);
        T.yes(p.y[last] > p.y[last - 1], "You is last");
    }

    public static void testOnlyTheCornerIsSeeThroughAndQuietFades() {
        T.eq(0.75f, CameraPlace.alpha(CameraPlace.CORNER, 75, true, false), "talking: the setting");
        T.eq(0.375f, CameraPlace.alpha(CameraPlace.CORNER, 75, true, true), "quiet: half");
        T.eq(0.75f, CameraPlace.alpha(CameraPlace.CORNER, 75, false, true), "Fade quiet cameras off");
        T.eq(1f, CameraPlace.alpha(CameraPlace.IN_STRIP, 25, true, true), "a strip is solid");
        T.eq(75, CameraPlace.opacity(60), "an unknown opacity is the default");
        T.eq(50, CameraPlace.opacity(50), "a known one is kept");
    }

    public static void testOpeningTheMenuNeverMovesThePicture() {
        float k = 1f;
        int under = 900;
        // a wide game upright: no room under it, so a strip (two players here)
        CameraPlace.Plan closed = CameraPlace.stacked(1080, 2400, 80, under, under, 16f / 9, k, 2, false, false);
        CameraPlace.Plan open = CameraPlace.stacked(1080, 2400, 80, under, 2000, 16f / 9, k, 2, false, false);
        T.eq(closed.picture, open.picture, "the menu over the controller's place leaves the picture");
        CameraPlace.Plan over = CameraPlace.stacked(1080, 2400, 80, under, 2000, 16f / 9, k, 2, false, true);
        T.eq(StreamTouchPad.place(1080, 2400, 80, under, 16f / 9), over.picture, "over the game: the picture as placed");
    }

    public static void testTypingInTheChatTheTilesLeaveItsRoom() {
        // a 4:3 game upright with room under it; typing, the chat takes everything from the picture's foot down
        // (StreamTouchPad.taken): the tiles wait in the corner over the picture rather than lie over the chat
        float k = 1f;
        int under = 1000;
        CameraPlace.Plan free = CameraPlace.stacked(1080, 2400, 80, under, under, 4f / 3, k, 1, false, true);
        float foot = free.picture[1] + free.picture[3];
        int typing = 2400 - Math.round(foot);
        CameraPlace.Plan p = CameraPlace.stacked(1080, 2400, 80, under, typing, 4f / 3, k, 1, false, true);
        T.eq(CameraPlace.CORNER, p.where, "the corner while typing");
        T.eq(free.picture, p.picture, "the picture stays where it was");
        for (int i = 0; i < p.y.length; i++) T.yes(p.y[i] + p.s[i] * CameraPlace.TILE_H * k <= foot, "tile " + i + " above the chat");
        // in a strip (a wide game, a tall controller): the strip's room under the shrunk picture is the chat's too
        CameraPlace.Plan strip = CameraPlace.stacked(1080, 2400, 80, 1650, 1650, 16f / 9, k, 1, false, false);
        T.eq(CameraPlace.IN_STRIP, strip.where, "a strip before typing");
        float sf = strip.picture[1] + strip.picture[3];
        CameraPlace.Plan typed = CameraPlace.stacked(1080, 2400, 80, 1650, 2400 - Math.round(sf), 16f / 9, k, 1, false, false);
        T.eq(strip.picture, typed.picture, "the shrunk picture stays");
        for (int i = 0; i < typed.y.length; i++) T.yes(typed.y[i] + typed.s[i] * CameraPlace.TILE_H * k <= sf, "tile " + i + " above the chat");
    }

    public static void testNobodyElseNoTiles() {
        CameraPlace.Plan p = CameraPlace.side(1920, 1080, new float[]{0, 0, 1920, 1080}, 1f, 0, false, true);
        T.eq(CameraPlace.NONE, p.where, "no tiles");
        T.eq(0, p.s.length, "nothing placed");
    }
}
