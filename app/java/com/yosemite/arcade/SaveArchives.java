package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * RomM's in-game save archives for streamed games ("<game> [dolphin 2026-12-03 17-25-33].saves.zip"). The stream
 * server files one on EVERY quit, also "Quit without saving", and each holds the emulator's whole save folder: the
 * memory card or battery save, plus a copy of the save state and system files that change on every run (GameCube
 * SRAM.raw, the archive's own manifest). So RomM's content_hash differs every time, even when the game never saved.
 *
 * {@link #card} reads only an archive's file list (the zip's central directory, a few KB from its end via a range
 * download) and fingerprints the game's own save files by their CRCs: two archives with the same card mean nothing
 * was saved in the game in between. Worker threads only.
 */
final class SaveArchives {

    private SaveArchives() { }

    /** Fingerprints by "base|save id": archives never change in place (a rewrite writes the same bytes back). */
    private static final Map<String, String> CARDS = java.util.Collections.synchronizedMap(new LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 400; }
    });

    /** A stream save archive (not an in-browser game's .srm, not something uploaded by hand). */
    static boolean isArchive(JSONObject sv) {
        return sv != null && RommApi.str(sv, "file_name").endsWith(".saves.zip") && !sv.optBoolean("missing_from_fs");
    }

    /**
     * The game's own save files in this archive as "name:crc;..." sorted; "" when it holds none (a state copy only),
     * null when it couldn't be read. Two equal cards = the same in-game save.
     */
    static String card(String base, int saveId) {
        String key = base + "|" + saveId;
        String c = CARDS.get(key);
        if (c != null) return c;
        c = readCard(base + "/api/saves/" + saveId + "/content");
        if (c != null) CARDS.put(key, c);
        return c;
    }

    static String card(String base, JSONObject sv) { return sv == null || !isArchive(sv) ? null : card(base, sv.optInt("id")); }

    /** Both readable and the same game save files. */
    static boolean sameCard(String base, JSONObject a, JSONObject b) {
        String x = card(base, a), y = x == null ? null : card(base, b);
        return x != null && x.equals(y);
    }

    /** Both readable and different (a real in-game save happened between them). */
    static boolean differentCard(String base, JSONObject a, JSONObject b) {
        String x = card(base, a), y = x == null ? null : card(base, b);
        return x != null && y != null && !x.equals(y);
    }

    private static String readCard(String url) {
        Object[] t = RommApi.range(url, "bytes=-65536", 1 << 20);
        if (t == null) return null;
        byte[] b = (byte[]) t[0];
        long total = (Long) t[1];
        long start = (Boolean) t[2] ? total - b.length : 0;
        int e = -1;
        for (int i = b.length - 22; i >= 0; i--) if (u32(b, i) == 0x06054b50L) { e = i; break; }
        if (e < 0) return null;
        long cdSize = u32(b, e + 12), cdOff = u32(b, e + 16);
        if (cdOff == 0xFFFFFFFFL || cdSize > (4 << 20)) return null; // zip64: never seen from the stream server
        byte[] cd = b;
        int at = (int) (cdOff - start);
        if (cdOff < start) {
            Object[] r = RommApi.range(url, "bytes=" + cdOff + "-" + (cdOff + cdSize - 1), 4 << 20);
            if (r == null || !(Boolean) r[2]) return null;
            cd = (byte[]) r[0];
            at = 0;
        }
        int end = at + (int) cdSize;
        if (at < 0 || end > cd.length) return null;
        TreeMap<String, Long> files = new TreeMap<>();
        while (at + 46 <= end && u32(cd, at) == 0x02014b50L) {
            long crc = u32(cd, at + 16);
            int nl = u16(cd, at + 28), xl = u16(cd, at + 30), cl = u16(cd, at + 32);
            if (at + 46 + nl > end) return null;
            String name = new String(cd, at + 46, nl, StandardCharsets.UTF_8);
            if (isGameFile(name)) files.put(name, crc);
            at += 46 + nl + xl + cl;
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Long> f : files.entrySet()) sb.append(f.getKey()).append(':').append(Long.toHexString(f.getValue())).append(';');
        return sb.toString();
    }

    /**
     * The game's own saves, not what changes on every run: the archive's manifest, save state copies
     * (Dolphin StateSaves/, RetroArch states/, PCSX2 sstates/), clock files, GameCube SRAM, Wii / Wii U / 3DS
     * system files, Hatari NVRAM (the Atari ST emulator's settings, not a game save; only that exact name, since
     * other cores keep real saves and high scores under .nvram names).
     */
    static boolean isGameFile(String name) {
        String n = name.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (n.isEmpty() || n.endsWith("/")) return false;
        if (n.equals(".broker-manifest.json") || n.endsWith(".rtc")) return false;
        if (n.substring(n.lastIndexOf('/') + 1).equals("hatari.nvram")) return false;
        int slash = n.indexOf('/');
        String first = slash < 0 ? "" : n.substring(0, slash);
        if (first.equals("statesaves") || first.equals("states") || first.equals("sstates") || first.equals("savestates")) return false;
        if (n.contains("/statesaves/") || n.contains("/sstates/") || n.contains("/states/")) return false;
        if (n.matches(".*\\.(state\\d*|state\\.auto|s\\d\\d|p2s)$")) return false;
        if (n.equals("gc/sram.raw") || n.equals("wii/fst.bin") || n.startsWith("wii/shared2/sys/")) return false;
        if (n.startsWith("usr/save/system/") || n.contains("/sysdata/")) return false;
        return true;
    }

    // ---- times and pairs ----------------------------------------------------------------------------

    static long created(JSONObject o) { return StreamScreens.isoTime(RommApi.str(o, "created_at")); }

    static long updated(JSONObject o) {
        String u = RommApi.str(o, "updated_at");
        return StreamScreens.isoTime(u.isEmpty() ? RommApi.str(o, "created_at") : u);
    }

    /** Which archive RomM restores first: the latest written (updated_at), then the higher id. */
    static boolean restoredBefore(JSONObject a, JSONObject b) {
        long x = updated(a), y = updated(b);
        return x != y ? x > y : a.optInt("id") > b.optInt("id");
    }

    /** The archive RomM restores when nothing is picked (emulator "" = any). */
    static JSONObject restored(JSONArray saves, String emulator) {
        JSONObject best = null;
        for (int i = 0; i < saves.length(); i++) {
            JSONObject sv = saves.optJSONObject(i);
            if (!isArchive(sv) || !sameEmu(emulator, sv)) continue;
            if (best == null || restoredBefore(sv, best)) best = sv;
        }
        return best;
    }

    /** The archive filed at the most recent quit (created_at). */
    static JSONObject latest(JSONArray saves, String emulator) {
        JSONObject best = null;
        for (int i = 0; i < saves.length(); i++) {
            JSONObject sv = saves.optJSONObject(i);
            if (!isArchive(sv) || !sameEmu(emulator, sv)) continue;
            if (best == null || created(sv) > created(best) || created(sv) == created(best) && sv.optInt("id") > best.optInt("id")) best = sv;
        }
        return best;
    }

    private static boolean sameEmu(String emulator, JSONObject sv) {
        String e = RommApi.str(sv, "emulator");
        return emulator == null || emulator.isEmpty() || e.isEmpty() || emulator.equals(e);
    }

    static JSONObject byId(JSONArray saves, int id) {
        for (int i = 0; i < saves.length(); i++) {
            JSONObject sv = saves.optJSONObject(i);
            if (sv != null && sv.optInt("id") == id) return sv;
        }
        return null;
    }

    /** Of RomM's save archives, the one filed at the same quit as this state (-5 s..+60 s, same emulator). */
    static JSONObject pairedWith(JSONObject st, JSONArray saves) {
        if (st == null || saves == null) return null;
        long t = created(st);
        if (t <= 0) return null;
        String emu = RommApi.str(st, "emulator");
        JSONObject best = null;
        long bestGap = Long.MAX_VALUE;
        for (int i = 0; i < saves.length(); i++) {
            JSONObject sv = saves.optJSONObject(i);
            if (sv == null) continue;
            String e = RommApi.str(sv, "emulator");
            if (!emu.isEmpty() && !e.isEmpty() && !emu.equals(e)) continue;
            long gap = created(sv) - t;
            if (gap < -5_000 || gap > 60_000) continue;
            if (Math.abs(gap) < bestGap) { bestGap = Math.abs(gap); best = sv; }
        }
        return best;
    }

    // ---- the game page: one entry per in-game save -----------------------------------------------------

    /** One in-game save: the archives that hold the same game save files. */
    static final class Version {
        JSONObject newest;          // its most recent copy (the one to start from)
        long time;                  // that copy's quit time
        int copies;
        JSONObject state;           // a save state filed at the same quit as one of its copies, or null
        final List<JSONObject> all = new ArrayList<>();
    }

    /**
     * The picture an in-game save shows ({download_path, ...}), or null: its save state's, else the newest of its
     * copies that has one of its own (the game's last picture, added after the game: SavePictureUpload).
     */
    static JSONObject picture(Version v) {
        JSONObject shot = v.state == null ? null : v.state.optJSONObject("screenshot");
        if (shot != null) return shot;
        JSONObject copy = picturedCopy(v);
        return copy == null ? null : copy.optJSONObject("screenshot");
    }

    /**
     * The copy whose own picture the in-game save shows (picture()), or null: none has one, or its save state's
     * picture is shown. A tidy-up keeps it: deleting a save drops its picture (docs/romm-api.md), and the copy every
     * later quit files of the same save never gets one (nothing new was saved in it).
     */
    static JSONObject picturedCopy(Version v) {
        if (v.state != null && v.state.optJSONObject("screenshot") != null) return null;
        for (JSONObject sv : v.all) if (sv.optJSONObject("screenshot") != null) return sv; // (newest first)
        return null;
    }

    /** What the game page shows and what a tidy-up would remove. */
    static final class Overview {
        final List<Version> versions = new ArrayList<>(); // newest first
        final List<JSONObject> spare = new ArrayList<>(); // copies a tidy-up removes
        int keepNewest;
        int unread;                                       // archives whose files couldn't be read (may hold a save)
    }

    /**
     * The archives of one game, read newest first (up to maxRead). states: the game's save states (any).
     * keepNewest: how many in-game saves a tidy-up keeps (each as one copy: the one holding its picture, else the
     * newest); copies that go with a save state, the archive RomM restores today and anything unreadable are always
     * kept, and so is the copy holding the picture of any in-game save one of its copies stays for. An archive
     * without a game save in it goes when no save state goes with it.
     */
    static Overview overview(String base, JSONArray saves, JSONArray states, int maxRead, int keepNewest) {
        Overview o = new Overview();
        o.keepNewest = keepNewest;
        List<JSONObject> list = new ArrayList<>();
        if (saves != null) for (int i = 0; i < saves.length(); i++) if (isArchive(saves.optJSONObject(i))) list.add(saves.optJSONObject(i));
        java.util.Collections.sort(list, (x, y) -> Long.compare(created(y), created(x)));
        if (list.size() > maxRead) list = new ArrayList<>(list.subList(0, maxRead));
        Map<Integer, JSONObject> stateOf = new HashMap<>(); // archive id -> its state
        if (states != null) for (int i = 0; i < states.length(); i++) {
            JSONObject st = states.optJSONObject(i);
            JSONObject p = pairedWith(st, saves);
            if (p != null) stateOf.put(p.optInt("id"), st);
        }
        JSONObject now = saves == null ? null : restored(saves, "");
        Map<String, Version> byCard = new LinkedHashMap<>();
        Set<Integer> keep = new HashSet<>();
        if (now != null) keep.add(now.optInt("id"));
        for (JSONObject sv : list) { // newest first
            String c = card(base, sv);
            int id = sv.optInt("id");
            if (c == null) { keep.add(id); o.unread++; continue; } // unreadable: left alone
            if (c.isEmpty()) {
                // No game save in it, only the copy of a save state. RomM keeps every such archive for good while it
                // prunes the states themselves: once no state goes with it and the game doesn't start from it, it is spare.
                if (!stateOf.containsKey(id) && !keep.contains(id)) o.spare.add(sv);
                continue;
            }
            Version v = byCard.get(RommApi.str(sv, "emulator") + "|" + c);
            if (v == null) {
                v = new Version();
                v.newest = sv;
                v.time = created(sv);
                byCard.put(RommApi.str(sv, "emulator") + "|" + c, v);
                o.versions.add(v);
            }
            v.copies++;
            v.all.add(sv);
            if (v.state == null && stateOf.containsKey(id)) v.state = stateOf.get(id);
            if (stateOf.containsKey(id)) keep.add(id);
        }
        for (int i = 0; i < o.versions.size(); i++) {
            Version v = o.versions.get(i);
            JSONObject pictured = picturedCopy(v);
            if (i < keepNewest) keep.add((pictured != null ? pictured : v.newest).optInt("id"));
            else if (pictured != null) for (JSONObject sv : v.all) if (keep.contains(sv.optInt("id"))) { keep.add(pictured.optInt("id")); break; }
        }
        for (Version v : o.versions) for (JSONObject sv : v.all) if (!keep.contains(sv.optInt("id"))) o.spare.add(sv);
        return o;
    }

    /** Deletes these archives on RomM; returns how many went. One by one when the batch is refused. */
    static int delete(String base, List<JSONObject> saves) {
        if (saves.isEmpty()) return 0;
        JSONArray ids = new JSONArray();
        for (JSONObject sv : saves) ids.put(sv.optInt("id"));
        RommApi.Reply r = RommApi.call("POST", base + "/api/saves/delete", "{\"saves\":" + ids + "}", 60_000);
        if (r.ok()) { forget(base, saves); return saves.size(); }
        if (r.code == 401 || r.code == 403) return -1;
        int n = 0;
        for (JSONObject sv : saves) {
            RommApi.Reply one = RommApi.call("POST", base + "/api/saves/delete", "{\"saves\":[" + sv.optInt("id") + "]}", 30_000);
            if (one.ok()) n++;
        }
        forget(base, saves);
        return n;
    }

    private static void forget(String base, List<JSONObject> saves) {
        for (JSONObject sv : saves) CARDS.remove(base + "|" + sv.optInt("id"));
    }

    private static long u32(byte[] b, int i) {
        return (b[i] & 0xFFL) | (b[i + 1] & 0xFFL) << 8 | (b[i + 2] & 0xFFL) << 16 | (b[i + 3] & 0xFFL) << 24;
    }

    private static int u16(byte[] b, int i) { return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8; }
}
