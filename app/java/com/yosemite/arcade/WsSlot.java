package com.yosemite.arcade;

/**
 * One websocket connection at a time for its owner: the one rule for retiring a connection (review 2026-12-08,
 * stream-pipeline K16). A new connection closes the one before ({@link #open}), and only the current connection's
 * events reach the owner, each with the socket it came from, so what the owner posts to another thread checks again
 * there ({@link #current}). A socket its owner closed never brings an onClosed (SelkiesSocket.ended); the slot also
 * stops a last message a replaced connection was already reading.
 */
final class WsSlot {

    /** The current connection's events, on its reading thread: post what touches the screen. */
    interface Listener {
        /** The handshake is done. */
        default void onOpen(SelkiesSocket from, String protocol) { }
        void onText(SelkiesSocket from, String text);
        /** Binary message; data is reused for the next message: copy what you keep. */
        default void onBinary(SelkiesSocket from, byte[] data, int len) { }
        /** The connection ended by itself (never after the slot closed or replaced it). */
        void onClosed(SelkiesSocket from, String why);
        /** A pong to pingTimed: the round trip, ns (reading thread). */
        default void onPong(SelkiesSocket from, long roundTripNs) { }
    }

    private volatile SelkiesSocket socket;

    /**
     * A new connection, the one before closed first. Not connected yet: set its options, then connect it. Its events
     * reach `to` while it is this slot's.
     */
    SelkiesSocket open(Listener to) {
        close();
        Heard heard = new Heard(to);
        SelkiesSocket s = new SelkiesSocket(heard);
        heard.mine = s;
        socket = s;
        return s;
    }

    /** The connection now, null between connections. */
    SelkiesSocket socket() { return socket; }

    /** Is this the connection now (an event posted to another thread checks again there)? */
    boolean current(SelkiesSocket s) { return s != null && s == socket; }

    /** Closes the connection now; nothing more of it reaches the owner. */
    void close() {
        SelkiesSocket s = socket;
        socket = null;
        if (s != null) s.close();
    }

    /**
     * The stream server sends a game's rumble inside a system message, {@code system,{"action":"rumble,0,0.385,0.000,2000"}}
     * (its own web client unwraps it: onsystemaction). Every reader here looks for {@code rumble,...}, so it is unwrapped
     * once, for the TV's stream and the phone controllers' seats alike. Any other text passes as it came.
     * Seen 2026-12-10 on both seats (Super Mario Party on Eden): before this, no game's rumble reached a controller.
     */
    static String unwrap(String t) {
        if (t == null || !t.startsWith("system,")) return t;
        int k = t.indexOf("\"action\"");
        if (k < 0) return t;
        int q = t.indexOf('"', t.indexOf(':', k) + 1);
        if (q < 0 || !t.startsWith("rumble,", q + 1)) return t;
        int end = t.indexOf('"', q + 1);
        return end < 0 ? t : t.substring(q + 1, end);
    }

    /** One connection's events, passed on while it is the slot's. */
    private final class Heard implements SelkiesSocket.Listener {
        private final Listener to;
        volatile SelkiesSocket mine; // set before it connects

        Heard(Listener to) { this.to = to; }

        @Override public void onOpen(String protocol) { if (current(mine)) to.onOpen(mine, protocol); }
        @Override public void onText(String text) { if (current(mine)) to.onText(mine, unwrap(text)); }
        @Override public void onBinary(byte[] data, int len) { if (current(mine)) to.onBinary(mine, data, len); }
        @Override public void onClosed(String why) { if (current(mine)) to.onClosed(mine, why); }
        @Override public void onPong(long ns) { if (current(mine)) to.onPong(mine, ns); }
    }
}
