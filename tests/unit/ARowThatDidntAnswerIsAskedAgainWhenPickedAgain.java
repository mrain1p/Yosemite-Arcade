package com.yosemite.arcade;

/**
 * A game page's More from row whose read failed says "Your server didn't answer. Pick this row again to try once
 * more." (GameMore.fillMore). Picking that same row again asks again; picking the row already shown, when it showed
 * games, does nothing; another row always fills. Until 0.27.86 the same row did nothing, so the words were never kept.
 */
public class ARowThatDidntAnswerIsAskedAgainWhenPickedAgain {

    public static void testTheSameRowAfterAFailureAsksAgain() {
        T.yes(GameMore.pickFills(1, 1, true), "the failed row, picked again, fills again");
    }

    public static void testTheSameRowThatShowsGamesDoesNothing() {
        T.yes(!GameMore.pickFills(1, 1, false), "the row in view, with its games, is left as it is");
    }

    public static void testAnotherRowAlwaysFills() {
        T.yes(GameMore.pickFills(0, 1, false), "another row");
        T.yes(GameMore.pickFills(0, 1, true), "another row after a failure");
    }
}
