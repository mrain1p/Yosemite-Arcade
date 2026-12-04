package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * SearchActivity: a name and what was typed are compared as plain lower-case words, so "links awakening" finds
 * "Link's Awakening" (0.15.0, 2026-12-01), and names that are only an ID go after the real ones (0.12.0).
 * plain() and rank() are private in the app: reached through T.priv.
 */
public final class SearchIgnoresPunctuationAndCase {

    private static String plain(String s) { return (String) T.priv(SearchActivity.class, "plain", s); }

    /** The app's rule for a word-by-word match: every typed word is somewhere in the name. */
    private static boolean finds(String typed, String name) {
        String n = plain(name);
        for (String w : plain(typed).split(" ")) if (!w.isEmpty() && !n.contains(w)) return false;
        return true;
    }

    public static void testApostrophesVanishOtherMarksBecomeSpaces() {
        T.eq("links awakening", plain("Link's Awakening"), "a straight apostrophe");
        T.eq("links awakening", plain("Link’s Awakening"), "a curly one");
        T.eq("the legend of zelda links awakening dx", plain("The Legend of Zelda: Link's Awakening DX"), "a colon");
        T.eq("mario luigi superstar saga", plain("Mario & Luigi - Superstar Saga"), "an ampersand and a dash");
        T.eq("f zero gx", plain("F-ZERO GX"), "a hyphen splits the word");
        T.eq("pikmin 2", plain("  Pikmin   2  "), "extra spaces");
        T.eq("", plain(null), "nothing");
    }

    public static void testAccentedLettersAndDigitsStay() {
        T.eq("pokémon snap", plain("Pokémon Snap"), "é is a letter");
        T.eq("40 winks", plain("40 Winks"), "digits");
        T.eq("ドラゴンクエスト", plain("ドラゴンクエスト"), "other scripts");
    }

    public static void testTypedWithoutPunctuationFindsTheGame() {
        T.yes(finds("links awakening", "The Legend of Zelda: Link's Awakening DX"), "the reported search");
        T.yes(finds("mario luigi", "Mario & Luigi - Superstar Saga"), "words around an ampersand");
        T.yes(finds("AWAKENING zelda", "The Legend of Zelda: Link's Awakening DX"), "any order, any case");
        T.no(finds("links awakening", "The Legend of Zelda: A Link to the Past"), "a name missing one of the words");
    }

    /** 3DS files RomM couldn't match show as their title ID: RomM's order stays, those go last. */
    public static void testNamesThatAreOnlyAnIdGoLast() {
        List<Library.Game> games = new ArrayList<>();
        for (String n : new String[]{"0004000000030800", "Mario Kart 7", "Unmatched file …0AF100", "Mario Kart DS", "00040000000EE000 (v2)", "1080 Snowboarding"}) {
            Library.Game g = new Library.Game();
            g.name = n;
            games.add(g);
        }
        T.priv(SearchActivity.class, "rank", games);
        List<String> names = new ArrayList<>();
        for (Library.Game g : games) names.add(g.name);
        T.eq(Arrays.asList("Mario Kart 7", "Mario Kart DS", "1080 Snowboarding", "0004000000030800", "Unmatched file …0AF100", "00040000000EE000 (v2)"),
                names, "real names first in RomM's order, then the IDs in RomM's order");
    }
}
