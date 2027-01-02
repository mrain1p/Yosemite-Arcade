package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The native library screens' link to RomM (milestone 6): which address answers, JSON with the app's
 * RomM sign-in, pictures (covers, console art) through the picture cache plus a small memory cache,
 * and how a game is opened or played.
 */
final class Library {

    private Library() { }

    /** Changes the player makes (favorites, collections, a game's status): one at a time, so RomM gets them in the
     *  order they were pressed. On a pool, a quick add-then-remove could land as remove-then-add. */
    static final java.util.concurrent.Executor WRITES = Work.lane("arcade-writes", Work.SOON);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // Decoded covers kept in memory. Half the size on 32-bit TVs, which run short of memory first.
    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(
            (android.os.Build.SUPPORTED_64_BIT_ABIS.length == 0 ? 24 : 48) * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    /** Gives the covers' memory back (a stream is starting, or Android asks): they reload from disk when needed. */
    static void trimMemory() { MEM.evictAll(); }

    // ---- which address -------------------------------------------------------------------------

    // Read from the main thread on every cover: plain snapshots, never a lock held across the network.
    private static volatile String base, baseServer;
    private static volatile boolean baseHome;
    private static volatile long baseAt;

    /** A server's addresses were edited: the address found for it before is no longer asked (nor kept when nothing answers). */
    static void forgetBase() { base = null; baseServer = null; baseAt = 0; }
    private static final Object PROBING = new Object(); // one probe at a time; readers don't wait for it

    /** The address that answers (home first), remembered for a minute. Not on the main thread. */
    static String base(Store.Server s) {
        String known = base;
        if (known != null && s.id.equals(baseServer) && System.currentTimeMillis() - baseAt < 60_000) return known;
        synchronized (PROBING) { return probe(s); }
    }

    /** The address s was last reached on (its origin), or null when another server's or none is known. */
    static String reachedOn(Store.Server s) {
        String b = base;
        return s != null && b != null && s.id.equals(baseServer) ? b : null;
    }

    /** Which of a server's addresses answers right now. address is null when neither does. */
    static final class Pick {
        String address;      // the address as it is stored for the server (home or away)
        Romm.Probe probe;    // what it answered (the last one asked, when nobody answered; may be null)
        boolean home;
    }

    /**
     * The one place that decides "home or away": the home address first (asked twice: a TV that just woke
     * up may not have its Wi-Fi back), then the away address. Blocking; used by the library and the website view.
     * An address saved without having answered (Store.Server.unsure) counts only when RomM answers there with
     * this server's own mark; then its sign-in goes there from now on (Auth.answeredAt). Any other RomM there is
     * not this server's: never used, so never sent its sign-in (rule 2).
     */
    /**
     * The address to name when choose found none answering (to say "Can't reach", and to try once more): away if
     * set, else home. Never used to send a sign-in unless that address then answers as this server (rule 2). Here so
     * every choice of address is made in this class (review P1).
     */
    static String fallback(Store.Server s) {
        return s == null ? null : s.remote != null ? s.remote : s.local;
    }

    /**
     * The address a phone is sent to from this device's sign-in code (review P2): the away one only once it has
     * answered as this server (X7), else the one in use here (base). Origin only.
     */
    static String forPhone(Store.Server s, String base) {
        return s != null && s.remote != null && s.sure(s.remote) ? Romm.origin(s.remote) : base;
    }

    static Pick choose(Store.Server s) {
        Pick k = new Pick();
        if (s.local != null) {
            Romm.Probe p = Romm.probe(s.local, 1500);
            if (!p.isRomm) p = Romm.probe(s.local, 3000);
            k.probe = p;
            if (s.answersAs(s.local, p)) { Auth.answeredAt(s, s.local, p); k.address = s.local; k.home = true; return k; }
        }
        if (s.remote != null) {
            Romm.Probe p = Romm.probe(s.remote, 6000);
            k.probe = p;
            if (s.answersAs(s.remote, p)) { Auth.answeredAt(s, s.remote, p); k.address = s.remote; }
        }
        return k;
    }

    private static String probe(Store.Server s) {
        long now = System.currentTimeMillis();
        if (base != null && s.id.equals(baseServer) && now - baseAt < 60_000) return base; // another thread just asked
        // away last time: the away address is asked first, and home is looked for beside it. Home first there made
        // every caller wait out the home address's timeouts (about 4.5 s) once a minute (review 2026-12-24, 10)
        Pick k = awayFirst(base != null && s.id.equals(baseServer), baseHome, s.local != null, s.remote != null) ? away(s) : null;
        if (k != null) lookHome(s);
        else k = choose(s);
        String pick = k.address == null ? null : k.probe.base;
        boolean home = k.home;
        if (pick == null) {
            // nobody answered: keep the last address, and don't probe again on every call (10 s)
            if (base != null && s.id.equals(baseServer)) { baseAt = now - 50_000; return base; }
            return null;
        }
        remember(s, pick, home);
        return base;
    }

    /** Whether the away address is asked before the home one: only when this server answered away last time and has both. */
    static boolean awayFirst(boolean knownForThisServer, boolean wasHome, boolean hasHome, boolean hasAway) {
        return knownForThisServer && !wasHome && hasHome && hasAway;
    }

    /** The away address alone; null when it doesn't answer as this server (choose then asks both, home first). */
    private static Pick away(Store.Server s) {
        Romm.Probe p = Romm.probe(s.remote, 6000);
        if (!s.answersAs(s.remote, p)) return null;
        Auth.answeredAt(s, s.remote, p);
        Pick k = new Pick();
        k.probe = p;
        k.address = s.remote;
        return k;
    }

    private static volatile boolean lookingHome;

    /** Beside an away answer: is the device home again? One look at a time, on its own thread; home wins when it answers. */
    private static void lookHome(final Store.Server s) {
        if (lookingHome) return;
        lookingHome = true;
        new Thread(() -> {
            try {
                Romm.Probe p = Romm.probe(s.local, 3000);
                // (still this server, still away: a switch or a game's own finding meanwhile stands)
                if (s.answersAs(s.local, p) && s.id.equals(baseServer) && !baseHome) {
                    Auth.answeredAt(s, s.local, p);
                    remember(s, p.base, true);
                }
            } catch (Exception ignored) {
            } finally { lookingHome = false; }
        }, "arcade-home-look").start();
    }

    private static void remember(Store.Server s, String pick, boolean home) {
        baseServer = s.id; baseHome = home; base = Romm.origin(pick); baseAt = System.currentTimeMillis();
        Auth.reached(s, base); // an address RomM moved on (http -> https): its sign-in token goes there too
    }

    /**
     * A game found its server at its other address (StreamActivity.apiElsewhere, Library.choose's answer): the app's
     * address and atHome follow, so the hangout's next Library.base doesn't hand back the old one for a minute. Any
     * thread; takes no PROBING lock (the heartbeat never waits behind a slow probe).
     */
    static void answered(Store.Server s, Pick k) {
        if (s != null && k != null && k.address != null && k.probe != null && k.probe.base != null) remember(s, k.probe.base, k.home);
    }

    static boolean atHome() { return baseHome; }

    /** The address found last time for this server, without asking (null: not known yet). */
    static String known(Store.Server s) {
        String b = base;
        return b != null && s != null && s.id.equals(baseServer) ? b : null;
    }

    // ---- JSON ----------------------------------------------------------------------------------

    static String get(String url) { return RommApi.text(url); }

    /** The HTTP status of a GET (0: no answer): 401 / 403 means not signed in. Not on the main thread. */
    static int status(String url) { return RommApi.call("GET", url, null).code; }

    static JSONObject json(String url) { return RommApi.json(url); }

    /** A JSON array, or a paged answer's "items". */
    static JSONArray array(String url) { return RommApi.array(url); }

    static String enc(String s) {
        return Uri.encode(s == null ? "" : s);
    }

    // ---- what plays where ----------------------------------------------------------------------

    private static volatile Set<String> streamed;
    private static volatile String streamedBase;
    private static volatile long streamedUntil;
    private static volatile String seat; // a stream seat's path on the server ("/streaming"), from the same answer
    private static final long STREAMED_MS = 5 * 60_000;
    private static final java.util.Map<String, String> emulators = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Another server (Who): its consoles' emulators are its own (CL-C11), and so are its pictures: covers are kept
     * by their path, which another server may use for another game's.
     */
    static void forgetServer() { emulators.clear(); streamed = null; streamedBase = null; streamedUntil = 0; seat = null; pictures++; MEM.evictAll(); }

    /** Counts forgetServer: a picture asked for before it (the last server's) is shown, not kept. */
    private static volatile int pictures;

    private static void keep(int asked, String key, Bitmap bm) {
        if (bm != null && asked == pictures) MEM.put(key, bm);
    }
    private static final Object ASKING_STREAMS = new Object();

    /** The emulator that streams this console ("Dolphin", "RA Mupen64Plus-Next"), or "". */
    static String emulator(String slug) {
        String e = emulators.get(slug);
        return e == null ? "" : e;
    }

    /** Console slugs the server streams (its stream containers). Not on the main thread. */
    static Set<String> streamed(String base) {
        Set<String> have = streamed;
        if (have != null && base.equals(streamedBase) && System.currentTimeMillis() < streamedUntil) return have;
        synchronized (ASKING_STREAMS) { return askStreamed(base); }
    }

    private static Set<String> askStreamed(String base) {
        boolean known = streamed != null && base.equals(streamedBase);
        if (known && System.currentTimeMillis() < streamedUntil) return streamed;
        Set<String> out = new HashSet<>();
        JSONObject sc = json(base + "/api/streaming/config");
        JSONArray cont = sc == null || !sc.optBoolean("enabled") ? null : sc.optJSONArray("containers");
        if (cont != null) for (int i = 0; i < cont.length(); i++) {
            JSONObject o = cont.optJSONObject(i);
            String p = RommApi.str(o, "platform"), label = RommApi.str(o, "label");
            if (p.isEmpty()) continue;
            out.add(p);
            if (!label.isEmpty()) emulators.put(p, label);
            if (seat == null && o.has("host")) seat = StreamSession.station(RommApi.str(o, "host"));
        }
        // read again every few minutes: a console switched to streaming on the server shows up without a restart
        if (sc != null) { streamedBase = base; streamed = out; streamedUntil = System.currentTimeMillis() + STREAMED_MS; return out; }
        if (!known) return out;
        streamedUntil = System.currentTimeMillis() + 60_000; // no answer: what we knew stands; ask again in a minute
        return streamed;
    }

    static boolean playsOnTv(String slug) {
        return Consoles.inBrowser(slug);
    }

    /** RomM's in-browser player works on this TV for this console (N64's core is too big for a 32-bit TV). */
    static boolean worksOnThisTv(String slug) {
        if (!playsOnTv(slug)) return false;
        boolean wasm32 = android.os.Build.SUPPORTED_64_BIT_ABIS.length == 0;
        return !(wasm32 && "n64".equals(slug));
    }

    /** True once the server's stream list has been read (before that nothing should be called unplayable). */
    static boolean streamsKnown() { return streamed != null; }

    /** The server's stream list has been read and is empty: it streams no console at all (no stream seats set up). */
    static boolean streamsNothing() {
        Set<String> s = streamed;
        return s != null && s.isEmpty();
    }

    static boolean isStreamed(String slug) {
        Set<String> s = streamed;
        return s != null && s.contains(slug);
    }

    /** How a console's games play here: the one decision every screen shows (its words: How). */
    static How how(String slug) { return how(slug, false); }

    /**
     * The same, where the caller knows from its own answer that the server streams the console (a console's page
     * before the stream list is read, the game page's own stream config).
     */
    static How how(String slug, boolean streamedAnyway) {
        return How.of(streamedAnyway || isStreamed(slug), worksOnThisTv(slug), streamsKnown());
    }

    // ---- a game --------------------------------------------------------------------------------

    static final class Game {
        int id;
        String name = "", platform = "", platformName = "", cover = "";
        long lastPlayed;
        boolean favorite;
        int versions = 1;        // this game and its other versions (discs, regions, revisions) when RomM groups them
        int[] others = {};       // ids of those other versions
        boolean disks;           // the "versions" are the game's disks (floppy and CD games come as several files)
        String marks = "";       // region flags and languages, as on RomM's covers

        /**
         * An entry of a games list: of a grouped one (Library.GROUPED in its address), the copy of the preferred region
         * (Versions); of favorites or a collection, the member itself (Versions.swaps).
         */
        static Game listed(JSONObject o, String url) {
            Game g = from(o);
            JSONObject v = Versions.swaps(url) ? Versions.pick(o, UiPrefs.region) : null;
            if (v == null) return g;
            for (int i = 0; i < g.others.length; i++) if (g.others[i] == v.optInt("id")) g.others[i] = g.id;
            g.id = v.optInt("id");
            if (!RommApi.str(v, "name").isEmpty()) g.name = RommApi.str(v, "name");
            g.marks = marks(new JSONArray().put(UiPrefs.region), null); // (its languages aren't in the list: the flag alone)
            return g;
        }

        static Game from(JSONObject o) {
            Game g = new Game();
            g.id = o.optInt("id");
            g.name = RommApi.str(o, "name");
            if (g.name.isEmpty()) g.name = RommApi.str(o, "fs_name_no_ext");
            // a file RomM did not match keeps its file name as the name: show it without the ending and the (tags)
            else if (g.name.equals(RommApi.str(o, "fs_name")) && !RommApi.str(o, "fs_name_no_ext").isEmpty()) {
                String plain = RommApi.str(o, "fs_name_no_ext").replaceAll("(\\s*[(\\[][^)\\]]*[)\\]])+\\s*$", "").trim();
                g.name = plain.isEmpty() ? RommApi.str(o, "fs_name_no_ext") : plain;
            }
            // a file RomM couldn't match and whose name is only an id: say so instead of showing the id
            if (g.name.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-.*") || g.name.matches("(?i)[0-9a-f]{16,}.*")) {
                String id = g.name.replaceAll("[^0-9A-Za-z]", "");
                g.name = "Unmatched file \u2026" + id.substring(Math.max(0, id.length() - 6)).toUpperCase(java.util.Locale.ROOT);
            }
            JSONArray sib = o.optJSONArray("sibling_roms");
            g.versions = 1 + (sib == null ? 0 : sib.length());
            if (sib != null) {
                g.others = new int[sib.length()];
                for (int i = 0; i < g.others.length; i++) {
                    JSONObject s = sib.optJSONObject(i);
                    g.others[i] = s == null ? 0 : s.optInt("id");
                    if (s != null && s.optString("fs_name_no_ext").matches(Versions.DISK)) g.disks = true;
                }
            }
            g.marks = marks(o.optJSONArray("regions"), o.optJSONArray("languages"));
            g.platform = RommApi.str(o, "platform_slug");
            g.platformName = RommApi.str(o, "platform_display_name", RommApi.str(o, "platform_name", g.platform));
            g.cover = o.isNull("path_cover_large") ? "" : o.optString("path_cover_large", "");
            if (g.cover.isEmpty() && !o.isNull("path_cover_small")) g.cover = o.optString("path_cover_small", "");
            JSONObject ru = o.optJSONObject("rom_user");
            String lp = ru != null && !ru.isNull("last_played") ? ru.optString("last_played") : "";
            g.lastPlayed = StreamScreens.isoTime(lp);
            g.favorite = ru != null && ru.optBoolean("is_favorite");
            return g;
        }
    }

    /** One version of a game per tile: RomM folds discs, regions and revisions of the same game together. */
    static final String GROUPED = "group_by_meta_id=true";

    /** "🇺🇸 🇪🇺 · En Fr": up to three region flags (a globe for World, the name when there's no flag), then languages (Marks.of). */
    static String marks(JSONArray regions, JSONArray languages) {
        return Marks.of(texts(regions), texts(languages));
    }

    /** A JSON array's entries as optString reads them (null: no array). */
    static List<String> texts(JSONArray a) {
        if (a == null) return null;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) out.add(a.optString(i, ""));
        return out;
    }

    /**
     * A list with each game once: a second copy of the same game on the same console (another disc, region or
     * revision you also played) is left out. For rows like Recently played, where RomM can't fold copies itself.
     */
    static List<Game> oneEach(List<Game> all) {
        List<Game> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<Integer> covered = new HashSet<>();
        for (Game g : all) {
            if (covered.contains(g.id) || !seen.add(g.platform + "|" + g.name.toLowerCase(java.util.Locale.ROOT))) continue;
            out.add(g);
            for (int id : g.others) covered.add(id);
        }
        return out;
    }

    static List<Game> games(String url) {
        List<Game> out = new ArrayList<>();
        JSONArray a = array(url);
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Game g = Game.listed(o, url);
            if (g.name.regionMatches(true, 0, "[BIOS]", 0, 6)) continue; // a console's system file, not a game
            out.add(g);
        }
        return out;
    }

    /** Yosemite Arcade's own game page (its hint names the screen Back goes to: this one). */
    static void openPage(Activity a, int romId) {
        a.startActivity(new Intent(a, GameActivity.class).putExtra(GameActivity.EXTRA_ROM, romId)
                .putExtra(GameActivity.EXTRA_BACK, TvActivity.placeOf(a)));
    }

    /** A RomM page in the app's RomM view. */
    static void openRoute(Activity a, String route) {
        a.startActivity(new Intent(a, MainActivity.class).putExtra(MainActivity.EXTRA_ROUTE, route)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    /**
     * Play: a streamed console starts Yosemite Arcade's own stream player straight away (its resume picker
     * asks where to start); others open RomM's in-browser player.
     */
    static void play(Activity a, Store store, Game g) {
        How h = how(g.platform);
        if (h == How.STREAMED) playStream(a, store, g.id, 0);
        else if (h == How.HERE) playOnTv(a, g.id);
        else openPage(a, g.id);
    }

    /** Yosemite Arcade's own stream player (its resume picker asks where to start, unless stateId is given). */
    static void playStream(Activity a, Store store, final int romId, final int stateId) {
        start(a, store, romId, i -> {
            if (stateId > 0) i.putExtra(StreamActivity.EXTRA_STATE, stateId);
            return "Library: stream game " + romId + (stateId > 0 ? " from state " + stateId : "")
                    + (i.getStringExtra(StreamActivity.EXTRA_DIRECT) != null ? " (home route)" : "");
        });
    }

    /** What a start adds to the stream's intent (the save state, in-game save or disc picked); it returns its event-log line. */
    private interface Picked { String into(Intent i); }

    /** A start is waiting for the server's address (start): a second press meanwhile starts nothing more. Main thread. */
    private static boolean startWaits;

    /**
     * The one way a stream starts from the library, with what was picked. Right after the server in use was edited or
     * switched its address isn't known for a moment: then it is asked for on a worker (the one ladder, base) and the
     * game starts with the same pick, where it used to open RomM's page for the game without it. Only when RomM
     * answers nowhere does that page open, as before. A screen left meanwhile starts nothing. Main thread.
     */
    private static void start(final Activity a, final Store store, final int romId, final Picked picked) {
        Intent i = startIntent(a, store, romId);
        if (i != null) { go(a, i, picked); return; }
        final Store.Server s = store.active();
        if (s == null) { openRoute(a, "/rom/" + romId); return; }
        if (startWaits) return;
        startWaits = true;
        Work.NET.execute(() -> {
            base(s);
            a.runOnUiThread(() -> {
                startWaits = false;
                Store.Server now = store.active();
                if (!Ui.alive(a) || !a.hasWindowFocus() || now == null || !now.id.equals(s.id)) return;
                Intent late = startIntent(a, store, romId);
                if (late == null) openRoute(a, "/rom/" + romId);
                else go(a, late, picked);
            });
        });
    }

    private static void go(Activity a, Intent i, Picked picked) {
        DebugLog.add(a, DebugLog.EVENT, picked.into(i) + from(a));
        a.startActivity(i);
    }

    /** A stream of the active server, on the address it answered on; null while that address isn't known (LB-D17:
     *  the remembered address is used only when it is this server's, never the one before a switch). */
    private static Intent startIntent(Activity a, Store store, int romId) {
        Store.Server s = store.active();
        String b = base;
        if (s == null || b == null || !s.id.equals(baseServer)) return null;
        return streamIntent(a, s, romId, b);
    }

    /** For the event log: the screen a start came from (Home, a console's page, a game's page...). */
    private static String from(Activity a) { return " from " + a.getClass().getSimpleName(); }

    /** A stream that starts with one of the game's in-game saves (picked on the game page). */
    static void playStreamSave(Activity a, Store store, final int romId, final int saveId) {
        start(a, store, romId, i -> {
            i.putExtra(StreamActivity.EXTRA_SAVE, saveId);
            return "Library: stream game " + romId + " with in-game save " + saveId;
        });
    }

    /** These games without tiles that are only another version of one before them (the one fold for a plain list). */
    static List<Game> once(List<Game> games) {
        List<Game> out = new ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (Game g : games) {
            if (seen.contains(g.id)) continue;
            out.add(g);
            seen.add(g.id);
            for (int id : g.others) seen.add(id);
        }
        return out;
    }

    /** A stream that shows its start screen whatever the Resume setting says ("Pick a save or start fresh"). */
    static void pickStream(Activity a, Store store, final int romId) {
        start(a, store, romId, i -> {
            i.putExtra(StreamActivity.EXTRA_PICK, true);
            return "Library: stream game " + romId + ", asking where to start";
        });
    }

    /** A stream that starts on one disc of a multi-disc game (picked on the game page), without a save state. */
    static void playStreamDisc(Activity a, Store store, final int romId, final int fileId) {
        start(a, store, romId, i -> {
            i.putExtra(StreamActivity.EXTRA_DISC, fileId);
            return "Library: stream game " + romId + " on disc file " + fileId;
        });
    }

    /**
     * Where a stream of this server goes, given the address RomM answers on (apiOrigin). The away address is used
     * when it's https (the stream server's pages need https); else the address in use, which streams when it goes
     * through the proxy in front of the seats (plain http works there), not straight to RomM's own port. At home that would loop out
     * through the router: then the player connects straight to the home machine under the https name
     * ("home route", directHost). The one place this is worked out.
     */
    static Intent streamIntent(Context c, Store.Server s, int romId, String apiOrigin) {
        String home = s.local == null ? null : Romm.origin(s.local);
        String streamOrigin = streamOrigin(s, apiOrigin);
        String direct = null;
        if (home != null && home.equals(apiOrigin) && streamOrigin.startsWith("https://") && !streamOrigin.equals(home)) {
            direct = Uri.parse(home).getHost();
        }
        return StreamActivity.intent(c, romId, apiOrigin, streamOrigin, direct);
    }

    /** The address a game's stream is asked at: the away address when it's https, else the address in use. */
    static String streamOrigin(Store.Server s, String apiOrigin) {
        String away = s.sure(s.remote) ? Romm.origin(s.remote) : null; // (not one saved unchecked: Store.Server.unsure)
        return away != null && away.startsWith("https://") ? away : apiOrigin;
    }

    /**
     * True when the address games would stream from answers a stream seat's path with RomM's website: it goes
     * straight to RomM's own port, not through the proxy in front of the seats, so no game would start (the first
     * run's Check says so before the first game does). False when anything else is there, or nothing answered, or
     * the server streams nothing. Asked plain, with no sign-in. Not on the main thread; after streamed(base).
     */
    static boolean streamsElsewhere(Store.Server s, String base) {
        Set<String> have = streamed;
        if (s == null || base == null || have == null || have.isEmpty()) return false;
        String at = seat;
        return Romm.websiteAt(streamOrigin(s, base) + (at == null ? "/streaming" : at) + StreamSession.socketPath(""));
    }

    private static final Set<String> AWAY_TRIED = new HashSet<>();

    private static final java.util.Map<String, Long> AWAY_TOLD = new java.util.HashMap<>(); // server|name -> last try, or AWAY_SENT
    static final long AWAY_SENT = Long.MAX_VALUE, AWAY_AGAIN_MS = 60_000;

    /** Plain rule (tested): handed over once a run; a try that didn't get through (this admin's rights not read
     *  yet, RomM didn't answer) is made again on a later beacon, a minute on at the soonest. */
    static boolean tellsAway(Long last, long now) { return last == null || last != AWAY_SENT && now - last >= AWAY_AGAIN_MS; }

    /**
     * Someone's app in the hangout says it knows this server by its home address only. When this device knows the
     * away (https) address for sure, it hands it over as a RomM notification: to this person's own account when the
     * name is theirs, to that person's when this person is an admin who may notify others, else not at all. RomM
     * lets nobody else write there, so the device that reads it (Presence.awayNamed) has RomM's word for who sent it.
     * The name in the hangout only picks whose account gets it: a made-up name gets the true address sent to the real
     * person. Once per name a run (tellsAway). Any thread.
     */
    static void tellAway(Context c, final String from, final String base) {
        if (c == null || from == null || from.isEmpty() || base == null) return;
        final Store.Server sv = new Store(c).active();
        final String o = sv == null || !sv.sure(sv.remote) ? null : Romm.origin(sv.remote);
        if (o == null || !o.startsWith("https://")) return;
        final String told = sv.id + "|" + from.toLowerCase(java.util.Locale.ROOT);
        synchronized (AWAY_TOLD) {
            long now = System.currentTimeMillis();
            if (!tellsAway(AWAY_TOLD.get(told), now)) return;
            AWAY_TOLD.put(told, now);
        }
        final Context app = c.getApplicationContext();
        Work.SLOW.execute(() -> {
            boolean mine = from.equalsIgnoreCase(Presence.me(base));
            int to = 0;
            if (mine) to = Presence.myId();
            else if (Presence.canSend(base)) for (String[] u : Presence.users(base)) if (from.equalsIgnoreCase(u[1])) try { to = Integer.parseInt(u[0]); } catch (Exception ignored) { }
            if (to <= 0) return; // not mine, and this person may not notify others (or RomM knows no such person)
            RommApi.Reply r = Presence.send(base, java.util.Collections.singletonList(to), Presence.AWAY_TITLE, o, null, Presence.awayData(o));
            DebugLog.add(app, DebugLog.EVENT, "Library: " + (mine ? "one of my own devices" : from + "'s app") + " knows only this server's home address: the away address "
                    + (r.ok() ? "sent through RomM's notifications" : "not sent (" + r.code + ")"));
            if (r.ok()) synchronized (AWAY_TOLD) { AWAY_TOLD.put(told, AWAY_SENT); }
            // my own: read at once, so RomM's website shows no new notice for it (the other device reads it either way)
            org.json.JSONArray made = mine && r.ok() ? r.array() : null;
            for (int i = 0; made != null && i < made.length(); i++) {
                org.json.JSONObject n = made.optJSONObject(i);
                if (n != null && n.optInt("id") > 0) Presence.read(base, n.optInt("id"));
            }
        });
    }

    /**
     * A server known here by its home address only can't stream: the stream lives on its https address, and RomM's
     * own port answers that path with its website. The away address comes from this person's RomM notifications,
     * read at the home address (Presence.awayNamed: written by one of their own devices or an admin's, tellAway);
     * it is saved as this server's away address only when it also answers as the same RomM as the home address
     * (both asked now). Once per address a run. Any thread.
     */
    static void learnAway(Context c, String away, String from) {
        if (c == null || away == null || !away.startsWith("https://")) return;
        final String o = Romm.origin(away);
        final Store.Server sv = new Store(c).active();
        if (o == null || sv == null || sv.remote != null || sv.local == null) return;
        synchronized (AWAY_TRIED) { if (!AWAY_TRIED.add(sv.id + "|" + o)) return; }
        final Context app = c.getApplicationContext();
        Work.SLOW.execute(() -> {
            Romm.Probe a = Romm.probe(o, 6000), h = Romm.probe(sv.local, 6000);
            boolean same = a.isRomm && h.isRomm && (a.seenAs.contains(sv.id) && h.seenAs.contains(sv.id)
                    || !a.fingerprint.isEmpty() && a.fingerprint.equals(h.fingerprint));
            DebugLog.add(app, DebugLog.EVENT, "Library: " + from + " names this server's away address: "
                    + (same ? "the same RomM, saved" : "not the same RomM there, ignored"));
            if (!same) return;
            MAIN.post(() -> {
                Store st = new Store(app);
                for (Store.Server s : st.servers()) {
                    if (s.id.equals(sv.id) && s.remote == null) { s.readdress(s.local, o, false, s.sure(s.local)); st.save(s); } // (as sure as the home address it matched)
                }
            });
        });
    }

    /** RomM's in-browser player on this TV. */
    static void playOnTv(Activity a, int romId) {
        DebugLog.add(a, DebugLog.EVENT, "Library: play game " + romId + " on this TV");
        openRoute(a, "/rom/" + romId + "/ejs?arcadeplay=1"); // tv.js presses RomM's Play: no RomM launch screen
    }

    /** A change to RomM (PUT / POST / DELETE with its sign-in and CSRF check). Not on the main thread. */
    static RommApi.Reply send(Store.Server s, String method, String path, String json) {
        String b = base(s);
        if (b == null) return null;
        RommApi.Reply r = RommApi.call(method, b + path, json);
        if (r != null && r.ok() && path.startsWith("/api/collections")) COLLECTION_CHANGES.incrementAndGet();
        return r;
    }

    /** Every change to a collection RomM saved this run (a heart, a game in or out), for screens that list them. */
    private static final java.util.concurrent.atomic.AtomicInteger COLLECTION_CHANGES = new java.util.concurrent.atomic.AtomicInteger();

    static int collectionChanges() { return COLLECTION_CHANGES.get(); }

    // ---- pictures ------------------------------------------------------------------------------

    /** RomM's picture of a console (its own colour art). */
    static String consoleArt(String slug) {
        // RomM files two consoles' art under another name than their slug.
        if ("beena".equals(slug)) slug = "advanced-pico-beena";
        else if ("studybox".equals(slug)) slug = "study-box";
        return "/assets/platforms/" + slug + ".ico";
    }

    /** A cover already decoded at one of these sizes (w, h pairs), or null: nothing is fetched. */
    static Bitmap cached(String path, int... sizes) {
        if (path == null || path.isEmpty()) return null;
        for (int i = 0; i + 1 < sizes.length; i += 2) {
            String key = path + "@" + sizes[i] + "x" + sizes[i + 1];
            Bitmap b = MEM.get(key + "w"); // a cover made whole for that box (see cover)
            if (b == null) b = MEM.get(key);
            if (b != null) return b;
        }
        return null;
    }

    /** This picture at whatever size is in memory (the biggest), or null. Nothing is fetched. */
    static Bitmap cachedAny(String path) {
        if (path == null || path.isEmpty()) return null;
        Bitmap best = null;
        for (java.util.Map.Entry<String, Bitmap> e : MEM.snapshot().entrySet()) {
            if (!e.getKey().startsWith(path + "@")) continue;
            if (best == null || e.getValue().getWidth() > best.getWidth()) best = e.getValue();
        }
        return best;
    }

    /**
     * Sets a RomM picture into an ImageView, from memory or fetched in the background (the view's tag
     * guards against a recycled view getting an older picture). path: an API cover path or /assets/... path.
     */
    static void picture(final Context c, final ImageView v, final String path, final int w, final int h) {
        picture(c, v, path, w, h, false);
    }

    /**
     * A game's cover for a box of w x h, shown whole whatever shape the console's boxes have: art that is
     * not the box's shape sits complete on a blurred, darkened copy of itself instead of being cut.
     */
    static void cover(Context c, ImageView v, String path, int w, int h) {
        picture(c, v, path, w, h, true);
    }

    /** As cover, and `failed` runs as for picture's (a game's cover: Covers.same, which puts the stand-in in). */
    static void cover(Context c, ImageView v, String path, int w, int h, Runnable failed) {
        picture(c, v, path, w, h, true, failed);
    }

    /** The whole picture in a w x h bitmap (see cover). A picture that is nearly the box's shape comes back as it is. */
    static Bitmap whole(Bitmap src, int w, int h) {
        if (src == null || w <= 0 || h <= 0 || src.getWidth() <= 0 || src.getHeight() <= 0) return src;
        float shape = (src.getWidth() / (float) src.getHeight()) / (w / (float) h);
        if (shape > .93f && shape < 1.07f) return src; // filling the box cuts a sliver nobody misses
        try {
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(out);
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG | android.graphics.Paint.ANTI_ALIAS_FLAG);
            // behind: the picture itself filling the box, blurred by going through a very small copy
            int tw = Math.max(2, Math.round(src.getWidth() * 24f / Math.max(src.getWidth(), src.getHeight())));
            int th = Math.max(2, Math.round(src.getHeight() * 24f / Math.max(src.getWidth(), src.getHeight())));
            Bitmap tiny = Bitmap.createScaledBitmap(src, tw, th, true);
            float fill = Math.max(w / (float) tw, h / (float) th);
            android.graphics.RectF to = new android.graphics.RectF((w - tw * fill) / 2f, (h - th * fill) / 2f, (w + tw * fill) / 2f, (h + th * fill) / 2f);
            cv.drawBitmap(tiny, null, to, p);
            if (tiny != src) tiny.recycle();
            cv.drawColor(Look.alpha(Look.VEIL, 0x8C)); // the page colour over it: the bands stay quiet beside the art
            // in front: the whole picture, as large as fits
            float fit = Math.min(w / (float) src.getWidth(), h / (float) src.getHeight());
            float fw = src.getWidth() * fit, fh = src.getHeight() * fit;
            cv.drawBitmap(src, null, new android.graphics.RectF((w - fw) / 2f, (h - fh) / 2f, (w + fw) / 2f, (h + fh) / 2f), p);
            return out;
        } catch (OutOfMemoryError e) {
            trimMemory();
            return src;
        }
    }

    /** Told a picture's shape (width / height) once it is known. */
    interface Shape { void is(float shape); }

    /**
     * A game's cover h pixels high at whatever width its art has (Covers: "Box's own shape"). `seen` hears the
     * shape on the main thread, at once when the picture is in memory; `failed` (or null) as for picture's.
     */
    static void natural(final Context c, final ImageView v, final String path, final int h, final Shape seen, final Runnable failed) {
        final String key = path + "@h" + h;
        v.setTag(key);
        Bitmap hit = path == null || path.isEmpty() ? null : MEM.get(key);
        if (hit != null) { v.setImageBitmap(hit); seen.is(hit.getWidth() / (float) hit.getHeight()); return; }
        v.setImageDrawable(null);
        final String b = base;
        final int g = pictures;
        if (path == null || path.isEmpty() || b == null) { failLater(v, key, failed); return; }
        final Context app = c.getApplicationContext();
        Work.PICS.execute(() -> {
            if (!key.equals(v.getTag()) || closed(v)) return; // scrolled away already, or its screen closed (review L9)
            final Bitmap bm = RommPictures.image(app, b, path, 1, h); // sized by its height alone
            if (bm == null || bm.getHeight() <= 0) { failLater(v, key, failed); return; }
            keep(g, key, bm);
            MAIN.post(() -> { if (key.equals(v.getTag())) { v.setImageBitmap(bm); seen.is(bm.getWidth() / (float) bm.getHeight()); } });
        });
    }

    /** The screen the view is on has closed: its pictures queued behind the next screen's are not fetched (review L9). */
    private static boolean closed(android.view.View v) {
        Context c = v.getContext();
        while (c instanceof android.content.ContextWrapper && !(c instanceof android.app.Activity)) c = ((android.content.ContextWrapper) c).getBaseContext();
        return c instanceof android.app.Activity && (((android.app.Activity) c).isFinishing() || ((android.app.Activity) c).isDestroyed());
    }

    private static void picture(final Context c, final ImageView v, final String path, final int w, final int h, final boolean whole) {
        picture(c, v, path, w, h, whole, null);
    }

    /**
     * As picture, and `failed` runs on the main thread when it can't be shown (no address, the server didn't give it,
     * not a picture), unless the view was given another picture since. Nothing runs when it was shown.
     */
    static void picture(Context c, ImageView v, String path, int w, int h, Runnable failed) {
        picture(c, v, path, w, h, false, failed);
    }

    private static void picture(final Context c, final ImageView v, final String path, final int w, final int h, final boolean whole,
                                final Runnable failed) {
        final String key = path + "@" + w + "x" + h + (whole ? "w" : "");
        v.setTag(key);
        Bitmap hit = path == null || path.isEmpty() ? null : MEM.get(key);
        if (hit != null) { v.setImageBitmap(hit); return; }
        v.setImageDrawable(null);
        final String b;
        b = base;
        final int g = pictures;
        if (path == null || path.isEmpty() || b == null) { failLater(v, key, failed); return; }
        final Context app = c.getApplicationContext();
        Work.PICS.execute(() -> {
            if (!key.equals(v.getTag()) || closed(v)) return; // scrolled away already, or its screen closed (review L9)
            Bitmap got = RommPictures.image(app, b, path, w, h);
            if (got == null) { failLater(v, key, failed); return; }
            final Bitmap bm = whole ? whole(got, w, h) : got;
            keep(g, key, bm);
            MAIN.post(() -> { if (key.equals(v.getTag())) v.setImageBitmap(bm); });
        });
    }

    /** `failed` on the main thread, unless the view was given another picture since (its tag moved on). */
    private static void failLater(final ImageView v, final String key, final Runnable failed) {
        if (failed != null) MAIN.post(() -> { if (key.equals(v.getTag())) failed.run(); });
    }

    /** Told a picture once it is read, on the main thread; null when it couldn't be. */
    interface Got { void got(Bitmap b); }

    /**
     * A picture for w x h (whole: as cover), not for one view: for a bitmap several views share. From memory at once when
     * it is there (at this size, or larger at any size when `anySize`), else read in the background.
     */
    static void load(Context c, final String path, final int w, final int h, final boolean whole, boolean anySize, final Got done) {
        final String key = path + "@" + w + "x" + h + (whole ? "w" : "");
        Bitmap hit = path == null || path.isEmpty() ? null : MEM.get(key);
        if (hit == null && anySize && !whole) {
            Bitmap any = cachedAny(path);
            if (any != null && any.getWidth() >= w / 2) hit = any; // a bigger one, or one near enough, as it is
        }
        if (hit != null) { done.got(hit); return; }
        final String b = base;
        final int g = pictures;
        if (path == null || path.isEmpty() || b == null) { done.got(null); return; }
        final Context app = c.getApplicationContext();
        Work.PICS.execute(() -> {
            Bitmap got = RommPictures.image(app, b, path, w, h);
            final Bitmap bm = got == null ? null : whole ? whole(got, w, h) : got;
            keep(g, key, bm);
            MAIN.post(() -> done.got(bm));
        });
    }
}
