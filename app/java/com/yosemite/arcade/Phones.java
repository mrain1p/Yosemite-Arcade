package com.yosemite.arcade;

import android.content.Context;

import java.util.Map;

/**
 * Phones as controllers, for the whole app: one phone page (PhoneHub) on the TV's Wi-Fi that stays up from the
 * first scan until the app closes or the phones are removed. A phone can join any time (Settings › Players &
 * controllers, a game's menu); between games it waits on its pad with its player number, and when a game starts
 * (streamed or on this TV) that game seats it, its old number first. So nobody scans again for the next game.
 *
 * A game attaches its own PhoneHub.Host while it runs (StreamParty, PagePhones) and detaches when it ends; with
 * none attached the phones are in the lobby: they keep a number and their presses go nowhere.
 */
final class Phones {
    private Phones() { }

    private static PhoneHub hub;
    private static String url;
    private static volatile PhoneHub.Host game;
    private static Context app;
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    /** The seat (0-based) the next phone to join should get, chosen on Players & controllers; -1 = the first free. */
    static volatile int nextSeat = -1;

    /** Told (on the main thread) when a phone joins, leaves or changes seat: the Players screen redraws. */
    static final Listeners<Runnable> onChange = new Listeners<>();

    /**
     * Told (on the main thread) when the phone page's address changes (stopped, or started with a new code: the
     * 3-hour change, Settings' new code): a screen that shows the code by itself draws it again (MainActivity's game).
     */
    static final Listeners<Runnable> onNewCode = new Listeners<>();

    private static void newCode() {
        MAIN.post(() -> Listeners.run(onNewCode));
    }

    /** A game moved its players between seats: each phone hears the player number it has now. */
    static void seatsChanged() {
        PhoneHub h = hub;
        if (h != null) h.seatsChanged();
        seatFreed();
    }

    /** Seats phones waiting without one ("slot,0") in the attached game: claimSlot waits for the main thread. */
    private static final Runnable SEAT_WAITING = () -> {
        PhoneHub h = hub();
        if (h != null && game != null) new Thread(h::seatWaiting, "arcade-phones-seat").start();
    };

    /**
     * A seat may have come free in the game (a phone or a guest left, a controller was switched off): a phone left
     * without one when the game started asks for it. A moment later, so a phone coming back for its own seat gets it
     * first. Any thread.
     */
    static void seatFreed() {
        if (game == null) return;
        MAIN.removeCallbacks(SEAT_WAITING);
        MAIN.postDelayed(SEAT_WAITING, 1000);
    }

    static void changed() {
        if (onChange.any()) MAIN.post(() -> Listeners.run(onChange));
        MAIN.post(Party::phonesChanged); // a party shows every TV's phone players
        idleSoon();
    }

    // The controller code doesn't live for ever: after 30 minutes with no phone connected the page gets a new one
    // (someone who scanned it once can't come back with it later; Phase 5 X11, was 3 hours). Screens showing the QR
    // draw it again; a game in progress keeps its code until it ends.
    static final long IDLE_MS = 30 * 60_000L;
    private static final Runnable IDLE = () -> {
        Context c = app;
        if (c == null || !running() || !players().isEmpty()) return;
        if (game != null) { idleSoon(); return; } // a game is on: its menu and invite show this code, it stays till the game ends
        DebugLog.add(c, DebugLog.EVENT, "Phone page: no phone for 30 minutes, new controller code");
        restart(c);
        Listeners.run(onChange);
    };

    private static void idleSoon() {
        MAIN.removeCallbacks(IDLE);
        MAIN.postDelayed(IDLE, IDLE_MS);
    }

    /** True while a running game holds the phones (it seats them; seats can't be swapped from Settings). */
    static boolean inGame() { return game != null; }

    /**
     * Between games: moves the phone in seat `from` to seat `to` (0-based); a phone already in `to` gets `from`.
     * Not while a game holds the phones (the game seats them). False when there's no phone in `from`.
     */
    static boolean move(int from, int to) {
        PhoneHub h = hub();
        return game == null && h != null && h.move(from, to);
    }

    /** The phone page's address (starting it if needed), or null when the TV has no home network. Main thread. */
    static synchronized String start(Context c) {
        app = c.getApplicationContext();
        if (hub != null) {
            // the device's address changed (another Wi-Fi, a new lease): the page listens on every address, so the
            // same code works at the new one; whoever shows it draws it again
            String ip = Lan.address(c), was = url == null ? null : android.net.Uri.parse(url).getHost();
            if (ip != null && was != null && !ip.equals(was)) {
                url = url.replace("//" + was + ":", "//" + ip + ":");
                DebugLog.add(c, DebugLog.EVENT, "Phone page: this device's address changed; the code follows it");
                newCode();
            }
            return url;
        }
        hub = new PhoneHub(c.getApplicationContext(), RELAY);
        url = hub.start();
        if (url == null) hub = null;
        else { idleSoon(); DebugLog.add(c, DebugLog.EVENT, "Phone page started for the app (phones join any time)"); newCode(); }
        return url;
    }

    static synchronized boolean running() { return hub != null; }

    static synchronized PhoneHub hub() { return hub; }

    static synchronized String url() { return url; }

    /** Phones connected now: player number (0-based) -> name, in the lobby or in a game. */
    static Map<Integer, String> players() {
        PhoneHub h = hub();
        return h == null ? new java.util.TreeMap<Integer, String>() : h.players();
    }

    /**
     * A line of the party's chat for this TV's phones, between games and in a game (in the party's game the host's
     * TV links the party's chat and the game's room, StreamActivity.bridgesParty).
     */
    static void partyChat(String from, String text) {
        PhoneHub h = hub();
        if (h != null) h.broadcastChat(from, text);
    }

    /** A game takes the phones: each one is seated by it (its old number first) and its pad follows the console. */
    static PhoneHub attach(Context c, PhoneHub.Host g) {
        start(c);
        game = g;
        clearLobby();
        final PhoneHub h = hub();
        if (h != null) new Thread(h::reseat, "arcade-phones-reseat").start(); // claimSlot may wait for the main thread
        return h;
    }

    /**
     * The game ended (or its screen closed): the phones stay, keep their number and wait for the next game. With no
     * phone on it, the code changes a moment later (GAME_OVER): someone who scanned it for that game can't come back
     * with it later. A phone still connected keeps it, so the people in the room keep playing.
     */
    static void detach(PhoneHub.Host g) {
        if (game != g) return;
        game = null;
        clearLobby();
        final PhoneHub h = hub();
        if (h != null) new Thread(h::parked, "arcade-phones-park").start();
        MAIN.removeCallbacks(GAME_OVER);
        MAIN.postDelayed(GAME_OVER, GAME_OVER_MS);
    }

    /** How long after a game a phone that blinked off may come back before the code changes (detach). */
    static final long GAME_OVER_MS = 10_000L;
    private static final Runnable GAME_OVER = () -> {
        Context c = app;
        if (c == null || game != null || !running() || !players().isEmpty()) return;
        DebugLog.add(c, DebugLog.EVENT, "Phone page: the game ended with no phone on it, new controller code");
        restart(c);
        Listeners.run(onChange);
    };

    /** Remove the phone players: every phone drops, and the page gets a new code. The new address, or null. */
    static String restart(Context c) {
        PhoneHub.Host g = game;
        stop();
        String u = start(c);
        if (g != null) attach(c, g);
        return u;
    }

    static synchronized void stop() {
        if (hub != null) { hub.stop(); newCode(); }
        hub = null;
        url = null;
    }

    /** Hands everything to the game attached now; with none, the lobby. */
    private static final PhoneHub.Host RELAY = new PhoneHub.Host() {
        @Override public String gameName() { PhoneHub.Host g = game; return g == null ? "" : g.gameName(); }
        @Override public String consoleSlug() { PhoneHub.Host g = game; return g == null ? "" : g.consoleSlug(); }
        @Override public String consoleName() { PhoneHub.Host g = game; return g == null ? "" : g.consoleName(); }
        @Override public String invite(String permission) { PhoneHub.Host g = game; return g == null ? null : g.invite(permission); }
        @Override public int claimSlot(String name, int prefer) {
            PhoneHub.Host g = game;
            if (g != null) return g.claimSlot(name, prefer);
            // the lobby: the seat a game would give it (Seats.pick, the one rule): the seat kept on Players & controllers
            // for a new phone, player 1, its old number, the first free; a seat a switched-on controller holds last
            Map<Integer, String> taken = players();
            java.util.Set<Integer> pads = controllerSeats();
            int next = prefer < 0 ? nextSeat : -1;
            int s = Seats.pick(PadBridge.SLOTS, i -> !taken.containsKey(i), pads::contains, prefer, next);
            if (next >= 0 && s == next) nextSeat = -1;
            return s;
        }
        @Override public boolean seatsMovable() { return game == null; }
        @Override public void releaseSlot(int slot, String name) {
            PhoneHub.Host g = game;
            if (g != null) { g.releaseSlot(slot, name); seatFreed(); }
            // it may have gone while holding a direction (the focus must not run on) or Home: the next phone
            // on this seat starts with nothing held, so its first Home is a press
            letGo(slot);
        }
        @Override public int seatShown(int slot) { PhoneHub.Host g = game; return g == null ? slot + 1 : g.seatShown(slot); }
        @Override public void input(int slot, boolean button, int index, float value) {
            if (button && index == Buttons.HOME) { pressHome(slot, value); return; } // Home: the app's, never the game's (nor a menu key)
            PhoneHub.Host g = game;
            if (g == null) { lobbyInput(slot, button, index, value); return; }
            boolean off = button ? value <= 0.5f : Math.abs(value) < 0.35f;
            if (g.menu() == null) {
                g.input(slot, button, index, value);
                if (off) forget(slot, button, index); // held since the menu was open: it is up now
                return;
            }
            // the game's menu is open: the pad works it like a remote; the game still hears every release
            if (off) g.input(slot, button, index, value);
            lobbyInput(slot, button, index, value);
        }
        @Override public void chat(String from, String text) {
            PhoneHub.Host g = game;
            if (g != null) g.chat(from, text);
            else MAIN.post(() -> Party.sayFromPhone(from, text)); // between games: the party's chat, when there is a party
        }
        @Override public void key(String name, boolean down) { PhoneHub.Host g = game; if (g != null) g.key(name, down); }
        @Override public void mouse(int dx, int dy) { PhoneHub.Host g = game; if (g != null) g.mouse(dx, dy); }
        @Override public void mouseButtons(int mask) { PhoneHub.Host g = game; if (g != null) g.mouseButtons(mask); }
        @Override public String hostName() { PhoneHub.Host g = game; return g == null ? Hangout.me() : g.hostName(); }
        @Override public byte[] cover() { PhoneHub.Host g = game; return g == null ? null : g.cover(); }
        @Override public Map<Integer, String> seats() {
            PhoneHub.Host g = game;
            if (g != null) return g.seats();
            Map<Integer, String> m = new java.util.TreeMap<>();
            for (Map.Entry<Integer, String> e : players().entrySet()) m.put(e.getKey() + 1, e.getValue());
            return m;
        }
        @Override public int freeSeat() {
            PhoneHub.Host g = game;
            if (g != null) return g.freeSeat();
            int kept = nextSeat; // only a question: the seat kept for "Add player N > A phone" stays kept
            int s = claimSlot("", -1);
            nextSeat = kept;
            return s < 0 ? -1 : s + 1;
        }
    };

    /** Seats (0-based) held by remembered controllers that are switched on now (Seats' one check). */
    private static java.util.Set<Integer> controllerSeats() {
        Context c = app;
        return c == null ? new java.util.HashSet<Integer>() : Seats.controllerSeats(new Store(c));
    }

    // ---- between games, and while a game's menu is open: a phone's pad works our screens like a remote --------
    // D-pad / left stick move, A = OK (on Players & controllers while a seat waits: takes that seat), B = Back,
    // X / Y / LB / RB as on a controller. Only while one of our screens is in front.

    private static final int ROOM_PADS = 4;
    // (rows past the player seats: phones on the stream server's page, which reach us through the game's room)
    private static final boolean[][] held = new boolean[PadBridge.SLOTS + ROOM_PADS][Buttons.COUNT];
    private static final int[][] stick = new int[PadBridge.SLOTS + ROOM_PADS][2]; // left stick: -1 / 0 / 1 per axis
    private static final java.util.List<String> roomPads = new java.util.ArrayList<>();

    /**
     * A press from a phone on the stream server's own page (it plays through the stream, not through this TV): it
     * works the game's menu while that is open, like a phone on the TV's page. id: who, in the game's room.
     */
    static void roomInput(String id, boolean button, int index, float value) {
        int row;
        synchronized (roomPads) {
            int i = roomPads.indexOf(id);
            if (i < 0) { roomPads.add(id); i = roomPads.size() - 1; }
            row = PadBridge.SLOTS + i % ROOM_PADS;
        }
        boolean off = button ? value <= 0.5f : Math.abs(value) < 0.35f;
        PhoneHub.Host g = game;
        if (g == null || g.menu() == null) { if (off) forget(row, button, index); return; }
        lobbyInput(row, button, index, value);
    }

    /** A phone's presses as keys, in order, on a thread of their own (input: never behind other work). */
    private static final java.util.concurrent.ExecutorService KEYS = Work.pool("arcade-phone-keys", 1);
    private static volatile boolean noInject; // Android refused injecting: work the screen directly
    private static final java.util.Map<Integer, Long> downAt = new java.util.HashMap<>();

    private static void clearLobby() {
        MAIN.post(Phones::stopRepeat);
        synchronized (held) {
            for (boolean[] b : held) java.util.Arrays.fill(b, false);
            for (int[] a : stick) java.util.Arrays.fill(a, 0);
        }
    }

    /** Home from a phone: pressed (not held, not let go), the attached game's menu opens or closes. */
    private static void pressHome(int row, float value) {
        boolean on = value > 0.5f;
        synchronized (held) {
            if (row < 0 || row >= held.length || held[row][Buttons.HOME] == on) return;
            held[row][Buttons.HOME] = on;
        }
        PhoneHub.Host g = game;
        if (on && g != null) g.home();
    }

    private static void lobbyInput(int slot, boolean button, int index, float value) {
        if (slot < 0 || slot >= held.length) return;
        synchronized (held) { lobbyInputLocked(slot, button, index, value); }
    }

    private static void lobbyInputLocked(int slot, boolean button, int index, float value) {
        if (button) {
            if (index < 0 || index >= Buttons.COUNT) return;
            boolean on = value > 0.5f;
            if (held[slot][index] == on) return;
            held[slot][index] = on;
            int code = Buttons.menuKey(index);
            if (code != 0) press(slot, code, on);
            return;
        }
        if (index != 0 && index != 1) return;
        int now = stick[slot][index];
        int dir = value > 0.6f ? 1 : value < -0.6f ? -1 : Math.abs(value) < 0.35f ? 0 : now;
        if (dir == now) return;
        stick[slot][index] = dir;
        if (now != 0) press(slot, axisKey(index, now), false);
        if (dir != 0) press(slot, axisKey(index, dir), true);
    }

    /** A press that went to a menu ended in the game: nothing to send, only not held any more. */
    private static void forget(int slot, boolean button, int index) {
        if (slot < 0 || slot >= held.length) return;
        final int code;
        synchronized (held) {
            if (button) {
                if (index < 0 || index >= Buttons.COUNT || !held[slot][index]) return;
                held[slot][index] = false;
                code = Buttons.menuKey(index);
            } else {
                if (index != 0 && index != 1 || stick[slot][index] == 0) return;
                code = axisKey(index, stick[slot][index]);
                stick[slot][index] = 0;
            }
        }
        MAIN.post(() -> {
            downAt.remove(code == android.view.KeyEvent.KEYCODE_BUTTON_A ? android.view.KeyEvent.KEYCODE_DPAD_CENTER : code);
            if (code == repeatCode) stopRepeat();
        });
    }

    /** The screen the pads work now: ours in front between games, the game's own while its menu is open. Null: none. */
    private static android.app.Activity screen() {
        PhoneHub.Host g = game;
        return g == null ? TvActivity.front() : g.menu();
    }

    /**
     * Everything this phone still holds is let go (it left, or dropped off the Wi-Fi): the screen in front (or the
     * game's open menu) hears the releases; with no menu open nothing is sent, the seat only starts clean.
     */
    private static void letGo(int slot) {
        if (slot < 0 || slot >= PadBridge.SLOTS) return;
        synchronized (held) {
            for (int i = 0; i < held[slot].length; i++) {
                if (!held[slot][i]) continue;
                held[slot][i] = false;
                int code = Buttons.menuKey(i);
                if (code != 0) press(slot, code, false);
            }
            for (int a = 0; a < 2; a++) {
                int dir = stick[slot][a];
                stick[slot][a] = 0;
                if (dir != 0) press(slot, axisKey(a, dir), false);
            }
        }
    }

    private static int axisKey(int axis, int dir) {
        if (axis == 0) return dir < 0 ? android.view.KeyEvent.KEYCODE_DPAD_LEFT : android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
        return dir < 0 ? android.view.KeyEvent.KEYCODE_DPAD_UP : android.view.KeyEvent.KEYCODE_DPAD_DOWN;
    }

    private static void press(final int slot, final int code, final boolean down) {
        MAIN.post(() -> {
            android.app.Activity f = screen();
            if (f == null) return;
            if (f instanceof SettingsActivity && !mayPressInSettings(((SettingsActivity) f).section == SettingsActivity.PLAYERS, code)) return;
            int k = code;
            if (k == android.view.KeyEvent.KEYCODE_BUTTON_A) {
                // a pop-up that is open gets the A (its buttons), not the seat under it
                if (slot < PadBridge.SLOTS && Dlg.topFor(f) == null && f instanceof SettingsActivity && ((SettingsActivity) f).phoneA(slot, players().get(slot), down)) return;
                k = android.view.KeyEvent.KEYCODE_DPAD_CENTER;
            }
            send(f, k, down);
        });
    }

    /**
     * What a phone may press in Settings (Phase 5 X11): everything on Players & controllers, where a phone takes its
     * seat; elsewhere only Back, to leave. Sign-out, servers, reset, updates and the rest stay with the remote and the
     * device's own screen: a phone on the Wi-Fi holds only a controller code.
     */
    static boolean mayPressInSettings(boolean playersSection, int code) {
        return playersSection || code == android.view.KeyEvent.KEYCODE_BACK;
    }

    /** Main thread. Through Android's input (focus moves exactly as with the remote), else into the screen itself. */
    private static void send(final android.app.Activity f, final int code, final boolean down) {
        long t = android.os.SystemClock.uptimeMillis();
        Long d = downAt.get(code);
        if (down) downAt.put(code, t);
        else if (d == null) return; // its press was never sent
        else downAt.remove(code);
        final android.view.KeyEvent e = new android.view.KeyEvent(down ? t : d, t,
                down ? android.view.KeyEvent.ACTION_DOWN : android.view.KeyEvent.ACTION_UP, code, 0);
        // a held direction keeps moving, like the remote's: after 400 ms, every 100 ms
        if (down && dirOf(code) != 0) startRepeat(code, t);
        else if (!down && code == repeatCode) stopRepeat();
        deliver(f, e);
    }

    private static Runnable repeater;
    private static int repeatCode;

    private static void startRepeat(final int code, final long downTime) {
        stopRepeat();
        repeatCode = code;
        repeater = new Runnable() {
            int n;
            @Override public void run() {
                android.app.Activity now = screen();
                if (repeater != this || now == null || !downAt.containsKey(code)) { if (repeater == this) stopRepeat(); return; }
                deliver(now, new android.view.KeyEvent(downTime, android.os.SystemClock.uptimeMillis(),
                        android.view.KeyEvent.ACTION_DOWN, code, ++n));
                MAIN.postDelayed(this, 100);
            }
        };
        MAIN.postDelayed(repeater, 400);
    }

    private static void stopRepeat() {
        if (repeater != null) MAIN.removeCallbacks(repeater);
        repeater = null;
        repeatCode = 0;
    }

    private static int dirOf(int code) {
        return code == android.view.KeyEvent.KEYCODE_DPAD_UP ? android.view.View.FOCUS_UP
                : code == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? android.view.View.FOCUS_DOWN
                : code == android.view.KeyEvent.KEYCODE_DPAD_LEFT ? android.view.View.FOCUS_LEFT
                : code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ? android.view.View.FOCUS_RIGHT : 0;
    }

    private static void deliver(final android.app.Activity f, final android.view.KeyEvent e) {
        if (!noInject) {
            KEYS.execute(() -> {
                try {
                    new android.app.Instrumentation().sendKeySync(e);
                } catch (Exception refused) {
                    // Android also refuses while a window not ours has the focus (its permission dialog, the
                    // notification shade): only a refusal while one of ours is in front counts for good (CL-D10)
                    android.app.Activity now0 = screen();
                    if (now0 == null || !now0.hasWindowFocus()) {
                        MAIN.post(() -> { android.app.Activity now = screen(); if (now != null) direct(now, e); });
                        return;
                    }
                    noInject = true;
                    Context c = app;
                    if (c != null) DebugLog.add(c, DebugLog.EVENT, "Phone pads work the menus directly (Android refused their key presses: " + refused + ")");
                    MAIN.post(() -> { android.app.Activity now = screen(); if (now != null) direct(now, e); });
                }
            });
            return;
        }
        direct(f, e);
    }

    /**
     * Into the window that has the focus: our pop-up (Dlg, a window of its own) when one is open, else the screen.
     * Another window over the screen (the full-screen screenshots, Android's own) gets nothing: the press would
     * land on the screen hidden under it.
     */
    private static void direct(android.app.Activity f, android.view.KeyEvent e) {
        int code = e.getKeyCode();
        Dlg d = Dlg.topFor(f);
        if (d == null && !f.hasWindowFocus()) return;
        if (code == android.view.KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == android.view.KeyEvent.ACTION_UP) { if (d != null) d.onBackPressed(); else f.onBackPressed(); }
            return;
        }
        if ((d != null ? d.dispatchKeyEvent(e) : f.dispatchKeyEvent(e)) || e.getAction() != android.view.KeyEvent.ACTION_DOWN) return;
        int dir = dirOf(code);
        android.view.View cur = d != null ? d.getCurrentFocus() : f.getCurrentFocus();
        if (dir == 0 || cur == null) return;
        android.view.View next = cur.focusSearch(dir);
        if (next != null) next.requestFocus(dir);
    }
}
