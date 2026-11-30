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

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The native library screens' link to RomM (milestone 6): which address answers, JSON with the app's
 * RomM sign-in, pictures (covers, console art) through the picture cache plus a small memory cache,
 * and how a game is opened or played.
 */
final class Library {

    private Library() { }

    static final ExecutorService WORK = Executors.newFixedThreadPool(3);
    private static final ExecutorService PICS = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(48 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    // ---- which address -------------------------------------------------------------------------

    private static String base, baseServer;
    private static boolean baseHome;
    private static long baseAt;

    /** The address that answers (home first), remembered for a minute. Not on the main thread. */
    static synchronized String base(Store.Server s) {
        long now = System.currentTimeMillis();
        if (base != null && s.id.equals(baseServer) && now - baseAt < 60_000) return base;
        String pick = null;
        boolean home = false;
        if (s.local != null) {
            Romm.Probe p = Romm.probe(s.local, 1500);
            if (!p.isRomm) p = Romm.probe(s.local, 3000); // Wi-Fi waking up
            if (p.isRomm) { pick = p.base; home = true; }
        }
        if (pick == null && s.remote != null) {
            Romm.Probe p = Romm.probe(s.remote, 6000);
            if (p.isRomm) pick = p.base;
        }
        if (pick == null) return base != null && s.id.equals(baseServer) ? base : null;
        base = Romm.origin(pick);
        baseServer = s.id;
        baseHome = home;
        baseAt = now;
        return base;
    }

    static synchronized boolean atHome() { return baseHome; }

    /** The address found last time for this server, without asking (null: not known yet). */
    static synchronized String known(Store.Server s) {
        return base != null && s != null && s.id.equals(baseServer) ? base : null;
    }

    // ---- JSON ----------------------------------------------------------------------------------

    static String get(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Accept", "application/json");
            String ck = android.webkit.CookieManager.getInstance().getCookie(url);
            if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            if (c.getResponseCode() != 200) return null;
            return Romm.read(c.getInputStream());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static JSONObject json(String url) {
        try { String s = get(url); return s == null ? null : new JSONObject(s); } catch (Exception e) { return null; }
    }

    /** A JSON array, or a paged answer's "items". */
    static JSONArray array(String url) {
        try {
            String s = get(url);
            if (s == null) return null;
            Object v = new org.json.JSONTokener(s).nextValue();
            if (v instanceof JSONArray) return (JSONArray) v;
            if (v instanceof JSONObject) return ((JSONObject) v).optJSONArray("items");
        } catch (Exception ignored) { }
        return null;
    }

    static String enc(String s) {
        return Uri.encode(s == null ? "" : s);
    }

    // ---- what plays where ----------------------------------------------------------------------

    private static Set<String> streamed;
    private static String streamedBase;

    /** Console slugs the server streams (its stream containers). Not on the main thread. */
    static synchronized Set<String> streamed(String base) {
        if (streamed != null && base.equals(streamedBase)) return streamed;
        Set<String> out = new HashSet<>();
        JSONObject sc = json(base + "/api/streaming/config");
        JSONArray cont = sc == null || !sc.optBoolean("enabled") ? null : sc.optJSONArray("containers");
        if (cont != null) for (int i = 0; i < cont.length(); i++) {
            JSONObject o = cont.optJSONObject(i);
            if (o != null && !o.optString("platform").isEmpty()) out.add(o.optString("platform"));
        }
        if (sc != null) { streamed = out; streamedBase = base; }
        return out;
    }

    static boolean playsOnTv(String slug) {
        return HomeData.EJS.contains(slug);
    }

    // ---- a game --------------------------------------------------------------------------------

    static final class Game {
        int id;
        String name = "", platform = "", platformName = "", cover = "";
        long lastPlayed;
        boolean favorite;

        static Game from(JSONObject o) {
            Game g = new Game();
            g.id = o.optInt("id");
            g.name = o.optString("name", o.optString("fs_name_no_ext", ""));
            g.platform = o.optString("platform_slug", "");
            g.platformName = o.optString("platform_display_name", o.optString("platform_name", g.platform));
            g.cover = o.isNull("path_cover_large") ? "" : o.optString("path_cover_large", "");
            if (g.cover.isEmpty() && !o.isNull("path_cover_small")) g.cover = o.optString("path_cover_small", "");
            JSONObject ru = o.optJSONObject("rom_user");
            String lp = ru != null && !ru.isNull("last_played") ? ru.optString("last_played") : "";
            g.lastPlayed = StreamScreens.isoTime(lp);
            g.favorite = ru != null && ru.optBoolean("is_favorite");
            return g;
        }
    }

    static List<Game> games(String url) {
        List<Game> out = new ArrayList<>();
        JSONArray a = array(url);
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) out.add(Game.from(o));
        }
        return out;
    }

    /** RomM's game page (for now: our own game page is the next milestone). */
    static void openPage(Activity a, int romId) {
        openRoute(a, "/rom/" + romId);
    }

    /** A RomM page in the app's RomM view. */
    static void openRoute(Activity a, String route) {
        a.startActivity(new Intent(a, MainActivity.class).putExtra(MainActivity.EXTRA_ROUTE, route)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    /**
     * Play: a streamed console starts Arcade TV's own stream player straight away (its resume picker
     * asks where to start); others open RomM's in-browser player.
     */
    static void play(Activity a, Store store, Game g) {
        Store.Server s = store.active();
        String b;
        synchronized (Library.class) { b = base; }
        if (s == null || b == null) { openPage(a, g.id); return; }
        boolean isStreamed;
        synchronized (Library.class) { isStreamed = streamed != null && streamed.contains(g.platform); }
        if (isStreamed && store.nativeStreams()) {
            String away = s.remote == null ? null : Romm.origin(s.remote);
            String home = s.local == null ? null : Romm.origin(s.local);
            String streamOrigin = away != null && away.startsWith("https://") ? away : b;
            String direct = null;
            if (home != null && home.equals(b) && streamOrigin.startsWith("https://") && !streamOrigin.equals(home)) {
                direct = Uri.parse(home).getHost();
            }
            DebugLog.add(a, DebugLog.EVENT, "Library: play " + g.name + " (stream" + (direct != null ? ", home route" : "") + ")");
            a.startActivity(StreamActivity.intent(a, g.id, b, streamOrigin, direct));
        } else if (isStreamed) {
            openRoute(a, "/rom/" + g.id + "/stream");
        } else {
            DebugLog.add(a, DebugLog.EVENT, "Library: play " + g.name + " (in the browser)");
            openRoute(a, "/rom/" + g.id + "/ejs");
        }
    }

    // ---- pictures ------------------------------------------------------------------------------

    /** RomM's picture of a console (its own colour art). */
    static String consoleArt(String slug) {
        return "/assets/platforms/" + slug + ".ico";
    }

    /**
     * Sets a RomM picture into an ImageView, from memory or fetched in the background (the view's tag
     * guards against a recycled view getting an older picture). path: an API cover path or /assets/... path.
     */
    static void picture(final Context c, final ImageView v, final String path, final int w, final int h) {
        final String key = path + "@" + w + "x" + h;
        v.setTag(key);
        Bitmap hit = path == null || path.isEmpty() ? null : MEM.get(key);
        if (hit != null) { v.setImageBitmap(hit); return; }
        v.setImageDrawable(null);
        if (path == null || path.isEmpty()) return;
        final String b;
        synchronized (Library.class) { b = base; }
        if (b == null) return;
        final Context app = c.getApplicationContext();
        PICS.execute(() -> {
            if (!key.equals(v.getTag())) return; // scrolled away already
            Bitmap bm = HomeData.image(app, b, path, w, h);
            if (bm == null) return;
            MEM.put(key, bm);
            MAIN.post(() -> { if (key.equals(v.getTag())) v.setImageBitmap(bm); });
        });
    }
}
