package com.yosemite.arcade;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

/**
 * This phone as one of the TV's own phones on its Wi-Fi (the TV's local code: the party card, Settings › Players &
 * controllers › Use a phone, a TV that is a guest in a friend's game). The same page and socket the phone page's LAN
 * mode uses (PhoneHub): "info" first (a page that doesn't answer it is not a controller code: the TV's Join with a
 * link page, say), then the socket at "ws": hello with our name, a player number (slot), presses as text. The TV
 * holds a quick tap long enough itself and turns presses into its remote's keys while its own menu is open, so
 * nothing else is needed here. No room: no mic, camera or friends' voices on this route.
 *
 * Between games the TV says "wait": the face and the number stay. A new game says "game": the console's face follows.
 * A dropped connection is tried again three times over about 10 s (a Wi-Fi blink), then it ends; back on, it asks
 * "info" again, so a game that started while it was away takes over the face.
 */
final class PadLan implements PadConn {

    private static final long[] AGAIN_MS = {1000, 3000, 6000};
    private static final long PING_MS = 10_000;

    private final PadLink link;
    private final String name;
    private final PadSeat.Listener l;
    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile SelkiesSocket socket;
    private volatile boolean stopped;
    private volatile String gameName = "", hostName = "", devWord = "TV";
    private boolean ended, up, everUp;
    private int fails, idx = -1;
    private volatile int seat = -1; // the TV's index of our seat, asked for again on a reconnect ("hello,<name>,<seat>")
    private volatile boolean between; // the TV said "wait": no game whose menu Home could open

    PadLan(android.content.Context c, PadLink link, String name, PadSeat.Listener l) {
        this.link = link;
        String n = name == null ? "" : name.replace(',', ' ').trim();
        this.name = n.isEmpty() ? "Phone" : n.length() > 24 ? n.substring(0, 24) : n;
        this.l = l;
    }

    // ---- taking the seat -------------------------------------------------------------------------------------

    @Override public void open() {
        Info i = info();
        if (stopped) return;
        if (i == null) {
            main.post(() -> end("That's not a controller code. Scan the one under Players & invites in the game's menu."));
            return;
        }
        if (i.code == 0) {
            main.post(() -> end("Couldn't reach the " + devWord + ". Is this phone on the same Wi-Fi?"));
            return;
        }
        main.post(() -> {
            took(i);
            connect();
            main.postDelayed(ping, PING_MS);
        });
    }

    /** What the TV's page says about the game now ("info"), or null when it is no controller page. Off the main thread. */
    private Info info() {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(link.lanUrl + "info").openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            int code = c.getResponseCode();
            if (code != 200) return null;
            JSONObject o = new JSONObject(Romm.read(c.getInputStream()));
            if (!o.has("game") && o.optJSONArray("seats") == null) return null;
            return new Info(200, RommApi.str(o, "slug"), RommApi.str(o, "game"), RommApi.str(o, "console"), RommApi.str(o, "host"), RommApi.str(o, "dev"));
        } catch (org.json.JSONException e) {
            return null; // an answer that isn't the TV's controller page
        } catch (Exception e) {
            return new Info(0, "", "", "", "", "");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static final class Info {
        final int code;
        final String slug, game, console, host, dev;

        Info(int code, String slug, String game, String console, String host, String dev) {
            this.code = code;
            this.slug = slug;
            this.game = game;
            this.console = console;
            this.host = host;
            this.dev = dev;
        }
    }

    /** Main thread: the page's answer is what the screen shows. */
    private void took(Info i) {
        gameName = i.game;
        hostName = i.host;
        devWord = i.dev.matches("phone|tablet") ? i.dev : "TV";
        l.game(i.slug, i.game, i.console);
    }

    private void connect() {
        if (stopped) return;
        java.net.URI u;
        try { u = new java.net.URI(link.lanUrl); } catch (Exception e) { end("That's not a controller code."); return; }
        Conn c = new Conn();
        SelkiesSocket s = new SelkiesSocket(c);
        c.s = s;
        socket = s;
        String hostPort = u.getHost() + ":" + u.getPort();
        s.connect(u.getHost(), u.getPort(), null, hostPort, wsPath(link.lanUrl), new String[0], "http://" + hostPort);
    }

    /** The socket's path on the TV's page: "/&lt;secret&gt;/ws". */
    static String wsPath(String lanUrl) {
        int at = lanUrl.indexOf("//");
        int slash = at < 0 ? -1 : lanUrl.indexOf('/', at + 2);
        String path = slash < 0 ? "/" : lanUrl.substring(slash);
        return (path.endsWith("/") ? path : path + "/") + "ws";
    }

    // ---- what the TV says ------------------------------------------------------------------------------------

    /** One message from the TV, read (plain Java: the unit tests read it). */
    static final class Msg {
        static final int OTHER = 0, SLOT = 1, WAIT = 2, GAME = 3, FULL = 4, CHAT = 5, RUMBLE = 6, BYE = 7;
        final int kind, n;
        /** For "slot,N,S": S, the TV's own index of the seat (asked for again after a reconnect); else -1. */
        int seat = -1;
        final String from, text;

        private Msg(int kind, int n, String from, String text) {
            this.kind = kind;
            this.n = n;
            this.from = from;
            this.text = text;
        }

        /** "slot,2,1" (the number the game shows, then the TV's seat index; an older TV sends "slot,2"), "wait", "game", "full", "chat,Sam,hi, there", "rumble,120", "bye". */
        static Msg read(String m) {
            if (m == null) return new Msg(OTHER, 0, "", "");
            if (m.startsWith("slot,")) {
                String[] f = m.substring(5).split(",");
                Msg s = new Msg(SLOT, num(f[0]), "", "");
                if (f.length > 1) s.seat = num(f[1]);
                return s;
            }
            if (m.equals("wait")) return new Msg(WAIT, 0, "", "");
            if (m.equals("game")) return new Msg(GAME, 0, "", "");
            if (m.equals("full")) return new Msg(FULL, 0, "", "");
            if (m.equals("bye")) return new Msg(BYE, 0, "", "");
            if (m.startsWith("rumble,")) return new Msg(RUMBLE, num(m.substring(7)), "", "");
            if (m.startsWith("chat,")) {
                String r = m.substring(5);
                int c = r.indexOf(',');
                return c < 0 ? new Msg(OTHER, 0, "", "") : new Msg(CHAT, 0, r.substring(0, c), r.substring(c + 1));
            }
            return new Msg(OTHER, 0, "", "");
        }

        private static int num(String s) {
            try { return Integer.parseInt(s.trim()); } catch (Exception e) { return -1; }
        }
    }

    private final class Conn implements SelkiesSocket.Listener {
        volatile SelkiesSocket s;

        private boolean current() { return s != null && s == socket && !stopped; }

        @Override public void onOpen(String protocol) {
            if (!current()) return;
            s.sendText("hello," + name + "," + seat);
            main.post(() -> {
                if (!current()) return;
                fails = 0;
                if (!up) { up = true; l.connection(true); }
                if (everUp) refresh(); // a reconnect: a game may have started meanwhile (its "game" went to the old socket)
                everUp = true;
            });
        }

        @Override public void onText(String t) {
            if (!current()) return;
            Msg m = Msg.read(t);
            main.post(() -> { if (current()) heard(m); });
        }

        @Override public void onBinary(byte[] data, int len) { }

        @Override public void onClosed(String why) { main.post(() -> { if (current()) closed(); }); }
    }

    /** Main thread. */
    private void heard(Msg m) {
        switch (m.kind) {
            case Msg.SLOT:
                int at = m.n > 0 ? m.n - 1 : -1; // the number the game shows (0: none)
                seat = m.n > 0 ? m.seat : -1;
                if (at != idx) { idx = at; l.seated(at); }
                break;
            case Msg.WAIT: between = true; l.lobby(true); break;
            case Msg.GAME:
                between = false;
                Library.WORK.execute(() -> {
                    Info i = info();
                    main.post(() -> {
                        if (stopped) return;
                        if (i != null && i.code == 200) took(i);
                        l.lobby(false);
                    });
                });
                break;
            case Msg.FULL: end("Every player seat on the " + devWord + " is taken."); break;
            case Msg.CHAT: l.chat(m.from, m.text); break;
            case Msg.RUMBLE: if (m.n > 0) l.rumble(m.n); break;
            case Msg.BYE: end("The " + devWord + " let go of its phones. Scan its new code."); break;
            default: break;
        }
    }

    /** Main thread, after a reconnect: the running game's face and name; between games the TV's "wait" already says so. */
    private void refresh() {
        Library.WORK.execute(() -> {
            Info i = info();
            main.post(() -> {
                if (stopped || i == null || i.code != 200 || i.game.isEmpty()) return;
                between = false;
                took(i);
                l.lobby(false);
            });
        });
    }

    /** Main thread: the socket closed: a few quick tries (a Wi-Fi blink), then it ends. */
    private void closed() {
        socket = null;
        if (up) { up = false; l.connection(false); }
        if (fails >= AGAIN_MS.length) { end("Lost the connection to the " + devWord + "."); return; }
        main.postDelayed(this::connect, AGAIN_MS[fails++]);
    }

    private final Runnable ping = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            send("ping"); // the TV's page lets a silent phone go after 25 s
            main.postDelayed(this, PING_MS);
        }
    };

    private void end(String why) {
        if (ended) return;
        ended = true;
        stop();
        l.ended(why);
    }

    // ---- sending -------------------------------------------------------------------------------------------------

    private void send(String m) {
        SelkiesSocket s = socket;
        if (s != null && !stopped) s.sendText(m);
    }

    /** "b,0,1" / "a,1,-0.5": a press as the TV's page reads it. */
    static String pressText(boolean button, int i, float v) {
        return (button ? "b," : "a,") + i + "," + (v == (int) v ? String.valueOf((int) v) : String.valueOf(v));
    }

    @Override public void press(boolean button, int i, float v) { send(pressText(button, i, v)); }

    /**
     * Home goes to the TV like any button: it opens or closes the TV's game menu (never the game). Between games the TV
     * has none: this screen's menu opens. Always sent, so the TV's record of Home held stays in step with presses and
     * releases (the TV ignores it with no game).
     */
    @Override public boolean home(float v) {
        send(pressText(true, 16, v));
        return !between;
    }

    @Override public boolean key(String k, boolean down) {
        if (k == null || k.indexOf(',') >= 0) return true;
        send("k," + k + "," + (down ? 1 : 0));
        return true;
    }

    @Override public boolean mouse(int dx, int dy) {
        send("m," + Math.max(-200, Math.min(200, dx)) + "," + Math.max(-200, Math.min(200, dy)));
        return true;
    }

    @Override public boolean mouseButtons(int mask) {
        send("mb," + (mask & 7));
        return true;
    }

    @Override public boolean padFrame(int kind, int i, float v) { return false; } // (the TV's own menu takes the presses itself)

    @Override public void chat(String text) {
        String t = text == null ? "" : text.replace('\n', ' ').trim();
        if (!t.isEmpty()) send("chat," + (t.length() > 300 ? t.substring(0, 300) : t));
    }

    @Override public boolean media() { return false; }

    @Override public void action(JSONObject m) { }

    @Override public boolean sendMedia(byte[] frame) { return false; }

    @Override public void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        SelkiesSocket s = socket;
        socket = null;
        if (s != null) s.close(); // the TV gives the player number back
    }

    @Override public long bytesIn() {
        SelkiesSocket s = socket;
        return s == null ? 0 : s.bytesIn;
    }

    @Override public String game() { return gameName; }

    @Override public String host() { return hostName; }

    @Override public String dev() { return devWord; }
}
