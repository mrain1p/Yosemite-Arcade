package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;

/**
 * A RomM stream session through RomM's own API (what RomM's stream page does, without the page):
 * claim a container, wait for its room, keep it alive with heartbeats, then save-and-exit or release.
 * Every call goes through RommApi, signed in as it signs in any call (Auth.apply: the device's token, the web
 * sign-in's cookies and CSRF header; architecture rule 2). All calls block: never on the main thread.
 */
final class StreamSession {

    volatile String api;    // RomM origin for API calls (home or away; moves when the other one answers, StreamActivity)
    final int romId;
    String platform, label;
    volatile String container; // null: not known (RomM finds your game by its claim); dropped when it found nothing (control)
    volatile String claimedAt; // set on the work thread, read when the screen ends
    volatile int startSave;    // the in-game save the claim named (save_id), 0 none, SavePicture.START_UNKNOWN not known: SavePictureUpload
    int autosaveSlot = 0;    // the emulator's autosave slot; 0 (unknown: config unread) is RomM's own exit save, the same slot (SP-D5)
    boolean liveStates;      // save/load state while playing
    boolean noStates;        // RomM's stream config says this console makes no save states at all (Eden, Azahar, Cemu, Vita3K):
                             // an end keeps only what the game saved itself, and RomM's "saved" is always false. false: not read
    boolean savePicker;      // the game can boot from a chosen in-game save (claim with save_id)
    boolean discSwap, manualDiscSwap; // swap disc through RomM / only from the emulator's own menu
    int maxSlots;            // save-state slots besides the autosave slot (capabilities.max_slots)
    int startDisc;           // a multi-disc game: the disc file (RomM file id) the next claim names, 0 none
    String emulator = "";    // "retroarch", "dolphin", ... (RetroArch has a menu the stream server can open)

    StreamSession(String apiOrigin, int romId) {
        this.api = apiOrigin;
        this.romId = romId;
    }

    // ---- before the claim -------------------------------------------------------------------

    JSONObject rom() { RommApi.Reply r = call("GET", "/api/roms/" + romId, null); romCode = r.code; return r.ok() ? r.json() : null; }
    /** What RomM answered rom() with (0: no answer at all). */
    volatile int romCode;

    /** The system's stream options before claiming (label, states, save picker), from RomM's stream config. */
    void loadConfig(String platformSlug) {
        platform = platformSlug;
        loadCapabilities();
    }

    /** The game's save states (with screenshots), any order. */
    JSONArray statesList() { return list("/api/states?rom_id=" + romId); }

    /** The game's in-game saves (battery saves, memory card), any order. */
    JSONArray savesList() { return list("/api/saves?rom_id=" + romId); }

    /**
     * The same, or null when RomM didn't answer: for the readers where "not read" must not pass as "none" (a console
     * without a save picker: StreamStart.cardForState and startWithSave, the start screen's newer memory card).
     */
    JSONArray savesRead() {
        RommApi.Reply r = call("GET", "/api/saves?rom_id=" + romId, null);
        return r.ok() ? r.array() : null;
    }

    /**
     * Writes a save archive back onto itself (same bytes), so RomM counts it as the newest: where a console has
     * no save picker (GameCube), RomM restores the newest archive with a state, and this is the only way to pick
     * one. tmp: a scratch file, deleted after. Returns the PUT's answer (code 0 when the download failed).
     */
    RommApi.Reply rewriteSave(int saveId, String fileName, java.io.File tmp) {
        try {
            if (!RommApi.download(api + "/api/saves/" + saveId + "/content", tmp, 60_000)) return new RommApi.Reply(0, "download failed");
            return RommApi.putFile(api + "/api/saves/" + saveId, "saveFile", fileName, tmp, 90_000);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private JSONArray list(String path) {
        RommApi.Reply r = call("GET", path, null);
        JSONArray a = r.ok() ? r.array() : null;
        return a == null ? new JSONArray() : a;
    }

    /**
     * Running games of this rom that others host with "play with others" on (RomM's Join), the whole answer
     * ({sessions: [...]}): no answer tells apart from an empty list (a guest's HostCheck).
     */
    RommApi.Reply joinableReply() { return call("GET", "/api/streaming/sessions/joinable?rom_id=" + romId, null); }

    /** A console slug as RomM writes them: letters, digits, dash, underscore. */
    static boolean slug(String s) { return s != null && s.matches("[A-Za-z0-9_-]{1,64}"); }

    /** Join someone's session as an extra player: {platform, host, label, rom_id, rom_name}. No claim of our own. */
    RommApi.Reply join(String platformSlug, String containerName) {
        // the console's name comes from an invite or a party message: only a plain slug goes into the address
        if (!slug(platformSlug)) platformSlug = "-";
        return call("POST", "/api/streaming/sessions/" + platformSlug + "/join"
                + (containerName == null || containerName.isEmpty() ? "" : "?container=" + enc(containerName)), "{}");
    }

    /** States RomM offers to resume a stream from (ids), newest first by id. Null: RomM didn't answer, so not known (never "none"). */
    int[] resumableStates() {
        RommApi.Reply r = call("GET", "/api/streaming/states/" + romId, null);
        JSONObject o = r.ok() ? r.json() : null;
        if (o == null) return null;
        if (!o.has("pickable")) return null; // (an answer that isn't RomM's list: not known, never "no save states")
        JSONArray a = o.optJSONArray("pickable");
        if (a == null || a.length() == 0) return new int[0];
        int[] ids = new int[a.length()];
        for (int i = 0; i < ids.length; i++) ids[i] = a.optInt(i);
        java.util.Arrays.sort(ids);
        for (int i = 0; i < ids.length / 2; i++) { int t = ids[i]; ids[i] = ids[ids.length - 1 - i]; ids[ids.length - 1 - i] = t; }
        return ids;
    }

    JSONObject state(int id) { RommApi.Reply r = call("GET", "/api/states/" + id, null); return r.ok() ? r.json() : null; }

    /**
     * Claims a container. 202 = claimed; 409 = every container busy; 428 = a GameCube memory-card
     * choice is needed (retry with cardImport "adopt" or "discard").
     */
    RommApi.Reply claim(Integer stateId, Integer saveId, String cardImport, boolean multiplayer) {
        try {
            JSONObject b = new JSONObject().put("rom_id", romId).put("multiplayer", multiplayer);
            if (stateId != null) b.put("state_id", stateId);
            if (saveId != null) b.put("save_id", saveId);
            if (cardImport != null) b.put("card_import", cardImport);
            if (startDisc > 0) b.put("disc_file_id", startDisc);
            RommApi.Reply r = call("POST", "/api/streaming/sessions", b.toString());
            if (r.ok()) {
                JSONObject o = r.json();
                String asked = platform; // (the game's own console; the claim's may be the stream config's name for it)
                platform = RommApi.str(o, "platform");
                Lockout.alias(asked, platform);
                container = RommApi.str(o, "container");
                claimedAt = RommApi.str(o, "claimed_at");
                startSave = saveId == null ? 0 : saveId;
                SavePictureUpload.claimed(romId, claimedAt);
                label = RommApi.str(o, "label");
                loadCapabilities();
            }
            return r;
        } catch (Exception e) {
            return new RommApi.Reply(0, e.getMessage());
        }
    }

    /**
     * Why the last read of RomM's stream config left this console's options at their defaults (no answer, an error,
     * no list), "" when it was read. Only for the event log (StreamActivity's "claimed" line).
     */
    volatile String configMissed = "";

    private void loadCapabilities() {
        RommApi.Reply r = call("GET", "/api/streaming/config", null);
        JSONArray cs = r.json().optJSONArray("containers");
        configMissed = cs != null ? "" : r.ok() ? "the stream config has no list of consoles" : "the stream config not read (" + r.code + ")";
        if (cs == null) return;
        for (int i = 0; i < cs.length(); i++) {
            JSONObject c = cs.optJSONObject(i);
            if (c == null || !platform.equals(c.optString("platform"))) continue;
            JSONObject cap = c.optJSONObject("capabilities");
            if (cap != null) {
                autosaveSlot = cap.optInt("autosave_slot", 0);
                discSwap = cap.optBoolean("supports_disc_swap", false);
                manualDiscSwap = cap.optBoolean("has_manual_disc_swap", false);
                maxSlots = cap.optInt("max_slots", 0);
            }
            emulator = RommApi.str(c, "emulator");
            liveStates = c.optBoolean("supports_live_states", false);
            noStates = !liveStates;
            savePicker = c.optBoolean("supports_save_picker", false);
            if (label == null || label.isEmpty()) label = RommApi.str(c, "label");
            return;
        }
    }

    // ---- while it runs ------------------------------------------------------------------------

    /**
     * RomM's status of this game, the whole answer: "active" with host "/streaming/?token=…" when the room is ready,
     * extraction_phase while it starts; a 404 says the game is over (no game of yours with this claim).
     */
    RommApi.Reply statusReply() {
        return call("GET", "/api/streaming/sessions/" + platform + "/status?claimed_at=" + enc(claimedAt), null);
    }

    /** What RomM said about your own game with a claimed_at (see ownSession). */
    static final class Own {
        final int state;          // Lockout.MINE, STARTING, ENDED or NO_ANSWER
        final JSONObject status;  // RomM's status when MINE (its host has the room), else null
        Own(int state, JSONObject status) { this.state = state; this.status = status; }
    }

    /**
     * Your own game on that console with that claimed_at: running with its room ready (MINE, with RomM's status),
     * still starting, ended, or no answer. RomM's status route finds only the signed-in user's own game (no admin
     * reach), so MINE is the one proof a running game may be offered back or ended; only ENDED says it is over.
     */
    Own ownSession(String platformSlug, String claimed) {
        if (!slug(platformSlug) || claimed == null || claimed.isEmpty()) return new Own(Lockout.NO_ANSWER, null);
        RommApi.Reply r = call("GET", "/api/streaming/sessions/" + platformSlug + "/status?claimed_at=" + enc(claimed), null);
        JSONObject o = r.ok() ? r.json() : null;
        String status = o == null || o.isNull("status") ? null : o.optString("status", null);
        boolean ready = o != null && !o.isNull("host") && token(o.optString("host")) != null;
        int state = Lockout.ownState(r.code, status, ready, r.code == 404 && r.json().has("detail"));
        return new Own(state, state == Lockout.MINE ? o : null);
    }

    /**
     * RomM's activity entry for your stream on this console ({rom_id, rom_name, device_id = the container, ...}),
     * or null. Only a hint (which game, which container) for a game another device started: never the proof.
     */
    JSONObject myStream(String me) {
        if (me == null || me.isEmpty() || platform == null) return null;
        JSONArray a = RommApi.array(api + "/api/activity");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && me.equalsIgnoreCase(RommApi.str(o, "username")) && platform.equals(RommApi.str(o, "platform_slug"))
                    && "streaming".equalsIgnoreCase(RommApi.str(o, "device_type"))) return o;
        }
        return null;
    }

    /** Keeps the claim alive. Returns the status RomM reports (null when the call failed). */
    JSONObject heartbeat() {
        RommApi.Reply r = beat();
        return r.ok() ? r.json() : null;
    }

    /** A heartbeat's whole answer: a 404 says RomM finds no game of yours by this claim there (StreamActivity asks the status). */
    RommApi.Reply beat() { return control("POST", "/api/streaming/sessions/" + platform + "/heartbeat?", "", null); }

    /**
     * A heartbeat answered with nothing worth reading (no answer, a server error, a refusal): RomM didn't answer at
     * this address (apiSilent). A 404 is an answer (no game of yours by this claim), not silence.
     */
    static boolean silent(int beatCode) { return (beatCode < 200 || beatCode >= 300) && beatCode != 404; }

    /**
     * A heartbeat that didn't go through, a 404 included: RomM may answer at the game's other address. A phone that
     * changed Wi-Fi can find another server's 404 at the old one, so that is asked before a 404 is believed.
     */
    static boolean elsewhereMayAnswer(int beatCode) { return beatCode < 200 || beatCode >= 300; }

    /** A heartbeat's 404 ends the game here only when RomM's status for that claim calls it over too (Lockout.ENDED). */
    static boolean overAfterBeat(int beatCode, int ownState) { return beatCode == 404 && ownState == Lockout.ENDED; }

    RommApi.Reply swapDisc(int fileId) { return post("/swap-disc", "{\"file_id\":" + fileId + "}"); }

    RommApi.Reply saveState(int slot) { return post("/save-state", "{\"slot\":" + slot + "}"); }
    RommApi.Reply loadState(int slot) { return post("/load-state", "{\"slot\":" + slot + "}"); }

    /** Saves (autosave slot) and frees the container. wait = until the emulator confirms the save. */
    RommApi.Reply saveAndExit(boolean wait) {
        return post("/save-and-exit", "{\"slot\":" + autosaveSlot + ",\"wait\":" + wait + "}");
    }

    /** Frees the container without saving. */
    RommApi.Reply release() {
        return control("DELETE", "/api/streaming/sessions/" + platform + "?", "&save=false", null);
    }

    /** How ending a game went. */
    static final class End {
        RommApi.Reply reply;  // the last answer to the save (or to the release, when nothing was to be saved)
        boolean saved;        // RomM stored the game's save state (never on a console that makes none: noStates)
        boolean noStates;     // the console makes no save states (StreamSession.noStates): only the game's own saves are kept
        boolean held;         // the console may still be claimed: no answer to the release either, or a 404 its status doesn't call over
        boolean over;         // RomM ended the claim: it answered the end, or a 404 its status calls over too
        boolean unconfirmed;  // the save was refused only after a try with no answer: it may have been made, nothing was released
        boolean overBefore;   // that 404: it was over before this end reached it (saved and quit elsewhere, or ended by RomM)
        boolean late;         // a try of the save got no answer in time and was asked again: RomM may have done it meanwhile
        boolean kept;         // RomM answered the save with neither saved nor freed: not released, the game still runs (keptUnsaved)
        boolean busy;         // RomM was still busy with the room at the last try (busy): nothing saved or freed by this end, the game still runs
        boolean notRomm;      // the save's 2xx answer was not RomM's (no "saved" in it): nothing is known, nothing released
        boolean byList;       // saved, known from RomM's list of states: a try that got no answer had made it
        volatile int[] before; // RomM's save states as the end began (ids, newest first); null: not known, or no states here
    }

    /**
     * How a save and quit went, for the event log (StreamRunning's "Save and quit it"): what is known, never "not
     * saved" when it may have been. A try with no answer in time can still have saved (seen 2026-12-12: a save and
     * quit held back 40 s, its first try given up at 30 s, and the state was on RomM): the next try then finds the
     * game over, or refused, and only the first try knows.
     */
    static String outcome(End e) {
        int code = e.reply == null ? 0 : e.reply.code;
        boolean ok = e.reply != null && e.reply.ok();
        if (e.overBefore) return e.late ? "no answer in time, then over already: that first try most likely saved it"
                : "over already (404): saved and quit elsewhere, or ended by RomM";
        if (e.notRomm) return "a 2xx answer that isn't RomM's (no status, saved or released in it): nothing known, nothing released";
        if (e.busy) return e.kept ? "RomM was busy with the room to the last try (409, changing games): not saved, not released, still running"
                : "RomM was busy with the room to the last try of the release (409, changing games): still running";
        if (e.kept) return "RomM answered neither saved nor freed: not released, still running";
        if (e.held && code == 404) return "404, yet RomM's status doesn't call it over: still running";
        if (e.unconfirmed) return "no answer in time, then " + code + ": whether it saved isn't known; nothing released";
        if (e.held) return "no answer: whether it saved isn't known; it may still be running";
        if (e.byList) return "saved (a try with no answer made it: the state is on RomM's list)";
        if (e.saved) return "saved";
        if (e.noStates && ok) return "no save states on this console: its own saves kept";
        return "not saved, " + code;
    }

    /** RomM ended the claim: the end's last call (save, or release after it) went through, or got 404 and the status calls it over. */
    static boolean endedBy(int lastCode, int ownState) {
        return lastCode >= 200 && lastCode < 300 || lastCode == 404 && ownState == Lockout.ENDED;
    }

    /**
     * An end that asked for a save tells the player their progress may not be stored, unless the game was over before
     * this end reached it (End.overBefore: another of my devices saved and quit it, or RomM ended it; any save was made
     * then). A 404 the status doesn't call over is not saved (held). Judged by what the player keeps: on a console with
     * save states, the state (saved); on one with none (noStates: Switch, 3DS, Wii U, PS Vita here) RomM's "saved" is
     * always false and the game's own saves are what the end keeps, so a save and quit RomM answered (answered: 2xx)
     * kept them, and only a failed one warns. Whether they reached RomM is looked at after the end (checkFiled).
     */
    static boolean saveMayBeLost(boolean save, boolean noStates, boolean answered, boolean saved, boolean overBefore) {
        if (!save || overBefore) return false;
        return noStates ? !answered : !saved;
    }

    static boolean saveMayBeLost(boolean save, End e) {
        if (e.notRomm) return save && !e.overBefore; // (on any console: nothing is known of that save)
        return saveMayBeLost(save, e.noStates, e.reply != null && e.reply.ok(), e.saved, e.overBefore);
    }

    /**
     * After a save and quit on a console with no save states that RomM answered: look whether the game's own save
     * reached RomM (SavePictureUpload's looks at its saves), and warn only when none came (notFiledWords).
     */
    static boolean checkFiled(boolean save, End e) {
        return save && e.noStates && e.over && !e.overBefore && e.reply != null && e.reply.ok();
    }

    /** The late warning when a checked end's save never reached RomM (checkFiled). game: its name, "" not known. */
    static String notFiledWords(String game) {
        return (game == null || game.isEmpty() ? "The game's" : game + "'s") + " save didn't reach RomM. Your latest progress may not be stored.";
    }

    /**
     * What to tell the player after an end that asked for a save: null when it was saved (or was over before), else
     * the reason in a sentence. The one wording for every end (StreamActivity.endOnServer's callers).
     */
    static String notSaved(boolean save, End e) {
        if (!saveMayBeLost(save, e)) return null;
        if (e.notRomm) return "The answer to the save didn't come from RomM.";
        if (e.busy) return BUSY_WORDS;
        int code = e.reply == null ? 0 : e.reply.code;
        return notSavedWords(e.reply != null && e.reply.ok(), code, e.unconfirmed);
    }

    /** Said after a save and quit RomM was too busy with the room to take (End.busy): the game still runs there. */
    static final String BUSY_WORDS = "RomM was busy with the game, so it wasn't saved. It is still on the server: Resume it, then try again.";

    static String notSavedWords(boolean ok, int code, boolean unconfirmed) {
        return ok ? "The emulator didn't confirm the save."
                : again(code) ? "The server didn't answer the save."
                : unconfirmed ? "The server didn't confirm the save."
                : refused(code) ? "RomM no longer accepts your sign-in, so the game wasn't saved. It is still on the server: sign in again, then Resume it."
                : "RomM couldn't save the game (" + code + ").";
    }

    /** The end's last call found no game of yours (404) and RomM's status calls it over: it was over already. */
    static boolean overBefore(int lastCode, int ownState) { return lastCode == 404 && ownState == Lockout.ENDED; }

    /** The game may still run after the end: no answer, or a 404 whose status still calls it yours or says nothing. */
    static boolean heldAfter(int lastCode, int ownState) {
        return again(lastCode) || refused(lastCode) || lastCode == 404 && ownState != Lockout.ENDED;
    }

    /**
     * RomM refused this device's sign-in (401 / 403): it still holds the game, nothing was saved or ended, so the note
     * about the game stays and the next start asks RomM about it (review S4: it was cleared, as if the game were over).
     */
    static boolean refused(int code) { return code == 401 || code == 403; }

    /**
     * Calls Android must not send a second time by itself (RommApi.call, unrepeated): the save and quit, and a save
     * state made or loaded. Each is asked again only by the app, which then knows an earlier try may have worked.
     */
    static boolean sentOnce(String method, String path) {
        if (!"POST".equals(method) || path == null) return false;
        int q = path.indexOf('?');
        String p = q < 0 ? path : path.substring(0, q);
        return p.endsWith("/save-and-exit") || p.endsWith("/save-state") || p.endsWith("/load-state");
    }

    /**
     * Whether RomM's list of this game's save states is asked before a save is called not made: a try got no answer
     * (it may have saved), and what came after says nothing was saved (the next try's "not saved, freed", or its
     * refusal). Only on a console that makes save states.
     */
    static boolean asksTheList(boolean unanswered, boolean ok, boolean saved, boolean noStates) {
        return unanswered && !noStates && (!ok || !saved);
    }

    /**
     * Whether a 2xx answer to the save is RomM's own: it names at least one of status, saved, released. A page from
     * something in between (a proxy's sign-in wall, a hotel Wi-Fi's page) names none.
     */
    static boolean rommsAnswer(JSONObject o) {
        return o != null && (o.has("saved") || o.has("released") || o.has("status"));
    }

    /** A save state is on RomM's list now that was not there when the end began (ids, newest first; null: not known). */
    static boolean newerState(int[] before, int[] now) {
        if (before == null || now == null || now.length == 0) return false;
        return before.length == 0 || now[0] > before[0];
    }

    /**
     * After a save RomM confirmed: whether a restart that starts "from the newest save" first waits for that state to
     * show on RomM's list. Not when the list already proved it (byList), on a console with no states, or when the
     * list as it was before is not known (nothing to compare with).
     */
    static boolean waitsForTheList(boolean saved, boolean byList, boolean noStates, int[] before) {
        return saved && !byList && !noStates && before != null;
    }

    private static final long[] LISTED_MS = {0, 700, 1500, 2500};

    /** Looks at RomM's list until a state newer than before is on it (about 5 s at most). Blocking. */
    boolean listedSince(int[] before) {
        if (before == null) return false;
        for (long wait : LISTED_MS) {
            try { Thread.sleep(wait); } catch (InterruptedException e) { return false; }
            if (newerState(before, resumableStates())) return true;
        }
        return false;
    }

    /** No answer, or the server (or the proxy in front of it) is in trouble: not a "no". Worth asking again. */
    static boolean again(int code) { return code == 0 || code >= 500; }

    /**
     * RomM (5.6) is busy with the game's room and did nothing: 409 with its own detail "That session is changing
     * games, try again shortly". It answers a save and quit, a release and a join that way while something else holds
     * the room: a guest taking a seat (5 s at most), another end of the same game (a save and quit that got no answer
     * here may still be running there), a check of who may still play, a change of game (minutes). Not a "no": asked
     * again like no answer, and never followed by a release, which would end the game unsaved (rule 8). Every other
     * 409 (a detail that is an object, or other words) means what it meant.
     */
    static boolean busy(int code, String body) {
        if (code != 409 || body == null) return false;
        try {
            Object d = new JSONObject(body).opt("detail");
            return d instanceof String && ((String) d).toLowerCase(java.util.Locale.ROOT).contains("changing games");
        } catch (Exception e) { return false; }
    }

    static boolean busy(RommApi.Reply r) { return r != null && busy(r.code, r.body); }

    /**
     * The waits between tries: 19 s over four tries. Enough for what holds RomM's room for a moment (a guest's join
     * is one call to the seat with a 5 s limit, a release or a check of who may play is shorter). Not meant to outlast
     * a change of game (a save and up to two launches, minutes): that ends as "still running, not saved" and the
     * player tries again.
     */
    private static final long[] AGAIN_MS = {3000, 6000, 10_000};

    /** The clock the waits between tries run on (REAL but in a test). */
    StreamStart.Clock clock = StreamStart.REAL;

    /**
     * Asks until there is a real answer (or the tries run out): again after no answer, and after RomM's "busy with
     * the room". unanswered[0], when given: an earlier try got no answer (a busy one was answered: it did nothing).
     */
    private RommApi.Reply insist(boolean save, boolean[] unanswered) {
        RommApi.Reply r;
        for (int i = 0; ; i++) {
            r = save ? saveAndExit(true) : release();
            if (!again(r.code) && !busy(r) || i >= AGAIN_MS.length) return r;
            if (unanswered != null && again(r.code)) unanswered[0] = true;
            try { clock.sleep(AGAIN_MS[i]); } catch (InterruptedException e) { return r; }
        }
    }

    /**
     * Whether a release follows the answer to a save and exit. After a good answer: when RomM saved but didn't free
     * the console. After a refusal (4xx): only when it answered the first try. A refusal that follows a try with no
     * answer may only mean that first try is still saving, or has finished (409, 404): a release then could throw
     * that save away (architecture rule 8), so there is none.
     */
    static boolean releaseAfter(boolean ok, boolean released, boolean unanswered) {
        return ok ? !released : !unanswered;
    }

    /** A stream connect that ended on an HTTP answer other than the switch to a websocket (SelkiesSocket: "server said: HTTP/1.1 200"). */
    static boolean answeredNotStream(String why) { return why != null && why.contains("server said:"); }

    /**
     * A good answer that says neither saved nor freed, on a console that makes save states: the game still runs and
     * its state was not stored. A release now would end it with nothing kept (rule 8), so there is none: the game
     * stays, and the player is told it is still running (End.held). A console without states always says saved:
     * false and is released as before. (Review 2026-12-24, 29; RomM has not been seen to answer this pair.)
     */
    static boolean keptUnsaved(boolean ok, boolean saved, boolean released, boolean noStates) {
        return ok && !saved && !released && !noStates;
    }

    /**
     * The game's emulator looks stopped on the seat (nothing has arrived for 20 s on an open connection). The end then
     * still asks for a save first, since an emulator that only hung for a while can make one (it was released unsaved
     * at once before: review 2026-12-26, 9), and frees the console after an answer of "not saved, not freed", which
     * for a running game would leave it running.
     */
    volatile boolean emulatorGone;

    static boolean freesAfterStop(boolean emulatorGone, boolean ok, boolean saved, boolean released) {
        return emulatorGone && ok && !saved && !released;
    }

    /** Why the console may stay held after an end, for the event log. A release is named only when one was sent. */
    static String heldWhy(boolean save, int code, boolean kept, boolean unconfirmed, boolean notRomm, boolean busy) {
        return code == 404 ? "RomM found no game by this claim, yet its status doesn't call it over"
                : notRomm ? "the save's answer was not RomM's, so nothing was released"
                : busy ? (kept ? "RomM was busy with the room at every try of the save and quit (no release was sent: it would end the game unsaved)"
                        : "RomM was busy with the room at every try of the release")
                : kept ? "RomM answered the save with neither saved nor freed, so it was not released"
                : unconfirmed ? "the save was refused only after a try with no answer"
                : save && again(code) ? "no answer to the save and quit (no release was sent: it could throw away a save still being made)"
                : "no answer to the release";
    }

    /**
     * Ends the game on the server (blocking; when the server never answers, about 3.5 minutes: 4 save tries of 30 s and
     * 19 s of waits, then 4 release tries of 10 s and the same waits). save: save and exit;
     * a save that got no answer or a server error is asked for again and never followed by a release, which would
     * throw away a save still being written (architecture rule 8). Only a real refusal (4xx) to the first try, or
     * RomM saying it saved but didn't free the console, is followed by a release (releaseAfter). RomM's "busy with
     * the room" (busy) is asked again like no answer; a save still answered that way at the last try is not followed
     * by a release either: the game stays, not saved (End.busy, held). Without save: a release, asked again until it
     * is answered. A last answer of 404 (no game of yours by this claim) is over only when RomM's status calls it
     * over too; else the game may still run (held), and nothing says it ended.
     */
    End end(boolean save) {
        final End e = new End();
        e.noStates = noStates;
        boolean[] unanswered = {false};
        // RomM's save states as the end begins, read beside the save (never ahead of it: the save must not wait):
        // what tells a save that an unanswered try made from one that was never made, and what a restart waits for
        Thread look = null;
        if (save && !noStates) {
            look = new Thread(() -> e.before = resumableStates(), "arcade-states-before");
            look.start();
        }
        e.reply = insist(save, unanswered);
        if (look != null) try { look.join(12_000); } catch (InterruptedException ignored) { }
        e.late = save && unanswered[0];
        RommApi.Reply last = e.reply;
        if (save && !again(last.code)) {
            boolean released = true;
            if (last.ok()) {
                JSONObject o = last.json();
                // only RomM's own words count as saved: an answer that isn't RomM's (a proxy's page, a sign-in wall)
                // says neither, and reads as not saved and not freed (review 2026-12-26, 11)
                e.notRomm = !rommsAnswer(o);
                e.saved = !e.notRomm && o.optBoolean("saved", true);
                released = !e.notRomm && o.optBoolean("released", true);
            }
            // a try that got no answer may have saved; what RomM said to the next one ("not saved, freed" while the
            // first was still saving, or a refusal) doesn't know. RomM's list of states does (review 2026-12-26, 3).
            if (asksTheList(unanswered[0], last.ok(), e.saved, noStates) && listedSince(e.before)) { e.saved = true; e.byList = true; }
            if (e.notRomm) e.kept = true;
            else if (busy(last) && !unanswered[0]) e.kept = e.busy = true; // (every try did nothing: no release, the game stays, not saved)
            else if (freesAfterStop(emulatorGone, last.ok(), e.saved, released)) last = insist(false, null); // (nothing runs: nothing to keep)
            else if (keptUnsaved(last.ok(), e.saved, released, noStates)) e.kept = true;
            else if (releaseAfter(last.ok(), released, unanswered[0])) last = insist(false, null); // (refused: at least free the console)
            else if (!last.ok() && !e.byList) e.unconfirmed = true;
        }
        if (busy(last) && (!save || last != e.reply)) e.busy = true; // (the release was never taken: the console is still claimed)
        int own = last.code == 404 ? ownSession(platform, claimedAt).state : Lockout.NO_ANSWER;
        e.held = e.kept || e.busy || heldAfter(last.code, own) || e.unconfirmed && last.code != 404; // (a 404 is settled by the status)
        e.over = endedBy(last.code, own);
        e.overBefore = overBefore(last.code, own);
        return e;
    }

    private RommApi.Reply post(String what, String body) {
        return control("POST", "/api/streaming/sessions/" + platform + what + "?", "", body);
    }

    /**
     * A call about this game: path, then which game (query), then more. A container known only from RomM's activity
     * (a game another device started) can be the wrong one, and RomM answers 404 to it. So a 404 that named a
     * container is asked once more without it: RomM then finds your own game on that console by its claim. When that
     * finds it, the container is left out from then on (heartbeats, save and quit, release).
     */
    private RommApi.Reply control(String method, String path, String more, String body) {
        String c = container;
        // (the claim was given up meanwhile, claimOnceMore: a release that names no claim is never sent, it could
        // only end a game that is not this one)
        if (claimedAt == null && "DELETE".equals(method)) return new RommApi.Reply(404, "");
        RommApi.Reply r = call(method, path + query(c, claimedAt) + more, body);
        if (!askWithoutContainer(r.code, c)) return r;
        RommApi.Reply again = call(method, path + query(null, claimedAt) + more, body);
        if (again.ok() && c.equals(container)) {
            container = null;
            containerDropped = c;
        }
        return again;
    }

    /** The container RomM found no game in, and that this game's calls leave out since (null: none). */
    volatile String containerDropped;

    /** A control call's 404 that named a container: asked once more without it (control). */
    static boolean askWithoutContainer(int code, String container) {
        return code == 404 && container != null && !container.isEmpty();
    }

    /**
     * Which game a control call means. RomM answers 404 to an empty "container=", so a game whose container
     * isn't known (gone back into after a restart) leaves it out: RomM then takes your own game on that console.
     * Always with claimed_at: without a container RomM may hand an admin someone else's game, and the claimed_at
     * is what tells them apart.
     */
    static String query(String container, String claimedAt) {
        return (container == null || container.isEmpty() ? "" : "container=" + enc(container) + "&") + "claimed_at=" + enc(claimedAt);
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); } catch (Exception e) { return ""; }
    }

    /**
     * The stream seat's path from status.host or an invite link: "/streaming2/?token=T" -> "/streaming2". A server
     * can have several seats (one per stream container), each under its own path; the first is "/streaming".
     */
    static String station(String hostOrLink) {
        String p = hostOrLink == null ? null : android.net.Uri.parse(hostOrLink).getPath();
        if (p == null) return "/streaming";
        while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return p.isEmpty() ? "/streaming" : p;
    }

    /** Where a seat's stream connects, under its path (station): one spelling, SelkiesSocket's. */
    static String socketPath(String station) { return SelkiesSocket.streamPath(station); }

    /** Stream room token from status.host ("/streaming/?token=T"). */
    static String token(String host) {
        if (host == null) return null;
        int i = host.indexOf("token=");
        if (i < 0) return null;
        String t = host.substring(i + 6);
        int amp = t.indexOf('&');
        return amp >= 0 ? t.substring(0, amp) : t;
    }

    // ---- HTTP ---------------------------------------------------------------------------------

    RommApi.Reply call(String method, String path, String json) {
        // RomM waits for the emulator to confirm a save: give that one longer. A claim can spend up to 30 s
        // saving and ending your own game left behind on that console first: given up sooner, RomM still
        // claims a console the app doesn't know it holds. A save state made or loaded waits for the emulator the
        // same way (a GameCube load answered after the 10 s the rest gets, and was called a failure).
        boolean post = method.equals("POST");
        boolean state = post && (path.endsWith("/save-state") || path.endsWith("/load-state"));
        int ms = post && path.contains("save-and-exit") || state ? 30_000 : post && path.equals("/api/streaming/sessions") ? 45_000 : 10_000;
        return RommApi.call(method, api + path, json, ms, sentOnce(method, path));
    }
}
