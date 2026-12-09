package com.yosemite.arcade;

/**
 * HomeFeed's small words: play time as hours and minutes, big numbers with commas. (A region's flag and a language's
 * two capitals are Marks': RegionsAndLanguagesReadTheSameOnEveryScreen.)
 */
public final class PlayTimeAndRegionsReadShort {

    public static void testPlayTime() {
        T.eq("", HomeFeed.duration(0), "never played");
        T.eq("", HomeFeed.duration(59_999), "under a minute says nothing");
        T.eq("1 min", HomeFeed.duration(60_000), "a minute");
        T.eq("59 min", HomeFeed.duration(59 * 60_000L + 59_000), "just under an hour");
        T.eq("1 h", HomeFeed.duration(3_600_000), "an hour on the dot has no minutes");
        T.eq("1 h 12 min", HomeFeed.duration(72 * 60_000L), "hours and minutes");
        T.eq("120 h 5 min", HomeFeed.duration(120 * 3_600_000L + 5 * 60_000L), "hours don't turn into days");
    }

    public static void testCounts() {
        T.eq("592", HomeFeed.num(592), "small");
        T.eq("6,124", HomeFeed.num(6124), "thousands");
        T.eq("1,234,567", HomeFeed.num(1234567), "millions");
    }
}
