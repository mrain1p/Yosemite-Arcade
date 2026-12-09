package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;

/**
 * Marks: a region's flag and a game's region and language marks, one way on every screen. Up to 0.27.34 Home had
 * its own flag table (no Denmark, Norway, India, ..., no globe for Latin America) and the game page another (no
 * "US" / "EU" / "JP"), and Search and the browse covers each shortened the marks in their own way.
 */
public final class RegionsAndLanguagesReadTheSameOnEveryScreen {

    private static final String US = "🇺🇸", EU = "🇪🇺", DK = "🇩🇰";

    public static void testAFlagForEveryNameOrCode() {
        T.eq(US, Marks.flag("USA"), "a name");
        T.eq(US, Marks.flag(" us "), "a code, spaces around");
        T.eq(EU, Marks.flag("Europe"), "Europe");
        T.eq(DK, Marks.flag("Denmark"), "Denmark (Home had none)");
        T.eq("🇬🇧", Marks.flag("United Kingdom"), "the UK's flag is GB");
        T.eq("🌍", Marks.flag("World"), "a globe for World");
        T.eq("🌎", Marks.flag("Latin America"), "the Americas' globe (Home had none)");
        T.eq("", Marks.flag("Atlantis"), "an unknown region has none");
        T.eq("", Marks.flag(null), "nothing");
    }

    public static void testAGamesMarks() {
        T.eq(US + " " + EU + " · En Fr", Marks.of(Arrays.asList("USA", "Europe"), Arrays.asList("English", "French")), "flags, then languages");
        T.eq("Sca · En", Marks.of(Collections.singletonList("Scandinavia"), Collections.singletonList("English")), "no flag: three letters");
        T.eq("en", Marks.of(null, Collections.singletonList("en")), "a code stays as RomM wrote it (the cover line makes it EN)");
        // a name's first two letters, as always (German reads "Ge", not ISO's "De")
        T.eq("En Fr Ge +2", Marks.of(null, Arrays.asList("English", "French", "German", "Spanish", "Italian")), "three languages and how many more");
        T.eq(US + " " + US + " " + US, Marks.of(Arrays.asList("USA", "US", "usa", "Japan"), null), "three regions at most");
        T.eq("", Marks.of(Arrays.asList("", " "), null), "empty regions say nothing");
    }

    public static void testTheLineUnderACover() {
        String m = US + " " + EU + " · En Fr";
        T.eq(US + " EN +1", Marks.cover(m, UiPrefs.LANG_FLAG), "first flag, first language, how many more");
        T.eq("EN +1", Marks.cover(m, UiPrefs.LANG_ONLY), "language only");
        T.eq("", Marks.cover(m, UiPrefs.LANG_OFF), "off");
        T.eq("EN +4", Marks.cover("En Fr De +2", UiPrefs.LANG_FLAG), "languages alone, the +2 counted in");
        T.eq("Sca", Marks.cover("Sca", UiPrefs.LANG_FLAG), "a region's three letters are not a language");
        T.eq(US, Marks.cover(US, UiPrefs.LANG_FLAG), "a flag alone");
        T.eq("", Marks.cover(US, UiPrefs.LANG_ONLY), "a flag alone, language only: nothing");
        T.eq("", Marks.cover(null, UiPrefs.LANG_FLAG), "no marks");
    }

    public static void testTheGamePagesMarks() {
        String m = US + " " + EU + " · En Fr";
        T.eq(m, Marks.page(m, UiPrefs.LANG_FLAG), "whole");
        T.eq("En Fr", Marks.page(m, UiPrefs.LANG_ONLY), "without the flags and the dot");
        T.eq("Sca · En", Marks.page("Sca · En", UiPrefs.LANG_ONLY), "a region with no flag stays");
        T.eq("", Marks.page(m, UiPrefs.LANG_OFF), "off");
    }

    public static void testLanguageCodes() {
        T.eq("EN", Marks.langCode("English"), "a full name");
        T.eq("JA", Marks.langCode(" Ja "), "spaces around");
        T.eq("", Marks.langCode("null"), "JSON null as text");
        T.eq("", Marks.langCode(null), "nothing");
    }
}
