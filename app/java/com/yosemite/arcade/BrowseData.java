package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * RomM queries of the browse screens (console page, games grid). All blocking: never on the main thread.
 */
final class BrowseData {
    private BrowseData() { }

    /** A game and RomM's answer for it (for the tags: score, players, when it was added). */
    static final class Hit {
        final Library.Game g;
        final JSONObject o;

        Hit(Library.Game g, JSONObject o) { this.g = g; this.o = o; }
    }

    /** A page of games plus the total RomM counted. */
    static final class Page {
        final List<Hit> hits = new ArrayList<>();
        int total = -1;
        boolean ok;
    }

    static Page page(String url) {
        Page p = new Page();
        JSONObject r = Library.json(url);
        JSONArray a = null;
        if (r != null) {
            p.ok = true;
            a = r.optJSONArray("items");
            p.total = r.optInt("total", -1);
        } else {
            a = Library.array(url);
            p.ok = a != null;
        }
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Library.Game g = Library.Game.from(o);
            if (g.name.regionMatches(true, 0, "[BIOS]", 0, 6)) continue; // a console's system file, not a game
            p.hits.add(new Hit(g, o));
        }
        if (p.total < 0) p.total = p.hits.size();
        return p;
    }

    /** How many games match (RomM's total), or -1. */
    static int total(String url) {
        JSONObject r = Library.json(url + (url.contains("?") ? "&" : "?") + "limit=1");
        return r == null ? -1 : r.optInt("total", -1);
    }

    /** RomM's console: family_name, category, display_name, ... (null when it doesn't answer). */
    static JSONObject platform(String base, int id) {
        return id <= 0 ? null : Library.json(base + "/api/platforms/" + id);
    }

    /** The stream container of a console in RomM's stream config (supports_live_states, label, ...), or null. */
    static JSONObject container(String base, String slug) {
        JSONObject sc = Library.json(base + "/api/streaming/config");
        JSONArray cont = sc == null ? null : sc.optJSONArray("containers");
        if (cont != null) for (int i = 0; i < cont.length(); i++) {
            JSONObject o = cont.optJSONObject(i);
            if (o != null && slug.equals(o.optString("platform"))) return o;
        }
        return null;
    }

    /** The values RomM lists for one filter of these games (with_filter_values): genres, player_counts, ... */
    static List<String[]> filterValues(String base, String query, String key) {
        List<String[]> out = new ArrayList<>();
        JSONObject r = Library.json(base + "/api/roms?" + query + "&limit=1&with_filter_values=true");
        JSONObject fv = r == null ? null : r.optJSONObject("filter_values");
        JSONArray a = fv == null ? null : fv.optJSONArray(key);
        if (a != null) for (int i = 0; i < a.length(); i++) {
            Object v = a.opt(i);
            String name = null;
            int count = -1;
            if (v instanceof JSONObject) {
                JSONObject o = (JSONObject) v;
                name = o.optString("name", o.optString("value", ""));
                count = o.optInt("count", o.optInt("rom_count", -1));
            } else if (v != null && v != JSONObject.NULL) {
                name = String.valueOf(v);
            }
            if (name != null && !name.trim().isEmpty() && !"null".equals(name)) out.add(new String[]{name.trim(), String.valueOf(count)});
        }
        return out;
    }

    /** RomM's player counts of these games: the ones for 2 or more players (multi) or for one (solo). */
    static String playersQuery(String base, String query, boolean multi) {
        List<String[]> vals = filterValues(base, query, "player_counts");
        StringBuilder q = new StringBuilder();
        for (String[] v : vals) {
            boolean one = v[0].equals("1");
            if (multi != one) q.append("&player_counts=").append(Library.enc(v[0]));
        }
        if (q.length() == 0) {
            if (multi) return "&player_counts=" + Library.enc("-"); // RomM knows of none: nothing matches
            return "&player_counts=1";
        }
        return q.append("&player_counts_logic=any").toString();
    }

    /** Genres of these games, biggest first: {name, count}. Asks RomM for the counts it doesn't give (up to `max`). */
    static List<String[]> genres(String base, String query, int max) {
        List<String[]> g = filterValues(base, query, "genres");
        List<String[]> out = new ArrayList<>();
        for (String[] v : g) {
            if (out.size() >= max) break;
            int n = Integer.parseInt(v[1]);
            if (n < 0) n = total(base + "/api/roms?" + query + "&genres=" + Library.enc(v[0]));
            if (n > 0) out.add(new String[]{v[0], String.valueOf(n)});
        }
        Collections.sort(out, (x, y) -> Integer.parseInt(y[1]) - Integer.parseInt(x[1]));
        return out;
    }

    /** All the genres RomM knows for these games (for "18 genres on this console"). */
    static int genreCount(String base, String query) {
        return filterValues(base, query, "genres").size();
    }

    /** Hours you played these games (RomM's play sessions), or -1 when RomM doesn't say. */
    static double hours(String base, Set<Integer> romIds) {
        if (romIds.isEmpty()) return 0;
        JSONArray a = Library.array(base + "/api/play-sessions?limit=10000");
        if (a == null) return -1;
        double sec = 0;
        boolean any = false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject s = a.optJSONObject(i);
            if (s == null || !romIds.contains(s.optInt("rom_id"))) continue;
            double d = -1;
            if (s.has("duration_ms")) d = s.optDouble("duration_ms", -1) / 1000.0;
            else if (s.has("duration_seconds")) d = s.optDouble("duration_seconds", -1);
            else if (s.has("duration")) d = s.optDouble("duration", -1);
            else {
                long st = StreamScreens.isoTime(s.optString("start_time", s.optString("started_at", "")));
                long en = StreamScreens.isoTime(s.optString("end_time", s.optString("ended_at", "")));
                if (st > 0 && en > st) d = (en - st) / 1000.0;
            }
            if (d > 0) { sec += d; any = true; }
        }
        return any ? sec / 3600.0 : (a.length() == 0 ? 0 : -1);
    }

    /** Ids of the games you played of a query (theirs and their other versions'). */
    static Set<Integer> playedIds(String base, String query) {
        Set<Integer> ids = new HashSet<>();
        JSONArray a = Library.array(base + "/api/roms?" + query + "&last_played=true&limit=1000");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            ids.add(o.optInt("id"));
            JSONArray sib = o.optJSONArray("sibling_roms");
            if (sib != null) for (int j = 0; j < sib.length(); j++) {
                JSONObject s = sib.optJSONObject(j);
                if (s != null) ids.add(s.optInt("id"));
            }
        }
        return ids;
    }
}
