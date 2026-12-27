package com.yosemite.arcade;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Yosemite Arcade's place in the stream server's collaboration room (Webstation: wss://<stream>/streaming/ws/room?token=).
 * Invited phones and browsers only show the game once a room member with the controller role is online, and
 * the native player isn't the server's web page, so without this the invites waited forever ("Controller is
 * Away"). Being in the room also brings the room's chat and who joined or left, shown on the TV.
 */
final class RoomLink implements SelkiesSocket.Listener {

    interface Events {
        /** Someone joined, left or changed (name, "player" / "watching"). On the main thread. */
        void onPeople(String text);
        /** A chat message. On the main thread. */
        void onChat(String from, String text);
        /** Host only: the 1-based player slots this TV's own controllers and phones use right now (any thread). */
        default java.util.Set<Integer> localSlots() { return new java.util.HashSet<>(); }
        /** Host only: true when this TV hosts the game (it may hand guests a player slot). */
        default boolean isHost() { return false; }
        /** Host only: true when the running console's touch pad has keyboard keys or a mouse (any thread). */
        default boolean padHasKeys() { return false; }
        /** Host only: the 1-based player slots guests hold now (any thread). */
        default void guestSlots(java.util.Set<Integer> slots) { }
        /** Host only: the game's most players (0: not known); a guest is given no slot past it (any thread). */
        default int mostPlayers() { return 0; }
        /** Host only: a guest's device was given one more player seat (name, slot 1-based). On the main thread. */
        default void guestAdded(String name, int slot) { }
        /** Guest only: the host has no seat for one more player here (every slot held, or the game takes no more). Any thread. */
        default void seatRefused() { }
        /** Guest only: someone in the room gave a seat up (left, or gave one back): a player here waiting may ask again. Any thread. */
        default void seatsFreed() { }
        /** Who's in the room by media id (their voice / camera frames carry it). Any thread. */
        default void mediaPeople(Map<String, RoomMedia.Person> people) { }
        /**
         * The 1-based player slots held by people in the room who sit by this device (scannedHere: phones as
         * controllers with a seat of their own): they play on this screen. Any thread.
         */
        default void seatedHere(java.util.Set<Integer> slots) { }
        /** Someone's voice or camera frame (socket reader thread; the buffer is reused afterwards). */
        default void mediaFrame(byte[] data, int len) { }
        /** Someone (new) wants a full camera picture from us (any thread). */
        default void keyframeWanted() { }
        /** The room connection is (again) open: say our mic / camera state (any thread). */
        default void roomOpen() { }
        /** Everyone in the room as the server lists them (state_update's viewers; socket reader thread). */
        default void viewers(JSONArray viewers) { }
        /** The server ended the session (the host quit). On the main thread. */
        default void sessionEnded() { }
        /**
         * The host said it is ending the game (FRAME_END, before it quits; the server's session_ended comes only once
         * the game is saved). word: what the host sent with it ({pid, party_host, party_game} when it is in a party,
         * else empty). On the main thread. By default it is taken as sessionEnded, so a screen that overrides only
         * sessionEnded ends on either.
         */
        default void hostEnds(JSONObject word) { sessionEnded(); }
        /** What a phone said it wants changed (marks()): the game's claim note keeps it. Any thread. */
        default void marksChanged() { }
        /**
         * Is n the number of the TV this device sits by? A TV (or a phone running the game): its own code's
         * (isLocal). A phone that is only a controller by a TV: any TV's number (PadSeat.besideTv). Any thread.
         */
        default boolean ourTv(int n) { return isLocal(n); }
        /** A line for the event log: whether a phone counts as by the TV here, and why. Any thread. */
        default void log(String line) { }
    }

    /** Our own voice / camera frame ([8 bytes id][type][flag][data]; the server stamps the id). */
    boolean sendMedia(byte[] frame) {
        SelkiesSocket s = socket;
        return s != null && s.sendBinary(frame);
    }

    /** The room is connected now (not still joining, nor waiting to come back after a drop). Any thread. */
    boolean up() {
        SelkiesSocket s = socket;
        return s != null && s.isOpen();
    }

    private final KeyAsks asks = new KeyAsks();

    /**
     * Ask this person's camera for a full picture now (a tile waiting for its first one): FRAME_KEY to the room,
     * at most once a second per person (KeyAsks). The app's cameras answer; the phone page sends one every 2 s anyway.
     * Any thread.
     */
    void wantKey(String mediaId) {
        if (mediaId == null || mediaId.length() != 8 || !asks.ask(mediaId, android.os.SystemClock.uptimeMillis())) return;
        sendMedia(keyAsk(mediaId));
    }

    /** [8 bytes id the server stamps][FRAME_KEY][0][the media id of the camera asked, 8 bytes]. */
    static byte[] keyAsk(String mediaId) {
        byte[] f = new byte[18];
        f[8] = (byte) StreamParty.FRAME_KEY;
        for (int i = 0; i < 8; i++) f[10 + i] = (byte) mediaId.charAt(i);
        return f;
    }

    /** Is this frame someone asking our camera (myMedia) for a full picture? */
    static boolean keyAskFor(byte[] data, int len, String myMedia) {
        if (len < 18 || (data[8] & 0xFF) != StreamParty.FRAME_KEY || myMedia == null || myMedia.length() != 8) return false;
        for (int i = 0; i < 8; i++) if (data[10 + i] != (byte) myMedia.charAt(i)) return false;
        return true;
    }

    /** A room action ({"action": "audio_state", ...}). */
    void action(JSONObject m) {
        SelkiesSocket s = socket;
        if (s != null) s.sendText(m.toString());
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.LinkedList<String> sent = new java.util.LinkedList<>();
    private final String origin, station, token;
    /** Where the room's socket goes (its direct route at home, tried once); made again when the address changes (moveTo). */
    private volatile WsRoute route;
    private final Events events;
    private volatile SelkiesSocket socket; // (read on the mic, camera and socket reader threads too)
    private volatile boolean stopped;
    /** The room's first list (state_update) has come: until then nobody is known to be in it, not that nobody is. */
    private volatile boolean listed;
    private int retries;
    /** The next join after a drop (onClosed), one at a time: a move to another network (networkMoved) takes its place. */
    private final Runnable again = this::start;
    private volatile String myId = ""; // the controller line's publicId (a host: ourselves; a guest: the host)
    private volatile String me = "";      // a guest: its seat's publicId (the session context's userPublicId)
    private volatile String myMedia = ""; // our own media id in the room, once its list shows it
    private volatile String hostMedia = ""; // the controller's (the host's) media id, once the list shows it
    private final Map<String, String> online = new HashMap<>(); // publicId -> name, people seen online
    private final Map<String, String> roles = new HashMap<>();  // publicId -> "player" / "watching"
    private final Map<String, java.util.List<Integer>> seatsOf = new HashMap<>(); // publicId -> the player slots it holds
    private int seatsHeld = -1; // a guest: how many player slots the room's list showed last (fewer: one came free)
    private final java.util.Set<String> seated = new java.util.HashSet<>(); // guests we already gave a slot
    // What Yosemite Arcade's phone page asked for (publicId -> 1 talk only, 2 a controller), sent as a 1-2 px
    // "screen size" (client_resolution) since the room has no message for it. Other guests (the stream
    // server's own page) get a slot after a short wait, as before.
    private final Map<String, Integer> wants = new HashMap<>();
    private final Map<String, Long> firstSeen = new HashMap<>();
    private final Map<String, Long> offlineSince = new HashMap<>(); // seated guests whose phone dropped
    /** Who went from the room and when (uptime ms): "left" is said only after BACK_MS without them. */
    private final Map<String, Long> leftAt = new HashMap<>();
    /** A reconnect within this is no leaving and no joining (the room's own reconnect takes 1.5-3 s; a slow phone more). */
    static final long BACK_MS = 10_000;
    /** How many more seconds a joiner's line waits for its real name while it still has the server's made-up one. */
    private static final int NAME_WAITS = 4;

    /** The stream server's name for someone who said none ("User-402"). */
    static boolean madeUp(String name) { return name != null && name.matches("User-[0-9]+"); }
    private static final long OFFLINE_GRACE_MS = 20_000;
    // Phones that sent back the number from this TV's own code (scannedHere): they sit by this TV, so it doesn't play
    // their voices (their mics would send its sound back as an echo), and only they work its game menu
    private final java.util.Set<String> here = new java.util.HashSet<>();
    private JSONArray lastViewers;
    private final Map<String, Integer> wrongClaims = new HashMap<>(); // host: publicId -> "by the TV" claims that didn't check out
    // every different number said in this room that is not this TV's. A phone by another TV in the game says that
    // TV's (a handful at most); someone guessing ours says many, three a seat, on a new seat each time.
    private final java.util.Set<Integer> wrongNumbers = new java.util.HashSet<>();
    static final int WRONG_NUMBERS_MAX = 16;

    /**
     * Someone in this room is trying numbers: more different wrong ones were said than the TVs of a full game could
     * account for. From then on no further phone is taken as by this TV for this game, whatever seat it sits on, on a
     * host and on a guest's device alike (the three tries a seat were new with each seat, and a guest's device
     * counted none: review 2026-12-26, 10). The phones already taken stay.
     */
    static boolean guessing(int differentWrongNumbers) { return differentWrongNumbers > WRONG_NUMBERS_MAX; }

    // The number that proves "this phone scanned this TV's own QR". It rides in the QR (&tv=NNNN) and comes back
    // as the made-up screen height (width stays 1-3: what is wanted; height 1 = not by the TV). New per app run.
    // 1000..16384: the stream server drops sizes above 16384 (MAX_RESOLUTION_PIXELS in its room.py).
    static final int LOCAL = 1000 + new java.security.SecureRandom().nextInt(15385);

    // Gone back into a game an earlier run of the app started (it closed during it): that run's numbers, from the
    // game's claim note. The phones that scanned its code still carry them, so they still count (as LOCAL does).
    private static volatile int[] kept = new int[0];

    /** The numbers of earlier runs to take too (null: none, a game of this run). At most three, newest last. */
    static void keep(int[] numbers) {
        java.util.List<Integer> l = new java.util.ArrayList<>();
        for (int i = 0; numbers != null && i < numbers.length; i++) {
            int n = numbers[i];
            if (n >= 1000 && n <= 16384 && n != LOCAL && !l.contains(n)) l.add(n);
        }
        while (l.size() > 3) l.remove(0);
        int[] k = new int[l.size()];
        for (int i = 0; i < k.length; i++) k[i] = l.get(i);
        kept = k;
    }

    /** Every number that makes a phone this TV's: the kept ones, then this run's (LOCAL). */
    static int[] numbers() {
        int[] k = kept, out = java.util.Arrays.copyOf(k, k.length + 1);
        out[k.length] = LOCAL;
        return out;
    }

    /** Is n this TV's number (this run's or a kept one)? */
    static boolean isLocal(int n) {
        if (n == LOCAL) return true;
        for (int k : kept) if (k == n) return true;
        return false;
    }

    // What each phone last said it wants (publicId -> "width,height"). A phone says it once, when it joins the room:
    // kept in the claim note, so going back in after the app closed knows again who plays and who sits by the TV.
    private final Map<String, String> marks = new HashMap<>();

    synchronized JSONObject marks() {
        JSONObject o = new JSONObject();
        try { for (Map.Entry<String, String> e : marks.entrySet()) o.put(e.getKey(), e.getValue()); } catch (Exception ignored) { }
        return o;
    }

    /** Going back in: what the phones in this game's room said before (marks() from the claim note). Before start(). */
    synchronized void seed(JSONObject m) {
        if (m == null) return;
        java.util.Iterator<String> it = m.keys();
        while (it.hasNext()) {
            String id = it.next();
            String[] f = m.optString(id).split(",");
            try { if (f.length == 2) marker(id, Integer.parseInt(f[0]), Integer.parseInt(f[1]), false); } catch (Exception ignored) { }
        }
    }

    /** Host: a phone said "by the TV" (any height but 1) with a number that is not this TV's. Counts against it. */
    static boolean wrongClaim(boolean host, int height, int local) { return host && height != 1 && height != local; }

    /**
     * Does this phone sit by this device's own TV? The one rule for both things it decides: only such a phone works
     * this TV's game menu, and only its voice is not played here (its mic would echo this TV's sound back). It has to
     * send back this TV's own number (local); the host also ignores a phone with three wrong tries. A phone by
     * another TV, the host's or a guest's, is not by this one, and a player in the game on their own phone sends no
     * number at all: both are heard. (A guest TV once took any number, and so muted every phone by the host's TV.)
     */
    static boolean scannedHere(boolean host, int height, int local, int wrongSoFar) {
        return height == local && (!host || wrongSoFar < 3);
    }

    /** What goes after "&tv=" in this TV's own phone links. */
    static String localKey() { return String.valueOf(LOCAL); }

    /**
     * People in the room besides this TV: "name · player 2" / "name · watching". A guest's device with several seats
     * (GuestSeats) is one line per seat, "name · player 2" and "name · player 3": each is a player in the game.
     */
    synchronized java.util.List<String> people() {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (Map.Entry<String, String> e : online.entrySet()) {
            java.util.List<Integer> s = seatsOf.get(e.getKey());
            if (s == null || s.isEmpty()) out.add(e.getValue() + " · " + roles.get(e.getKey()));
            else for (int n : s) out.add(e.getValue() + " · player " + n);
        }
        return out;
    }

    /**
     * Someone in the room besides this device takes the game's picture: a watcher, or anyone who said no kind (a guest
     * TV or phone, the stream server's own page). A phone that said it only talks (1) or is a controller (2) takes none
     * (a controller sends STOP_VIDEO; one showing a touch screen is StreamParty's to count).
     */
    synchronized boolean othersTakePicture() {
        for (String id : online.keySet()) if (takesPicture(wants.get(id)) || "watching".equals(roles.get(id))) return true;
        return false;
    }

    // A device with the game's picture (a guest's TV or phone in the app) that chose to watch or to play says so with
    // the same made-up screen size the phone page uses for its kind: width WATCHES "I only watch" (the host takes its
    // seats back and gives it none), width PLAYS "I play" (seated again, at once). One that never chose says nothing
    // and is seated as before. The host's own choice needs no word: it gives its own seats back (OwnSlots.sitOut).
    static final int WATCHES = 4, PLAYS = 5;

    /** Said a kind that holds no player seat: a phone that only talks (1), or a device that watches (WATCHES). */
    static boolean holdsNoSeat(Integer want) { return want != null && (want == 1 || want == WATCHES); }

    /** Does a device that said this kind show the game's picture? One that said none does, and one that watches or plays in the app. */
    static boolean takesPicture(Integer want) { return want == null || want == WATCHES || want == PLAYS; }

    /** The word for someone in the room's list: by its permission, the kind it said, and the player slots it holds. */
    static String roleWord(String permission, Integer want, java.util.List<Integer> held) {
        if ("readonly".equals(permission) || (want != null && want == WATCHES)) return "watching";
        if (want != null && want == 1) return "talking";
        return held != null && !held.isEmpty() ? playerWords(held) : "joined";
    }

    /** The permission the room's last list gave this person ("" when not in it). */
    private String permissionOf(String id) {
        for (int i = 0; lastViewers != null && i < lastViewers.length(); i++) {
            JSONObject v = lastViewers.optJSONObject(i);
            if (v != null && id.equals(v.optString("publicId"))) return v.optString("permission");
        }
        return "";
    }

    /** The room has listed who is in it at least once (any thread). */
    boolean listed() { return listed; }

    /** "player 2", "players 2 and 3", "players 2, 3 and 4". */
    static String playerWords(java.util.List<Integer> seats) {
        if (seats.size() == 1) return "player " + seats.get(0);
        StringBuilder b = new StringBuilder("players ");
        for (int i = 0; i < seats.size(); i++) b.append(i == 0 ? "" : i == seats.size() - 1 ? " and " : ", ").append(seats.get(i));
        return b.toString();
    }

    RoomLink(String streamOrigin, String station, String directHost, String userToken, Events events) {
        this.origin = streamOrigin;
        this.station = station;
        this.route = WsRoute.of(streamOrigin, directHost);
        this.token = userToken;
        this.events = events;
    }

    /** A guest: who it is in the room (its seat's publicId), so it never counts itself among the others. Before start(). */
    void me(String publicId) { me = publicId == null ? "" : publicId; }

    void start() {
        if (stopped) return;
        SelkiesSocket old = socket;
        if (old != null) old.close(); // (one connection at a time: the one before has ended by now)
        socket = new SelkiesSocket(this);
        socket.aliveMs = ALIVE_MS;
        socket.maxMessage = 256 << 10; // a camera frame is under 64 KB: a bigger message is not one of ours
        socket.connect(route, station + "/ws/room?token=" + Uri.encode(token), new String[0]);
    }

    /**
     * The game's stream is asked at another address now (StreamActivity.apiElsewhere: a phone that left home Wi-Fi
     * with a plain-http away address, or came back): the room's next join goes there too, as the stream's next connect
     * does. A room that is up stays until it drops or the network moves (networkMoved). Any thread.
     */
    void moveTo(String streamOrigin) {
        WsRoute r = route;
        if (streamOrigin == null || (r != null && r.origin.equals(streamOrigin))) return;
        route = WsRoute.of(streamOrigin, null);
    }

    void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        if (socket != null) socket.close();
    }

    /**
     * The host ends the game: FRAME_END to the room before it quits ([id 8][0x54][0][word as UTF-8 JSON]), so the
     * guests' apps leave at once instead of taking the drop for a lost connection. Goes ahead of any backlog of media.
     */
    void sayEnding(JSONObject word) {
        SelkiesSocket s = socket;
        if (s == null) return;
        byte[] w = (word == null ? "{}" : word.toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] f = new byte[10 + w.length];
        f[8] = (byte) StreamParty.FRAME_END;
        System.arraycopy(w, 0, f, 10, w.length);
        s.sendBinaryAlways(f);
    }

    /** What the host sent with its FRAME_END (an empty word when it can't be read). */
    static JSONObject endWord(byte[] data, int len) {
        try {
            if (len > 10 && len < 2048) return new JSONObject(new String(data, 10, len - 10, java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
        return new JSONObject();
    }

    /**
     * Who holds a player seat in the game now, besides this device: publicId -> name (not someone watching, nor a phone
     * that only talks). Each state update; the game keeps everyone it saw, and leaves out the phones by its own TV
     * (hereNow) when it names who you played with (StreamParty.met, PlayedWith.seated).
     */
    synchronized Map<String, String> seatedNow() {
        Map<String, String> out = new HashMap<>();
        for (Map.Entry<String, String> e : online.entrySet()) {
            String role = roles.get(e.getKey());
            if (role != null && role.startsWith("player")) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /** The phones by this device's own TV now (publicIds): they play here. */
    synchronized java.util.Set<String> hereNow() { return new java.util.HashSet<>(here); }

    void chat(String text) {
        if (socket == null || text == null || text.trim().isEmpty()) return;
        try {
            synchronized (sent) {
                sent.addLast(text.trim());
                while (sent.size() > 8) sent.removeFirst();
            }
            socket.sendText(new JSONObject().put("action", "send_chat_message").put("message", text.trim()).toString());
        } catch (Exception ignored) { }
    }

    // ---- socket ------------------------------------------------------------------------------------

    /**
     * The room is kept alive by pings both ways (the server's every 20 s, ours every PING_MS): nothing for ALIVE_MS is a
     * dead room, joined again (a half-open one stayed "connected" for minutes while the host saw us gone).
     */
    static final int ALIVE_MS = 45_000, PING_MS = 15_000;
    private final Runnable pinger = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            SelkiesSocket s = socket;
            if (s != null) s.ping();
            main.postDelayed(this, PING_MS);
        }
    };

    @Override public void onOpen(String protocol) {
        retries = 0;
        WsRoute r = route;
        if (r != null) r.opened();
        main.post(() -> { main.removeCallbacks(pinger); if (!stopped) main.postDelayed(pinger, PING_MS); });
        events.roomOpen();
    }

    @Override public void onBinary(byte[] data, int len) { // others' mic / webcam
        if (fromMe(data, len, myMedia)) return;
        if (len >= 9 && (data[8] & 0xFF) == StreamParty.FRAME_KEY) { // an ask for a full picture: ours, or not for us
            if (keyAskFor(data, len, myMedia)) events.keyframeWanted();
            return;
        }
        if (len >= 9 && (data[8] & 0xFF) == StreamParty.FRAME_SEAT) { seatWord(data, len); return; } // seats for a guest's players
        if (len >= 9 && (data[8] & 0xFF) == StreamParty.FRAME_END) { // the host ends the game (the server stamps who sent it)
            if (!fromMe(data, len, hostMedia)) return; // only the controller's word counts
            final JSONObject word = endWord(data, len);
            main.post(() -> events.hostEnds(word));
            return;
        }
        events.mediaFrame(data, len);
    }

    @Override
    public void onClosed(String why) {
        if (stopped) return;
        // the stream server restarts or Wi-Fi blinks: come back (the stream itself reconnects separately)
        long wait = Math.min(15_000, 1500L << Math.min(retries++, 4));
        events.log("Stream room: the connection dropped (" + why + "), joining again in " + wait / 1000.0 + " s");
        main.postDelayed(again, wait);
    }

    /**
     * The game's stream moved to another network (StreamActivity: a phone's Wi-Fi to mobile data, or back): the room
     * joins again now on the new default, without its back-off. always false (the stream was between tries): a room
     * that is up stays. Others see this device leave and come back within OFFLINE_GRACE_MS, as after a Wi-Fi blink.
     */
    void networkMoved(String to, boolean always) {
        main.post(() -> {
            if (stopped) return;
            SelkiesSocket s = socket;
            if (!always && s != null && s.isOpen()) return;
            main.removeCallbacks(again);
            retries = 0;
            events.log("Stream room: the network changed to " + to + ", joining again now");
            { WsRoute w = route; if (w != null) w.networkChanged("mobile data".equals(to)); }
            start(); // (it closes the old socket as its owner: no onClosed, no second join)
        });
    }

    @Override
    public void onText(String text) {
        JSONObject m;
        try { m = new JSONObject(text); } catch (Exception e) { return; }
        String type = m.optString("type");
        if ("state_update".equals(type)) {
            JSONArray v = m.optJSONArray("viewers");
            people(v);
            listed = true;
            if (v != null) events.viewers(v);
        }
        else if ("keyframe_request".equals(type)) events.keyframeWanted();
        else if ("resolution_update".equals(type) && m.optInt("width") >= 1 && m.optInt("width") <= PLAYS && m.optInt("height") >= 1) {
            String id = m.optString("public_id");
            if (id.isEmpty()) return;
            synchronized (this) { marker(id, m.optInt("width"), m.optInt("height"), true); }
            events.marksChanged();
        }
        else if ("session_ended".equals(type)) main.post(events::sessionEnded);
        else if ("chat_message".equals(type)) {
            String from = RommApi.str(m, "username", RommApi.str(m, "sender", "Someone"));
            String msg = RommApi.str(m, "message", RommApi.str(m, "text"));
            if (fromServer(RommApi.str(m, "sender"), RommApi.str(m, "senderPublicId"), RommApi.str(m, "messageId"))) {
                events.log("Room: the stream server's own line, not shown: " + serverLineForLog(msg));
                return;
            }
            // the room sends our own messages back (phone chat goes out under the TV's name): already shown
            String ours = events.isHost() ? myId : me;
            synchronized (sent) { if (ownLine(RommApi.str(m, "senderPublicId"), ours, sent, msg)) return; }
            if (!msg.isEmpty()) main.post(() -> events.onChat(from, msg));
        }
    }

    /**
     * Is this chat line our own, sent back by the room (already shown here)? By who sent it: the seat-stamped
     * senderPublicId against ours (ours: the room's line for this device, once its list showed it). Only while
     * either isn't known, by its words among the last ones we sent (sent: newest last). Its words alone dropped a
     * friend's "gg" whenever ours had the same words and the room never sent ours back (it was down), or theirs came
     * first. Taken from sent either way, so a line of ours the room did send back leaves nothing behind.
     */
    static boolean ownLine(String senderPublicId, String ours, java.util.List<String> sent, String msg) {
        boolean known = senderPublicId != null && !senderPublicId.isEmpty() && ours != null && !ours.isEmpty();
        if (!known) return sent.remove(msg);
        if (!senderPublicId.equals(ours)) return false;
        sent.remove(msg);
        return true;
    }

    /**
     * A chat line the stream server writes itself, not a person: as a game exits, its "Broker" tells the room
     * "Session ended. Dumped 3 save file(s), 81920 bytes; saves uploaded. State saved: True." and the host's seat where
     * the archive went. Nothing in it is for a player (the game's end is told by the host's word and session_ended,
     * the save by RomM's answer to the host), so it never becomes a chat line or a strip; the event log keeps it.
     * A person's line always carries the seat-stamped senderPublicId; the server's has none and a "broker-" message id.
     */
    static boolean fromServer(String sender, String senderPublicId, String messageId) {
        if (messageId != null && messageId.startsWith("broker-")) return true;
        return (senderPublicId == null || senderPublicId.isEmpty()) && "Broker".equalsIgnoreCase(sender);
    }

    /**
     * The server's line as the event log keeps it: its words up to the first address (the host's copy names the
     * upload URL or a path on the seat, which the log never needs).
     */
    static String serverLineForLog(String msg) {
        if (msg == null) return "";
        int cut = msg.length();
        for (String s : new String[]{"http://", "https://", " /"}) { int i = msg.indexOf(s); if (i >= 0) cut = Math.min(cut, i); }
        String t = msg.substring(0, cut).trim();
        return cut < msg.length() ? t + " ..." : t;
    }

    /**
     * The slot a guest is given (0: none free): the lowest nobody plays on (taken: every slot of this TV's while a
     * controller or phone plays here, other guests' slots, and the ones being given). A TV with only its remote plays
     * on none (the remote is no player), so a guest takes its player 1, by this TV or elsewhere: a one-player game is
     * then the guest's to play, and a party's seats are what its screen says (the host watches, the friend is player
     * 1). The TV asks for a seat when someone picks up a controller here (the next free one), and for its own again
     * when nobody in the room holds player 1 (StreamInput.seatMap, OWN_SEAT). From 2026-12-10 to 12-11 a guest
     * elsewhere was kept off the TV's seat, and with a remote-only host nobody was player 1 (the owner's call to undo).
     */
    static int guestSlot(java.util.Set<Integer> taken) {
        for (int s = 1; s <= PadBridge.SLOTS; s++) if (!taken.contains(s)) return s;
        return 0;
    }

    /**
     * The host hands each guest player (an invite's participant seat, online, no slot yet) the next free player
     * slot, as the stream server's own page does when the host drags a gamepad onto them. Slots this TV's
     * controllers and phones use, and other guests' slots, are skipped (guestSlot). A guest with no free slot just
     * watches.
     */
    private void seatGuests(JSONArray viewers) {
        java.util.Set<Integer> taken = new java.util.HashSet<>(events.localSlots());
        if (claimingNow() > 0) taken.add(claiming); // (being given to our own connection for a player here)
        java.util.Set<Integer> guests = new java.util.HashSet<>();
        long now = android.os.SystemClock.uptimeMillis();
        boolean recheck = false;
        for (int i = 0; i < viewers.length(); i++) {
            JSONObject v = viewers.optJSONObject(i);
            java.util.List<Integer> held = slotsOf(v); // (a guest's device may hold several: GuestSeats)
            if (v == null || "controller".equals(v.optString("permission")) || held.isEmpty()) continue;
            String id = v.optString("publicId");
            Integer w = wants.get(id);
            if (holdsNoSeat(w) && !"".equals(id)) { // moved to talking, or to watching: give the controller back
                send(new JSONObject(), id, -1);
                seated.remove(id);
                continue;
            }
            if (!v.optBoolean("online") && !id.isEmpty()) {
                // a phone that dropped keeps its place for a moment (Wi-Fi blink, screen lock), then the slot is
                // free again: otherwise a few reconnects, each a new seat, would use up all four players
                Long since = offlineSince.get(id);
                if (since == null) { offlineSince.put(id, now); recheck = true; }
                else if (now - since >= OFFLINE_GRACE_MS) {
                    send(new JSONObject(), id, -1);
                    seated.remove(id);
                    offlineSince.remove(id);
                    continue;
                } else recheck = true;
            } else offlineSince.remove(id);
            taken.addAll(held);
            guests.addAll(held); // (offline in its grace too: the seat counts as freed only when it leaves the list)
        }
        taken.addAll(given.givingNow(now)); // (being given to a guest's device for one more player there)
        taken.addAll(firstSeatsNow(now));   // (a first seat sent a moment ago that the room hasn't listed yet)
        if (recheck) main.postDelayed(() -> { synchronized (RoomLink.this) { if (lastViewers != null && !stopped) seatGuests(lastViewers); } }, OFFLINE_GRACE_MS + 500);
        boolean later = false;
        for (int i = 0; i < viewers.length(); i++) {
            JSONObject v = viewers.optJSONObject(i);
            if (v == null || !v.optBoolean("online") || !"participant".equals(v.optString("permission")) || !slotsOf(v).isEmpty()) continue;
            String id = v.optString("publicId");
            if (id.isEmpty()) continue;
            if (!firstSeen.containsKey(id)) firstSeen.put(id, now);
            Integer w = wants.get(id);
            if (holdsNoSeat(w)) continue; // talk only, or watching
            if (w == null) {
                // the stream server's own page says nothing; ours says what it wants right after joining
                long seen = firstSeen.get(id);
                if (now - seen < 1500) { later = true; continue; }
                if (seated.contains(id)) continue; // that page's guest was given a slot once; the host's choice since
            }
            // sent its first seat a moment ago and the room's list doesn't show it yet: not a second one. A phone's
            // words (what it wants, the TV it sits by) each run this again on the old list, and with the seat just
            // sent counted as taken the phone got the next one too: "players 2 and 3", and the phone page, which
            // reads one seat, stood on "Waiting" (Game.com, whose pad asks for the keyboard with a second word)
            if (firstSeatPending(firstSeatOf.get(id), now, CLAIM_MS)) { later = true; continue; }
            int slot = guestSlot(taken);
            if (slot == 0) {
                // asked to play (PLAYS) and every seat is held: told once per ask, so its screen can say so and go on watching
                if (w != null && w == PLAYS && noneTold.add(id)) {
                    String mid = v.isNull("mediaId") ? "" : v.optString("mediaId");
                    SelkiesSocket sock = socket;
                    if (sock != null && !mid.isEmpty()) sock.sendBinary(seatFrame(SEAT_NONE, 0, mid));
                    events.log("Room: no player seat free for " + RommApi.str(v, "username", "a guest") + ", who asked to play");
                }
                continue;
            }
            taken.add(slot);
            guests.add(slot);
            seated.add(id);
            firstSeats.put(slot, now);
            firstSeatOf.put(id, now);
            send(v, id, slot);
        }
        events.guestSlots(guests);
        if (later) main.postDelayed(() -> { synchronized (RoomLink.this) { if (lastViewers != null) seatGuests(lastViewers); } }, 1600);
    }

    /**
     * Host: first seats just sent to guests (slot -> when), kept CLAIM_MS: until the room's list shows them, neither
     * our own connection (claimOwn) nor a guest's ask for one more (SEAT_ASK) is given the same slot.
     */
    private final java.util.Map<Integer, Long> firstSeats = new java.util.HashMap<>();

    /** Host: who was just sent a first seat (publicId -> when), kept CLAIM_MS like firstSeats: nobody is sent two. */
    private final java.util.Map<String, Long> firstSeatOf = new java.util.HashMap<>();

    /** Host: who asked to play (PLAYS) and was told there is no seat; forgotten when they say a kind again or leave. */
    private final java.util.Set<String> noneTold = new java.util.HashSet<>();

    /** Was this guest sent a first seat less than `ms` ago (sentAt null: never)? Plain logic (unit-tested). */
    static boolean firstSeatPending(Long sentAt, long now, long ms) { return sentAt != null && now - sentAt < ms; }

    private java.util.Set<Integer> firstSeatsNow(long now) {
        for (java.util.Iterator<Long> it = firstSeats.values().iterator(); it.hasNext(); ) if (now - it.next() >= CLAIM_MS) it.remove();
        for (java.util.Iterator<Long> it = firstSeatOf.values().iterator(); it.hasNext(); ) if (now - it.next() >= CLAIM_MS) it.remove();
        return new java.util.HashSet<>(firstSeats.keySet());
    }

    /** Host: the slot our own connection was last asked to take (claimOwn), until the room lists it or CLAIM_MS pass. */
    private int claiming;
    private long claimingAt;
    private static final long CLAIM_MS = 5_000;

    /** The slot being given to our own connection now, else 0 (never handed to a guest meanwhile). */
    private int claimingNow() {
        return claiming > 0 && android.os.SystemClock.uptimeMillis() - claimingAt < CLAIM_MS ? claiming : 0;
    }

    /** A room line's gamepad slots (1-based): the server keeps none (null), one (a number) or several (a list). */
    static java.util.List<Integer> slotsOf(JSONObject v) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        Object s = v == null || v.isNull("slot") ? null : v.opt("slot");
        if (s instanceof Number) out.add(((Number) s).intValue());
        else if (s instanceof JSONArray) for (int i = 0; i < ((JSONArray) s).length(); i++) out.add(((JSONArray) s).optInt(i));
        return out;
    }

    /**
     * Host: one more gamepad slot for our own connection, for a player here (OwnSlots): `assign_slot` with our own
     * publicId (the controller line's) and the lowest slot nobody in the room holds. On this server assign_slot adds a
     * slot beside those held (and takes it from whoever held it, so only a free one is asked for); the stream socket
     * then says ROLE_UPDATE with the new list. Returns the slot asked for, 0 when every slot is taken, -1 when it can't
     * be asked now (the room isn't open or hasn't listed us yet). Never on a guest.
     */
    synchronized int claimOwn() {
        SelkiesSocket s = socket;
        String id = myId;
        if (stopped || !events.isHost() || s == null || !s.isOpen() || id == null || id.isEmpty() || lastViewers == null) return -1;
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        for (int i = 0; i < lastViewers.length(); i++) {
            JSONObject v = lastViewers.optJSONObject(i);
            // (ours too; not a guest's who moved to talking or watching: its seats were just taken back, the list is
            // only late. Counted, the host alone in its game asked for player 2 and nobody was player 1)
            if (v != null && !holdsNoSeat(wants.get(v.optString("publicId")))) taken.addAll(slotsOf(v));
        }
        taken.addAll(given.givingNow(android.os.SystemClock.uptimeMillis())); // (being given to a guest's device)
        taken.addAll(firstSeatsNow(android.os.SystemClock.uptimeMillis())); // (a guest's first seat, sent and not listed yet)
        int slot = OwnSlots.next(taken, claimingNow()); // (an ask not answered yet is sent again, never a second slot)
        if (slot == 0) return 0;
        try {
            s.sendText(new JSONObject().put("action", "assign_slot").put("viewer_public_id", id).put("slot", slot).toString());
        } catch (Exception e) {
            return -1;
        }
        claiming = slot;
        claimingAt = android.os.SystemClock.uptimeMillis();
        return slot;
    }

    /** Host: gives a slot of our own connection back (`release_slot`); we keep the others. False when not sent. */
    synchronized boolean releaseOwn(int slot) {
        SelkiesSocket s = socket;
        if (stopped || !events.isHost() || s == null || !s.isOpen() || slot < 1) return false;
        try {
            s.sendText(new JSONObject().put("action", "release_slot").put("slot", slot).toString());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---- a guest's device with more players than seats (FRAME_SEAT) -----------------------------------------------
    //
    // Only the host (the room's controller) may give or take a gamepad slot, so a guest's TV or phone asks it over the
    // room: [8 id the server stamps][FRAME_SEAT][op][slot][for: a media id, 8 bytes, only in SEAT_NONE]. The host gives
    // one with assign_slot and the guest's publicId (its stream socket's ROLE_UPDATE names the longer list), or answers
    // SEAT_NONE to that guest alone. The host knows who asked by the media id the server stamped (state_update's
    // mediaId), never by anything written in the frame. Older apps, the phone page and RomM's web player skip the type:
    // a host that never answers leaves the guest's extra player waiting (OwnSlots.TRIES).

    static final int SEAT_ASK = 1, SEAT_GIVE_BACK = 2, SEAT_NONE = 3;
    /** Host: the slots it is giving guests' devices (GuestSeats). */
    private final GuestSeats given = new GuestSeats();

    /** [8 bytes id the server stamps][FRAME_SEAT][op][slot] and, for SEAT_NONE, the media id of the guest it answers. */
    static byte[] seatFrame(int op, int slot, String forMedia) {
        boolean to = forMedia != null && forMedia.length() == 8;
        byte[] f = new byte[to ? 19 : 11];
        f[8] = (byte) StreamParty.FRAME_SEAT;
        f[9] = (byte) op;
        f[10] = (byte) slot;
        if (to) for (int i = 0; i < 8; i++) f[11 + i] = (byte) forMedia.charAt(i);
        return f;
    }

    /** Is this SEAT_NONE for the device whose media id is myMedia? */
    static boolean seatNoneFor(byte[] data, int len, String myMedia) {
        if (len < 19 || (data[9] & 0xFF) != SEAT_NONE || myMedia == null || myMedia.length() != 8) return false;
        for (int i = 0; i < 8; i++) if (data[11 + i] != (byte) myMedia.charAt(i)) return false;
        return true;
    }

    /**
     * Guest: asks the host for one more gamepad slot for a player here (OwnSlots: one ask at a time). Returns 1 when it
     * went out (the host's assign_slot brings ROLE_UPDATE, or it answers SEAT_NONE), -1 when it can't be asked now (the
     * room isn't open, or the host isn't in it).
     */
    synchronized int askSeat() {
        SelkiesSocket s = socket;
        if (stopped || events.isHost() || s == null || !s.isOpen() || hostMedia.isEmpty()) return -1;
        return s.sendBinary(seatFrame(SEAT_ASK, 0, null)) ? 1 : -1;
    }

    /** Guest: asks the host to take back a slot no player here uses (it keeps the others). False when not sent. */
    synchronized boolean giveBack(int slot) {
        SelkiesSocket s = socket;
        if (stopped || events.isHost() || s == null || !s.isOpen() || hostMedia.isEmpty() || slot < 1) return false;
        return s.sendBinary(seatFrame(SEAT_GIVE_BACK, slot, null));
    }

    /** A FRAME_SEAT from the room: a guest's ask (the host), or the host's "none" (a guest). */
    private void seatWord(byte[] data, int len) {
        if (len < 11) return;
        if (!events.isHost()) {
            if (fromMe(data, len, hostMedia) && seatNoneFor(data, len, myMedia)) events.seatRefused();
            return;
        }
        synchronized (this) { seatAsk(data, len); }
    }

    /** Host: a guest's device asks for one more slot, or gives one back. Its line is found by the media id the server stamped. */
    private void seatAsk(byte[] data, int len) {
        int op = data[9] & 0xFF, slot = data[10] & 0xFF;
        SelkiesSocket sock = socket;
        if (lastViewers == null || sock == null || stopped) return;
        JSONObject who = null;
        for (int i = 0; i < lastViewers.length() && who == null; i++) {
            JSONObject v = lastViewers.optJSONObject(i);
            String mid = v == null || v.isNull("mediaId") ? "" : v.optString("mediaId");
            if (!mid.isEmpty() && fromMe(data, len, mid)) who = v;
        }
        if (who == null || "controller".equals(who.optString("permission"))) return;
        String id = who.optString("publicId"), name = RommApi.str(who, "username", "A guest");
        java.util.List<Integer> held = slotsOf(who);
        Integer w = wants.get(id);
        if (id.isEmpty() || !who.optBoolean("online") || !"participant".equals(who.optString("permission")) || holdsNoSeat(w)) {
            events.log("Room: " + name + " asked about a player seat, but isn't a player here: ignored");
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        try {
            if (op == SEAT_ASK) {
                if (held.isEmpty()) return; // its first seat is seatGuests' (each state update)
                java.util.Set<Integer> taken = new java.util.HashSet<>(events.localSlots());
                for (int i = 0; i < lastViewers.length(); i++) taken.addAll(slotsOf(lastViewers.optJSONObject(i)));
                if (claimingNow() > 0) taken.add(claiming); // (being given to our own connection)
                taken.addAll(firstSeatsNow(now)); // (another guest's first seat, sent and not listed yet)
                int most = events.mostPlayers();
                int before = given.givingTo(id, now);
                int s = given.ask(id, held, taken, most, now);
                if (s > 0) {
                    sock.sendText(new JSONObject().put("action", "assign_slot").put("viewer_public_id", id).put("slot", s).toString());
                    if (s == before) return; // (the same ask again: the room's list hasn't shown it yet)
                    events.log("Room: gave " + name + " one more player seat, player " + s + " (" + name + " holds " + held + ")");
                    final int added = s;
                    main.post(() -> events.guestAdded(name, added));
                    return;
                }
                java.util.Set<Integer> busy = new java.util.HashSet<>(taken);
                busy.addAll(given.givingNow(now));
                events.log("Room: no player seat for one more player with " + name + " (" + GuestSeats.noneWhy(busy, most) + ")");
                String mid = who.isNull("mediaId") ? "" : who.optString("mediaId");
                sock.sendBinary(seatFrame(SEAT_NONE, 0, mid));
            } else if (op == SEAT_GIVE_BACK) {
                if (!GuestSeats.mayGiveBack(held, slot)) {
                    events.log("Room: " + name + " gave back player " + slot + ", which isn't one of its spare seats " + held + ": ignored");
                    return;
                }
                sock.sendText(new JSONObject().put("action", "release_slot").put("slot", slot).toString());
                events.log("Room: " + name + " gave player " + slot + " back (its player there left)");
            }
        } catch (Exception e) {
            events.log("Room: couldn't answer " + name + "'s seat ask (" + e + ")");
        }
    }

    /** What a phone wants (width) and whether it is by this TV (height): said now (live), or before (seed). */
    private void marker(String id, int w, int h, boolean live) {
        marks.put(id, w + "," + h);
        // "By the TV" is proven with the number from this TV's own code (LOCAL, or a kept one; a controller phone
        // by a TV: any TV's): saying so is not enough. Three wrong tries and the host ignores that guest's claims.
        // (not ours: -1, which no phone sends; LOCAL would be a controller phone's own run number, not its TV's)
        int mine = events.ourTv(h) ? h : -1;
        if (live && wrongClaim(events.isHost(), h, mine)) {
            Integer n = wrongClaims.get(id);
            wrongClaims.put(id, n == null ? 1 : n + 1);
        }
        if (live && h != 1 && h != mine && wrongNumbers.size() <= WRONG_NUMBERS_MAX) {
            wrongNumbers.add(h);
            if (guessing(wrongNumbers.size())) events.log("Room: more than " + WRONG_NUMBERS_MAX + " different TV numbers were tried here: "
                    + "no more phones are taken as by this TV for this game");
        }
        Integer wrong = wrongClaims.get(id);
        boolean byUs = scannedHere(events.isHost(), h, mine, wrong == null ? 0 : wrong)
                && (here.contains(id) || !guessing(wrongNumbers.size()));
        // 3 = a controller whose touch pad has keyboard keys or a mouse: that phone gets the stream's
        // keyboard and mouse (one holder; the server takes it back when the phone leaves, and keeps it meanwhile)
        if (w == 3 && events.isHost()) {
            // only for a phone that scanned this TV's own code, and only where the pad needs it:
            // the keyboard and mouse reach the whole emulator, not just the game
            if (live && byUs && events.padHasKeys()) {
                try { socket.sendText(new JSONObject().put("action", "assign_mk").put("public_id", id).toString()); }
                catch (Exception e) { events.log("Room: couldn't give the keyboard and mouse to " + id + " (" + e + ")"); }
            }
            w = 2;
        }
        wants.put(id, w);
        if (live) noneTold.remove(id); // (a new word is a new ask)
        // the lists say it from now, not from the room's next list: "is watching" for someone who joined to watch
        if (online.containsKey(id)) roles.put(id, roleWord(permissionOf(id), w, seatsOf.get(id)));
        if (byUs) here.add(id); else here.remove(id);
        String who = online.containsKey(id) ? online.get(id) : "a phone (" + id + ")";
        events.log("Room: " + who + " said " + marks.get(id) + (live ? "" : " (before)") + ": "
                + (byUs ? "by the TV here, voice not played here" : h == 1 ? "by no TV, heard"
                : h == mine ? "this TV's number, ignored after three wrong ones, heard" : "by another TV, heard"));
        if (lastViewers != null) mediaPeople(lastViewers);
        if (events.isHost() && lastViewers != null) seatGuests(lastViewers);
    }

    /**
     * Is this line of the room's list ourselves? The controller is this device when it hosts; a guest (a guest TV, a
     * phone with the picture, a phone as a controller) knows its line by its seat's publicId (me; "" when not known:
     * then none, and a guest hears the host's controller line like anyone's).
     */
    static boolean isMe(boolean host, String me, String permission, String publicId) {
        if (host) return "controller".equals(permission);
        return me != null && !me.isEmpty() && me.equals(publicId);
    }

    /** A frame the room stamped with our own media id (the room doesn't send ours back, but never play ourselves). */
    static boolean fromMe(byte[] data, int len, String myMedia) {
        if (myMedia == null || myMedia.length() != 8 || len < 8) return false;
        for (int i = 0; i < 8; i++) if (data[i] != (byte) myMedia.charAt(i)) return false;
        return true;
    }

    private void mediaPeople(JSONArray viewers) {
        Map<String, RoomMedia.Person> out = new HashMap<>();
        java.util.Set<Integer> seatedHere = new java.util.HashSet<>();
        String mine = "";
        for (int i = 0; i < viewers.length(); i++) {
            JSONObject v = viewers.optJSONObject(i);
            if (v == null || !v.optBoolean("online")) continue;
            String mid = v.isNull("mediaId") ? "" : v.optString("mediaId");
            String pid = v.optString("publicId");
            // never ourselves among the others; a guest TV hears the host too
            if (isMe(events.isHost(), me, v.optString("permission"), pid)) { mine = mid; continue; }
            if (here.contains(pid)) seatedHere.addAll(slotsOf(v));
            if (mid.isEmpty()) continue;
            out.put(mid, new RoomMedia.Person(RommApi.str(v, "username", "Someone"), here.contains(pid)));
        }
        myMedia = mine;
        events.mediaPeople(out);
        events.seatedHere(seatedHere);
    }

    private void send(JSONObject v, String id, int slot) {
        try {
            socket.sendText(new JSONObject().put("action", "assign_slot").put("viewer_public_id", id)
                    .put("slot", slot > 0 ? (Object) slot : JSONObject.NULL).toString());
            if (slot <= 0) return;
            // a guest who was already here (moved from talking to playing) or a late seat: say so
            Long seen = firstSeen.get(id);
            if (seen != null && android.os.SystemClock.uptimeMillis() - seen < 4000) return; // the join notice says it
            String line = RommApi.str(v, "username", "A guest") + " is player " + slot;
            main.post(() -> events.onPeople(line));
        } catch (Exception e) {
            events.log("Room: couldn't seat " + id + " as player " + slot + " (" + e + ")");
        }
    }

    private void people(JSONArray viewers) {
        boolean gone;
        synchronized (this) { gone = peopleNow(viewers); }
        if (gone) events.marksChanged();
    }

    /** True when a phone that had said what it wants left (its mark went). */
    private synchronized boolean peopleNow(JSONArray viewers) {
        boolean gone = false;
        if (viewers == null) return false;
        Map<String, String> now = new HashMap<>();
        Map<String, String> what = new HashMap<>();
        Map<String, java.util.List<Integer>> seatsNowOf = new HashMap<>();
        int seatsNow = 0;
        for (int i = 0; i < viewers.length(); i++) {
            JSONObject v = viewers.optJSONObject(i);
            if (v == null || !v.optBoolean("online")) continue;
            String id = v.optString("publicId");
            String perm = v.optString("permission");
            if ("controller".equals(perm)) { // that's this TV (a guest: the host)
                myId = id;
                hostMedia = v.isNull("mediaId") ? "" : v.optString("mediaId");
                seatsNow += slotsOf(v).size();
                continue;
            }
            if (isMe(false, me, perm, id)) continue; // a guest's own line: never among the others, nor told it joined
            now.put(id, RommApi.str(v, "username", "Someone"));
            Integer w = wants.get(id);
            java.util.List<Integer> held = slotsOf(v);
            what.put(id, roleWord(perm, w, held));
            seatsNowOf.put(id, held);
            seatsNow += held.size();
        }
        long at = android.os.SystemClock.uptimeMillis();
        for (Map.Entry<String, String> e : now.entrySet()) {
            if (!online.containsKey(e.getKey())) {
                events.keyframeWanted(); // someone new: they need a full camera picture to start from
                final String id = e.getKey();
                Long left = leftAt.remove(id);
                if (left != null && at - left < BACK_MS) continue; // a connection that blinked: they never really left
                // a moment later: Yosemite Arcade's phone page sends its name (and talk / play) right after joining
                main.postDelayed(new Runnable() {
                    int waits;
                    @Override public void run() {
                        String name, role;
                        synchronized (RoomLink.this) { name = online.get(id); role = roles.get(id); }
                        if (name == null) return;
                        // still the stream server's made-up name ("User-402"): the real one is on its way, a little longer
                        if (madeUp(name) && waits++ < NAME_WAITS) { main.postDelayed(this, 1000); return; }
                        events.onPeople(name + ("watching".equals(role) ? " is watching" : "talking".equals(role) ? " joined to talk"
                                : role != null && role.startsWith("player") ? " joined as " + role : " joined"));
                    }
                }, 1800);
            }
        }
        for (Map.Entry<String, String> e : online.entrySet()) {
            if (!now.containsKey(e.getKey())) {
                // said only when they stay gone: a guest whose Wi-Fi blinks is back within seconds, never "left" and "joined"
                final String id = e.getKey(), line = e.getValue() + " left";
                final Long stamp = at;
                leftAt.put(id, stamp);
                main.postDelayed(() -> {
                    synchronized (RoomLink.this) {
                        if (online.containsKey(id) || !stamp.equals(leftAt.get(id))) return;
                        leftAt.remove(id);
                    }
                    events.onPeople(line);
                }, BACK_MS);
                // gone: what they asked for goes too (a returning guest starts fresh and is seated again)
                wants.remove(e.getKey()); firstSeen.remove(e.getKey()); here.remove(e.getKey()); given.gone(e.getKey());
                noneTold.remove(e.getKey());
                if (marks.remove(e.getKey()) != null) gone = true;
                if (!offlineSince.containsKey(e.getKey())) seated.remove(e.getKey());
            }
        }
        lastViewers = viewers;
        mediaPeople(viewers);
        if (events.isHost()) seatGuests(viewers);
        online.clear();
        online.putAll(now);
        roles.clear();
        roles.putAll(what);
        seatsOf.clear();
        seatsOf.putAll(seatsNowOf);
        // a guest: a seat came free (someone left or gave one back): a player here waiting for one may ask again
        if (!events.isHost() && seatsHeld >= 0 && seatsNow < seatsHeld) events.seatsFreed();
        seatsHeld = seatsNow;
        return gone;
    }
}
