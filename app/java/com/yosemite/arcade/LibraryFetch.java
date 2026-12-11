package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;

/**
 * What the library shows, asked of RomM (not on the main thread): the consoles and their counts, your
 * collections and RomM's automatic ones, and the game rows (recently played, favorites, new), which may come late and
 * are merged in; a refresh keeps the rows a slow or failed query didn't answer.
 */
final class LibraryFetch {

    private final LibraryActivity a;

    LibraryFetch(LibraryActivity a) { this.a = a; }

    LibraryActivity.Data fetch(Store.Server s) {
        a.why = "no answer from the server's addresses";
        String base = Library.base(s);
        if (base == null) return null;
        a.why = "the consoles list didn't arrive from " + base;
        LibraryActivity.Data d = new LibraryActivity.Data();
        d.serverId = s.id;
        d.base = base;
        int me = Library.status(base + "/api/users/me");
        if (me == 401 || me == 403) { d.needsSignIn = true; return d; }
        Profiles.sync(a, s, base); // whoever RomM says is signed in is this TV's current profile
        // this device's own sign-in follows its web sign-in (approved when it has none, dropped when it is another
        // person's): once per web sign-in per run, nothing asked without one (a TV with a code sign-in only)
        final android.content.Context app = a.getApplicationContext();
        Work.SLOW.execute(() -> { if (Auth.ensureToken(app, s, base)) Profiles.sync(app, s, base); });
        d.streamed = Library.streamed(base);
        // The game rows (recently played, favorites, new, automatic collections) come from RomM's big games query.
        // Right after a game was played RomM can take minutes over it, and the whole library used to wait
        // ("Loading your library..." for ever). They're asked for on the side: here in time, they're part of this
        // answer; late, the library shows without them and they're filled in when they arrive.
        Future<LibraryActivity.Data> rows = Work.SLOW.submit(() -> rows(base));

        d.playing.addAll(Presence.everyone(base));
        // consoles: the ones you played (most recent first), then the rest by game count
        JSONArray pa = Library.array(base + "/api/platforms");
        if (pa == null) return null;
        List<LibraryActivity.Console> all = new ArrayList<>();
        for (int i = 0; i < pa.length(); i++) {
            JSONObject o = pa.optJSONObject(i);
            if (o == null || o.optInt("rom_count") <= 0) continue;
            LibraryActivity.Console c = new LibraryActivity.Console();
            c.id = o.optInt("id");
            c.slug = o.optString("slug");
            c.count = c.files = o.optInt("rom_count");
            String n = o.isNull("custom_name") ? "" : o.optString("custom_name", "");
            if (n.isEmpty()) n = o.optString("display_name", o.optString("name", c.slug));
            c.name = n;
            c.streamed = d.streamed.contains(c.slug);
            all.add(c);
        }
        // games, not files (RomM counts each version and disk): kept numbers now, the rest follow on the side.
        // They go to the answer on screen only (main thread): this d is still being filled here, and picks up
        // whatever arrived meanwhile from GameCounts.known when it is put on screen (keptCounts).
        final String sid = s.id;
        GameCounts.fill(a, sid, base, all, got -> {
            if (!Ui.alive(a) || a.data == null || !sid.equals(a.data.serverId)) return; // (made again: the new one has them)
            for (LibraryActivity.Console c : a.data.byCount) { Integer n = got.get(c.id); if (n != null) c.count = n; }
            a.renderLater();
        });
        Collections.sort(all, (a, b) -> b.count - a.count);
        d.byCount.addAll(all);
        d.consoles.addAll(all);
        d.profile = Profiles.activeId(a, sid); // after Profiles.sync: who RomM says this library is
        String kept = LibraryActivity.playedKey(sid, d.profile);
        d.playedKept = kept == null ? null : LibraryActivity.playedFrom(a.consolePart.playedPrefs().getString(kept, null)); // Home's consoles in their order from the start

        // collections: yours (Favorites first: its way in when Home's Favorites row is hidden) + smart,
        // then RomM's automatic ones by type
        final Object favs = Favorites.now(); // (an answer after a switch is learnt into the last one's)
        JSONArray mine = Library.array(base + "/api/collections");
        if (mine != null) for (int i = 0; i < mine.length(); i++) {
            JSONObject o = mine.optJSONObject(i);
            if (o == null || o.optBoolean("is_virtual")) continue;
            if (o.optBoolean("is_favorite")) Favorites.learn(favs, s, o); // hearts on covers follow this
            LibraryActivity.Coll c = coll(o, "collection_id=");
            if (c == null) continue;
            if (o.optBoolean("is_favorite")) { c.favorite = true; d.mine.add(0, c); }
            else d.mine.add(c);
        }
        JSONArray smart = Library.array(base + "/api/collections/smart");
        if (smart != null) for (int i = 0; i < smart.length(); i++) {
            LibraryActivity.Coll c = coll(smart.optJSONObject(i), "smart_collection_id=");
            if (c != null) { c.smart = true; d.mine.add(c); }
        }
        try { merge(d, rows.get(2500, java.util.concurrent.TimeUnit.MILLISECONDS)); }
        catch (java.util.concurrent.TimeoutException slow) { d.rowsLater = rows; }
        catch (Exception failed) { d.missed.addAll(ROWS); }
        return d;
    }

    /** The part of the library that depends on RomM's games query. Blocking; may take long. */
    private static LibraryActivity.Data rows(String base) {
        long t0 = System.currentTimeMillis();
        LibraryActivity.Data d = new LibraryActivity.Data();
        String r = base + "/api/roms?";
        LibraryFeed.Page played = LibraryFeed.page(r + LibraryFeed.playedFirst("") + "&limit=30", d.extras);
        if (!played.ok) d.missed.add("played");
        d.played.addAll(Library.oneEach(played.games));
        for (int i = d.played.size() - 1; i >= 0; i--) if (d.played.get(i).lastPlayed == 0) d.played.remove(i);
        // a RomM that ignored the "played" filter answered with every game: then its total isn't the played count
        d.playedTotal = played.total > 0 && allPlayed(played.games) ? played.total : d.played.size();
        long t1 = System.currentTimeMillis();
        LibraryFeed.Page fav = LibraryFeed.page(r + "favorite=true&order_by=name&order_dir=asc&limit=20", d.extras);
        if (!fav.ok) d.missed.add("favorites");
        d.favorites.addAll(fav.games);
        d.favTotal = fav.total;
        long t2 = System.currentTimeMillis();
        LibraryFeed.Page added = LibraryFeed.page(r + "order_by=created_at&order_dir=desc&limit=20&" + Library.GROUPED, d.extras);
        if (!added.ok) d.missed.add("added");
        d.added.addAll(Library.once(added.games));
        d.addedTotal = added.total;
        long t3 = System.currentTimeMillis();
        for (String type : new String[]{"mode", "franchise", "genre"}) {
            int n = virtual(base, type, "mode".equals(type) ? 6 : 12, "mode".equals(type) ? d.modes : "franchise".equals(type) ? d.franchises : d.genres);
            if (n < 0) d.missed.add(type); else d.totals.put(type, n);
        }
        long t4 = System.currentTimeMillis();
        if (t4 - t0 > 4000) android.util.Log.w("ArcadeTV", "Library: RomM was slow with the game rows: played " + (t1 - t0)
                + " ms, favorites " + (t2 - t1) + " ms, new " + (t3 - t2) + " ms, automatic collections " + (t4 - t3) + " ms");
        return d;
    }

    private static boolean allPlayed(List<Library.Game> games) {
        for (Library.Game g : games) if (g.lastPlayed <= 0) return false;
        return true;
    }

    /** The game rows, by name: each is its own RomM query and can fail on its own. */
    static final List<String> ROWS = java.util.Arrays.asList("played", "favorites", "added", "mode", "franchise", "genre");

    /**
     * Puts the game rows into the library's data, and the consoles you played first. A row RomM didn't answer for
     * is left as it is in d (a failed query never empties a row that was showing). Main thread, or before d is shared.
     */
    static void merge(LibraryActivity.Data d, LibraryActivity.Data rows) {
        if (rows == null) return;
        Set<String> got = new HashSet<>(ROWS);
        got.removeAll(rows.missed);
        copy(d, rows, got);
        if (rows != d) {
            d.extras.putAll(rows.extras);
            d.missed.clear();
            d.missed.addAll(rows.missed);
        }
        order(d);
    }

    /** Copies the named game rows from one library's data into another. */
    static void copy(LibraryActivity.Data d, LibraryActivity.Data from, Set<String> which) {
        if (from == d) return;
        if (which.contains("played")) { d.played.clear(); d.played.addAll(from.played); d.playedTotal = from.playedTotal; }
        if (which.contains("favorites")) { d.favorites.clear(); d.favorites.addAll(from.favorites); d.favTotal = from.favTotal; }
        if (which.contains("added")) { d.added.clear(); d.added.addAll(from.added); d.addedTotal = from.addedTotal; }
        if (which.contains("mode")) { d.modes.clear(); d.modes.addAll(from.modes); }
        if (which.contains("franchise")) { d.franchises.clear(); d.franchises.addAll(from.franchises); }
        if (which.contains("genre")) { d.genres.clear(); d.genres.addAll(from.genres); }
        for (String type : new String[]{"mode", "franchise", "genre"}) {
            if (!which.contains(type)) continue;
            Integer n = from.totals.get(type);
            if (n == null) d.totals.remove(type); else d.totals.put(type, n);
        }
        for (Library.Game g : d.played) { LibraryFeed.Extra e = from.extras.get(g.id); if (e != null && !d.extras.containsKey(g.id)) d.extras.put(g.id, e); }
        for (Library.Game g : d.favorites) { LibraryFeed.Extra e = from.extras.get(g.id); if (e != null && !d.extras.containsKey(g.id)) d.extras.put(g.id, e); }
        for (Library.Game g : d.added) { LibraryFeed.Extra e = from.extras.get(g.id); if (e != null && !d.extras.containsKey(g.id)) d.extras.put(g.id, e); }
    }

    /** The consoles you played first, then the rest by size. */
    static void order(LibraryActivity.Data d) {
        Map<String, LibraryActivity.Console> bySlug = new HashMap<>();
        for (LibraryActivity.Console c : d.byCount) bySlug.put(c.slug, c);
        Set<String> order = new LinkedHashSet<>();
        for (Library.Game g : d.played) if (g.lastPlayed > 0 && bySlug.containsKey(g.platform)) order.add(g.platform);
        d.consoles.clear();
        for (String slug : order) d.consoles.add(bySlug.get(slug));
        for (LibraryActivity.Console c : d.byCount) if (!order.contains(c.slug)) d.consoles.add(c);
    }

    /** The biggest automatic collections of one kind into the list; returns how many there are in all. */
    private static int virtual(String base, String type, int max, List<LibraryActivity.Coll> into) {
        List<JSONObject> list = LibraryFeed.virtual(base, type);
        if (list == null) return -1;
        Collections.sort(list, (x, y) -> y.optInt("rom_count") - x.optInt("rom_count"));
        for (JSONObject o : list) {
            if (into.size() >= max) break;
            LibraryActivity.Coll c = coll(o, "virtual_collection_id=");
            if (c != null) into.add(c);
        }
        return list.size();
    }

    private static LibraryActivity.Coll coll(JSONObject o, String key) {
        if (o == null || o.optInt("rom_count") <= 0) return null;
        LibraryActivity.Coll c = new LibraryActivity.Coll();
        c.name = o.optString("name");
        c.count = o.optInt("rom_count");
        c.query = key + Library.enc(o.optString("id"));
        c.smart = o.optBoolean("is_smart");
        String own = o.isNull("path_cover_large") ? "" : o.optString("path_cover_large", "");
        if (own.isEmpty() && !o.isNull("path_cover_small")) own = o.optString("path_cover_small", "");
        c.cover = own;
        c.covers.addAll(CollectionsActivity.distinctCovers(o, 4)); // each picture once
        // RomM fills the collection's own picture from its first games when you gave it none: that's the mosaic's job
        if (!c.cover.isEmpty() && c.covers.contains(c.cover)) c.cover = "";
        return c;
    }
}
