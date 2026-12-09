package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * LetterGrid's letters, the same on a console's games and on a list of collections: where each letter starts, and
 * which letter the selected tile is under.
 */
public final class TheLetterSliderJumpsToEachLettersFirstTile {

    private static int letter(char c) { return BrowseUi.LETTERS.indexOf(c); }

    public static void testANameListStartsEachLetterOnce() {
        int[] at = LetterGrid.firstOf(Arrays.asList("Zelda", "1942", "Mario", "metroid", "Zork"));
        T.eq(0, at[letter('Z')], "the first Z in the order shown (biggest first is in no order)");
        T.eq(1, at[0], "a digit goes under #");
        T.eq(2, at[letter('M')], "M once, whatever the case");
        T.eq(-1, at[letter('A')], "no A");
    }

    public static void testRommsIndexKeepsEachLettersEarliestStart() {
        Map<String, Integer> idx = new HashMap<>();
        idx.put("a", 0);
        idx.put("A", 4);
        idx.put("1", 9);
        idx.put("!", 7);
        idx.put("B", 12);
        idx.put("", 3);
        int[] at = LetterGrid.fromIndex(idx);
        T.eq(0, at[letter('A')], "a and A are one letter, its earliest start");
        T.eq(7, at[0], "anything else is #, its earliest start");
        T.eq(12, at[letter('B')], "B");
        T.eq(-1, at[letter('C')], "no C");
    }

    public static void testATileIsUnderTheLatestLetterBeforeIt() {
        int[] at = new int[BrowseUi.LETTERS.length()];
        Arrays.fill(at, -1);
        at[0] = 0;
        at[letter('A')] = 3;
        at[letter('C')] = 10;
        T.eq(0, LetterGrid.letterAt(at, 2), "# until A starts");
        T.eq(letter('A'), LetterGrid.letterAt(at, 3), "A from its first tile");
        T.eq(letter('A'), LetterGrid.letterAt(at, 9), "still A (no B)");
        T.eq(letter('C'), LetterGrid.letterAt(at, 400), "C to the end");
        Arrays.fill(at, -1);
        at[letter('D')] = 5;
        T.eq(-1, LetterGrid.letterAt(at, 2), "before any letter: none");
    }
}
