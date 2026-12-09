package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * RomM queries behind the library's redesigned tabs (boards Home, Consoles, Collections): the extra facts a tile
 * shows (year, genre, rating, completion, the day it was added, region and language), recommendations with their
 * reason, anniversaries, a random pick, library numbers, play time and who has been playing for how long.
 * Everything here blocks: call it off the main thread.
 */
final class HomeFeed {
    private HomeFeed() { }

    /** The feed's own small pool, so the library's side queries run side by side without waiting on Library.WORK. */
    static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    /** For what a button press asks (Random game, another random pick): never waits behind the side queries. */
    static final ExecutorService NOW = Executors.newCachedThreadPool();

    // ---- facts about a game that Library.Game doesn't keep ---------------------------------------------------

    static final class Extra {
        long added, released;  // ms (0: unknown)
        int completion = -1;   // your own completion in RomM, -1: not set
        int rating;            // IGDB score 0-100 (0: none)
        String genre = "", players = "", region = "", lang = "", langs = "", shot = "";
        boolean detailed;      // read from the game's own page (/api/roms/{id}), not only a list
        boolean user;          // the answer carried your own data (rom_user): its completion is the current one
    }

    static Extra extra(JSONObject o) {
        Extra x = new Extra();
        if (o == null) return x;
        x.added = StreamScreens.isoTime(RommApi.str(o, "created_at"));
        JSONObject m = o.optJSONObject("metadatum");
        long t = m == null ? 0 : m.optLong("first_release_date");
        if (t > 0 && t < 100_000_000_000L) t *= 1000; // seconds
        JSONObject igdb = o.optJSONObject("igdb_metadata");
        if (t <= 0 && igdb != null) t = igdb.optLong("first_release_date") * 1000;
        x.released = Math.max(0, t);
        JSONArray g = m == null ? null : m.optJSONArray("genres");
        if ((g == null || g.length() == 0) && igdb != null) g = igdb.optJSONArray("genres");
        if (g != null && g.length() > 0) {
            Object first = g.opt(0);
            x.genre = first instanceof JSONObject ? RommApi.str((JSONObject) first, "name") : String.valueOf(first);
            if ("null".equals(x.genre)) x.genre = "";
        }
        double r = igdb == null ? 0 : parse(igdb.optString("total_rating"));
        if (r <= 0 && m != null) {
            double avg = m.optDouble("average_rating", 0);
            if (avg > 0 && avg <= 10) avg *= 10;
            if (avg > 0 && avg <= 100) r = avg;
        }
        x.rating = (int) Math.round(r);
        String pc = m == null ? "" : RommApi.str(m, "player_count");
        JSONObject lb = o.optJSONObject("launchbox_metadata");
        int max = lb == null ? 0 : lb.optInt("max_players");
        if (max > 1) x.players = "Up to " + max + " players";
        else if (max == 1 || "1".equals(pc)) x.players = "1 player";
        else if (!pc.isEmpty()) x.players = pc + " players";
        JSONObject ru = o.optJSONObject("rom_user");
        x.user = ru != null;
        if (ru != null && ru.has("completion") && !ru.isNull("completion")) {
            int c = ru.optInt("completion", -1);
            x.completion = c > 0 ? Math.min(100, c) : -1;
        }
        JSONArray regions = o.optJSONArray("regions"), langs = o.optJSONArray("languages");
        if (regions != null && regions.length() > 0) x.region = regions.optString(0, "");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; langs != null && i < langs.length() && i < 2; i++) {
            String code = langCode(langs.optString(i, ""));
            if (code.isEmpty()) continue;
            if (x.lang.isEmpty()) x.lang = code;
            sb.append(sb.length() > 0 ? " · " : "").append(code);
        }
        if (langs != null && langs.length() > 2) sb.append(" +").append(langs.length() - 2);
        x.langs = sb.toString();
        JSONArray shots = o.optJSONArray("merged_screenshots");
        if (shots == null || shots.length() == 0) shots = o.optJSONArray("path_screenshots");
        if (shots != null && shots.length() > 0) x.shot = shots.optString(0, "");
        return x;
    }

    private static double parse(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    /** "English" or "En" or "en" -> "EN". */
    static String langCode(String v) {
        v = v == null ? "" : v.trim();
        if (v.isEmpty() || "null".equals(v)) return "";
        return (v.length() >= 2 ? v.substring(0, 2) : v).toUpperCase(Locale.ROOT);
    }

    /** A region's flag (regional indicator letters), a globe for World / Asia, "" when there's none. */
    static String flag(String region) {
        String low = region == null ? "" : region.trim().toLowerCase(Locale.ROOT);
        if (low.isEmpty()) return "";
        if (low.equals("world")) return "🌍";
        if (low.equals("asia")) return "🌏";
        String[][] f = {{"usa", "US"}, {"us", "US"}, {"europe", "EU"}, {"eu", "EU"}, {"japan", "JP"}, {"jp", "JP"}, {"australia", "AU"},
                {"brazil", "BR"}, {"canada", "CA"}, {"china", "CN"}, {"france", "FR"}, {"germany", "DE"}, {"italy", "IT"},
                {"korea", "KR"}, {"netherlands", "NL"}, {"spain", "ES"}, {"sweden", "SE"}, {"uk", "GB"}, {"united kingdom", "GB"},
                {"russia", "RU"}, {"taiwan", "TW"}, {"hong kong", "HK"}, {"mexico", "MX"}, {"poland", "PL"}, {"portugal", "PT"}};
        for (String[] e : f) if (e[0].equals(low)) {
            return new String(Character.toChars(0x1F1E6 + e[1].charAt(0) - 'A')) + new String(Character.toChars(0x1F1E6 + e[1].charAt(1) - 'A'));
        }
        return "";
    }

    /** What a detailed read adds to what a list gave. */
    static void fill(Extra into, Extra from) {
        if (into == null || from == null) return;
        if (from.added > 0) into.added = from.added;
        if (from.released > 0) into.released = from.released;
        if (from.completion >= 0) into.completion = from.completion;
        if (from.rating > 0) into.rating = from.rating;
        if (!from.genre.isEmpty()) into.genre = from.genre;
        if (!from.players.isEmpty()) into.players = from.players;
        if (!from.region.isEmpty()) into.region = from.region;
        if (!from.lang.isEmpty()) { into.lang = from.lang; into.langs = from.langs; }
        if (!from.shot.isEmpty()) into.shot = from.shot;
        into.detailed |= from.detailed;
    }

    // ---- lists of games --------------------------------------------------------------------------------------

    static final class Page {
        final List<Library.Game> games = new ArrayList<>();
        int total = -1;
        boolean ok;
    }

    /** A games query (a list or RomM's paged answer) with each game's extra facts; [BIOS] files left out. */
    static Page page(String url, Map<Integer, Extra> extras) {
        Page p = new Page();
        String body = RommApi.text(extras == null ? url : RommApi.withProviders(url)); // extra() reads IGDB's and LaunchBox's own
        if (body == null) return p;
        p.ok = true;
        JSONArray a = null;
        try {
            Object v = new org.json.JSONTokener(body).nextValue();
            if (v instanceof JSONArray) a = (JSONArray) v;
            else if (v instanceof JSONObject) {
                a = ((JSONObject) v).optJSONArray("items");
                p.total = ((JSONObject) v).optInt("total", -1);
            }
        } catch (Exception ignored) { }
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Library.Game g = Library.Game.listed(o, url);
            if (g.name.regionMatches(true, 0, "[BIOS]", 0, 6)) continue;
            p.games.add(g);
            if (extras != null) extras.put(g.id, extraOf(o, g));
        }
        return p;
    }

    /**
     * The extra facts for the copy a tile shows. When the list stood the tile for another copy than the one RomM sent
     * (Versions), the game's own facts (genre, score, players, picture) are the same, but the sent copy's region,
     * languages and your completion are not the shown one's: its region is the preferred one, the rest unknown.
     */
    static Extra extraOf(JSONObject o, Library.Game shown) {
        Extra x = extra(o);
        if (o == null || shown == null || shown.id == o.optInt("id")) return x;
        x.region = Versions.region == null ? "" : Versions.region;
        x.lang = "";
        x.langs = "";
        x.completion = -1;
        x.user = false;
        return x;
    }

    // ---- one game, read in full (cached) ---------------------------------------------------------------------

    static final class Detail {
        Library.Game game;
        Extra extra;
        JSONArray saves, states; // your in-game saves and save states (the start word: resumes)
    }

    private static final Map<Integer, Detail> DETAIL = new ConcurrentHashMap<>();

    /** Another server or another person (Who): what is kept by game id here was theirs. */
    static void forgetAll() { gen++; DETAIL.clear(); LAST_PLAYED.clear(); MISSED.clear(); RESUMES.clear(); PLAYED.clear(); }

    /** Counts forgetAll: an answer asked for before it (the last server's, the last person's) is not kept (CL-D2). */
    private static volatile int gen;

    static Detail cachedDetail(int id) { return DETAIL.get(id); }

    private static final Map<Integer, Long> LAST_PLAYED = new ConcurrentHashMap<>();

    /** A game seen in a fresh list: played again since its page and play time were read -> read them again. */
    static void seen(Library.Game g) {
        if (g == null || g.lastPlayed <= 0) return;
        Long was = LAST_PLAYED.put(g.id, g.lastPlayed);
        if (was != null && was != g.lastPlayed) {
            DETAIL.remove(g.id);
            RESUMES.remove(g.id);
            PLAYED.remove(g.id);
        }
    }

    /** The games whose full read failed the last time it was asked (until one works). */
    private static final java.util.Set<Integer> MISSED = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());

    /** RomM couldn't give this game's full read the last time it was asked: a cover waiting for it gives up (its stand-in). */
    static boolean detailMissed(int id) { return MISSED.contains(id); }

    static Detail detail(String base, int id) {
        Detail d = DETAIL.get(id);
        if (d != null) return d;
        final int asked = gen;
        JSONObject o = Library.json(base + "/api/roms/" + id);
        if (o == null || o.optInt("id") <= 0) { MISSED.add(id); return null; }
        MISSED.remove(id);
        d = new Detail();
        d.game = Library.Game.from(o);
        d.extra = extra(o);
        d.extra.detailed = true;
        d.saves = o.optJSONArray("user_saves");
        d.states = o.optJSONArray("user_states");
        if (asked == gen) DETAIL.put(id, d);
        return d;
    }

    // ---- Resume or Play: the game page's rule (GameData.resumes) wherever a game is started from a list ----------

    private static final Map<Integer, Boolean> RESUMES = new ConcurrentHashMap<>();

    /** Whether starting this game continues something (null: not known yet). */
    static Boolean cachedResumes(int id) { return RESUMES.get(id); }

    /**
     * Resume only with a save state or an in-game save to continue, never for "played before" (every quit files an
     * archive, often only a save state's copy): the game page's word for it. Blocking (its page, then the tails of
     * its newest save archives, both cached); null when its page can't be read.
     */
    static Boolean resumes(String base, int id) {
        Boolean r = RESUMES.get(id);
        if (r != null) return r;
        final int asked = gen;
        Detail d = detail(base, id);
        if (d == null) return null;
        boolean state = d.states != null && d.states.length() > 0;
        // (one bare save alone may be the core's empty one: read like the archives)
        boolean bare = SaveArchives.anyChangedBare(d.saves), archives = SaveArchives.anyArchive(d.saves) || SaveArchives.anyBare(d.saves);
        SaveArchives.Overview read = null;
        if (!state && !bare && archives) {
            try { read = SaveArchives.overview(base, d.saves, d.states, RESUME_READ, 5); } catch (RuntimeException ignored) { }
        }
        r = GameData.resumes(state, bare, archives, read);
        if (asked == gen) RESUMES.put(id, r);
        return r;
    }

    /** How many of a game's newest save archives a list reads to tell an in-game save from a state's copy. */
    private static final int RESUME_READ = 12;

    /** The word on a button that starts this game from a list: Resume until known otherwise, then the page's. */
    static String startWord(int id) {
        Boolean r = RESUMES.get(id);
        return r == null || r ? "Resume" : "Play";
    }

    // ---- play time ---------------------------------------------------------------------------------------------

    private static final Map<Integer, Long> PLAYED = new ConcurrentHashMap<>();

    static long cachedPlayMs(int id) {
        Long v = PLAYED.get(id);
        return v == null ? -1 : v;
    }

    /** Your time in a game: RomM's play sessions added up. -1 when RomM didn't say. */
    static long playMs(String base, int id) {
        final int asked = gen;
        JSONArray a = Library.array(base + "/api/play-sessions?rom_id=" + id + "&limit=1000");
        if (a == null) return -1;
        long sum = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) sum += Math.max(0, o.optLong("duration_ms"));
        }
        if (asked == gen) PLAYED.put(id, sum);
        return sum;
    }

    /** "1 h 12 min", "25 min", "" for nothing. */
    static String duration(long ms) {
        if (ms < 60_000) return "";
        long min = ms / 60_000, h = min / 60;
        if (h == 0) return min + " min";
        return h + " h" + (min % 60 > 0 ? " " + (min % 60) + " min" : "");
    }

    // ---- recommendations ---------------------------------------------------------------------------------------

    static final class Rec {
        Library.Game game;
        Extra extra;
        String reason = "", seed = "";
        int seedId;
    }

    /** RomM's "Because you played" list (RomM 5.5): games, why, and the game that pulled each one in. */
    static List<Rec> recommendations(String base, int limit) {
        List<Rec> out = new ArrayList<>();
        JSONArray a = Library.array(base + "/api/recommendations?limit=" + limit);
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            JSONObject rom = o.optJSONObject("rom");
            if (rom == null && o.has("name")) rom = o;
            if (rom == null || rom.optInt("id") <= 0) continue;
            Rec r = new Rec();
            // one per game, as a grouped list: the preferred copy when RomM sends the game's others with it
            r.game = Library.Game.listed(rom, Library.GROUPED);
            if (r.game.name.regionMatches(true, 0, "[BIOS]", 0, 6)) continue;
            r.extra = extraOf(rom, r.game);
            r.seedId = o.optInt("seed_rom_id");
            r.seed = RommApi.str(o, "seed_rom_name");
            JSONArray why = o.optJSONArray("reasons");
            JSONObject first = why == null ? null : why.optJSONObject(0);
            r.reason = reason(first == null ? "" : RommApi.str(first, "facet"), first == null ? "" : RommApi.str(first, "value"), r.seed);
            out.add(r);
        }
        return out;
    }

    /** One plain line for a recommendation's first reason. */
    static String reason(String facet, String value, String seed) {
        boolean v = value != null && !value.isEmpty();
        switch (facet == null ? "" : facet) {
            case "franchise": case "collection": return v ? "Same series: " + value : "Same series";
            case "developer": return v ? "Made by " + value : seed.isEmpty() ? "Same team" : "Same team as " + seed;
            case "publisher": return v ? "Published by " + value : "Same publisher";
            case "company": return v ? "From " + value : "Same makers";
            case "genre": return v ? "Also " + value.toLowerCase(Locale.US) : "Same kind of game";
            case "theme": return v ? "Also about " + value.toLowerCase(Locale.US) : "Same theme";
            case "keyword": return v ? "Also has " + value.toLowerCase(Locale.US) : "Much in common";
            case "perspective": return v ? "Also " + value.toLowerCase(Locale.US) : "Same view";
            case "game_mode": return v ? "Also " + value.toLowerCase(Locale.US) : "Plays the same way";
            case "platform": return v ? "Also on " + value : "Same console";
            case "decade": return v ? "Also from the " + value : "Same years";
            case "igdb": return seed.isEmpty() ? "Similar, says IGDB" : "Players of " + seed + " also loved it";
            case "top_rated": return "Top rated";
            default: return seed.isEmpty() ? "" : "Because you played " + seed;
        }
    }

    // ---- anniversaries + random pick -----------------------------------------------------------------------------

    /** Games and the extra facts read with them (each call its own, so nothing is shared with a caller that gave up). */
    static final class Found {
        final List<Library.Game> games = new ArrayList<>();
        final Map<Integer, Extra> extras = new HashMap<>();
    }

    /** Games released in the days around today, in earlier years (oldest first). */
    static Found anniversaries(String base) {
        Calendar c = Calendar.getInstance();
        int year = c.get(Calendar.YEAR);
        c.add(Calendar.DAY_OF_YEAR, -3);
        StringBuilder q = new StringBuilder(base).append("/api/roms?limit=40&").append(Library.GROUPED)
                .append("&released_before_year=").append(year);
        for (int i = 0; i < 7; i++) {
            q.append("&released_days=").append(c.get(Calendar.MONTH) + 1).append('-').append(c.get(Calendar.DAY_OF_MONTH));
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        Map<Integer, Extra> got = new HashMap<>();
        Page p = page(q.toString(), got);
        List<Library.Game> out = Library.oneEach(p.games);
        // only games really released around today (a RomM that doesn't know released_days answers with any games)
        for (int i = out.size() - 1; i >= 0; i--) {
            Extra x = got.get(out.get(i).id);
            if (x == null || x.released <= 0 || !nearToday(x.released, 3) || yearsAgo(x.released) <= 0) out.remove(i);
        }
        final Map<Integer, Extra> x = got;
        Collections.sort(out, (a, b) -> Long.compare(x.get(a.id).released, x.get(b.id).released));
        // one tile per title: a game ported to many consoles (1942 on MSX, C64, CPC...) would fill the row with copies
        java.util.Set<String> names = new java.util.HashSet<>();
        for (java.util.Iterator<Library.Game> it = out.iterator(); it.hasNext(); )
            if (!names.add(it.next().name.trim().toLowerCase(java.util.Locale.ROOT))) it.remove();
        Found f = new Found();
        f.games.addAll(out);
        f.extras.putAll(got);
        return f;
    }

    /** The release day (UTC, as RomM stores it) falls within `days` of today's day of the year. */
    static boolean nearToday(long released, int days) {
        Calendar then = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        then.setTimeInMillis(released);
        Calendar now = Calendar.getInstance();
        for (int d = -days; d <= days; d++) {
            Calendar c = (Calendar) now.clone();
            c.add(Calendar.DAY_OF_YEAR, d);
            if (c.get(Calendar.MONTH) == then.get(Calendar.MONTH) && c.get(Calendar.DAY_OF_MONTH) == then.get(Calendar.DAY_OF_MONTH)) return true;
        }
        return false;
    }

    // ---- what you played on each console -------------------------------------------------------------------

    /** Per console slug: how many of its games you played, and the last one. */
    static final class PlayedBy {
        final Map<String, Integer> count = new HashMap<>();
        final Map<String, Library.Game> last = new HashMap<>();
        boolean ok;
    }

    static PlayedBy playedBy(String base) {
        PlayedBy p = new PlayedBy();
        Page pg = page(base + "/api/roms?last_played=true&order_by=last_played&order_dir=desc&limit=500", null);
        p.ok = pg.ok;
        for (Library.Game g : Library.oneEach(pg.games)) {
            if (g.lastPlayed <= 0 || g.platform.isEmpty()) continue;
            Integer n = p.count.get(g.platform);
            p.count.put(g.platform, n == null ? 1 : n + 1);
            if (!p.last.containsKey(g.platform)) p.last.put(g.platform, g);
        }
        return p;
    }

    /** How many years ago (by the calendar year) a game came out; 0 when unknown. */
    static int yearsAgo(long released) {
        if (released <= 0) return 0;
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        then.setTimeInMillis(released);
        return now.get(Calendar.YEAR) - then.get(Calendar.YEAR);
    }

    /** RomM's random game (optionally from one query: platform_ids=.., collection_id=.., ...). Null when none. */
    static Detail random(String base, String query) {
        String body = RommApi.text(base + "/api/roms/random" + (query == null || query.isEmpty() ? "" : "?" + query));
        if (body == null) return null;
        try {
            Object v = new org.json.JSONTokener(body).nextValue();
            JSONObject o = v instanceof JSONObject ? (JSONObject) v : v instanceof JSONArray ? ((JSONArray) v).optJSONObject(0) : null;
            if (o != null && o.optJSONObject("rom") != null) o = o.optJSONObject("rom");
            if (o == null || o.optInt("id") <= 0) return null;
            Detail d = new Detail();
            d.game = Library.Game.from(o);
            d.extra = extra(o);
            return d;
        } catch (Exception e) { return null; }
    }

    // ---- library numbers -------------------------------------------------------------------------------------------

    /** {games, consoles} from RomM's stats (-1 each when it didn't answer). */
    static int[] stats(String base) {
        JSONObject o = Library.json(base + "/api/stats");
        if (o == null) return new int[]{-1, -1};
        return new int[]{o.optInt("ROMS", -1), o.optInt("PLATFORMS", -1)};
    }

    /** One kind of RomM's automatic collections: how many there are, and the biggest few names. */
    static final class Kind {
        int count = -1;
        final List<String> names = new ArrayList<>();
    }

    static Kind kind(String base, String type) {
        Kind k = new Kind();
        JSONArray a = Library.array(base + "/api/collections/virtual?type=" + type + "&limit=10000");
        if (a == null) return k;
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optInt("rom_count") > 0) list.add(o);
        }
        k.count = list.size();
        Collections.sort(list, (x, y) -> y.optInt("rom_count") - x.optInt("rom_count"));
        for (int i = 0; i < list.size() && k.names.size() < 4; i++) k.names.add(list.get(i).optString("name"));
        return k;
    }

    /** A new, empty collection of yours (RomM: private until you share it). The reply, or null without an answer. */
    static RommApi.Reply makeCollection(String base, String name) {
        Map<String, String> f = new java.util.LinkedHashMap<>();
        f.put("name", name.length() > 100 ? name.substring(0, 100) : name);
        f.put("description", "");
        return RommApi.form(base + "/api/collections", f);
    }

    // ---- people ------------------------------------------------------------------------------------------------------

    /** When each person's game started (RomM's activity), into p.since; keeps values already known. */
    static void since(String base, List<LibraryActivity.Playing> people) {
        if (people == null || people.isEmpty()) return;
        JSONArray a = Library.array(base + "/api/activity");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            long t = StreamScreens.isoTime(RommApi.str(o, "started_at"));
            if (t <= 0) continue;
            String who = RommApi.str(o, "username");
            int rom = o.optInt("rom_id");
            for (LibraryActivity.Playing p : people) {
                if (p.romId == rom && p.host.equalsIgnoreCase(who) && (p.since <= 0 || t < p.since)) p.since = t;
            }
        }
    }

    // ---- words ---------------------------------------------------------------------------------------------------------

    /** "tonight", "yesterday", "2 days ago", "last week", "Nov 3". */
    static String ago(long t) {
        if (t <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        long days = calendarDaysAgo(t);
        if (days <= 0) return c.get(Calendar.HOUR_OF_DAY) >= 18 ? "tonight" : "today";
        if (days == 1) return "yesterday";
        if (days < 7) return days + " days ago";
        if (days < 14) return "last week";
        if (days < 31) return (days / 7) + " weeks ago";
        return new java.text.SimpleDateFormat("MMM d", Locale.getDefault()).format(c.getTime());
    }

    /** The day a game arrived, as a tag: "Today", "Yesterday", "Tue", "Nov 30". */
    static String dayTag(long t) {
        if (t <= 0) return null;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        long days = calendarDaysAgo(t);
        if (days <= 0) return "Today";
        if (days == 1) return "Yesterday";
        if (days < 7) return new java.text.SimpleDateFormat("EEE", Locale.getDefault()).format(c.getTime());
        return new java.text.SimpleDateFormat("MMM d", Locale.getDefault()).format(c.getTime());
    }

    /**
     * Calendar days from moment t to now on the TV's clock (0 today, 1 yesterday, negative ahead). A day is 23 or
     * 25 hours long when the clocks change: round, don't cut. Every "today / yesterday" in the app goes through here.
     */
    static long calendarDaysAgo(long t) {
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance();
        then.setTimeInMillis(t);
        return Math.round((day(now) - day(then)) / 86_400_000.0);
    }

    private static long day(Calendar c) {
        Calendar d = (Calendar) c.clone();
        d.set(Calendar.HOUR_OF_DAY, 0);
        d.set(Calendar.MINUTE, 0);
        d.set(Calendar.SECOND, 0);
        d.set(Calendar.MILLISECOND, 0);
        return d.getTimeInMillis();
    }

    /** "1,234". */
    static String num(int n) {
        return String.format(Locale.US, "%,d", n);
    }
}
