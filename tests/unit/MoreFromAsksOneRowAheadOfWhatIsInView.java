package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A game page's More rows are asked for as you go (MoreRows.toAsk): Recommended and the row under it come with the
 * page; each further row is asked for when the row above it comes into view, one row ahead, never all at once. A row
 * with no other games is left out and the next one counts as "the row below". A row that got no answer says so and is
 * asked again only when it comes back into view (MoreRows.askAgain), never in a loop while the server is down.
 */
public class MoreFromAsksOneRowAheadOfWhatIsInView {

    private static final int W = MoreRows.WAIT, A = MoreRows.ASKING, S = MoreRows.SHOWN, E = MoreRows.EMPTY, F = MoreRows.FAILED;

    private static List<Integer> ask(int seen, int... state) { return MoreRows.toAsk(state, seen); }

    public static void testThePageOpensWithRecommendedAndTheRowUnderIt() {
        T.eq(Collections.singletonList(1), ask(-1, S, W, W, W), "Recommended is there: only the row under it");
        T.eq(Arrays.asList(0, 1), ask(-1, W, W, W, W), "no Recommended: the first row and the one under it");
    }

    public static void testNothingMoreUntilTheRowAboveComesIntoView() {
        T.eq(Collections.emptyList(), ask(-1, S, S, W, W), "row 1 is there but not seen: row 2 waits");
        T.eq(Collections.emptyList(), ask(0, S, A, W, W), "row 1 still on its way: nothing else");
        T.eq(Collections.singletonList(2), ask(1, S, S, W, W), "row 1 in view: row 2");
        T.eq(Collections.emptyList(), ask(1, S, S, A, W), "and only that one");
    }

    public static void testAnEmptyRowIsSkipped() {
        T.eq(Collections.singletonList(2), ask(-1, S, E, W, W), "row 1 had no other games: row 2 is the next");
        T.eq(Collections.singletonList(4), ask(1, S, S, E, E, W), "past every empty one");
        T.eq(Collections.emptyList(), ask(1, S, S, E, E), "the end");
    }

    public static void testAFailedRowIsNotAskedByTheNextStep() {
        T.eq(Collections.emptyList(), ask(-1, S, F, W), "row 1 failed but is not in view: nothing");
        T.eq(Collections.singletonList(2), ask(1, S, F, W), "row 1 (failed) came into view: the one under it");
    }

    public static void testAFailedRowIsAskedAgainOnlyComingBackIntoView() {
        T.yes(MoreRows.askAgain(F, false, true), "out of view, now in");
        T.no(MoreRows.askAgain(F, true, true), "it stayed in view: not again and again");
        T.no(MoreRows.askAgain(F, true, false), "going out of view");
        T.no(MoreRows.askAgain(S, false, true), "a row with games is never asked again");
    }
}
