package com.yosemite.arcade;

import java.util.Arrays;
import java.util.List;

/**
 * SearchActivity.fitConsoles: the Console control beside Filters shows the consoles that fit; the rest go under
 * More. Consoles that didn't fit were once dropped with nothing on screen saying so.
 */
public final class ConsolesThatDontFitGoUnderMore {

    public static void testEverythingFitsNoRoomKeptForMore() {
        List<Integer> fit = SearchActivity.fitConsoles(300, new float[]{100, 100, 100}, -1, 80);
        T.eq(Arrays.asList(0, 1, 2), fit, "exactly full: all three, More not needed");
    }

    public static void testOneLeftOutKeepsRoomForMore() {
        // 4 x 100 in 350: without More three fit; with More's 80 kept only two do
        List<Integer> fit = SearchActivity.fitConsoles(350, new float[]{100, 100, 100, 100}, -1, 80);
        T.eq(Arrays.asList(0, 1), fit, "two shown, two under More");
    }

    public static void testThePickedConsoleIsAlwaysShown() {
        List<Integer> fit = SearchActivity.fitConsoles(250, new float[]{100, 100, 100, 100, 120}, 4, 20);
        T.yes(fit.contains(4), "the picked one, last and widest, is in");
        T.eq(Arrays.asList(0, 4), fit, "its room comes first, then the others in order while they fit");
    }

    public static void testANarrowOneAfterAWideOneStillFits() {
        List<Integer> fit = SearchActivity.fitConsoles(260, new float[]{100, 200, 60, 90}, -1, 50);
        T.eq(Arrays.asList(0, 2), fit, "the 200 is skipped, the 60 after it fits, the 90 doesn't (More's 50 kept)");
    }

    public static void testNoConsoles() {
        T.eq(Arrays.<Integer>asList(), SearchActivity.fitConsoles(300, new float[0], -1, 80), "nothing to show");
    }
}
