package com.yosemite.arcade;

/** Settings, "Preferred version": which copy of a grouped game a tile opens (Versions.choose). */
public class ATileOpensThePreferredRegionsCopy {
    private static int pick(String region, boolean kept, String headRegion, String headFile, String... files) {
        return Versions.choose(region, kept, headRegion == null ? new String[0] : new String[]{headRegion}, headFile, files, new boolean[files.length]);
    }

    public static void testTheCopyOfThePreferredRegionIsPicked() {
        T.eq(0, pick("USA", false, "Japan", "Tobidase Daisakusen (Japan)", "3-D WorldRunner (USA)"), "the USA copy");
        T.eq(1, pick("USA", false, "Japan", "Game (Japan)", "Game (Europe) (Rev 1)", "Game (USA, Europe)"), "a file for two regions counts for both");
    }

    public static void testAHeadThatHasTheRegionStays() {
        T.eq(-1, pick("USA", false, "USA", "Game (USA)", "Game (Japan)"), "by RomM's regions");
        T.eq(-1, pick("USA", false, null, "Game (USA) (Rev 1)", "Game (USA)"), "by its file name");
    }

    public static void testNothingToPickKeepsRomMsOwn() {
        T.eq(-1, pick("USA", false, "Japan", "Game (Japan)", "Game (Europe)"), "no copy of that region");
        T.eq(-1, pick(null, false, "Japan", "Game (Japan)", "Game (USA)"), "the setting is Off");
        T.eq(-1, pick("USA", false, "Japan", "Game (Japan)"), "one copy only");
    }

    public static void testAPlayedOrChosenCopyStays() {
        T.eq(-1, pick("USA", true, "Japan", "Game (Japan)", "Game (USA)"), "played, or marked as the main version: their saves are on it");
        T.eq(-1, Versions.choose("USA", false, new String[]{"Japan"}, "Game (Japan)", new String[]{"Game (USA)", "Game (Europe)"}, new boolean[]{false, true}),
                "another copy is marked main in RomM: the order is theirs");
    }

    public static void testTheDisksOfOneGameAreNotVersions() {
        T.eq(-1, pick("USA", false, "Europe", "Game (Europe) (Disk 1)", "Game (USA) (Disk 2)"), "disks");
    }

    public static void testADemoIsNeverPicked() {
        T.eq(-1, pick("Japan", false, "USA", "AeroGauge (USA)", "AeroGauge (Japan) (Demo) (Kiosk)"), "a kiosk demo");
        T.eq(1, pick("Japan", false, "USA", "Game (USA)", "Game (Japan) (Beta 2)", "Game (Japan) (Rev 1)"), "the finished one after a beta");
        T.no(Versions.unfinished("Demolition Man (Japan)"), "a name that starts like a tag");
    }

    public static void testAListOfPickedCopiesShowsTheCopyPicked() {
        String g = "&" + Library.GROUPED;
        T.yes(Versions.swaps("https://r/api/roms?platform_ids=4" + g), "a console's games");
        T.yes(Versions.swaps("https://r/api/roms?virtual_collection_id=igdb-12" + g), "a franchise: every copy belongs");
        T.no(Versions.swaps("https://r/api/roms?platform_ids=4&favorite=true" + g), "favorites: the copy hearted");
        T.no(Versions.swaps("collection_id=7" + g), "a collection of theirs: the copy added");
        T.no(Versions.swaps("https://r/api/roms?smart_collection_id=3" + g), "a smart collection");
        T.no(Versions.swaps("https://r/api/roms?platform_ids=4"), "not grouped: each file as it is");
        T.no(Versions.swaps(null), "no address");
    }

    public static void testARegionIsAWholeTag() {
        T.yes(Versions.tagged("Game (USA, Europe) (Rev 1)", "Europe"), "second of two");
        T.no(Versions.tagged("USA Racing (Japan)", "USA"), "the name is not a tag");
        T.no(Versions.tagged("Game (Europe)", "Euro"), "part of a word");
    }
}
