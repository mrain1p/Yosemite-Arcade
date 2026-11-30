package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the Arcade TV home screen shows about the server, fetched in the background with the
 * app's RomM sign-in: who is signed in, which systems stream and which play on the TV, and three
 * shelves of covers (recently played, favorites, recently added). Kept in memory so coming back
 * to the home screen shows the last answer straight away.
 */
final class HomeData {

    static final class Shelf {
        final String label;
        final List<Bitmap> covers = new ArrayList<>();
        Shelf(String label) { this.label = label; }
    }

    String base;            // address that answered
    boolean home;           // the home-network address
    boolean reachable;
    String version = "";
    long delayMs = -1;
    String user;            // null: not signed in
    final List<String> streams = new ArrayList<>();
    final List<String> onTv = new ArrayList<>();
    int onTvMore;
    final List<Shelf> shelves = new ArrayList<>();

    private static HomeData last;
    private static String lastServer;

    /** The last answer for this server, or null. */
    static synchronized HomeData cached(Store.Server s) {
        return s != null && s.id.equals(lastServer) ? last : null;
    }

    private static synchronized void remember(Store.Server s, HomeData d) {
        last = d;
        lastServer = s.id;
    }

    /**
     * Systems RomM 5.4.1 plays in the browser (EmulatorJS; frontend/src/utils _EJS_CORES_MAP).
     * Not served by its API. Left out: PSP and DOS, whose cores need multi-threading (https + a
     * proxy header), which a TV usually doesn't have.
     */
    private static final Set<String> EJS = new HashSet<>(Arrays.asList(
            "3do", "acpc", "amiga", "amiga-cd32", "arcade", "neogeoaes", "neogeomvs", "atari2600", "atari-2600-plus",
            "atari5200", "atari7800", "c-plus-4", "c64", "cpet", "commodore-64c", "c128", "commmodore-128",
            "colecovision", "doom", "jaguar", "lynx", "atari-lynx-mkii", "neo-geo-pocket", "neo-geo-pocket-color",
            "nes", "famicom", "fds", "game-televisison", "new-style-nes", "n64", "ique-player", "nds",
            "nintendo-ds-lite", "nintendo-dsi", "nintendo-dsi-xl", "gb", "game-boy-pocket", "game-boy-light", "gba",
            "game-boy-adavance-sp", "game-boy-micro", "gbc", "pc-fx", "psx", "philips-cd-i", "segacd", "sega32",
            "gamegear", "sms", "sega-mark-iii", "sega-game-box-9", "sega-master-system-ii",
            "master-system-super-compact", "master-system-girl", "genesis", "sega-mega-drive-2-slash-genesis",
            "sega-mega-jet", "mega-pc", "tera-drive", "sega-nomad", "saturn", "snes", "sfam",
            "super-nintendo-original-european-version", "super-famicom-shvc-001", "super-famicom-jr-model-shvc-101",
            "new-style-super-nes-model-sns-101", "tg16", "turbografx-cd", "supergrafx", "vic-20", "virtualboy",
            "wonderswan", "swancrystal", "wonderswan-color", "zxs"));

    /** Short names people use on a TV; others fall back to RomM's abbreviation or name. */
    private static final Map<String, String> SHORT = new HashMap<>();
    static {
        String[] p = {"ngc", "GameCube", "wii", "Wii", "wiiu", "Wii U", "ps2", "PS2", "psx", "PS1", "ps3", "PS3",
                "psp", "PSP", "psvita", "Vita", "n64", "N64", "dc", "Dreamcast", "nes", "NES", "snes", "SNES",
                "genesis", "Genesis", "gb", "Game Boy", "gbc", "Game Boy Color", "gba", "GBA", "nds", "DS",
                "3ds", "3DS", "sms", "Master System", "gamegear", "Game Gear", "segacd", "Sega CD", "sega32", "32X",
                "saturn", "Saturn", "tg16", "TurboGrafx-16", "atari2600", "Atari 2600", "atari7800", "Atari 7800",
                "lynx", "Lynx", "jaguar", "Jaguar", "c64", "C64", "amiga", "Amiga", "arcade", "Arcade",
                "neo-geo-pocket-color", "Neo Geo Pocket Color", "virtualboy", "Virtual Boy", "switch", "Switch",
                "xbox", "Xbox", "xbox360", "Xbox 360", "wonderswan-color", "WonderSwan Color", "colecovision", "ColecoVision"};
        for (int i = 0; i < p.length; i += 2) SHORT.put(p[i], p[i + 1]);
    }

    /** Fetch everything (blocking: call on a background thread). */
    static HomeData load(Context c, Store.Server s, int coverW, int coverH) {
        HomeData d = new HomeData();
        Romm.Probe p = null;
        long t0 = System.currentTimeMillis();
        if (s.local != null) {
            p = Romm.probe(s.local, 1500);
            if (p.isRomm) { d.home = true; d.delayMs = System.currentTimeMillis() - t0; }
        }
        if (p == null || !p.isRomm) {
            t0 = System.currentTimeMillis();
            Romm.Probe a = s.remote == null ? null : Romm.probe(s.remote, 5000);
            if (a != null && a.isRomm) { p = a; d.delayMs = System.currentTimeMillis() - t0; }
        }
        if (p == null || !p.isRomm) { if (cached(s) == null) remember(s, d); return d; }
        d.reachable = true;
        d.base = p.base;
        // the first request includes setting up the connection: time a second one for the delay
        long t1 = System.currentTimeMillis();
        if (Romm.probe(d.base, 3000).isRomm) d.delayMs = System.currentTimeMillis() - t1;
        d.version = p.version;

        JSONObject me = json(d.base + "/api/users/me");
        if (me != null) d.user = me.optString("username", null);

        // systems: names, how many games, which stream (the server's streaming containers)
        Map<String, String> names = new HashMap<>();
        List<JSONObject> plats = new ArrayList<>();
        JSONArray pa = jsonArray(d.base + "/api/platforms");
        if (pa != null) for (int i = 0; i < pa.length(); i++) {
            JSONObject o = pa.optJSONObject(i);
            if (o == null || o.optInt("rom_count") <= 0) continue;
            plats.add(o);
            String slug = o.optString("slug");
            String n = SHORT.get(slug);
            if (n == null) n = o.optString("custom_name", "");
            if (n.isEmpty()) n = o.optString("display_name", o.optString("name", slug));
            names.put(slug, n);
        }
        Set<String> streamed = new HashSet<>();
        JSONObject sc = json(d.base + "/api/streaming/config");
        JSONArray cont = sc == null || !sc.optBoolean("enabled") ? null : sc.optJSONArray("containers");
        if (cont != null) for (int i = 0; i < cont.length(); i++) {
            String slug = cont.optJSONObject(i) == null ? null : cont.optJSONObject(i).optString("platform");
            if (slug == null || streamed.contains(slug)) continue;
            streamed.add(slug);
            if (names.containsKey(slug)) d.streams.add(names.get(slug));
        }
        java.util.Collections.sort(plats, (a, b) -> b.optInt("rom_count") - a.optInt("rom_count"));
        for (JSONObject o : plats) {
            String slug = o.optString("slug");
            if (!EJS.contains(slug) || streamed.contains(slug)) continue;
            if (d.onTv.size() < 6) d.onTv.add(names.get(slug)); else d.onTvMore++;
        }

        // cover shelves
        d.shelf(c, "Recently played", "/api/roms?order_by=last_played&order_dir=desc&limit=20", coverW, coverH, true);
        d.shelf(c, "Favorites", "/api/roms?favorite=true&limit=20", coverW, coverH, false);
        d.shelf(c, "Recently added", "/api/roms?order_by=created_at&order_dir=desc&limit=20", coverW, coverH, false);
        remember(s, d);
        return d;
    }

    private void shelf(Context c, String label, String query, int w, int h, boolean playedOnly) {
        JSONObject r = json(base + query);
        JSONArray items = r == null ? null : r.optJSONArray("items");
        if (items == null) return;
        Shelf sh = new Shelf(label);
        ImageCache cache = ImageCache.shared(c);
        for (int i = 0; i < items.length() && sh.covers.size() < 5; i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            if (playedOnly && it.isNull("last_played") && it.optJSONObject("rom_user") != null
                    && it.optJSONObject("rom_user").isNull("last_played")) continue;
            String cover = it.optString("path_cover_large", "");
            if (cover.isEmpty()) continue;
            String rel = cover.replaceFirst("^/?(assets/romm/resources/)?", "");
            String path = ImageCache.RESOURCES + rel;
            String q = null;
            int qi = path.indexOf('?');
            if (qi >= 0) { q = path.substring(qi + 1); path = path.substring(0, qi); }
            ImageCache.Hit hit = cache.get(base + path + (q == null ? "" : "?" + q), path, q);
            if (hit == null) continue;
            Bitmap bm = decode(hit, w, h);
            if (bm != null) sh.covers.add(bm);
        }
        if (!sh.covers.isEmpty()) shelves.add(sh);
    }

    /**
     * A RomM picture (a cover path from the API, or a screenshot's download path) through the picture
     * cache, decoded for about w x h. Null when there's none or it can't be fetched. Not on the main thread.
     */
    static Bitmap image(Context c, String base, String apiPath, int w, int h) {
        if (apiPath == null || apiPath.isEmpty() || "null".equals(apiPath)) return null;
        String path = apiPath.startsWith("/api/") || apiPath.startsWith("/assets/") ? apiPath
                : ImageCache.RESOURCES + apiPath.replaceFirst("^/?(assets/romm/resources/)?", "");
        String q = null;
        int qi = path.indexOf('?');
        if (qi >= 0) { q = path.substring(qi + 1); path = path.substring(0, qi); }
        ImageCache.Hit hit = ImageCache.shared(c).get(base + path + (q == null ? "" : "?" + q), path, q);
        return hit == null ? null : decode(hit, w, h);
    }

    private static Bitmap decode(ImageCache.Hit hit, int w, int h) {
        try (java.io.InputStream in = hit.body) {
            byte[] bytes = readAll(in);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static String get(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(10000);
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

    private static JSONObject json(String url) {
        try { String s = get(url); return s == null ? null : new JSONObject(s); } catch (Exception e) { return null; }
    }

    private static JSONArray jsonArray(String url) {
        try {
            String s = get(url);
            if (s == null) return null;
            Object v = new org.json.JSONTokener(s).nextValue();
            if (v instanceof JSONArray) return (JSONArray) v;
            if (v instanceof JSONObject) return ((JSONObject) v).optJSONArray("items");
        } catch (Exception ignored) { }
        return null;
    }
}
