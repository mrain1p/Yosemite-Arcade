package com.yosemite.arcade;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

/**
 * This phone as a controller in a game on a TV (no picture, but for a DS or 3DS's lower screen while its Touch is on:
 * {@link #picture}, PadScreen): a player seat of its own on the stream server, taken
 * the way the phone page's direct mode takes one (phone.html). The invite from the TV's code gives a seat token; the
 * room (names, chat, voices and cameras, the TV's menu frames) and the stream socket (this seat's gamepad only, the
 * picture stopped) open with it, and the host's {@link RoomLink} hands it the next free player number. The stream
 * connection is a {@link SeatLink}. (A second player on the TV itself needs no seat of its own: the TV's connection
 * takes one more slot, {@link StreamInput}.)
 *
 * Connection: the stream socket comes back after 1, 2, 4, 8, then 15 s. When it fails twice, or closes within 5 s
 * of opening, the seat itself is asked for: a real refusal (401 / 403 / 404 / 409) means the seat is gone, and a
 * new one is taken with the same invite; no answer at all means no network, and it keeps waiting. Two minutes
 * without a connection end it. Rule 10: guest messages only, and only the gamepad index the server gave.
 */
final class PadSeat implements PadConn {

    /** What happens to the seat. On the main thread unless it says otherwise. */
    interface Listener {
        /** The stream's gamepad index this phone drives now (player = index + 1); -1 = no player seat (yet). */
        void seated(int index);
        /** A line about who came, left or got a seat. */
        void people(String text);
        void chat(String from, String text);
        /** The TV's game menu opened or closed (while open, presses go to the TV: {@link #padFrame}). */
        void tvMenu(boolean open);
        /** The stream connection is up (seat known) or down (trying again). */
        void connection(boolean up);
        /** The game buzzes this player's controller. */
        void rumble(int ms);
        /** After this phone asked for keys and mouse (a key or the mouse touched): they are its now, or another phone's. */
        void keys(boolean mine);
        /** The seat is over for good (the game ended, the code is refused, the connection is lost): why, for the player. */
        void ended(String why);
        /** The TV's Wi-Fi only (PadLan): between games (true) the face stays and the number is kept; false: a game runs. */
        default void lobby(boolean waiting) { }
        /** The TV's Wi-Fi only (PadLan): a (new) game started on the TV: its console's slug, the game, the console. */
        default void game(String slug, String game, String console) { }
        /** Who's in the room by media id, for RoomMedia (any thread). */
        default void mediaPeople(Map<String, RoomMedia.Person> people) { }
        /** Someone's voice or camera frame, for RoomMedia (the room's reader thread; the buffer is reused). */
        default void mediaFrame(byte[] data, int len) { }
        /** Someone (new) wants a full camera picture from us, for LocalMedia (any thread). */
        default void keyframeWanted() { }
        /** The room is (again) open: say our mic and camera state, for LocalMedia (any thread). */
        default void roomOpen() { }
        /** The TV said it touches for this phone (PadConn.tvTouches): the console's touch screen may show here. */
        default void tvTouches() { }
    }

    /** Where the game's picture goes while this phone shows it (PadScreen). On the stream's reading thread; the buffer is reused. */
    interface Picture { void frame(byte[] d, int len); }

    /** How long the seat waits for a connection before it gives up. */
    static final long LOST_MS = 120_000;
    private static final long[] AGAIN_MS = {1000, 2000, 4000, 8000, 15_000};

    private final android.content.Context app;
    private final PadLink link;
    private final String name, host;
    private final Listener l;
    private final Handler main = new Handler(Looper.getMainLooper());

    // the seat (main thread, except where volatile)
    private volatile String token, me = "";
    private volatile RoomLink room;
    /** The stream socket (this seat's gamepad): one connection at a time, a replaced one's events never come. */
    private final SeatLink conn;
    private volatile StreamInput input;
    private volatile int idx = -1;
    private volatile boolean stopped, wantKeys, hasKeys;
    private boolean up, checking, ended;
    private int fails;
    /** The game's picture goes here while this phone shows the console's touch screen (PadScreen); null: none comes. */
    private volatile Picture picture;
    /** The TV said it touches for this phone (FRAME_SCREEN, op 2): kept for this seat's life. */
    private volatile boolean tvTouches;
    /** Main thread: beats since the last FRAME_SCREEN, and how often the TV was asked without an answer since the room opened. */
    private int screenBeats, screenAsks;
    /** The TV is asked this often after the room opens (a guest's TV never answers: this phone's Touch then stays as it was). */
    private static final int SCREEN_ASKS = 5;
    private long openedAt, downSince;
    /** From the seat context: the game's name and the host's name ("" when not said). */
    volatile String gameName = "", hostName = "";

    /**
     * name: what the host and friends see (at most 25 characters go out). The host's device word in the player's
     * messages is the code's (d=), "TV" when it doesn't say (as the phone page does).
     */
    PadSeat(android.content.Context c, PadLink link, String name, Listener l) {
        this.app = c.getApplicationContext();
        this.link = link;
        this.name = name == null || name.trim().isEmpty() ? "Phone" : name.trim();
        this.host = link.dev.isEmpty() ? "TV" : link.dev;
        this.l = l;
        this.conn = new SeatLink(WsRoute.of(link.origin, null), link.station, seatEvents);
    }

    // ---- taking the seat -----------------------------------------------------------------------------

    /** Takes the seat and connects. Network: call it off the main thread (Work.NET). */
    @Override public void open() {
        StationApi.Seat s = StationApi.seat(link.origin, link.station, link.invite);
        if (stopped) return;
        String refused = refusal(s, host);
        if (refused != null) { main.post(() -> end(refused)); return; }
        main.post(() -> start(s));
    }

    /** What to tell the player when a seat is refused, or null when it was given. */
    static String refusal(StationApi.Seat s, String host) {
        if (s.code == 409) return "The game on the " + host + " has ended. Start one, then scan its code again.";
        if (s.code == 401 || s.code == 403 || s.code == 404) return "That code doesn't work any more (the game was restarted). Scan the " + host + "'s code again.";
        if (s.code == 429) return "Every player seat in this game is taken.";
        if (s.code == 0) return "Couldn't reach the game's server. Check this phone's internet.";
        if (s.code != 200 || s.userToken.isEmpty()) return "The game's server said no (" + s.code + ").";
        if ("readonly".equals(s.userPermission)) return "That code is for watching. Scan the " + host + "'s code to play.";
        return null;
    }

    /** Main thread: a (new) seat token: the room and the stream socket, both fresh. */
    private void start(StationApi.Seat s) {
        if (stopped) return;
        token = s.userToken;
        me = s.userPublicId;
        if (!s.gameName.isEmpty()) gameName = s.gameName;
        if (!s.controllerName.isEmpty()) hostName = s.controllerName;
        hasKeys = false;
        wantKeys = false;
        RoomLink old = room;
        if (old != null) old.stop(); // its token is dead: it would come back on its own forever
        room = new RoomLink(link.origin, link.station, null, token, events);
        room.me(me); // never itself among the cameras
        room.start();
        connect();
        main.removeCallbacks(beat);
        main.postDelayed(beat, 500);
    }

    // ---- presses ---------------------------------------------------------------------------------------

    /** A button or stick to the game (this seat's own gamepad). Any thread. */
    @Override public void press(boolean button, int i, float v) {
        synchronized (said) {
            float[] h = button ? heldB : heldA;
            if (i >= 0 && i < h.length) h[i] = v; // (also with no connection: a finger lifted meanwhile is not held after it)
            StreamInput in = input;
            if (in != null && idx >= 0) in.externalInput(0, button, i, v);
        }
    }

    /**
     * What the face holds for the game right now, as its presses last said (every change comes through press, a
     * page that died lets go there too: TouchFace.letGoHeld). Kept and sent holding `said`, so a lift on the page's
     * thread and heldAgain on the main thread never cross.
     */
    private final float[] heldB = new float[32], heldA = new float[4];
    private final Object said = new Object();

    /**
     * Main thread, each time our pad is new to the seat (StreamInput.externalConnect: a reconnect, a new seat), where
     * nothing counts as pressed: everything held right now is said again, so a button held through a reconnect is
     * held after it and its lift is sent.
     */
    private void heldAgain() {
        synchronized (said) {
            StreamInput in = input;
            if (stopped || in == null || idx < 0) return;
            for (int i = 0; i < heldB.length; i++) if (heldB[i] != 0f) in.externalInput(0, true, i, heldB[i]);
            for (int i = 0; i < heldA.length; i++) if (heldA[i] != 0f) in.externalInput(0, false, i, heldA[i]);
        }
    }

    /**
     * Keys and mouse reach the whole emulator, so the host gives them only to a phone that scanned its own code, and
     * to one phone at a time (the last that asked). The first key or mouse touch asks; false while they aren't ours.
     */
    @Override public boolean key(String k, boolean down) {
        if (!keysOk()) return false;
        StreamInput in = input;
        if (in != null) in.key(k, down);
        return true;
    }

    @Override public boolean mouse(int dx, int dy) {
        if (!keysOk()) return false;
        StreamInput in = input;
        if (in != null) in.mouse(Math.max(-200, Math.min(200, dx)), Math.max(-200, Math.min(200, dy)));
        return true;
    }

    @Override public boolean mouseButtons(int mask) {
        if (!keysOk()) return false;
        StreamInput in = input;
        if (in != null) in.mouseButtons(mask); // (the whole mask, as the phone page sends it: StreamInput keeps the five buttons)
        return true;
    }

    /** Any thread: true when keys and mouse are this phone's; else asks for them once (the room's answer comes later). */
    private boolean keysOk() {
        if (hasKeys) return true;
        if (!wantKeys && link.byTheTv()) main.post(() -> { if (!wantKeys) { wantKeys = true; wants(); } });
        return false;
    }

    /**
     * While the TV's menu is open: a press for the menu instead of the game ([8 id][0x51][kind][index][value]),
     * kind 0 a button (value 0/1), 1 a stick axis (hundredths). The TV takes it only from a phone it knows is by it.
     */
    @Override public boolean padFrame(int kind, int i, float v) {
        RoomLink r = room;
        return r != null && r.sendMedia(padBytes(kind, i, v));
    }

    /** Home: the game menu opens or closes on the TV whose code this was. False when the code has no TV number. */
    boolean homeFrame() {
        RoomLink r = room;
        return r != null && link.byTheTv() && r.sendMedia(homeBytes(Integer.parseInt(link.tv)));
    }

    /** Home on the face: the TV's menu (on the press; the TV acts on it alone), when this is the TV's own code. */
    @Override public boolean home(float v) {
        if (!link.byTheTv()) return false;
        if (v > 0) homeFrame(); // (nothing while the room reconnects, as on the phone page)
        return true;
    }

    /** [8 id][0x51][kind][index][value], as phone.html's padToTv builds it (the server stamps the id). */
    static byte[] padBytes(int kind, int i, float v) {
        byte[] f = new byte[12];
        f[8] = (byte) StreamParty.FRAME_PAD;
        f[9] = (byte) kind;
        f[10] = (byte) i;
        f[11] = (byte) (kind == 0 ? (v > 0 ? 1 : 0) : (Math.round(v * 100) & 0xFF));
        return f;
    }

    /**
     * A "menu open" frame ([8 id][0x50][0][open][TV number hi][lo]) as this code's TV says it: 1 open, 0 closed, -1 not
     * for us (another TV in the room, a code without a TV number, a short frame), as phone.html's menuIn reads it.
     */
    static int menuWord(byte[] d, int len, String tv) {
        if (d == null || len < 13 || d.length < 13 || tv == null) return -1;
        int mine;
        try { mine = Integer.parseInt(tv); } catch (NumberFormatException notANumber) { return -1; }
        if ((((d[11] & 0xFF) << 8) | (d[12] & 0xFF)) != mine) return -1;
        return d[10] == 1 ? 1 : 0;
    }

    /**
     * Touch for the TV whose code this was (FRAME_TOUCH): only by the TV, where its number is known. A touch held is
     * said again every StreamParty.HeldTouch.AGAIN_MS (beat), or the TV takes this phone as gone and lets go.
     */
    @Override public synchronized boolean touch(int dx, int dy, int mask) {
        touchHeld = (mask & 1) != 0;
        touchSaidAt = android.os.SystemClock.uptimeMillis();
        RoomLink r = room;
        if (r == null || !link.byTheTv()) return false;
        try { return r.sendMedia(touchBytes(Integer.parseInt(link.tv), dx, dy, mask)); }
        catch (NumberFormatException notANumber) { return false; }
    }

    private boolean touchHeld; // (this object's lock: a release never lies between the check and a "still held")
    private long touchSaidAt;

    /** A touch held: said again once AGAIN_MS went by without a word (beat). */
    private synchronized void touchAgain() {
        if (touchHeld && android.os.SystemClock.uptimeMillis() - touchSaidAt >= StreamParty.HeldTouch.AGAIN_MS) touch(0, 0, 1);
    }

    /** [8 id][0x56][held][the TV's number hi][lo][dx hi][lo][dy hi][lo], as phone.html's touchToTv builds it. */
    static byte[] touchBytes(int tv, int dx, int dy, int mask) {
        dx = Math.max(-200, Math.min(200, dx));
        dy = Math.max(-200, Math.min(200, dy));
        byte[] f = new byte[16];
        f[8] = (byte) StreamParty.FRAME_TOUCH;
        f[9] = (byte) (mask & 1);
        f[10] = (byte) ((tv >> 8) & 0xFF);
        f[11] = (byte) (tv & 0xFF);
        f[12] = (byte) ((dx >> 8) & 0xFF); f[13] = (byte) (dx & 0xFF);
        f[14] = (byte) ((dy >> 8) & 0xFF); f[15] = (byte) (dy & 0xFF);
        return f;
    }

    // ---- the console's touch screen on this phone (PadScreen) -------------------------------------------

    @Override public boolean canShow() { return true; }

    @Override public boolean tvTouches() { return tvTouches; }

    /**
     * The picture comes (to) or stops (null). It comes on a new connection: the seat has no word that starts a
     * stopped picture again (StreamAway), and the one before said STOP_VIDEO as it opened. The TV hears at once that
     * this phone shows the touch screen, or no longer does (FRAME_SCREEN). Main thread.
     */
    @Override public void picture(Picture to) {
        boolean was = picture != null;
        picture = to;
        if (stopped || was == (to != null)) return;
        if (to == null) {
            SelkiesSocket s = conn.socket();
            if (s != null) s.sendText("STOP_VIDEO");
        } else if (token != null) connect();
        sayScreen();
    }

    @Override public void wantKeyframe() {
        SelkiesSocket s = conn.socket();
        if (s != null && picture != null) s.sendText("REQUEST_KEYFRAME");
    }

    /** A finger on the touch screen shown here, for the TV whose code this was (FRAME_TOUCH_AT): only once it said it touches. */
    @Override public boolean touchAt(float u, float v, boolean held) {
        RoomLink r = room;
        if (r == null || !tvTouches || !link.byTheTv()) return false;
        try { return r.sendMedia(touchAtBytes(Integer.parseInt(link.tv), u, v, held)); }
        catch (NumberFormatException notANumber) { return false; }
    }

    /**
     * Main thread: tells the TV whose code this was whether this phone shows the console's touch screen (op 1) or not
     * (op 0); the TV that started the game answers (op 2) and shows the upper screen alone meanwhile (StreamParty).
     * Said again every SCREEN_MS while it shows (the TV takes it as gone after three are missed); while it doesn't,
     * only until the TV answered, SCREEN_ASKS times per room.
     */
    private void sayScreen() {
        screenBeats = 0;
        RoomLink r = room;
        if (r == null || !link.byTheTv() || !PadScreen.has(link.slug)) return;
        try { r.sendMedia(screenBytes(Integer.parseInt(link.tv), picture != null ? 1 : 0)); }
        catch (NumberFormatException ignored) { }
    }

    /** How often a phone that shows the touch screen says so, ms (StreamParty.SCREEN_GONE_MS is three of them). */
    static final long SCREEN_MS = 2000;

    /** [8 id][0x57][op][the TV's number hi][lo]: op 0 this phone doesn't show the touch screen, 1 it does, 2 the TV's "I touch for you". */
    static byte[] screenBytes(int tv, int op) {
        byte[] f = new byte[12];
        f[8] = (byte) StreamParty.FRAME_SCREEN;
        f[9] = (byte) op;
        f[10] = (byte) ((tv >> 8) & 0xFF);
        f[11] = (byte) (tv & 0xFF);
        return f;
    }

    /** A FRAME_SCREEN's op when it carries this code's TV number, else -1 (another TV's, a short frame, no number). */
    static int screenWord(byte[] d, int len, String tv) {
        if (d == null || len < 12 || d.length < 12 || tv == null) return -1;
        int mine;
        try { mine = Integer.parseInt(tv); } catch (NumberFormatException notANumber) { return -1; }
        if ((((d[10] & 0xFF) << 8) | (d[11] & 0xFF)) != mine) return -1;
        return d[9] & 0xFF;
    }

    /** [8 id][0x58][held][the TV's number hi][lo][u hi][lo][v hi][lo]: u, v 0..65535 across the console's touch screen. */
    static byte[] touchAtBytes(int tv, float u, float v, boolean held) {
        int x = Math.round(Math.max(0f, Math.min(1f, u)) * 65535), y = Math.round(Math.max(0f, Math.min(1f, v)) * 65535);
        byte[] f = new byte[16];
        f[8] = (byte) StreamParty.FRAME_TOUCH_AT;
        f[9] = (byte) (held ? 1 : 0);
        f[10] = (byte) ((tv >> 8) & 0xFF);
        f[11] = (byte) (tv & 0xFF);
        f[12] = (byte) ((x >> 8) & 0xFF); f[13] = (byte) (x & 0xFF);
        f[14] = (byte) ((y >> 8) & 0xFF); f[15] = (byte) (y & 0xFF);
        return f;
    }

    /** [8 id][0x52][0][the TV's number hi][lo], as phone.html's home() builds it. */
    static byte[] homeBytes(int tv) {
        byte[] f = new byte[12];
        f[8] = (byte) StreamParty.FRAME_HOME;
        f[10] = (byte) ((tv >> 8) & 0xFF);
        f[11] = (byte) (tv & 0xFF);
        return f;
    }

    /** A chat line to everyone in this game. */
    @Override public void chat(String text) {
        RoomLink r = room;
        if (r != null) r.chat(text);
    }

    /** A room action (mic and camera state). */
    @Override public void action(JSONObject m) {
        RoomLink r = room;
        if (r != null) r.action(m);
    }

    @Override public void wantKey(String mediaId) {
        RoomLink r = room;
        if (r != null) r.wantKey(mediaId);
    }

    /** Our own voice or camera frame. */
    @Override public boolean sendMedia(byte[] frame) {
        RoomLink r = room;
        return r != null && r.sendMedia(frame);
    }

    @Override public boolean mediaUp() {
        RoomLink r = room;
        return r != null && r.up();
    }

    @Override public boolean media() { return true; }

    @Override public String game() { return gameName; }

    @Override public String host() { return hostName; }

    @Override public String dev() { return host; }

    /** Bytes the stream socket in use has received (Debug mode's per-minute line: the game's sound only, no picture). */
    @Override public long bytesIn() {
        SelkiesSocket s = conn.socket();
        return s == null ? 0 : s.bytesIn;
    }

    /** The player leaves: the pad goes from the game, both sockets close. */
    @Override public void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        StreamInput in = input;
        if (in != null) in.externalGone(0); // js,d: the server lets go of everything held
        conn.close();
        RoomLink r = room;
        if (r != null) r.stop();
    }

    private void end(String why) {
        if (ended) return;
        ended = true;
        stop();
        l.ended(why);
    }

    // ---- the room ----------------------------------------------------------------------------------------

    /**
     * Does a phone with number n sit by the TV this phone sits by (its voice not played here: same room, and its mic
     * would pick this speaker up again)? A phone that scanned a TV's code takes any TV's number: it knows only the
     * number in its own code, while its TV, gone back into a game after the app closed, still counts the phones with
     * that game's older numbers (RoomLink.keep), which look like another TV's from here. A phone by another TV is
     * heard all the same, out of the TV this phone sits by. A player link from far away has no TV: all are heard.
     */
    static boolean besideTv(PadLink link, int n) { return link.byTheTv() && n >= 1000 && n <= 16384; }

    /** What this phone asks of the host: 2 a controller, 3 one that wants keys too; height: the TV's number or 1. */
    private void wants() {
        int tv;
        try { tv = link.byTheTv() ? Integer.parseInt(link.tv) : 1; } catch (NumberFormatException notANumber) { return; }
        SeatLink.sayKind(room, wantKeys && link.byTheTv() ? 3 : 2, tv);
    }

    private final RoomLink.Events events = new RoomLink.Events() {
        @Override public void onPeople(String text) { l.people(text); }
        @Override public void onChat(String from, String text) { l.chat(from, text); }
        @Override public void roomOpen() {
            main.post(() -> {
                RoomLink r = room;
                if (r == null || stopped) return;
                SeatLink.sayName(r, name);
                wants();
                screenAsks = 0; // (a room that came back: the TV may be another run of the app, asked again)
                sayScreen();
            });
            l.roomOpen();
        }
        @Override public void viewers(JSONArray viewers) {
            // our own line says whether the stream's keyboard and mouse are ours
            for (int i = 0; i < viewers.length(); i++) {
                JSONObject v = viewers.optJSONObject(i);
                if (v == null || me.isEmpty() || !me.equals(v.optString("publicId"))) continue;
                boolean mk = v.optBoolean("has_mk");
                main.post(() -> {
                    if (mk == hasKeys || stopped) return;
                    hasKeys = mk;
                    if (wantKeys) l.keys(mk);
                    if (!mk) wantKeys = false;
                });
            }
        }
        @Override public void mediaPeople(Map<String, RoomMedia.Person> people) { l.mediaPeople(people); }
        @Override public boolean ourTv(int n) { return besideTv(link, n); }
        @Override public void log(String line) { DebugLog.add(app, DebugLog.EVENT, line); }
        @Override public void mediaFrame(byte[] data, int len) {
            int type = len >= 9 ? data[8] & 0xFF : -1;
            if (type == StreamParty.FRAME_MENU) {
                int w = menuWord(data, len, link.tv); // only the TV whose code this was (every TV in the room sends it)
                if (w >= 0) main.post(() -> l.tvMenu(w == 1));
                return;
            }
            if (type == StreamParty.FRAME_SCREEN) { // the TV whose code this was touches for us (others' words to a TV: nothing)
                if (screenWord(data, len, link.tv) == 2 && !tvTouches) {
                    tvTouches = true;
                    main.post(() -> { if (!stopped) l.tvTouches(); });
                }
                return;
            }
            if (type == StreamParty.FRAME_PAD || type == StreamParty.FRAME_HOME || type == StreamParty.FRAME_TOUCH
                    || type == StreamParty.FRAME_TOUCH_AT) return; // other phones' presses for a TV
            l.mediaFrame(data, len);
        }
        @Override public void keyframeWanted() { l.keyframeWanted(); }
        @Override public void sessionEnded() { end("The game ended"); }
        // the host restarts its game to let someone in: not over, and this code works again once it is back (RM-D9)
        @Override public void hostEnds(JSONObject word) {
            if (word != null && word.optBoolean("restart")) end("The game restarts: scan its code again in a few seconds");
            else sessionEnded();
        }
    };

    // ---- the stream socket (this seat's gamepad) -------------------------------------------------------

    private void connect() {
        if (stopped) return;
        SelkiesSocket s = conn.connect(token);
        StreamInput in = new StreamInput(s);
        in.setAllowed(new int[0]); // nothing is announced before the server says which seat is ours
        in.externalConnect(0, name, this::heldAgain); // (what is held now is said again once the seat is known)
        input = in;
        openedAt = 0;
    }

    /**
     * Every 500 ms: the pad's keep-alive (the server lets go of held controls after 2 s without a word), and the end
     * after LOST_MS without a connection (a socket that never answers closes on its own, but the clock is here).
     */
    private final Runnable beat = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            StreamInput in = input;
            if (in != null && up) in.keepAlive();
            // a touch held on the TV's mouse: said again, so the TV knows this phone still holds it
            touchAgain();
            // the touch screen on this phone: said while it shows; else the TV is asked until it answered (sayScreen)
            if (++screenBeats * 500 >= SCREEN_MS) {
                if (picture != null) sayScreen();
                else if (!tvTouches && screenAsks < SCREEN_ASKS) { screenAsks++; sayScreen(); }
                else screenBeats = 0;
            }
            if (!up && downSince > 0 && android.os.SystemClock.uptimeMillis() - downSince >= LOST_MS) { end("Lost the connection to the game"); return; }
            main.postDelayed(this, 500);
        }
    };

    /** The current stream connection's events (SeatLink drops a replaced one's); checked again on the main thread. */
    private final SeatLink.Owner seatEvents = new SeatLink.Owner() {
        private boolean current(SelkiesSocket s) { return conn.current(s) && !stopped; }

        @Override public void opened(SelkiesSocket from) { main.post(() -> { if (current(from)) openedAt = android.os.SystemClock.uptimeMillis(); }); }

        @Override public void seated(SelkiesSocket from, int at) { main.post(() -> { if (current(from)) seat(at); }); }

        @Override public void text(SelkiesSocket from, String t) {
            if (!t.startsWith("rumble,")) return;
            String[] f = t.split(",");
            try {
                if (f.length >= 5 && Integer.parseInt(f[1].trim()) == idx) {
                    int ms = Math.round(Float.parseFloat(f[4]));
                    main.post(() -> l.rumble(ms));
                }
            } catch (Exception ignored) { }
        }

        @Override public void closed(SelkiesSocket from, String why) { main.post(() -> { if (current(from)) PadSeat.this.closed(); }); }

        @Override public boolean picture() { return picture != null; }

        @Override public void frame(SelkiesSocket from, byte[] d, int len) {
            Picture p = picture;
            if (p != null) p.frame(d, len);
        }
    };

    /** Main thread: the server said which gamepad is ours (or none). */
    private void seat(int at) {
        if (stopped) return;
        StreamInput in = input;
        if (in != null) in.setAllowed(at >= 0 ? new int[]{at} : new int[0]);
        fails = 0;
        downSince = 0;
        boolean was = up;
        up = true;
        if (!was) l.connection(true);
        if (at != idx) {
            idx = at;
            l.seated(at);
        }
    }

    /** Main thread: the stream socket closed (or never opened): try again, and ask after the seat when it looks gone. */
    private void closed() {
        long now = android.os.SystemClock.uptimeMillis();
        boolean quick = openedAt > 0 && now - openedAt < 5000;
        conn.close();
        input = null;
        if (up) { up = false; l.connection(false); }
        if (downSince == 0) downSince = now;
        if (idx >= 0) { idx = -1; l.seated(-1); }
        fails++;
        if (fails >= 2 || quick) check();
        main.postDelayed(this::connect, AGAIN_MS[Math.min(fails - 1, AGAIN_MS.length - 1)]);
    }

    /**
     * Is the seat still there? Asked off the main thread. A real refusal: the seat is gone (the game restarted, or
     * the host's server let it go), so a new one is taken with the same invite. No answer: no network, keep waiting.
     */
    private void check() {
        if (checking) return;
        checking = true;
        final String t = token;
        Work.NET.execute(() -> {
            int code = StationApi.status(link.origin, t, "GET", link.station + "/api/session/context");
            StationApi.Seat fresh = gone(code) ? StationApi.seat(link.origin, link.station, link.invite) : null;
            main.post(() -> {
                checking = false;
                if (stopped || !t.equals(token)) return;
                if (fresh == null) return; // still ours, or no network: the socket tries again
                if (fresh.code == 0) return; // the network went meanwhile: try again later
                String refused = refusal(fresh, host);
                if (refused != null) { end(refused); return; }
                DebugLog.add(app, DebugLog.EVENT, "Controller only: the seat was gone, took a new one");
                conn.close();
                input = null;
                main.removeCallbacksAndMessages(null); // the old socket's next try, and the beat (start posts it again)
                start(fresh);
            });
        });
    }

    /** A status that means the seat is no more (not: no network, or the server busy). */
    static boolean gone(int code) { return code == 401 || code == 403 || code == 404 || code == 409; }
}
