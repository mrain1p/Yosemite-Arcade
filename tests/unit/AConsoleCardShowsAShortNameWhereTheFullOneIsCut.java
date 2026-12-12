package com.yosemite.arcade;

/**
 * Home's "Your consoles" cards keep their size; a name that doesn't fit is the console's short name (Search's chip),
 * not "Nintendo..." twice and "Amstrad C...". The console's own page keeps the full name.
 */
public final class AConsoleCardShowsAShortNameWhereTheFullOneIsCut {

    public static void testANameThatIsCutBecomesTheShortOne() {
        T.eq("NES", BrowseUi.tileName("nes", "Nintendo Entertainment System", false), "the NES");
        T.eq("Switch", BrowseUi.tileName("switch", "Nintendo Switch", false), "the Switch");
        T.eq("Amstrad", BrowseUi.tileName("acpc", "Amstrad CPC", false), "RomM's slug for the Amstrad CPC");
        T.eq("Amstrad", BrowseUi.tileName("amstrad-cpc", "Amstrad CPC", false), "and its other slugs");
        T.eq("Amstrad", BrowseUi.tileName("cpc", "Amstrad CPC", false), "and its other slugs");
        T.eq("Playstation 9", BrowseUi.tileName("ps9", "Sony Playstation 9", false), "a console no row knows: without its maker");
    }

    public static void testANameThatFitsStaysWhole() {
        T.eq("Nintendo Switch", BrowseUi.tileName("switch", "Nintendo Switch", true), "it fits: in full");
        T.eq("Casio Loopy", BrowseUi.tileName("casio-loopy", "Casio Loopy", false), "no shorter name: as it is");
        T.eq("", BrowseUi.tileName("nes", null, false), "no name: nothing");
    }

    public static void testTheAmstradRowStillPlaysInTheBrowser() {
        T.yes(Consoles.inBrowser("acpc"), "acpc moved from the browser-only list to a row of its own");
        T.eq("ACPC", BrowseUi.shortName("acpc", "Amstrad CPC"), "its cover tag is as it was");
    }
}
