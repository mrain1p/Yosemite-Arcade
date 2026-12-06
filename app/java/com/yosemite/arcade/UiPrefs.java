package com.yosemite.arcade;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Settings that came with the redesign (boards SettingsHome, SettingsWebsite, Consoles, GamesGrid, MenuSound).
 * Same preferences file as {@link Store} ("arcade"), so Reset Yosemite Arcade clears them too. Settings that already
 * existed (picture on a 4K TV, stats, page size, lighter effects, sounds, music, bridge, game sound, own stream
 * player, start screen, visibility, others can join) stay in Store. Choices are stored as small ints; every
 * getter clamps to the allowed range, so an unknown stored value falls back to the default.
 */
final class UiPrefs {

    private UiPrefs() { }

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("arcade", Context.MODE_PRIVATE);
    }

    private static int choice(Context c, String key, int def, int count) {
        int v = p(c).getInt(key, def);
        return v < 0 || v >= count ? def : v;
    }

    /** True the first time it is asked for this key, then never again (things said once). */
    static boolean once(Context c, String key) {
        if (p(c).getBoolean("once_" + key, false)) return false;
        p(c).edit().putBoolean("once_" + key, true).apply();
        return true;
    }

    private static void put(Context c, String key, int v) { p(c).edit().putInt(key, v).apply(); }

    // ---- Home rows ------------------------------------------------------------------------------
    // "Continue playing + Jump back in" is always first and is not in this list.

    /** Row id: Your consoles. */
    static final String ROW_CONSOLES = "con";
    /** Row id: People are playing (the id stays "friends": saved Home layouts use it). */
    static final String ROW_FRIENDS = "friends";
    /** Row id: Because you played. */
    static final String ROW_BECAUSE = "rec";
    /** Row id: Recently added. */
    static final String ROW_NEW = "new";
    /** Row id: Random pick & anniversaries. */
    static final String ROW_RANDOM = "ann";
    /** Row id: Favorites (hidden by default). */
    static final String ROW_FAVORITES = "fav";
    /** Row id: Your library (stats). */
    static final String ROW_LIBRARY = "lib";
    /** Every Home row id in the default order. */
    static final String[] HOME_ROWS = {ROW_CONSOLES, ROW_FRIENDS, ROW_BECAUSE, ROW_NEW, ROW_RANDOM, ROW_FAVORITES, ROW_LIBRARY};
    /** Names shown in Settings, same order as HOME_ROWS. */
    static final String[] HOME_ROW_NAMES = {"Your consoles", "People are playing", "Because you played", "Recently added",
            "Random pick & anniversaries", "Favorites", "Your library"};
    /** Rows hidden until the user shows them. */
    static final String[] HOME_HIDDEN_DEFAULT = {};

    /** Display name of a Home row id ("" for an unknown id). */
    static String homeRowName(String id) {
        int i = Arrays.asList(HOME_ROWS).indexOf(id);
        return i < 0 ? "" : HOME_ROW_NAMES[i];
    }

    /** All Home row ids in the user's order (unknown ids dropped, rows added in later versions appended). */
    static List<String> homeRows(Context c) {
        List<String> known = Arrays.asList(HOME_ROWS);
        List<String> out = new ArrayList<>();
        String saved = p(c).getString("homeRows", "");
        for (String id : saved.split(",")) if (known.contains(id) && !out.contains(id)) out.add(id);
        for (String id : HOME_ROWS) if (!out.contains(id)) out.add(id);
        return out;
    }

    /** Store the Home row order (ids from HOME_ROWS). */
    static void setHomeRows(Context c, List<String> order) {
        StringBuilder b = new StringBuilder();
        for (String id : order) { if (b.length() > 0) b.append(','); b.append(id); }
        p(c).edit().putString("homeRows", b.toString()).apply();
    }

    /** Move a Home row one place up (-1) or down (+1); false when it is already first / last or unknown. */
    static boolean moveHomeRow(Context c, String id, int by) {
        List<String> order = homeRows(c);
        int from = order.indexOf(id), to = from + by;
        if (from < 0 || to < 0 || to >= order.size()) return false;
        order.remove(from);
        order.add(to, id);
        setHomeRows(c, order);
        return true;
    }

    /** Ids of the Home rows the user hid (Favorites until chosen otherwise). */
    static Set<String> homeHidden(Context c) {
        String saved = p(c).getString("homeHidden", null);
        Set<String> out = new HashSet<>();
        if (saved == null) { out.addAll(Arrays.asList(HOME_HIDDEN_DEFAULT)); return out; }
        for (String id : saved.split(",")) if (!id.isEmpty()) out.add(id);
        return out;
    }

    /** Whether a Home row is shown. */
    static boolean homeRowShown(Context c, String id) { return !homeHidden(c).contains(id); }

    /** Show or hide one Home row. */
    static void setHomeRowShown(Context c, String id, boolean shown) {
        Set<String> h = homeHidden(c);
        if (shown) h.remove(id); else h.add(id);
        StringBuilder b = new StringBuilder();
        for (String s : h) { if (b.length() > 0) b.append(','); b.append(s); }
        p(c).edit().putString("homeHidden", b.toString()).apply();
    }

    /** The shown Home rows in the user's order. */
    static List<String> homeRowsShown(Context c) {
        Set<String> h = homeHidden(c);
        List<String> out = new ArrayList<>();
        for (String id : homeRows(c)) if (!h.contains(id)) out.add(id);
        return out;
    }

    // ---- covers ---------------------------------------------------------------------------------

    /** Region and language on covers: flag + language codes. */
    static final int LANG_FLAG = 0;
    /** Region and language on covers: language codes only. */
    static final int LANG_ONLY = 1;
    /** Region and language on covers: nothing. */
    static final int LANG_OFF = 2;
    /** Names of the cover language choices, by value. */
    static final String[] LANG_NAMES = {"Flag + language", "Language", "Off"};
    /** Region and language under covers: LANG_FLAG (default), LANG_ONLY or LANG_OFF. */
    static int coverLanguage(Context c) { return choice(c, "coverLang", LANG_FLAG, 3); }
    /** Stores {@link #coverLanguage}. */
    static void setCoverLanguage(Context c, int v) { put(c, "coverLang", v); }

    /** Preferred version values: USA, Europe, Japan, World, Off (RomM's own pick). */
    static final int REGION_USA = 0, REGION_EUROPE = 1, REGION_JAPAN = 2, REGION_WORLD = 3, REGION_OFF = 4;
    /** Names of the preferred version choices, by value (also the region words RomM uses). */
    static final String[] REGION_NAMES = {"USA", "Europe", "Japan", "World", "Off"};
    /** Which copy of a game with several regions is the tile: REGION_* (default REGION_USA, as on the board). */
    static int preferredRegion(Context c) { return choice(c, "prefRegion", REGION_USA, 5); }
    /** Stores {@link #preferredRegion}. */
    static void setPreferredRegion(Context c, int v) { put(c, "prefRegion", v); }
    /** The preferred region word ("USA", "Europe", "Japan", "World"), or null when Off. */
    static String preferredRegionName(Context c) {
        int v = preferredRegion(c);
        return v == REGION_OFF ? null : REGION_NAMES[v];
    }

    /** Names under covers (name, language, how it plays). Default on. */
    /** Cover shape: each cover as wide as its box art (same height), or equal tiles with the art whole inside. */
    static final int SHAPE_OWN = 0, SHAPE_SAME = 1;
    static final String[] SHAPE_NAMES = {"Box's own shape", "Same size"};
    static int coverShape(Context c) { return choice(c, "coverShape", SHAPE_OWN, 2); }
    /** Stores {@link #coverShape}. */
    static void setCoverShape(Context c, int v) { p(c).edit().putInt("coverShape", v).apply(); }

    static boolean coverTitles(Context c) { return p(c).getBoolean("coverTitles", true); }
    /** Stores {@link #coverTitles}. */
    static void setCoverTitles(Context c, boolean on) { p(c).edit().putBoolean("coverTitles", on).apply(); }

    /** The small console badge on cover art (screens of one console leave it out anyway). Default on. */
    static boolean coverConsole(Context c) { return p(c).getBoolean("coverConsole", true); }
    /** Stores {@link #coverConsole}. */
    static void setCoverConsole(Context c, boolean on) { p(c).edit().putBoolean("coverConsole", on).apply(); }

    /** Completion bars on recent games (only where a completion is set in RomM). Default on. */
    static boolean completionBars(Context c) { return p(c).getBoolean("completionBars", true); }
    /** Stores {@link #completionBars}. */
    static void setCompletionBars(Context c, boolean on) { p(c).edit().putBoolean("completionBars", on).apply(); }

    // ---- Home look ------------------------------------------------------------------------------

    /** Backdrop on Home: follows the focused game. */
    static final int BACKDROP_FOLLOW = 0;
    /** Backdrop on Home: one still picture. */
    static final int BACKDROP_STILL = 1;
    /** Backdrop on Home: none. */
    static final int BACKDROP_OFF = 2;
    /** Names of the backdrop choices, by value. */
    static final String[] BACKDROP_NAMES = {"Follows the game", "Still", "Off"};
    /** Artwork behind the top of Home: BACKDROP_FOLLOW (default), BACKDROP_STILL or BACKDROP_OFF. */
    static int homeBackdrop(Context c) { return choice(c, "homeBackdrop", BACKDROP_FOLLOW, 3); }
    /** Stores {@link #homeBackdrop}. */
    static void setHomeBackdrop(Context c, int v) { put(c, "homeBackdrop", v); }

    /** Idle screen choices in minutes (0 = off). */
    static final int[] IDLE_MINUTES = {0, 5, 15};
    /** Names of the idle screen choices, same order as IDLE_MINUTES. */
    static final String[] IDLE_NAMES = {"Off", "5 min", "15 min"};
    /** Minutes without a key press before the idle screen shows library art: 0 (off, default), 5 or 15. */
    static int idleMinutes(Context c) {
        int v = p(c).getInt("idleMin", 0);
        for (int m : IDLE_MINUTES) if (m == v) return v;
        return 0;
    }
    /** Stores {@link #idleMinutes}. */
    static void setIdleMinutes(Context c, int minutes) { put(c, "idleMin", minutes); }

    /** Accent colour ids, stored by id. */
    static final String[] ACCENT_IDS = {"purple", "blue", "green", "orange", "pink"};
    /** Accent colour names shown in Settings, same order. */
    static final String[] ACCENT_NAMES = {"Purple", "Blue", "Green", "Orange", "Pink"};
    /** Accent colours (ARGB), same order: board SettingsHome swatches. */
    static final int[] ACCENT_COLORS = {0xFF9205F2, 0xFF2F7BF6, 0xFF1FA97A, 0xFFF28A05, 0xFFE0457B};
    /** Accent colour index into ACCENT_* (0 = Purple, the default). */
    static int accent(Context c) {
        int i = Arrays.asList(ACCENT_IDS).indexOf(p(c).getString("accent", "purple"));
        return i < 0 ? 0 : i;
    }
    /** Store the accent colour by index into ACCENT_*. */
    static void setAccent(Context c, int index) {
        if (index < 0 || index >= ACCENT_IDS.length) index = 0;
        p(c).edit().putString("accent", ACCENT_IDS[index]).apply();
    }
    /** The accent colour as ARGB (buttons and the selected tab). */
    static int accentColor(Context c) { return ACCENT_COLORS[accent(c)]; }

    // ---- Consoles tab ---------------------------------------------------------------------------

    /** Consoles sort values: most played, A-Z, most games. */
    static final int CSORT_PLAYED = 0, CSORT_AZ = 1, CSORT_GAMES = 2;
    /** Names of the console sort choices, by value. */
    static final String[] CSORT_NAMES = {"Most played", "A–Z", "Most games"};
    /** Consoles tab sort: CSORT_* (default most played). */
    static int consoleSort(Context c) { return choice(c, "consoleSort", CSORT_PLAYED, 3); }
    /** Stores {@link #consoleSort}. */
    static void setConsoleSort(Context c, int v) { put(c, "consoleSort", v); }

    /** Consoles filter values: playable, streamed, on this TV, all. */
    static final int CSHOW_PLAYABLE = 0, CSHOW_STREAMED = 1, CSHOW_TV = 2, CSHOW_ALL = 3;
    /** Names of the console filter choices, by value ("On this TV" is "On this phone" on a phone: Device.here). */
    static String[] cshowNames(Context c) { return new String[]{"Playable", "Streamed", "On " + Device.here(c), "All"}; }
    /** Consoles tab filter: CSHOW_* (default playable). */
    static int consoleFilter(Context c) { return choice(c, "consoleFilter", CSHOW_PLAYABLE, 4); }
    /** Stores {@link #consoleFilter}. */
    static void setConsoleFilter(Context c, int v) { put(c, "consoleFilter", v); }

    // ---- games grid -----------------------------------------------------------------------------

    /** Games grid sort values: name A-Z, last played, newest. */
    static final int GSORT_NAME = 0, GSORT_PLAYED = 1, GSORT_NEWEST = 2;
    /** Names of the grid sort choices, by value. */
    static final String[] GSORT_NAMES = {"Name A–Z", "Last played", "Newest"};
    /** RomM order_by for each grid sort value. */
    static final String[] GSORT_ORDER_BY = {"name", "last_played", "created_at"};
    /** Games grid sort: GSORT_* (default name). */
    static int gridSort(Context c) { return choice(c, "gridSort", GSORT_NAME, 3); }
    /** Stores {@link #gridSort}. */
    static void setGridSort(Context c, int v) { put(c, "gridSort", v); }
    /** Grid sort value for a RomM order_by ("name", "last_played", "created_at"); GSORT_NAME when unknown. */
    static int gridSortOf(String orderBy) {
        int i = Arrays.asList(GSORT_ORDER_BY).indexOf(orderBy);
        return i < 0 ? GSORT_NAME : i;
    }

    /** Games grid filter values: all, favorites, multiplayer, 1 player. */
    static final int GFILTER_ALL = 0, GFILTER_FAVORITES = 1, GFILTER_MULTI = 2, GFILTER_SOLO = 3;
    /** Names of the grid filter choices, by value. */
    static final String[] GFILTER_NAMES = {"All", "Favorites", "Multiplayer", "1 player"};
    /** Games grid filter: GFILTER_* (default all). */
    static int gridFilter(Context c) { return choice(c, "gridFilter", GFILTER_ALL, 4); }
    /** Stores {@link #gridFilter}. */
    static void setGridFilter(Context c, int v) { put(c, "gridFilter", v); }

    // ---- in the game ----------------------------------------------------------------------------

    /** Stream volume 0-100, remembered across games (default 100). */
    static int streamVolume(Context c) { return Math.max(0, Math.min(100, p(c).getInt("streamVolume", 100))); }
    /** Stores {@link #streamVolume}. */
    static void setStreamVolume(Context c, int pct) { put(c, "streamVolume", Math.max(0, Math.min(100, pct))); }

    /**
     * This phone as a controller (PadActivity): friends' voices played here. By the TV (its own code) off by default:
     * the TV plays them, and this phone's speaker would only echo. From afar on by default. Remembered apart.
     */
    static boolean padVoices(Context c, boolean byTheTv) {
        return p(c).getBoolean(byTheTv ? "padVoicesTv" : "padVoices", !byTheTv);
    }

    /** Stores {@link #padVoices}. */
    static void setPadVoices(Context c, boolean byTheTv, boolean on) {
        p(c).edit().putBoolean(byTheTv ? "padVoicesTv" : "padVoices", on).apply();
    }

    // ---- RomM website ---------------------------------------------------------------------------

    /** Keep-the-page choices in minutes (0 = never keep it). */
    static final int[] KEEP_PAGE_MINUTES = {0, 5, 15, 60};
    /** Names of the keep-the-page choices, same order as KEEP_PAGE_MINUTES. */
    static final String[] KEEP_PAGE_NAMES = {"Never", "5 min", "15 min", "1 hour"};
    /** Minutes the RomM website view stays loaded after you leave it: 0 (never), 5, 15 (default, as on the board) or 60. */
    static int keepPageMinutes(Context c) {
        int v = p(c).getInt("keepPageMin", 15);
        for (int m : KEEP_PAGE_MINUTES) if (m == v) return v;
        return 15;
    }
    /** Stores {@link #keepPageMinutes}. */
    static void setKeepPageMinutes(Context c, int minutes) { put(c, "keepPageMin", minutes); }
}
