package com.yosemite.arcade;

import android.app.Activity;
import android.content.DialogInterface;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Search's Filters (board "Search", dialog "Filters"): Playable here (on by default), Players, Your games, Genre,
 * Region, and a Clear all button. Every one is a RomM filter on /api/roms. OK on a line changes it in place (the dialog stays
 * up); Genre and Region open a list of the values RomM knows. Also the console list RomM's ids come from.
 */
final class SearchFilters {

    static final String[] PLAYERS = {"Any", "1 player", "2+ players"};
    static final String[] YOURS = {"Any", "Favorites", "Played", "Never played", "Has save states"};
    private static final String[] YOURS_HINT = {"", "favorites", "played", "never played", "with save states"};
    private static final String[] YOURS_PARAM = {"", "favorite=true", "last_played=true", "last_played=false", "has_states=true"};

    boolean playable = true;
    int players, yours;
    String genre, region;

    /** Changed by the dialog: the screen searches again. */
    interface Changed { void changed(); }

    // ---- what RomM offers (one answer per server, kept while the app runs) --------------------------------------

    /**
     * What is kept of the server in use and its person, all in one object (rule 12): forget() replaces it, so a field
     * added here is forgotten with the rest. A method that reads or writes several takes the reference once; an answer
     * that comes after a switch lands in the object it started with, which nobody reads any more.
     */
    private static final class Kept {
        volatile String valuesBase;
        volatile List<String> genres = Collections.emptyList(), regions = Collections.emptyList(),
                playerCounts = Collections.emptyList();
        volatile boolean valuesLoaded;
        volatile long valuesAt, platformsAt;
        // ---- consoles: RomM ids by slug (read and written under PLATFORMS_LOCK)
        final Map<String, Integer> PLATFORM_IDS = new HashMap<>();
        volatile String platformsBase;
        volatile int libraryTotal;
    }

    private static volatile Kept kept = new Kept();
    /** Held while the consoles are read: one read at a time. (Never by forget: it would wait out a request on the main thread.) */
    private static final Object PLATFORMS_LOCK = new Object();

    /** How long the kept values and consoles are taken as they are: after that they are read again (a console added on the server). */
    private static final long FRESH_MS = 5 * 60_000L;
    /**
     * Another server or another person (Who): read again at the next search. On the main thread, so it only replaces
     * the object: a read of the consoles under way finishes into the one it started with.
     */
    static void forget() {
        // (the values go too: kept, Filters listed the last server's genres until this one answered, for good when it didn't)
        kept = new Kept();
    }
    private static boolean fresh(long at) { long age = android.os.SystemClock.elapsedRealtime() - at; return age >= 0 && age < FRESH_MS; }

    /**
     * True when base is an address of the server in use (Auth: the one home for that). A read asked for on one
     * server and carried out after a switch has the last server's address: what it brings is not kept as this one's.
     */
    private static boolean inUse(String base) { return base != null && Auth.ours(base); }

    /**
     * RomM's genre / region / player-count values for the whole library: the console page's own reader
     * (BrowseData.filterValues: /api/roms/filter-values, else a games list's filter_values). Not on the main thread.
     */
    static void loadValues(String base) {
        final Kept k = kept;
        if (!inUse(base) || (k.valuesLoaded && base.equals(k.valuesBase) && fresh(k.valuesAt))) return;
        JSONObject o = BrowseData.filterValues(base, Library.GROUPED);
        if (o == null) return; // (no answer: what was read before stays)
        k.valuesAt = android.os.SystemClock.elapsedRealtime();
        k.genres = names(o.opt("genres"));
        k.regions = names(o.opt("regions"));
        k.playerCounts = names(o.opt("player_counts"));
        k.valuesBase = base;
        k.valuesLoaded = true;
    }

    /** A list of strings, or of objects with a name / value: tolerant of how RomM writes it. */
    private static List<String> names(Object v) {
        List<String> out = new ArrayList<>();
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int i = 0; i < a.length(); i++) {
                Object e = a.opt(i);
                String s = null;
                if (e instanceof JSONObject) {
                    JSONObject j = (JSONObject) e;
                    s = !RommApi.str(j, "name").isEmpty() ? RommApi.str(j, "name") : RommApi.str(j, "value");
                } else if (e != null && e != JSONObject.NULL) s = String.valueOf(e);
                if (s != null && !s.trim().isEmpty() && !out.contains(s.trim())) out.add(s.trim());
            }
        } else if (v instanceof JSONObject) {
            JSONArray keys = ((JSONObject) v).names();
            if (keys != null) for (int i = 0; i < keys.length(); i++) out.add(keys.optString(i));
        }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    // ---- consoles: RomM ids by slug ---------------------------------------------------------------------------

    /** Console slug -> RomM id, from the library's data or /api/platforms. Not on the main thread. */
    static Map<String, Integer> platforms(String base) {
        synchronized (PLATFORMS_LOCK) {
            final Kept k = kept;
            boolean held = base != null && base.equals(k.platformsBase) && !k.PLATFORM_IDS.isEmpty();
            if (held && fresh(k.platformsAt)) return new HashMap<>(k.PLATFORM_IDS);
            Map<String, Integer> got = new HashMap<>();
            int total = 0;
            LibraryActivity.Data d = LibraryActivity.lastData();
            if (d != null && !d.byCount.isEmpty()) {
                for (LibraryActivity.Console c : d.byCount) { got.put(c.slug, c.id); total += c.count; }
            } else if (base != null) {
                JSONArray a = RommApi.array(base + "/api/platforms");
                if (a != null) for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    got.put(o.optString("slug"), o.optInt("id"));
                    total += o.optInt("rom_count");
                }
            }
            // (kept only as the server in use's: the caller still gets what was read, for its own question)
            if (!got.isEmpty() && (base == null || inUse(base))) {
                k.PLATFORM_IDS.clear();
                k.PLATFORM_IDS.putAll(got);
                k.platformsBase = base;
                k.libraryTotal = total;
                k.platformsAt = android.os.SystemClock.elapsedRealtime();
            } else if (held) return new HashMap<>(k.PLATFORM_IDS); // (no answer: what was read before stays)
            return got;
        }
    }

    /** How many games the library holds (0 until known). */
    static int libraryTotal() {
        int total = kept.libraryTotal;
        if (total > 0) return total;
        LibraryActivity.Data d = LibraryActivity.lastData();
        int n = 0;
        if (d != null) for (LibraryActivity.Console c : d.byCount) n += c.count;
        return n;
    }

    /**
     * How many games the consoles that play here hold (streamed or on this device, as Consoles' Playable filter counts
     * them); the whole library's while that isn't known yet.
     */
    static int playableTotal() {
        LibraryActivity.Data d = LibraryActivity.lastData();
        if (d == null || d.byCount.isEmpty() || !Library.streamsKnown()) return libraryTotal();
        int n = 0;
        for (LibraryActivity.Console c : d.byCount) if (c.streamed || Library.worksOnThisTv(c.slug)) n += c.count;
        return n > 0 ? n : libraryTotal();
    }

    // ---- the query --------------------------------------------------------------------------------------------

    /**
     * The filter part of /api/roms (no console): players, your games, genre, region. Playable here is a console
     * list, added by platformParam().
     */
    String params() {
        StringBuilder q = new StringBuilder();
        if (players > 0) {
            List<String> vals = new ArrayList<>();
            for (String v : kept.playerCounts) {
                boolean one = v.trim().equals("1");
                if (players == 1 ? one : !one) vals.add(v);
            }
            if (vals.isEmpty()) {
                if (players == 1) vals.add("1");
                else Collections.addAll(vals, "2", "1-2", "1-3", "1-4", "2-4", "1-6", "1-8", "2-8");
            }
            for (String v : vals) q.append("&player_counts=").append(Library.enc(v));
            q.append("&player_counts_logic=any"); // any of these counts, not all of them at once
        }
        if (yours > 0) q.append('&').append(YOURS_PARAM[yours]);
        if (genre != null) q.append("&genres=").append(Library.enc(genre));
        if (region != null) q.append("&regions=").append(Library.enc(region));
        return q.toString();
    }

    /**
     * platform_ids for one console (id > 0), else for every playable console when Playable here is on. While the
     * server's stream list is unknown (it couldn't be read) nothing is filtered: streamed games would vanish.
     */
    String platformParam(int consoleId, Map<String, Integer> ids) {
        if (consoleId > 0) return "&platform_ids=" + consoleId;
        if (!playable || ids == null || ids.isEmpty() || !Library.streamsKnown()) return "";
        List<Integer> plays = new ArrayList<>();
        for (Map.Entry<String, Integer> e : ids.entrySet()) {
            if (Library.isStreamed(e.getKey()) || Library.worksOnThisTv(e.getKey())) plays.add(e.getValue());
        }
        return playableParam(plays);
    }

    /**
     * The consoles that play here as RomM's filter. None: no console's id (0), which RomM answers with no games; an
     * empty filter would mean every console, and the results would be shown as the playable ones.
     */
    static String playableParam(List<Integer> plays) {
        if (plays.isEmpty()) return "&platform_ids=0";
        StringBuilder q = new StringBuilder();
        for (int id : plays) q.append("&platform_ids=").append(id);
        return q.toString();
    }

    /** "playable here · 2+ players · favorites": what the filters do, for the line beside the title. */
    List<String> parts() {
        List<String> p = new ArrayList<>();
        if (playable) p.add("playable here");
        if (players > 0) p.add(PLAYERS[players]);
        if (yours > 0) p.add(YOURS_HINT[yours]);
        if (genre != null) p.add(genre);
        if (region != null) p.add(region);
        return p;
    }

    /** How many filters differ from how Search starts (Playable here is on by default: not counted). */
    int count() { return (playable ? 0 : 1) + (players > 0 ? 1 : 0) + (yours > 0 ? 1 : 0) + (genre != null ? 1 : 0) + (region != null ? 1 : 0); }

    void clear() {
        playable = true;
        players = yours = 0;
        genre = region = null;
    }

    // ---- the dialog -------------------------------------------------------------------------------------------

    private static final String[] NAMES = {"Playable here", "Players", "Your games", "Genre", "Region"};
    private static final Icons.Icon[] ICONS = {Icons.I.PLAYCIRCLE, Icons.I.PEOPLE, Icons.I.HEART, Icons.I.BOOK, Icons.I.WEB};

    /** Each filter's value, at its row's right end: one you set in bold lavender, one left as Search starts quiet. */
    private CharSequence[] values() {
        return new CharSequence[]{
                value(playable ? "On" : "Off", !playable),
                value(PLAYERS[players], players > 0),
                value(YOURS[yours], yours > 0),
                value(genre == null ? "Any" : genre, genre != null),
                value(region == null ? "Any" : region, region != null)};
    }

    private static CharSequence value(String v, boolean set) {
        android.text.SpannableString b = new android.text.SpannableString(v);
        if (set) {
            b.setSpan(new android.text.style.ForegroundColorSpan(Look.LAVENDER), 0, v.length(), 0);
            b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, v.length(), 0);
        }
        return b;
    }

    /** The Filters dialog, with focus on row `focus`. */
    void show(final Activity a, final int focus, final boolean animate, final Changed changed) {
        // three parts: what this is (title, one line), the filters (icon, name, value at the right), and the buttons:
        // Clear all (red, only once something is set) apart from the rows it clears, and Done
        final int n = count();
        Dlg.Builder b = new Dlg.Builder(a, "Filters")
                .setMessage(Device.say(a, "OK changes a line. Playable here: it streams or runs on " + Device.here(a) + ".",
                        "Tap a line to change it. Playable here: it streams or runs on " + Device.here(a) + "."))
                .setPositiveButton("Done", null)
                .setItemNotes(values())
                .setItems(NAMES, ICONS, (d, i) -> {
                    switch (i) {
                        case 0: playable = !playable; break;
                        case 1: players = (players + 1) % PLAYERS.length; break;
                        case 2: yours = (yours + 1) % YOURS.length; break;
                        case 3: case 4:
                            pick(a, i, changed);
                            return;
                    }
                    changed.changed();
                    // the dialog stays: the new one is up before this one closes (no animation, no blink)
                    if (d instanceof Dlg && ((Dlg) d).getWindow() != null) ((Dlg) d).getWindow().setWindowAnimations(0);
                    show(a, i, false, changed);
                });
        if (n > 0) b.setNeutralButton("Clear all (" + n + ")", (d, w) -> {
            clear();
            changed.changed();
            if (d instanceof Dlg && ((Dlg) d).getWindow() != null) ((Dlg) d).getWindow().setWindowAnimations(0);
            show(a, 0, false, changed);
        }).setDanger(DialogInterface.BUTTON_NEUTRAL)
                .setDisc(Dlg.DISC_NONE); // (a red button here clears filters: no warning "!" by the title)
        Dlg d = b.create();
        if (!animate && d.getWindow() != null) d.getWindow().setWindowAnimations(0);
        d.show();
        List<View> rows = d.root().getFocusables(View.FOCUS_DOWN);
        if (focus >= 0 && focus < rows.size()) rows.get(focus).requestFocus();
    }

    /** Genre or Region: a list of RomM's values (Any first). Back returns to Filters. */
    private void pick(final Activity a, final int row, final Changed changed) {
        final boolean isGenre = row == 3;
        final Kept k = kept;
        final List<String> vals = isGenre ? k.genres : k.regions;
        if (vals.isEmpty()) {
            // not read yet (or the server has none): ask, then come back here
            Toasts.show(a, isGenre ? "Getting the genres from your server…" : "Getting the regions from your server…");
            final Store.Server s = new Store(a).active();
            Work.NET.execute(() -> {
                loadValues(Library.base(s));
                a.runOnUiThread(() -> {
                    if (!Ui.alive(a)) return;
                    final Kept now = kept; // (read again: loadValues may have filled it)
                    // (another server or person meanwhile: nothing was read for this one yet, so nothing is said of it)
                    if (now != k) { show(a, row, true, changed); return; }
                    if ((isGenre ? now.genres : now.regions).isEmpty()) {
                        Toasts.show(a, "Your server has no " + (isGenre ? "genres" : "regions") + " to filter by", Toasts.WARN);
                        show(a, row, true, changed);
                    } else pick(a, row, changed);
                });
            });
            return;
        }
        String cur = isGenre ? genre : region;
        CharSequence[] items = new CharSequence[vals.size() + 1];
        items[0] = "Any";
        int checked = 0;
        for (int i = 0; i < vals.size(); i++) {
            items[i + 1] = vals.get(i);
            if (vals.get(i).equals(cur)) checked = i + 1;
        }
        new Dlg.Builder(a, isGenre ? "Genre" : "Region")
                .setSingleChoiceItems(items, checked, (d, i) -> {
                    String v = i == 0 ? null : vals.get(i - 1);
                    if (isGenre) genre = v; else region = v;
                    changed.changed();
                    d.dismiss();
                    show(a, row, true, changed);
                })
                .setOnCancelListener((DialogInterface d) -> show(a, row, true, changed))
                .show();
    }
}
