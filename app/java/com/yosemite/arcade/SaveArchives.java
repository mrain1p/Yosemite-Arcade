package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 *
 * A RetroArch game with one battery save has it filed bare instead ({@link #isBare}: "<rom> [stamp].srm", when it
 * changed, and at a core's first quit also when the game never saved: {@link #blank}); its content is RomM's
 * content_hash. {@link #overview} lists both kinds as one list (SaveVersions decides).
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
     * A bare battery save (.srm, on disk): what a RetroArch game's end files when it holds one (or an in-browser game's).
     * RomM restores the newest one for a RetroArch stream and takes one as a claim's save_id (an import).
     */
    static boolean isBare(JSONObject sv) {
        return sv != null && RommApi.str(sv, "file_name").toLowerCase(Locale.ROOT).endsWith(".srm") && !sv.optBoolean("missing_from_fs");
    }

    /** Any bare save among these (it may be the core's empty one, filed at its first quit: SaveVersions.blank). */
    static boolean anyBare(JSONArray saves) {
        for (int i = 0; saves != null && i < saves.length(); i++) if (isBare(saves.optJSONObject(i))) return true;
        return false;
    }

    /** A core filed two different bare saves among these: one holds a game save, known without a read (SaveVersions.changedOnce). */
    static boolean anyChangedBare(JSONArray saves) {
        List<SaveVersions.Copy> l = new ArrayList<>();
        for (int i = 0; saves != null && i < saves.length(); i++) if (isBare(saves.optJSONObject(i))) l.add(copyOf(saves.optJSONObject(i)));
        return SaveVersions.changedOnce(l);
    }

    /** A save as SaveVersions sees it, its content not read yet (a bare save's is RomM's content_hash). */
    private static SaveVersions.Copy copyOf(JSONObject sv) {
        SaveVersions.Copy c = new SaveVersions.Copy();
        c.id = sv.optInt("id");
        c.created = created(sv);
        c.updated = updated(sv);
        c.bare = isBare(sv);
        c.emulator = RommApi.str(sv, "emulator");
        if (c.bare) c.content = RommApi.str(sv, "content_hash");
        c.picture = sv.optJSONObject("screenshot") != null;
        return c;
    }

    /** Whether a bare save holds no game save, by content (or by id and time when RomM gave no hash): read once. */
    private static final Map<String, Boolean> BLANK = java.util.Collections.synchronizedMap(new LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) { return size() > 400; }
    });

    /** The largest bare save read whole to see whether it is empty (an N64 one is 290 KB); a bigger one counts as a save. */
    private static final int BLANK_MAX = 1 << 20;

    /** This bare save is the core's empty one (SaveVersions.blank). False when it couldn't be read (asked again next time). */
    static boolean blank(String base, JSONObject sv) {
        String hash = RommApi.str(sv, "content_hash");
        String key = base + "|" + (hash.isEmpty() ? "#" + sv.optInt("id") + "@" + RommApi.str(sv, "updated_at") : hash);
        Boolean known = BLANK.get(key);
        if (known != null) return known;
        Object[] t = RommApi.range(base + "/api/saves/" + sv.optInt("id") + "/content", "bytes=0-" + (BLANK_MAX - 1), BLANK_MAX);
        if (t == null) return false;
        byte[] b = (byte[]) t[0];
        boolean r = b.length == (Long) t[1] && SaveVersions.blank(b); // (a part only: too big to be one)
        BLANK.put(key, r);
        return r;
    }

    /** Any save archive among these (it may hold an in-game save, or only a save state's copy). */
    static boolean anyArchive(JSONArray saves) {
        for (int i = 0; saves != null && i < saves.length(); i++) if (isArchive(saves.optJSONObject(i))) return true;
        return false;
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

    /** The same in-game save: two archives with the same card, or two bare saves with the same content_hash. */
    static boolean sameSave(String base, JSONObject a, JSONObject b) {
        if (isBare(a) && isBare(b)) {
            String x = RommApi.str(a, "content_hash");
            return !x.isEmpty() && x.equals(RommApi.str(b, "content_hash"));
        }
        return isArchive(a) && isArchive(b) && sameCard(base, a, b);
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

    /**
     * What RomM restores at the next start, for each emulator that filed an archive: RomM picks the newest archive
     * the console's own emulator wrote (newest_restorable), so a game played on two emulators has two (SP-D4).
     * The start (StreamActivity.makeRestored) asks the same, restored(saves, its emulator).
     */
    static java.util.Set<Integer> restoredEach(JSONArray saves) {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        if (saves == null) return out;
        java.util.Set<String> emus = new java.util.HashSet<>();
        for (int i = 0; i < saves.length(); i++) {
            JSONObject sv = saves.optJSONObject(i);
            if (isArchive(sv)) emus.add(RommApi.str(sv, "emulator"));
        }
        for (String e : emus) {
            JSONObject r = restored(saves, e);
            if (r != null) out.add(r.optInt("id"));
        }
        return out;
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
        long t = updated(st); // (when it was written last: a numbered slot saved again keeps its row and its first date)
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

    /** One in-game save: the archives that hold the same game save files, or the bare saves with the same content. */
    static final class Version {
        JSONObject newest;          // its most recent copy (the one to start from)
        long time;                  // when that copy was written (SaveVersions.written)
        int copies;
        boolean bare;               // bare saves (.srm), not archives
        JSONObject state;           // a save state filed at the same quit as one of its archive copies, or null
        JSONObject pictured;        // the copy whose own picture it shows (SaveVersions.picturedCopy), or null
        final List<JSONObject> all = new ArrayList<>(); // newest first
    }

    /**
     * The picture an in-game save shows ({download_path, ...}), or null: its save state's, else the newest of its
     * copies that has one of its own (the game's last picture, added after the game: SavePictureUpload).
     */
    static JSONObject picture(Version v) {
        JSONObject shot = v.state == null ? null : v.state.optJSONObject("screenshot");
        if (shot != null) return shot;
        return v.pictured == null ? null : v.pictured.optJSONObject("screenshot");
    }

    /** What the game page shows and what a tidy-up would remove. */
    static final class Overview {
        final List<Version> versions = new ArrayList<>(); // newest first
        final List<JSONObject> spare = new ArrayList<>(); // copies a tidy-up removes
        int keepNewest;
        int unread;                                       // archives whose files couldn't be read (may hold a save)
        long unreadAt;                                    // when the newest of them was written (0 none)
    }

    /**
     * The in-game saves of one game, newest first: its archives (read newest first, up to maxRead) and its bare saves
     * (the first each core filed read whole once, it may be empty), as SaveVersions.plan groups them. states: the game's save states (any). keepNewest: how many
     * in-game saves a tidy-up keeps (SaveVersions.plan says what else it always keeps).
     */
    static Overview overview(String base, JSONArray saves, JSONArray states, int maxRead, int keepNewest) {
        Overview o = new Overview();
        o.keepNewest = keepNewest;
        List<JSONObject> list = new ArrayList<>();
        if (saves != null) for (int i = 0; i < saves.length(); i++) if (isArchive(saves.optJSONObject(i))) list.add(saves.optJSONObject(i));
        java.util.Collections.sort(list, (x, y) -> Long.compare(created(y), created(x)));
        if (list.size() > maxRead) list = new ArrayList<>(list.subList(0, maxRead));
        if (saves != null) for (int i = 0; i < saves.length(); i++) if (isBare(saves.optJSONObject(i))) list.add(saves.optJSONObject(i));
        Map<Integer, JSONObject> stateOf = new HashMap<>(); // save id -> the state filed at its quit
        if (states != null) for (int i = 0; i < states.length(); i++) {
            JSONObject st = states.optJSONObject(i);
            JSONObject p = pairedWith(st, saves);
            if (p != null) stateOf.put(p.optInt("id"), st);
        }
        Map<Integer, JSONObject> byId = new HashMap<>();
        List<SaveVersions.Copy> copies = new ArrayList<>();
        for (JSONObject sv : list) { // (archives newest first: each card is one small read, kept)
            SaveVersions.Copy c = copyOf(sv);
            if (!c.bare) c.content = card(base, sv);
            JSONObject st = stateOf.get(c.id);
            c.withState = st != null;
            c.statePicture = st != null && st.optJSONObject("screenshot") != null;
            byId.put(c.id, sv);
            copies.add(c);
        }
        // the first bare save each core filed may be its empty one (one small read each, kept)
        java.util.Set<Integer> first = SaveVersions.firstFiled(copies);
        for (SaveVersions.Copy c : copies) if (first.contains(c.id)) c.blank = blank(base, byId.get(c.id));
        SaveVersions.Plan p = SaveVersions.plan(copies, restoredEach(saves), keepNewest);
        o.unread = p.unread;
        o.unreadAt = p.unreadAt;
        for (SaveVersions.Version pv : p.versions) {
            Version v = new Version();
            v.newest = byId.get(pv.newest().id);
            v.time = SaveVersions.written(pv.newest());
            v.copies = pv.copies.size();
            v.bare = pv.bare;
            v.state = pv.state == null ? null : stateOf.get(pv.state.id);
            SaveVersions.Copy pictured = SaveVersions.picturedCopy(pv);
            v.pictured = pictured == null ? null : byId.get(pictured.id);
            for (SaveVersions.Copy c : pv.copies) v.all.add(byId.get(c.id));
            o.versions.add(v);
        }
        for (SaveVersions.Copy c : p.spare) o.spare.add(byId.get(c.id));
        return o;
    }

    /**
     * The overview's first in-game save (its newest copy and time) without reading the rest: copies newest first, each
     * read only until one holds a game save (an archive's card, a core's first bare save whole). The start screen's
     * card, read before every start: one or two small reads, not one per archive. At most maxRead archives are read.
     * An archive that couldn't be read may hold the newest save (SaveVersions.mayHoldSave), so it is the one: never an
     * older save in its place, which the player would start from. Null: none.
     */
    static Version newest(String base, JSONArray saves, int maxRead) {
        List<SaveVersions.Copy> copies = new ArrayList<>();
        Map<Integer, JSONObject> byId = new HashMap<>();
        for (int i = 0; saves != null && i < saves.length(); i++) {
            JSONObject sv = saves.optJSONObject(i);
            if (!isArchive(sv) && !isBare(sv)) continue;
            SaveVersions.Copy c = copyOf(sv);
            copies.add(c);
            byId.put(c.id, sv);
        }
        SaveVersions.Copy c = SaveVersions.firstSave(copies, maxRead, x -> {
            if (x.bare) return !blank(base, byId.get(x.id)); // (unreadable: not blank, a save)
            return SaveVersions.mayHoldSave(card(base, byId.get(x.id)));
        });
        if (c == null) return null;
        Version v = new Version();
        v.newest = byId.get(c.id);
        v.time = SaveVersions.written(c);
        v.bare = c.bare;
        return v;
    }

    /** Deletes these saves (archives, bare copies) on RomM; returns how many went. One by one when the batch is refused. */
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
            if (one.ok() || one.code == 404) n++; // (not found: the batch did remove it, only its answer was lost)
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
