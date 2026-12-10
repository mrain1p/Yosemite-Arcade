package com.yosemite.arcade;

import java.util.Calendar;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

/**
 * LibraryFeed.ago / dayTag and BrowseUi.addedTag (the tag on new covers): "today", "yesterday", "3 days ago" go by the
 * calendar day on the TV's clock, not by 24-hour spans: something from 11 pm last night is "yesterday" at 1 am.
 * StreamScreens.when ("Yesterday, 2:32 PM") counts with the same LibraryFeed.calendarDaysAgo; StreamScreens itself
 * can't load here (its colours come from Look, which is Android).
 */
public final class DaysAgoAreCalendarDays {

    /** The moment `daysBack` days before today at this hour of the day, on the TV's clock. */
    private static long at(int daysBack, int hour) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, -daysBack);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, 30);
        return c.getTimeInMillis();
    }

    private interface Body { void run(); }

    /** Runs with the TV's clock in this zone. */
    private static void in(TimeZone zone, Body body) {
        TimeZone was = TimeZone.getDefault();
        try { TimeZone.setDefault(zone); body.run(); } finally { TimeZone.setDefault(was); }
    }

    public static void testTodayAndTonight() {
        in(TimeZone.getTimeZone("UTC"), () -> {
            T.eq("today", LibraryFeed.ago(at(0, 9)), "this morning");
            T.eq("tonight", LibraryFeed.ago(at(0, 19)), "this evening");
            T.eq("Today", LibraryFeed.dayTag(at(0, 9)), "arrived today");
            T.eq(0L, LibraryFeed.calendarDaysAgo(at(0, 9)), "this morning is 0 days ago");
            T.eq("Today", BrowseUi.addedTag(at(0, 9)), "added this morning");
        });
    }

    public static void testYesterdayIsTheDayBeforeHoweverFewHoursAgo() {
        in(TimeZone.getTimeZone("UTC"), () -> {
            T.eq("yesterday", LibraryFeed.ago(at(1, 23)), "late last night");
            T.eq("yesterday", LibraryFeed.ago(at(1, 0)), "early yesterday");
            T.eq("Yesterday", LibraryFeed.dayTag(at(1, 23)), "arrived yesterday");
            T.eq(1L, LibraryFeed.calendarDaysAgo(at(1, 0)), "early yesterday is 1 day ago");
            T.eq("Yesterday", BrowseUi.addedTag(at(1, 23)), "added late last night");
            T.eq(null, BrowseUi.addedTag(at(20, 12)), "added too long ago for a tag");
            T.eq(null, BrowseUi.addedTag(0), "no arrival day");
        });
    }

    public static void testDaysThenWeeks() {
        in(TimeZone.getTimeZone("UTC"), () -> {
            T.eq("2 days ago", LibraryFeed.ago(at(2, 12)), "two days");
            T.eq("6 days ago", LibraryFeed.ago(at(6, 12)), "six days");
            T.eq("last week", LibraryFeed.ago(at(7, 12)), "a week");
            T.eq("last week", LibraryFeed.ago(at(13, 12)), "thirteen days");
            T.eq("2 weeks ago", LibraryFeed.ago(at(14, 12)), "two weeks");
            T.eq("4 weeks ago", LibraryFeed.ago(at(30, 12)), "thirty days");
            String older = LibraryFeed.ago(at(40, 12));
            T.yes(!older.isEmpty() && !older.contains("ago") && !older.contains("week"), "older: a date like Nov 3, was " + older);
        });
    }

    public static void testNeverIsNothing() {
        T.eq("", LibraryFeed.ago(0), "never played");
        T.eq(null, LibraryFeed.dayTag(0), "no arrival day");
    }

    /**
     * Was an app bug until 0.27.1 (after 0.27.16 for "last played" and the tag on new covers). The clocks went
     * forward yesterday at 2 am, so yesterday was 23 hours long. The zone is made up so that this is true on
     * whatever day the test runs.
     */
    public static void testYesterdayIsStillYesterdayAfterTheClocksWentForward() {
        Calendar y = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        y.add(Calendar.HOUR_OF_DAY, 1);           // the made-up zone's clock now: an hour ahead of UTC
        y.add(Calendar.DAY_OF_YEAR, -1);          // its yesterday
        int month = y.get(Calendar.MONTH), day = y.get(Calendar.DAY_OF_MONTH), twoAm = 2 * 60 * 60 * 1000;
        // UTC in winter; summer time starts on yesterday's date at 2 am and ends half a year later
        in(new SimpleTimeZone(0, "Test/ClocksWentForwardYesterday", month, day, 0, twoAm, (month + 6) % 12, 1, 0, twoAm), () -> {
            T.eq("yesterday", LibraryFeed.ago(at(1, 12)), "yesterday noon");
            T.eq("Yesterday", LibraryFeed.dayTag(at(1, 12)), "arrived yesterday");
            T.eq("2 days ago", LibraryFeed.ago(at(2, 12)), "the day before");
            T.eq(1L, LibraryFeed.calendarDaysAgo(at(1, 12)), "yesterday noon is 1 day ago (last played)");
            T.eq("Yesterday", BrowseUi.addedTag(at(1, 12)), "added yesterday noon");
        });
    }
}
