package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Set;

/**
 * Your play time from RomM's play sessions, read one way on every screen (the game page, Home, a console's page), so
 * the same games add up to the same time everywhere. The JSON is read in thin readers; the rule is plain Java (tests).
 */
final class PlaySessions {

    private PlaySessions() { }

    /** A session longer than a day is a broken record (a session that never ended): it counts nothing. */
    static final long LONGEST_MS = 24L * 3600_000L;

    /**
     * One session's length in ms as RomM wrote it, -1 when it doesn't say: duration_ms, else duration_seconds, else
     * duration (seconds), else its end minus its start. A value that is missing or below zero is passed over (-1).
     */
    static long length(long durationMs, double durationSeconds, double duration, long start, long end) {
        if (durationMs >= 0) return durationMs;
        if (durationSeconds >= 0) return Math.round(durationSeconds * 1000);
        if (duration >= 0) return Math.round(duration * 1000);
        return start > 0 && end > start ? end - start : -1;
    }

    /** What one session adds to a total: its length, or nothing when it has none or is longer than a day. */
    static long counted(long ms) {
        return ms > 0 && ms < LONGEST_MS ? ms : 0;
    }

    /** One session of RomM's list (start_time / end_time, or the older started_at / ended_at). */
    static long length(JSONObject s) {
        return length(number(s, "duration_ms") < 0 ? -1 : Math.round(number(s, "duration_ms")), number(s, "duration_seconds"),
                number(s, "duration"),
                StreamScreens.isoTime(RommApi.str(s, "start_time", RommApi.str(s, "started_at"))),
                StreamScreens.isoTime(RommApi.str(s, "end_time", RommApi.str(s, "ended_at"))));
    }

    private static double number(JSONObject s, String key) {
        return s == null || !s.has(key) || s.isNull(key) ? -1 : s.optDouble(key, -1);
    }

    /**
     * The total ms of a list of sessions (RomM's /api/play-sessions), counting only the sessions of these games.
     * unnamed: whether a session without a rom_id counts (it does in a list asked for one game). -1 when there was
     * no list.
     */
    static long total(JSONArray sessions, Set<Integer> romIds, boolean unnamed) {
        if (sessions == null) return -1;
        long sum = 0;
        for (int i = 0; i < sessions.length(); i++) {
            JSONObject s = sessions.optJSONObject(i);
            if (s == null) continue;
            if (s.has("rom_id") && !s.isNull("rom_id") ? !romIds.contains(s.optInt("rom_id")) : !unnamed) continue;
            sum += counted(length(s));
        }
        return sum;
    }

    /** Your time in one game (ms), -1 when RomM didn't say. Not on the main thread. */
    static long ofGame(String base, int romId) {
        return sum(base, "rom_id=" + romId + "&", java.util.Collections.singleton(romId), true);
    }

    /** Your time in these games (ms), -1 when RomM didn't say. Not on the main thread. */
    static long ofGames(String base, Set<Integer> romIds) {
        if (romIds.isEmpty()) return 0;
        return sum(base, "", romIds, false);
    }

    /**
     * RomM's most sessions in one answer: /api/play-sessions takes limit 1 to 1,000 (PageParams, 5.5.0-beta.3) and
     * answers a bigger one with 422. Up to 0.27.55 a console's page asked for 10,000 at once and never had a total
     * (seen 2026-12-10 on the TV).
     */
    static final int PAGE = 1000;
    /** A stop for a list that never ends: 50,000 sessions. */
    static final int MOST_PAGES = 50;

    /** One page of sessions: how many there were, -1 when RomM didn't answer. */
    interface Page { int read(int offset, int limit); }

    /**
     * Reads every page, newest first, until one comes back short. False when a page didn't come (a part of the list
     * is no total).
     */
    static boolean readAll(Page page) {
        for (int i = 0; i < MOST_PAGES; i++) {
            int got = page.read(i * PAGE, PAGE);
            if (got < 0) return false;
            if (got < PAGE) return true;
        }
        return true;
    }

    private static long sum(String base, String query, Set<Integer> romIds, boolean unnamed) {
        final long[] ms = {0};
        boolean whole = readAll((offset, limit) -> {
            JSONArray one = Library.array(base + "/api/play-sessions?" + query + "limit=" + limit + "&offset=" + offset);
            if (one == null) return -1;
            ms[0] += total(one, romIds, unnamed);
            return one.length();
        });
        return whole ? ms[0] : -1;
    }
}
