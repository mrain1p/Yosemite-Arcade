package com.yosemite.arcade;

/**
 * A console's (or a collection's) grid counts its cells from the first page's total. When games go from the server
 * while it is open, a later page comes back short: the grid ends there, not in blank cells nothing fills
 * (GamesActivity.gridEnd). Library review 2026-12-08, D10.
 */
public final class AGridEndsWhereItsGamesEnd {
    public static void testAShortPageIsTheEnd() {
        T.eq(150, GamesActivity.gridEnd(160, 128, 22, 64, 150), "the last page has 22: 128 + 22");
        T.eq(128, GamesActivity.gridEnd(160, 128, 0, 64, -1), "an empty last page: the grid ends before it");
    }

    public static void testAFullPageKeepsWhatRomMCounts() {
        T.eq(160, GamesActivity.gridEnd(160, 64, 64, 64, 160), "nothing went: as it was");
        T.eq(150, GamesActivity.gridEnd(160, 64, 64, 64, 150), "ten went: RomM's new total");
        T.eq(128, GamesActivity.gridEnd(160, 64, 64, 64, 100), "never fewer than the cells it holds");
        T.eq(160, GamesActivity.gridEnd(160, 64, 64, 64, -1), "no total in the answer: as it was");
    }

    public static void testItNeverGrowsUnderTheFinger() {
        T.eq(160, GamesActivity.gridEnd(160, 64, 64, 64, 200), "games added: the next visit shows them");
    }
}
