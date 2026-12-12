package com.yosemite.arcade;

import java.util.Arrays;

/**
 * SaveStates.neighbour: after a save state is deleted from a game's page the focus goes to the one beside it, not to
 * Play / Resume (GameSaves.deleteState, GameActivity.focusElse). TV emulator sitting 2026-12-11: deleting several in a
 * row with OK started the game twice, because the page was drawn again with the focus on Resume.
 */
public final class DeletingASaveStateKeepsTheFocusAmongThem {

    public static void testTheOneAfterItTakesTheFocus() {
        T.eq(20, SaveStates.neighbour(Arrays.asList(30, 20, 10), 30), "the newest deleted: the next one moves into its place");
        T.eq(10, SaveStates.neighbour(Arrays.asList(30, 20, 10), 20), "one in the middle: the one after it");
    }

    public static void testTheLastInTheRowGivesItToTheOneBefore() {
        T.eq(20, SaveStates.neighbour(Arrays.asList(30, 20, 10), 10), "the oldest deleted: the one before it");
    }

    public static void testTheOnlyOneLeavesItToThePage() {
        T.eq(0, SaveStates.neighbour(Arrays.asList(30), 30), "no save state left: Play has the focus");
        T.eq(0, SaveStates.neighbour(Arrays.asList(30, 20), 99), "not in the row: nothing to say");
    }
}
