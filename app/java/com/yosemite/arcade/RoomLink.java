package com.yosemite.arcade;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/**
 * Arcade TV's place in the stream server's collaboration room (Webstation: wss://<stream>/streaming/ws/room?token=).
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
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.LinkedList<String> sent = new java.util.LinkedList<>();
    private final String origin, directHost, token;
    private final Events events;
    private SelkiesSocket socket;
    private boolean stopped, triedDirect;
    private int retries;
    private String myId;
    private final Map<String, String> online = new HashMap<>(); // publicId -> name, people seen online
    private final Map<String, String> roles = new HashMap<>();  // publicId -> "player" / "watching"
    private final java.util.Set<String> seated = new java.util.HashSet<>(); // guests we already gave a slot

    /** People in the room besides this TV: "name · player" / "name · watching". */
    synchronized java.util.List<String> people() {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (Map.Entry<String, String> e : online.entrySet()) out.add(e.getValue() + " · " + roles.get(e.getKey()));
        return out;
    }

    RoomLink(String streamOrigin, String directHost, String userToken, Events events) {
        this.origin = streamOrigin;
        this.directHost = directHost;
        this.token = userToken;
        this.events = events;
    }

    void start() {
        if (stopped) return;
        Uri u = Uri.parse(origin);
        boolean tls = "https".equals(u.getScheme());
        int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        String host = u.getHost();
        String tcpHost = tls && directHost != null && !triedDirect ? directHost : host;
        if (tcpHost.equals(directHost)) triedDirect = true;
        socket = new SelkiesSocket(this);
        socket.connect(tcpHost, port, tls ? host : null, host + (u.getPort() > 0 ? ":" + u.getPort() : ""),
                "/streaming/ws/room?token=" + Uri.encode(token), new String[0], origin);
    }

    void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        if (socket != null) socket.close();
    }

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

    @Override public void onOpen(String protocol) { retries = 0; }

    @Override public void onBinary(byte[] data, int len) { } // mic / webcam media of others: not played on the TV yet

    @Override
    public void onClosed(String why) {
        if (stopped) return;
        // the stream server restarts or Wi-Fi blinks: come back (the stream itself reconnects separately)
        long wait = Math.min(15_000, 1500L << Math.min(retries++, 4));
        main.postDelayed(this::start, wait);
    }

    @Override
    public void onText(String text) {
        JSONObject m;
        try { m = new JSONObject(text); } catch (Exception e) { return; }
        String type = m.optString("type");
        if ("state_update".equals(type)) people(m.optJSONArray("viewers"));
        else if ("chat_message".equals(type)) {
            String from = m.optString("username", m.optString("sender", "Someone"));
            String msg = m.optString("message", m.optString("text", ""));
            // the room sends our own messages back (phone chat goes out under the TV's name): already shown
            synchronized (sent) { if (sent.remove(msg)) return; }
            if (!msg.isEmpty()) main.post(() -> events.onChat(from, msg));
        }
    }

    /**
     * The host hands each guest player (an invite's participant seat, online, no slot yet) the next free player
     * slot, as the stream server's own page does when the host drags a gamepad onto them. Slots this TV's
     * controllers and phones use, and other guests' slots, are skipped. A guest with no free slot just watches.
     */
    private void seatGuests(JSONArray viewers) {
        java.util.Set<Integer> taken = new java.util.HashSet<>(events.localSlots());
        for (int i = 0; i < viewers.length(); i++) {
            JSONObject v = viewers.optJSONObject(i);
            if (v != null && !"controller".equals(v.optString("permission")) && !v.isNull("slot")) taken.add(v.optInt("slot"));
        }
        for (int i = 0; i < viewers.length(); i++) {
            JSONObject v = viewers.optJSONObject(i);
            if (v == null || !v.optBoolean("online") || !"participant".equals(v.optString("permission")) || !v.isNull("slot")) continue;
            String id = v.optString("publicId");
            if (id.isEmpty() || seated.contains(id)) continue;
            int slot = 0;
            for (int s = 1; s <= PadBridge.SLOTS && slot == 0; s++) if (!taken.contains(s)) slot = s;
            if (slot == 0) continue;
            taken.add(slot);
            seated.add(id);
            try {
                socket.sendText(new JSONObject().put("action", "assign_slot").put("viewer_public_id", id).put("slot", slot).toString());
                String line = v.optString("username", "A guest") + " is player " + slot;
                main.post(() -> events.onPeople(line));
            } catch (Exception ignored) { }
        }
    }

    private synchronized void people(JSONArray viewers) {
        if (viewers == null) return;
        Map<String, String> now = new HashMap<>();
        Map<String, String> what = new HashMap<>();
        for (int i = 0; i < viewers.length(); i++) {
            JSONObject v = viewers.optJSONObject(i);
            if (v == null || !v.optBoolean("online")) continue;
            String id = v.optString("publicId");
            String perm = v.optString("permission");
            if ("controller".equals(perm)) { myId = id; continue; } // that's this TV
            now.put(id, v.optString("username", "Someone"));
            what.put(id, "readonly".equals(perm) ? "is watching" : "joined as a player");
        }
        for (Map.Entry<String, String> e : now.entrySet()) {
            if (!online.containsKey(e.getKey())) {
                String line = e.getValue() + " " + what.get(e.getKey());
                main.post(() -> events.onPeople(line));
            }
        }
        for (Map.Entry<String, String> e : online.entrySet()) {
            if (!now.containsKey(e.getKey())) {
                String line = e.getValue() + " left";
                main.post(() -> events.onPeople(line));
            }
        }
        if (events.isHost()) seatGuests(viewers);
        online.clear();
        online.putAll(now);
        roles.clear();
        for (Map.Entry<String, String> e : what.entrySet()) roles.put(e.getKey(), e.getValue().contains("watch") ? "watching" : "player (from elsewhere)");
    }
}
