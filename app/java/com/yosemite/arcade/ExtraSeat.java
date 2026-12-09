package com.yosemite.arcade;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

/**
 * One more player seat in a stream for a controller or phone on this TV. The stream server gives every connection
 * one gamepad slot and refuses the others, so a second player on the host's TV takes a participant seat of its
 * own, the way a friend's invite link does: an invite, the seat's token, the stream socket (no picture asked for)
 * and the room, where the host's {@link RoomLink} hands it the next free player number. Its pad's presses then go
 * out on this socket (see {@link StreamInput}). The stream connection is a {@link SeatLink}, as a phone controller's is.
 */
final class ExtraSeat implements SeatLink.Owner {

    interface Owner {
        /** A participant invite link for this game (network call; null when refused). */
        String invite();
        /** The seat got (or lost) its player slot, or reconnected: the pads have to be announced again. Any thread. */
        void seatChanged(ExtraSeat seat);
        /** Couldn't get a seat (the game is full, the server said no). Any thread. */
        void seatFailed(ExtraSeat seat, String why);
        /**
         * The host's own connection has had the server's answer (its seat, or none). Until then an extra seat waits to
         * connect: the server seats whoever comes first, and an extra seat back before the host took player 1 and left
         * the host "watching" (seen 2026-12-08 after a network cut). Any thread.
         */
        boolean hostAnswered();
    }

    final String name;
    private final String origin, directHost;
    private final Owner owner;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile SeatLink link;
    private RoomLink room;
    private volatile String token;
    private volatile boolean stopped;
    private int retries;
    /** The stream's gamepad index this seat drives, -1 until the room seats it. */
    volatile int index = -1;

    ExtraSeat(String streamOrigin, String directHost, String name, Owner owner) {
        this.origin = streamOrigin;
        this.directHost = directHost;
        this.name = name == null || name.trim().isEmpty() ? "Player" : name.trim();
        this.owner = owner;
    }

    /** Gets the seat (network: never on the main thread), then connects. */
    void open() {
        String link = owner.invite();
        String inv = link == null ? null : Uri.parse(link).getQueryParameter("invite");
        if (inv == null || inv.isEmpty()) { owner.seatFailed(this, "no invite"); return; }
        String station = StreamSession.station(link); // the invite is on the game's own stream seat
        StationApi.Seat seat = StationApi.seat(origin, station, inv);
        int code = seat.code;
        String t = seat.userToken;
        if (t.isEmpty()) { owner.seatFailed(this, code == 429 ? "the game is full" : "the server said no (" + code + ")"); return; }
        if (stopped) return;
        token = t;
        main.post(() -> {
            if (stopped) return;
            this.link = new SeatLink(WsRoute.of(origin, directHost), station, this);
            room = new RoomLink(origin, station, directHost, token, new RoomLink.Events() {
                @Override public void onPeople(String text) { }
                @Override public void onChat(String from, String text) { }
                @Override public void roomOpen() {
                    // a name the host's TV and friends see, and "a controller, by the TV" (as the phone page says
                    // it): the host seats it as the next free player and doesn't play voices from it
                    SeatLink.sayName(room, name);
                    SeatLink.sayKind(room, 2, RoomLink.LOCAL);
                }
            });
            room.start();
            connect();
        });
    }

    private final Runnable again = this::connect;

    private void connect() {
        SeatLink l = link;
        if (stopped || l == null) return;
        if (!owner.hostAnswered()) { main.removeCallbacks(again); main.postDelayed(again, 500); return; } // the host first
        l.connect(token); // (the connection before is closed first: one live connection per seat)
    }

    /** A message for this seat's pad (already carrying this seat's gamepad index). */
    void send(String m) {
        SelkiesSocket s = socket();
        if (s != null) s.sendText(m);
    }

    /** The same, reporting when it went out (the phone's own controller measuring its delay). */
    void send(String m, SelkiesSocket.Sent then) {
        SelkiesSocket s = socket();
        if (s != null) s.sendText(m, then);
    }

    private SelkiesSocket socket() {
        SeatLink l = link;
        return l == null ? null : l.socket();
    }

    /**
     * A new connection for this seat now. The main stream's connection was lost and is being made again: whatever
     * cut it cut this one too, and this one can't tell by itself (a seat that only sends hears nothing for
     * minutes on a quiet game, so silence is no sign here).
     */
    void reconnect() {
        if (stopped) return;
        SeatLink l = link;
        if (l == null || l.socket() == null) return; // (not connected a first time yet: that is still on its way)
        main.removeCallbacks(again); // (a retry already waiting)
        l.close();
        index = -1;
        owner.seatChanged(this);
        main.post(again);
    }

    void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        SeatLink l = link;
        if (l != null) l.close();
        RoomLink r = room;
        if (r != null) r.stop();
    }

    // ---- stream socket (SeatLink: only the current connection's events come here) --------------------------

    @Override public void opened(SelkiesSocket from) { retries = 0; }

    @Override
    public void seated(SelkiesSocket from, int at) {
        index = at;
        owner.seatChanged(this);
    }

    @Override
    public void closed(SelkiesSocket from, String why) {
        if (stopped) return;
        index = -1;
        owner.seatChanged(this);
        long wait = Math.min(15_000, 1000L << Math.min(retries++, 4));
        main.postDelayed(again, wait);
    }
}
