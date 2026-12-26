package com.yosemite.arcade;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.Map;

/**
 * Where the app's settings and notes are kept, in one place: every preferences file, a person's own keys (with their
 * type), and the keys kept under a server's id. Reset (SettingsKit.reset), removing a server
 * (ServersActivity) and a person or server switch (Profiles, Who) go through here, so a new file or a new per-person
 * setting is added once and every one of them knows it. Key names never change (rule 15: they are on people's
 * devices). Review 2026-12-08: seven files written from eleven places, Reset missing two of them, a per-person mark
 * read with the wrong type (ST-C1, ST-C10, ST-D2, ST-D9).
 */
final class Prefs {

    private Prefs() { }

    /** The main file: settings (Store, UiPrefs, SettingsKit), profiles and sign-ins, the inbox. */
    static final String MAIN = "arcade";
    /** How many games each console has, per server (GameCounts). */
    static final String GAME_COUNTS = "game_counts";
    /** The kept console order (Home's consoles, most played first), per server and person (LibraryActivity). */
    static final String PLAYED = "played_per_console";
    /** Whether a phone was asked about notifications (Notify; the name it always had). */
    static final String PARTY = "party";
    /** Messages a phone keeps for someone who is away (Outbox). */
    static final String OUTBOX = "outbox";
    /** The first-run tips already shown (SetupTips). */
    static final String SETUP_TIPS = "setup_tips";

    /** Friends on other servers, the keys to them and what they see of you, per server and person (Friends, FriendBook). */
    static final String FRIENDS = "friends";

    /** Every file: Reset empties each one. A new file is added here. */
    static final String[] FILES = {MAIN, GAME_COUNTS, PLAYED, PARTY, OUTBOX, SETUP_TIPS, FRIENDS};

    static SharedPreferences file(Context c, String name) {
        return c.getApplicationContext().getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    // ---- a person's own settings ---------------------------------------------------------------------------------

    enum Type { BOOL, STRING, LONG, INT }

    static final class Key {
        final String name;
        final Type type;
        Key(String name, Type type) { this.name = name; this.type = type; }
    }

    /**
     * A person's own settings, in the main file while they are the one signed in, else kept with their profile
     * (Profiles): swapped on a person switch and on a server switch. A new per-person setting is added here.
     */
    static final Key[] PERSON = {
            new Key("hidden", Type.BOOL),            // Visibility
            new Key("playWithOthers", Type.BOOL),    // "Others can join"
            new Key("recentSearches", Type.STRING),
            new Key("togetherInbox", Type.STRING),   // Play together's inbox (TogetherData)
            new Key("togetherSeen", Type.LONG),      // when the inbox was last looked at (TogetherData)
            // mic and camera: one person turning the camera on never starts the next person's game with it on
            // (review S15; Store.sendMedia / setMediaChoice)
            new Key("sendMic", Type.BOOL),
            new Key("sendCam", Type.BOOL),
            new Key("micChoice", Type.INT),
            new Key("camChoice", Type.INT),
            new Key("micTvChoice", Type.INT),
            new Key("faceChoice", Type.STRING),      // the profile picture last made on this device (FaceActivity opens on it)
    };

    /** The per-person settings in place now, as a profile keeps them. */
    static JSONObject personNow(SharedPreferences sp) {
        JSONObject j = new JSONObject();
        for (Key k : PERSON) {
            if (!sp.contains(k.name)) continue;
            try {
                switch (k.type) {
                    case BOOL: j.put(k.name, sp.getBoolean(k.name, false)); break;
                    case LONG: j.put(k.name, sp.getLong(k.name, 0)); break;
                    case INT: j.put(k.name, sp.getInt(k.name, 0)); break;
                    default: j.put(k.name, sp.getString(k.name, "")); break;
                }
            } catch (Exception ignored) { } // (one of another type: left out, the rest still kept)
        }
        return j;
    }

    /** Puts a person's settings in place (null or missing: the default). */
    static void putPerson(SharedPreferences.Editor e, JSONObject j) {
        for (Key k : PERSON) {
            if (j == null || !j.has(k.name)) { e.remove(k.name); continue; }
            switch (k.type) {
                case BOOL: e.putBoolean(k.name, j.optBoolean(k.name)); break;
                case LONG: e.putLong(k.name, j.optLong(k.name)); break;
                case INT: e.putInt(k.name, j.optInt(k.name)); break;
                default: e.putString(k.name, j.optString(k.name)); break;
            }
        }
    }

    // ---- what is kept under a server's id --------------------------------------------------------------------------

    /** Is this key of the main file kept for that server (its sign-in, profiles, stream notes)? */
    static boolean serverKey(String key, String id) {
        return key.equals("token_" + id) || key.equals("profiles_" + id) || key.equals("hostSlot." + id)
                || key.equals("hiddenPeople." + id) || key.equals("streamServerSettings." + id) || key.equals("seatHevc." + id)
                || key.startsWith("disc." + id + ".") || key.startsWith("claim." + id + ".");
    }

    /** A server was removed: everything kept under its id goes, in every file (its profiles: Profiles.forgetServer). */
    static void forgetServer(Context c, String id) {
        if (id == null || id.isEmpty()) return;
        SharedPreferences main = file(c, MAIN);
        SharedPreferences.Editor e = main.edit();
        for (String k : main.getAll().keySet()) if (serverKey(k, id)) e.remove(k);
        e.commit();
        String[][] perServer = {{GAME_COUNTS, id + ":"}, {PLAYED, id + "|"}, {FRIENDS, id + "|"}}; // (GameCounts.key, LibraryActivity.playedKey, Friends.save)
        for (String[] f : perServer) {
            SharedPreferences sp = file(c, f[0]);
            SharedPreferences.Editor ed = sp.edit();
            for (Map.Entry<String, ?> x : sp.getAll().entrySet()) if (x.getKey().startsWith(f[1])) ed.remove(x.getKey());
            ed.commit();
        }
    }

    /**
     * Reset, as if just installed: every file emptied, the caches (pictures, cores, manuals, a downloaded update, a
     * memory card) and the event log gone. The web view's cookies and storage go at the next start, before anything
     * opens one (wipeWebIfAsked): clearing them now would start the whole web engine on this thread. A worker thread.
     */
    static void wipeAll(Context c, Runnable theirs) {
        Context app = c.getApplicationContext();
        for (String f : FILES) file(app, f).edit().clear().commit();
        theirs.run(); // (what the features keep outside these files: the caller names them, storage doesn't know them)
        ImageCache.shared(app).clear();
        deleteIn(app.getCacheDir());
        try { new java.io.File(app.getFilesDir(), WIPE_WEB).createNewFile(); } catch (Exception ignored) { }
        DebugLog.clear(app);
    }

    private static final String WIPE_WEB = "wipe-web-on-start";

    /** The first thing a new process does after a Reset: the web view's folder goes before any web view exists. */
    static void wipeWebIfAsked(Context c) {
        java.io.File mark = new java.io.File(c.getFilesDir(), WIPE_WEB);
        if (!mark.exists() || !mainProcess()) { sweepOldWeb(c); return; } // (RestartActivity's own process starts while the last one still runs)
        java.io.File data = c.getFilesDir().getParentFile();
        if (data != null) {
            // moved aside now (one rename, before any web view exists), deleted off the main thread (rule 7)
            final java.io.File web = new java.io.File(data, "app_webview"), old = new java.io.File(data, "app_webview_old");
            if (old.exists()) { deleteIn(old); old.delete(); } // (a leftover: rare, so done here)
            if (web.exists() && web.renameTo(old)) Work.DISK.execute(() -> { deleteIn(old); old.delete(); });
            else if (web.exists()) deleteIn(web);
        }
        mark.delete();
    }

    /** A moved-aside web folder a killed process left behind goes at the next start. */
    private static void sweepOldWeb(Context c) {
        java.io.File data = c.getFilesDir().getParentFile();
        final java.io.File old = data == null ? null : new java.io.File(data, "app_webview_old");
        if (old != null && old.exists() && mainProcess()) Work.DISK.execute(() -> { deleteIn(old); old.delete(); });
    }

    /** This is the app's main process, not RestartActivity's ":restart". */
    private static boolean mainProcess() {
        try (java.io.FileInputStream in = new java.io.FileInputStream("/proc/self/cmdline")) {
            byte[] b = new byte[256];
            int n = in.read(b);
            return n <= 0 || !new String(b, 0, n, "UTF-8").contains(":");
        } catch (Exception e) {
            return false;
        }
    }

    private static void deleteIn(java.io.File dir) {
        java.io.File[] all = dir == null ? null : dir.listFiles();
        if (all == null) return;
        for (java.io.File f : all) {
            if (f.isDirectory()) deleteIn(f);
            f.delete();
        }
    }
}
