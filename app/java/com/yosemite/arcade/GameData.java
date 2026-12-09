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
    boolean savePicker;             // the stream's start screen can boot from an in-game save (N64 yes, GameCube no)
    boolean configRead;             // the stream config answered for this console (else savePicker is not known)
    String emulatorLabel = "";      // "Dolphin", "RetroArch" ... from the stream config
    int favoritesId = -1;
    boolean favorite;
    final List<JSONObject> mine = new ArrayList<>(); // your own collections (not automatic, not smart)
    final List<Library.Game> similar = new ArrayList<>();
    /** RomM says there is no such game (404): it was removed. Nothing else is filled in. */
    boolean gone;

    private GameData() { }

    /** The game's disc files in disc order (RomM's own list: Discs); one entry or none for a one-file game. */
    static List<JSONObject> discs(JSONObject rom) {
        List<JSONObject> all = new ArrayList<>(), out = new ArrayList<>();
        List<String> names = new ArrayList<>(), cats = new ArrayList<>();
        JSONArray files = rom == null ? null : rom.optJSONArray("files");
        for (int i = 0; files != null && i < files.length(); i++) {
            JSONObject f = files.optJSONObject(i);
            if (f == null) continue;
            all.add(f);
            names.add(RommApi.str(f, "file_name"));
            cats.add(RommApi.str(f, "category"));
        }
        for (int i : Discs.order(names, cats)) out.add(all.get(i));
        return out;
    }

    /**
     * null: the game couldn't be read (no answer, a refusal); one that is {@link #gone}: RomM has no such game any
     * more. withSimilar: also RomM's similar games (first load only).
     */
    static GameData load(Store.Server s, int romId, boolean withSimilar) {
        String b = Library.base(s);
        if (b == null) return null;
        RommApi.Reply got = RommApi.get(b + "/api/roms/" + romId);
        if (got.code == 404) { GameData g = new GameData(); g.gone = true; return g; }
        JSONObject r = got.code == 200 ? got.json() : null;
        if (r == null || r.optInt("id") <= 0) return null;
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
            JSONObject c = container(b, slug);
            if (c != null) {
                d.configRead = true;
                JSONObject cap = c.optJSONObject("capabilities");
                // -1 when the server doesn't say: then no state is called the quick save
                d.autosaveSlot = cap != null && cap.has("autosave_slot") ? cap.optInt("autosave_slot", -1) : -1;
                d.savePicker = c.optBoolean("supports_save_picker", false);
                d.emulatorLabel = c.optString("label", "");
            }
        }
        JSONArray cols = Library.array(b + "/api/collections");
        if (cols != null) for (int i = 0; i < cols.length(); i++) {
            JSONObject c = cols.optJSONObject(i);
            if (c == null) continue;
            if (c.optBoolean("is_favorite")) { d.favoritesId = c.optInt("id"); d.favorite = has(c.optJSONArray("rom_ids"), romId); }
            else if (!c.optBoolean("is_virtual") && !c.optBoolean("is_smart")) d.mine.add(c);
        }
        if (withSimilar) { String su = b + "/api/roms/" + romId + "/similar?limit=24"; d.similar.addAll(parseList(Library.get(su), su, romId, 24)); }
        return d;
    }

    // the stream config (labels, capabilities) changes only when the server's admin edits it: asked once a few minutes
    private static volatile JSONObject config;
    private static volatile String configBase;
    private static volatile long configAt;

    /** The stream config's container for this console, or null. */
    static JSONObject container(String base, String slug) {
        JSONObject c = config;
        if (c == null || !base.equals(configBase) || System.currentTimeMillis() - configAt > 180_000L) {
            c = Library.json(base + "/api/streaming/config");
            if (c == null) return null;
            config = c;
            configBase = base;
            configAt = System.currentTimeMillis();
        }
        JSONArray cs = c.optJSONArray("containers");
        for (int i = 0; cs != null && i < cs.length(); i++) {
            JSONObject o = cs.optJSONObject(i);
            if (o != null && slug.equals(o.optString("platform"))) return o;
        }
        return null;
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

    /** One picture of the game page's Screenshots: its address and its tag (null for RomM's own screenshots). */
    static final class Shot {
        final String path, tag;
        Shot(String path, String tag) { this.path = path; this.tag = tag; }
    }

    /** RomM's picture folder: a metadata path such as ss_metadata.title_screen_path is relative to it. */
    static final String RESOURCES = "/assets/romm/resources/";

    /**
     * The game page's screenshots from the game's detail: RomM's own (merged_screenshots), the title screen
     * (ScreenScraper's, else the ES-DE gamelist's: RomM's own continue-playing picture reads it the same way) and the
     * player's own gallery screenshots (user_screenshots with is_gallery: the others there are save-state thumbnails,
     * shown with their states and kept out of RomM's own gallery).
     */
    static List<Shot> shots(JSONObject rom) {
        List<String> official = new ArrayList<>(), yours = new ArrayList<>();
        JSONArray a = rom == null ? null : rom.optJSONArray("merged_screenshots");
        for (int i = 0; a != null && i < a.length(); i++) official.add(a.isNull(i) ? null : a.optString(i, ""));
        String title = null;
        for (String meta : new String[]{"ss_metadata", "gamelist_metadata"}) {
            JSONObject m = rom == null ? null : rom.optJSONObject(meta);
            String p = m == null ? "" : RommApi.str(m, "title_screen_path");
            if (!p.isEmpty()) { title = p; break; }
        }
        JSONArray u = rom == null ? null : rom.optJSONArray("user_screenshots");
        for (int i = 0; u != null && i < u.length(); i++) {
            JSONObject s = u.optJSONObject(i);
            if (s != null && s.optBoolean("is_gallery") && !s.optBoolean("missing_from_fs")) yours.add(RommApi.str(s, "download_path"));
        }
        return shots(official, title, yours);
    }

    /**
     * RomM's screenshots, then the title screen (a path under RESOURCES), then yours, as they come: empty ones
     * skipped, a picture once whatever its "?..." part (the first kept).
     */
    static List<Shot> shots(List<String> official, String titleScreen, List<String> yours) {
        List<Shot> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String p : official) addShot(out, seen, p, null);
        if (titleScreen != null && !titleScreen.isEmpty() && !"null".equals(titleScreen))
            addShot(out, seen, titleScreen.startsWith("/") ? titleScreen : RESOURCES + titleScreen, "Title screen");
        for (String p : yours) addShot(out, seen, p, "Yours");
        return out;
    }

    /**
     * The picture a save or state tile with none of its own shows instead (darkened, LibraryUi.standIn): the game's
     * first screenshot of RomM's, else its title screen; never one of the player's own. Null: none, the cover stands in.
     */
    static String standIn(List<Shot> shots) {
        for (Shot s : shots) if (!"Yours".equals(s.tag)) return s.path;
        return null;
    }

    private static void addShot(List<Shot> out, Set<String> seen, String p, String tag) {
        if (p == null || p.isEmpty() || "null".equals(p)) return;
        int q = p.indexOf('?');
        if (seen.add(q < 0 ? p : p.substring(0, q))) out.add(new Shot(p, tag));
    }

    /**
     * A list of games (or of {rom: game}, or a page with items / roms) asked for at {@code url}; never the game itself.
     * A grouped list stands each tile for the preferred copy (Library.Game.listed).
     */
    static List<Library.Game> parseList(String body, String url, int skipId, int max) {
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
                if (o.optInt("id") <= 0 || o.optInt("id") == skipId || o.optString("name").isEmpty()) continue;
                Library.Game g = Library.Game.listed(o, url);
                if (g.id != skipId) out.add(g); // (a group whose preferred copy is the game itself)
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

    /**
     * By finger, the game page's sections under the in-game saves (Screenshots, About, other versions, More like this)
     * wait for them while they are still being read and may show: the saves are read after the page is up and go
     * above those, so a section drawn first would be pushed down under the finger. A TV draws them at once, as before.
     */
    static boolean belowSavesWait(boolean touch, boolean savesRead, boolean savesMayShow) {
        return touch && !savesRead && savesMayShow;
    }

    /**
     * Is what the game page shows for the in-game saves final, so nothing drawn under it moves when a read lands?
     * Yes when their section already shows (a new read only changes its tiles) or the newest read is in. A refresh
     * starts a new read while the last one's answer is still there: that answer, when it showed nothing, is not final
     * (the first in-game save just made comes in with the new one).
     */
    static boolean savesSettled(boolean read, boolean reading, boolean showing) {
        return showing || read && !reading;
    }

    /**
     * The longest the sections under the in-game saves wait for them (a slow server): then they show anyway, under
     * the saves' kept place (a refresh waits as long, then is drawn with that place kept).
     */
    static final long BELOW_SAVES_MS = 3000;

    /**
     * A streamed game's start word on its page: "Resume" only when there is something to continue from, a save state
     * the stream can start from or an in-game save; "Play" otherwise, also for a game played before (the stream server
     * files an archive on every quit, also without saving, so an archive alone is not a save: only one holding the
     * game's own save files is, {@link SaveArchives#overview}'s versions). {@code changedBare}: a core filed two different
     * bare battery saves of it (a RetroArch game's, SaveArchives.anyChangedBare), so one holds a save without a read; one
     * alone may be the core's empty one, filed at its first quit (SaveVersions.blank). {@code archives}: the player has
     * stream save archives or bare saves for it that need that read; {@code read}: what they hold (null: not read yet,
     * or the read failed). An archive that couldn't be read may be a save: Resume.
     */
    static boolean resumes(boolean state, boolean changedBare, boolean archives, SaveArchives.Overview read) {
        if (state || changedBare) return true;
        if (!archives || read == null) return false;
        return !read.versions.isEmpty() || read.unread > 0;
    }

    /** One "More from" list: games RomM finds with this filter (one tile per game), and how many there are. */
    static final class Shelf {
        final List<Library.Game> games = new ArrayList<>();
        int total = -1;
    }

    static Shelf shelf(String base, String filter, int skipId) {
        Shelf s = new Shelf();
        String url = base + "/api/roms?" + filter + "&" + Library.GROUPED + "&limit=9&offset=0&order_by=name&order_dir=asc";
        String body = Library.get(url);
        s.games.addAll(parseList(body, url, skipId, 8));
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

    /** Every other version; the first `detailed` with their own details (regions, size, languages), the rest as RomM lists them. */
    static List<JSONObject> versions(String base, JSONArray siblings, int detailed) {
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; siblings != null && i < siblings.length(); i++) {
            JSONObject o = siblings.optJSONObject(i);
            if (o == null || o.optInt("id") <= 0) continue;
            JSONObject full = out.size() < detailed ? Library.json(base + "/api/roms/" + o.optInt("id")) : null;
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
