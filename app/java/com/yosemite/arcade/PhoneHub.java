package com.yosemite.arcade;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Phones in the room during a stream (milestone 8; boards "Phones: play, watch, chat"): a small web server on
 * the TV's home network (like the phone sign-in page) that serves the phone page (assets/phone.html) and a
 * websocket. A phone that picks "Play" gets a free player slot and its touch controller goes straight into
 * the stream as that player (no internet round trip). Chat typed on a phone goes to the stream room and the TV;
 * room chat comes back to the phones. "Watch & talk" and "Share an invite" use the stream server's own invite
 * links (they work from anywhere). Everything sits behind a random secret in the path.
 *
 * The websocket's words both ways are {@link LanWords}'s (one table; PadLan speaks them as a phone). Pad faces are the
 * flat assets pad_<Family>.html / .json (+ pad_index.json, pad_touch.js, and pad_kit.css: every face's parts' look).
 * HTTP: "info" (game, console, slug, players, host, seats [{n, name, phone}], seatsKnown, free) | "cover" (box art) |
 * "invite?type=participant|readonly".
 */
final class PhoneHub {

    interface Host {
        String gameName();
        String consoleSlug();
        String consoleName();
        /** The stream server's invite link (participant / readonly), or null. Called off the main thread. */
        String invite(String permission);
        /** A free player slot (pad index 1-3) for a phone, or -1; `prefer` (the number the phone had before, -1 = none) first. */
        int claimSlot(String name, int prefer);
        /** Phones may be moved between seats by hand now (Phones.move, between games). Asked under the hub's seating lock. */
        default boolean seatsMovable() { return false; }
        void releaseSlot(int slot, String name);
        /** The player number the game gives this slot (1-based; a stream packs players onto its seats), 0 = unknown. */
        default int seatShown(int slot) { return slot + 1; }
        void input(int slot, boolean button, int index, float value);
        void chat(String from, String text);
        /** A keyboard key from a phone pad's keypad or key row (key:<name> in the pad's touch map). */
        void key(String name, boolean down);
        /** Relative pointer movement and the held mouse buttons (X11 mask: 1 left, 2 middle, 4 right). */
        void mouse(int dx, int dy);
        void mouseButtons(int mask);

        // ---- for the join page's hero and room line (board PhoneJoin). Optional: the page copes without them.

        /** Whose TV this is ("on Michael's TV"); null or "" leaves it out. Called off the main thread. */
        default String hostName() { return Hangout.me(); }
        /** The game's box art as PNG / JPEG bytes, or null (the page draws a coloured tile). Off the main thread. */
        default byte[] cover() { return null; }
        /**
         * The screen the phones' pads should work now instead of the game (its menu is open, it is loading, another
         * of our screens is over it), or null while they play. Any thread.
         */
        default android.app.Activity menu() { return null; }
        /**
         * Home on a phone's face: this game's own menu opens, or closes when it is open. Home never reaches the game;
         * where there is no such menu (an in-browser game) it does nothing. Any thread.
         */
        default void home() { }
        /**
         * Who holds each player seat (player number 1-4 -> name), TV controllers and guests included, or null when
         * unknown (the page then lists only the phones). Off the main thread.
         */
        default java.util.Map<Integer, String> seats() { return null; }
        /** The player number a new phone would get (1-4), -1 when every seat is taken, 0 when unknown. */
        default int freeSeat() { return 0; }
    }

    /**
     * Connections at a time, counted apart so neither kind can use up the other's: short page fetches (the page,
     * info, the picture, the faces: four phones may each ask for several at once when a game starts) and the phones'
     * long-lived websockets (one a phone; its old one can linger 25 s after a Wi-Fi blink).
     */
    private static final int FETCH_EACH = 8, FETCH_ALL = 24, SOCKETS_EACH = 6, SOCKETS_ALL = 12;
    /** Frames that may wait for one phone; more than this and it isn't reading: it is closed. */
    private static final int QUEUE_MAX = 256;
    /** A write to one phone that hasn't finished in this long: that phone is closed, the others never wait for it. */
    private static final long WRITE_STUCK_NS = 5_000_000_000L;
    /** stop(): how long the phones' writers get to send their "bye" before every connection is closed. */
    private static final long STOP_WAIT_MS = 2000;
    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private final Context context;
    private final Host host;
    private final String secret;
    private ServerSocket server;
    private volatile boolean running;
    private final List<Client> clients = new CopyOnWriteArrayList<>();
    private final Lan.Doors fetches = new Lan.Doors(FETCH_EACH, FETCH_ALL);
    private final Lan.Doors sockets = new Lan.Doors(SOCKETS_EACH, SOCKETS_ALL);
    /**
     * One seating, freeing or moving at a time, across every phone: a hello, a new game, a freed seat and a move between
     * games can come together, and the host's claim reads which seats the other phones hold (PP-C13).
     */
    private final Object seating = new Object();

    PhoneHub(Context c, Host host) {
        this.context = c.getApplicationContext();
        this.host = host;
        secret = Lan.secret(12);
    }

    /** Starts; returns the phone address (http://<tv>:<port>/<secret>/), or null without a home network. */
    String start() {
        String ip = Lan.address(context);
        if (ip == null) return null;
        try {
            server = Lan.listen();
        } catch (Exception e) {
            return null;
        }
        running = true;
        Thread t = new Thread(this::loop, "arcade-phone-hub");
        t.setDaemon(true);
        t.start();
        return "http://" + ip + ":" + server.getLocalPort() + "/" + secret + "/";
    }

    /** Safe to call more than once (the stream screen tears down on quit and again when it's destroyed). */
    synchronized void stop() {
        if (!running) return;
        running = false;
        final List<Client> all = new java.util.ArrayList<>(clients);
        clients.clear();
        for (Client c : all) c.sendLast(LanWords.BYE);
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        if (all.isEmpty()) return;
        // each phone's own writer sends its "bye" and closes; one that is stuck is closed from here all the same
        Thread t = new Thread(() -> {
            long until = System.currentTimeMillis() + STOP_WAIT_MS;
            for (Client c : all) c.end(until);
        }, "arcade-phone-hub-stop");
        t.setDaemon(true);
        t.start();
    }

    /** Room chat (or a TV notice) to every phone. */
    void broadcastChat(String from, String text) { broadcastChat(from, text, null); }

    private void broadcastChat(String from, String text, Client except) {
        String line = LanWords.chat(from, text);
        for (Client c : clients) if (c != except) c.send(line);
    }

    /** Rumble for the phone playing this slot (pad index). */
    void rumble(int slot, int ms) {
        for (Client c : clients) if (c.slot == slot) c.send(LanWords.rumble(ms));
    }

    /**
     * A game took the phones (Phones.attach): each phone that said hello asks it for a seat, its number from before
     * first, and hears "game" so its pad follows the new console. Not on the main thread (claimSlot may wait for it).
     */
    void reseat() {
        for (Client c : clients) {
            if (!c.hello) continue;
            synchronized (seating) {
                int prefer = c.slot;
                c.slot = -1;
                c.seat(prefer);
                c.waiting = c.slot < 0; // "slot,0": it gets the next seat that comes free in this game (seatWaiting)
            }
            c.send(slotMsg(c));
            c.send(LanWords.GAME);
        }
        Phones.changed();
    }

    /**
     * A seat may have come free in the game (a phone, a guest or a controller left; the game moved its seats): phones
     * that heard "slot,0" when it started ask for it, in the order they came. Not on the main thread (claimSlot waits
     * for it).
     */
    void seatWaiting() {
        boolean any = false;
        for (Client c : clients) {
            if (!c.hello || !c.waiting || c.slot >= 0) continue;
            if (!c.seat(-1)) break; // still full: the rest wait too
            c.waiting = false;
            c.send(slotMsg(c));
            any = true;
        }
        if (any) Phones.changed();
    }

    /**
     * "slot,N,S" for this phone: N = the player number the game gives its slot (its own number between games), S = the
     * slot itself, which the phone names in its hello when it comes back (a game packs players, so N alone can't say).
     */
    private String slotMsg(Client c) {
        int s = c.slot;
        if (s < 0) { c.shown = 0; return LanWords.slot(0, -1); }
        int n = host.seatShown(s);
        if (n <= 0) n = s + 1;
        c.shown = n;
        return LanWords.slot(n, s);
    }

    /**
     * A hello asking for seat `want` takes it over from a connection still holding it only when that one is the same
     * phone: same name, same address (a short Wi-Fi blink keeps the address). Another phone that later took the seat
     * (the page's default name "Phone" is common) is never pushed out.
     */
    static boolean takesOver(int heldSlot, String heldName, String heldFrom, int want, String name, String from) {
        return want >= 0 && heldSlot == want && name != null && name.equals(heldName)
                && from != null && !from.isEmpty() && from.equals(heldFrom);
    }

    private static String address(Socket s) {
        java.net.InetAddress a = s == null ? null : s.getInetAddress();
        return a == null ? "" : a.getHostAddress();
    }

    /** The game moved players between its seats (someone joined or left): phones whose number changed hear it. */
    void seatsChanged() {
        for (Client c : clients) {
            if (!c.hello || c.slot < 0) continue;
            int before = c.shown;
            String m = slotMsg(c);
            if (c.shown != before) c.send(m);
        }
    }

    /** The game ended: phones stay on their pads with their number ("wait") until the next game seats them. */
    void parked() {
        for (Client c : clients) {
            if (!c.hello) continue;
            c.waiting = false;
            c.seat(-1);
            c.send(slotMsg(c));
            c.send(LanWords.WAIT);
        }
        Phones.changed();
    }

    /**
     * Between games (Phones.move): the phone in seat `from` takes `to`; a phone already there gets `from`. Under the
     * seating lock, and only while the host says seats may be moved (no game took the phones meanwhile), so a hello
     * seated at the same moment can't get the same seat (PP-C13).
     */
    boolean move(int from, int to) {
        if (from == to || to < 0 || to >= PadBridge.SLOTS) return false;
        Client mover = null, other = null;
        synchronized (seating) {
            if (!host.seatsMovable()) return false;
            for (Client c : clients) {
                if (c.slot == from) mover = c;
                else if (c.slot == to) other = c;
            }
            if (mover == null) return false;
            if (other != null) other.slot = from;
            mover.slot = to;
        }
        if (other != null) other.send(slotMsg(other));
        mover.send(slotMsg(mover));
        Phones.changed();
        return true;
    }

    /** Names of phones holding a controller, by slot (pad index). */
    java.util.Map<Integer, String> players() {
        java.util.Map<Integer, String> m = new java.util.TreeMap<>();
        for (Client c : clients) if (c.slot >= 0) m.put(c.slot, c.name);
        return m;
    }


    // ---- HTTP ------------------------------------------------------------------------------------

    private void loop() {
        while (running) {
            final Socket s;
            try { s = server.accept(); } catch (Exception closed) {
                if (running) DebugLog.add(context, DebugLog.ERROR, "Phone page: stopped taking connections (" + closed + ")");
                break;
            }
            if (!Lan.home(s)) { try { s.close(); } catch (Exception ignored) { } continue; } // (not from the home network)
            // (one device gets only its share of the connections: it can't take the page away from the other phones)
            final Lan.Doors.Pass pass = fetches.in(s);
            if (pass == null) { try { s.close(); } catch (Exception ignored) { } continue; }
            Thread t = new Thread(() -> {
                try {
                    handle(s, pass);
                } catch (java.io.IOException gone) { // (a phone that went or a broken connection: everyday)
                } catch (Exception e) { // a bug in handling a phone's request: the event log says so
                    DebugLog.add(context, DebugLog.ERROR, "Phones: a request failed (" + e + ")");
                } finally {
                    pass.out();
                    try { s.close(); } catch (Exception ignored) { }
                }
            }, "arcade-phone-hub-client");
            t.setDaemon(true);
            t.start();
        }
    }

    private void handle(Socket s, Lan.Doors.Pass fetch) throws Exception {
        s.setSoTimeout(15000);
        InputStream in = new BufferedInputStream(s.getInputStream());
        OutputStream out = s.getOutputStream();
        String head = Lan.readHead(s, in, 16384); // (silent for 3 s: dropped)
        if (head == null) return;
        String first = head.split("\r\n", 2)[0];
        String[] parts = first.split(" ");
        if (parts.length < 2) return;
        String path = parts[1];
        String prefix = "/" + secret + "/";
        if (!path.startsWith(prefix)) { Lan.respond(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8)); return; }
        String rest = path.substring(prefix.length());
        String query = "";
        int q = rest.indexOf('?');
        if (q >= 0) { query = rest.substring(q + 1); rest = rest.substring(0, q); }

        if (rest.equals("ws") && Lan.header(head, "upgrade").equalsIgnoreCase("websocket")) {
            // a phone's own connection from here on: counted with the websockets, its place among the fetches free again
            Lan.Doors.Pass seat = sockets.in(s);
            fetch.out();
            if (seat == null) { Lan.respond(out, 503, "text/plain", "Busy".getBytes(StandardCharsets.UTF_8)); return; }
            try { socket(s, in, out, head); } finally { seat.out(); }
            return;
        }
        if (rest.isEmpty()) {
            Lan.respond(out, 200, "text/html; charset=utf-8", asset("phone.html"), true);
            return;
        }
        page(out, rest, query);
    }

    /** One phone on the websocket, until it goes. */
    private void socket(Socket s, InputStream in, OutputStream out, String head) throws Exception {
        String key = Lan.header(head, "sec-websocket-key");
        String accept = android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-1")
                .digest((key + WS_GUID).getBytes(StandardCharsets.US_ASCII)), android.util.Base64.NO_WRAP);
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        s.setSoTimeout(25_000); // the phone page pings every 10 s: silence this long means it's gone
        s.setTcpNoDelay(true);
        Client c = new Client(s, out);
        clients.add(c);
        // (close: its writer ends with it)
        try { c.read(new DataInputStream(in)); } finally { clients.remove(c); c.gone(); c.close(); Phones.changed(); }
    }

    /** Everything the page fetches besides itself. */
    private void page(OutputStream out, String rest, String query) throws Exception {
        if (rest.matches("pad_[A-Za-z0-9]+\\.(html|json|js|css)")) { // the faces, their touch rules (pad_touch.js) and their parts' look (pad_kit.css)
            byte[] body;
            try { body = asset(rest); /* the same flat names the server copy of the page uses */ } catch (Exception missing) { Lan.respond(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8)); return; }
            Lan.respond(out, 200, rest.endsWith(".html") ? "text/html; charset=utf-8" : rest.endsWith(".js") ? "text/javascript; charset=utf-8"
                    : rest.endsWith(".css") ? "text/css; charset=utf-8" : "application/json", body, true);
            return;
        }
        if (rest.equals("info")) {
            JSONObject o = new JSONObject();
            o.put("game", host.gameName());
            o.put("console", host.consoleName());
            o.put("slug", host.consoleSlug());
            java.util.Map<Integer, String> phones = players();
            o.put("players", phones.size());
            String who = null;
            try { who = host.hostName(); } catch (Exception ignored) { }
            if (who != null && !who.trim().isEmpty()) o.put("host", who.trim());
            if (Device.touch(context)) o.put("dev", Device.kind(context)); // "on Sam's phone"; the page says TV without it
            o.put("accent", UiPrefs.accentId(context)); // the page takes this TV's accent colour; purple without it
            // seat number -> name, sorted; a broken answer from the host (null key, exception) = unknown
            java.util.TreeMap<Integer, String> seats = null;
            try {
                java.util.Map<Integer, String> got = host.seats();
                if (got != null) {
                    seats = new java.util.TreeMap<>();
                    for (java.util.Map.Entry<Integer, String> e : got.entrySet()) {
                        if (e.getKey() != null && e.getKey() > 0) seats.put(e.getKey(), e.getValue() == null ? "" : e.getValue());
                    }
                }
            } catch (Exception ignored) { seats = null; }
            org.json.JSONArray list = new org.json.JSONArray();
            if (seats != null) {
                for (java.util.Map.Entry<Integer, String> e : seats.entrySet()) {
                    String phone = phones.get(e.getKey() - 1); // phone slots are 0-based
                    list.put(new JSONObject().put("n", e.getKey()).put("name", e.getValue())
                            .put("phone", phone != null && phone.equals(e.getValue())));
                }
            } else {
                for (java.util.Map.Entry<Integer, String> e : phones.entrySet()) {
                    list.put(new JSONObject().put("n", e.getKey() + 1).put("name", e.getValue()).put("phone", true));
                }
            }
            o.put("seats", list);
            o.put("seatsKnown", seats != null);
            int free = 0;
            try { free = host.freeSeat(); } catch (Exception ignored) { }
            o.put("free", free);
            Lan.respond(out, 200, "application/json", o.toString().getBytes(StandardCharsets.UTF_8), true);
            return;
        }
        if (rest.equals("cover")) {
            byte[] img = null;
            try { img = host.cover(); } catch (Exception ignored) { }
            if (img == null || img.length < 4) { Lan.respond(out, 404, "text/plain", "No picture".getBytes(StandardCharsets.UTF_8)); return; }
            boolean png = (img[0] & 0xFF) == 0x89 && img[1] == 'P';
            boolean webp = img.length > 12 && img[8] == 'W' && img[9] == 'E' && img[10] == 'B' && img[11] == 'P';
            Lan.respond(out, 200, png ? "image/png" : webp ? "image/webp" : "image/jpeg", img, true);
            return;
        }
        if (rest.equals("invite")) {
            String type = query.contains("type=readonly") ? "readonly" : "participant";
            String url = host.invite(type);
            JSONObject o = new JSONObject();
            o.put("url", url == null ? JSONObject.NULL : url);
            Lan.respond(out, url == null ? 503 : 200, "application/json", o.toString().getBytes(StandardCharsets.UTF_8));
            return;
        }
        Lan.respond(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
    }

    private byte[] asset(String name) throws Exception {
        try (InputStream in = context.getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }

    // ---- one phone on the websocket ----------------------------------------------------------------

    /** Marks the end of a phone's queue: its writer closes the connection when it gets there. */
    private static final byte[] LAST = new byte[0];

    private final class Client {
        final Socket socket;
        final OutputStream out;
        volatile int slot = -1;
        volatile String name = "Phone";
        volatile boolean hello;
        volatile int shown; // the player number the phone shows now (0 = none)
        /** Seatless since its game started ("slot,0"): offered the next seat that comes free (seatWaiting). */
        volatile boolean waiting;
        /**
         * What waits to be written to this phone, written by its own thread: a phone that stops reading holds up
         * nobody else (one sender for all of them stood still behind it), and nothing is written on the main thread.
         */
        private final java.util.concurrent.LinkedBlockingQueue<byte[]> queue = new java.util.concurrent.LinkedBlockingQueue<>(QUEUE_MAX);
        private final Thread writer;
        private volatile boolean writing, closed;
        private volatile long writingFrom;

        Client(Socket s, OutputStream out) {
            this.socket = s;
            this.out = out;
            writer = new Thread(this::write, "arcade-phone-hub-writer");
            writer.setDaemon(true);
            writer.start();
        }

        private void write() {
            try {
                while (!closed) {
                    byte[] f = queue.take();
                    if (f == LAST) break;
                    writingFrom = System.nanoTime();
                    writing = true;
                    out.write(f);
                    out.flush();
                    writing = false;
                }
            } catch (Exception gone) { // (closed, by the phone or by us)
            }
            close();
        }

        /** A write that has stood still too long: the phone isn't reading. */
        private boolean stuck() {
            return writing && System.nanoTime() - writingFrom > WRITE_STUCK_NS;
        }

        /** Into the queue; a phone whose queue is full or whose write stands still is closed instead. */
        private void put(byte[] f) {
            if (closed) return;
            if (stuck() || !queue.offer(f)) close();
        }

        /** stop(): this word, then the writer closes the connection. */
        void sendLast(String text) {
            send(text);
            if (!closed && !queue.offer(LAST)) close();
        }

        /** stop(): the writer gets until then to finish; closed either way. */
        void end(long until) {
            try {
                long left = until - System.currentTimeMillis();
                if (left > 0 && !closed) writer.join(left);
            } catch (InterruptedException ignored) { }
            close();
        }

        void read(DataInputStream in) throws Exception {
            while (running) {
                int b0 = in.readUnsignedByte(), b1 = in.readUnsignedByte();
                int op = b0 & 0x0F;
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7F;
                if (len == 126) len = in.readUnsignedShort();
                else if (len == 127) len = in.readLong();
                if (len < 0 || len > 65536) return; // (a made-up length must not become a huge buffer)
                byte[] mask = new byte[4];
                if (masked) in.readFully(mask);
                byte[] data = new byte[(int) len];
                in.readFully(data);
                if (masked) for (int i = 0; i < data.length; i++) data[i] ^= mask[i & 3];
                if (op == 8) return;                       // close
                if (stuck()) return;                       // it sends but doesn't read: let go
                if (op == 9) { // ping -> pong, in line with everything else written to it
                    if (data.length > 125) return; // (no real ping is longer)
                    put(frame(10, data));
                    continue;
                }
                if (op != 1) continue;
                message(new String(data, StandardCharsets.UTF_8));
            }
        }

        private void message(String m) {
            LanWords.Said w = LanWords.Said.read(m);
            if (w.kind == LanWords.Said.PRESS) {
                if (slot < 0) return;
                host.input(slot, w.button, w.i, w.v);
            } else if (w.kind == LanWords.Said.HELLO) {
                name = LanWords.clean(w.text);
                if (name.isEmpty()) name = "Phone";
                if (name.length() > 24) name = name.substring(0, 24);
                hello = true;
                int want = w.i;
                // the same phone back after a Wi-Fi blink: its old connection isn't noticed as dead for up to 25 s and
                // still holds the seat. A hello naming that seat, with the same name from the same address, takes it
                // over (the old one is let go now; its own clean-up later finds no seat to free)
                if (slot < 0 && want >= 0) {
                    String from = address(socket);
                    for (Client o : clients) {
                        if (o != this && takesOver(o.slot, o.name, address(o.socket), want, name, from)) {
                            o.gone();
                            o.close();
                        }
                    }
                }
                // its seat from before when still free (the game, the lobby or the page's players decide)
                seat(want);
                send(slot < 0 ? LanWords.FULL : slotMsg(this));
                // nothing running yet (the app-wide page): the phone waits on its pad for the next game
                String g = host.gameName();
                if (slot >= 0 && (g == null || g.isEmpty())) send(LanWords.WAIT);
                Phones.changed();
            } else if (w.kind == LanWords.Said.KEY) {
                if (slot < 0) return;
                host.key(w.text, w.down);
            } else if (w.kind == LanWords.Said.MOUSE) {
                if (slot < 0) return;
                host.mouse(w.i, w.dy);
            } else if (w.kind == LanWords.Said.MOUSE_BUTTONS) {
                if (slot < 0) return;
                host.mouseButtons(w.i);
            } else if (w.kind == LanWords.Said.CHAT) {
                if (!hello) return; // (a line from a connection that never said who it is has no name to stand under)
                host.chat(name, w.text);
                broadcastChat(name, w.text, this); // the sender already shows its own message
            }
        }

        /** Frees its seat once: a phone coming back may let it go first, then this connection's own end finds none. */
        void gone() {
            synchronized (PhoneHub.this.seating) {
                waiting = false;
                int s = slot;
                slot = -1;
                if (s >= 0) host.releaseSlot(s, name);
            }
        }

        /** A seat when it has none (`prefer` first, -1 = any); true when it got one now. */
        boolean seat(int prefer) {
            synchronized (PhoneHub.this.seating) {
                if (slot >= 0) return false;
                slot = host.claimSlot(name, prefer);
                return slot >= 0;
            }
        }

        /** Queued for this phone's writer: callers include the main thread, where Android forbids socket writes. */
        void send(String text) {
            put(frame(1, text.getBytes(StandardCharsets.UTF_8)));
        }

        private byte[] frame(int op, byte[] data) {
            ByteArrayOutputStream f = new ByteArrayOutputStream(data.length + 4);
            f.write(0x80 | op);
            if (data.length < 126) f.write(data.length);
            else { f.write(126); f.write(data.length >> 8); f.write(data.length & 0xFF); }
            f.write(data, 0, data.length);
            return f.toByteArray();
        }

        /** Closing the socket also ends a write that stands still, and with it the writer. */
        void close() {
            closed = true;
            try { socket.close(); } catch (Exception ignored) { }
            writer.interrupt();
        }
    }
}
