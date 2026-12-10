package com.yosemite.arcade;

/**
 * LibraryFeed's small words: play time as hours and minutes, big numbers with commas. (A region's flag and a language's
 * two capitals are Marks': RegionsAndLanguagesReadTheSameOnEveryScreen.)
 */
public final class PlayTimeAndRegionsReadShort {

    public static void testPlayTime() {
        T.eq("", LibraryFeed.duration(0), "never played");
        T.eq("", LibraryFeed.duration(59_999), "under a minute says nothing");
        T.eq("1 min", LibraryFeed.duration(60_000), "a minute");
        T.eq("59 min", LibraryFeed.duration(59 * 60_000L + 59_000), "just under an hour");
        T.eq("1 h", LibraryFeed.duration(3_600_000), "an hour on the dot has no minutes");
        T.eq("1 h 12 min", LibraryFeed.duration(72 * 60_000L), "hours and minutes");
        T.eq("120 h 5 min", LibraryFeed.duration(120 * 3_600_000L + 5 * 60_000L), "hours don't turn into days");
    }

    public static void testCounts() {
        T.eq("592", LibraryFeed.num(592), "small");
        T.eq("6,124", LibraryFeed.num(6124), "thousands");
        T.eq("1,234,567", LibraryFeed.num(1234567), "millions");
    }
}
