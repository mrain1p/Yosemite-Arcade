package com.yosemite.arcade;

/**
 * HomeFeed's small words: play time as hours and minutes, big numbers with commas, a region as its flag and a
 * language as two capitals (the line under a cover).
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

    public static void testLanguages() {
        T.eq("EN", HomeFeed.langCode("English"), "a full name");
        T.eq("EN", HomeFeed.langCode("en"), "a code");
        T.eq("JA", HomeFeed.langCode(" Ja "), "spaces around");
        T.eq("", HomeFeed.langCode("null"), "JSON null as text");
        T.eq("", HomeFeed.langCode(null), "nothing");
    }

    public static void testRegions() {
        T.eq("\uD83C\uDDFA\uD83C\uDDF8", HomeFeed.flag("USA"), "USA is the US flag (regional letters U + S)");
        T.eq(HomeFeed.flag("usa"), HomeFeed.flag(" US "), "either spelling");
        T.eq("\uD83C\uDDEF\uD83C\uDDF5", HomeFeed.flag("Japan"), "Japan");
        T.eq("\uD83C\uDDEC\uD83C\uDDE7", HomeFeed.flag("UK"), "the UK's flag is GB");
        T.eq("\uD83C\uDF0D", HomeFeed.flag("World"), "a globe for World");
        T.eq("", HomeFeed.flag("Atlantis"), "an unknown region has none");
        T.eq("", HomeFeed.flag(null), "nothing");
    }
}
