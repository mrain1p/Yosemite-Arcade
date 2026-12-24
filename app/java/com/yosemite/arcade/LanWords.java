package com.yosemite.arcade;

/**
 * The words a phone and the TV's phone page say on its websocket (plain Java): one table for both Java sides, the TV
 * ({@link PhoneHub}) and this app as one of its phones ({@link PadLan}). phone.html's LAN mode speaks the same words
 * in its own copy (a page can't share Java); this doc is the line it follows.
 *
 *   Phone -> TV: hello,&lt;name&gt;[,&lt;seat&gt;] (wants a controller; seat = the TV's index of the seat it held before, -1 none)
 *                | b,&lt;index&gt;,&lt;value&gt; | a,&lt;index&gt;,&lt;value&gt; | k,&lt;key&gt;,&lt;0|1&gt; | m,&lt;dx&gt;,&lt;dy&gt; | mb,&lt;mask&gt;
 *                | chat,&lt;text&gt; | ping
 *   TV -> phone: slot,&lt;n&gt;,&lt;seat&gt; (the player number the game shows, then the TV's seat index) | slot,0 (none)
 *                | wait (between games) | game (a game started) | full | chat,&lt;from&gt;,&lt;text&gt; | rumble,&lt;ms&gt; | bye
 */
final class LanWords {
    private LanWords() { }

    /** A chat line is cut to this many characters (both ways). */
    static final int CHAT_MAX = 300;

    // ---- phone -> TV ------------------------------------------------------------------------------------------

    /** "hello,Sam,2": a controller, please; the seat it held before (-1: none). */
    static String hello(String name, int seat) { return "hello," + name + "," + seat; }

    /** "b,0,1" / "a,1,-0.5": a press as the TV's page reads it. */
    static String press(boolean button, int i, float v) {
        return (button ? "b," : "a,") + i + "," + (v == (int) v ? String.valueOf((int) v) : String.valueOf(v));
    }

    /** "k,f9,1": a key of the pad's keypad or key row. Null for a name the line can't carry (a comma). */
    static String key(String k, boolean down) { return k == null || k.indexOf(',') >= 0 ? null : "k," + k + "," + (down ? 1 : 0); }

    /** "m,3,-2": relative pointer movement, each way at most 200. */
    static String mouse(int dx, int dy) { return "m," + clamp(dx) + "," + clamp(dy); }

    /** "mb,1": the held mouse buttons (X11 mask: 1 left, 2 middle, 4 right, 8 wheel up, 16 wheel down), as phone.html sends them. */
    static String mouseButtons(int mask) { return "mb," + (mask & 31); }

    /** "chat,hi there": a phone's chat line (one line, at most CHAT_MAX), or null when there is nothing to say. */
    static String say(String text) {
        String t = text == null ? "" : text.replace('\n', ' ').trim();
        return t.isEmpty() ? null : "chat," + (t.length() > CHAT_MAX ? t.substring(0, CHAT_MAX) : t);
    }

    static final String PING = "ping";

    private static int clamp(int d) { return Math.max(-200, Math.min(200, d)); }

    /** One message from a phone, read by the TV. Fields not in its kind are 0 / "". */
    static final class Said {
        static final int OTHER = 0, HELLO = 1, PRESS = 2, KEY = 3, MOUSE = 4, MOUSE_BUTTONS = 5, CHAT = 6;
        final int kind;
        /** PRESS: a button (b) or a stick axis (a). KEY: down. */
        boolean button, down;
        /** PRESS: the index. MOUSE: dx. MOUSE_BUTTONS: the mask. HELLO: the seat named (-1 none). */
        int i = -1;
        /** PRESS: the value. */
        float v;
        /** MOUSE: dy. */
        int dy;
        /** HELLO: the name (as sent, not cleaned). KEY: the key. CHAT: the text (trimmed, at most CHAT_MAX). */
        String text = "";

        private Said(int kind) { this.kind = kind; }

        /** Reads a phone's message; anything it doesn't know, or can't read, is OTHER. */
        static Said read(String m) {
            if (m == null) return new Said(OTHER);
            try {
                if (m.startsWith("b,") || m.startsWith("a,")) {
                    String[] f = m.split(",");
                    if (f.length < 3) return new Said(OTHER);
                    Said s = new Said(PRESS);
                    s.button = m.charAt(0) == 'b';
                    s.i = Integer.parseInt(f[1]);
                    s.v = Float.parseFloat(f[2]);
                    return s;
                }
                if (m.startsWith("hello,")) {
                    String rest = m.substring(6);
                    Said s = new Said(HELLO);
                    s.text = helloName(rest);
                    s.i = helloSeat(rest);
                    return s;
                }
                if (m.startsWith("k,")) {
                    int c = m.lastIndexOf(',');
                    if (c <= 2) return new Said(OTHER);
                    Said s = new Said(KEY);
                    s.text = m.substring(2, c);
                    s.down = m.endsWith(",1");
                    return s;
                }
                if (m.startsWith("m,")) {
                    String[] f = m.split(",");
                    Said s = new Said(MOUSE);
                    s.i = Integer.parseInt(f[1]);
                    s.dy = Integer.parseInt(f[2]);
                    return s;
                }
                if (m.startsWith("mb,")) {
                    Said s = new Said(MOUSE_BUTTONS);
                    s.i = Integer.parseInt(m.substring(3));
                    return s;
                }
                if (m.startsWith("chat,")) {
                    String t = m.substring(5).trim();
                    if (t.length() > CHAT_MAX) t = t.substring(0, CHAT_MAX);
                    if (t.isEmpty()) return new Said(OTHER);
                    Said s = new Said(CHAT);
                    s.text = t;
                    return s;
                }
            } catch (RuntimeException unreadable) { // a number that isn't one, a missing field
                return new Said(OTHER);
            }
            return new Said(OTHER); // "ping" too: it only keeps the line alive
        }
    }

    /** The seat a hello names ("hello,&lt;name&gt;,&lt;seat&gt;": a page coming back asks for the one it let go), -1 for none. */
    static int helloSeat(String rest) {
        int c = rest.lastIndexOf(',');
        if (c < 0) return -1;
        try {
            int s = Integer.parseInt(rest.substring(c + 1).trim());
            return s >= 0 && s < PadBridge.SLOTS ? s : -1;
        } catch (NumberFormatException notASeat) { return -1; }
    }

    /** The name in a hello: all of it, less a trailing ",&lt;seat&gt;" (the page takes commas out of names). */
    static String helloName(String rest) {
        int c = rest.lastIndexOf(',');
        if (c < 0) return rest;
        try { Integer.parseInt(rest.substring(c + 1).trim()); return rest.substring(0, c); }
        catch (NumberFormatException notASeat) { return rest; }
    }

    // ---- TV -> phone ------------------------------------------------------------------------------------------

    /** "slot,3,1": player 3 as the game shows it, on the TV's seat 1; "slot,0" with no seat (seat &lt; 0). */
    static String slot(int n, int seat) { return seat < 0 ? "slot,0" : "slot," + n + "," + seat; }

    static final String WAIT = "wait", GAME = "game", FULL = "full", BYE = "bye";

    /** "chat,Sam,hi, there": a line from someone (commas and line breaks out of the name, the text on one line). */
    static String chat(String from, String text) {
        String t = text.replace('\n', ' ');
        return "chat," + clean(from) + "," + (t.length() > CHAT_MAX ? t.substring(0, CHAT_MAX) : t); // (cut both ways: a longer line breaks the phones' frame)
    }

    /** "rumble,120": this phone's player buzzes this long. */
    static String rumble(int ms) { return "rumble," + ms; }

    /** A name as the line carries it: no commas, one line. */
    static String clean(String s) { return Romm.plainName(s == null ? "" : s.replace(",", " ")); }

    /** One message from the TV, read by a phone. */
    static final class Heard {
        static final int OTHER = 0, SLOT = 1, WAIT = 2, GAME = 3, FULL = 4, CHAT = 5, RUMBLE = 6, BYE = 7;
        final int kind, n;
        /** For "slot,N,S": S, the TV's own index of the seat (asked for again after a reconnect); else -1. */
        int seat = -1;
        final String from, text;

        private Heard(int kind, int n, String from, String text) {
            this.kind = kind;
            this.n = n;
            this.from = from;
            this.text = text;
        }

        /** "slot,2,1" (an older TV sends "slot,2"), "wait", "game", "full", "chat,Sam,hi, there", "rumble,120", "bye". */
        static Heard read(String m) {
            if (m == null) return new Heard(OTHER, 0, "", "");
            if (m.startsWith("slot,")) {
                String[] f = m.substring(5).split(",");
                Heard s = new Heard(SLOT, num(f[0]), "", "");
                if (f.length > 1) s.seat = num(f[1]);
                return s;
            }
            if (m.equals(LanWords.WAIT)) return new Heard(WAIT, 0, "", "");
            if (m.equals(LanWords.GAME)) return new Heard(GAME, 0, "", "");
            if (m.equals(LanWords.FULL)) return new Heard(FULL, 0, "", "");
            if (m.equals(LanWords.BYE)) return new Heard(BYE, 0, "", "");
            if (m.startsWith("rumble,")) return new Heard(RUMBLE, num(m.substring(7)), "", "");
            if (m.startsWith("chat,")) {
                String r = m.substring(5);
                int c = r.indexOf(',');
                return c < 0 ? new Heard(OTHER, 0, "", "") : new Heard(CHAT, 0, r.substring(0, c), r.substring(c + 1));
            }
            return new Heard(OTHER, 0, "", "");
        }

        private static int num(String s) {
            try { return Integer.parseInt(s.trim()); } catch (Exception e) { return -1; }
        }
    }
}
