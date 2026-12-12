package com.yosemite.arcade;

/**
 * Search's Filters button counts the filters you changed, not the ones Search starts with (Michael, 2026-12-12: it
 * said "Filters 1" on a fresh Search, for Playable here, which is on by default). Clear all brings back the start.
 */
public final class SearchFiltersCountOnlyWhatYouChanged {

    public static void testAFreshSearchCountsNothing() {
        T.eq(0, new SearchFilters().count(), "Playable here on, the rest Any");
    }

    public static void testEachChangeCounts() {
        SearchFilters f = new SearchFilters();
        f.playable = false;
        T.eq(1, f.count(), "Playable here turned off");
        f.players = 1;
        f.genre = "Racing";
        T.eq(3, f.count(), "and players and a genre");
        f.clear();
        T.eq(0, f.count(), "Clear all: as Search starts");
        T.eq(true, f.playable, "Playable here back on");
    }
}
