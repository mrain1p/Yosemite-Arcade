package com.yosemite.arcade;

import java.util.Arrays;
import java.util.List;

/**
 * The open Party tab is drawn again when people come and go (StreamActivity.peopleChanged). The focus was put back by
 * its place among the focus stops, so a watcher's line added at the top of Seats moved it one row: from "Your camera"
 * to "Your microphone", and the next OK turned the mic on for everyone. It now goes back to the same row by its label
 * (PlayMenu.placeAgain).
 */
public class APartyTabRedrawKeepsTheFocusOnTheSameRow {

    private static List<String> l(String... s) { return Arrays.asList(s); }

    public static void testARowAddedAboveKeepsTheFocusOnTheSameRow() {
        List<String> before = l("Free seat", "Free seat", "Your microphone", "Your camera", "Players & invites", "Others can join");
        List<String> after = l("Jo", "Free seat", "Free seat", "Your microphone", "Your camera", "Players & invites", "Others can join");
        T.eq(4, PlayMenu.placeAgain(after, "Your camera", 0, before.indexOf("Your camera")), "a watcher came: still on Your camera");
    }

    public static void testARowGoneAboveKeepsTheFocusOnTheSameRow() {
        List<String> after = l("Free seat", "Your microphone", "Your camera", "Players & invites", "Others can join");
        T.eq(3, PlayMenu.placeAgain(after, "Players & invites", 0, 5), "a watcher left: still on Players & invites, not Others can join");
    }

    public static void testRowsWithTheSameLabelAreToldApartByOrder() {
        List<String> after = l("Sam", "Free seat", "Free seat", "Your microphone");
        T.eq(2, PlayMenu.placeAgain(after, "Free seat", 1, 1), "the second free seat stays the second");
        T.eq(1, PlayMenu.placeAgain(l("Sam", "Free seat", "Alex", "Your microphone"), "Free seat", 1, 2),
                "that free seat was taken: the one left");
    }

    public static void testARowThatWentLeavesTheFocusAtItsPlace() {
        T.eq(1, PlayMenu.placeAgain(l("Free seat", "Your microphone", "Your camera"), "Jo", 0, 1), "Jo's line went: the same place");
        T.eq(2, PlayMenu.placeAgain(l("Free seat", "Your microphone", "Your camera"), null, 0, 9), "kept inside the list");
        T.eq(-1, PlayMenu.placeAgain(l(), "Your camera", 0, 3), "nothing to focus");
        T.eq(-1, PlayMenu.placeAgain(l("Your camera"), "Your camera", 0, -1), "the focus wasn't in the list");
    }
}
