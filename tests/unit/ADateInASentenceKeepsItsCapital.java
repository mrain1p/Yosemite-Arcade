package com.yosemite.arcade;

/**
 * StreamActivity.lower: a time from StreamScreens.when inside a sentence ("... is still running on your console (since
 * ...)", "Continuing from your save state of ..."). Only the day word goes small; a month keeps its capital. It read
 * "since dec 12, 1:19 PM" (review 2026-12-12 X1).
 */
public final class ADateInASentenceKeepsItsCapital {

    public static void testTheDayWordsGoSmall() {
        T.eq("today, 8:40 PM", StreamActivity.lower("Today, 8:40 PM"), "today");
        T.eq("yesterday, 8:40 PM", StreamActivity.lower("Yesterday, 8:40 PM"), "yesterday");
        T.eq("last night, 11:05 PM", StreamActivity.lower("Last night, 11:05 PM"), "last night");
    }

    public static void testAMonthKeepsItsCapital() {
        T.eq("Dec 12, 1:19 PM", StreamActivity.lower("Dec 12, 1:19 PM"), "a date from another day");
    }

    public static void testNothingIsNothing() {
        T.eq("", StreamActivity.lower(""), "empty");
        T.eq("", StreamActivity.lower(null), "none");
    }
}
