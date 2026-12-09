package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;
import java.util.TimeZone;

/**
 * GameFacts: the game page's facts in few words (when it came out, how many play, its files, where it is from, when
 * a save was made), and Home's extras read the same way.
 */
public final class AGamePageSaysItsFactsShort {

    private static final String US = "🇺🇸";

    public static void testWhenItCameOut() {
        T.eq(946_684_800_000L, GameFacts.released(946_684_800L, 0), "RomM's date in seconds");
        T.eq(946_684_800_000L, GameFacts.released(946_684_800_000L, 0), "or already in ms");
        T.eq(946_684_800_000L, GameFacts.released(0, 946_684_800L), "else IGDB's, in seconds");
        T.eq(0L, GameFacts.released(0, 0), "not known");
    }

    public static void testPlayers() {
        T.eq(4, GameFacts.maxPlayers(0, "1-4"), "the top of RomM's count");
        T.eq(2, GameFacts.maxPlayers(2, "1-4"), "LaunchBox's number first");
        T.eq(1, GameFacts.maxPlayers(0, "1"), "one");
        T.eq(0, GameFacts.maxPlayers(0, ""), "not known");
        T.eq("Up to 4 players", GameFacts.players(4, "1-2"), "LaunchBox's number");
        T.eq("1 player", GameFacts.players(0, "1"), "one");
        T.eq("1-2 players", GameFacts.players(0, "1-2"), "RomM's count as written");
        T.eq("", GameFacts.players(0, null), "not known");
    }

    public static void testFilesAndSize() {
        T.eq("1 file · 1.35 GB · .rvz", GameFacts.files(1, (long) (1.35 * (1L << 30)), "RVZ"), "one file");
        T.eq("3 files · 512 MB", GameFacts.files(3, 512L << 20, ""), "no extension");
        T.eq("1 MB", GameFacts.size(10), "never under a megabyte");
        T.eq("", GameFacts.files(0, 0, null), "nothing known");
    }

    public static void testWhereItIsFrom() {
        T.eq(US + " USA · EN", GameFacts.place(Collections.singletonList("USA"), Arrays.asList("English", "French"), UiPrefs.LANG_FLAG), "flag, region, language");
        T.eq("USA · EN", GameFacts.place(Collections.singletonList("USA"), Collections.singletonList("en"), UiPrefs.LANG_ONLY), "no flag when flags are off");
        T.eq("Scandinavia", GameFacts.place(Collections.singletonList("Scandinavia"), Collections.<String>emptyList(), UiPrefs.LANG_FLAG), "no flag: the name alone");
        T.eq("JA", GameFacts.place(Collections.<String>emptyList(), Collections.singletonList("Japanese"), UiPrefs.LANG_FLAG), "a language alone");
        T.eq("", GameFacts.place(Collections.<String>emptyList(), Collections.<String>emptyList(), UiPrefs.LANG_FLAG), "nothing known");
    }

    public static void testTimesToBeat() {
        T.eq("12 h", GameFacts.hours(12 * 3600 + 600), "rounded");
        T.eq("< 1 h", GameFacts.hours(600), "under half an hour");
    }

    public static void testWhenASaveWasMade() {
        TimeZone was = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            long now = 1_796_731_200_000L; // 2026-12-08 12:00 UTC
            long hour = 3_600_000L, day = 24 * hour;
            T.eq("tonight, 8:40 PM", GameFacts.friendly(now + 8 * hour + 40 * 60_000L, false, now), "this evening");
            T.eq("today, 9:00 AM", GameFacts.friendly(now - 3 * hour, false, now), "this morning");
            T.eq("Yesterday, 11:46 PM", GameFacts.friendly(now - 12 * hour - 14 * 60_000L, true, now), "last night, as a tile's first line");
            T.eq("Nov 29, 11:46 AM", GameFacts.friendly(now - 9 * day - 14 * 60_000L, false, now), "earlier this year");
            T.eq("Dec 7, 2025, 12:00 PM", GameFacts.friendly(now - 366 * day, false, now), "another year");
            T.eq("", GameFacts.friendly(0, false, now), "never");
        } finally {
            TimeZone.setDefault(was);
        }
    }
}
