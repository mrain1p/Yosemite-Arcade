package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Friends on other RomM servers: who they are (FriendBook), whether they are on, and the messages and game invites
 * between you. Nothing is added to RomM for it, and a friend is not a user: no account on either server, no library.
 *
 * RomM does the verifying. Each side holds one profile-only key (scope me.read) on the other's account, made with
 * RomM's own device pairing and approved by the account's own app. With it a friend can read that account's profile
 * and nothing else. Two things ride on that:
 *   - each person's app, while it is on, opens a netplay room of its own (the friends room; not the server's hangout,
 *     where an outside friend would be told everyone's names) and writes {room, password, its connection} under one
 *     key of ours in its own RomM settings (ui_settings.arcade_friends), which only that account's keys can read;
 *   - a friend's app reads that with its key, joins the room (RomM lets anyone with the password in, no sign-in) and
 *     sends its key privately to the connection named there. The owner's app asks its own RomM whose key that is
 *     (the device RomM files it under), once per connection: from then on that connection is that friend.
 * Everything after goes privately between those two connections (RomM's webrtc-signal, which names the sender):
 * hello, messages, invites, "removed". Never to the room (FriendKinds; rule 11).
 *
 * Adding is by a link (FriendLinks) that works once and for ten minutes (FriendOffers): the one who opens it joins
 * the maker's room, the two prove they hold the link's secret, and each makes a pairing on its own server and hands
 * the other its code (FriendAdd). A failure on either side leaves no key behind.
 *
 * To the rest of the app an outside friend is a person named "name@host" (FriendLinks.handle): Hangout.send,
 * online and the message pipeline take such a name and come here, so cards, the chat and the outbox work as they do
 * for someone on your own server.
 *
 * A friend's key is a sign-in to someone else's server: it is sent only by RommApi.friend, only to that friend's
 * address, and never mixes with Auth (rule 2). Keys stay on this device, so the list is this device's own.
 * Opening a room needs RomM's website sign-in (as the hangout does): a device signed in with a code only can be a
 * friend and join rooms, but cannot be found by its friends until it signed in once with the password.
 *
 * One thread ("arcade-friends") owns the rooms; calls to servers run on Work.NET and come back to it.
 */
final class Friends {

    private Friends() { }

    /** Our key in a person's RomM settings (ui_settings). */
    static final String SETTING = "arcade_friends";
    private static final String ROOM_NAME = "Yosemite Arcade friends";
    private static final long TICK_MS = 10_000, LOOK_MS = 40_000, ADD_TRY_MS = 6000, ADD_ANSWER_MS = 150_000;
    private static final int MAX_FRIENDS_IN_ROOM = 60, MAX_MESSAGE = 16_000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final SecureRandom RANDOM = new SecureRandom();
    private static Handler work;
    private static Context app;

    private static synchronized Handler thread() {
        if (work == null) {
            HandlerThread t = new HandlerThread("arcade-friends");
            t.start();
            work = new Handler(t.getLooper());
        }
        return work;
    }

    // ---- what is kept, for one server and person (rule 12) ----------------------------------------------------

    /** What a friend last said about themselves, and which ways to them are up. */
    private static final class Seen {
        volatile boolean on;
        volatile String game = "";
        /** They are in my room, proved (their connection there); or "". */
        volatile String atMine = "";
        /** I am in their room and its owner greeted me. */
        volatile boolean atTheirs;
        /** Counts the connections to them, so a message kept for them goes when they are back (Hangout.keysOf). */
        volatile int round;
        boolean reach() { return atTheirs || !atMine.isEmpty(); }
    }

    private static final class Kept {
        volatile boolean up, ready, closed;
        volatile String base = "", pub = "", me = "", who = "", serverId = "";
        volatile int myId, gameId;
        volatile FriendBook book = new FriendBook();
        final FriendOffers offers = new FriendOffers();
        final Map<String, Seen> seen = new ConcurrentHashMap<>();
        // my own room (friends thread)
        Room mine;
        /** My room's name and password, kept while the list stays as it is, so a link sent a minute ago still opens it
         *  after the connection dropped; made anew when someone was removed. */
        String roomId = "", roomPass = "";
        boolean roomAgain;
        /** The link the Add friend screen shows now. */
        FriendOffers.Offer offer;
        long mineRetryAt;
        volatile boolean cantOpen;
        String published = "";
        boolean noGame; // the server has no game to hang a room on (asked again every five minutes)
        boolean publishing;
        final Map<String, String> proved = new HashMap<>();   // connection -> handle
        final Set<String> checked = new java.util.HashSet<>(); // connections whose key was looked at (one try each)
        // their rooms (friends thread)
        final Map<String, Room> visits = new HashMap<>();      // handle -> my connection in their room
        final Map<String, Long> lookAt = new HashMap<>();      // handle -> when to ask their server next
        final Set<String> looking = new java.util.HashSet<>();
        final Map<String, Integer> slow = new HashMap<>();
        final Map<String, FriendBook.Refusals> refusals = new HashMap<>(); // handle -> my key refused there, how often
        final Set<String> ids = new LinkedHashSet<>();         // messages already taken (they can come both ways)
        // adding myself with someone's link (friends thread)
        FriendAdd adding;
        Room addRoom;
        String addDev = "";
        final Set<String> addAsked = new java.util.HashSet<>();
        Adding addHears;
        long addSentAt;
    }

    private static volatile Kept kept = new Kept();

    /** Another server or person (Who.forgetKept), main thread: the rooms close and nothing of the last one stays. */
    static void forget() {
        final Kept old = kept;
        kept = new Kept();
        thread().post(() -> {
            close(old, false);
            // the last person's room is closed, so what RomM still says of it leads nowhere; it is taken out too where
            // their sign-in still answers (publish writes only into the account the entry is of, so never the next
            // person's). Where it doesn't, that account's next start here takes it out (start: published "?").
            if (!old.published.isEmpty() && old.myId > 0) publish(old, null);
        });
    }

    // ---- when it runs ---------------------------------------------------------------------------------------------

    /** The app is on and its server answers at b (Hangout calls this where it starts): friends are looked for. */
    static void up(Context c, final String b) {
        if (c == null || b == null) return;
        app = c.getApplicationContext();
        thread().post(() -> {
            final Kept k = kept;
            if (k.up && b.equals(k.base)) return;
            if (k.up) close(k, true); // (the same person, the server's other address: all again from there)
            k.up = true;
            k.closed = false;
            k.base = b;
            start(k);
        });
    }

    /** No screen of ours is up any more (Hangout's own wait has passed): leave every room, say so in RomM. */
    static void down() {
        thread().post(() -> { Kept k = kept; if (k.up) close(k, true); });
    }

    private static void close(Kept k, boolean unpublish) {
        k.up = false;
        k.ready = false;
        k.closed = true;
        if (k.mine != null) { k.mine.close(); k.mine = null; }
        for (Room r : k.visits.values()) r.close();
        k.visits.clear();
        if (k.adding != null) stopAdding(k, "failed"); // (its card hears, and the key made for it goes)
        if (k.addRoom != null) { k.addRoom.close(); k.addRoom = null; }
        k.proved.clear();
        k.checked.clear();
        for (Seen s : k.seen.values()) { s.atMine = ""; s.atTheirs = false; s.on = false; }
        if (unpublish && !k.published.isEmpty() && k == kept) publish(k, null);
        if (k == kept) changed();
    }

    private static void start(final Kept k) {
        final Context c = app;
        if (c == null) return;
        net(() -> {
            Store.Server sv = new Store(c).active();
            JSONObject u = RommApi.json(k.base + "/api/users/me");
            final String name = u == null ? "" : RommApi.str(u, "username");
            final int id = u == null ? 0 : u.optInt("id");
            final String sid = sv == null ? "" : sv.id;
            // the address friends are given: the one that works away from home when the server has one
            final String away = sv == null ? null : Romm.origin(sv.remote);
            final String pub = away != null ? away : Romm.origin(k.base);
            final FriendBook book = name.isEmpty() || sid == null ? null : load(c, sid, name);
            thread().post(() -> {
                if (k != kept || !k.up) return;
                if (book == null || id <= 0 || !Auth.ours(k.base)) { // not signed in (yet), or the server didn't answer
                    thread().postDelayed(() -> { if (k == kept && k.up && !k.ready) start(k); }, 60_000);
                    return;
                }
                k.me = name;
                k.myId = id;
                k.serverId = sid;
                k.pub = pub;
                k.who = sid + "|" + name.toLowerCase(java.util.Locale.ROOT);
                k.book = book;
                k.published = "?"; // (not known: an entry left by an earlier run is taken out, or replaced, at the first tick)
                k.ready = true;
                log("Friends: " + book.all().size() + " on other servers");
                tick(k);
                changed();
            });
        });
    }

    /** Every few seconds: is my room as it should be, and is each friend looked for. */
    private static void tick(final Kept k) {
        if (k != kept || !k.up || !k.ready) return;
        thread().removeCallbacksAndMessages(TICK);
        thread().postAtTime(() -> tick(k), TICK, android.os.SystemClock.uptimeMillis() + TICK_MS);
        long now = System.currentTimeMillis();
        myRoom(k, now);
        for (FriendBook.Friend f : k.book.all()) {
            String h = f.handle();
            if (k.visits.containsKey(h) || k.looking.contains(h)) continue;
            Long at = k.lookAt.get(h);
            if (at != null && now < at) continue;
            look(k, f);
        }
        if (k.adding != null) addStep(k, now);
    }

    private static final Object TICK = new Object();

    private static void soon(final Kept k) {
        thread().removeCallbacksAndMessages(TICK);
        thread().postAtTime(() -> tick(k), TICK, android.os.SystemClock.uptimeMillis() + 300);
    }

    // ---- my own room ----------------------------------------------------------------------------------------------

    private static boolean webSignedIn() {
        Context c = app;
        Store.Server s = c == null ? null : new Store(c).active();
        return s != null && Auth.webSignedIn(s);
    }

    /** Adding a friend from here, or being found by the ones you have, needs RomM's website sign-in once (as messages
     *  and parties do): this device has a code sign-in only, or RomM refused to open its room. */
    static boolean needsWebSignIn() { return !webSignedIn() || kept.cantOpen; }

    private static void myRoom(final Kept k, long now) {
        boolean want = (!k.book.none() || k.offers.any(now)) && webSignedIn();
        if (!want) {
            if (k.mine != null) { k.mine.close(); k.mine = null; k.proved.clear(); k.checked.clear(); roomGone(k); }
            if (!k.published.isEmpty() && !k.publishing) publish(k, null);
            return;
        }
        if (k.mine == null) {
            if (now < k.mineRetryAt) return;
            k.mineRetryAt = now + 30_000;
            openMine(k);
            return;
        }
        // said in RomM while I can be seen, taken out when I chose to appear offline or have nobody to tell
        String say = k.mine.in && !k.mine.sid.isEmpty() && k.book.see() != FriendBook.SEE_NOTHING && !k.book.none()
                ? k.mine.id + "|" + k.mine.sid : "";
        if (!say.equals(k.published) && !k.publishing) publish(k, say.isEmpty() ? null : k.mine);
    }

    private static void openMine(final Kept k) {
        final Room r = new Room(k, k.base, true);
        k.mine = r;
        final boolean again = !k.roomId.isEmpty();
        if (!again) {
            k.roomId = "arcadefr-" + Long.toString(System.currentTimeMillis(), 36) + "-" + word(6);
            k.roomPass = word(20);
        }
        r.id = k.roomId;
        r.pass = k.roomPass;
        r.key = "f#" + word(10);
        r.events = new Room.Events() {
            @Override public void connected() {
                if (k.gameId > 0) { open(); return; }
                net(() -> {
                    JSONArray first = RommApi.array(k.base + "/api/roms?limit=1&order_by=id&order_dir=asc");
                    JSONObject g = first == null ? null : first.optJSONObject(0);
                    final int id = g == null ? 0 : g.optInt("id");
                    thread().post(() -> {
                        k.gameId = id;
                        if (k.mine != r) return;
                        if (id > 0) { k.noGame = false; open(); return; }
                        // a server with no game (or that didn't answer): RomM hangs every room on one. Asked again in
                        // five minutes, not every few seconds
                        if (!k.noGame) log("Friends: no game on the server to hang a friends room on");
                        k.noGame = true;
                        r.close();
                        k.mine = null;
                        k.mineRetryAt = System.currentTimeMillis() + 5 * 60_000L;
                        changed();
                    });
                });
            }
            void open() {
                try {
                    JSONObject extra = new JSONObject().put("sessionid", r.id).put("userid", r.key).put("player_name", "friend-" + word(6))
                            .put("room_name", ROOM_NAME).put("game_id", String.valueOf(k.gameId));
                    r.emit("open-room", new JSONObject().put("extra", extra).put("maxPlayers", MAX_FRIENDS_IN_ROOM).put("password", r.pass), args -> {
                        Object err = args.opt(0);
                        if (err instanceof String && again) { // (maybe the old room still stands with a visitor in it: a new one)
                            k.roomId = "";
                            k.mineRetryAt = 0;
                            r.close();
                            if (k.mine == r) k.mine = null;
                            soon(k);
                            return;
                        }
                        if (err instanceof String) {
                            // RomM opens rooms only for its website sign-in with the emulation permission
                            if (!k.cantOpen) log("Friends: RomM didn't open a friends room (" + clip(String.valueOf(err)) + ")");
                            k.cantOpen = true;
                            k.mineRetryAt = System.currentTimeMillis() + 5 * 60_000L;
                            r.close();
                            if (k.mine == r) k.mine = null;
                            changed();
                            return;
                        }
                        k.cantOpen = false;
                        r.in = true;
                        log("Friends: my room is open");
                        soon(k);
                        changed();
                    });
                } catch (Exception e) { lost("couldn't ask"); }
            }
            @Override public void players() {
                // a connection that left is no longer that friend
                boolean any = false;
                for (Iterator<Map.Entry<String, String>> it = k.proved.entrySet().iterator(); it.hasNext(); ) {
                    Map.Entry<String, String> e = it.next();
                    if (r.sids.containsValue(e.getKey())) continue;
                    Seen s = k.seen.get(e.getValue());
                    if (s != null && e.getKey().equals(s.atMine)) { s.atMine = ""; if (!s.reach()) s.on = false; }
                    it.remove();
                    any = true;
                }
                k.checked.retainAll(r.sids.values());
                if (any) changed();
            }
            @Override public void signal(String from, JSONObject m) { atMine(k, r, from, m); }
            @Override public void lost(String why) {
                if (k.mine != r) return;
                if (r.in) log("Friends: my room's connection was lost (" + why + ")");
                r.close();
                k.mine = null;
                k.proved.clear();
                k.checked.clear();
                roomGone(k);
                k.mineRetryAt = System.currentTimeMillis() + 3000;
            }
        };
        r.connect();
    }

    private static void roomGone(Kept k) {
        boolean any = false;
        for (Seen s : k.seen.values()) if (!s.atMine.isEmpty()) { s.atMine = ""; if (!s.reach()) s.on = false; any = true; }
        if (any) changed();
    }

    /** Writes (r) or takes out (null) my room in my own RomM settings: the whole field is read, changed and written. */
    private static void publish(final Kept k, final Room r) {
        final String say = r == null ? "" : r.id + "|" + r.sid;
        final String room = r == null ? "" : r.id, pass = r == null ? "" : r.pass, sid = r == null ? "" : r.sid;
        k.publishing = true;
        net(() -> {
            boolean ok = false;
            try {
                JSONObject u = RommApi.json(k.base + "/api/users/me");
                if (u != null && u.optInt("id") == k.myId) {
                    JSONObject ui = u.optJSONObject("ui_settings");
                    if (ui == null) ui = new JSONObject();
                    boolean had = ui.has(SETTING);
                    if (say.isEmpty()) ui.remove(SETTING);
                    else ui.put(SETTING, new JSONObject().put("v", 1).put("room", room).put("pw", pass).put("sid", sid).put("at", System.currentTimeMillis()));
                    if (say.isEmpty() && !had) ok = true;
                    else {
                        Map<String, String> f = new HashMap<>();
                        f.put("ui_settings", ui.toString());
                        RommApi.Reply p = RommApi.form("PUT", k.base + "/api/users/" + k.myId, f);
                        ok = p.ok();
                        if (!ok) log("Friends: RomM didn't keep my room's place (" + p.code + ")");
                    }
                }
            } catch (Exception ignored) { }
            final boolean done = ok;
            thread().post(() -> {
                k.publishing = false;
                if (done) k.published = say;
                else k.mineRetryAt = System.currentTimeMillis(); // (asked again at the next tick)
            });
        });
    }

    /** A message that came to me in my own room, from that connection. */
    private static void atMine(final Kept k, final Room r, final String from, final JSONObject m) {
        final String type = m.optString("type");
        final String friend = k.proved.get(from);
        if (!FriendKinds.takes(type, true, false, friend != null)) return;
        try {
            switch (type) {
                case "ask": {
                    String offer = m.optString("offer"), n = m.optString("n");
                    if (!FriendLinks.token(n, 8, 64)) return;
                    FriendOffers.Offer o = k.offers.byId(offer);
                    if (o == null) return; // not a link of mine: nothing I could sign
                    FriendOffers.Check c = k.offers.check(offer, System.currentTimeMillis());
                    JSONObject a = new JSONObject().put("offer", offer);
                    if (r.sid.isEmpty()) return; // (RomM hasn't said which connection I am yet: nothing to sign for)
                    if (c == FriendOffers.Check.OK) a.put("proof", FriendOffers.mac(o.secret, FriendOffers.ownerWords(n, from, r.sid)));
                    else { String why = FriendOffers.why(c); a.put("why", why).put("proof", FriendOffers.mac(o.secret, FriendAdd.noWords(n, why, from, r.sid))); }
                    r.say(from, "owner", a);
                    return;
                }
                case "add": takeAdd(k, r, from, m); return;
                case "left": {
                    // the one who used my link gave up after all: what it made of them on my side goes too, so
                    // neither of us is left with a friend the other doesn't have (seen 2026-12-26 on a slow network)
                    FriendOffers.Offer o = k.offers.left(m.optString("offer"), m.optString("mac"), from, r.sid);
                    if (o == null || o.made.isEmpty()) return; // (still being made: takeAdd sees "left" when it is done)
                    String h = o.made;
                    o.made = "";
                    log("Friends: " + shown(h) + " gave up on my link: off my list again");
                    forgetFriend(k, h, true, false);
                    return;
                }
                case "key": {
                    final String key = m.optString("key");
                    if (friend != null || !k.checked.add(from) || !FriendLinks.token(key, 8, 512)) return;
                    checkKey(k, r, from, key, 0);
                    return;
                }
                default: fromFriend(k, friend, type, m, r, from);
            }
        } catch (Exception e) {
            log("Friends: dropped a message it couldn't handle (" + e.getClass().getSimpleName() + ")");
        }
    }

    /**
     * Whose key is that? Asked of my own RomM with the key alone: the account must be mine and the device it is filed
     * under a friend's. Only a real answer decides: 200 (a friend's, or nobody's) and RomM's refusal say "nokey" where
     * it is none; no answer, or my server having a bad moment, is asked again (three times), and then the connection
     * may show its key anew.
     */
    private static void checkKey(final Kept k, final Room r, final String from, final String key, final int tries) {
        net(() -> {
            final RommApi.Reply me = RommApi.friend(k.base, key, "GET", "/api/users/me", null);
            JSONObject u = me.code == 200 ? me.json() : null;
            final String dev = u != null && u.optInt("id") == k.myId ? RommApi.str(u, "current_device_id") : "";
            thread().post(() -> {
                if (k != kept || k.mine != r || !r.sids.containsValue(from)) return;
                boolean answered = me.code == 200 || (me.code == 401 || me.code == 403) && FriendBook.Refusals.rommSays(me.body);
                if (!answered) {
                    if (tries < 2) thread().postDelayed(() -> { if (k == kept && k.mine == r && r.sids.containsValue(from)) checkKey(k, r, from, key, tries + 1); }, 5000);
                    else k.checked.remove(from);
                    return;
                }
                FriendBook.Friend f = k.book.byDev(dev);
                if (f == null) { r.say(from, "nokey", new JSONObject()); return; }
                String h = f.handle();
                String was = null;
                for (Map.Entry<String, String> e : k.proved.entrySet()) if (e.getValue().equals(h)) was = e.getKey();
                if (was != null) k.proved.remove(was); // (their app came back on a new connection)
                k.proved.put(from, h);
                Seen s = seen(k, h);
                s.atMine = from;
                s.round++;
                r.say(from, "hello", myHello(k));
                log("Friends: " + f.name + " is in my room");
                changed();
            });
        });
    }

    /** Someone adds themselves with one of my links (FriendOffers.take): the link's maker's side of adding. */
    private static void takeAdd(final Kept k, final Room r, final String from, JSONObject m) throws Exception {
        final String offer = m.optString("offer"), name = m.optString("name"), code = m.optString("code");
        final String base = Romm.origin(m.optString("base"));
        if (!FriendLinks.name(name) || base == null || !base.equals(m.optString("base")) || !FriendLinks.allowed(base) || !FriendLinks.token(code, 16, 128)) return;
        // their server is called from here with the code they name: only an address a link may carry, and a plain
        // http home address only when my own server is reached at home too (then they are on this network)
        if (base.startsWith("http://") && !Romm.isLocalUrl(k.base)) { // (the link is not used up by it)
            r.say(from, "refused", new JSONObject().put("offer", offer).put("why", "theiraddress"));
            return;
        }
        final String mySid = r.sid;
        FriendOffers.Check c = k.offers.take(offer, m.optString("mac"), name, base, code, from, mySid, System.currentTimeMillis());
        if (c == FriendOffers.Check.FORGED || c == FriendOffers.Check.UNKNOWN) return;
        if (c != FriendOffers.Check.OK) { r.say(from, "refused", new JSONObject().put("offer", offer).put("why", FriendOffers.why(c))); return; }
        final FriendOffers.Offer o = k.offers.byId(offer);
        net(() -> {
            String why = null, key = "", theirName = "", dev = "", myCode = "";
            long keyId = 0;
            // 1. their key for me, picked up at their server with the code they made there
            RommApi.Reply t = RommApi.friend(base, null, "POST", "/api/auth/device/token", obj("device_code", code));
            if (t.ok()) { key = RommApi.str(t.json(), "access_token"); keyId = t.json().optLong("id"); }
            if (key.isEmpty()) why = "failed";
            // 2. who it is: the name their own RomM gives for that key, never the one written in the message
            if (why == null) {
                RommApi.Reply u = RommApi.friend(base, key, "GET", "/api/users/me", null);
                theirName = u.code == 200 ? RommApi.str(u.json(), "username") : "";
                // blocked: no. On my list already: nothing is made, so nothing of the friendship there is can be undone
                why = theirName.isEmpty() ? "failed" : k.book.whyNot(FriendLinks.handle(theirName, base), "");
                // (told apart for them: where their own list lost me, a reinstall say, I have to remove them first)
                if ("already".equals(why)) why = "onlist";
            }
            // 3. my key for them, made and approved on my own server
            if (why == null) {
                // (filed under their name as their RomM gave it: the row RomM has for them is used again)
                String label = theirName + "@" + FriendLinks.host(base);
                String[] p = pair(k.base, label, deviceWord(label));
                if (p == null) why = "failed"; else { myCode = p[0]; dev = p[1]; }
            }
            if (why != null && !key.isEmpty()) dropMine(base, key, keyId); // nothing half-kept
            final String fWhy = why, fKey = key, fName = theirName, fDev = dev, fCode = myCode;
            final long fId = keyId;
            thread().post(() -> {
                try {
                    if (fWhy == null && (k != kept || !k.book.spare(fDev))) { // (another person now; or that row is a friend's already)
                        net(() -> { dropMine(base, fKey, fId); if (k.book.spare(fDev)) dropTheirs(k.base, fDev); });
                        if (k == kept) r.say(from, "refused", new JSONObject().put("offer", offer).put("why", "failed"));
                        return;
                    }
                    if (fWhy != null) { r.say(from, "refused", new JSONObject().put("offer", offer).put("why", fWhy)); return; }
                    if (o.left) { // they gave up while this was being made: nothing is kept
                        net(() -> { dropMine(base, fKey, fId); if (k.book.spare(fDev)) dropTheirs(k.base, fDev); });
                        log("Friends: " + fName + " gave up on my link before it was done");
                        return;
                    }
                    FriendBook.Friend f = new FriendBook.Friend();
                    f.name = fName;
                    f.base = base;
                    f.key = fKey;
                    f.mine = fId;
                    f.dev = fDev;
                    f.at = System.currentTimeMillis();
                    keep(k, f);
                    o.made = f.handle();
                    r.say(from, "added", new JSONObject().put("offer", offer).put("name", k.me).put("code", fCode)
                            .put("mac", FriendOffers.mac(o.secret, FriendOffers.addedWords(k.me, fCode, from, mySid))));
                    log("Friends: " + fName + " added themselves with my link");
                    note(fName + " is your friend now", fName);
                    soon(k);
                } catch (Exception ignored) { }
            });
        });
    }

    /** A friend is on the list from now (one of the same name on the same server is replaced, its old keys deleted). */
    private static void keep(Kept k, FriendBook.Friend f) {
        final FriendBook.Friend old = k.book.put(f);
        save(k);
        if (old != null) {
            Room v = k.visits.remove(old.handle());
            if (v != null) v.close();
            final String mineBase = k.base;
            if (!old.key.equals(f.key)) net(() -> { dropMine(old.base, old.key, old.mine); if (k.book.spare(old.dev)) dropTheirs(mineBase, old.dev); });
        }
        k.lookAt.remove(f.handle());
        changed();
    }

    // ---- their rooms ------------------------------------------------------------------------------------------------

    private static Seen seen(Kept k, String handle) {
        Seen s = k.seen.get(handle);
        if (s == null) k.seen.put(handle, s = new Seen());
        return s;
    }

    /** Asks a friend's server, with my key there, where their room is. Slowly, and slower when it is slow to answer. */
    private static void look(final Kept k, final FriendBook.Friend f) {
        final String h = f.handle();
        k.looking.add(h);
        net(() -> {
            final long t0 = System.currentTimeMillis();
            final RommApi.Reply me = RommApi.friend(f.base, f.key, "GET", "/api/users/me", null);
            final long took = System.currentTimeMillis() - t0;
            thread().post(() -> {
                k.looking.remove(h);
                if (k != kept || !k.up || k.book.byHandle(h) != f) return;
                int slow = PlayingWatch.slowAfter(k.slow.containsKey(h) ? k.slow.get(h) : 0, me.code == 0 ? PlayingWatch.SLOW_MS + 1 : took);
                k.slow.put(h, slow);
                k.lookAt.put(h, System.currentTimeMillis() + (LOOK_MS << slow));
                FriendBook.Refusals ref = k.refusals.get(h);
                if (ref == null) k.refusals.put(h, ref = new FriendBook.Refusals());
                if (ref.gone(me.code, me.body, System.currentTimeMillis())) { // my key there is gone: they took me off their list
                    log("Friends: " + f.name + " removed me (their RomM refused my key " + FriendBook.Refusals.TIMES + " times)");
                    k.refusals.remove(h);
                    forgetFriend(k, h, false, false);
                    return;
                }
                if (me.code != 200) return;
                JSONObject ui = me.json().optJSONObject("ui_settings");
                JSONObject at = ui == null ? null : ui.optJSONObject(SETTING);
                String room = at == null ? "" : at.optString("room"), pw = at == null ? "" : at.optString("pw"), sid = at == null ? "" : at.optString("sid");
                if (!FriendLinks.token(room, 8, 64) || !FriendLinks.token(pw, 8, 64) || !FriendLinks.token(sid, 4, 64)) return; // not on
                visit(k, f, room, pw, sid);
            });
        });
    }

    private static void visit(final Kept k, final FriendBook.Friend f, String room, String pw, final String ownerSid) {
        final String h = f.handle();
        if (k.visits.containsKey(h)) return;
        final Room r = new Room(k, f.base, false);
        r.id = room;
        r.pass = pw;
        r.key = "f#" + word(10);
        visiting(k, f, r, ownerSid);
        r.connect();
    }

    /** r is my connection to that friend's room from now on; ownerSid: the connection that is its owner. */
    private static void visiting(final Kept k, final FriendBook.Friend f, final Room r, final String ownerSid) {
        final String h = f.handle();
        k.visits.put(h, r);
        r.ownerOf = ownerSid;
        r.events = new Room.Events() {
            boolean said;
            @Override public void connected() {
                r.join("friend-" + word(6), err -> {
                    if (err != null) { gone(); return; } // the room is no more: their app is off
                    players();
                });
            }
            @Override public void players() {
                if (!r.in) return;
                if (!r.sids.containsValue(ownerSid)) { gone(); return; } // its owner left: nobody to talk to in there
                if (said) return;
                said = true;
                try { r.say(ownerSid, "key", new JSONObject().put("key", f.key)); } catch (Exception ignored) { }
            }
            @Override public void signal(String from, JSONObject m) {
                boolean owner = from.equals(ownerSid);
                String type = m.optString("type");
                if (!FriendKinds.takes(type, false, owner, true)) return;
                if ("nokey".equals(type)) { // its owner doesn't know my key: another device of theirs, or I was removed
                    k.lookAt.put(h, System.currentTimeMillis() + 5 * 60_000L);
                    gone();
                    return;
                }
                Seen s = seen(k, h);
                if ("hello".equals(type) && !s.atTheirs) {
                    s.atTheirs = true;
                    s.round++;
                    r.say(ownerSid, "hello", myHello(k));
                    log("Friends: in " + f.name + "'s room");
                }
                if (!s.atTheirs) return; // (nothing counts before the owner greeted my key)
                fromFriend(k, h, type, m, r, from);
            }
            @Override public void lost(String why) { gone(); }
            void gone() {
                r.close();
                if (k.visits.get(h) == r) k.visits.remove(h);
                Seen s = k.seen.get(h);
                if (s != null && s.atTheirs) { s.atTheirs = false; if (!s.reach()) s.on = false; changed(); }
            }
        };
    }

    // ---- between friends --------------------------------------------------------------------------------------------

    private static JSONObject myHello(Kept k) {
        String game = "";
        StreamActivity s = Hangout.gameHere();
        if (s != null && s.gameName != null) game = s.gameName;
        return FriendBook.hello(k.book.see(), game);
    }

    /** What friends see of me changed (the setting, a game started or ended): each one I reach hears it. Any thread. */
    static void stateChanged() {
        thread().post(() -> {
            final Kept k = kept;
            if (!k.up || !k.ready) return;
            JSONObject hello = myHello(k);
            for (FriendBook.Friend f : k.book.all()) sendNow(k, f.handle(), "hello", hello);
            soon(k);
        });
    }

    /** A message from a proved friend, whichever room it came through. */
    private static void fromFriend(Kept k, String handle, String type, JSONObject m, Room r, String from) {
        if (handle == null || k.book.byHandle(handle) == null) return;
        String id = m.optString("id");
        if (!"hello".equals(type)) {
            if (id.isEmpty() || !k.ids.add(handle + "|" + id)) return; // (it may come through both rooms)
            if (k.ids.size() > 400) { Iterator<String> it = k.ids.iterator(); it.next(); it.remove(); }
        }
        Seen s = seen(k, handle);
        try {
            switch (type) {
                case "hello":
                    s.on = m.optBoolean("on");
                    s.game = cut(m.optString("game"), 120);
                    changed();
                    return;
                case "msg": {
                    JSONObject o = new JSONObject().put("id", "f-" + id).put("text", cut(m.optString("text"), 1000));
                    if (m.has("wid")) o.put("wid", cut(m.optString("wid"), 80));
                    if (m.optBoolean("ack")) o.put("ack", true);
                    if (m.has("wrote")) o.put("wrote", m.optLong("wrote"));
                    Hangout.fromFriend("msg", handle, o);
                    return;
                }
                case "got":
                    Hangout.fromFriend("got", handle, new JSONObject().put("id", "f-" + id).put("wid", cut(m.optString("wid"), 80)));
                    return;
                case "invite": {
                    String link = InviteLinks.find(cut(m.optString("link"), 2048));
                    if (link == null) return; // only a game's invite link, as Join with a link takes
                    Hangout.fromFriend(FriendKinds.FRIEND_INVITE, handle, new JSONObject().put("id", "f-" + id).put("link", link)
                            .put("rom_name", cut(m.optString("game"), 200)).put("platform", cut(m.optString("console"), 64)));
                    return;
                }
                case "removed":
                    log("Friends: " + FriendLinks.nameOf(handle) + " removed me");
                    forgetFriend(k, handle, false, false);
                    return;
                default:
            }
        } catch (Exception ignored) { }
    }

    /** Friends thread: one message to a friend, through whichever room reaches them. False: no way to them now. */
    private static boolean sendNow(Kept k, String handle, String type, JSONObject body) {
        Seen s = k.seen.get(handle);
        if (s == null) return false;
        Room v = k.visits.get(handle);
        if (s.atTheirs && v != null && v.in) { v.say(v.ownerOf, type, body); return true; }
        if (!s.atMine.isEmpty() && k.mine != null && k.mine.in) { k.mine.say(s.atMine, type, body); return true; }
        return false;
    }

    // ---- for the rest of the app (any thread) -----------------------------------------------------------------------

    /** Whether a name is an outside friend's: one on the list now (FriendBook.isFriend; never by the name's shape). */
    static boolean is(String name) { return name != null && kept.book.isFriend(name); }

    /** Whether a name belongs to an outside friend, now or before (FriendBook.claims): the hangout hears nobody under it. */
    static boolean claims(String name) { return name != null && kept.book.claims(name); }

    /** A person's name as cards and lines write it: an outside friend's (now or before) without the "@host". */
    static String shown(String name) { return claims(name) ? FriendLinks.nameOf(name) : name == null ? "" : name; }

    /** There is a way to that friend's app right now (whatever they chose to show). */
    static boolean reach(String handle) {
        Seen s = handle == null ? null : kept.seen.get(key(handle));
        return s != null && s.reach();
    }

    /** That friend is on, as far as they let friends see. */
    static boolean online(String handle) {
        Seen s = handle == null ? null : kept.seen.get(key(handle));
        return s != null && s.reach() && s.on;
    }

    /** The connection to that friend now, as a word (a new one each time they come back); "" when there is none. */
    static String round(String handle) {
        Seen s = handle == null ? null : kept.seen.get(key(handle));
        return s == null || !s.reach() ? "" : "friend:" + key(handle) + "#" + s.round;
    }

    /** The handle as the list spells it (a name typed in another case is the same friend). */
    private static String key(String handle) {
        FriendBook.Friend f = kept.book.byHandle(handle);
        return f == null ? handle : f.handle();
    }

    /** Sends one of the kinds friends carry (FriendKinds.carries) to that friend. True: handed on. */
    static boolean send(final String type, JSONObject body, String handle) {
        final Kept k = kept;
        final FriendBook.Friend f = k.book.byHandle(handle);
        if (f == null || !FriendKinds.carries(type) || !reach(f.handle())) return false;
        final JSONObject b;
        try { b = body == null ? new JSONObject() : new JSONObject(body.toString()); } catch (Exception e) { return false; }
        thread().post(() -> { if (k == kept) sendNow(k, f.handle(), FriendKinds.FRIEND_INVITE.equals(type) ? "invite" : type, b); });
        return true;
    }

    /** One row of the friends list. */
    static final class Row {
        String handle, name, host, game;
        boolean online;
        String line() { return FriendBook.line(online, game); }
    }

    /** My friends on other servers: the ones who are on first, then by name. */
    static List<Row> list() {
        final Kept k = kept;
        List<Row> out = new ArrayList<>();
        for (FriendBook.Friend f : k.book.all()) {
            Row r = new Row();
            r.handle = f.handle();
            r.name = f.name;
            r.host = FriendLinks.host(f.base);
            Seen s = k.seen.get(r.handle);
            r.online = s != null && s.reach() && s.on;
            r.game = r.online ? s.game : "";
            out.add(r);
        }
        java.util.Collections.sort(out, (a, b) -> a.online != b.online ? (a.online ? -1 : 1) : a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** Whether the list is read (a moment after the app starts, once RomM said who is signed in). */
    static boolean ready() { return kept.ready; }

    static int see() { return kept.book.see(); }

    /** What friends see of me: one of FriendBook.SEE_*. */
    static void setSee(final int see) {
        final Kept k = kept;
        k.book.setSee(see);
        thread().post(() -> { if (k == kept && k.ready) save(k); });
        stateChanged();
    }

    static List<String> blocked() { return kept.book.blocked(); }

    static void unblock(final String handle) {
        final Kept k = kept;
        k.book.unblock(handle);
        thread().post(() -> { if (k == kept && k.ready) save(k); });
    }

    /** Takes each off the other's list, now. block: and a new link from them is ignored for good. */
    static void remove(final String handle, final boolean block) {
        thread().post(() -> { Kept k = kept; if (k.ready) forgetFriend(k, handle, true, block); });
    }

    /**
     * A friend goes off the list. mine: I removed them, so they are told if their app is reachable, both keys are
     * deleted (mine on their server deletes itself; theirs on my server with my own sign-in) and my room is opened
     * again under a new password. Else they removed me: their key on my server goes, mine there is dead already.
     */
    private static void forgetFriend(final Kept k, String handle, boolean mine, boolean block) {
        final FriendBook.Friend f = block ? k.book.block(handle) : k.book.remove(handle);
        if (block && f == null) { save(k); return; }
        if (f == null) return;
        final String h = f.handle();
        if (mine) sendNow(k, h, "removed", new JSONObject());
        save(k);
        final Room v = k.visits.remove(h);
        // (a moment for "removed" to go out before the rooms close)
        thread().postDelayed(() -> {
            if (v != null) v.close();
            if (mine && k.mine != null && k == kept) { // a new room, so the password they knew opens nothing
                k.mine.close();
                k.mine = null;
                k.roomId = "";
                k.offer = null;
                k.proved.clear();
                k.checked.clear();
                roomGone(k);
                k.mineRetryAt = 0;
                soon(k);
            }
        }, 600);
        k.seen.remove(h);
        k.lookAt.remove(h);
        final String mineBase = k.base;
        net(() -> {
            if (mine) dropMine(f.base, f.key, f.mine);
            boolean gone = dropTheirs(mineBase, f.dev);
            if (!gone) log("Friends: RomM kept " + f.name + "'s old key on my account (it opens nothing here any more: it is no friend's)");
        });
        changed();
    }

    /**
     * A server is being removed from this device (before what is kept under its id goes, Prefs.forgetServer): every
     * friend kept for it, whoever of this device's people they belong to, is told if their app is reachable now, and
     * my keys on their servers are deleted where those answer. Their keys on my account stay in RomM's own list of
     * devices (this device's sign-in there ends in the same moment, so it can't delete them any more): they open a
     * profile only, and no app takes them for a friend once the list here is gone. Main thread.
     */
    static void leaving(Context c, final String serverId) {
        if (c == null || serverId == null) return;
        final List<FriendBook.Friend> all = new ArrayList<>();
        for (Map.Entry<String, ?> e : Prefs.file(c, Prefs.FRIENDS).getAll().entrySet()) {
            if (e.getKey().startsWith(serverId + "|") && e.getValue() instanceof String) all.addAll(FriendBook.from((String) e.getValue()).all());
        }
        if (all.isEmpty()) return;
        final Kept k = kept;
        thread().post(() -> {
            if (k == kept && k.ready && serverId.equals(k.serverId)) {
                for (FriendBook.Friend f : k.book.all()) sendNow(k, f.handle(), "removed", new JSONObject());
            }
            net(() -> { for (FriendBook.Friend f : all) dropMine(f.base, f.key, f.mine); });
        });
    }

    /** The name a person's friends are kept under on this device. */
    static String keptUnder(String serverId, String name) { return serverId + "|" + name.toLowerCase(java.util.Locale.ROOT); }

    /**
     * One person is taken off this device (removed under Who's playing, or signed out): the same as leaving() for
     * their friends only, and their list here goes. Their keys stayed on the device and went on opening their
     * friends' servers otherwise, for whoever used the device next (review 2026-12-26, 13). Before the person
     * changes (the room that tells the friends is still theirs). Main thread.
     */
    static void leaving(Context c, final String serverId, String name) {
        if (c == null || serverId == null || name == null || name.isEmpty()) return;
        final String who = keptUnder(serverId, name);
        final List<FriendBook.Friend> all = FriendBook.from(Prefs.file(c, Prefs.FRIENDS).getString(who, "")).all();
        Prefs.file(c, Prefs.FRIENDS).edit().remove(who).apply();
        if (all.isEmpty()) return;
        final Kept k = kept;
        DebugLog.add(c, DebugLog.EVENT, "Friends: a person left this device; their " + all.size() + " friend key(s) are given back");
        thread().post(() -> {
            if (k == kept && who.equals(k.who)) {
                if (k.ready) for (FriendBook.Friend f : k.book.all()) sendNow(k, f.handle(), "removed", new JSONObject());
                k.book = new FriendBook(); // (nothing of it is written back in the moment before the room closes)
            }
            net(() -> { for (FriendBook.Friend f : all) dropMine(f.base, f.key, f.mine); });
        });
    }

    // ---- adding ---------------------------------------------------------------------------------------------------

    /** What the Add friend screen hears (main thread). */
    interface Offered {
        /** link: the link to send, good until expires; or null and why: "signin" (needs the website sign-in), "wait". */
        void offered(String link, long expires, String why);
    }

    /** The link someone can add themselves with, once my room is open: the one made last while it has a minute left
     *  and nobody used it, else (or with fresh: "Send a new link") a new one. Any thread. */
    static void offer(final boolean fresh, final Offered to) {
        thread().post(() -> {
            final Kept k = kept;
            if (!k.up || !k.ready) { MAIN.post(() -> to.offered(null, 0, "wait")); return; }
            if (!FriendLinks.allowed(k.pub)) { MAIN.post(() -> to.offered(null, 0, "address")); return; } // (plain http, not a home address)
            if (!webSignedIn()) { MAIN.post(() -> to.offered(null, 0, "signin")); return; }
            long now = System.currentTimeMillis();
            FriendOffers.Offer last = k.offer;
            if (last != null && (fresh || last.used || last.expires() - now < 60_000L)) { k.offers.drop(last.id); last = null; }
            final FriendOffers.Offer o = last != null ? last : k.offers.make(word(32), now);
            k.offer = o;
            k.mineRetryAt = 0;
            k.cantOpen = false;
            soon(k);
            final long until = System.currentTimeMillis() + 20_000;
            final Runnable[] wait = new Runnable[1];
            wait[0] = () -> {
                if (k != kept) return;
                Room r = k.mine;
                if (r != null && r.in) {
                    final String link = FriendLinks.make(k.pub, k.me, r.id, r.pass, o.secret, o.expires());
                    MAIN.post(() -> to.offered(link, o.expires(), link == null ? "wait" : null));
                    return;
                }
                if (k.cantOpen || System.currentTimeMillis() > until) {
                    k.offers.drop(o.id);
                    if (k.offer == o) k.offer = null;
                    final String why = k.noGame ? "nogame" : k.cantOpen ? "signin" : "wait";
                    MAIN.post(() -> to.offered(null, 0, why));
                    return;
                }
                thread().postDelayed(wait[0], 400);
            };
            thread().postDelayed(wait[0], 400);
        });
    }

    /** The words that go with a shared link: what it is, and what to do with it where no app opens it. */
    static String shareText(String name, String link) {
        return "Add me as a friend on Yosemite Arcade: " + link + "\n" + STEPS;
    }

    /** Where a link goes when tapping it opens nothing: the buttons by the names they have on screen. */
    static final String STEPS = "If the link doesn't open the app, copy this message. In the TV app: open Play together --> Add friend --> Got a link (the phone app has the same buttons).";

    /** How many friends on other servers there are. */
    static int count() { return kept.book.all().size(); }

    /** What the screen that opened a link hears (main thread), each time the step changes. */
    interface Adding { void step(FriendAdd add); }

    /** Adds me with someone's link. The steps come to hears; it ends at DONE or FAILED. Any thread. */
    static void accept(final FriendLinks.Link link, final Adding hears) { accept(link, hears, 0); }

    private static void accept(final FriendLinks.Link link, final Adding hears, final int tries) {
        thread().post(() -> {
            final Kept k = kept;
            if ((!k.up || !k.ready) && tries < 20) { // the app only just started: RomM is still being asked who is signed in
                thread().postDelayed(() -> accept(link, hears, tries + 1), 750);
                return;
            }
            final FriendAdd add = new FriendAdd(link, word(16));
            if (k.adding != null) stopAdding(k, "failed");
            k.adding = add;
            k.addHears = hears;
            k.addDev = "";
            k.addAsked.clear();
            k.addSentAt = 0;
            if (!k.up || !k.ready) { add.fail("signin"); tellAdd(k); k.adding = null; return; }
            // RomM lets only a sign-in made with the password make the key a friend needs (a device signed in with a
            // code gets 403 on the pairing, measured 2026-12-26): say so before anything is asked of the other side
            if (!webSignedIn()) { add.fail("password"); tellAdd(k); k.adding = null; return; }
            if (!FriendLinks.allowed(k.pub)) { add.fail("address"); tellAdd(k); k.adding = null; return; } // (plain http, not a home address)
            if (k.offers.byId(add.offer) != null) { add.fail("own"); tellAdd(k); k.adding = null; return; }
            // someone on my own server: they are one of its people already (on the list whenever they are on), and a
            // friend made of them would be marked "Other server" (seen 2026-12-26)
            if (Auth.ours(link.base)) { add.fail("same"); tellAdd(k); k.adding = null; return; }
            // on my list already: nothing is made, so nothing of the friendship there is can be undone by this
            if (k.book.byHandle(FriendLinks.handle(link.name, link.base)) != null) { add.fail("already"); tellAdd(k); k.adding = null; return; }
            tellAdd(k);
            addStep(k, System.currentTimeMillis());
            thread().postDelayed(new Runnable() {
                @Override public void run() {
                    if (k != kept || k.adding != add || add.over()) return;
                    addStep(k, System.currentTimeMillis());
                    thread().postDelayed(this, ADD_TRY_MS);
                }
            }, ADD_TRY_MS);
        });
    }

    /** The screen that waited was closed: nothing more is tried, and a half-made key goes. */
    static void cancelAccept() {
        thread().post(() -> { Kept k = kept; if (k.adding != null) stopAdding(k, "failed"); });
    }

    private static void tellAdd(final Kept k) {
        final FriendAdd a = k.adding;
        final Adding h = k.addHears;
        if (a != null && h != null) MAIN.post(() -> h.step(a));
    }

    private static void stopAdding(Kept k, String why) {
        FriendAdd a = k.adding;
        if (a == null) return;
        boolean half = !a.over() || a.step() == FriendAdd.Step.FAILED;
        // my add went out and its maker may have kept me (or will, any moment): told that I gave up, so they undo it
        boolean sent = a.step() == FriendAdd.Step.SENT || a.step() == FriendAdd.Step.COLLECTING;
        a.fail(why);
        tellAdd(k);
        final Room room = k.addRoom;
        k.addRoom = null;
        if (room != null) {
            String owner = a.owner();
            if (sent && room.in && !room.closed && !owner.isEmpty() && room.sids.containsValue(owner)) {
                try {
                    room.say(owner, "left", new JSONObject().put("offer", a.offer)
                            .put("mac", FriendOffers.mac(a.link.secret, FriendOffers.leftWords(a.offer, room.sid, owner))));
                } catch (Exception ignored) { }
                thread().postDelayed(room::close, 1500); // (a moment for it to go out)
            } else room.close();
        }
        if (half) dropUnused(k, k.addDev); // the key I made for them, never used
        k.addDev = "";
        k.adding = null;
        k.addHears = null;
    }

    /** A key made for an add that didn't finish goes, with its row in RomM. Never one a friend on the list is known by. */
    private static void dropUnused(final Kept k, final String dev) {
        if (!k.book.spare(dev)) return;
        final String mineBase = k.base;
        net(() -> dropTheirs(mineBase, dev));
    }

    /** Where adding stands, looked at every few seconds: (re)join their room, ask who made the link, give up when it ran out. */
    private static void addStep(final Kept k, long now) {
        final FriendAdd add = k.adding;
        if (add == null || add.over()) return;
        if (add.ranOut(now)) { stopAdding(k, "expired"); return; }
        if (add.step() == FriendAdd.Step.SENT && now - k.addSentAt > ADD_ANSWER_MS) { stopAdding(k, "slow"); return; }
        if (k.addRoom != null) { askAll(k, add, k.addRoom); return; }
        final Room r = new Room(k, add.link.base, false);
        r.id = add.link.room;
        r.pass = add.link.pass;
        r.key = "f#" + word(10);
        k.addRoom = r;
        r.events = new Room.Events() {
            @Override public void connected() {
                r.join("friend-" + word(6), err -> {
                    // no such room: their app is off (or they made a newer link). It waits, and tries again.
                    if (err != null) { drop(); return; }
                    askAll(k, add, r);
                });
            }
            @Override public void players() { if (r.in) askAll(k, add, r); }
            @Override public void signal(String from, JSONObject m) { addHeard(k, add, r, from, m); }
            @Override public void lost(String why) { drop(); }
            void drop() {
                r.close();
                if (k.addRoom == r) k.addRoom = null;
                k.addAsked.clear();
                if (k.adding == add && (add.step() == FriendAdd.Step.ASKED)) { add.alone(); tellAdd(k); }
            }
        };
        r.connect();
    }

    /** "Did you make this link?" to every connection there that wasn't asked yet: only the maker can answer. */
    private static void askAll(Kept k, FriendAdd add, Room r) {
        if (add.step() != FriendAdd.Step.WAITING && add.step() != FriendAdd.Step.ASKED) return;
        boolean any = false;
        k.addAsked.retainAll(r.sids.values());
        for (String sid : r.sids.values()) {
            if (sid.equals(r.sid)) continue;
            any = true;
            if (!k.addAsked.add(sid)) continue;
            try { r.say(sid, "ask", new JSONObject().put("offer", add.offer).put("n", add.nonce)); } catch (Exception ignored) { }
        }
        FriendAdd.Step was = add.step();
        if (any) add.asked(); else add.alone();
        if (was != add.step()) tellAdd(k);
    }

    private static void addHeard(final Kept k, final FriendAdd add, final Room r, final String from, JSONObject m) {
        if (k.adding != add || add.over()) return;
        String type = m.optString("type");
        if (!add.offer.equals(m.optString("offer"))) return;
        if ("owner".equals(type)) {
            if (!add.ownerSays(from, r.sid, m.optString("proof"), m.optString("why"), m.optString("proof"))) {
                if (add.over()) stopAdding(k, add.why());
                return;
            }
            tellAdd(k);
            final String theirs = add.link.name + "@" + add.link.host();
            final String mySid = r.sid;
            net(() -> {
                // filed under a name of its own: the link's name is only what its sender wrote, and a row shared with
                // the friend of that name would let the sender be taken for them (review 2026-12-26)
                final String[] p = pair(k.base, theirs, word(16));
                thread().post(() -> {
                    if (k.adding != add || add.over()) { if (p != null) dropUnused(k, p[1]); return; }
                    if (p == null) { stopAdding(k, "pair"); return; }
                    k.addDev = p[1];
                    try {
                        r.say(from, "add", new JSONObject().put("offer", add.offer).put("name", k.me).put("base", k.pub).put("code", p[0])
                                .put("mac", FriendOffers.mac(add.link.secret, FriendOffers.addWords(k.me, k.pub, p[0], mySid, from))));
                    } catch (Exception ignored) { }
                    k.addSentAt = System.currentTimeMillis();
                    add.sent();
                    tellAdd(k);
                });
            });
        } else if ("added".equals(type)) {
            final String code = m.optString("code");
            if (!add.added(from, r.sid, m.optString("name"), code, m.optString("mac"))) return;
            tellAdd(k);
            final String base = add.link.base;
            net(() -> {
                RommApi.Reply t = RommApi.friend(base, null, "POST", "/api/auth/device/token", obj("device_code", code));
                final String key = t.ok() ? RommApi.str(t.json(), "access_token") : "";
                final long keyId = t.ok() ? t.json().optLong("id") : 0;
                RommApi.Reply u = key.isEmpty() ? null : RommApi.friend(base, key, "GET", "/api/users/me", null);
                final String name = u != null && u.code == 200 ? RommApi.str(u.json(), "username") : "";
                thread().post(() -> {
                    // who it really is, is known only now (the link's name was its sender's word): blocked, or on the
                    // list already, ends it here, and my key on their server goes
                    String real = name.isEmpty() ? null : FriendLinks.handle(name, base);
                    String stop = k.adding != add || add.over() ? "" : name.isEmpty() ? "reach" : k.book.whyNot(real, k.addDev);
                    if (stop != null) {
                        if (!key.isEmpty()) net(() -> dropMine(base, key, keyId));
                        if (!stop.isEmpty()) { add.known(name); stopAdding(k, stop); }
                        return;
                    }
                    FriendBook.Friend f = new FriendBook.Friend();
                    f.name = name;
                    f.base = base;
                    f.key = key;
                    f.mine = keyId;
                    f.dev = k.addDev;
                    f.at = System.currentTimeMillis();
                    k.addDev = "";
                    add.done(name);
                    keep(k, f);
                    log("Friends: added " + name + " with their link");
                    tellAdd(k);
                    // I am in their room already and its owner proved itself with the link: this connection stays, as
                    // the visit any later look at their server would make
                    k.addRoom = null;
                    k.adding = null;
                    k.addHears = null;
                    if (r.in && !r.closed && r.sids.containsValue(add.owner())) { visiting(k, f, r, add.owner()); r.events.players(); }
                    else { r.close(); soon(k); }
                });
            });
        } else if ("refused".equals(type)) {
            if (add.refused(from, m.optString("why"))) stopAdding(k, add.why());
        }
    }

    // ---- RomM calls behind it (worker threads) ----------------------------------------------------------------------

    /**
     * A profile-only key on my own account for one friend: a pairing made and approved here with me.read alone,
     * never more. {the code the friend collects it with, the RomM device it is filed under}, or null.
     */
    private static String[] pair(String base, String label, String deviceWord) {
        try {
            // RomM files a pairing under this name and uses the row it has for it (measured 2026-12-26). The link's
            // maker, who knows the other's real name before it pairs, gives one per friend so the account's device
            // list doesn't fill up; the one who opened the link gives a new one each time
            JSONObject init = new JSONObject().put("client_device_identifier", "arcade-friend-" + deviceWord)
                    .put("name", "Yosemite Arcade friend: " + cut(label, 80)).put("client", "yosemite-arcade-friend").put("platform", "friend")
                    .put("client_version", BuildInfo.VERSION).put("requested_scopes", new JSONArray().put("me.read"));
            RommApi.Reply i = RommApi.call("POST", base + "/api/auth/device/init", init.toString());
            String user = RommApi.str(i.json(), "user_code"), code = RommApi.str(i.json(), "device_code");
            if (!i.ok() || user.isEmpty() || code.isEmpty()) { log("Friends: my server made no pairing (" + i.code + ")"); return null; }
            JSONObject pending = RommApi.json(base + "/api/auth/device/pending/" + user);
            JSONArray allowed = pending == null ? null : pending.optJSONArray("allowed_scopes");
            boolean ok = false;
            for (int n = 0; allowed != null && n < allowed.length(); n++) ok |= "me.read".equals(allowed.optString(n));
            if (!ok) { log("Friends: my sign-in can't give a friend the profile-only key"); return null; }
            RommApi.Reply a = RommApi.call("POST", base + "/api/auth/device/approve",
                    new JSONObject().put("user_code", user).put("approved_scopes", new JSONArray().put("me.read")).toString());
            String dev = RommApi.str(a.json(), "device_id");
            if (!a.ok() || dev.isEmpty()) { log("Friends: my server didn't approve the pairing (" + a.code + ")"); return null; }
            return new String[]{code, dev};
        } catch (Exception e) {
            return null;
        }
    }

    /** A friend's own word for RomM's device list: the same for the same friend ("name@host"), saying nothing of them. */
    private static String deviceWord(String label) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(label.toLowerCase(java.util.Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return word(16);
        }
    }

    /** Deletes my key on a friend's server, with that key itself (RomM lets a key delete itself). */
    private static void dropMine(String base, String key, long id) {
        if (key == null || key.isEmpty()) return;
        if (id <= 0) {
            JSONArray a = RommApi.friend(base, key, "GET", "/api/client-tokens", null).array();
            JSONObject t = a == null ? null : a.optJSONObject(0);
            id = t == null ? 0 : t.optLong("id");
        }
        if (id > 0) RommApi.friend(base, key, "DELETE", "/api/client-tokens/" + id, null);
    }

    /** Deletes a friend's key on my own server, with my own sign-in: every key filed under that device, then the
     *  device's row. False when RomM refused one (a sign-in without me.write): the key then stays there, and opens
     *  nothing in the app, which takes only keys of the friends on its list. */
    private static boolean dropTheirs(String base, String dev) {
        if (dev == null || dev.isEmpty() || base == null || base.isEmpty()) return true;
        boolean ok = true;
        JSONArray a = RommApi.array(base + "/api/client-tokens");
        if (a == null) return false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject t = a.optJSONObject(i);
            if (t == null || !dev.equals(RommApi.str(t, "device_id"))) continue;
            ok &= RommApi.call("DELETE", base + "/api/client-tokens/" + t.optLong("id"), null).ok();
        }
        RommApi.call("DELETE", base + "/api/devices/" + dev, null); // (best effort: RomM lets only some sign-ins)
        return ok;
    }

    // ---- kept on the device, per server and person ------------------------------------------------------------------

    private static FriendBook load(Context c, String serverId, String name) {
        return FriendBook.from(Prefs.file(c, Prefs.FRIENDS).getString(keptUnder(serverId, name), ""));
    }

    private static void save(Kept k) {
        Context c = app;
        if (c == null || k.who.isEmpty()) return;
        Prefs.file(c, Prefs.FRIENDS).edit().putString(k.who, k.book.json()).apply();
    }

    // ---- small things -----------------------------------------------------------------------------------------------

    private static void net(Runnable r) { Work.NET.execute(r); }

    private static void changed() { Hangout.friendsChanged(); }

    private static void note(final String text, final String name) {
        MAIN.post(() -> {
            Activity a = PlayingWatch.front();
            if (Ui.alive(a)) Toasts.person(a, text, name, Look.face(name));
        });
    }

    private static String obj(String key, String value) {
        try { return new JSONObject().put(key, value).toString(); } catch (Exception e) { return "{}"; }
    }

    private static String cut(String s, int max) { return s == null ? "" : s.length() > max ? s.substring(0, max) : s; }

    private static String clip(String s) { return cut(s.replaceAll("[^A-Za-z0-9 _.-]", "?"), 60); }

    private static String word(int n) {
        String abc = "abcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(abc.charAt(RANDOM.nextInt(abc.length())));
        return sb.toString();
    }

    private static void log(String s) {
        Context c = app;
        if (c != null) DebugLog.add(c, DebugLog.EVENT, s);
    }

    // ---- one connection to a netplay room ---------------------------------------------------------------------------

    /**
     * A connection to RomM's netplay socket on one server and, once joined or opened, a place in one room there.
     * Everything of it happens on the friends thread. signedIn: with this device's own sign-in (my own server, to open
     * my room); else with nothing (a friend's server: a room is joined by its password alone).
     */
    private static final class Room {
        abstract static class Events {
            abstract void connected();
            abstract void players();
            abstract void signal(String fromSid, JSONObject m);
            abstract void lost(String why);
        }

        interface Ack { void got(JSONArray args); }
        interface Joined { void done(String err); }

        final Kept k;
        final String base;
        final boolean signedIn;
        Events events;
        String id = "", pass = "", key = "";
        /** My own connection's name at RomM (the sender it stamps on what I send). */
        String sid = "";
        /** In a friend's room: its owner's connection, set by whoever opened the visit (sendNow). */
        String ownerOf = "";
        boolean in, closed;
        /** Everyone RomM lists in the room: player key -> connection. */
        Map<String, String> sids = new HashMap<>();
        private SelkiesSocket sock;
        private int seq;
        private final Map<Integer, Ack> acks = new HashMap<>();

        Room(Kept k, String base, boolean signedIn) {
            this.k = k;
            this.base = base;
            this.signedIn = signedIn;
        }

        void connect() {
            WsRoute route = WsRoute.of(base, null);
            if (route == null) { thread().post(() -> { if (!closed) events.lost("bad address"); }); return; }
            final SelkiesSocket[] mine = new SelkiesSocket[1];
            SelkiesSocket s = new SelkiesSocket(new SelkiesSocket.Listener() {
                @Override public void onOpen(String protocol) { }
                @Override public void onText(final String t) { thread().post(() -> { if (sock == mine[0] && !closed) text(t); }); }
                @Override public void onBinary(byte[] data, int len) { }
                @Override public void onClosed(final String why) { thread().post(() -> { if (sock == mine[0] && !closed) events.lost(why); }); }
            });
            mine[0] = s;
            sock = s;
            s.silenceTimeoutMs = 90_000; // RomM pings every 25 s
            s.maxMessage = 256_000;
            if (signedIn) s.extraHeaders = Auth.headers(base);
            s.connect(route, "/netplay/socket.io/?EIO=4&transport=websocket", new String[0]);
        }

        void close() {
            closed = true;
            in = false;
            SelkiesSocket s = sock;
            sock = null;
            if (s != null) s.close();
        }

        private void text(String t) {
            SelkiesSocket s = sock;
            if (s == null) return;
            if (t.equals("2")) { s.sendText("3"); return; }
            if (t.length() > MAX_MESSAGE) return;
            if (t.startsWith("0")) { s.sendText("40"); return; }
            if (t.startsWith("44")) { events.lost("refused"); return; }
            try {
                if (t.startsWith("40")) { // connected: RomM says which connection this is
                    if (t.length() > 2) sid = new JSONObject(t.substring(2)).optString("sid");
                    events.connected();
                    return;
                }
                if (t.startsWith("43")) {
                    int i = 2;
                    while (i < t.length() && Character.isDigit(t.charAt(i))) i++;
                    Ack a = acks.remove(Integer.parseInt(t.substring(2, i)));
                    if (a != null) a.got(new JSONArray(t.substring(i)));
                    return;
                }
                if (!t.startsWith("42")) return;
                JSONArray a = new JSONArray(t.substring(2));
                String ev = a.optString(0);
                if ("users-updated".equals(ev)) { players(a.optJSONObject(1)); events.players(); }
                else if ("webrtc-signal".equals(ev)) {
                    JSONObject d = a.optJSONObject(1);
                    String from = d == null ? "" : d.optString("sender");
                    JSONObject m = d == null ? null : d.optJSONObject("offer");
                    // only what RomM lists as a connection of this room, and only a message of ours (never the room's
                    // data-message: nothing between friends is ever sent to everyone)
                    if (m == null || from.isEmpty() || m.optInt(FriendKinds.MARK) != 1 || !sids.containsValue(from)) return;
                    events.signal(from, m);
                }
            } catch (Exception e) {
                log("Friends: dropped a message it couldn't read (" + e.getClass().getSimpleName() + ")");
            }
        }

        private void players(JSONObject p) {
            Map<String, String> now = new HashMap<>();
            for (Iterator<String> it = p == null ? new ArrayList<String>().iterator() : p.keys(); it.hasNext(); ) {
                String pk = it.next();
                JSONObject o = p.optJSONObject(pk);
                String s = o == null ? "" : RommApi.str(o, "socketId");
                if (!s.isEmpty()) now.put(pk, s);
            }
            sids = now;
            String me = now.get(key);
            if (me != null) sid = me;
        }

        void emit(String event, JSONObject data, Ack ack) {
            SelkiesSocket s = sock;
            if (s == null) return;
            int n = ++seq;
            acks.put(n, ack);
            s.sendText("42" + n + new JSONArray().put(event).put(data));
        }

        void join(String name, final Joined done) {
            try {
                JSONObject extra = new JSONObject().put("sessionid", id).put("userid", key).put("player_name", name);
                emit("join-room", new JSONObject().put("extra", extra).put("password", pass), args -> {
                    Object err = args.opt(0);
                    if (err instanceof String) { done.done((String) err); return; }
                    in = true;
                    players(args.optJSONObject(1));
                    done.done(null);
                });
            } catch (Exception e) { done.done("couldn't ask"); }
        }

        /** One message to one connection, privately. */
        void say(String toSid, String type, JSONObject body) {
            SelkiesSocket s = sock;
            if (s == null || toSid == null || toSid.isEmpty()) return;
            try {
                JSONObject m = body == null ? new JSONObject() : new JSONObject(body.toString());
                m.put(FriendKinds.MARK, 1).put("type", type);
                if (!m.has("id")) m.put("id", word(12));
                s.sendText("42" + new JSONArray().put("webrtc-signal").put(new JSONObject().put("target", toSid).put("offer", m)));
            } catch (Exception ignored) { }
        }
    }
}
