package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the game page asks RomM for (worker thread only): the game itself, the save states a stream can start
 * from, your collections, similar games, your play time, other versions and the "More from" lists.
 */
final class GameData {

    String base;
    JSONObject rom;
    boolean streamed;
    final List<JSONObject> states = new ArrayList<>(); // pickable for a stream, newest first
    int autosaveSlot = -1;          // the stream emulator's quick-save slot (RomM keeps that one), -1 unknown
    String emulatorLabel = "";      // "Dolphin", "RetroArch" ... from the stream config
    int favoritesId = -1;
    boolean favorite;
    final List<JSONObject> mine = new ArrayList<>(); // your own collections (not automatic, not smart)
    final List<Library.Game> similar = new ArrayList<>();
    long playedMs = -1;             // total play time from RomM's play sessions, -1 unknown

    private GameData() { }

    /** null: the game couldn't be read. withSimilar: also RomM's similar games (first load only). */
    static GameData load(Store.Server s, int romId, boolean withSimilar) {
        String b = Library.base(s);
        JSONObject r = b == null ? null : Library.json(b + "/api/roms/" + romId);
        if (r == null) return null;
        GameData d = new GameData();
        d.base = b;
        d.rom = r;
        Set<String> streamedSet = Library.streamed(b);
        String slug = r.optString("platform_slug");
        d.streamed = streamedSet.contains(slug);
        if (d.streamed) {
            StreamSession ss = new StreamSession(b, romId);
            int[] ids = ss.resumableStates();
            Set<Integer> ok = new HashSet<>();
            for (int id : ids) ok.add(id);
            JSONArray all = r.optJSONArray("user_states");
            if (all != null) for (int i = 0; i < all.length(); i++) {
                JSONObject st = all.optJSONObject(i);
                if (st != null && ok.contains(st.optInt("id"))) d.states.add(st);
            }
            java.util.Collections.sort(d.states, (x, y) -> Long.compare(when(y), when(x)));
            try {
                ss.loadConfig(slug);
                d.autosaveSlot = ss.autosaveSlot;
                d.emulatorLabel = ss.label == null ? "" : ss.label;
            } catch (Exception ignored) { }
        }
        JSONArray cols = Library.array(b + "/api/collections");
        if (cols != null) for (int i = 0; i < cols.length(); i++) {
            JSONObject c = cols.optJSONObject(i);
            if (c == null) continue;
            if (c.optBoolean("is_favorite")) { d.favoritesId = c.optInt("id"); d.favorite = has(c.optJSONArray("rom_ids"), romId); }
            else if (!c.optBoolean("is_virtual") && !c.optBoolean("is_smart")) d.mine.add(c);
        }
        if (withSimilar) d.similar.addAll(parseList(Library.get(b + "/api/roms/" + romId + "/similar?limit=24"), romId, 24));
        d.playedMs = playTime(b, romId);
        return d;
    }

    static boolean has(JSONArray ids, int id) {
        if (ids == null) return false;
        for (int i = 0; i < ids.length(); i++) if (ids.optInt(i) == id) return true;
        return false;
    }

    static long when(JSONObject st) {
        String t = st.isNull("updated_at") ? st.optString("created_at") : st.optString("updated_at");
        return StreamScreens.isoTime(t);
    }

    /** A list of games (or of {rom: game}, or a page with items / roms); never the game itself. */
    static List<Library.Game> parseList(String body, int skipId, int max) {
        List<Library.Game> out = new ArrayList<>();
        if (body == null) return out;
        try {
            Object v = new org.json.JSONTokener(body).nextValue();
            JSONArray a = v instanceof JSONArray ? (JSONArray) v : v instanceof JSONObject
                    ? ((JSONObject) v).optJSONArray("items") : null;
            if (a == null && v instanceof JSONObject) a = ((JSONObject) v).optJSONArray("roms");
            if (a == null) return out;
            for (int i = 0; i < a.length() && out.size() < max; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                if (!o.has("name") && o.optJSONObject("rom") != null) o = o.optJSONObject("rom");
                if (o.optInt("id") > 0 && o.optInt("id") != skipId && !o.optString("name").isEmpty()) out.add(Library.Game.from(o));
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** A page's "total" (or the list's length); -1 when unknown. */
    static int total(String body) {
        if (body == null) return -1;
        try {
            Object v = new org.json.JSONTokener(body).nextValue();
            if (v instanceof JSONArray) return ((JSONArray) v).length();
            if (v instanceof JSONObject && ((JSONObject) v).has("total")) return ((JSONObject) v).optInt("total", -1);
        } catch (Exception ignored) { }
        return -1;
    }

    /** One "More from" list: games RomM finds with this filter (one tile per game), and how many there are. */
    static final class Shelf {
        final List<Library.Game> games = new ArrayList<>();
        int total = -1;
    }

    static Shelf shelf(String base, String filter, int skipId) {
        Shelf s = new Shelf();
        String body = Library.get(base + "/api/roms?" + filter + "&" + Library.GROUPED + "&limit=9&offset=0&order_by=name&order_dir=asc");
        s.games.addAll(parseList(body, skipId, 8));
        s.total = total(body);
        return s;
    }

    /** Your total time in this game from RomM's play sessions (milliseconds), -1 when RomM doesn't say. */
    static long playTime(String base, int romId) {
        String body = Library.get(base + "/api/play-sessions?rom_id=" + romId + "&limit=500");
        if (body == null) return -1;
        try {
            Object v = new org.json.JSONTokener(body).nextValue();
            JSONArray a = v instanceof JSONArray ? (JSONArray) v : v instanceof JSONObject ? ((JSONObject) v).optJSONArray("items") : null;
            if (a == null) return -1;
            long sum = 0;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                if (o.has("rom_id") && o.optInt("rom_id") != romId) continue;
                long ms = o.optLong("duration_ms", -1);
                if (ms < 0 && o.has("duration_seconds")) ms = o.optLong("duration_seconds") * 1000;
                if (ms < 0 && o.has("duration")) ms = Math.round(o.optDouble("duration", 0) * 1000);
                if (ms < 0) {
                    long st = StreamScreens.isoTime(RommApi.str(o, "start_time")), en = StreamScreens.isoTime(RommApi.str(o, "end_time"));
                    if (st > 0 && en > st) ms = en - st;
                }
                if (ms > 0 && ms < 24L * 3600_000L) sum += ms; // a session longer than a day is a broken record
            }
            return sum;
        } catch (Exception e) {
            return -1;
        }
    }

    /** Other versions with their own details (regions, size, languages); at most max. */
    static List<JSONObject> versions(String base, JSONArray siblings, int max) {
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; siblings != null && i < siblings.length() && out.size() < max; i++) {
            JSONObject o = siblings.optJSONObject(i);
            if (o == null || o.optInt("id") <= 0) continue;
            JSONObject full = Library.json(base + "/api/roms/" + o.optInt("id"));
            out.add(full != null ? full : o);
        }
        return out;
    }

    /** Someone playing this game on the server right now (joinable first), or null. */
    static LibraryActivity.Playing playing(String base, int romId) {
        LibraryActivity.Playing best = null;
        try {
            for (LibraryActivity.Playing p : Presence.everyone(base)) {
                if (p.romId != romId) continue;
                if (p.joinable) return p;
                if (best == null) best = p;
            }
        } catch (Exception ignored) { }
        return best;
    }
}
