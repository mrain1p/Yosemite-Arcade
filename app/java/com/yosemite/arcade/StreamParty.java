package com.yosemite.arcade;

import android.net.Uri;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * Everyone else in a stream besides this TV's own controllers: phones on the TV's Wi-Fi as controllers
 * (PhoneHub), the stream server's room (RoomLink: who's here, chat, seating guests; RoomMedia: others' voices
 * and cameras on the TV), the phone page on the server's https address, and the game menu's Players & invites panels.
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
    /** Yosemite Arcade's phone page on the stream server's https address (mic and camera work there), or null. */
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

    /** Someone else is in this game's stream room (a guest TV, a phone on the server's page; for a guest, the host):
     *  then the game's own chat reaches them, no party or message thread needed. */
    private final java.util.LinkedHashMap<String, String> met = new java.util.LinkedHashMap<>(); // publicId -> name, as first seated
    private final java.util.Set<String> byTv = new java.util.HashSet<>(); // publicIds ever by this device's own TV

    /** The room's update: who held a seat, and which phones are by this TV (a phone's mark can come after its seat). */
    private synchronized void met(java.util.Map<String, String> seated, java.util.Set<String> here) {
        for (java.util.Map.Entry<String, String> e : seated.entrySet()) if (!met.containsKey(e.getKey())) met.put(e.getKey(), e.getValue());
        byTv.addAll(here);
    }

    /** Who played in this game with this device, whoever left before its end too (PlayedWith picks the People). */
    java.util.List<String> met() {
        RoomLink r = room;
        java.util.Set<String> now = r == null ? null : r.hereNow(); // (a phone's mark since the last update; outside our lock)
        synchronized (this) {
            if (now != null) byTv.addAll(now);
            return PlayedWith.seated(met, byTv);
        }
    }

    boolean roomHasOthers() {
        RoomLink r = room;
        if (r == null) return false;
        if (a.guest()) return true; // a guest is always with its host (the room's list leaves the host out)
        return !r.people().isEmpty();
    }

    /**
     * Someone else in the game takes the picture, so a keyframe asked here reaches them too (VideoPipe.shared): a guest
     * TV or phone, a watcher, the stream server's own page, a phone by this TV showing the touch screen. Phones that
     * only talk or are controllers take none. Main thread.
     */
    boolean othersSeePicture() {
        RoomLink r = room;
        return r != null && (r.othersTakePicture() || touchScreenElsewhere());
    }

    /**
     * The room has said who is in it at least once. Before that othersSeePicture is false because nothing is known:
     * a game gone back into, or a reconnect, may already have guests (StreamFormat.aloneNow). Any thread.
     */
    boolean roomListed() {
        RoomLink r = room;
        return r != null && r.listed();
    }

    /** A line to everyone in this game: the stream room (other TVs, phones on the server's page) and this TV's own phones. */
    void sayToRoom(String text) {
        if (text == null || text.trim().isEmpty()) return;
        RoomLink r = room;
        if (r != null) r.chat(text.trim());
        String me = Hangout.me();
        if (hub != null) hub.broadcastChat(me == null || me.isEmpty() ? "Host" : me, text.trim());
    }

    // ---- phones on the stream server's page and this TV's menu --------------------------------------------
    // Such a phone plays through the stream, so this TV never sees its presses. Two small frames ride the room's
    // media channel (the server passes on any frame type; our pages and TVs skip the ones they don't know):
    //   FRAME_MENU, from the TV: [id 8][0x50][0][1 = the menu is open, 0 = closed][this TV's number hi][lo] (one per
    //   number, RoomLink.numbers),
    //     repeated while it is open; a phone heeds only the TV whose code it scanned (every TV in the room sends it)
    //   FRAME_PAD, from a phone while the menu is open: [id 8][0x51][0 button / 1 axis][index][value]
    //   FRAME_HOME, from a phone that scanned a TV's code: [id 8][0x52][0][that TV's number hi][lo]: Home pressed,
    //     the game menu opens or closes on that TV only (frames go to the whole room; the number says whose)
    // Only a phone that scanned this TV's own code may work the menu (RoomLink.scannedHere: its number is this TV's,
    // host or guest; the host also keeps its three-strikes proof).
    // One more for cameras, between the app's own devices (RoomLink.wantKey; the room has no ask of its own):
    //   FRAME_KEY, from anyone whose tile of a friend's camera waits for its first full picture:
    //     [id 8][0x53][0][that camera's media id, 8 bytes]; only that device answers, at most once a second per asker
    // And the end of the game, from the host as it quits (RoomLink.sayEnding; heeded only from the controller's id):
    //   FRAME_END: [id 8][0x54][0][a JSON word: {pid, party_host, party_game} when the host is in a party, else {}]
    // And seats for a guest's device with more players than seats (RoomLink.askSeat; only the host gives or takes them):
    //   FRAME_SEAT: [id 8][0x55][op][slot]: 1 a guest asks for one more, 2 a guest gives slot back; from the host,
    //     3 none for you: [id 8][0x55][3][0][that guest's media id, 8 bytes]
    // And touch from a phone beside its TV with Touch on (a console with a touch screen: StreamTouchPad.touchScreen):
    //   FRAME_TOUCH: [id 8][0x56][buttons held, 1 = touching][that TV's number hi][lo][dx hi][lo][dy hi][lo] (signed):
    //     that TV moves its ring and touches with its own mouse (StreamInput.mouse / mouseButtons), as for a phone on its
    //     Wi-Fi page: only the host's mouse reaches the seat, so a phone by a guest TV has no touch
    static final int FRAME_MENU = 0x50, FRAME_PAD = 0x51, FRAME_HOME = 0x52, FRAME_KEY = 0x53, FRAME_END = 0x54, FRAME_SEAT = 0x55,
            FRAME_TOUCH = 0x56, FRAME_SCREEN = 0x57, FRAME_TOUCH_AT = 0x58;
    private boolean menuSaid;
    private long menuSaidAt;

    private final Runnable menuBeat = new Runnable() {
        @Override public void run() {
            RoomLink r = room;
            if (r == null || a.game.ending()) return;
            PhoneHub.Host h = phoneHost;
            boolean open = phonePage != null && h != null && h.menu() != null;
            long now = android.os.SystemClock.uptimeMillis();
            if (open != menuSaid || open && now - menuSaidAt > 700) {
                boolean sent = false;
                for (int n : RoomLink.numbers()) { // phones from an earlier run's code too (gone back in)
                    byte[] f = new byte[13];
                    f[8] = FRAME_MENU;
                    f[10] = (byte) (open ? 1 : 0);
                    f[11] = (byte) (n >> 8);
                    f[12] = (byte) n;
                    sent |= r.sendMedia(f);
                }
                if (sent) { menuSaid = open; menuSaidAt = now; }
            }
            a.main.postDelayed(this, 250);
        }
    };

    private void roomPad(RoomMedia rm, byte[] d) {
        String id = new String(d, 0, 8, java.nio.charset.StandardCharsets.US_ASCII);
        if (!rm.scannedHere(id)) return; // on a guest TV too: a phone by another TV works that TV's menu, not ours
        boolean button = d[9] == 0;
        Phones.roomInput(id, button, d[10] & 0xFF, button ? d[11] : d[11] / 100f);
    }

    /** A phone that scanned a TV's own code pressed Home: only the TV whose number it carries opens its menu. */
    private void roomHome(RoomMedia rm, byte[] d) {
        if (!RoomLink.isLocal(((d[10] & 0xFF) << 8) | (d[11] & 0xFF))) return;
        String id = new String(d, 0, 8, java.nio.charset.StandardCharsets.US_ASCII);
        if (!rm.scannedHere(id)) return; // its room number is ours too (the host: and no three wrong ones)
        a.main.post(a.menu::homePressed);
    }

    private final HeldTouch heldTouch = new HeldTouch();
    private String touchSaid = "";

    /**
     * Whose FRAME_TOUCH holds this TV's mouse button down (one mouse, so one phone at a time), and when it last said so.
     * A phone says its hold again every HeldTouch.AGAIN_MS (PadSeat's beat, phone.html's), so one that dropped mid-touch
     * (its Wi-Fi, its app killed, its page closed) lets go after QUIET_MS without a word, or as it leaves the room
     * (2026-12-12 review: the game's touch screen stayed pressed). Plain Java; any thread.
     */
    static final class HeldTouch {
        /** A phone holding a touch says so again this often; the TV lets go after QUIET_MS without a word from it. */
        static final long AGAIN_MS = 1000, QUIET_MS = 3500;
        private String by;
        private long heard;

        /** Phone id says mask (1: touching) at now (uptime ms): the mouse buttons to set now, or -1 for no change. */
        synchronized int said(String id, int mask, long now) {
            if (by != null && !by.equals(id)) return -1; // another phone holds it: its own release lets go
            if (mask != 0) {
                heard = now;
                if (by != null) return -1;
                by = id;
                return 1;
            }
            if (by == null) return -1;
            by = null;
            return 0;
        }

        /** Who is in the room now (media ids): a holder gone lets go (0), else -1. */
        synchronized int left(java.util.Set<String> here) {
            if (by == null || here.contains(by)) return -1;
            by = null;
            return 0;
        }

        /** At now: a holder quiet for QUIET_MS lets go (0), else -1. */
        synchronized int quiet(long now) {
            if (by == null || now - heard < QUIET_MS) return -1;
            by = null;
            return 0;
        }

        synchronized boolean held() { return by != null; }
    }

    /** A held touch whose phone went quiet: let go. Main thread, every AGAIN_MS while one is held. */
    private final Runnable touchQuiet = new Runnable() {
        @Override public void run() {
            if (heldTouch.quiet(android.os.SystemClock.uptimeMillis()) == 0) touchLetGo("its phone went quiet");
            else if (heldTouch.held()) a.main.postDelayed(this, HeldTouch.AGAIN_MS);
        }
    };

    /** The phone that held this TV's mouse button is gone (why): the button goes up. Any thread. */
    private void touchLetGo(String why) {
        StreamInput in = a.input;
        if (in != null) in.mouseButtons(0);
        DebugLog.add(a, DebugLog.EVENT, "Room: a phone's touch let go: " + why);
    }

    /**
     * A phone that scanned this TV's code, Touch on: its finger moves this TV's ring over the touch screen and touches
     * there (FRAME_TOUCH). Only on a console with one; a guest TV's mouse reaches nothing, so it is not sent. The
     * button is the holding phone's (HeldTouch): another's press waits, and only the holder's release lets go.
     */
    private void roomTouch(RoomMedia rm, byte[] d) {
        if (!RoomLink.isLocal(((d[10] & 0xFF) << 8) | (d[11] & 0xFF))) return;
        String id = new String(d, 0, 8, java.nio.charset.StandardCharsets.US_ASCII);
        StreamInput in = a.input;
        String no = !rm.scannedHere(id) ? "not a phone by this TV" : !touchConsole() ? "no touch screen on this console"
                : a.guest() ? "this TV is a guest: its mouse reaches nothing" : in == null ? "no stream yet" : null;
        if (!id.equals(touchSaid)) { // once per phone: whether its Touch works here, and if not, why
            touchSaid = id;
            DebugLog.add(a, DebugLog.EVENT, "Room: a phone's Touch " + (no == null ? "moves this TV's ring" : "is ignored: " + no)
                    + (no == null && !in.pointing() ? " (no touch screen placed in the picture yet)" : ""));
        }
        if (no != null) return;
        int dx = (short) (((d[12] & 0xFF) << 8) | (d[13] & 0xFF)), dy = (short) (((d[14] & 0xFF) << 8) | (d[15] & 0xFF));
        if (dx != 0 || dy != 0) in.mouse(Math.max(-200, Math.min(200, dx)), Math.max(-200, Math.min(200, dy)));
        int set = heldTouch.said(id, d[9] & 1, android.os.SystemClock.uptimeMillis());
        if (set < 0) return;
        in.mouseButtons(set);
        if (set == 1) { a.main.removeCallbacks(touchQuiet); a.main.postDelayed(touchQuiet, HeldTouch.AGAIN_MS); }
    }

    // ---- a phone by this TV shows the console's touch screen (PadScreen: a DS or 3DS's lower screen) -----------

    /** A phone that stops saying it shows the touch screen (PadSeat.SCREEN_MS) no longer does after this long. */
    static final long SCREEN_GONE_MS = 3 * PadSeat.SCREEN_MS + 500;
    /** Main thread: the phones by this TV that show it (by media id), and until when each counts (uptime ms). */
    private final java.util.Map<String, Long> screens = new java.util.HashMap<>();
    /** The phone whose finger is on the touch screen now, and where the mouse is held for it (seat px); null: none. */
    private volatile String atBy;
    private volatile int atX, atY;
    private String atSaid; // the phone whose first touch was logged (the room's thread)

    /**
     * A phone that scanned this TV's code asks (op 0) or says it shows the console's touch screen (op 1), every
     * PadSeat.SCREEN_MS while it does. The TV that started the game, on a console whose touch screen is a part of its
     * picture, answers each (op 2: "I touch for you") and shows the upper screen alone while a phone has the lower one
     * (StreamPlacing.placeTv). A guest's TV says nothing: its mouse reaches nothing, and the phone's Touch stays as it was.
     */
    private void roomScreen(RoomMedia rm, byte[] d) {
        int n = ((d[10] & 0xFF) << 8) | (d[11] & 0xFF), op = d[9] & 0xFF;
        if (op > 1 || !RoomLink.isLocal(n)) return;
        final String id = new String(d, 0, 8, java.nio.charset.StandardCharsets.US_ASCII);
        if (!rm.scannedHere(id) || a.guest() || !PadScreen.has(a.consoleSlug())) return;
        RoomLink r = room;
        if (r != null) r.sendMedia(PadSeat.screenBytes(n, 2));
        final boolean on = op == 1;
        a.main.post(() -> screenSaid(id, on));
    }

    /** Main thread: phone id shows the touch screen (again), or no longer. */
    private void screenSaid(String id, boolean on) {
        if (!Ui.alive(a)) return;
        boolean was = !screens.isEmpty();
        if (on) screens.put(id, android.os.SystemClock.uptimeMillis() + SCREEN_GONE_MS);
        else if (screens.remove(id) != null) letGoAt(id);
        a.main.removeCallbacks(screensGone);
        if (!screens.isEmpty()) a.main.postDelayed(screensGone, SCREEN_GONE_MS);
        screensChanged(was);
    }

    /** A phone that showed the touch screen went without a word (its app closed, its Wi-Fi dropped). */
    private final Runnable screensGone = new Runnable() {
        @Override public void run() {
            if (!Ui.alive(a)) return;
            boolean was = !screens.isEmpty();
            long now = android.os.SystemClock.uptimeMillis(), next = Long.MAX_VALUE;
            for (java.util.Iterator<java.util.Map.Entry<String, Long>> it = screens.entrySet().iterator(); it.hasNext(); ) {
                java.util.Map.Entry<String, Long> e = it.next();
                if (e.getValue() <= now) { it.remove(); letGoAt(e.getKey()); }
                else next = Math.min(next, e.getValue());
            }
            if (next != Long.MAX_VALUE) a.main.postDelayed(this, next - now + 50);
            screensChanged(was);
        }
    };

    private void screensChanged(boolean was) {
        if (was == !screens.isEmpty()) return;
        DebugLog.add(a, DebugLog.EVENT, was ? "Room: no phone shows the touch screen any more: both screens here again"
                : "Room: a phone shows the touch screen: the upper screen alone here");
        a.placing.cameras(); // (a TV: the picture placed again, StreamPlacing.placeTv)
    }

    /** A phone by this TV shows the console's touch screen now: this TV shows the upper screen alone. Main thread. */
    boolean touchScreenElsewhere() { return !screens.isEmpty(); }

    /** The phone that went still held the touch screen: let go where it was. */
    private void letGoAt(String id) {
        if (!id.equals(atBy)) return;
        atBy = null;
        StreamInput in = a.input;
        if (in != null) in.pointerAt(atX, atY, false);
    }

    /**
     * A finger on the touch screen a phone by this TV shows (FRAME_TOUCH_AT): u, v across that screen (0..65535), held or
     * let go. This TV touches there with its own mouse (the seat hears no other: only the TV that started the game).
     */
    private void roomTouchAt(RoomMedia rm, byte[] d) {
        if (!RoomLink.isLocal(((d[10] & 0xFF) << 8) | (d[11] & 0xFF))) return;
        String id = new String(d, 0, 8, java.nio.charset.StandardCharsets.US_ASCII);
        StreamInput in = a.input;
        String slug = a.consoleSlug();
        float[] scr = StreamTouchPad.touchScreen(slug);
        if (!rm.scannedHere(id) || a.guest() || in == null || scr == null) return;
        int[] p = touchAt(d, slug, scr, a.deskSize());
        boolean held = (d[9] & 1) != 0;
        if (!id.equals(atSaid)) { // once per phone
            atSaid = id;
            DebugLog.add(a, DebugLog.EVENT, "Room: a phone's finger on the touch screen it shows is this TV's mouse (first at " + p[0] + "," + p[1]
                    + " of " + a.deskSize()[0] + "x" + a.deskSize()[1] + ")");
        }
        atX = p[0];
        atY = p[1];
        atBy = held ? id : null;
        in.pointerAt(p[0], p[1], held);
    }

    /** Where a FRAME_TOUCH_AT points in the seat's display of desk {width, height} px: {x, y} (StreamTouchPad.desk). */
    static int[] touchAt(byte[] d, String slug, float[] scr, int[] desk) {
        float u = ((((d[12] & 0xFF) << 8) | (d[13] & 0xFF))) / 65535f, v = ((((d[14] & 0xFF) << 8) | (d[15] & 0xFF))) / 65535f;
        float[] g = GameLayout.gameIn(StreamTouchPad.shape(slug, false)[0], desk[0] / (float) desk[1]);
        return StreamTouchPad.desk(u, v, g, scr, desk[0], desk[1]);
    }

    /** True for a console with a touch screen (StreamTouchPad.touchScreen): a phone's Touch moves the ring and touches. */
    boolean touchConsole() { return StreamTouchPad.touchScreen(a.consoleSlug()) != null; }

    /** This game's side of the app-wide phone page (Phones): attached while the game runs. */
    PhoneHub.Host phoneHost;

    /**
     * Phones on the TV's Wi-Fi: controllers as players 2-4, chat; once the game runs. The phone page is the app's
     * (Phones): phones already waiting on it get their seats now, without scanning again.
     */
    /** The phone page was started again under the game (Remove the phones) or moved address: the one in use now, and its code. */
    final Runnable newCode = () -> {
        PhoneHub now = Phones.hub();
        if (hub == null || now == null) return;
        hub = now;
        hubUrl = Phones.url();
    };

    void startPhoneHub() {
        if (hub != null) return; // phones play on a friend's game too (however we joined it), on our seat there
        phoneHost = new PhoneHub.Host() {
            @Override public String gameName() { return a.gameName; }
            @Override public String consoleSlug() { return a.consoleSlug(); }
            @Override public String consoleName() { return a.platformName; }
            @Override public String invite(String permission) { return inviteLink(permission); }
            @Override public int claimSlot(String name, int prefer) {
                // on the main thread, where the game's seats live; a wait that gave up (the phone hears "full" /
                // "slot,0") seats nobody later (Ui.callAndWait)
                return Ui.callAndWait(a.main, () -> {
                    // Seats.pick, the lobby's rule too: player 1 while no controller holds it or is switched on to take
                    // it back (the TV remote is no player), then the phone's number from before (it waited between games
                    // with it). As a guest in someone's game we hold one seat: a phone can take it when no controller has.
                    // Never the seat a controller here is playing on: with every seat in use the phone waits.
                    if (a.watch.watching()) a.seating.takeSeat(true); // a phone that scans in to play ends this device's watching
                    StreamInput in = a.input;
                    int seats = in == null || !in.roomForOne() ? 0 : in.seats();
                    int got = Seats.pick(seats, s -> !a.pads.present(s) && !in.isExternal(s) && !guestHeld.contains(s + 1),
                            s -> a.pads.keptForController(s, null), prefer, -1);
                    if (got >= 0) {
                        clearHeld(got);
                        in.externalConnect(got, name, heldHook(got));
                        a.placing.playersChanged(); // (on slot 0 with no seat list the mapping doesn't change: no onSeats)
                        Overlays.person(a, a.root, name, name + " joined with a phone  ·  player " + a.seatOf(got));
                        DebugLog.add(a, DebugLog.EVENT, "Phone player " + a.seatOf(got) + ": " + name
                                + (a.seatOf(got) != got + 1 ? " (seat " + (got + 1) + " on this TV)" : ""));
                    }
                    return got;
                }, -1);
            }
            @Override public int seatShown(int slot) { return a.seatOf(slot); }
            @Override public byte[] cover() { return a.coverBytes(); }
            @Override public android.app.Activity menu() {
                if (!a.inFront) return TvActivity.front(); // one of our screens over the game (Players & controllers)
                return a.panel != null || !a.game.ran() ? a : null;
            }
            @Override public void home() { a.main.post(a.menu::homePressed); }
            @Override public void releaseSlot(int slot, String name) {
                a.main.post(() -> {
                    int seat = a.seatOf(slot);
                    clearHeld(slot);
                    if (a.input != null) a.input.externalGone(slot);
                    a.placing.playersChanged();
                    DebugLog.add(a, DebugLog.EVENT, "Phone player " + seat + " left: " + name);
                    if (!a.game.ending()) Overlays.person(a, a.root, name, name + " left  ·  was player " + seat);
                });
            }
            @Override public void input(int slot, boolean button, int index, float value) {
                StreamInput in = a.input;
                synchronized (heldByPhone) {
                    keep(slot, button, index, value);
                    if (in != null) in.externalInput(slot, button, index, value);
                }
            }
            @Override public void key(String name, boolean down) {
                StreamInput in = a.input;
                if (in != null && padHasKeys()) in.key(name, down); // (only where this console's pad has keys)
            }
            @Override public void mouse(int dx, int dy) {
                StreamInput in = a.input;
                if (in != null && (padHasKeys() || touchConsole())) in.mouse(Math.max(-200, Math.min(200, dx)), Math.max(-200, Math.min(200, dy)));
            }
            @Override public void mouseButtons(int mask) {
                StreamInput in = a.input;
                if (in != null && (padHasKeys() || touchConsole())) in.mouseButtons(mask); // (the whole mask: StreamInput keeps the five buttons)
            }
            @Override public void chat(String from, String text) {
                a.main.post(() -> {
                    if (!a.chat.bridgesParty()) a.lineIn(from, text); // (else its party card)
                    rememberChat(from, text);
                    a.chat.heard(from, text, true);
                    if (room != null) room.chat(from + ": " + text);
                });
            }
        };
        hub = Phones.attach(a, phoneHost);
        hubUrl = Phones.url();
        Phones.onNewCode.add(newCode);
        Work.NET.execute(this::findPhonePage); // not on the stream's own thread: the console claim's heartbeat runs there
    }

    volatile boolean phoneProbed;

    /**
     * Phones get Yosemite Arcade's page from the stream server's own https address when the server has a copy
     * (RomM's resources folder: arcade-tv/phone.html): there the microphone and camera work, and the phone joins
     * the stream directly, at home or away. The link carries the invites after '#', so they never reach a log.
     */
    void findPhonePage() {
        // "probed" is said when the look is over, not when it starts: until then phoneLink has no answer, instead of
        // the TV's own page for a server that has the https one (review 2026-12-24, 15). A second caller waits here.
        synchronized (phoneProbe) {
            if (phoneProbed) return;
            try { lookForPhonePage(); } finally { phoneProbed = true; }
        }
    }

    private final Object phoneProbe = new Object();

    private void lookForPhonePage() {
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
        phonePath = path;
        makePhonePage(0);
    }

    /** Where the phone page was found on the stream server (findPhonePage), for makePhonePage. */
    private volatile String phonePath;

    /**
     * Builds phonePage from the path found. An invite the stream server didn't give (the room can still be starting)
     * is asked for again a few times, 10 s apart; meanwhile phones get the TV's own page. Not on the main thread.
     */
    private void makePhonePage(final int tries) {
        if (a.guest()) { // a guest's token makes no invites (four refusals 10 s apart, seen on 0.27.33): its own page
            DebugLog.add(a, DebugLog.EVENT, "Phone page: a guest's phones use the TV's own page");
            return;
        }
        String path = phonePath;
        String play = inviteParam(inviteLink("participant")), watch = inviteParam(inviteLink("readonly"));
        if (play == null) {
            if (tries < 3) a.main.postDelayed(() -> { if (!a.game.ending()) Work.NET.execute(() -> makePhonePage(tries + 1)); }, 10_000);
            else DebugLog.add(a, DebugLog.EVENT, "Phone page: no invite from the stream server, phones use the TV's own page");
            return;
        }
        String slug = a.consoleSlug();
        phonePage = a.streamOrigin + path + "?v=" + Uri.encode(BuildInfo.VERSION) + "#i=" + Uri.encode(play)
                + (watch != null ? "&w=" + Uri.encode(watch) : "") + "&g=" + Uri.encode(slug)
                + "&n=" + Uri.encode(a.gameName == null ? "" : a.gameName) + "&c=" + Uri.encode(a.platformName == null ? "" : a.platformName)
                + "&s=" + Uri.encode(a.station) // the game's own seat: a page without it would join the first seat
                + (Device.touch(a) ? "&d=" + Uri.encode(Device.kind(a)) : "") // the host's device word ("the phone"); the page says "TV" without it
                + (UiPrefs.accent(a) != 0 ? "&ac=" + UiPrefs.accentId(a) : "") // this device's accent colour; the page is purple without it
                + coverParam();
        DebugLog.add(a, DebugLog.EVENT, "Phone page: on the stream server (mic and camera work there)");
    }

    /** "&a=<the cover's path under RomM's resources>" for the page's game picture, or "". */
    private String coverParam() {
        String c = a.romJson == null ? "" : RommApi.str(a.romJson, "path_cover_large");
        if (c.isEmpty() && a.romJson != null) c = RommApi.str(a.romJson, "path_cover_small");
        c = c.replaceFirst("^/?(assets/romm/resources/)?", "");
        return c.isEmpty() || c.contains("..") ? "" : "&a=" + Uri.encode(c);
    }

    static String inviteParam(String link) {
        if (link == null) return null;
        try { String v = Uri.parse(link).getQueryParameter("invite"); return v == null || v.isEmpty() ? null : v; } catch (Exception e) { return null; }
    }

    private static final String[] SEAT_WORDS = {"no", "one", "two", "three", "four"};

    /** Someone in this game, for the menu's faces and WHO'S HERE. */
    static final class Person {
        String name, value;
        int color;
        boolean you;   // this device (the first controller or finger pad here; with neither, the device itself)
        boolean local; // a controller, the finger pad or this device itself: nobody to write to
        int seat;      // 1-based player number, 0 = none (watching / talking)
    }

    /**
     * What the game menu's Party tab shows of who is here (its header's others and its seat lines), as one string: a
     * Party tab open while the room changes is drawn again only when this changes, not on every room update.
     */
    static String shownAs(java.util.List<Person> here, java.util.List<String> others) {
        StringBuilder b = new StringBuilder();
        for (Person p : here) b.append(p.name).append('|').append(p.seat).append('|').append(p.value).append('|').append(p.you).append('\n');
        b.append("others:");
        for (String o : others) b.append(o).append('\n');
        return b.toString();
    }

    /** A row for something on this device itself, named as the player calls it ("This TV", "This phone"). */
    private Person local(int seat, String what) {
        Person p = person(Device.hereCap(a), seat, what);
        p.local = true;
        return p;
    }

    /**
     * Everyone in this game: this TV's controllers, phones on its Wi-Fi, people in the stream room. The TV remote is
     * never a player or a row: with no controller and no finger pad here, one "You" row says this device watches (a
     * guest's TV: the seat the host's game gave it, "no controller yet"; a phone on this TV's page that plays that
     * seat holds it instead, and this device watches).
     */
    java.util.List<Person> whoIsHere() {
        java.util.List<Person> out = new java.util.ArrayList<>();
        boolean host = !a.guest();
        // in a friend's game the player numbers are the seats the host gave us (one more for each player here that the
        // host had room for, GuestSeats): each player shows the one it plays on, 0 while it waits for one
        java.util.Set<Integer> mine = a.input == null ? new java.util.HashSet<>() : a.input.heldSlots();
        int guestSeat = 0;
        for (int s : mine) if (guestSeat == 0 || s < guestSeat) guestSeat = s;
        // a device that chose to watch is one "You · watching" row, whatever controllers lie around it
        final boolean sitsOut = a.input != null && a.input.sittingOut();
        if (sitsOut) guestSeat = 0;
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (sitsOut || !a.pads.present(s)) continue;
            out.add(local(host ? a.seatOf(s) : a.input == null ? 0 : a.input.seatNow(s), a.pads.name(s)));
        }
        // a phone or tablet playing by finger (StreamTouchPad): its seat is this device's own, so it is "You" too
        int touch = a.touchPad == null ? -1 : a.touchPad.slot();
        if (touch >= 0 && !sitsOut) out.add(local(host ? a.seatOf(touch) : a.input == null ? 0 : a.input.seatNow(touch), "touch controller"));
        if (out.isEmpty()) {
            // a guest's TV keeps the seat the host's game gives it (the room list below names it); its words never
            // become "player 2 · watching". A phone or tablet with its finger controller hidden watches, as before.
            // a phone on this TV's page may already play our seat: then this device itself only watches
            boolean phonePlays = a.input != null && a.input.anyPlayers();
            boolean seatHere = !sitsOut && !host && !phonePlays && Device.tv(a) && a.input != null && a.input.seats() > 0;
            out.add(local(host || phonePlays ? 0 : guestSeat, seatHere ? "no controller yet" : "watching"));
        }
        if (!out.isEmpty()) { out.get(0).you = true; out.get(0).name = "You"; }
        java.util.Map<Integer, String> phones = hub == null ? new java.util.TreeMap<>() : hub.players();
        // a guest's phones on this TV's Wi-Fi: each the seat it plays (0 while it waits for one)
        for (java.util.Map.Entry<Integer, String> e : phones.entrySet()) {
            out.add(person(e.getValue(), host ? a.seatOf(e.getKey()) : a.input == null ? 0 : a.input.seatNow(e.getKey()), "phone"));
        }
        if (room != null) for (String r : room.people()) {
            int dot = r.lastIndexOf(" · ");
            String name = dot < 0 ? r : r.substring(0, dot), role = dot < 0 ? "" : r.substring(dot + 3);
            int seat = 0;
            if (role.startsWith("player ")) { try { seat = Integer.parseInt(role.substring(7).trim()); } catch (Exception ignored) { } }
            // a guest TV is in the room's list itself (the room leaves out only the host): that's "You" above
            if (!host && seat > 0 && mine.contains(seat)) continue;
            // ...also with no controller here (nothing holds our slot yet): one row, with the seat the room gave us
            if (!host && name.equalsIgnoreCase(Hangout.me()) && !out.isEmpty() && out.get(0).you) {
                Person you = out.get(0);
                if (you.seat == 0 && seat > 0 && !sitsOut) {
                    Person p = person("You", seat, you.value);
                    p.you = true;
                    p.local = true;
                    out.set(0, p);
                }
                continue;
            }
            out.add(person(name, seat, seat > 0 ? null : role));
        }
        if (!host) { // a guest's room list has no host: put them first, as drawn ("Sam · you · Alex")
            String h = a.getIntent().getStringExtra(StreamActivity.EXTRA_JOIN_HOST);
            if (h == null || h.isEmpty()) h = a.inviteHost;
            if (h != null && !h.isEmpty()) out.add(0, person(h, 0, "host"));
        }
        return out;
    }

    /** True when `now` (the room's guests' seats) has a seat `before` didn't: someone took one. */
    static boolean tookSeat(java.util.Set<Integer> before, java.util.Set<Integer> now) {
        if (now == null) return false;
        for (Integer s : now) if (before == null || !before.contains(s)) return true;
        return false;
    }

    /** The seats nobody holds, 1-based: the host can add a player to each (none on a guest's TV). */
    java.util.List<Integer> freeSeats(java.util.List<Person> here) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        if (a.guest() || a.input == null) return out;
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        for (Person x : here) if (x.seat > 0) taken.add(x.seat);
        int seatCount = Math.min(4, a.input.seats());
        for (int s = 1; s <= seatCount; s++) if (!taken.contains(s) && !guestHeld.contains(s)) out.add(s);
        return out;
    }

    /** value: "player 2 · phone", "player 2 · no controller yet", "watching". */
    private static Person person(String name, int seat, String what) {
        Person p = new Person();
        p.name = name;
        p.seat = seat;
        p.color = seat >= 1 && seat <= Look.SEATS.length ? Look.SEATS[seat - 1] : Look.face(name);
        p.value = seat > 0 ? "player " + seat + (what == null || what.isEmpty() ? "" : " · " + what) : what;
        return p;
    }

    /** The phone page's address for a code, once looked for (findPhonePage); null when this TV has none. */
    // ---- What each phone on this TV's Wi-Fi holds right now (its page says every change once). A stream that connects
    // again starts with nothing pressed, and the page would not say a held button again: the TV does it for it, when
    // that phone's pad is new to the seat (StreamInput.externalConnect). Kept and sent under one lock, so a lift and a
    // re-say never cross; a phone that left holds nothing.
    private final java.util.Map<Integer, float[][]> heldByPhone = new java.util.HashMap<>();

    private void keep(int slot, boolean button, int index, float value) {
        float[][] h = heldByPhone.get(slot);
        if (h == null) heldByPhone.put(slot, h = new float[][]{new float[32], new float[4]});
        float[] to = button ? h[0] : h[1];
        if (index >= 0 && index < to.length) to[index] = value;
    }

    private void clearHeld(int slot) { synchronized (heldByPhone) { heldByPhone.remove(slot); } }

    /** For StreamInput.externalConnect: says again what the phone on this slot holds. */
    Runnable heldHook(final int slot) {
        return () -> {
            synchronized (heldByPhone) {
                StreamInput in = a.input;
                float[][] h = heldByPhone.get(slot);
                if (in == null || h == null) return;
                for (int i = 0; i < h[0].length; i++) if (h[0][i] != 0f) in.externalInput(slot, true, i, h[0][i]);
                for (int i = 0; i < h[1].length; i++) if (h[1][i] != 0f) in.externalInput(slot, false, i, h[1][i]);
            }
        };
    }

    String phoneLink() { return !phoneProbed ? null : phonePage != null ? phonePage + "&tv=" + RoomLink.localKey() : hubUrl; }

    private PlayersKit kit;

    /** The Players panels both game menus share (PlayersKit): over a stream, leaving the screen saves and quits. */
    PlayersKit kit() {
        if (kit == null) kit = new PlayersKit(a, new PlayersKit.Host() {
            @Override public PlayMenu menu() { return a.panel; }
            @Override public void backToGame() { a.menu.closeMenu(); }
            @Override public void notice(String text) { Overlays.notice(a, a.root, text); }
            @Override public void padNotice(String text) { Toasts.show(a, a.root, text, 4000, Toasts.PAD); }
            @Override public boolean leavingEndsGame() { return true; }
        });
        return kit;
    }

    /**
     * Players & invites (board MenuPlayers): one QR for phones here (the TV's own page: play as a controller, watch
     * and talk, share links), who's here with their seats, the last chat line, invites (people on your server,
     * friends elsewhere), removing a phone player, and this device's own mic and camera when it has them.
     */
    void showInvites() {
        final PlayMenu m = a.panel;
        if (m == null) return;
        if (!phoneProbed) {
            // the phone-page check takes a moment: open the panel only if the menu still shows what asked for it
            final PlayMenu.Panel asked = m.top();
            Work.NET.execute(() -> { findPhonePage(); a.main.post(() -> { if (a.panel == m && m.top() == asked) showInvites(); }); });
            return;
        }
        int seatCount = a.input == null ? 0 : Math.min(4, a.input.seats());
        boolean hosting = !a.guest();
        // (the board says "Seats follow the console: GameCube has four"; the app doesn't know a console's seat count,
        // only how many seats the stream gives: so say that)
        PlayMenu.Panel p = kit().players(m, hosting && seatCount > 1
                ? "Up to " + SEAT_WORDS[seatCount] + " players: controllers on " + Device.here(a) + ", phones and other people."
                : "The game keeps running while you're here.");
        final String link = phonePage != null ? phonePage + "&tv=" + RoomLink.localKey() : hubUrl;
        if (link != null) {
            p.add(m.qrBlock(Ui.qr(link, 480), "On " + Device.here(a), "Scan to join on a phone",
                    phonePage != null ? "Touch pad, watch, or just talk." : "Touch pad or watch.", // (only the https page talks)
                    () -> PlayMenu.bigQr(a, PlayersKit.SCAN, link)));
        }
        p.head("Who's here");
        java.util.List<Person> here = whoIsHere();
        for (Person x : here) p.person(x.name, x.color, x.value);
        PlayMenu.Row firstSeat = kit().seats(p, freeSeats(here), "controller, phone or someone", this::addPlayer);
        if (!chatLines.isEmpty()) {
            p.head("Chat");
            String last = chatLines.getLast();
            int cut = last.indexOf(": ");
            android.text.SpannableStringBuilder line = new android.text.SpannableStringBuilder();
            if (cut > 0) { // "Sam one more lap? · 2 earlier": the name in lavender, the count dimmer
                line.append(last.substring(0, cut), new android.text.style.ForegroundColorSpan(PlayMenu.SUB), 0);
                line.append(" ").append(last.substring(cut + 2).trim());
            } else line.append(last);
            if (chatLines.size() > 1) line.append("  · " + (chatLines.size() - 1) + " earlier",
                    new android.text.style.ForegroundColorSpan(Look.DIM), 0);
            p.line(line);
            // the earlier lines stay readable on a row of their own
            if (chatLines.size() > 1) p.row(Icons.I.CHAT, "Earlier messages", String.valueOf(chatLines.size() - 1), true,
                    LibraryUi.ROW_PLAIN, this::showChat);
        }
        p.head("Invite");
        if (!a.guest() && Messages.canWrite(a.apiOrigin)) {
            p.row(Icons.I.PLUS, "People on your server", a.openToOthers ? "send an invite" : "opens your game", true,
                    LibraryUi.ROW_PLAIN, a.menu::invitePeople);
        }
        PlayMenu.Row links = p.row(Icons.I.WEB, "Friends elsewhere", "links", true, LibraryUi.ROW_PLAIN, this::showInviteLinks);
        java.util.Map<Integer, String> phones = hub == null ? new java.util.TreeMap<>() : hub.players();
        if (!phones.isEmpty()) kit().removePhones(p, this::removePhonePlayer);
        // on the first empty seat when there is one (adding a player is why most people come here), else as drawn
        p.first = firstSeat != null ? firstSeat.view : links.view;
        // (your mic and camera are not here: they are on the Party tab, under Voice & camera)
        if (m.topIs(PlayMenu.Kind.PLAYERS)) m.replaceTop(p); else m.push(p);
    }

    /** An empty seat: how someone takes it. A controller or a phone here, someone on your server, a friend elsewhere. */
    void addPlayer(int seat) {
        final PlayMenu m = a.panel;
        if (m == null) return;
        final String link = phonePage != null ? phonePage + "&tv=" + RoomLink.localKey() : hubUrl;
        PlayMenu.Panel p = kit().adding(m, "Add player " + seat, "Pick how they play. The game keeps running.");
        p.hints("OK", "Choose", "Back", "Players & invites");
        p.head("In this room");
        p.row(Icons.I.PAD, "A controller", "press a button on it", true, LibraryUi.ROW_PLAIN, this::waitForController);
        if (link != null) {
            p.row(Icons.I.PHONE, "A phone", "scan a code", true, LibraryUi.ROW_PLAIN,
                    () -> PlayMenu.bigQr(a, "Play with a phone", link));
        }
        p.head("Not here");
        if (!a.guest() && Messages.canWrite(a.apiOrigin)) {
            p.row(Icons.I.PEOPLE, "Someone on your server", a.openToOthers ? "send an invite" : "opens your game", true,
                    LibraryUi.ROW_PLAIN, a.menu::invitePeople);
        }
        p.row(Icons.I.WEB, "A friend elsewhere", "invite link", true, LibraryUi.ROW_PLAIN, this::showInviteLinks);
        m.push(p);
    }

    /** "A controller": just press a button on it; the menu closes once it has its seat (StreamActivity.onPlayerJoined). */
    void waitForController() {
        final PlayMenu m = a.panel;
        if (m == null) return;
        PlayMenu.Panel p = kit().adding(m, "Add a controller", "Turn it on and press any button. It takes the first free seat "
                + "and this menu closes.");
        p.hints("Back", "Add player");
        kit().pairing(p); // (a new controller's first press: PadBridge keeps it from the row in focus)
        m.push(p);
    }

    /**
     * Remove a phone player, once asked (PlayersKit.removePhones): the phone page gets a new secret, so every phone
     * drops and scans the new code to come back; controllers keep their seats. False when there was no phone page.
     */
    private boolean removePhonePlayer() {
        if (hub == null) return false;
        java.util.Map<Integer, String> gone = hub.players();
        Phones.detach(phoneHost);
        Phones.stop(); // a new code: the dropped phones can only come back by scanning it
        for (Integer s : gone.keySet()) { clearHeld(s); if (a.input != null) a.input.externalGone(s); }
        hub = null;
        hubUrl = null;
        clearInvites(); // the panel's links for friends elsewhere are new ones too
        startPhoneHub();
        DebugLog.add(a, DebugLog.EVENT, "Phone players removed (" + gone.size() + "): new code");
        final PlayMenu m = a.panel;
        if (m != null && m.topIs(PlayMenu.Kind.PLAYERS)) showInvites();
        return true;
    }

    /** The room's chat lines (the Players & invites panel shows the last one and a count). */
    private void showChat() {
        final PlayMenu m = a.panel;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Chat", "The last messages in this game.");
        p.hints("Back", "Players & invites");
        for (String l : chatLines) p.line(l);
        m.push(p);
    }

    /** Friends elsewhere (board MenuLinks): invite QR codes from the stream server, a player and a viewer. */
    void showInviteLinks() {
        final PlayMenu asker = a.panel;
        if (asker == null) return;
        final PlayMenu.Panel from = asker.top();
        Overlays.notice(a, a.root, "Making invite links…");
        Work.NET.execute(() -> {
            String player = phonePage != null ? phonePage : inviteLink("participant"), viewer = inviteLink("readonly");
            a.main.post(() -> {
                final PlayMenu m = a.panel;
                // the links take a moment: only open them over the panel that asked (not after Back or another panel)
                if (m == null || m != asker || m.top() != from) return;
                if (player == null && viewer == null) {
                    Overlays.notice(a, a.root, "The stream server didn't make an invite link");
                    return;
                }
                // a phone or tablet: a tap sends the link in a chat app (the game waits 5 minutes meanwhile); the code
                // stays for people in the room. A TV: OK shows the code bigger, as always.
                final boolean hand = Device.touch(a);
                // only an https address works from anywhere: the stream server's page doesn't run in a browser over
                // http, and a home address can't be reached from elsewhere (Yosemite Arcade on the same network can)
                final boolean anywhere = a.streamOrigin != null && a.streamOrigin.startsWith("https://");
                String reach = anywhere ? "The game streams from your server, so it works from anywhere."
                        : "Your server has no https address, so these work only in Yosemite Arcade, and only where your server's address reaches.";
                PlayMenu.Panel p = m.panel("Links for friends elsewhere", hand
                        ? "Tap one to send it in a chat app. People here can scan it. " + reach
                        : "They scan one with a phone. " + reach);
                p.hints("OK", "Show bigger", "Back", "Players & invites");
                // the phone page's link: Yosemite Arcade joins with the picture, a browser gets that page, a controller
                // with no picture (review 2026-12-24, 13: the card promised the game in a browser too)
                final boolean page = phonePage != null;
                if (player != null) p.add(m.qrCard(Ui.qr(player, 360), "Join as a player", page ? "In Yosemite Arcade: the game and a seat. In a web browser: a touch pad only, no picture."
                                : "A seat and a touch pad for this console.",
                        () -> { if (!hand || !shareInvite(player, "as a player")) PlayMenu.bigQr(a, "Join as a player", player,
                                page ? "In Yosemite Arcade the game opens there, and they take a seat" : "The game opens there, and they take a seat",
                                page ? "A web browser gets the touch pad only, with no picture. To see the game there, send Watch."
                                        : "Works from anywhere, in Yosemite Arcade or a web browser."); }));
                if (viewer != null) p.add(m.qrCard(Ui.qr(viewer, 360), "Watch", "Picture and sound, chat and voice. No controller.",
                        () -> { if (!hand || !shareInvite(viewer, "to watch")) PlayMenu.bigQr(a, "Watch this game", viewer, "The game opens there to watch", "Works from anywhere, in Yosemite Arcade or a web browser."); }));
                m.push(p);
            });
        });
    }

    /**
     * A phone or tablet: an invite link sent through Android's share sheet ("Join my game of Mario Kart: <link>").
     * False when nothing here can send text (the code shows bigger instead).
     */
    private boolean shareInvite(String link, String how) {
        String game = a.gameName == null || a.gameName.isEmpty() ? "" : " of " + a.gameName;
        String text = ("as a player".equals(how) ? "Join my game" + game : "Watch my game" + game) + ": " + link;
        DebugLog.add(a, DebugLog.EVENT, "Invite link shared from the game menu (" + how + ")");
        return Ui.share(a, text, "Send the invite");
    }

    /** The stream server's session context: our token for its own calls (invites, menu), our role, the emulator. */
    volatile RoomLink room; // (written on the main thread, read by the work thread: writeNote -> roomMarks)

    /** What the phones in the room said they want (RoomLink.marks), for the game's claim note; null before the room. */
    JSONObject roomMarks() { RoomLink r = room; return r == null ? null : r.marks(); }
    RoomMedia roomMedia; // friends' voices + cameras on the TV
    volatile MineControl mine; // our own microphone / camera to them, and "You"
    /** Phones by this TV playing on seats of their own in the room (RoomLink.Events.seatedHere): players here too. */
    volatile int seatedHere;
    /** A friend's game from an invite link: our own line in its room, from the seat the link gave us. */
    volatile String invitePublicId = "";
    /** ...and the name we say there (StreamActivity.guestName), "" when we have none. */
    volatile String inviteName = "";

    private int roomAsk, roomTries;
    private static final long[] ROOM_AGAIN_MS = {2000, 4000, 8000, 15_000};

    /** Joins the stream server's room. Asked again while the game runs until it works (work thread). */
    void loadRoomContext() {
        roomTries = 0;
        roomContext(++roomAsk);
    }

    private void roomContext(final int ask) {
        if (ask != roomAsk || a.game.ending() || room != null) return;
        String r = roomCall("GET", a.station + "/api/session/context", null);
        JSONObject got = null;
        try { if (r != null) got = new JSONObject(r); } catch (Exception ignored) { }
        if (got == null) {
            // without the room a second controller gets no seat and friends get no picture: keep asking
            int n = roomTries++;
            if (n == ROOM_AGAIN_MS.length) {
                DebugLog.add(a, DebugLog.NETWORK, "Stream room: the stream server doesn't answer; still trying");
                a.main.post(() -> { if (!a.game.ending()) Overlays.notice(a, a.root, "Still setting up extra players and invites for this game…"); });
            }
            a.work.postDelayed(() -> roomContext(ask), n < ROOM_AGAIN_MS.length ? ROOM_AGAIN_MS[n] : 30_000);
            return;
        }
        if (roomTries > 0) DebugLog.add(a, DebugLog.EVENT, "Stream room: joined after " + roomTries + " failed tries");
        try {
            JSONObject o = got;
            String t = RommApi.str(o, "userToken");
            a.roomUserToken = t.isEmpty() ? a.token : t;
            // join the stream server's room: invited phones only get the picture while the controller is in it
            final String rt = a.roomUserToken;
            // a guest's own line in the room (one in by an invite link: the seat the link gave, when the context has none)
            final String ctxId = RommApi.str(o, "userPublicId");
            final String myPublicId = ctxId.isEmpty() && a.role().byInvite() ? invitePublicId : ctxId;
            a.main.post(() -> {
                if (a.game.ending() || room != null) return;
                // the tiles are the game's: under its loading screen (a lone name over the steps before), over the controller
                int under = a.launch == null ? -1 : a.root.indexOfChild(a.launch);
                roomMedia = new RoomMedia(a, a.root, under, StreamScreens.scale(a), a.store.roomMedia(), a.placing::cameras);
                final RoomMedia rm = roomMedia;
                if (a.away()) rm.pause(true); // joined while the player is away: friends' voices wait for them (comeBack)
                rm.asker(id -> { RoomLink rl = room; if (rl != null) rl.wantKey(id); }); // a tile waiting for its first picture
                a.placing.cameras(); // where its cameras go (CameraPlace), and the picture with them
                room = new RoomLink(a.streamOrigin, a.station, a.directHost, rt, new RoomLink.Events() {
                    @Override public void onPeople(String text) {
                        Overlays.notice(a, a.root, text);
                        DebugLog.add(a, DebugLog.EVENT, "Stream room: " + text);
                    }
                    @Override public void onChat(String from, String text) {
                        // a TV in the party's game as a guest: the host's TV brings the room's lines into the party,
                        // which reaches us (and our phones) already
                        if (a.guest() && a.partyGame && Party.in()) return;
                        if (!a.chat.bridgesParty() || Party.has(from)) a.lineIn(from, text); // (else its party card)
                        rememberChat(from, text);
                        a.chat.heard(from, text);
                        if (hub != null && !a.chat.bridgesParty()) hub.broadcastChat(from, text); // (else as a party line, Phones.partyChat)
                    }
                    @Override public boolean isHost() { return !a.guest(); }
                    @Override public boolean padHasKeys() { return StreamParty.this.padHasKeys(); }
                    @Override public java.util.Set<Integer> localSlots() {
                        // the stream slots this TV plays: every slot our connection holds while a controller or phone is
                        // here (else a phone may take player 1: the TV remote is no player)
                        StreamInput in = a.input;
                        return in == null ? new java.util.HashSet<>() : in.heldSlots();
                    }
                    @Override public int mostPlayers() { return GameFacts.maxPlayers(a.romJson); }
                    @Override public void guestAdded(String name, int slot) {
                        Overlays.person(a, a.root, name, name + " added player " + slot);
                        DebugLog.add(a, DebugLog.EVENT, "Stream room: " + name + " added player " + slot);
                    }
                    // a guest: the host has no seat for one more player here; a seat came free in the room
                    @Override public void seatRefused() { a.main.post(a.seating::guestSeatRefused); }
                    @Override public void seatsFreed() {
                        StreamInput in = a.input;
                        if (in == null || !a.guest()) return;
                        in.seatFreed();
                        in.roomChanged(); // a player here still waiting for a seat asks again
                    }
                    @Override public void mediaPeople(java.util.Map<String, RoomMedia.Person> people) {
                        rm.setPeople(people);
                        if (heldTouch.left(people.keySet()) == 0) touchLetGo("its phone left the room");
                    }
                    // who is in the room (each state update): an open Party tab shows it now, not once it is reopened
                    @Override public void viewers(org.json.JSONArray viewers) {
                        RoomLink r = room;
                        if (r != null) met(r.seatedNow(), r.hereNow());
                        a.main.post(a.menu::peopleChanged);
                    }
                    // a guest: the host ends the game (its word as it quits), or the server ended it
                    @Override public void hostEnds(JSONObject word) { if (a.guest()) a.gameOver.hostOver("its word in the room", word, true); }
                    @Override public void sessionEnded() { if (a.guest()) a.gameOver.hostOver("the room says the game ended", null, false); }
                    @Override public void seatedHere(java.util.Set<Integer> slots) {
                        // phones by this TV on seats of their own play on this screen too (Auto's cameras); our own
                        // slots are the controller line's, never among these
                        if (slots.size() == seatedHere) return;
                        seatedHere = slots.size();
                        a.main.post(a.placing::playersChanged);
                    }
                    @Override public void mediaFrame(byte[] data, int len) {
                        if (len >= 12 && (data[8] & 0xFF) == FRAME_PAD) { roomPad(rm, data); return; }
                        if (len >= 12 && (data[8] & 0xFF) == FRAME_HOME) { roomHome(rm, data); return; }
                        if (len >= 16 && (data[8] & 0xFF) == FRAME_TOUCH) { roomTouch(rm, data); return; }
                        if (len >= 12 && (data[8] & 0xFF) == FRAME_SCREEN) { roomScreen(rm, data); return; }
                        if (len >= 16 && (data[8] & 0xFF) == FRAME_TOUCH_AT) { roomTouchAt(rm, data); return; }
                        rm.onFrame(data, len);
                    }
                    @Override public void keyframeWanted() { MineControl m = mine; if (m != null) m.keyframe(); }
                    @Override public void marksChanged() { a.noteChanged(); }
                    @Override public void log(String line) { DebugLog.add(a, DebugLog.EVENT, line); }
                    @Override public void roomOpen() {
                        MineControl m = mine;
                        if (m != null) m.announce();
                        a.seating.sayKind(); // (a device that chose to watch or to play: the host hears it on every connect)
                        // in by an invite link the stream server knows no name for us (it makes one up, "User-402"):
                        // say ours, as the phone page and a phone as a controller do; again on every reconnect
                        if (a.role().byInvite()) {
                            String n = inviteName; // (read from RomM before we connected: a cold start knows none yet)
                            RoomLink r = room;
                            if (r != null && n != null && !n.isEmpty()) {
                                try { r.action(new JSONObject().put("action", "set_username").put("username", n.length() > 25 ? n.substring(0, 25) : n)); }
                                catch (Exception ignored) { }
                            }
                        }
                    }
                    @Override public void guestSlots(java.util.Set<Integer> slots) {
                        StreamInput in = a.input;
                        boolean freed = !slots.containsAll(guestHeld);
                        boolean took = tookSeat(guestHeld, slots);
                        guestHeld = slots;
                        // someone in the room (a controller-only phone, the https phone page, a person) took a seat:
                        // a menu waiting for a player goes, as it does for a controller or a phone on this TV's Wi-Fi
                        // (onPlayerJoined); the room's own line says who
                        if (took) a.main.post(() -> kit().seatTaken(PlayMenu.Kind.ADD_PLAYER, PlayMenu.Kind.PLAYERS));
                        if (in != null && freed) in.seatFreed();
                        if (in != null) in.roomChanged(); // a player here still waiting for a slot of ours asks again
                        if (freed) Phones.seatFreed(); // a phone waiting without a seat may take it
                        if (in != null) in.setGuestP1(slots.contains(1));
                        a.main.post(a::nobodyNote);
                        a.main.post(a::roomChangedWhileAway); // a host away alone: the picture keeps coming for them
                    }
                });
                if (a.guest()) room.me(myPublicId); // (a host is the controller line)
                room.seed(a.keptMarks); // gone back in: what the phones here said before the app closed
                room.start();
                a.main.postDelayed(menuBeat, 250);
                // this device's own microphone / camera (a phone with Yosemite Arcade, a TV with a USB mic or webcam)
                final RoomLink r2 = room;
                mine = new MineControl(a, new MineControl.Room() {
                    @Override public boolean send(byte[] f) { return r2.sendMedia(f); }
                    @Override public boolean up() { return r2.up(); }
                    @Override public void action(JSONObject x) { r2.action(x); }
                }, a.mineScreen, () -> false, roomMedia);
                mine.start(); // (it says in the event log why the mic starts off)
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

    /** The invite links made for this seat and token (permission -> link); a link works more than once. */
    private final java.util.Map<String, String> invites = new java.util.HashMap<>();
    private String invitesFor; // the stream origin, seat, token and round those links were made with (guarded by invites)
    private volatile int inviteRound; // clearInvites starts a new one

    /**
     * An invite link of the stream server for this game ("participant" or "readonly"), made once and handed out
     * again: the panel, the phones' Share / Watch and each extra seat used to make a new one every time. Made
     * again when the seat or the token changed, after clearInvites, and after a try that failed (null isn't kept).
     * Not on the main thread. Its own lock, so padHasKeys and clearInvites never wait on the stream server.
     */
    String inviteLink(String permission) {
        synchronized (invites) { // one maker at a time: two callers at once still get the same link
            String token = a.roomUserToken != null ? a.roomUserToken : a.token;
            String key = a.streamOrigin + "|" + a.station + "|" + token + "|" + inviteRound;
            if (!key.equals(invitesFor)) { invites.clear(); invitesFor = key; }
            String link = invites.get(permission);
            if (link != null) return link;
            int[] code = {0};
            link = StationApi.invite(a.streamOrigin, a.station, token, permission, code);
            DebugLog.add(a, link != null ? DebugLog.EVENT : DebugLog.NETWORK, "Invite link (" + permission + "): " + (link != null ? "made"
                    : code[0] == 0 ? "not made (no answer)" : "not made (" + code[0] + ")"));
            if (link != null) invites.put(permission, link);
            return link;
        }
    }

    /** The next invite asked for is a new link (after the phones were removed). Any thread, never waits. */
    void clearInvites() { inviteRound++; }

    /** A call to the stream server's own session API. Body text or null. */
    String roomCall(String method, String path, String json) {
        return StationApi.call(a.streamOrigin, a.roomUserToken != null ? a.roomUserToken : a.token, method, path, json);
    }
}
