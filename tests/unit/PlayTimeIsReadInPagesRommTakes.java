package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * PlaySessions.readAll: RomM's /api/play-sessions answers a limit over 1,000 with 422 (5.5.0-beta.3), so a console's
 * play time asked for 10,000 at once and never had a total (seen 2026-12-10). The list is read a page of 1,000 at a
 * time instead, until a page comes back short; a page that doesn't come is no total at all.
 */
public final class PlayTimeIsReadInPagesRommTakes {

    /** A server holding this many sessions, noting each page asked for. */
    private static PlaySessions.Page server(final int sessions, final int failAt, final List<String> asked) {
        return (offset, limit) -> {
            asked.add(offset + "+" + limit);
            if (asked.size() - 1 == failAt) return -1;
            return Math.max(0, Math.min(limit, sessions - offset));
        };
    }

    public static void testNoPageAsksForMoreThanRommGives() {
        T.yes(PlaySessions.PAGE <= 1000, "RomM's limit is at most 1,000");
    }

    public static void testPagesUntilOneComesBackShort() {
        List<String> asked = new ArrayList<>();
        T.yes(PlaySessions.readAll(server(2345, -1, asked)), "the whole list");
        T.eq("[0+1000, 1000+1000, 2000+1000]", asked.toString(), "three pages, the last one short");
    }

    public static void testAFewSessionsAreOnePage() {
        List<String> asked = new ArrayList<>();
        T.yes(PlaySessions.readAll(server(567, -1, asked)), "the whole list");
        T.eq("[0+1000]", asked.toString(), "one page");
    }

    public static void testAFullLastPageAsksOnceMore() {
        List<String> asked = new ArrayList<>();
        T.yes(PlaySessions.readAll(server(2000, -1, asked)), "the whole list");
        T.eq("[0+1000, 1000+1000, 2000+1000]", asked.toString(), "an empty page says the list ended");
    }

    public static void testAMissingPageIsNoTotal() {
        List<String> asked = new ArrayList<>();
        T.no(PlaySessions.readAll(server(2345, 1, asked)), "the second page didn't come");
        T.eq("[0+1000, 1000+1000]", asked.toString(), "nothing asked after it");
    }

    public static void testAListThatNeverEndsStops() {
        List<String> asked = new ArrayList<>();
        T.yes(PlaySessions.readAll(server(Integer.MAX_VALUE, -1, asked)), "stops");
        T.eq(PlaySessions.MOST_PAGES, asked.size(), "at the stop");
    }
}
