package com.yosemite.arcade;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Recognises a saved server by its own covers. RomM 5.6 tells a device that isn't signed in none of its consoles, and
 * those were how this server was told from another RomM at the same home address before its sign-in went there (rule
 * 3). RomM still serves a game's cover to anyone, at a path with that server's own numbers in it. So a few covers are
 * remembered (path and the SHA-1 of what is there), learnt signed in at an address that is already trusted, and asked
 * for without a sign-in wherever RomM answers and names no consoles. Blocking calls: never on the main thread.
 */
final class Witness {
    private Witness() { }

    /** Covers remembered for a server, and how many of them must be there again (all, when fewer are known). */
    static final int KEEP = 5, NEED = 2;
    /** Learnt again after this long: covers change as games are matched again. */
    private static final long AGAIN_MS = 24 * 3600_000L;
    /** The biggest picture read. */
    private static final int MAX = 2_000_000;

    private static volatile Context app; // (null in the plain tests)
    private static final Map<String, Long> LEARNT = new HashMap<>();

    /** ArcadeApp, before any screen: a first look at an address made without it knew no server by its covers. */
    static void init(Context c) { app = c; }

    /** How a cover is fetched: its SHA-1, or null. (The tests put their own in.) */
    interface There { String sha1(String path); }

    /** The covers known are there again: NEED of them, or all of them when fewer are known. None known: false. */
    static boolean matches(Map<String, String> known, There there) {
        int need = Math.min(NEED, known.size()), left = known.size(), same = 0;
        if (need == 0) return false;
        for (Map.Entry<String, String> k : known.entrySet()) {
            if (k.getValue().equals(there.sha1(k.getKey())) && ++same >= need) return true;
            if (same + --left < need) return false;
        }
        return false;
    }

    /** The ids of the saved servers whose covers are at base. */
    static Set<String> at(String base) {
        Set<String> ids = new TreeSet<>();
        Context c = app;
        if (c == null) return ids;
        for (Store.Server s : new Store(c).servers()) {
            if (matches(s.covers, path -> sha1(base, path))) ids.add(s.id);
        }
        return ids;
    }

    /** s was recognised at base (Auth.answeredAt): its covers are learnt from there, at most once a day a run. */
    static void learn(Store.Server s, String base) {
        final Context c = app;
        if (c == null || s == null || base == null) return;
        final String id = s.id;
        synchronized (LEARNT) {
            Long at = LEARNT.get(id);
            long now = android.os.SystemClock.elapsedRealtime();
            if (at != null && now - at < AGAIN_MS) return;
            LEARNT.put(id, now);
        }
        Work.SLOW.execute(() -> {
            Map<String, String> found = new TreeMap<>();
            JSONObject page = RommApi.json(base + "/api/roms?limit=40&offset=0&order_by=id&order_dir=asc"); // (signed only for the server in use)
            JSONArray games = page == null ? null : page.optJSONArray("items");
            for (int i = 0; games != null && i < games.length() && found.size() < KEEP; i++) {
                String path = path(RommApi.str(games.optJSONObject(i), "path_cover_small"));
                String sha = path == null ? null : sha1(base, path);
                if (sha != null && !found.containsValue(sha)) found.put(path, sha); // (the same stand-in picture twice says nothing)
            }
            if (found.isEmpty()) { // not signed in yet, or nobody answered: asked again at the next answer, a minute on
                synchronized (LEARNT) { LEARNT.put(id, android.os.SystemClock.elapsedRealtime() - AGAIN_MS + 60_000); }
                return;
            }
            if (new Store(c).learnCovers(id, found)) DebugLog.add(c, DebugLog.EVENT, "Servers: " + found.size() + " covers kept to recognise this server by");
        });
    }

    /** A cover as the API names it, as the path it is served at without its version; null: not one of RomM's own pictures. */
    static String path(String cover) {
        if (cover == null || cover.isEmpty()) return null;
        int q = cover.indexOf('?');
        String p = q < 0 ? cover : cover.substring(0, q);
        if (p.contains("://") || p.contains("..")) return null;
        return p.startsWith(ImageCache.RESOURCES) ? p : ImageCache.RESOURCES + p.replaceFirst("^/?(assets/romm/resources/)?", "");
    }

    /** The SHA-1 of the picture at base + path, asked plainly: no sign-in, no forward followed. Null: none there. */
    private static String sha1(String base, String path) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + path.replace(" ", "%20")).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(5000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept", "image/png,image/jpeg"); // (RomM sends another format to who takes it: always the same one here)
            String type = c.getResponseCode() == 200 ? c.getContentType() : null;
            if (type == null || !type.toLowerCase(java.util.Locale.US).startsWith("image/")) return null; // (RomM's website answers what it doesn't know)
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX) return null;
                }
            }
            StringBuilder b = new StringBuilder();
            for (byte x : java.security.MessageDigest.getInstance("SHA-1").digest(out.toByteArray())) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
