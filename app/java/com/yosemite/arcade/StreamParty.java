package com.yosemite.arcade;

import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * Everyone else in a stream besides this TV's own controllers: phones on the TV's Wi-Fi as controllers
 * (PhoneHub), the stream server's room (RoomLink: who's here, chat, seating guests; RoomMedia: friends' voices
 * and cameras on the TV), the phone page on the server's https address, and the Players & invites views.
 * Moved out of StreamActivity, which keeps the stream itself (session, connection, picture, sound, menu);
 * `a` is that screen.
 */
final class StreamParty {

    final StreamActivity a;

    StreamParty(StreamActivity a) { this.a = a; }


    PhoneHub hub;
    String hubUrl;
    /** Player slots (1-based) guests in the stream server's room hold now. */
    volatile java.util.Set<Integer> guestHeld = new java.util.HashSet<>();
    /** Arcade TV's phone page on the stream server's https address (mic and camera work there), or null. */
    volatile String phonePage;
    /** Where the server may hold the phone page: its own folder first, then RomM's resources folder (RomM before 5.5). */
    static final String[] PHONE_PAGE_PATHS = { "/arcade-tv/phone.html", "/assets/romm/resources/arcade-tv/phone.html" };

    /**
     * Null when the phone page at this address can be used; else why not. It has to be our page (a web app answers
     * any address with its own start page: the pad list next to it must be JSON) and it has to be allowed to run:
     * RomM 5.5 serves its resources folder with scripts switched off ("sandbox"), where the page opens and does nothing.
     */
    static String phonePageAt(String url) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setRequestMethod("HEAD");
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            if (c.getResponseCode() != 200) return "missing " + c.getResponseCode();
            String csp = c.getHeaderField("Content-Security-Policy");
            if (csp != null && (csp.contains("sandbox") || csp.contains("script-src 'none'") || csp.contains("default-src 'none'"))) return "locked";
            c.disconnect();
            c = (java.net.HttpURLConnection) new java.net.URL(url.replace("phone.html", "pad_index.json")).openConnection();
            c.setRequestMethod("HEAD");
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            String type = c.getContentType();
            if (c.getResponseCode() != 200 || type == null || !type.contains("json")) return "missing pads";
            return null;
        } catch (Exception e) {
            return "unreachable";
        } finally {
            if (c != null) c.disconnect();
        }
    }
    final java.util.LinkedList<String> chatLines = new java.util.LinkedList<>();

    void rememberChat(String from, String text) {
        chatLines.addLast(from + ":  " + text);
        while (chatLines.size() > 4) chatLines.removeFirst();
    }

    /** Phones on the TV's Wi-Fi: controllers as players 2-4, chat; started once the game runs. */
    void startPhoneHub() {
        if (hub != null) return; // phones play on a friend's game too (however we joined it), on our seat there
        hub = new PhoneHub(a, new PhoneHub.Host() {
            @Override public String gameName() { return a.gameName; }
            @Override public String consoleSlug() { return a.romJson == null ? "" : a.romJson.optString("platform_slug"); }
            @Override public String consoleName() { return a.platformName; }
            @Override public String invite(String permission) { return inviteLink(permission); }
            @Override public int claimSlot(String name) {
                final int[] got = {-1};
                final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                a.main.post(() -> {
                    // player 1 too when no controller holds it (the TV remote steps aside)
                    // (as a guest in someone's game we hold one seat: a phone can take it when no controller has)
                    int seats = a.input == null ? 0 : a.input.seats();
                    for (int s = 0; s < seats && got[0] < 0; s++) {
                        if (!a.pads.present(s) && a.input != null && !a.input.isExternal(s) && !guestHeld.contains(s + 1)) got[0] = s;
                    }
                    if (got[0] >= 0) {
                        a.input.externalConnect(got[0], name);
                        Overlays.notice(a, a.root, name + " joined with a phone as player " + (got[0] + 1));
                        DebugLog.add(a, DebugLog.EVENT, "Phone player " + (got[0] + 1) + ": " + name);
                    }
                    done.countDown();
                });
                try { done.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                return got[0];
            }
            @Override public void releaseSlot(int slot, String name) {
                a.main.post(() -> {
                    if (a.input != null) a.input.externalGone(slot);
                    DebugLog.add(a, DebugLog.EVENT, "Phone player " + (slot + 1) + " left: " + name);
                    if (!a.ending) Overlays.notice(a, a.root, name + " left (player " + (slot + 1) + ")");
                });
            }
            @Override public void input(int slot, boolean button, int index, float value) {
                StreamInput in = a.input;
                if (in != null) in.externalInput(slot, button, index, value);
            }
            @Override public void key(String name, boolean down) {
                StreamInput in = a.input;
                if (in != null) in.key(name, down);
            }
            @Override public void mouse(int dx, int dy) {
                StreamInput in = a.input;
                if (in != null) in.mouse(dx, dy);
            }
            @Override public void mouseButtons(int mask) {
                StreamInput in = a.input;
                if (in != null) in.mouseButtons(mask);
            }
            @Override public void chat(String from, String text) {
                a.main.post(() -> {
                    Overlays.notice(a, a.root, from + ":  " + text);
                    rememberChat(from, text);
                    if (room != null) room.chat(from + ": " + text);
                });
            }
        });
        hubUrl = hub.start();
        if (hubUrl == null) hub = null;
        Library.WORK.execute(this::findPhonePage); // not on the stream's own thread: the console claim's heartbeat runs there
    }

    volatile boolean phoneProbed;

    /**
     * Phones get Arcade TV's page from the stream server's own https address when the server has a copy
     * (RomM's resources folder: arcade-tv/phone.html): there the microphone and camera work, and the phone joins
     * the stream directly, at home or away. The link carries the invites after '#', so they never reach a log.
     */
    void findPhonePage() {
        if (phoneProbed) return;
        phoneProbed = true;
        if (a.streamOrigin == null || !a.streamOrigin.startsWith("https://")) return;
        String path = null, why = "none on the stream server";
        for (String p : PHONE_PAGE_PATHS) {
            String r = phonePageAt(a.streamOrigin + p);
            if (r == null) { path = p; break; }
            if (r.startsWith("locked")) why = "the server doesn't let it run in RomM's resources folder (RomM 5.5 switches scripts off there)";
        }
        if (path == null) {
            DebugLog.add(a, DebugLog.EVENT, "Phone page: " + why + ", phones use the TV's own page");
            return;
        }
        String play = inviteParam(inviteLink("participant")), watch = inviteParam(inviteLink("readonly"));
        if (play == null) return;
        String slug = a.romJson == null ? "" : a.romJson.optString("platform_slug");
        phonePage = a.streamOrigin + path + "?v=" + Uri.encode(BuildInfo.VERSION) + "#i=" + Uri.encode(play)
                + (watch != null ? "&w=" + Uri.encode(watch) : "") + "&g=" + Uri.encode(slug)
                + "&n=" + Uri.encode(a.gameName == null ? "" : a.gameName) + "&c=" + Uri.encode(a.platformName == null ? "" : a.platformName);
        DebugLog.add(a, DebugLog.EVENT, "Phone page: on the stream server (mic and camera work there)");
    }

    static String inviteParam(String link) {
        if (link == null) return null;
        try { String v = Uri.parse(link).getQueryParameter("invite"); return v == null || v.isEmpty() ? null : v; } catch (Exception e) { return null; }
    }

    /**
     * Players & invites (board "TV · Players & invites"): one QR for phones here (the TV's own page: play as
     * a controller, watch & talk, share links), who's here, recent chat; links for friends elsewhere; remove a
     * phone player.
     */
    void showInvites() {
        if (a.panel == null) return;
        if (!phoneProbed) { Library.WORK.execute(() -> { findPhonePage(); a.main.post(this::showInvites); }); return; }
        final String link = phonePage != null ? phonePage + "&tv=1" : hubUrl;
        if (link == null) { showInviteLinks(); return; }
        float k = StreamScreens.scale(a);
        LinearLayout row = new LinearLayout(a);
        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView qr = new ImageView(a);
        qr.setImageBitmap(Ui.qr(link, 600));
        qr.setBackgroundColor(Color.WHITE);
        int pad = Math.round(16 * k);
        qr.setPadding(pad, pad, pad, pad);
        left.addView(qr, new LinearLayout.LayoutParams(Math.round(340 * k), Math.round(340 * k)));
        TextView t1 = StreamScreens.text(a, k, "Scan to join on a phone", 26, StreamScreens.TEXT, true);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = Math.round(18 * k);
        left.addView(t1, l1);
        TextView t2 = StreamScreens.text(a, k, "On this Wi-Fi: play as a controller,\nwatch & talk, or share a link", 18, StreamScreens.MUTED, false);
        t2.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = Math.round(8 * k);
        left.addView(t2, l2);
        row.addView(left, new LinearLayout.LayoutParams(Math.round(440 * k), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        rl.leftMargin = Math.round(48 * k);
        row.addView(right, rl);
        right.addView(StreamScreens.text(a, k, "WHO'S HERE", 15, StreamScreens.DIM, true));
        java.util.List<String> who = new java.util.ArrayList<>();
        // in a friend's game the player number is the seat the host gave us (the room's list below says which)
        for (int s = 0; s < PadBridge.SLOTS; s++) if (a.pads.present(s)) who.add((a.joined ? "" : "P" + (s + 1) + "  ") + a.pads.name(s) + " · this TV");
        if (!a.pads.present(0) && (a.input == null || !a.input.isExternal(0)))
            who.add(0, guestHeld.contains(1) ? "TV remote · this TV · watching (connect a controller to play)" : a.joined ? "TV remote · this TV" : "P1  TV remote · this TV");
        java.util.Map<Integer, String> phones = hub == null ? new java.util.TreeMap<>() : hub.players();
        for (java.util.Map.Entry<Integer, String> e : phones.entrySet()) who.add((a.joined ? "" : "P" + (e.getKey() + 1) + "  ") + e.getValue() + " · phone");
        if (room != null) for (String p : room.people()) who.add(p);
        for (String w : who) {
            TextView v = StreamScreens.text(a, k, w, 21, StreamScreens.TEXT, false);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vl.topMargin = Math.round(10 * k);
            right.addView(v, vl);
        }
        if (!chatLines.isEmpty()) {
            TextView ch = StreamScreens.text(a, k, "CHAT", 15, StreamScreens.DIM, true);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = Math.round(22 * k);
            right.addView(ch, cl);
            for (String c : chatLines) {
                TextView v = StreamScreens.text(a, k, c, 18, StreamScreens.SOFT, false);
                LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                vl.topMargin = Math.round(6 * k);
                right.addView(v, vl);
            }
        }
        LinearLayout buttons = new LinearLayout(a);
        TextView links = StreamScreens.pill(a, k, "Links for friends elsewhere", false, this::showInviteLinks);
        buttons.addView(links, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(64 * k)));
        if (!phones.isEmpty()) {
            TextView remove = StreamScreens.pill(a, k, "Remove a phone player", false, this::removePhonePlayer);
            remove.setTextColor(Look.RED); // it takes someone out of the game
            LinearLayout.LayoutParams rml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(64 * k));
            rml.leftMargin = Math.round(14 * k);
            buttons.addView(remove, rml);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = Math.round(26 * k);
        right.addView(buttons, bl);
        a.panel.showSub("Players & invites", row);
        links.requestFocus();
    }

    /** Removes a phone player: their controller goes, and the phone page is closed (the QR changes too). */
    void removePhonePlayer() {
        if (hub == null) return;
        java.util.Map<Integer, String> phones = hub.players();
        if (phones.isEmpty()) return;
        String[] labels = new String[phones.size()];
        Runnable[] actions = new Runnable[phones.size()];
        int i = 0;
        for (java.util.Map.Entry<Integer, String> e : phones.entrySet()) {
            final int slot = e.getKey();
            final String name = e.getValue();
            labels[i] = "Remove " + name + " (player " + (slot + 1) + ")";
            actions[i] = () -> {
                // a new hub with a new secret: the removed phone can't come back without seeing the new QR
                java.util.Map<Integer, String> keep = hub.players();
                hub.stop();
                for (Integer s : keep.keySet()) if (a.input != null) a.input.externalGone(s);
                hub = null;
                hubUrl = null;
                startPhoneHub();
                Overlays.notice(a, a.root, name + " was removed · other phones scan the new code to come back");
                DebugLog.add(a, DebugLog.EVENT, "Phone player removed: " + name);
                if (a.panel != null) { a.panel.back(); showInvites(); }
            };
            i++;
        }
        a.panel.showSub("Remove a phone player", a.panel.choiceRow(labels, actions));
    }

    /** Invite QR codes from the stream server: a player (takes a free controller slot) and a viewer. */
    void showInviteLinks() {
        if (a.panel == null) return;
        Overlays.notice(a, a.root, "Making invite links…");
        Library.WORK.execute(() -> {
            String player = phonePage != null ? phonePage : inviteLink("participant"), viewer = inviteLink("readonly");
            a.main.post(() -> {
                if (a.panel == null) return;
                if (player == null && viewer == null) {
                    Overlays.notice(a, a.root, "The stream server didn't make an invite link");
                    return;
                }
                java.util.List<android.graphics.Bitmap> codes = new java.util.ArrayList<>();
                java.util.List<String> titles = new java.util.ArrayList<>(), lines = new java.util.ArrayList<>();
                if (player != null) { codes.add(Ui.qr(player, 600)); titles.add("Join as a player"); lines.add("Scan with a phone: it gets a controller on screen, or uses its own"); }
                if (viewer != null) { codes.add(Ui.qr(viewer, 600)); titles.add("Watch"); lines.add("Scan to watch along, without controls"); }
                a.panel.showSub("Players & invites", a.panel.qrRow(codes.toArray(new android.graphics.Bitmap[0]),
                        titles.toArray(new String[0]), lines.toArray(new String[0])));
            });
        });
    }

    /** The stream server's session context: our token for its own calls (invites, menu), our role, the emulator. */
    RoomLink room;
    RoomMedia roomMedia; // friends' voices + cameras on the TV
    volatile LocalMedia mine; // our own microphone / camera to them

    void loadRoomContext() {
        String r = roomCall("GET", "/streaming/api/session/context", null);
        if (r == null) return;
        try {
            JSONObject o = new JSONObject(r);
            String t = RommApi.str(o, "userToken");
            a.roomUserToken = t.isEmpty() ? a.token : t;
            // join the stream server's room: invited phones only get the picture while the controller is in it
            final String rt = a.roomUserToken;
            a.main.post(() -> {
                if (a.ending || room != null) return;
                roomMedia = new RoomMedia(a, a.root, StreamScreens.scale(a), a.store.roomMedia());
                final RoomMedia rm = roomMedia;
                room = new RoomLink(a.streamOrigin, a.directHost, rt, new RoomLink.Events() {
                    @Override public void onPeople(String text) {
                        Overlays.notice(a, a.root, text);
                        DebugLog.add(a, DebugLog.EVENT, "Stream room: " + text);
                    }
                    @Override public void onChat(String from, String text) {
                        Overlays.notice(a, a.root, from + ":  " + text);
                        rememberChat(from, text);
                        if (hub != null) hub.broadcastChat(from, text);
                    }
                    @Override public boolean isHost() { return !a.joined; }
                    @Override public boolean padHasKeys() { return StreamParty.this.padHasKeys(); }
                    @Override public java.util.Set<Integer> localSlots() {
                        // the stream slots this TV plays: our seat while a controller or phone is here (else a phone
                        // may take player 1 and the TV remote steps aside), plus the extra seats of players 2-4 here
                        StreamInput in = a.input;
                        return in == null ? new java.util.HashSet<>() : in.heldSlots();
                    }
                    @Override public void mediaPeople(java.util.Map<String, RoomMedia.Person> people) { rm.setPeople(people); }
                    @Override public void mediaFrame(byte[] data, int len) { rm.onFrame(data, len); }
                    @Override public void keyframeWanted() { LocalMedia m = mine; if (m != null) m.keyframe(); }
                    @Override public void roomOpen() { LocalMedia m = mine; if (m != null) m.announce(); }
                    @Override public void guestSlots(java.util.Set<Integer> slots) {
                        StreamInput in = a.input;
                        // our own extra seats show up in the room like guests: they're this TV
                        if (in != null) { slots = new java.util.HashSet<>(slots); slots.removeAll(in.extraSlots()); }
                        guestHeld = slots;
                        if (in != null) in.setGuestP1(slots.contains(1));
                    }
                });
                room.start();
                // this device's own microphone / camera (a phone with Arcade TV, a TV with a USB mic or webcam)
                final RoomLink r2 = room;
                mine = new LocalMedia(a, new LocalMedia.Sink() {
                    @Override public boolean frame(byte[] f) { return r2.sendMedia(f); }
                    @Override public void state(String kind, boolean on) {
                        try { r2.action(new JSONObject().put("action", kind + "_state").put("state", on ? 1 : 0)); } catch (Exception ignored) { }
                    }
                });
                if (a.store.sendMic() && LocalMedia.allowed(a, android.Manifest.permission.RECORD_AUDIO)) mine.setMic(true);
                if (a.store.sendCam() && LocalMedia.allowed(a, android.Manifest.permission.CAMERA)) mine.setCam(true);
            });
            if (a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Native stream: room context role " + RommApi.str(o, "userRole")
                    + ", emulator " + RommApi.str(o, "emulator"));
        } catch (Exception ignored) { }
    }

    private Boolean padKeys;

    /** True when the running console's touch pad has keyboard keys or a mouse pad (read from the pad files). */
    synchronized boolean padHasKeys() {
        if (padKeys != null) return padKeys;
        if (a.romJson == null) return false;
        boolean has = false;
        try {
            String slug = a.romJson.optString("platform_slug");
            String family = new JSONObject(asset("pad_index.json")).optString(slug, "Default");
            String pad = asset("pad_" + family + ".json");
            has = pad.contains("\"key:") || pad.contains("\"mouse:") || pad.contains("\"pointer\"");
        } catch (Exception ignored) { }
        return padKeys = has;
    }

    private String asset(String name) throws Exception {
        try (java.io.InputStream in = a.getAssets().open(name)) { return Romm.read(in); }
    }

    String inviteLink(String permission) {
        return StationApi.invite(a.streamOrigin, a.roomUserToken != null ? a.roomUserToken : a.token, permission);
    }

    /** A call to the stream server's own session API. Body text or null. */
    String roomCall(String method, String path, String json) {
        return StationApi.call(a.streamOrigin, a.roomUserToken != null ? a.roomUserToken : a.token, method, path, json);
    }
}
