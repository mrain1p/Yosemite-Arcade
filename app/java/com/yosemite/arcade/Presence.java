package com.yosemite.arcade;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * RomM's "who is playing what" (its activity feature), read side.
 *
 * RomM itself announces every streamed game to the other people on the server (handler/streaming/lifecycle), and
 * its web page announces in-browser games. So this app sends nothing of its own: it reads the list of everyone
 * playing right now, and listens on RomM's live socket, which says so the moment someone starts or stops. The
 * socket is only the nudge to ask RomM again, so nothing breaks when it is unavailable (the 40 second check stays).
 * (Privacy: in-browser games are kept quiet in tv.js unless the user switched sharing on; streams can't be hidden
 * from here, RomM has no per-user setting for it.)
 */
final class Presence {

    private Presence() { }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // ---- who else is playing -----------------------------------------------------------------------------

    /**
     * Who you are on the server in use, all in one object (rule 12): forgetMe() replaces it, so a field added here is
     * forgotten with the rest. me() takes the reference before it asks RomM: an answer that comes after a switch lands
     * in the object it started with, which nobody reads any more.
     */
    private static final class Kept {
        volatile String meBase, meName;
        volatile int meId;
        volatile boolean meAdmin;
    }

    private static volatile Kept kept = new Kept();

    /** The name me() last had from RomM (null before it asked). Never blocks. */
    static String knownMe() { return kept.meName; }

    /** Someone else signed in: the next me() asks RomM again. */
    static void forgetMe() { kept = new Kept(); }

    /** The signed-in user's name on this server ("" when unknown, or with no server: a guest in by an invite
     *  link has none). Blocking the first time. */
    static String me(String base) {
        if (base == null || base.isEmpty()) return "";
        final Kept k = kept; // (one object: forgetMe may replace it on another thread meanwhile, SS-D5)
        String known = k.meName;
        if (base.equals(k.meBase) && known != null) return known;
        JSONObject o = Library.json(base + "/api/users/me");
        String n = o == null ? "" : RommApi.str(o, "username");
        if (o != null) {
            k.meBase = base; k.meName = n; k.meId = o.optInt("id"); k.meAdmin = "admin".equalsIgnoreCase(RommApi.str(o, "role"));
            face(base, o, "id");
        }
        return n;
    }

    /**
     * Whether an account has a profile picture, as one of RomM's answers about it says (avatar_path; idKey: where that
     * answer keeps the account's id): told to Faces, which shows it wherever the person's face is drawn.
     */
    private static void face(String base, JSONObject o, String idKey) {
        if (!o.has("avatar_path")) return;
        Faces.learn(base, RommApi.str(o, "username"), o.optInt(idKey), !RommApi.str(o, "avatar_path").isEmpty(), 0);
    }

    // ---- messages and invites: RomM's notifications (5.5 and later) ------------------------------------

    private static volatile String notesBase;
    private static volatile boolean notesThere;

    /** This user's notifications, newest first; null when the server has none (RomM before 5.5) or didn't answer. */
    static JSONArray notifications(String base) {
        RommApi.Reply r = RommApi.call("GET", base + "/api/notifications", null);
        if (r.code == 404 || r.code == 405) { notesBase = base; notesThere = false; return null; }
        if (!r.ok()) return null;
        notesBase = base; notesThere = true;
        return r.array();
    }

    /** The notice that carries a server's away address to a device that lacks it (Library.tellAway). Its words are
     *  what RomM's website shows for it; the app reads only the data. */
    static final String AWAY_TITLE = "Yosemite Arcade: this server's address away from home";

    static JSONObject awayData(String away) {
        try { return new JSONObject().put("arcade_tv", new JSONObject().put("type", "away").put("away", away)); }
        catch (Exception e) { return null; }
    }

    /** True for a notice that carries an away address (never a message card: PlayingWatch.incoming). */
    static boolean isAway(JSONObject n) {
        JSONObject d = n == null ? null : n.optJSONObject("data");
        JSONObject a = d == null ? null : d.optJSONObject("arcade_tv");
        return a != null && "custom".equals(n.optString("kind")) && "away".equals(a.optString("type"));
    }

    /**
     * The away (https) address the newest such notice in this person's notifications names, read or not; null: none.
     * RomM lets only the person's own account, or an admin, write a notification to them, so this is the word of
     * one of their own devices or of an admin's, whatever anyone says in the hangout. No blocking.
     */
    static String awayNamed(JSONArray notes) {
        for (int i = 0; notes != null && i < notes.length(); i++) { // newest first
            JSONObject n = notes.optJSONObject(i);
            if (!isAway(n)) continue;
            String o = Romm.origin(n.optJSONObject("data").optJSONObject("arcade_tv").optString("away"));
            if (o != null && o.startsWith("https://")) return o;
        }
        return null;
    }

    /** Not blocking: true once we know this server has notifications and the signed-in user may notify others. */
    static boolean canSend(String base) {
        final Kept k = kept;
        return base != null && base.equals(notesBase) && notesThere && base.equals(k.meBase) && k.meAdmin;
    }

    static int myId() { return kept.meId; }

    static void read(String base, int id) {
        RommApi.call("POST", base + "/api/notifications/read", "{\"ids\":[" + id + "]}");
    }

    /** Everyone else on the server as {id, username}. Empty when RomM won't say (not an administrator). Blocking. */
    static List<String[]> users(String base) {
        List<String[]> out = new ArrayList<>();
        String me = me(base);
        JSONArray a = Library.array(base + "/api/users");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !o.optBoolean("enabled", true)) continue;
            String n = RommApi.str(o, "username");
            if (n.isEmpty() || n.equalsIgnoreCase(me)) continue;
            face(base, o, "id");
            out.add(new String[]{String.valueOf(o.optInt("id")), n});
        }
        return out;
    }

    /** One notification to those users. RomM's answer (code 0: no answer). Blocking. */
    static RommApi.Reply send(String base, List<Integer> to, String title, String body, String link, JSONObject data) {
        try {
            JSONObject o = new JSONObject();
            o.put("title", title);
            if (body != null) o.put("body", body);
            if (link != null) o.put("link", link);
            if (data != null) o.put("data", data);
            o.put("kind", "custom");
            o.put("level", "info");
            o.put("recipients", new JSONArray(to));
            return RommApi.call("POST", base + "/api/notifications", o.toString());
        } catch (Exception e) {
            return new RommApi.Reply(0, e.getMessage());
        }
    }

    /** Everyone else playing right now and sharing it, plus the games open to others. Blocking. */
    static List<LibraryActivity.Playing> everyone(String base) {
        List<LibraryActivity.Playing> out = new ArrayList<>();
        String me = me(base);
        JSONArray a = Library.array(base + "/api/activity");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optInt("rom_id") <= 0) continue;
            String who = RommApi.str(o, "username");
            face(base, o, "user_id");
            if (who.equalsIgnoreCase(me)) continue; // that's us (this TV, or our own phone or handheld)
            if (Hangout.hidden(who)) continue;      // they chose to be hidden (their Yosemite Arcade said so)
            LibraryActivity.Playing p = new LibraryActivity.Playing();
            p.host = who;
            p.game = RommApi.str(o, "rom_name");
            p.romId = o.optInt("rom_id");
            p.platform = RommApi.str(o, "platform_slug");
            p.container = "";
            p.streamed = "streaming".equalsIgnoreCase(RommApi.str(o, "device_type"));
            // when it started, fresh with every answer: kept per person and game instead, a game they quit and started
            // again kept its first start ("Open · 15 min" three minutes in, 2026-12-11)
            p.since = StreamScreens.isoTime(RommApi.str(o, "started_at"));
            if (!has(out, p)) out.add(p);
        }
        for (LibraryActivity.Playing j : LibraryActivity.playingNow(base)) { // open to others: can be joined
            LibraryActivity.Playing same = null;
            for (LibraryActivity.Playing p : out) if (p.romId == j.romId && p.host.equalsIgnoreCase(j.host)) same = p;
            if (same == null) { j.joinable = true; j.streamed = true; out.add(0, j); }
            else { same.joinable = true; same.streamed = true; same.platform = j.platform; same.container = j.container; }
        }
        return out;
    }

    private static boolean has(List<LibraryActivity.Playing> list, LibraryActivity.Playing p) {
        for (LibraryActivity.Playing x : list) if (x.romId == p.romId && x.host.equalsIgnoreCase(p.host)) return true;
        return false;
    }

    // ---- RomM's live socket (Socket.IO over a websocket): "something changed, ask again" ---------------------

    private static SelkiesSocket feed;
    private static String feedBase;
    private static Runnable onChange; // PlayingWatch's, the feed's one owner: the feed runs only while it is set
    private static int retries;
    private static final Runnable reconnect = Presence::open;

    /** Starts (or keeps) the live feed for this server. changed runs on the main thread, at most every 2 s. */
    static void listen(String base, Runnable changed) {
        onChange = changed;
        MAIN.removeCallbacks(reconnect);
        if (feed != null && base.equals(feedBase)) return;
        close();
        feedBase = base;
        retries = 0;
        open();
    }

    static void quiet() {
        onChange = null;
        MAIN.removeCallbacks(reconnect);
        close();
        feedBase = null;
    }

    private static void close() {
        SelkiesSocket f = feed;
        feed = null;
        if (f != null) f.close();
    }

    private static long lastNudge;
    private static final Runnable nudge = () -> { Runnable r = onChange; if (r != null) r.run(); };

    private static void open() {
        final String base = feedBase;
        if (base == null || onChange == null) return;
        WsRoute route = WsRoute.of(base, null);
        if (route == null) return;
        final SelkiesSocket[] mine = new SelkiesSocket[1];
        SelkiesSocket s = new SelkiesSocket(new SelkiesSocket.Listener() {
            @Override public void onOpen(String protocol) { }
            @Override public void onText(String t) {
                SelkiesSocket me = mine[0];
                if (me == null || feed != me) return;
                if (t.startsWith("0")) me.sendText("40");            // engine open -> join the default namespace
                else if (t.equals("2")) me.sendText("3");             // ping -> pong
                else if (t.startsWith("40")) retries = 0;             // connected
                else if (t.startsWith("42[\"activity:") || t.startsWith("42[\"notifications:")) { // someone plays / a message came
                    long now = System.currentTimeMillis();
                    MAIN.removeCallbacks(nudge);
                    MAIN.postDelayed(nudge, now - lastNudge > 2000 ? 300 : 2000);
                    lastNudge = now;
                }
            }
            @Override public void onBinary(byte[] data, int len) { }
            @Override public void onClosed(String why) {
                if (feed != mine[0]) return;
                feed = null;
                if (onChange == null) return;
                MAIN.postDelayed(reconnect, Math.min(120_000, 5000L << Math.min(retries++, 5)));
            }
        });
        mine[0] = s;
        feed = s;
        s.silenceTimeoutMs = 90_000; // RomM pings well inside that
        s.extraHeaders = Auth.headers(base);
        s.connect(route, "/ws/socket.io/?EIO=4&transport=websocket", new String[0]);
    }
}
