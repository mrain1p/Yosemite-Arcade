package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the Play together screens need besides the hangout and RomM's activity: box art of the games people play,
 * who you are on the server (name, role) and what this TV is called, how long each game has been running, the
 * "good with friends" games, and the inbox (the invites and messages that reached this TV, kept for a day).
 */
final class TogetherData {

    private TogetherData() { }

    // ---- box art of what people play (RomM's activity list has only names) -----------------------------

    /**
     * What is kept of the server in use and its person, all in one object (rule 12): forget() replaces it, so a field
     * added here is forgotten with the rest. A method that reads or writes several takes the reference once; an answer
     * that comes after a switch lands in the object it started with, which nobody reads any more.
     * (FRIENDS and RECENT are not in it: their forget keeps a lookup on its way and the screens waiting for it.)
     */
    private static final class Kept {
        final Map<Integer, Library.Game> GAMES = new ConcurrentHashMap<>();
        final Set<Integer> asking = java.util.Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
        /** rom id -> when RomM last couldn't answer for it (deleted, timed out, server away); asked again after MISSED_MS. */
        final Map<Integer, Long> MISSED = new ConcurrentHashMap<>();
        /** rom id -> most players (LaunchBox's max_players, else the top of the metadata's player_count "1-4"). */
        final Map<Integer, Integer> MAXP = new ConcurrentHashMap<>();
        volatile String myName = "", myRole = "";
        final Map<String, Long> SINCE = new ConcurrentHashMap<>(); // "user|rom" -> started (ms)
    }

    private static volatile Kept kept = new Kept();
    private static volatile int gen; // counts forget()

    /** Another server or another person (Who): the games, the times and the friends kept here were theirs. On the main thread. */
    static void forget() {
        gen++;
        kept = new Kept();
        FRIENDS.forget(); RECENT.forget();
    }
    private static final long MISSED_MS = 60_000;

    /** A game whose details are in (box art, name), or null. */
    static Library.Game game(int romId) { return kept.GAMES.get(romId); }

    /**
     * Fetches the games not known yet; done runs on the main thread when any arrived, or when RomM couldn't answer
     * for one (so a cover can give up waiting and show its stand-in, lookedUp).
     */
    static void art(final Activity a, final String base, List<Integer> ids, final Runnable done) {
        if (base == null) return;
        final Kept k = kept;
        final List<Integer> want = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Integer id : ids) {
            if (id == null || id <= 0 || k.GAMES.containsKey(id)) continue;
            Long missed = k.MISSED.get(id);
            if (missed != null && now - missed < MISSED_MS) continue;
            if (k.asking.add(id)) want.add(id);
        }
        if (want.isEmpty()) return;
        final int asked = gen;
        Work.NET.execute(() -> {
            boolean news = false;
            for (int id : want) {
                JSONObject o = Library.json(base + "/api/roms/" + id);
                k.asking.remove(id);
                if (asked != gen) return; // (another server or person since: not theirs, CL-D2)
                if (o == null) { news |= k.MISSED.put(id, System.currentTimeMillis()) == null; continue; }
                k.MISSED.remove(id);
                k.GAMES.put(id, Library.Game.from(o));
                players(k, o);
                news = true;
            }
            if (news && done != null) a.runOnUiThread(() -> { if (Ui.alive(a)) done.run(); });
        });
    }

    /**
     * Whether the game's details are in, or RomM couldn't give them: until then a spot showing its cover keeps its plain
     * box, then shows the cover or the stand-in (never the stand-in first and the cover a moment later).
     */
    static boolean lookedUp(int romId) {
        final Kept k = kept;
        return romId <= 0 || k.GAMES.containsKey(romId) || k.MISSED.containsKey(romId);
    }

    /**
     * A game's box art into iv (fetched first when it isn't known yet; its stand-in when it has none, or when RomM can't
     * say: name and slug, the stand-in's words then, as the activity list or the invite gave them).
     */
    static void cover(final Activity a, final ImageView iv, final String base, final int romId, final int w, final int h,
                      final String name, final String slug) {
        if (romId <= 0) return;
        final Kept k = kept;
        Library.Game g = k.GAMES.get(romId);
        if (g != null) { Covers.same(a, iv, g, w, h); return; }
        final Runnable shown = () -> {
            final Kept now = kept; // (when the answer is in: what is kept then, as before)
            Library.Game got = now.GAMES.get(romId);
            if (got != null) Covers.same(a, iv, got, w, h);
            else if (now.MISSED.containsKey(romId) && name != null && !name.isEmpty()) iv.setImageDrawable(CoverStandIn.of(a, name, slug, ""));
        };
        if (k.MISSED.containsKey(romId)) shown.run(); // (asked again below once MISSED_MS is over)
        List<Integer> one = new ArrayList<>();
        one.add(romId);
        art(a, base, one, () -> { if (iv.isAttachedToWindow()) shown.run(); });
    }

    // ---- how many can play (the "4P" tags, "up to 4 players") ----------------------------------------------

    /** Reads and keeps a rom's player count; 0 when RomM doesn't know it. */
    static int players(JSONObject rom) { return players(kept, rom); }

    /** players() into what was kept when the rom was asked for. */
    private static int players(Kept k, JSONObject rom) {
        if (rom == null) return 0;
        int max = 0;
        JSONObject lb = rom.optJSONObject("launchbox_metadata");
        if (lb != null) max = lb.optInt("max_players");
        if (max <= 0) {
            JSONObject m = rom.optJSONObject("metadatum");
            String pc = m == null || m.isNull("player_count") ? "" : m.optString("player_count", "");
            java.util.regex.Matcher x = java.util.regex.Pattern.compile("(\\d+)\\D*$").matcher(pc.trim());
            if (x.find()) { try { max = Integer.parseInt(x.group(1)); } catch (Exception ignored) { } }
        }
        int id = rom.optInt("id");
        if (max > 0 && id > 0) k.MAXP.put(id, max);
        return max;
    }

    /** A game's player count when known (0: not known). */
    static int maxPlayers(int romId) {
        Integer n = kept.MAXP.get(romId);
        return n == null ? 0 : n;
    }

    /** Like Library.games, keeping each game's player count. Blocking. */
    static List<Library.Game> games(String url) {
        List<Library.Game> out = gamesOrNull(url);
        return out == null ? new ArrayList<Library.Game>() : out;
    }

    /** The same, null when RomM didn't answer (a timeout isn't "none"). Blocking. */
    static List<Library.Game> gamesOrNull(String url) {
        final Kept k = kept; // (the player counts go into what was kept when asked)
        JSONArray a = Library.array(RommApi.withProviders(url)); // players() reads LaunchBox's max_players first
        if (a == null) return null;
        List<Library.Game> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Library.Game g = Library.Game.listed(o, url);
            if (g.name.regionMatches(true, 0, "[BIOS]", 0, 6)) continue;
            players(k, o);
            out.add(g);
        }
        return out;
    }

    /** Streamed games whose name matches (RomM ranks a search by relevance: no order). Blocking. */
    static List<Library.Game> search(String base, String q) {
        List<Library.Game> out = new ArrayList<>();
        if (base == null || q == null || q.trim().isEmpty()) return out;
        for (Library.Game g : games(base + "/api/roms?search_term=" + Library.enc(q.trim()) + "&" + Library.GROUPED + "&limit=60")) {
            if (Library.isStreamed(g.platform)) out.add(g);
            if (out.size() >= 24) break;
        }
        return out;
    }

    // ---- you ---------------------------------------------------------------------------------------------

    /** Your user name on the server ("" until loadMe has read it). */
    static String myName() { return kept.myName; }

    /** Your user name and role on the server. Blocking. */
    static void loadMe(String base) {
        final Kept k = kept;
        JSONObject o = base == null ? null : Library.json(base + "/api/users/me");
        if (o == null) return;
        k.myName = RommApi.str(o, "username");
        k.myRole = RommApi.str(o, "role");
    }

    /** "Admin", "Editor", "Viewer" (RomM's roles), or "" when unknown. */
    static String roleLabel() {
        String myRole = kept.myRole;
        String r = myRole == null ? "" : myRole.trim();
        if (r.isEmpty()) return "";
        if (r.equalsIgnoreCase("user")) return "Player";
        return Character.toUpperCase(r.charAt(0)) + r.substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** The TV's own name (Android's device name), else its model. */
    static String tvName(Context c) {
        String n = null;
        try { n = android.provider.Settings.Global.getString(c.getContentResolver(), "device_name"); } catch (Exception ignored) { }
        if (n == null || n.trim().isEmpty()) n = android.os.Build.MODEL;
        return n == null ? Device.here(c) : n.trim();
    }

    // ---- how long games have been running ------------------------------------------------------------------

    /** RomM's activity: when each game started. Blocking. */
    static void loadSince(String base) {
        final Kept k = kept;
        JSONArray arr = base == null ? null : Library.array(base + "/api/activity");
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            long t = StreamScreens.isoTime(RommApi.str(o, "started_at"));
            if (t > 0) k.SINCE.put(RommApi.str(o, "username").toLowerCase(java.util.Locale.ROOT) + "|" + o.optInt("rom_id"), t);
        }
    }

    /** How long their game has run: from its own start time when the list brought one, else what was asked before. */
    static String running(LibraryActivity.Playing p) {
        return p.since > 0 ? ago(p.since, false) : running(p.host, p.romId);
    }

    /** "25 min", "1 h 5 min", or "" when unknown. */
    static String running(String user, int romId) {
        Long t = kept.SINCE.get((user == null ? "" : user.toLowerCase(java.util.Locale.ROOT)) + "|" + romId);
        if (t == null) return "";
        return ago(t, false);
    }

    /** "2 min", "1 h" (ago: "2 min ago", "just now"). */
    static String ago(long t, boolean ago) {
        long min = Math.max(0, (System.currentTimeMillis() - t) / 60_000L);
        if (min < 1) return ago ? "just now" : "1 min";
        String s = min < 60 ? min + " min" : min < 24 * 60 ? (min / 60) + " h" + (min % 60 == 0 ? "" : " " + (min % 60) + " min") : (min / (24 * 60)) + " d";
        return ago ? s + " ago" : s;
    }

    // ---- good with friends -------------------------------------------------------------------------------------

    /**
     * Games from RomM's "multiplayer" play-mode collection (the biggest play-mode collection when none is called
     * that), most recently played first. Blocking; empty when RomM has none, null when it didn't answer.
     * These queries can take minutes on RomM: screens use FRIENDS (kept, asked once at a time) instead.
     */
    static List<Library.Game> friends(String base, Set<String> streamed) {
        if (base == null) return null;
        JSONArray a = Library.array(base + "/api/collections/virtual?type=mode&limit=10000");
        if (a == null) return null;
        List<Library.Game> out = new ArrayList<>();
        JSONObject best = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optInt("rom_count") <= 0) continue;
            String n = o.optString("name").toLowerCase(java.util.Locale.ROOT);
            if (n.startsWith("single")) continue;
            boolean multi = n.contains("multi") || n.contains("co-op") || n.contains("coop");
            boolean bestMulti = best != null && best.optString("name").toLowerCase(java.util.Locale.ROOT).contains("multi");
            if (best == null || (multi && !bestMulti) || (multi == bestMulti && o.optInt("rom_count") > best.optInt("rom_count"))) best = o;
        }
        if (best == null) return out;
        String q = "virtual_collection_id=" + Library.enc(best.optString("id"));
        List<Library.Game> all = gamesOrNull(base + "/api/roms?" + q + "&" + Library.GROUPED + "&order_by=last_played&order_dir=desc&limit=80");
        if (all == null) return null;
        for (Library.Game g : all) {
            if (streamed != null && !streamed.contains(g.platform)) continue;
            out.add(g);
            if (out.size() >= 24) break;
        }
        return out;
    }

    /** Your recently played games (as the library's row), null when RomM didn't answer. Blocking. */
    static List<Library.Game> recent(String base) {
        if (base == null) return null;
        List<Library.Game> all = gamesOrNull(base + "/api/roms?order_by=last_played&order_dir=desc&limit=30");
        if (all == null) return null;
        List<Library.Game> out = Library.oneEach(all);
        for (int i = out.size() - 1; i >= 0; i--) if (out.get(i).lastPlayed == 0) out.remove(i);
        return out;
    }

    /** Good with friends (Play together's Host a game, the party's Good for N): kept 10 min, asked once at a time. */
    static final Slow FRIENDS = new Slow(false);
    /** Recently played, for when the library hasn't loaded its rows yet. */
    static final Slow RECENT = new Slow(true);

    /** Slow lookups, one at a time, never holding up Work.NET (messages, who's playing, box art). */
    private static final java.util.concurrent.Executor SLOW = Work.lane("arcade-together", Work.SLOW);
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * A RomM list behind a query that can take minutes: kept for 10 minutes, one lookup at a time, and "RomM didn't
     * answer" told apart from "none". Main thread only (the lookup itself runs on SLOW).
     */
    static final class Slow {
        private static final long KEEP_MS = 10 * 60_000L;
        private final boolean recent;
        /** The last answer (null: none yet). */
        List<Library.Game> games;
        /** The last lookup got no answer and there's nothing older to show. */
        boolean failed;
        private long at;
        private boolean asking;
        private final List<Runnable> waiting = new ArrayList<>();

        Slow(boolean recent) { this.recent = recent; }

        /** (an answer still on its way lands after this: it is at most one lookup old and is asked for again on the next want) */
        void forget() { games = null; failed = false; at = 0; }

        boolean asking() { return asking; }

        /** Asks RomM when there's no fresh answer (base null: found from the server first); done runs after it. */
        void want(final Store.Server s, final String base, Runnable done) {
            if (games != null && System.currentTimeMillis() - at < KEEP_MS) return;
            if (done != null) waiting.add(done);
            if (asking) return;
            asking = true;
            final int asked = gen;
            SLOW.execute(() -> {
                String b = base != null ? base : s == null ? null : Library.base(s);
                final List<Library.Game> got = b == null ? null : recent ? recent(b) : friends(b, null);
                MAIN.post(() -> {
                    asking = false;
                    // forgotten meanwhile (another server, another person): the answer is nobody's here; the screens
                    // waiting are told, and ask for their own (review 2026-12-24, 39)
                    if (asked != gen) { /* dropped */ }
                    else if (got != null) { games = got; at = System.currentTimeMillis(); failed = false; }
                    else failed = games == null; // (an older answer stays; the next screen asks again)
                    List<Runnable> w = new ArrayList<>(waiting);
                    waiting.clear();
                    for (Runnable r : w) r.run();
                });
            });
        }
    }

    // ---- the inbox -----------------------------------------------------------------------------------------------

    /** One invite or message that reached this TV. kind: invite (a game), msg, party (a party invite). */
    static final class Entry {
        String kind = "", from = "", text = "", game = "", platform = "", container = "", host = "", pid = "";
        String hostKey = ""; // a party invite from its host: the host's connection then (RomM named it)
        String link = "";    // kind friend-invite (a friend on another server): the game's invite link
        int romId;
        long at;

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("kind", kind).put("from", from).put("text", text).put("game", game).put("platform", platform)
                        .put("container", container).put("host", host).put("pid", pid).put("hostKey", hostKey).put("rom", romId).put("at", at);
                if (!link.isEmpty()) o.put("link", link);
            } catch (Exception ignored) { }
            return o;
        }

        static Entry from(JSONObject o) {
            Entry e = new Entry();
            e.kind = o.optString("kind");
            e.from = o.optString("from");
            e.text = o.optString("text");
            e.game = o.optString("game");
            e.platform = o.optString("platform");
            e.container = o.optString("container");
            e.host = o.optString("host");
            e.pid = o.optString("pid");
            e.hostKey = o.optString("hostKey");
            e.link = o.optString("link");
            e.romId = o.optInt("rom");
            e.at = o.optLong("at");
            return e;
        }

        /** The invite's game as a joinable entry. */
        LibraryActivity.Playing playing() {
            LibraryActivity.Playing p = new LibraryActivity.Playing();
            p.host = from; // (a game invite's host is who sent it)
            p.game = game;
            p.romId = romId;
            p.platform = platform;
            p.container = container;
            p.joinable = true;
            p.streamed = true;
            return p;
        }
    }

    private static final String KEY = "togetherInbox", SEEN = "togetherSeen";
    private static final long KEEP_MS = 24 * 3600_000L;

    private static SharedPreferences prefs(Context c) { return Prefs.file(c, Prefs.MAIN); }

    /** Keeps an invite / message (main thread). */
    static void record(Context c, Entry e) {
        if (c == null || e == null) return;
        if (e.at <= 0) e.at = System.currentTimeMillis();
        List<Entry> all = inbox(c);
        // the same invite can come twice (the hangout and a RomM notification): keep one, the newest
        for (int i = all.size() - 1; i >= 0; i--) {
            Entry o = all.get(i);
            if (o.kind.equals(e.kind) && o.from.equalsIgnoreCase(e.from) && o.romId == e.romId && o.pid.equals(e.pid)
                    && o.text.equals(e.text) && Math.abs(o.at - e.at) < 10 * 60_000L) all.remove(i);
            else if (replaces(e, o)) all.remove(i);
        }
        all.add(0, e);
        JSONArray out = new JSONArray();
        for (int i = 0; i < all.size() && i < 12; i++) out.put(all.get(i).json());
        prefs(c).edit().putString(KEY, out.toString()).apply();
        Listeners.run(changed);
    }

    /**
     * A new party invite replaces older ones to another party of the same host: a host has one party at a time, so
     * the older one is over (its host's app was closed without a goodbye) and its Join would go nowhere.
     */
    static boolean replaces(Entry fresh, Entry old) {
        if (!"party".equals(fresh.kind) || !"party".equals(old.kind) || fresh.pid.isEmpty() || fresh.pid.equals(old.pid)) return false;
        String a = fresh.host.isEmpty() ? fresh.from : fresh.host, b = old.host.isEmpty() ? old.from : old.host;
        return !a.isEmpty() && a.equalsIgnoreCase(b);
    }

    /** Play together, told when something new reached the inbox (main thread). */
    static final Listeners<Runnable> changed = new Listeners<>();

    /** Newest first, the last day's only. */
    static List<Entry> inbox(Context c) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(KEY, "[]"));
            long now = System.currentTimeMillis();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Entry e = Entry.from(o);
                if (now - e.at < KEEP_MS) out.add(e);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** That party is over: its invites go (main thread). */
    static void partyOver(Context c, String pid) { partyOver(c, pid, null); }

    /**
     * The same on the word of someone whose party we are not in: only an invite to that person's party goes
     * (by: who said the party ended; null: we were in it and know).
     */
    static void partyOver(Context c, String pid, String by) {
        if (c == null || pid == null || pid.isEmpty()) return;
        JSONArray out = new JSONArray();
        boolean any = false;
        for (Entry e : inbox(c)) {
            if (endsWith(e, pid, by)) any = true; else out.put(e.json());
        }
        if (!any) return;
        prefs(c).edit().putString(KEY, out.toString()).apply();
        Listeners.run(changed);
    }

    /** Is this entry an invite to that party, and may the one who says it ended say so (its host)? */
    static boolean endsWith(Entry e, String pid, String by) {
        if (!"party".equals(e.kind) || !pid.equals(e.pid)) return false;
        return by == null || by.equalsIgnoreCase(e.host.isEmpty() ? e.from : e.host);
    }

    static boolean isNew(Context c, Entry e) { return e.at > prefs(c).getLong(SEEN, 0); }

    static void markSeen(Context c) { prefs(c).edit().putLong(SEEN, System.currentTimeMillis()).apply(); }

    /** The messages only (for the Message tile), newest first. */
    static List<Entry> messages(Context c) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : inbox(c)) if ("msg".equals(e.kind)) out.add(e);
        return out;
    }
}
