package com.yosemite.arcade;

/**
 * Phone mode, the party screen upright (Device.partyTiles): the four people tiles fill the page between its edges,
 * two to a line in the board's shape (the camera's share kept, so a picture laid into a tile fits it), and all four
 * on one smaller line while the keyboard is up.
 */
public class APartyFitsAnUprightPhone {
    static final int W = 0, H = 1, STAGE = 2, PER = 3;

    static boolean near(float a, float b) { return Math.abs(a - b) < 0.01f; }

    public static void testTwoTilesFillTheLineBetweenTheEdges() {
        for (int dw : new int[]{700, 823, 1000}) {
            float[] t = Device.partyTiles(dw, 40, 16, false);
            T.eq(2f, t[PER], "two to a line at " + dw);
            T.yes(near(dw - 80, 2 * t[W] + 16), "two tiles and the gap fill the page at " + dw);
        }
    }

    public static void testTheBoardsShapeIsKept() {
        float[] t = Device.partyTiles(823, 40, 16, false);
        T.yes(near(262f / 302f, t[H] / t[W]), "the tile is the board's shape");
        T.yes(near(178f / 262f, t[STAGE] / t[H]), "the camera takes the board's share of it");
    }

    public static void testTypingPutsAllFourOnOneLine() {
        float[] up = Device.partyTiles(823, 40, 16, false), typing = Device.partyTiles(823, 40, 16, true);
        T.eq(4f, typing[PER], "four on the line while typing");
        T.yes(near(823f - 80, 4 * typing[W] + 3 * 16), "the four and their gaps fill the page");
        T.yes(typing[H] < up[H] / 2, "one line of four is less than half as tall as two lines of two");
    }
}
