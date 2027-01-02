package com.yosemite.arcade;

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
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The hangout: one room on RomM that every Yosemite Arcade of this server sits in while it is open, so TVs can talk to
 * each other: messages, invites, "can I join?", parties. RomM has no messages between users (only an administrator
 * may notify others), but it does have netplay rooms (its in-browser emulators' multiplayer): a Socket.IO room
 * that passes any message to everyone else in it. Yosemite Arcade borrows one of those, unchanged and from the outside:
 *   - the room is listed for the server's first game (GET /api/netplay/list?game_id=...) and named
 *     "Yosemite Arcade hangout · <password>": TVs signed in with a code can't open rooms (RomM wants its website
 *     sign-in for that) but anyone with the password can join, so the password travels in the name;
 *   - the first TV that finds no hangout opens one; the oldest one wins when two were opened at once;
 *   - a message for named people goes only to their connections: RomM relays a "webrtc-signal" to one socket of
 *     the room and to nobody else (its netplay uses it to set up WebRTC), and our message rides in it. Only a
 *     newcomer's first "here" goes to everyone (a "data-message"); the others answer it privately, and beacons,
 *     open parties, game-over and party-closed go to each connection privately (sendEach). Kinds lists them all.
 * A message counts under the name RomM lists for the connection it came from, never one written in it. That name
 * is still what the sending TV chose when it joined (RomM lets each connection pick its player name): a party
 * trusts one connection per person once it knows it (Party.at, hostKey). Real proof waits on RomM (romm#5850).
 */
final class Hangout {

    private Hangout() { }

    /** A message for us (main thread). false: not handled here, so it waits for the next of our screens. */
    interface Listener { boolean message(String type, String from, JSONObject m); }

    // every TV finds the hangout by this name (older versions used "Arcade TV hangout · ": nobody runs those now)
    static final String NAME = "Yosemite Arcade hangout · ";
    private static final int MAX = 200;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Handler work;      // everything below the line lives on this thread
    private static Context app;

    // main thread (written there; hostsNow reads it from any thread)
    private static final Set<Object> holders = new java.util.concurrent.CopyOnWriteArraySet<>();
    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final List<Runnable> watchers = new CopyOnWriteArrayList<>();
    private static final List<Object[]> waiting = new ArrayList<>(); // {type, from, message, at} nobody took yet
    private static volatile boolean wanted;

    // ------------------------------------------------------------------------------------------------
    private static String base, lastBase;
    private static SelkiesSocket sock;
    private static volatile String room, me = "";
    private static String key = "";
    private static int gameId, retries, seq;
    private static boolean unlisted; // RomM's list of the room does not have this TV: it joins again
    private static boolean tried; // opening a room was refused (code sign-in): only join from now on
    private static String roomPw = ""; // the password of the room this device is in (to join that one again)
    // RomM answered "Room is full" and there is no other to be in (RomM 5.6 lets 16 players into a room): screens say so
    private static volatile boolean full;
    // the same, but kept across a retry until a room is reached: screens offer the website sign-in while it's set
    private static volatile boolean refused;
    private static final Map<Integer, Ack> acks = new HashMap<>();
    private static volatile List<String> people = new ArrayList<>(); // names of everyone else in the room
    private static final Set<String> seen = new LinkedHashSet<>();
    private static final SecureRandom RANDOM = new SecureRandom();

    private interface Ack { void got(JSONArray args); }

    private static synchronized Handler thread() {
        if (work == null) {
            HandlerThread t = new HandlerThread("arcade-hangout");
            t.start();
            work = new Handler(t.getLooper());
        }
        return work;
    }

    // ---- who keeps it open ----------------------------------------------------------------------

    /** A screen (or a game) that wants the hangout while it is up. base: the server's address that answered. */
    static void hold(Context c, Object who, String b) {
        app = c.getApplicationContext();
        LocalMedia.warmCamera(app); // (asked in the background before a party or a game's menu draws with it)
        MAIN.removeCallbacks(closeLater);
        holders.add(who);
        wanted = true;
        if (who instanceof StreamActivity) { MAIN.post(Hangout::tellMine); Friends.stateChanged(); } // (a game screen: my other devices hear of its game, friends what my setting shows)
        if (b == null) return;
        thread().post(() -> start(b));
    }

    /**
     * A screen of ours that is not a TvActivity (the website and in-browser games, a phone's controller screen) keeps
     * the hangout while it is in front, as every other screen does (PlayingWatch): its person is on Yosemite Arcade, and
     * others must see that and reach them. Leaving it for a minute used to drop them from everyone's "on now" after 8 s.
     * onResume: holdWhileUp(this, store); onPause: release(this).
     */
    static void holdWhileUp(Context c, Store store) {
        Store.Server s = store == null ? null : store.active();
        hold(c, c, s == null ? null : Library.known(s));
    }

    static void release(Object who) {
        if (holders.remove(who) && who instanceof StreamActivity) { tellMine(); Friends.stateChanged(); } // (its game is no longer run here)
        if (!holders.isEmpty()) return;
        MAIN.removeCallbacks(closeLater);
        MAIN.postDelayed(closeLater, 8000); // moving between our screens and games keeps it
    }

    private static final Runnable closeLater = () -> {
        if (!holders.isEmpty()) return;
        wanted = false;
        thread().post(Hangout::stop);
        Friends.down(); // (friends on other servers see me go too)
    };

    static void listen(Listener l) { if (!listeners.contains(l)) listeners.add(0, l); }
    static void unlisten(Listener l) { listeners.remove(l); }

    /** Runs (main thread) when someone comes into the hangout or leaves it. */
    static void watch(Runnable r) { if (!watchers.contains(r)) watchers.add(r); }
    static void unwatch(Runnable r) { watchers.remove(r); }

    /** In the hangout right now. */
    static boolean on() { return room != null; }

    /** No hangout to join and this TV can't open one (signed in with a code only): it needs RomM's website sign-in. */
    static boolean needsWebSignIn() { return room == null && refused; }

    /** The server's hangout has no place left for this device (RomM's limit on a room): it asks again every minute. */
    static boolean full() { return room == null && full; }

    static final String FULL_TITLE = "Messages and parties are full right now";
    static final String FULL_WHY = "Your server has as many devices on Yosemite Arcade as RomM allows at once. This one gets in as soon as another closes the app.";
    static final String FULL_SHORT = "Too many devices are on Yosemite Arcade right now";

    private static void setFull(boolean now) {
        if (full == now) return;
        full = now;
        if (now) log("Hangout: the room is full; asking again every minute");
        MAIN.post(() -> { for (Runnable r : watchers) r.run(); });
    }

    /** After a website sign-in: connect again with it and try to open the hangout. */
    static void retry() {
        thread().post(() -> {
            if (room != null || !tried || base == null) return;
            String b = base;
            stop();
            start(b);
        });
    }

    /**
     * Who this TV is on the server may have changed (signed out, signed in, maybe as someone else): the hangout
     * carries a name from the moment it connected, so leave it and come back as the person signed in now. The same
     * person still in the hangout stays.
     * signedOut: nobody is signed in any more: leave at once (the sign-in that follows calls this again).
     */
    static void whoChanged(final boolean signedOut) {
        thread().post(() -> {
            final String b = base;
            if (b == null) return;
            if (!signedOut && room != null) { // (asked fresh: what the app remembers may still be the last person)
                JSONObject u = Library.json(b + "/api/users/me");
                if (u != null && RommApi.str(u, "username").equalsIgnoreCase(me)) {
                    Context c = app; // (the same person after all: their friends on other servers are looked for again)
                    if (c != null && wanted) Friends.up(c, b);
                    return;
                }
            }
            Presence.forgetMe(); // (else the room is come back to under the name kept of the last person)
            stop();
            me = "";
            refused = false; // (whether RomM lets a room be opened goes by the sign-in: asked again for this one)
            MAIN.post(Hangout::forgetWaiting); // messages kept for the last person are theirs
            MAIN.post(() -> Notify.clearAll(app)); // (so are a phone's notifications)
            if (signedOut) { base = b; tried = false; later(60_000); } // (a sign-in comes back here sooner)
            else start(b);
        });
    }

    /** This TV switched to another of its servers. b: that server's address when it is known already; else the
     *  hangout is left now and the next screen brings the address (hold). */
    static void server(final String b) {
        MAIN.post(Hangout::forgetWaiting);
        MAIN.post(() -> Notify.clearAll(app)); // (a phone's notifications were that server's)
        thread().post(() -> { if (b != null) start(b); else stop(); });
    }

    /** The other people with Yosemite Arcade open on this server (each name once), not those who chose to be hidden. */
    static List<String> names() {
        List<String> out = new ArrayList<>();
        String m = me;
        for (String n : people) {
            boolean dup = n.equalsIgnoreCase(m) || hidden(n);
            for (String o : out) dup |= o.equalsIgnoreCase(n);
            if (!dup) out.add(n);
        }
        return out;
    }

    static boolean online(String name) {
        if (name == null) return false;
        if (Friends.is(name)) return Friends.online(name); // a friend on another server ("name@host")
        for (String n : people) if (n.equalsIgnoreCase(name)) return true;
        return false;
    }

    static String me() { return me; }

    // ---- Visibility: a TV set to hidden says so in its "here" beacon; the others leave that person out of their
    // lists ("On Yosemite Arcade now", who is playing, the corner cards). Remembered across restarts, so a missed beacon
    // doesn't bring them back.
    static boolean hidden(String name) { return hidden(kept, name); }

    private static boolean hidden(Kept kp, String name) {
        Set<String> h = kp.hiddenNames;
        if (h == null) {
            Context c = app;
            if (c == null) return false;
            kp.hiddenNames = h = new Store(c).hiddenPeople();
        }
        return name != null && h.contains(name.toLowerCase(java.util.Locale.ROOT));
    }

    /** kp: what was kept when this word was read (incoming). */
    private static void heardHidden(Kept kp, String name, boolean isHidden) {
        if (name == null || name.isEmpty()) return;
        hidden(kp, name); // (loads the list)
        Set<String> h = kp.hiddenNames;
        if (h == null) return;
        String k = name.toLowerCase(java.util.Locale.ROOT);
        if (isHidden == h.contains(k)) return;
        Set<String> next = new java.util.HashSet<>(h);
        if (isHidden) next.add(k); else next.remove(k);
        kp.hiddenNames = next;
        // (forgotten meanwhile: the list was the last server's or person's, and the file now is the next one's)
        if (kp != kept) return;
        Context c = app;
        if (c != null) new Store(c).setHiddenPeople(next);
        MAIN.post(() -> { for (Runnable r : watchers) r.run(); });
    }

    // ---- App version: "here" carries it ("v"), so a sender can tell when someone's Yosemite Arcade is too old for a
    // message (private delivery came with 0.24.0; older TVs say "here" without a version and never see it).
    static final String PRIVATE_SINCE = "0.24.0";

    /**
     * What is kept by name of the people on the server in use, all in one object (rule 12): forgetKept() replaces it,
     * so a field added here is forgotten with the rest. (The room's own state is not in it: Hangout.stop empties that.)
     */
    private static final class Kept {
        /** Who chose to be hidden (lower case), as remembered on this TV for the server in use; null: not read yet. */
        volatile Set<String> hiddenNames;
        final Map<String, String> versions = new java.util.concurrent.ConcurrentHashMap<>(); // name -> "v" ("" = none)
    }

    private static volatile Kept kept = new Kept();
    // What each connection last said about itself (TG-D9): one person on a TV and a phone can differ. A name is hidden
    // only when all its connections are, and its version is the oldest of them (what they can all read).
    private static final Map<String, Boolean> hiddenAt = new java.util.concurrent.ConcurrentHashMap<>(); // key -> hidden
    private static final Map<String, String> versionAt = new java.util.concurrent.ConcurrentHashMap<>(); // key -> "v"
    /** Connections whose beacon comes privately: a room "here" under one of them keeps nothing alive (TG-D10). */
    private static final Set<String> beatsPrivately = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    /** Connections that say "got" to a message that asks for it (Outbox waits for it, TG-D5). */
    private static final Set<String> receiptsFrom = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    /** Every connection of theirs that is here says "got": a message to them that gets none did not arrive. */
    static boolean receipts(String name) {
        if (Friends.is(name)) return Friends.online(name); // (a friend's app always says "got")
        boolean any = false;
        for (String k : keysOf(name)) {
            if (!alive(k)) continue;
            if (!receiptsFrom.contains(k)) return false;
            any = true;
        }
        return any;
    }

    /** A person is hidden only when every connection of theirs says so. */
    static boolean allHidden(java.util.Collection<Boolean> words) {
        if (words.isEmpty()) return false;
        for (Boolean b : words) if (b == null || !b) return false;
        return true;
    }

    /** The oldest of these versions ("" when there are none). */
    static String oldest(java.util.Collection<String> vs) {
        String o = null;
        for (String v : vs) if (v != null && (o == null || older(v, o))) o = v;
        return o == null ? "" : o;
    }

    /** Another server or person (Who): names mean other people now (CL-C11). */
    static void forgetKept() { kept = new Kept(); }

    /** We heard from this person's Yosemite Arcade and it's too old to get addressed messages. */
    static boolean tooOld(String name) {
        String v = name == null ? null : kept.versions.get(name.toLowerCase(java.util.Locale.ROOT));
        return v != null && older(v, PRIVATE_SINCE);
    }

    /** a is an older version than b ("" counts as older than anything). */
    static boolean older(String a, String b) {
        String[] x = a.split("[.]"), y = b.split("[.]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p < q;
        }
        return false;
    }

    private static int num(String s) {
        int n = 0;
        for (char c : s.toCharArray()) { if (c < '0' || c > '9') break; n = n * 10 + (c - '0'); }
        return s.isEmpty() ? -1 : n;
    }

    /** We saved a new profile picture: tell everyone now (hereBody's "pic"). */
    static void pictureChanged() { visibilityChanged(); }

    /** Our Visibility changed: tell everyone now. */
    static void visibilityChanged() {
        thread().post(() -> { if (room != null) here(false); });
    }

    /** Our "here": whether we ask the others to answer, whether we are hidden, our version, and "beats": our beacon
     *  comes privately to each connection (so a room "here" under our connection is not ours, TG-D10); "got": we say
     *  "got" to a message that asks (Outbox, TG-D5); "probes": we answer a "here" that says "again" (probe). */
    private static JSONObject hereBody(boolean ask) throws org.json.JSONException {
        JSONObject b = new JSONObject().put("ask", ask).put("hidden", isHidden()).put("v", BuildInfo.VERSION).put("beats", true).put("got", true).put("probes", true);
        // a device that knows this server by its home address only says so: one of the person's own devices, or an
        // admin's, then hands the away address over through RomM's notifications (Library.tellAway), never in here
        if (lacksAway()) b.put("noaway", true);
        // our profile picture (Faces): an ordinary account cannot ask RomM who has one. "uid": our account; "pic": 0 none,
        // 1 there is one, more: when a device of ours last saved one
        FaceBook.Entry f = Faces.of(Presence.knownMe());
        if (f != null) b.put("uid", f.uid).put("pic", !f.has ? 0 : Math.max(1, f.stamp));
        return b;
    }

    // ---- My own devices: which of them runs a game. One person can have Yosemite Arcade open on a TV and a phone.
    // "Can I join?" reaches both, and only the device that runs the game can say yes. So each tells the person's other
    // devices, and only them (a hidden person's game stays theirs), the game it runs as host: "game" in a private
    // "here", with every beacon and when a game screen comes or goes. With that, a device that doesn't run the game
    // asked for knows whether another one does (it answers), or none (one of them says so: answersAsk).
    private static final Map<String, Integer> gameAt = new java.util.concurrent.ConcurrentHashMap<>(); // my other connections -> rom id (0: none)

    /** The game this device runs as its host right now (rom id), 0: none. A game screen keeps the hangout (hold). Any thread. */
    private static int hostsNow() {
        for (Object h : holders) {
            if (!(h instanceof StreamActivity)) continue;
            StreamActivity s = (StreamActivity) h;
            if (!s.guest() && s.romId > 0) return s.romId;
        }
        return 0;
    }

    /** The game screen of a game this device runs as its host right now, or null. Any thread. */
    /**
     * A game screen's game got its name (the rom's details arrive after the screen opens): my other devices and the
     * friends my setting shows it to are told again, since the first telling, at hold, had no name yet. Any thread.
     */
    static void gameKnown(StreamActivity s) {
        if (!holders.contains(s)) return;
        MAIN.post(Hangout::tellMine);
        Friends.stateChanged();
    }

    static StreamActivity gameHere() {
        for (Object h : holders) if (h instanceof StreamActivity && !((StreamActivity) h).guest() && ((StreamActivity) h).romId > 0) return (StreamActivity) h;
        return null;
    }

    /** Tells my other devices in the hangout which game this one runs (a private "here" with "game"). Any thread. */
    private static void tellMine() {
        String name = me;
        if (room == null || name.isEmpty() || keysOf(name).isEmpty()) return;
        try { send("here", hereBody(false).put("game", hostsNow()), name); } catch (Exception ignored) { }
    }

    /**
     * Whether this device answers a "can I join?" for the game `rom` that no screen here took (it doesn't run that game
     * in a way it could open). others: my other connections that are here; theirGames: the game each said it runs (0:
     * none; null: it never said, an older app). False while one of them runs that game or never said (it answers, or
     * may). Else exactly one of my devices says no: the one that has that game's screen (hostHere), or with none the
     * one with the lowest connection key. Before, each device left the answer to the other and the asker heard nothing.
     */
    static boolean answersAsk(String myKey, boolean hostHere, List<String> others, List<Integer> theirGames, int rom) {
        boolean lowest = true;
        for (int i = 0; i < others.size(); i++) {
            Integer g = theirGames.get(i);
            if (g == null || (g > 0 && g == rom)) return false;
            if (others.get(i).compareTo(myKey) < 0) lowest = false;
        }
        return hostHere || lowest;
    }

    /** True when this device knows the server in use by its home address only (so no game streams: Library.learnAway). */
    private static boolean lacksAway() {
        Context c = app;
        Store.Server sv = c == null ? null : new Store(c).active();
        return sv != null && sv.remote == null && sv.local != null;
    }

    // A message to the whole room carries no sender from RomM, only the connection key written in it, and every
    // member can read every key. So what a room message says about a person (hidden, their app's version, an open
    // party) counts only until that connection has spoken to us privately once, where RomM names the sender: from
    // then on only its private word counts. Two apps of this version do that within a second of meeting (each
    // answers the other's first "here" privately). An older app answers a newcomer's question privately too, but
    // tells its changes (hidden, an open party) to the room only: so a private "here" vouches for its connection
    // only when it names a version that tells them privately as well (vouches). An older app is taken at its room
    // word, as before.
    static final String WORD_SINCE = "0.27.28"; // the first version that tells visibility and open parties privately
    private static final Set<String> vouched = new java.util.HashSet<>(); // connections that told us "here" privately
    private static final Set<String> told = new java.util.HashSet<>();    // connections we told privately

    /** Whether what a message says about its sender is believed: a private one always, a room one only from a
     *  connection that never spoke to us privately. */
    static boolean takesWord(boolean direct, boolean vouched) { return direct || !vouched; }

    /** Whether a "here" makes its connection one whose private word alone counts from now on: a private one from
     *  an app (v, the version it names) that says everything about itself privately too. */
    // Nobody's word in the hangout teaches this device its server's away address: a connection writes its own name
    // here (RomM proves none, romm#5850), so "one of my own devices" could be anyone on the server, and a planted
    // address would get this device's sign-in. The address comes through RomM's notifications instead, which only
    // the person's own account or an admin can write (Presence.awayNamed, Library.tellAway). A "here" only says
    // that its device lacks the address ("noaway").

    static boolean vouches(boolean direct, String v) { return direct && v != null && !v.isEmpty() && !older(v, WORD_SINCE); }

    /**
     * Sends a message of this type to these people (null: everyone in the hangout). False when we aren't in the
     * hangout (nothing sent). True means handed to the hangout, not that it arrived: a chat message that must arrive
     * goes through Outbox.sendNow, which waits for its "got" (TG-C7). Any thread.
     */
    static boolean send(String type, JSONObject body, List<String> to) { return send(type, body, to, false); }

    /**
     * Sends to every connection RomM lists in the hangout, each one privately (webrtc-signal), so every receiver
     * gets the sender RomM names for it, not one written in the message: game-over, party-closed. Any thread.
     */
    static boolean sendEach(String type, JSONObject body) { return send(type, body, null, true); }

    /** Hangout thread: one message to one connection, privately (a probe and its answer). */
    private static void sendKey(String type, JSONObject body, String toKey) throws org.json.JSONException {
        SelkiesSocket so = sock;
        String sid = sidByKey.get(toKey), n = inRoom.get(toKey);
        if (so == null || room == null || sid == null || n == null) return;
        JSONObject m = new JSONObject(body.toString()).put("arcade", 1).put("id", token(10)).put("type", type).put("from", me)
                .put("fromKey", key).put("at", System.currentTimeMillis()).put("to", new JSONArray().put(n));
        so.sendText("42" + new JSONArray().put("webrtc-signal").put(new JSONObject().put("target", sid).put("offer", m)));
    }

    private static boolean send(String type, JSONObject body, List<String> to, final boolean each) {
        // friends on other servers ("name@host") are not in this room: what goes to them goes their own way (Friends),
        // and only the kinds it carries. The rest of the list goes on here.
        if (to != null) {
            List<String> here = null;
            boolean friends = false, ok = true;
            for (String n : to) {
                if (!Friends.is(n)) { if (here == null) here = new ArrayList<>(); here.add(n); continue; }
                friends = true;
                ok &= Friends.send(type, body, n);
            }
            if (friends) return here == null ? ok : ok & send(type, body, here, each);
        }
        if (room == null) return false;
        try {
            final JSONObject m = body == null ? new JSONObject() : new JSONObject(body.toString());
            m.put("arcade", 1);
            m.put("id", token(10));
            m.put("type", type);
            m.put("from", me);
            m.put("fromKey", key);
            m.put("at", System.currentTimeMillis());
            m.put("to", to == null ? "*" : new JSONArray(to));
            final List<String> names = to == null ? null : new ArrayList<>(to);
            thread().post(() -> {
                SelkiesSocket s = sock;
                if (s == null || room == null) return;
                if (names == null && !each) { s.sendText("42" + new JSONArray().put("data-message").put(m)); return; }
                // addressed: only those people's connections get it (RomM relays a signal to one socket only)
                for (Map.Entry<String, String> e : inRoom.entrySet()) {
                    boolean addressed = each;
                    if (names != null) for (String n : names) addressed |= n.equalsIgnoreCase(e.getValue());
                    String sid = addressed ? sidByKey.get(e.getKey()) : null;
                    if (sid == null) continue;
                    try { s.sendText("42" + new JSONArray().put("webrtc-signal").put(new JSONObject().put("target", sid).put("offer", m))); } catch (Exception ignored) { }
                }
            });
            return true;
        } catch (Exception e) {
            log("Hangout: couldn't send " + type + " (" + e.getClass().getSimpleName() + ")"); // (not its text: it can hold a chat line)
            return false;
        }
    }

    static boolean send(String type, JSONObject body, String to) {
        List<String> l = new ArrayList<>();
        l.add(to);
        return send(type, body, l);
    }

    /** Messages that came while no screen could take them, handed to this listener now (main thread). */
    static void drain(Listener l) {
        long now = System.currentTimeMillis();
        for (Iterator<Object[]> it = waiting.iterator(); it.hasNext(); ) {
            Object[] w = it.next();
            if (now - (Long) w[3] > 15 * 60_000L) { it.remove(); gotOwed.remove(((JSONObject) w[2]).optString("wid")); continue; }
            if (l.message((String) w[0], (String) w[1], (JSONObject) w[2])) { // one at a time
                it.remove();
                taken((JSONObject) w[2]);
                Notify.taken(app, (String) w[0], (String) w[1], (JSONObject) w[2]); // (a phone: its notification goes)
                return;
            }
        }
    }

    /** A game or a party ended (game-over, party-end): an invite to it that waits for a screen goes, or it would come
     *  back as a card to join something over (main thread). */
    private static void dropEnded(String type, String by, JSONObject end) {
        for (Iterator<Object[]> it = waiting.iterator(); it.hasNext(); ) {
            Object[] w = it.next();
            if (ends(type, by, end, (String) w[0], (String) w[1], (JSONObject) w[2])) it.remove();
        }
    }

    /**
     * Plain logic: does that end (its kind, who said it, its message) end this waiting message? Only on its host's
     * word (rule 11): a game invite's host is its sender (Kinds), a party invite's the party's host (TogetherData.endsWith).
     */
    static boolean ends(String endType, String by, JSONObject end, String type, String from, JSONObject m) {
        if (by == null || by.isEmpty()) return false;
        if ("game-over".equals(endType))
            return "invite".equals(type) && by.equalsIgnoreCase(from) && end.optInt("rom_id") == m.optInt("rom_id");
        String pid = end.optString("pid");
        return "party-end".equals(endType) && "party-invite".equals(type) && !pid.isEmpty()
                && TogetherData.endsWith(Notify.entry(type, from, m), pid, by);
    }

    /** What waits now, oldest first: {type, from, message, at} (main thread; a copy). */
    /** Another person or server: what waited for a screen was the last one's, and no receipt is owed for it. Main thread. */
    private static void forgetWaiting() { waiting.clear(); gotOwed.clear(); }

    static List<Object[]> waitingNow() { return new ArrayList<>(waiting); }

    /** Takes that message off the waiting list (a notification's tap handled it); null when it isn't there. Main thread. */
    static JSONObject take(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Iterator<Object[]> it = waiting.iterator(); it.hasNext(); ) {
            JSONObject m = (JSONObject) it.next()[2];
            if (id.equals(m.optString("id"))) { it.remove(); taken(m); return m; }
        }
        return null;
    }

    /** Takes everything of that kind from that person off the waiting list (main thread), oldest first. */
    static List<JSONObject> takeFrom(String type, String name) {
        List<JSONObject> out = new ArrayList<>();
        for (Iterator<Object[]> it = waiting.iterator(); it.hasNext(); ) {
            Object[] w = it.next();
            if (type.equals(w[0]) && ((String) w[1]).equalsIgnoreCase(name)) { it.remove(); taken((JSONObject) w[2]); out.add((JSONObject) w[2]); }
        }
        return out;
    }

    // ---- the connection -------------------------------------------------------------------------

    private static void start(String b) {
        Context ctx = app;
        if (ctx != null && wanted) Friends.up(ctx, b); // (friends on other servers are looked for while the hangout is wanted; again does nothing)
        if (b.equals(base) && sock != null) return;
        stop();
        if (!b.equals(lastBase)) { // another server: the room hangs on a game of that one
            gameId = 0;
            me = "";         // our name there (connect reads this server's; nobody signed in here leaves none)
            refused = false; // whether it let this device open a room (asked again on this one)
        }
        lastBase = b;
        base = b;
        retries = 0;
        tried = false;
        connect();
    }

    private static void stop() {
        work.removeCallbacks(reconnect);
        work.removeCallbacks(recheck);
        work.removeCallbacks(beacon);
        inRoom.clear();
        heard.clear();
        vouched.clear();
        told.clear();
        unlistedHere.clear();
        hiddenAt.clear();
        versionAt.clear();
        gameAt.clear();
        beatsPrivately.clear();
        receiptsFrom.clear();
        probesFrom.clear();
        probing.clear();
        SelkiesSocket s = sock;
        sock = null;
        if (s != null) s.close();
        if (room != null) log("Hangout: left");
        room = null;
        roomPw = "";
        full = false;
        PlayingWatch.room(false);
        base = null;
        unlisted = false;
        acks.clear();
        aliveKeys = new java.util.HashSet<>();
        setPeople(new ArrayList<>());
    }

    private static final Runnable reconnect = Hangout::connect;
    private static final Runnable recheck = Hangout::findRoom;

    private static void later(long ms) {
        work.removeCallbacks(reconnect);
        if (wanted) work.postDelayed(reconnect, ms);
    }

    /** The connection is gone (hangout thread): nobody is here any more, and the next try is planned. */
    /** When this device's connection to the hangout was last lost (0: never in this run). */
    static long lostAt() { return lostAt; }
    private static volatile long lostAt;

    private static void lost(String why) {
        sock = null;
        if (room != null) lostAt = System.currentTimeMillis();
        if (room != null) log("Hangout: connection lost (" + why + ")");
        room = null;
        unlisted = false;
        acks.clear();
        inRoom.clear();
        vouched.clear(); // (we come back as a new connection: everyone meets again)
        told.clear();
        unlistedHere.clear();
        hiddenAt.clear();
        versionAt.clear();
        gameAt.clear();
        beatsPrivately.clear();
        receiptsFrom.clear();
        // (probesFrom stays: a connection RomM goes on listing after the recycle that took ours too still has to
        // answer, or the party waits GONE_MS for it. players() drops the ones RomM no longer lists.)
        probing.clear();
        setPeople(new ArrayList<>());
        work.removeCallbacks(recheck);
        work.removeCallbacks(beacon);
        later(Math.min(120_000, 3000L << Math.min(retries++, 5)));
    }

    private static void connect() {
        String b = base;
        if (b == null || !wanted || sock != null) return;
        b = answersNow(b);
        String name = Presence.me(b);
        if (name.isEmpty()) { later(60_000); return; } // not signed in (yet)
        me = name;
        if (gameId <= 0) {
            JSONArray first = Library.array(b + "/api/roms?limit=1&order_by=id&order_dir=asc");
            JSONObject g = first == null ? null : first.optJSONObject(0);
            gameId = g == null ? 0 : g.optInt("id");
            if (gameId <= 0) { later(60_000); return; }
        }
        key = name + "#" + token(6); // one per connection: RomM refuses a player key that is still in the room
        WsRoute route = WsRoute.of(b, null);
        if (route == null) return;
        final SelkiesSocket[] mine = new SelkiesSocket[1];
        SelkiesSocket s = new SelkiesSocket(new SelkiesSocket.Listener() {
            @Override public void onOpen(String protocol) { }
            @Override public void onText(final String t) { work.post(() -> { if (sock == mine[0]) text(t); }); }
            @Override public void onBinary(byte[] data, int len) { }
            @Override public void onClosed(final String why) {
                work.post(() -> { if (sock == mine[0]) lost(why); });
            }
        });
        mine[0] = s;
        sock = s;
        s.silenceTimeoutMs = 90_000; // RomM pings every 25 s
        s.extraHeaders = Auth.headers(b);
        s.connect(route, "/netplay/socket.io/?EIO=4&transport=websocket", new String[0]);
    }

    /**
     * Each try asks which of the server's addresses answers now (the one home-or-away ladder, Library.base: at most
     * one probe a minute): a phone that went from home Wi-Fi to mobile data, or back, comes back on the other address
     * instead of trying the old one for ever. Only for the server this device uses, whose address b is. Hangout thread.
     */
    private static String answersNow(String b) {
        Context c = app;
        Store.Server sv = c == null ? null : new Store(c).active();
        if (sv == null || !(b.equals(Romm.origin(sv.local)) || b.equals(Romm.origin(sv.remote)))) return b;
        String now = Library.base(sv);
        if (now == null || now.equals(b)) return b;
        log("Hangout: the server answers at its " + (Library.atHome() ? "home" : "away") + " address now");
        base = lastBase = now; // (the same server: its game for the room stays)
        return now;
    }

    private static void text(String t) {
        SelkiesSocket s = sock;
        if (s == null) return;
        if (t.equals("2")) { s.sendText("3"); return; }
        if (t.length() > MAX_MESSAGE) return; // nothing of ours is this long (a call offer is a few thousand characters)
        if (t.startsWith("0")) { s.sendText("40"); return; }
        if (t.startsWith("40")) { retries = 0; findRoom(); return; }
        if (t.startsWith("44")) {
            // closing it ourselves reports no "closed" (SelkiesSocket), so the next try is planned here
            log("Hangout: RomM refused the connection " + t);
            s.close();
            lost("refused");
            return;
        }
        try {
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
            if ("users-updated".equals(ev)) players(a.optJSONObject(1));
            else if ("data-message".equals(ev)) incoming(a.opt(1), false);
            else if ("webrtc-signal".equals(ev)) signalIn(a.optJSONObject(1));
        } catch (Exception e) {
            // a message that couldn't be read, or a bug in handling it: the event log says so (once per kind of
            // failure, so a flood of the same one doesn't bury the log), instead of the message just vanishing
            String why = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            // only the event's name (its body can hold a chat line)
            int comma = t.indexOf(',');
            String kind = t.startsWith("42") && comma > 2 ? t.substring(2, Math.min(comma, 40)) + "]" : t.substring(0, Math.min(t.length(), 2));
            synchronized (DROPPED) { if (!DROPPED.add(e.getClass().getName() + "|" + firstFrame(e))) return; }
            log("Hangout: dropped a message it couldn't handle (" + why + ", at " + firstFrame(e) + ") " + kind);
        }
    }

    /** The failures already written to the event log, by exception and place (one line each per run). */
    private static final Set<String> DROPPED = new java.util.HashSet<>();

    /** A message dropped on purpose, said in the event log once per reason (a newer app's kind, a made-up one). */
    private static void dropOnce(String why) {
        synchronized (DROPPED) { if (DROPPED.size() > 60 || !DROPPED.add(why)) return; }
        log("Hangout: dropped a message: " + why);
    }

    private static String clip(String s, int max) {
        String t = s.replaceAll("[^A-Za-z0-9_-]", "?");
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String firstFrame(Throwable e) {
        StackTraceElement[] st = e.getStackTrace();
        return st.length == 0 ? "?" : st[0].getClassName().replace("com.yosemite.arcade.", "") + "." + st[0].getMethodName() + ":" + st[0].getLineNumber();
    }

    private static void emit(String event, JSONObject data, Ack ack) {
        SelkiesSocket s = sock;
        if (s == null) return;
        int id = ++seq;
        acks.put(id, ack);
        s.sendText("42" + id + new JSONArray().put(event).put(data));
    }

    // ---- which room --------------------------------------------------------------------------------
    // RomM 5.6 lets 16 players into a room and leaves a full room out of its list, so "not listed" no longer means
    // "not there". A device in a working room therefore stays in it: it moves only to an OLDER listed room that has
    // place for everyone here (two opened at the same moment still become one). Moving whenever another room was
    // listed made a full hangout and its overflow swap members for ever, and RomM takes a device out of its room
    // before it looks at the one asked for. A device with no room that finds none listed first asks for the room it
    // was in last: "Room is full" means there is one, and it waits for a place instead of opening a second.
    static final int STAY = 0, JOIN = 1, AGAIN = 2, LAST = 3, OPEN = 4, WAIT = 5;

    /**
     * Plain rule (tested). room: the one this device is in (null: none); unlisted: RomM's list of it lacks us;
     * best: the oldest hangout RomM lists (null: none) with bestNow of bestMax places taken (max 0: not said);
     * here: the connections in our room, us included; answered: RomM gave a list; hasLast: a room was kept from
     * last time; tried: RomM refused to let this device open one.
     */
    static int next(String room, boolean unlisted, String best, int bestNow, int bestMax, int here,
                    boolean answered, boolean hasLast, boolean tried) {
        if (room != null) {
            boolean older = best != null && best.compareTo(room) < 0;
            if (older && (bestMax <= 0 || bestNow + here <= bestMax)) return JOIN;
            return unlisted ? AGAIN : STAY;
        }
        if (best != null) return JOIN;
        if (!answered) return WAIT;
        if (hasLast) return LAST;
        return tried ? WAIT : OPEN;
    }

    /** After RomM refused a join (plain rule, tested): milliseconds until the next look; 0: go back to the room we came from. */
    static long afterRefusal(String err, boolean cameFromAnother, boolean wasLast) {
        String e = err == null ? "" : err.toLowerCase(java.util.Locale.ROOT);
        if (e.contains("full")) return cameFromAnother ? 0 : 60_000;
        if (e.contains("too many")) return 65_000; // (RomM counts every join with a password, 20 a minute for a room and an address)
        if (wasLast && (e.contains("not found") || e.contains("password"))) return 500; // (that room is gone: open one)
        return 5000;
    }

    private static void findRoom() {
        work.removeCallbacks(recheck);
        if (sock == null || base == null) return;
        work.postDelayed(recheck, 60_000);
        JSONObject list = RommApi.json(base + "/api/netplay/list?game_id=" + gameId);
        String best = null, pw = null;
        int now = 0, max = 0;
        if (list != null) {
            for (Iterator<String> it = list.keys(); it.hasNext(); ) {
                String id = it.next();
                JSONObject r = list.optJSONObject(id);
                String n = r == null ? "" : RommApi.str(r, "room_name");
                if (!n.startsWith(NAME) || n.length() <= NAME.length()) continue;
                if (best == null || id.compareTo(best) < 0) { best = id; pw = n.substring(NAME.length()); now = r.optInt("current"); max = r.optInt("max"); }
            }
        }
        String[] last = room == null && best == null ? last() : null;
        switch (next(room, unlisted, best, now, max, inRoom.size() + 1, list != null, last != null, tried)) {
            case JOIN: join(best, pw); break;
            case AGAIN: join(room, roomPw); break;
            case LAST: join(last[0], last[1]); break;
            case OPEN: open(); break;
            case WAIT: work.removeCallbacks(recheck); work.postDelayed(recheck, 20_000); break; // someone else opens it
            default: break;
        }
    }

    // The room this device was in last, kept on the device: {id, password}, for the same server and game only.
    private static final String LAST_KEY = "hangout_room";

    private static String[] last() {
        Context c = app;
        if (c == null || base == null) return null;
        try {
            JSONObject o = new JSONObject(Prefs.file(c, Prefs.MAIN).getString(LAST_KEY, "{}"));
            if (!base.equals(o.optString("base")) || o.optInt("game") != gameId || o.optString("id").isEmpty()) return null;
            return new String[] {o.optString("id"), o.optString("pw")};
        } catch (Exception e) { return null; }
    }

    private static void remember(String id, String pw) {
        Context c = app;
        if (c == null || base == null) return;
        try {
            String v = id == null ? "{}" : new JSONObject().put("base", base).put("game", gameId).put("id", id).put("pw", pw).toString();
            Prefs.file(c, Prefs.MAIN).edit().putString(LAST_KEY, v).apply();
        } catch (Exception ignored) { }
    }

    private static void join(final String id, final String pw) {
        final String from = room, fromPw = roomPw; // (RomM takes us out of this one before it looks at the other)
        try {
            JSONObject extra = new JSONObject().put("sessionid", id).put("userid", key).put("player_name", me);
            emit("join-room", new JSONObject().put("extra", extra).put("password", pw), args -> {
                Object err = args.opt(0);
                if (err instanceof String) {
                    log("Hangout: couldn't join (" + err + ")");
                    if (String.valueOf(err).contains("already")) key = me + "#" + token(6);
                    String[] kept = last();
                    boolean wasLast = kept != null && kept[0].equals(id);
                    long wait = afterRefusal((String) err, from != null && !from.equals(id), wasLast);
                    room = null;
                    roomPw = "";
                    work.removeCallbacks(recheck);
                    if (wait == 0) { join(from, fromPw); return; }
                    if (wait == 500) remember(null, null);
                    if (wait == 60_000) setFull(true);
                    work.postDelayed(recheck, wait + (wait >= 60_000 ? RANDOM.nextInt(15_000) : 0));
                    return;
                }
                boolean was = room != null;
                room = id;
                roomPw = pw;
                remember(id, pw);
                setFull(false);
                if (!was) PlayingWatch.room(true);
                refused = false;
                if (unlisted) log("Hangout: joined again (RomM's list had lost this TV)");
                unlisted = false;
                players(args.optJSONObject(1));
                here(true);
                if (!was) log("Hangout: in (" + inRoom.size() + " other" + (inRoom.size() == 1 ? "" : "s") + " listed)");
                // our connection is a new one: a party tells the others which it is now, the call says it is on again
                MAIN.post(() -> { for (Runnable r : watchers) r.run(); });
            });
        } catch (Exception e) {
            log("Hangout: couldn't ask to join (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static void open() {
        try {
            final String id = "arcadetv-" + Long.toString(System.currentTimeMillis(), 36) + "-" + token(4);
            final String pw = token(16);
            JSONObject extra = new JSONObject().put("sessionid", id).put("userid", key).put("player_name", me)
                    .put("room_name", NAME + pw).put("game_id", String.valueOf(gameId));
            emit("open-room", new JSONObject().put("extra", extra).put("maxPlayers", MAX).put("password", pw), args -> {
                Object err = args.opt(0);
                if (err instanceof String) { // RomM opens rooms only for its website sign-in: wait for a TV that has it
                    tried = true;
                    if (!refused) { refused = true; MAIN.post(() -> { for (Runnable r : watchers) r.run(); }); }
                    log("Hangout: can't open one from this TV (" + err + "); waiting for one to join");
                    work.removeCallbacks(recheck);
                    work.postDelayed(recheck, 20_000);
                    return;
                }
                if (room == null) PlayingWatch.room(true);
                room = id;
                roomPw = pw;
                remember(id, pw);
                setFull(false);
                refused = false;
                inRoom.clear();
                setPeople(new ArrayList<>());
                here(true);
                log("Hangout: opened");
                work.removeCallbacks(recheck);
                work.postDelayed(recheck, 3000); // another TV may have opened one at the same moment: the oldest wins
            });
        } catch (Exception e) {
            log("Hangout: couldn't ask to open one (" + e.getClass().getSimpleName() + ")");
        }
    }

    // RomM keeps a room's player list in Redis: after a RomM restart it can still list TVs that are long gone.
    // So a TV counts as here only while it says so: "here" on arrival (the others answer) and every minute.
    private static final Map<String, String> inRoom = new HashMap<>(); // player key -> name, as RomM lists them
    private static final Map<String, Long> heard = new java.util.concurrent.ConcurrentHashMap<>(); // player key -> last "here" (written on the hangout thread, read from any: heardSince)
    private static final long HERE_MS = 60_000, GONE_MS = 150_000;

    // ---- is that connection really still there? ----------------------------------------------------
    // RomM recycles a worker now and then: every socket on it drops, each device comes back as a new connection, and
    // RomM goes on listing the old ones. An old one was heard seconds before, so it counted as here for up to
    // GONE_MS, and a party took the device's new connection for a second device of that person: its call and its
    // party went nowhere (seen 2026-12-25). A connection in doubt is asked privately; one that answers such
    // questions ("probes" in its "here") and stays silent for PROBE_MS no longer counts. A device that is there
    // answers within milliseconds, so nobody can talk a live one out of its place.
    static final long PROBE_MS = 4000;
    private static final Set<String> probesFrom = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    private static final Map<String, Long> probing = new HashMap<>(); // player key -> asked at (hangout thread)

    /** Plain rule (tested): asked at `asked`, last heard at `heardAt` (null: never): did it answer? */
    static boolean answered(Long heardAt, long asked) { return heardAt != null && heardAt >= asked; }

    /** Asks that connection whether it is still there; watchers run if it turns out gone. Any thread. */
    static void probe(final String k) {
        if (k == null || k.isEmpty() || room == null) return;
        thread().post(() -> {
            if (room == null || !probesFrom.contains(k) || !heard.containsKey(k) || probing.containsKey(k)) return;
            final long asked = System.currentTimeMillis();
            probing.put(k, asked);
            try { sendKey("here", hereBody(false).put("again", true), k); } catch (Exception e) { probing.remove(k); return; }
            thread().postDelayed(() -> {
                Long a = probing.get(k);
                if (a == null || a != asked) return;
                probing.remove(k);
                if (answered(heard.get(k), asked)) return;
                String n = inRoom.get(k);
                heard.remove(k);
                log("Hangout: a connection RomM still lists didn't answer and no longer counts" + (n == null ? "" : " (" + n + ")"));
                present();
                MAIN.post(() -> { for (Runnable r : watchers) r.run(); });
            }, PROBE_MS);
        });
    }

    private static void players(JSONObject p) {
        inRoom.clear();
        Map<String, String> sids = new HashMap<>();
        for (Iterator<String> it = p == null ? new ArrayList<String>().iterator() : p.keys(); it.hasNext(); ) {
            String k = it.next();
            JSONObject o = p.optJSONObject(k);
            String sid = o == null ? "" : RommApi.str(o, "socketId");
            if (!sid.isEmpty()) sids.put(k, sid);
            if (k.equals(key)) continue;
            String n = o == null ? "" : RommApi.str(o, "player_name");
            // a name in this room is what that connection's app wrote. One that is an outside friend's ("sam@host",
            // on the friends list now or before, or blocked) is not listed: only Friends delivers under such a name,
            // from a connection that proved it, so nobody on this server can pose as a friend from another one
            if (!n.isEmpty() && !Friends.claims(n)) inRoom.put(k, n);
        }
        boolean newKeys = !sids.keySet().equals(sidByKey.keySet());
        sidByKey = sids;
        // Two TVs that join in the same moment can cost one its place on RomM's list (RomM reads the list, adds the
        // player and writes it back, and the later write wins). That TV still hears the room, but nobody can write
        // to it or hear from it privately. So a list without us means: join again, a random moment later so that two
        // TVs doing this don't collide a second time.
        if (room != null && p != null && !sids.containsKey(key) && !unlisted) {
            unlisted = true;
            work.removeCallbacks(recheck);
            work.postDelayed(recheck, 500 + RANDOM.nextInt(2500));
        }
        Map<String, Set<String>> byName = new HashMap<>();
        for (Map.Entry<String, String> e : inRoom.entrySet()) {
            String n = e.getValue().toLowerCase(java.util.Locale.ROOT);
            Set<String> ks = byName.get(n);
            if (ks == null) byName.put(n, ks = new LinkedHashSet<>());
            ks.add(e.getKey());
        }
        keysByName = byName;
        hiddenAt.keySet().retainAll(inRoom.keySet()); // (words of connections RomM no longer lists)
        versionAt.keySet().retainAll(inRoom.keySet());
        gameAt.keySet().retainAll(inRoom.keySet());
        beatsPrivately.retainAll(inRoom.keySet());
        receiptsFrom.retainAll(inRoom.keySet());
        probesFrom.retainAll(inRoom.keySet());
        // beacons heard before RomM listed their connection count now (under the name RomM lists)
        for (String k : new ArrayList<>(unlistedHere.keySet())) if (inRoom.containsKey(k)) hereFrom(k, unlistedHere.remove(k), false);
        present();
        if (newKeys) MAIN.post(() -> { for (Runnable r : watchers) r.run(); }); // (also when only a connection changed)
    }

    private static volatile Map<String, Set<String>> keysByName = new HashMap<>();

    /** That person's connections in the hangout now (RomM may still list an old one for a while); a new one means
     *  their Yosemite Arcade restarted. */
    static Set<String> keysOf(String name) {
        if (Friends.is(name)) { // a friend on another server: one connection, a new word each time they come back
            Set<String> one = new LinkedHashSet<>();
            String r = Friends.round(name);
            if (!r.isEmpty()) one.add(r);
            return one;
        }
        Set<String> k = name == null ? null : keysByName.get(name.toLowerCase(java.util.Locale.ROOT));
        return k == null ? new LinkedHashSet<String>() : k;
    }

    // ---- calls between two TVs / phones (party voice and cameras) --------------------------------
    // RomM relays "webrtc-signal" from one player of a room to another named by socket id (its netplay uses it for
    // WebRTC); PartyCall uses it to set up direct calls. Only offer / answer / candidate pass: our message rides in
    // "offer".

    /** A call signal for us (main thread): from that connection (player key, name). */
    interface Signals { void signal(String fromKey, String fromName, JSONObject data); }
    static volatile Signals signals;
    private static volatile Map<String, String> sidByKey = new HashMap<>();

    /** That connection is in the hangout now. */
    static boolean present(String key) { return sidByKey.containsKey(key); }

    private static volatile Set<String> aliveKeys = new java.util.HashSet<>();

    /** That one connection is in the hangout and says so (RomM alone may list one that is long gone). A person
     *  can have several: one per device signed in as them. */
    static boolean alive(String key) {
        if (key != null && key.startsWith("friend:")) { // (keysOf's word for a friend on another server)
            int hash = key.lastIndexOf('#');
            return hash > 7 && key.equals(Friends.round(key.substring(7, hash)));
        }
        return key != null && aliveKeys.contains(key);
    }

    /** Whether a message could go to that person now: the hangout for someone on this server, their own way for a
     *  friend on another one. */
    static boolean reaches(String name) { return Friends.is(name) ? Friends.online(name) : on(); }

    /** One of that person's connections is here and said so after `t` (so it is not one a lost connection left
     *  behind in RomM's list). Any thread. */
    static boolean heardSince(String name, long t) {
        for (String k : keysOf(name)) {
            Long a = heard.get(k);
            if (a != null && a > t && alive(k)) return true;
        }
        return false;
    }

    /** Our own player key in the hangout ("" when not in it). Messages carry it as fromKey. */
    static String myKey() { return room == null ? "" : key; }

    static boolean signal(final String toKey, final JSONObject data) {
        final String sid = sidByKey.get(toKey);
        if (sid == null || room == null) return false;
        thread().post(() -> {
            SelkiesSocket s = sock;
            if (s == null || room == null) return;
            try { s.sendText("42" + new JSONArray().put("webrtc-signal").put(new JSONObject().put("target", sid).put("offer", data))); } catch (Exception ignored) { }
        });
        return true;
    }

    private static void signalIn(JSONObject d) {
        if (d == null) return;
        String sender = d.optString("sender");
        JSONObject data = d.optJSONObject("offer");
        if (data == null || sender.isEmpty()) return;
        String from = null;
        for (Map.Entry<String, String> e : sidByKey.entrySet()) if (sender.equals(e.getValue())) from = e.getKey();
        if (from == null) return;
        if (data.optInt("arcade") == 1) { // a message for us alone (send() to named people), not a call signal
            String n = senderName(true, data.optString("type"), from, inRoom);
            if (n == null) return; // RomM lists no name for that connection: never the one the message claims
            try {
                data.put("fromKey", from); // the connection RomM says it came from
                data.put("from", n);       // and the name RomM lists for it
            } catch (Exception ignored) { return; }
            incoming(data, true);
            return;
        }
        final String k = from, n = inRoom.containsKey(from) ? inRoom.get(from) : "";
        MAIN.post(() -> { Signals s = signals; if (s != null) s.signal(k, n, data); });
    }

    private static void present() {
        long now = System.currentTimeMillis();
        List<String> out = new ArrayList<>();
        Set<String> keys = new java.util.HashSet<>();
        for (Map.Entry<String, String> e : inRoom.entrySet()) {
            Long t = heard.get(e.getKey());
            if (t != null && now - t < GONE_MS) { out.add(e.getValue()); keys.add(e.getKey()); }
        }
        aliveKeys = keys;
        setPeople(out);
    }

    private static void here(boolean ask) {
        // the first word goes to the room: nobody knows our connection yet, and everyone answers it privately. After
        // that each connection hears it privately, where RomM names us (a room copy could be anyone's, TG-D10).
        try { if (ask) send("here", hereBody(true), (List<String>) null); else sendEach("here", hereBody(false)); } catch (Exception ignored) { }
        tellMine(); // (and my own other devices hear which game this one runs)
        work.removeCallbacks(beacon);
        work.postDelayed(beacon, HERE_MS);
    }

    private static final Runnable beacon = () -> { if (room != null) { here(false); present(); } };

    private static boolean isHidden() {
        Context c = app;
        return c != null && new Store(c).hidden();
    }

    private static void setPeople(List<String> now) {
        if (now.equals(people)) return;
        people = now;
        MAIN.post(() -> { PlayingWatch.people(now); for (Runnable r : watchers) r.run(); });
    }

    /**
     * The name a message counts as coming from, or null when it doesn't count (yet). Always the name RomM lists for
     * the sender's connection (listed: key -> name), never the one written in the message. direct: it came
     * privately, and fromKey is the connection RomM says sent it. A room message only for the broadcast kinds, and
     * only from a connection RomM lists ("here" from one not listed yet waits for RomM's list).
     */
    static String senderName(boolean direct, String type, String fromKey, Map<String, String> listed) {
        if (!direct && !Kinds.room(type)) return null;
        String n = fromKey == null ? null : listed.get(fromKey);
        return n == null || n.isEmpty() ? null : n;
    }

    /** direct: sent to this connection alone (its fromKey and from are the sender's real ones), not to the room. */
    private static void incoming(Object o, boolean direct) {
        if (!(o instanceof JSONObject)) return;
        final JSONObject m = (JSONObject) o;
        if (m.optInt("arcade") != 1 || key.equals(m.optString("fromKey"))) return;
        final Kinds.Kind kind = Kinds.of(m.optString("type"));
        if (kind == null) { dropOnce("a kind we don't know: " + clip(m.optString("type"), 24)); return; }
        if (!direct && !kind.room) return; // (Kinds: only "here" goes to the room)
        String id = m.optString("id");
        if (!seen.add(id)) return;
        if (seen.size() > 300) { Iterator<String> it = seen.iterator(); it.next(); it.remove(); }
        Object to = m.opt("to");
        boolean mine = "*".equals(to);
        if (to instanceof JSONArray) for (int i = 0; i < ((JSONArray) to).length(); i++) mine |= me.equalsIgnoreCase(((JSONArray) to).optString(i));
        if (!mine) return;
        final String type = m.optString("type"), k = m.optString("fromKey");
        // cut on receipt: no name is this long, and a stream of made-up names must not fill the lists
        if (m.optString("from").length() > 64 || k.length() > 80) return;
        cut(m, "text", 1000);
        cut(m, "rom_name", 200);
        cut(m, "host", 64);
        cut(m, "platform", 64);
        cut(m, "container", 120);
        // (the list is made when the room's people change; someone became a friend since: their name is not heard here)
        String listedAs = inRoom.get(k);
        if (listedAs != null && Friends.claims(listedAs)) return;
        if ("here".equals(type)) { hereFrom(k, m, direct); return; }
        if (!takesWord(direct, vouched.contains(k))) return;
        // the name RomM lists for the sending connection, never the one written in the message (a room message
        // carries no sender from RomM: its fromKey must at least be a connection RomM lists, under that name)
        final String from = senderName(direct, type, k, inRoom);
        if (from == null) return;
        try {
            // when it came, by this device's clock: the sender's may be hours off (a TV fresh from the box, an emulator),
            // and an open party older than 150 s by it was never listed (Party.openList)
            m.put("at", System.currentTimeMillis());
            m.put("from", from);
            if (kind.hostIsSender) m.put("host", from); // (an invite's host is who sent it, never a name written in it)
        } catch (Exception e) { return; }
        // still this server and person when it is handed on (review L8: after a switch, a message on its way could land
        // in the next person's chat), as hereFrom checks
        final Kept kp = kept;
        final String b = base;
        MAIN.post(() -> { if (kp == kept && b != null && Auth.ours(b)) deliver(type, from, m); });
    }

    /** "here" beacons from connections RomM doesn't list yet (key -> the beacon): counted once it does. */
    private static final Map<String, JSONObject> unlistedHere = new java.util.LinkedHashMap<>();

    /** A "here" beacon (hangout thread). Its name is the one RomM lists for that connection; a connection RomM
     *  doesn't list yet adds no name of its own making (users-updated may come after it: then it counts). */
    private static void hereFrom(String k, JSONObject m, boolean direct) {
        if (heard.size() > 300 && !heard.containsKey(k)) {
            // connections that left or went quiet make room first (every reconnect of every device is a new one):
            // else, after 300 of them, nobody new would ever count as here
            final long now = System.currentTimeMillis();
            for (Iterator<Map.Entry<String, Long>> it = heard.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, Long> e = it.next();
                if (now - e.getValue() > GONE_MS || !inRoom.containsKey(e.getKey())) it.remove();
            }
            if (heard.size() > 300) return;
        }
        final String from = senderName(false, "here", k, inRoom);
        if (from == null) {
            unlistedHere.remove(k);
            unlistedHere.put(k, m);
            if (unlistedHere.size() > 50) { Iterator<String> it = unlistedHere.keySet().iterator(); it.next(); it.remove(); }
            return;
        }
        boolean fresh = !heard.containsKey(k);
        if (direct && m.optBoolean("beats")) beatsPrivately.add(k);
        if (direct && m.optBoolean("got")) receiptsFrom.add(k);
        if (direct && m.optBoolean("probes")) probesFrom.add(k);
        // a room "here" under a connection that beacons privately is someone else's copy: it keeps nothing alive
        if (direct || !beatsPrivately.contains(k)) heard.put(k, System.currentTimeMillis());
        if (takesWord(direct, vouched.contains(k))) {
            hiddenAt.put(k, m.optBoolean("hidden"));
            versionAt.put(k, m.optString("v", m.has("hidden") ? "0.24.0" : "")); // 0.24.0 sent "hidden" but no "v"
            final String srv = base;
            if (srv != null && m.has("pic") && m.optInt("uid") > 0) {
                long pic = m.optLong("pic");
                Faces.learn(srv, from, m.optInt("uid"), pic > 0, pic > 1 ? pic : 0);
            }
            List<Boolean> hs = new ArrayList<>();
            List<String> vs = new ArrayList<>();
            for (String c : keysOf(from)) {
                Boolean h = hiddenAt.get(c);
                if (h != null) hs.add(h);
                String v = versionAt.get(c);
                if (v != null) vs.add(v);
            }
            final Kept kp = kept; // (both into the same object)
            // Only while this room's server is the one in use (Auth: the one home for that). After a switch the old
            // room goes on until this thread leaves it (server(), whoChanged()): a word in between is about the last
            // server's people, and would be kept, and written to the store, as this one's.
            final String b = base;
            if (b != null && Auth.ours(b)) {
                heardHidden(kp, from, allHidden(hs));
                kp.versions.put(from.toLowerCase(java.util.Locale.ROOT), oldest(vs));
            }
        }
        if (vouches(direct, m.optString("v"))) vouched.add(k);
        // one of my own devices says which game it runs (only its private word, under my name as RomM lists it)
        boolean mine = from.equalsIgnoreCase(me);
        { final String b = base; if (m.optBoolean("noaway") && b != null && Auth.ours(b)) Library.tellAway(app, from, b); }
        if (direct && mine && m.has("game")) gameAt.put(k, m.optInt("game"));
        // someone asks whether this connection is still there (probe): always answered, to that connection only
        if (direct && m.optBoolean("again")) { try { sendKey("here", hereBody(false), k); } catch (Exception ignored) { } }
        // answered privately once per connection: to a newcomer's question, and to anyone's first private word
        // (so both sides know each other after one round)
        if ((m.optBoolean("ask") && fresh || direct) && told.add(k)) {
            try {
                JSONObject b = hereBody(false);
                if (mine) b.put("game", hostsNow());
                send("here", b, from);
            } catch (Exception ignored) { }
        }
        present();
    }

    private static final int MAX_MESSAGE = 64_000;

    private static void cut(JSONObject m, String field, int max) {
        String v = m.optString(field);
        if (v.length() > max) try { m.put(field, v.substring(0, max)); } catch (Exception ignored) { }
    }

    private static final Set<String> heardWids = new LinkedHashSet<>(); // main thread
    /** Messages that asked for a receipt and wait on a TV for a screen to take them: their id -> who wrote them. Main thread. */
    private static final Map<String, String> gotOwed = new HashMap<>();

    /** Whether a message's receipt waits until a screen took it: on a TV, which keeps nothing of a message by itself. */
    static boolean receiptWaits(boolean keepsHistory) { return !keepsHistory; }

    private static void sayGot(String wid, String to) {
        try { send("got", new JSONObject().put("wid", wid), to); } catch (Exception ignored) { }
    }

    /** A screen took the message (a card, the inbox, a game's chat): now its writer hears that it arrived. */
    private static void taken(JSONObject m) {
        String wid = m == null ? "" : m.optString("wid");
        String to = wid.isEmpty() ? null : gotOwed.remove(wid);
        if (to != null) sayGot(wid, to);
    }

    private static void deliver(String type, String from, JSONObject m) {
        // a phone keeps every message in its chat history, wherever it ends up (a card, a game, the waiting list)
        // (one that waited on the sender's phone carries when it was written, and the same wid if it ever came twice)
        if ("got".equals(type)) { Outbox.got(m.optString("wid")); Messages.got(m.optString("wid")); return; }
        if ("msg".equals(type)) {
            String wid = m.optString("wid");
            boolean ack = m.optBoolean("ack") && !wid.isEmpty();
            if (!wid.isEmpty() && !heardWids.add(wid)) { // again, as its receipt was lost: shown once
                if (ack && !gotOwed.containsKey(wid)) sayGot(wid, from); // (one that still waits here says so when it is taken)
                return;
            }
            if (heardWids.size() > 200) { Iterator<String> it = heardWids.iterator(); it.next(); it.remove(); }
            ChatStore.heard(app, from, m.optString("text"), wid.isEmpty() ? "h:" + m.optString("id") : wid, m.optLong("wrote", System.currentTimeMillis()));
            // the receipt says "it is kept or was shown", never just "it arrived": a phone keeps it in its chat history
            // the line above; a TV keeps nothing until a screen takes it (review 2026-12-26, 8)
            if (ack) { if (receiptWaits(app != null && Device.touch(app))) gotOwed.put(wid, from); else sayGot(wid, from); }
        }
        if ("game-over".equals(type)) Notify.gameOver(app, from, m.optInt("rom_id")); // (a phone: the invite to it goes)
        if ("game-over".equals(type) || "party-end".equals(type)) dropEnded(type, from, m);
        for (Listener l : listeners) if (l.message(type, from, m)) { taken(m); return; }
        if ("ask".equals(type)) { // nobody here is hosting a game they could open: say so at once
            // ...unless another of my devices in the hangout runs that game, or may (it never said which): only it
            // answers (a "no" from here would count for it on the asker's side, rule 11). With none running it,
            // one of my devices says so (answersAsk), never none
            String mine = myKey();
            int rom = m.optInt("rom_id");
            List<String> others = new ArrayList<>();
            List<Integer> games = new ArrayList<>();
            for (String k : keysOf(me())) if (!k.equals(mine) && alive(k)) { others.add(k); games.add(gameAt.get(k)); }
            if (!answersAsk(mine, rom > 0 && hostsNow() == rom, others, games, rom)) return;
            try {
                send("answer", new JSONObject().put("rom_id", m.optInt("rom_id")).put("ok", false)
                        .put("text", "isn't in a game they can share right now"), from);
            } catch (Exception ignored) { }
            return;
        }
        if (!Kinds.keeps(type)) return; // only means something right away (Kinds)
        waiting.add(new Object[]{type, from, m, System.currentTimeMillis()});
        while (waiting.size() > 10) gotOwed.remove(((JSONObject) waiting.remove(0)[2]).optString("wid")); // (dropped unseen: no receipt)
        Notify.waiting(app); // a phone with none of our screens up: an Android notification, a moment later
    }

    // ---- friends on other servers (Friends) --------------------------------------------------------------------
    // Their messages come in their own rooms, each from a connection that proved to be that friend, and are handed on
    // here so cards, the chat, the inbox and the outbox treat them as anyone's: under the friend's handle
    // ("name@host"), which Friends gives and no message can write.

    /** A message from an outside friend, of one of the kinds friends carry. Any thread. */
    static void fromFriend(final String type, final String handle, final JSONObject m) {
        final Kinds.Kind kind = Kinds.of(type);
        if (kind == null || !FriendKinds.carries(type) || !Friends.is(handle)) return;
        final Kept kp = kept;
        try {
            m.put("at", System.currentTimeMillis());
            m.put("from", handle);
            if (kind.hostIsSender) m.put("host", handle);
        } catch (Exception e) { return; }
        MAIN.post(() -> { if (kp == kept && Friends.ready()) deliver(type, handle, m); });
    }

    /** A person's name as cards and lines write it: a friend on another server without the "@host". */
    static String shown(String name) { return Friends.shown(name); }

    /** A friend came on, went, or the list changed: the screens that watch who is here draw again. Any thread. */
    static void friendsChanged() {
        MAIN.post(() -> { for (Runnable r : watchers) r.run(); });
    }

    private static String token(int n) {
        String abc = "abcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(abc.charAt(RANDOM.nextInt(abc.length())));
        return sb.toString();
    }

    private static void log(String s) {
        Context c = app;
        if (c != null) DebugLog.add(c, DebugLog.EVENT, s);
    }
}
