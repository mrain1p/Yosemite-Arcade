package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * The stream connection of a seat of its own: this phone as a controller ({@link PadSeat}). The seat's token goes on
 * the stream socket, the picture is stopped at once (a controller only) unless the owner shows it ({@link Owner#picture}:
 * a DS or 3DS's lower screen on the phone, PadScreen), and the gamepad slot the server gives is read
 * from AUTH_SUCCESS / ROLE_UPDATE ({@link StationApi#slot}). One connection at a time ({@link WsSlot}): {@link #connect} closes the one
 * before, and only the current connection's events reach the owner, so a late line from a replaced one never sets the
 * slot (PP-D11).
 * The room half (names, the kind of player) is {@link #sayName} and {@link #sayKind}, on the seat's own RoomLink.
 */
final class SeatLink {

    /** What the current connection says. On its reading thread: post what touches the screen. */
    interface Owner {
        /** The connection is up (the server hasn't said the seat yet). */
        default void opened(SelkiesSocket from) { }
        /** The gamepad index the server gives this seat (player = index + 1), -1 none. */
        void seated(SelkiesSocket from, int index);
        /** Any other line (rumble). */
        default void text(SelkiesSocket from, String t) { }
        /** The connection ended by itself (never after this link closed or replaced it). */
        void closed(SelkiesSocket from, String why);
        /**
         * This seat shows the game's picture now: it is left to come. Asked once per connection, as the seat is given;
         * the seat has no word that starts a stopped picture again (StreamAway), so the owner connects again for one.
         */
        default boolean picture() { return false; }
        /** A frame of the picture (type 0x04, VideoPipe's). On the reading thread; the buffer is reused. */
        default void frame(SelkiesSocket from, byte[] d, int len) { }
    }

    private final WsRoute route;
    private final String station;
    private final Owner owner;
    private final WsSlot slot = new WsSlot();

    /** route: the stream address (its own, so its direct route is tried once for this seat); station: the seat's. */
    SeatLink(WsRoute route, String station, Owner owner) {
        this.route = route;
        this.station = station;
        this.owner = owner;
    }

    /** A new connection on this seat's token, the one before closed first. Returns it (its sender for the pad). */
    SelkiesSocket connect(String token) {
        // never two live connections on one token (SP-D9)
        SelkiesSocket s = slot.open(new WsSlot.Listener() {
            @Override public void onOpen(SelkiesSocket from, String protocol) { owner.opened(from); }
            @Override public void onText(SelkiesSocket from, String t) {
                if (t.startsWith("AUTH_SUCCESS") && !owner.picture()) from.sendText("STOP_VIDEO"); // a controller only: no picture
                if (t.startsWith("AUTH_SUCCESS,") || t.startsWith("ROLE_UPDATE,")) owner.seated(from, StationApi.slot(t.substring(t.indexOf(',') + 1)));
                else owner.text(from, t);
            }
            // (the game's sound reaches every seat: the TV plays it once)
            @Override public void onBinary(SelkiesSocket from, byte[] d, int len) {
                if (len > 12 && (d[0] & 0xFF) == 0x04) owner.frame(from, d, len);
            }
            @Override public void onClosed(SelkiesSocket from, String why) { owner.closed(from, why); }
        });
        s.connect(route, SelkiesSocket.streamPath(station), SelkiesSocket.streamProtocols(token));
        return s;
    }

    /** The connection now, null between connections. */
    SelkiesSocket socket() { return slot.socket(); }

    /** Is this the connection now (an event posted to the main thread checks again there)? */
    boolean current(SelkiesSocket s) { return slot.current(s); }

    /** Closes the connection now; nothing more of it reaches the owner. */
    void close() { slot.close(); }

    /** The name the host's TV and friends see in the room (at most 25 characters go out). */
    static void sayName(RoomLink room, String name) {
        if (room == null) return;
        try { room.action(new JSONObject().put("action", "set_username").put("username", name.length() > 25 ? name.substring(0, 25) : name)); }
        catch (Exception ignored) { }
    }

    /**
     * What kind of player this seat is, as the phone page says it (client_resolution): width 2 a controller, 3 one that
     * wants keys too; height the TV's number (RoomLink.LOCAL for one on this TV), 1 for none.
     */
    static void sayKind(RoomLink room, int width, int height) {
        if (room == null) return;
        try { room.action(new JSONObject().put("action", "client_resolution").put("width", width).put("height", height)); }
        catch (Exception ignored) { }
    }
}
