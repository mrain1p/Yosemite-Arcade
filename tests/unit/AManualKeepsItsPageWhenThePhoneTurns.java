package com.yosemite.arcade;

/**
 * Phone mode, the manual by finger: upright it shows one page at a time, sideways (and on a TV) the cover alone and
 * then two pages side by side (ManualActivity.spreadCount / firstOf / spreadOf), and a turn keeps the page you were
 * on. A swipe across turns, a move up and down or a short one doesn't (Device.swipeStep).
 */
public class AManualKeepsItsPageWhenThePhoneTurns {
    public static void testTheBookletIsTheCoverThenPairs() {
        T.eq(1, ManualActivity.spreadCount(1, false), "one page: one spread");
        T.eq(3, ManualActivity.spreadCount(5, false), "cover, 2-3, 4-5");
        T.eq(3, ManualActivity.spreadCount(4, false), "cover, 2-3, 4 alone");
        T.eq(0, ManualActivity.firstOf(0, false), "the cover");
        T.eq(1, ManualActivity.firstOf(1, false), "pages 2 and 3 start at index 1");
        T.eq(3, ManualActivity.firstOf(2, false), "pages 4 and 5 start at index 3");
    }

    public static void testUprightIsOnePageEach() {
        T.eq(5, ManualActivity.spreadCount(5, true), "five pages, five steps");
        T.eq(1, ManualActivity.spreadCount(0, true), "never none");
        T.eq(4, ManualActivity.firstOf(4, true), "step 4 is page index 4");
    }

    public static void testATurnKeepsThePage() {
        for (int p = 0; p < 9; p++) {
            int wide = ManualActivity.spreadOf(p, false);
            int first = ManualActivity.firstOf(wide, false);
            T.yes(first == p || first + 1 == p, "page " + p + " is in the spread a turn sideways shows");
            T.eq(p, ManualActivity.firstOf(ManualActivity.spreadOf(p, true), true), "page " + p + " upright");
        }
        // sideways on pages 4-5 (spread 2), turned upright: page 4 (index 3)
        T.eq(3, ManualActivity.spreadOf(ManualActivity.firstOf(2, false), true), "upright starts at the spread's first page");
    }

    public static void testASwipeAcrossTurnsAndNothingElseDoes() {
        T.eq(1, Device.swipeStep(-200, 10, 100), "to the left: the next one");
        T.eq(-1, Device.swipeStep(200, -10, 100), "to the right: the one before");
        T.eq(0, Device.swipeStep(-60, 0, 100), "too short");
        T.eq(0, Device.swipeStep(-200, 180, 100), "more down than across");
    }
}
