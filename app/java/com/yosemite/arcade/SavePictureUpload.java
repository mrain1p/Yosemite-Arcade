package com.yosemite.arcade;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * After a streamed game you hosted ended: once RomM has the in-game save the stream server filed as the game ended,
 * that save gets the game's last picture (FrameGrab) as its screenshot, where SavePicture says it should. RomM's
 * saves are looked at a few times over about a minute, on a thread of its own that outlives the game screen. One
 * line in the event log says what happened: "Save picture: added to <save>" or "Save picture: not added (<why>)".
 *
 * The same looks tell an open game page (Listener) that RomM has filed what the end saved: the page reads itself again
 * as you come back, a few seconds before RomM files the in-game save and the save state the end pulled from the seat.
 * So the job runs also with no picture to add.
 *
 * Upload: PUT /api/saves/{id} with only the form field screenshotFile, named <the save's file_name_no_ext>.jpg
 * (RomM's store_screenshot; the save itself is untouched). Needs the assets.write scope. RomM's update_save also sets
 * the game's last_played to the upload's time, 4 to 60 s after the end set it: harmless while one game is played at a
 * time (a game ended on another device in that minute sorts after this one in Recently played); RomM's route has no
 * way to leave it, and its rom props route only sets last_played to now or clears it, never back to a time.
 */
final class SavePictureUpload {

    private SavePictureUpload() { }

    /** Waits before each look at RomM's saves, after RomM answered the game's end (about a minute in all). */
    static final long[] WAIT_MS = {4_000, 8_000, 15_000, 30_000};

    /**
     * Told when a game's saves on RomM changed after its end (the game page reads them again): RomM answered the first
     * look (it had a few seconds to file the end's saves), the save the end filed appeared later, it got its picture.
     * Any thread.
     */
    interface Listener { void changed(int romId); }

    private static void tell(int rom) {
        listeners.each(l -> l.changed(rom));
    }

    /** The open game pages (each adds itself in front and takes itself away behind). */
    static final Listeners<Listener> listeners = new Listeners<>();

    /**
     * The games claimed on this device, by game (rom id -> RomM's claim times, ms): a job takes no save filed after
     * the next claim of its game (a game started again at once, whose end files its own save while this job still
     * looks). By rom id alone: two servers' same id within a minute would only cost a picture.
     */
    private static final java.util.Map<Integer, java.util.TreeSet<Long>> CLAIMS = new java.util.HashMap<>();

    /** A game was claimed (StreamSession.claim): any thread. */
    static void claimed(int rom, String claimedAt) { claimed(rom, StreamScreens.isoTime(claimedAt)); }

    static void claimed(int rom, long t) {
        if (rom <= 0 || t <= 0) return;
        synchronized (CLAIMS) {
            java.util.TreeSet<Long> ts = CLAIMS.get(rom);
            if (ts == null) CLAIMS.put(rom, ts = new java.util.TreeSet<>());
            ts.add(t);
            while (ts.size() > 8) ts.pollFirst();
        }
    }

    /** The first claim of this game after this one on this device, 0 none. */
    static long nextClaim(int rom, long claimed) {
        synchronized (CLAIMS) {
            java.util.TreeSet<Long> ts = CLAIMS.get(rom);
            Long next = ts == null ? null : ts.higher(claimed);
            return next == null ? 0 : next;
        }
    }

    /**
     * Starts the job. base: RomM where the game's end was answered; claimedAt: RomM's claim time of the game;
     * emulator: the game's emulator ("" any); startSave: the in-game save the game was started with (0 none,
     * SavePicture.START_UNKNOWN not known);
     * who: the RomM account id that played (0 not known); jpeg: the picture (null none: only the game page is told);
     * notFiled: run (on this job's thread) when RomM answered and no save from this game appeared within the minute
     * (StreamSession.checkFiled), null none.
     */
    static void after(Context c, String base, int rom, String claimedAt, String emulator, int startSave, int who, byte[] jpeg,
                      Runnable notFiled) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                run(app, base, rom, claimedAt, emulator, startSave, who, jpeg, notFiled);
            } catch (RuntimeException e) {
                if (jpeg != null) say(app, "not added (" + e.getClass().getSimpleName() + ")");
            }
        }, "arcade-save-picture").start();
    }

    private static void run(Context app, String base, int rom, String claimedAt, String emulator, int startSave, int who, byte[] jpeg,
                            Runnable notFiled) {
        // with no picture StreamActivity.afterEnd has said why already: one line an end, so these stops say nothing
        final boolean pic = jpeg != null;
        long claimed = StreamScreens.isoTime(claimedAt);
        if (base == null || rom <= 0 || claimed <= 0) { if (pic) say(app, "not added (the game's claim isn't known)"); return; }
        JSONObject meJson = RommApi.json(base + "/api/users/me");
        int me = meJson == null ? 0 : meJson.optInt("id");
        if (me <= 0) { if (pic) say(app, "not added (RomM didn't say who is signed in)"); return; }
        if (who > 0 && who != me) { if (pic) say(app, "not added (someone else is signed in now)"); return; }

        List<SavePicture.Save> saves = null;
        SavePicture.Save filed = null;
        boolean told = false;
        for (long wait : WAIT_MS) {
            try { Thread.sleep(wait); } catch (InterruptedException e) { return; }
            JSONArray a = RommApi.array(base + "/api/saves?rom_id=" + rom);
            if (a == null) continue;
            saves = saves(a);
            filed = SavePicture.filed(saves, rom, me, claimed, nextClaim(rom, claimed), emulator);
            if (filed != null || !told) { tell(rom); told = true; }
            if (filed != null) break;
        }
        if (filed == null && saves != null && notFiled != null) notFiled.run();
        if (jpeg == null) return; // (StreamActivity.afterEnd said why there is no picture)
        if (filed == null) {
            say(app, "not added (" + (saves == null ? "RomM didn't answer" : "no save from this game appeared within a minute") + ")");
            return;
        }
        JSONArray st = RommApi.array(base + "/api/states?rom_id=" + rom);
        if (st == null) { say(app, "not added (RomM's save states couldn't be read)"); return; }
        boolean pictureState = SavePicture.pictureStateWith(filed, states(st));
        String why = SavePicture.whyNotSave(filed, rom, me, pictureState);
        if (why != null) { say(app, "not added (" + why + ")"); return; }
        // the game's own save files: in the new save, and in the saves the game may have started with
        List<SavePicture.Save> before = SavePicture.before(saves, rom, me, startSave, claimed, emulator);
        if (before == null) {
            why = SavePicture.whyNot(filed, rom, me, pictureState, null);
            say(app, "not added to " + filed.name + " (" + why + ")");
            return;
        }
        filed.card = card(base, filed);
        for (SavePicture.Save b : before) b.card = card(base, b);
        // an archive and a bare save (a RetroArch game started from an archive filed before RomM filed bare saves):
        // compared by the battery save's CRC-32, so the bare ones are read
        boolean mixed = false;
        for (SavePicture.Save b : before) mixed |= b.bare != filed.bare;
        if (mixed) {
            if (filed.bare) filed.crc = crcOf(base, filed.id);
            for (SavePicture.Save b : before) if (b.bare) b.crc = crcOf(base, b.id);
        }
        why = SavePicture.whyNot(filed, rom, me, pictureState, before);
        if (why != null) { say(app, "not added to " + filed.name + " (" + why + ")"); return; }
        // the save as RomM has it now: a picture added meanwhile (another device, RomM itself) is never replaced
        JSONObject now = RommApi.json(base + "/api/saves/" + filed.id);
        SavePicture.Save fresh = now == null ? null : save(now);
        why = fresh == null ? "RomM didn't answer" : SavePicture.whyNotSave(fresh, rom, me, false);
        if (why != null) { say(app, "not added to " + filed.name + " (" + why + ")"); return; }
        // a core's empty battery save, filed at its first quit although the game saved nothing (SaveVersions.blank):
        // never shown, so a picture on it would only mislead RomM's own pages
        if (fresh.bare && SaveArchives.blank(base, now)) { say(app, "not added to " + fresh.name + " (it is the core's empty save)"); return; }
        RommApi.Reply r = RommApi.putBytes(base + "/api/saves/" + filed.id, "screenshotFile",
                SavePicture.pictureName(fresh), "image/jpeg", jpeg, 30_000);
        // (a sign-in older than the assets.write ask is refused here: renewed once, then one more try)
        if (r.forbidden() && Auth.renewToken(app, base))
            r = RommApi.putBytes(base + "/api/saves/" + filed.id, "screenshotFile", SavePicture.pictureName(fresh), "image/jpeg", jpeg, 30_000);
        if (r.ok() && r.json().optJSONObject("screenshot") != null) {
            say(app, "added to " + fresh.name + " (" + jpeg.length / 1024 + " KB)");
            tell(rom);
        } else if (r.ok()) {
            say(app, "not added to " + fresh.name + " (RomM took the picture but doesn't show it with the save)");
        } else {
            say(app, "not added to " + fresh.name + " (" + (r.signedOut() ? "signed out of RomM"
                    : r.forbidden() ? "RomM refused: this sign-in may not change saves (" + r.code + ")"
                    : r.code == 0 ? "RomM didn't answer" : "RomM answered " + r.code) + ")");
            if (r.forbidden()) oldSignIn(app);
        }
    }

    /** One sign-in on one server, without keeping the sign-in itself. */
    static String signInKey(String serverId, String token) {
        return serverId + "|" + (token == null ? 0 : token.hashCode());
    }

    static String oldSignInWords(Context c) {
        return Device.hereCap(c) + "'s sign-in is too old to add pictures to your saves. Sign out and in again (Settings › Server & sign-in). Your saves are fine.";
    }

    /**
     * RomM refused the picture and the sign-in could not be renewed (Auth.renewToken: RomM goes by the web sign-in
     * first, so a device with a live one is never refused, and one without has nothing to renew with). Every save
     * would stay without a picture with only a line in the log, so the player is told, once per sign-in: signing in
     * again is the one thing that helps (review 2026-12-24, 18).
     */
    private static void oldSignIn(Context app) {
        Store st = new Store(app);
        Store.Server s = st.active();
        if (s == null) return;
        String key = signInKey(s.id, st.token(s.id));
        if (key.equals(st.oldSignInTold())) return;
        st.setOldSignInTold(key);
        Toasts.show(app, oldSignInWords(app), Toasts.WARN, 9000);
    }

    private static void say(Context app, String what) {
        DebugLog.add(app, DebugLog.EVENT, "Save picture: " + what);
    }

    // ---- RomM's answers ----------------------------------------------------------------------------

    static SavePicture.Save save(JSONObject o) {
        SavePicture.Save s = new SavePicture.Save();
        s.id = o.optInt("id");
        s.rom = o.optInt("rom_id");
        s.user = o.optInt("user_id");
        s.name = RommApi.str(o, "file_name");
        s.stem = RommApi.str(o, "file_name_no_ext");
        s.emulator = RommApi.str(o, "emulator");
        s.created = SaveArchives.created(o);
        s.updated = SaveArchives.updated(o);
        s.archive = SaveArchives.isArchive(o);
        s.bare = SaveArchives.isBare(o);
        s.hash = RommApi.str(o, "content_hash");
        s.picture = o.optJSONObject("screenshot") != null;
        return s;
    }

    /** The game's own save files in a save: an archive's read from it, a bare save's is its content. */
    private static String card(String base, SavePicture.Save s) {
        return s.archive ? SaveArchives.card(base, s.id) : SavePicture.bareCard(s);
    }

    /** A bare save's CRC-32 (hex, as SaveArchives.card writes an archive's), read whole (battery saves are small); null unread. */
    static String crcOf(String base, int id) {
        Object[] t = RommApi.range(base + "/api/saves/" + id + "/content", "bytes=0-", 4 << 20);
        if (t == null) return null;
        byte[] b = (byte[]) t[0];
        if (b.length != (Long) t[1]) return null; // (only a part of it)
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(b, 0, b.length);
        return Long.toHexString(crc.getValue());
    }

    private static List<SavePicture.Save> saves(JSONArray a) {
        List<SavePicture.Save> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) out.add(save(o));
        }
        return out;
    }

    private static List<SavePicture.State> states(JSONArray a) {
        List<SavePicture.State> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            SavePicture.State st = new SavePicture.State();
            st.created = SaveArchives.created(o);
            st.emulator = RommApi.str(o, "emulator");
            st.picture = o.optJSONObject("screenshot") != null;
            out.add(st);
        }
        return out;
    }
}
