package com.yosemite.arcade;

import android.view.View;

/**
 * 0.27.51 on the TV (2026-12-09): in Settings, Down onto "Are you still playing?" (set to 10 min) focused "30 min",
 * the option nearest the row above. Every row of choices (LibraryUi.seg) now takes focus in on its chosen option.
 */
public class FocusEntersARowOfChoicesOnTheChosenOne {

    public static void testUpOrDownIntoTheRowLandsOnTheChosenOne() {
        T.eq(1, LibraryUi.SegEntry.at(View.FOCUS_DOWN, false, 1, 4), "Down from the row above");
        T.eq(3, LibraryUi.SegEntry.at(View.FOCUS_UP, false, 3, 4), "Up from the row below");
    }

    public static void testInsideTheRowEveryOptionIsReachable() {
        T.eq(-1, LibraryUi.SegEntry.at(View.FOCUS_RIGHT, true, 1, 4), "Right moves along the row");
        T.eq(-1, LibraryUi.SegEntry.at(View.FOCUS_DOWN, true, 1, 4), "Down out of the row: all of them, as before");
    }

    public static void testSidewaysOrNothingChosenIsAsBefore() {
        T.eq(-1, LibraryUi.SegEntry.at(View.FOCUS_RIGHT, false, 1, 4), "from the side: the nearest");
        T.eq(-1, LibraryUi.SegEntry.at(View.FOCUS_DOWN, false, -1, 4), "nothing chosen");
        T.eq(-1, LibraryUi.SegEntry.at(View.FOCUS_DOWN, false, 4, 4), "a choice past the end");
    }
}
