package com.yosemite.arcade;

/**
 * The list pages' grids (a console's or collection's games, all collections of a kind, Search's results) share one
 * grid by finger (BrowseUi.AutoGrid, counted by Device.cells). The numbers here are what each page showed before
 * they shared it (0.27.55, measured from the code then): a TV keeps its fixed columns, sideways a phone shows the
 * TV's, upright the tiles fill the line.
 * Design px (s = 1): a 360 dp phone upright is 720 across, a 411 dp one 822; the ring's room (Look.inset) is 7.
 * A games or collections grid upright has its edge less the ring (33) and the letter slider's 100 off its width
 * (587 / 689); Search's results have the two 40 edges off (640 / 742). Sideways the grid is the TV's: 1728 plus the
 * ring's room each side for a games or collections grid, six 181 covers 24 apart for Search.
 * {columns, column width, space between columns, tile width}
 */
public class ListGridsKeepTheirColumnsOnEveryScreen {

    private static final int RING = 7;

    private static void is(int[] want, int[] got, String why) {
        T.eq(java.util.Arrays.toString(want), java.util.Arrays.toString(got), why);
    }

    public static void testSidewaysShowsTheTvsColumns() {
        is(new int[]{8, 208, 0, -1}, Device.cells(1742, 194 + 2 * RING, 0, null, 0, 1f), "games: the TV's eight");
        is(new int[]{4, 428, 0, -1}, Device.cells(1742, 414 + 2 * RING, 0, null, 0, 1f), "collections: the TV's four");
        is(new int[]{6, 181, 24, -1}, Device.cells(6 * 181 + 5 * 24, 181, 24, null, 0, 1f), "search: the TV's six");
    }

    public static void testSidewaysOnAWideAndANarrowPhone() {
        // 2400 px across (s 1.25): the ring is 4 + 5; 1600 px (s 0.833): 3 + 3
        is(new int[]{8, 261, 0, -1}, Device.cells(2160 + 18, 243 + 18, 0, null, 0, 1.25f), "games, 2400 px");
        is(new int[]{8, 174, 0, -1}, Device.cells(1440 + 12, 162 + 12, 0, null, 0, 1600 / 1920f), "games, 1600 px");
    }

    public static void testUprightGamesThreeALine() {
        is(new int[]{3, 189, 10, 175}, Device.cells(587, 194 + 2 * RING, 0, Device.COVER, RING, 1f), "360 dp");
        is(new int[]{3, 223, 10, 209}, Device.cells(689, 194 + 2 * RING, 0, Device.COVER, RING, 1f), "411 dp");
        is(new int[]{2, 288, 10, 274}, Device.cells(587, 194 + 2 * RING, 0, Device.WIDE_COVER, RING, 1f), "wide boxes, 360 dp: two");
        is(new int[]{3, 284, 14, 262}, Device.cells(881, 291 + 22, 0, Device.COVER, 11, 1.5f), "360 dp at 1.5 px per design px");
    }

    public static void testUprightCollectionsTwoALine() {
        is(new int[]{2, 288, 10, 274}, Device.cells(587, 414 + 2 * RING, 0, Device.CARD, RING, 1f), "360 dp");
        is(new int[]{2, 339, 10, 325}, Device.cells(689, 414 + 2 * RING, 0, Device.CARD, RING, 1f), "411 dp");
    }

    public static void testUprightSearchThreeALine() {
        is(new int[]{3, 197, 24, 197}, Device.cells(640, 181, 24, Device.COVER, 0, 1f), "360 dp");
        is(new int[]{3, 231, 24, 231}, Device.cells(742, 181, 24, Device.COVER, 0, 1f), "411 dp");
    }
}
