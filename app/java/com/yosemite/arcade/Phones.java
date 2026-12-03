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

    /** The phone page's address (starting it if needed), or null when the TV has no home network. Main thread. */
    static synchronized String start(Context c) {
        if (hub != null) return url;
        hub = new PhoneHub(c.getApplicationContext(), RELAY);
        url = hub.start();
        if (url == null) hub = null;
        else DebugLog.add(c, DebugLog.EVENT, "Phone page started for the app (phones join any time)");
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

    /** A game takes the phones: each one is seated by it (its old number first) and its pad follows the console. */
    static PhoneHub attach(Context c, PhoneHub.Host g) {
        start(c);
        game = g;
        final PhoneHub h = hub();
        if (h != null) new Thread(h::reseat, "arcade-phones-reseat").start(); // claimSlot may wait for the main thread
        return h;
    }

    /** The game ended (or its screen closed): the phones stay, keep their number and wait for the next game. */
    static void detach(PhoneHub.Host g) {
        if (game != g) return;
        game = null;
        final PhoneHub h = hub();
        if (h != null) new Thread(h::parked, "arcade-phones-park").start();
    }

    /** Remove the phone players: every phone drops, and the page gets a new code. The new address, or null. */
    static String restart(Context c) {
        PhoneHub.Host g = game;
        stop();
        String u = start(c);
        if (g != null) attach(c, g);
        return u;
    }

    static synchronized void stop() {
        if (hub != null) hub.stop();
        hub = null;
        url = null;
    }

    /** Hands everything to the game attached now; with none, the lobby. */
    private static final PhoneHub.Host RELAY = new PhoneHub.Host() {
        @Override public String gameName() { PhoneHub.Host g = game; return g == null ? "" : g.gameName(); }
        @Override public String consoleSlug() { PhoneHub.Host g = game; return g == null ? "" : g.consoleSlug(); }
        @Override public String consoleName() { PhoneHub.Host g = game; return g == null ? "" : g.consoleName(); }
        @Override public String invite(String permission) { PhoneHub.Host g = game; return g == null ? null : g.invite(permission); }
        @Override public int claimSlot(String name) { return claimSlot(name, -1); }
        @Override public int claimSlot(String name, int prefer) {
            PhoneHub.Host g = game;
            if (g != null) return g.claimSlot(name, prefer);
            // the lobby: its old number when no other phone has it, else the first free from player 2
            // (player 1 is usually this TV's controller or remote)
            Map<Integer, String> taken = players();
            if (prefer >= 0 && prefer < PadBridge.SLOTS && !taken.containsKey(prefer)) return prefer;
            for (int s = 1; s < PadBridge.SLOTS; s++) if (!taken.containsKey(s)) return s;
            return taken.containsKey(0) ? -1 : 0;
        }
        @Override public void releaseSlot(int slot, String name) { PhoneHub.Host g = game; if (g != null) g.releaseSlot(slot, name); }
        @Override public void input(int slot, boolean button, int index, float value) {
            PhoneHub.Host g = game;
            if (g != null) g.input(slot, button, index, value);
        }
        @Override public void chat(String from, String text) { PhoneHub.Host g = game; if (g != null) g.chat(from, text); }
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
            int s = claimSlot("", -1);
            return s < 0 ? -1 : s + 1;
        }
    };
}
