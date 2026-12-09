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
        return total(Library.array(base + "/api/play-sessions?rom_id=" + romId + "&limit=1000"), java.util.Collections.singleton(romId), true);
    }

    /** Your time in these games (ms), -1 when RomM didn't say. Not on the main thread. */
    static long ofGames(String base, Set<Integer> romIds) {
        if (romIds.isEmpty()) return 0;
        return total(Library.array(base + "/api/play-sessions?limit=10000"), romIds, false);
    }
}
