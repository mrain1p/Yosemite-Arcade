package com.yosemite.arcade;

/**
 * The loading screen says "Reserving a GameCube console". Up to 0.28 the "a" was fixed, so it read "Reserving a
 * Amstrad CPC console" and "a Atari ST/STE". BrowseUi.aOrAn picks the word as the name is said.
 */
public final class AConsoleNameGetsAOrAn {

    public static void testAVowelSoundTakesAn() {
        T.eq("an", BrowseUi.aOrAn("Amstrad CPC"), "Amstrad");
        T.eq("an", BrowseUi.aOrAn("Atari ST/STE"), "Atari");
        T.eq("an", BrowseUi.aOrAn("Amiga"), "Amiga");
        T.eq("an", BrowseUi.aOrAn("Intellivision"), "Intellivision");
        T.eq("an", BrowseUi.aOrAn("Odyssey 2"), "Odyssey");
        T.eq("an", BrowseUi.aOrAn("Xbox"), "Xbox (said ex-box)");
    }

    public static void testLettersSaidOneByOneGoBySound() {
        T.eq("an", BrowseUi.aOrAn("NES"), "NES");
        T.eq("an", BrowseUi.aOrAn("SNES"), "SNES");
        T.eq("an", BrowseUi.aOrAn("MSX"), "MSX");
        T.eq("an", BrowseUi.aOrAn("FM Towns"), "FM Towns");
        T.eq("a", BrowseUi.aOrAn("ZX Spectrum"), "ZX Spectrum");
        T.eq("a", BrowseUi.aOrAn("PC Engine"), "PC Engine");
        T.eq("a", BrowseUi.aOrAn("SEGA Saturn"), "SEGA is a word");
    }

    public static void testAConsonantSoundTakesA() {
        T.eq("a", BrowseUi.aOrAn("GameCube"), "GameCube");
        T.eq("a", BrowseUi.aOrAn("Nintendo 64"), "Nintendo 64");
        T.eq("a", BrowseUi.aOrAn("3DO"), "3DO");
        T.eq("a", BrowseUi.aOrAn("Uzebox"), "Uzebox (said you-)");
        T.eq("a", BrowseUi.aOrAn(""), "no name");
        T.eq("a", BrowseUi.aOrAn(null), "no name");
    }
}
