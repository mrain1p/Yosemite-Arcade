package com.yosemite.arcade;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * One more player seat in a stream for a controller or phone on this TV. The stream server gives every connection
 * one gamepad slot and refuses the others, so a second player on the host's TV takes a participant seat of its
 * own, the way a friend's invite link does: an invite, the seat's token, the stream socket (no picture asked for)
 * and the room, where the host's {@link RoomLink} hands it the next free player number. Its pad's presses then go
 * out on this socket (see {@link StreamInput}).
 */
final class ExtraSeat implements SelkiesSocket.Listener {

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
    private volatile SelkiesSocket socket;
    private RoomLink room;
    private volatile String token, station = "/streaming";
    private volatile boolean stopped, triedDirect;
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
        station = StreamSession.station(link); // the invite is on the game's own stream seat
        StationApi.Seat seat = StationApi.seat(origin, station, inv);
        int code = seat.code;
        String t = seat.userToken;
        if (t.isEmpty()) { owner.seatFailed(this, code == 429 ? "the game is full" : "the server said no (" + code + ")"); return; }
        if (stopped) return;
        token = t;
        main.post(() -> {
            if (stopped) return;
            room = new RoomLink(origin, station, directHost, token, new RoomLink.Events() {
                @Override public void onPeople(String text) { }
                @Override public void onChat(String from, String text) { }
                @Override public void roomOpen() {
                    // a name the host's TV and friends see, and "a controller, by the TV" (as the phone page says
                    // it): the host seats it as the next free player and doesn't play voices from it
                    try {
                        room.action(new JSONObject().put("action", "set_username").put("username", name.length() > 25 ? name.substring(0, 25) : name));
                        room.action(new JSONObject().put("action", "client_resolution").put("width", 2).put("height", RoomLink.LOCAL));
                    } catch (Exception ignored) { }
                }
            });
            room.start();
            connect();
        });
    }

    private final Runnable again = this::connect;

    private void connect() {
        if (stopped) return;
        if (!owner.hostAnswered()) { main.removeCallbacks(again); main.postDelayed(again, 500); return; } // the host first
        Uri u = Uri.parse(origin);
        boolean tls = "https".equals(u.getScheme());
        int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        String host = u.getHost();
        String tcpHost = tls && directHost != null && !triedDirect ? directHost : host;
        if (tcpHost.equals(directHost)) triedDirect = true;
        String b64 = Base64.encodeToString(token.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        SelkiesSocket old = socket;
        if (old != null) old.close(); // one live connection per seat, never two on the same token (SP-D9)
        SelkiesSocket s = new SelkiesSocket(this);
        socket = s;
        s.connect(tcpHost, port, tls ? host : null, host + (u.getPort() > 0 ? ":" + u.getPort() : ""),
                station + "/stream/api/websockets", new String[]{"selkies", "selkies.token." + b64}, origin);
    }

    /** A message for this seat's pad (already carrying this seat's gamepad index). */
    void send(String m) {
        SelkiesSocket s = socket;
        if (s != null) s.sendText(m);
    }

    /** The same, reporting when it went out (the phone's own controller measuring its delay). */
    void send(String m, SelkiesSocket.Sent then) {
        SelkiesSocket s = socket;
        if (s != null) s.sendText(m, then);
    }

    /**
     * A new connection for this seat now. The main stream's connection was lost and is being made again: whatever
     * cut it cut this one too, and this one can't tell by itself (a seat that only sends hears nothing for
     * minutes on a quiet game, so silence is no sign here).
     */
    void reconnect() {
        if (stopped) return;
        SelkiesSocket s = socket;
        if (s == null) return; // (not connected a first time yet: that is still on its way)
        main.removeCallbacks(again); // (a retry already waiting)
        socket = null;
        s.close();
        index = -1;
        owner.seatChanged(this);
        main.post(again);
    }

    void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        SelkiesSocket s = socket;
        if (s != null) s.close();
        RoomLink r = room;
        if (r != null) r.stop();
    }

    // ---- stream socket -----------------------------------------------------------------------------

    @Override public void onOpen(String protocol) { retries = 0; }

    @Override
    public void onText(String t) {
        if (t.startsWith("AUTH_SUCCESS")) { SelkiesSocket s = socket; if (s != null) s.sendText("STOP_VIDEO"); } // only a controller here
        if (t.startsWith("AUTH_SUCCESS,") || t.startsWith("ROLE_UPDATE,")) {
            int idx = -1;
            try {
                JSONObject o = new JSONObject(t.substring(t.indexOf(',') + 1));
                Object sl = o.opt("slot");
                if (sl instanceof Number) idx = ((Number) sl).intValue() - 1;
                else if (sl instanceof org.json.JSONArray && ((org.json.JSONArray) sl).length() > 0) idx = ((org.json.JSONArray) sl).optInt(0) - 1;
            } catch (Exception ignored) { }
            index = idx;
            owner.seatChanged(this);
        }
    }

    @Override public void onBinary(byte[] data, int len) { } // the game's sound reaches every seat: the TV plays it once, from the main one

    @Override
    public void onClosed(String why) {
        if (stopped) return;
        index = -1;
        owner.seatChanged(this);
        long wait = Math.min(15_000, 1000L << Math.min(retries++, 4));
        main.postDelayed(again, wait);
    }
}
