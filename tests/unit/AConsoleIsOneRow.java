package com.yosemite.arcade;

/**
 * A console's facts (its cover tag, Search's chip, its colours, whether RomM plays it in the browser) are one row in
 * Consoles, and the screens read them from there. Rows checked against the five tables they replaced (2026-12-10:
 * all 139 slugs alike).
 */
public final class AConsoleIsOneRow {
    public static void testAConsoleSaysTheSameEverywhere() {
        T.eq("GC", BrowseUi.shortName("ngc", "Nintendo GameCube"), "the cover tag");
        T.eq("GameCube", BrowseUi.chipName("ngc", "Nintendo GameCube"), "Search's chip");
        T.eq(265, BrowseUi.hue("ngc"), "the board's hue");
        T.eq(LibraryTiles.HUES[0], LibraryTiles.hue("ngc"), "the tiles' hue");
        T.no(Consoles.inBrowser("ngc"), "not in the browser");
        T.eq("N64", BrowseUi.shortName("n64", "Nintendo 64"), "N64's tag");
        T.eq(110, BrowseUi.hue("n64"), "N64's hue");
        T.eq(LibraryTiles.HUES[1], LibraryTiles.hue("N64"), "a tile key is any case");
        T.yes(Consoles.inBrowser("n64"), "N64 plays in the browser");
    }

    public static void testThePiecesARowLeavesOutComeFromTheName() {
        T.eq("PM", BrowseUi.shortName("pokemon-mini", "Pokemon Mini"), "a tag but no chip");
        T.eq("Pokemon Mini", BrowseUi.chipName("pokemon-mini", "Pokemon Mini"), "the chip: RomM's name");
        T.eq(BrowseUi.nameHue("pokemon-mini"), BrowseUi.hue("pokemon-mini"), "no board hue: from the name");
        T.eq(LibraryTiles.HUES[0], LibraryTiles.hue("pokemon-mini"), "but a tile hue");
        T.eq("Mega Drive", BrowseUi.chipName("megadrive", "Sega Mega Drive"), "a chip but no tag");
        T.yes(Consoles.inBrowser("swancrystal"), "a row that only plays in the browser");
        T.eq("SWANC", BrowseUi.shortName("swancrystal", null), "and its tag from the slug");
    }

    public static void testAConsoleTheTableDoesntKnow() {
        T.eq(null, Consoles.of("ps9"), "no row");
        T.eq("PS9", BrowseUi.shortName("ps9", "PS9"), "RomM's short name");
        T.eq("Playstation 9", BrowseUi.chipName("ps9", "Sony Playstation 9"), "the name without its maker");
        T.eq(BrowseUi.nameHue("ps9"), BrowseUi.hue("ps9"), "a hue from the name");
        T.eq(LibraryTiles.HUES[Math.abs("ps9".hashCode() % LibraryTiles.HUES.length)], LibraryTiles.hue("ps9"), "a tile hue from the name");
        T.no(Consoles.inBrowser("ps9"), "not in the browser");
        T.no(Consoles.inBrowser(null), "nor nothing");
        T.eq(-1, Consoles.hue(null), "no slug, no hue");
    }

    public static void testPspAndDosStayOutOfTheBrowser() {
        T.no(Consoles.inBrowser("psp"), "PSP's core needs threads a TV lacks");
        T.no(Consoles.inBrowser("dos"), "and DOS's");
        T.eq("DOS", Consoles.tag("dos"), "though DOS has a tag");
    }

    public static void testEveryRowIsInRange() {
        for (String slug : new String[]{"ngc", "wii", "snes", "arcade", "sega-pico", "vectrex", "neo-geo-cd", "colecovision"}) {
            Consoles.Row r = Consoles.of(slug);
            T.yes(r != null, slug + " has a row");
            T.yes(r.hue < 360, slug + "'s hue is degrees");
            T.yes(r.tile < LibraryTiles.HUES.length, slug + "'s tile hue is in the palette");
        }
        T.eq(138, Consoles.size(), "138 rows");
    }
}
