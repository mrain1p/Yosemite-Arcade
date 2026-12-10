package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The console tag on covers ("GEN", "NSW") comes from one table, BrowseUi.shortName, on every screen: Home, Browse,
 * the Library grid and the game page's chip. Up to 0.27.16 Home and the game page had a second, smaller table, so a
 * Genesis game read "MD" on Home and "GEN" in Browse, a Switch game "SWIT" and "NSW".
 */
public final class ConsoleTagIsTheSameEverywhere {

    public static void testTheTableAnswers() {
        T.eq("GEN", BrowseUi.shortName("genesis", "Sega Genesis"), "Genesis");
        T.eq("Wii U", BrowseUi.shortName("wiiu", "Wii U"), "Wii U");
        T.eq("NSW", BrowseUi.shortName("switch", "Nintendo Switch"), "Switch");
        T.eq("PCE", BrowseUi.shortName("tg16", "TurboGrafx-16"), "TurboGrafx-16");
        T.eq("GC", BrowseUi.shortName("ngc", null), "GameCube without RomM's name");
        // the ones the second table had: the same answers
        T.eq("PM", BrowseUi.shortName("pokemon-mini", null), "Pokemon mini");
        T.eq("NEO", BrowseUi.shortName("neogeoaes", null), "Neo Geo");
        T.eq("PS1", BrowseUi.shortName("psx", null), "PlayStation");
        T.eq("DS", BrowseUi.shortName("nds", null), "DS");
        T.eq("DC", BrowseUi.shortName("dc", null), "Dreamcast");
        T.eq("ScummVM", BrowseUi.shortName("scummvm", "ScummVM"), "ScummVM, not its initial");
        T.eq("ScummVM", BrowseUi.plainConsoleName("ScummVM"), "no maker to take off");
    }

    public static void testAConsoleNotInTheTableUsesRommsName() {
        T.eq("PET", BrowseUi.shortName("commodore-pet", "PET"), "a short name as it is, in capitals");
        T.eq("BBCM", BrowseUi.shortName("bbc-micro", "BBC Micro"), "a long name: short words kept, initials of the rest");
        T.eq("SOMEC", BrowseUi.shortName("some-console", null), "no name: the slug, cut to 5");
        T.eq("", BrowseUi.shortName(null, null), "nothing");
    }

    /** No screen makes its own console tag: the Home and Library code ask BrowseUi.shortName. */
    public static void testNoSecondTable() throws Exception {
        for (String name : new String[]{"LibraryTiles", "LibraryActivity", "LibraryUi", "BrowseUi"}) {
            File f = new File(T.repo(), "app/java/com/yosemite/arcade/" + name + ".java");
            T.yes(f.isFile(), "found " + f);
            String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            // a tag table names Genesis with its tag ("MD", "GEN"); a colour table names it among others
            T.no(java.util.regex.Pattern.compile("\"genesis\"\\s*:\\s*return\\s*\"|\\{\\s*\"genesis\"\\s*,\\s*\"[A-Z]").matcher(src).find()
                    && !name.equals("BrowseUi"), name + " has its own console tag table");
            T.no(src.contains("static String code("), name + " has its own console code");
        }
    }
}
