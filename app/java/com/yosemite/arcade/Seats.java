package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * Who holds players 1-4 before a game starts: one list for Play together's "On this TV" card and the seat cards
 * of Players & controllers, so they say what the party screen's seat chips say. (In a game the truth is
 * StreamParty.whoIsHere: the seats the stream really gave.)
 *
 * Not in a party: this TV's controllers and phones, each on the player number it is remembered as here.
 * In a party: the order the party's game will seat people (Party.seatOrder): this TV's players packed in order
 * where its own name stands, friends on the seats after them. The TV remote is never a player: a host with no
 * controller or phone watches and has no seat; a member's TV keeps the seat the host gives it ("no controller yet").
 */
final class Seats {

    static final class Seat {
        String name;      // a controller's or phone's name, or a person's
        int slot = -1;    // this TV's own player number (0-3) for a controller or phone here, else -1
        boolean phone;    // a phone on this TV's phone page
        boolean friend;   // someone in the party, on their own TV
        boolean ownSeat;  // this device holding its own seat with no controller or phone here (a member's TV, or a
                          // phone or tablet playing by finger)
        boolean spare;    // a second player on a member's TV: a friend's game seats one player per TV
    }

    /**
     * local[s]: who is on this TV's player s + 1 (null = nobody); phone[s]: it is a phone. order: the party's seat
     * order, or null when not in a party. me: this TV's name in that order. Always four long; null = a free seat.
     */
    static Seat[] arrange(String[] local, boolean[] phone, List<String> order, String me, boolean hosting) {
        Seat[] out = new Seat[PadBridge.SLOTS];
        List<Seat> mine = new ArrayList<>();
        for (int s = 0; s < local.length && s < out.length; s++) {
            if (local[s] == null) continue;
            Seat x = new Seat();
            x.name = local[s];
            x.slot = s;
            x.phone = phone != null && phone[s];
            mine.add(x);
            if (order == null) out[s] = x;
        }
        if (order == null) return out;
        List<Seat> all = new ArrayList<>();
        int used = 0;
        for (String n : order) {
            if (me != null && n.equalsIgnoreCase(me)) {
                if (mine.isEmpty()) {
                    Seat x = new Seat();
                    x.name = n;
                    x.ownSeat = true;
                    all.add(x);
                } else {
                    used = hosting ? mine.size() : 1; // a member's TV has the one seat the host gives it
                    all.addAll(mine.subList(0, used));
                }
            } else {
                Seat x = new Seat();
                x.name = n;
                x.friend = true;
                all.add(x);
            }
        }
        for (int i = used; i < mine.size(); i++) { // still shown, so they can be managed
            mine.get(i).spare = !hosting;
            all.add(mine.get(i));
        }
        for (int i = 0; i < out.length && i < all.size(); i++) out[i] = all.get(i);
        return out;
    }

    // ---- the one seating rule for a phone, and the one "switched-on controller" check -----------------------

    /** A question about one seat (0-based). */
    interface SeatTest { boolean is(int seat); }

    /**
     * The seat (0-based) a phone gets, one rule for the lobby between games (Phones), a stream (StreamParty) and an
     * in-browser game (PadBridge.addPhone), so the number the lobby shows is the one the game gives (PP-C3):
     *   1. `next`, the seat kept for it on Players &amp; controllers ("Add player N &gt; A phone"; -1 none),
     *   2. player 1 (the TV remote is never a player: the first controller or phone here is),
     *   3. `prefer`, its own seat from before (-1 none),
     *   4. the first seat,
     * each only when free and no switched-on controller is remembered there (it takes it back with its first press);
     * then 5. the first free seat at all. -1: every seat is taken. seats: how many there are.
     */
    static int pick(int seats, SeatTest free, SeatTest controllerHeld, int prefer, int next) {
        int[] order = {next, 0, prefer};
        for (int s : order) if (s >= 0 && s < seats && free.is(s) && !controllerHeld.is(s)) return s;
        for (int s = 0; s < seats; s++) if (free.is(s) && !controllerHeld.is(s)) return s;
        for (int s = 0; s < seats; s++) if (free.is(s)) return s;
        return -1;
    }

    /** A device that counts as a controller someone holds: a real one, or in Debug mode a computer's fake one. */
    static boolean counts(android.view.InputDevice d) {
        return d != null && (PadBridge.isController(d) || PadBridge.fakePads && d.isVirtual());
    }

    /**
     * The controllers switched on now, by descriptor (one pad that shows as several devices once). Real ones only:
     * Debug mode's fake controller (a computer's `adb shell input`, Android's always-present "Virtual" device) is never
     * switched on or off, so it would hold a remembered seat for good: a phone between games was shown as player 2 and
     * then played as player 1, since the fake one takes a seat in a game only with a press. Like the TV remote it holds
     * no seat until it plays (Debug mode's presses still count as a controller's: counts).
     */
    static java.util.Map<String, android.view.InputDevice> controllersOn() {
        java.util.Map<String, android.view.InputDevice> on = new java.util.LinkedHashMap<>();
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice d = android.view.InputDevice.getDevice(id);
            if (PadBridge.isController(d)) on.put(d.getDescriptor(), d);
        }
        return on;
    }

    /** Seats (0-based) remembered for switched-on controllers (Store's players): those controllers take them back. */
    static java.util.Set<Integer> controllerSeats(Store store) {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        org.json.JSONObject all = store.players();
        for (String d : controllersOn().keySet()) {
            org.json.JSONObject o = all.optJSONObject(d);
            int s = o == null ? -1 : o.optInt("slot", -1);
            if (s >= 0) out.add(s);
        }
        return out;
    }

    /** The seats now: the controllers that are switched on and the phones here, and the party when there is one. */
    static Seat[] now(Store store) { return of(store, party()); }

    /** This TV's own controllers and phones on their player numbers, the party left out. */
    static Seat[] here(Store store) { return of(store, null); }

    private static Seat[] of(Store store, List<String> order) {
        String[] local = new String[PadBridge.SLOTS];
        boolean[] phone = new boolean[PadBridge.SLOTS];
        java.util.Set<String> on = controllersOn().keySet();
        org.json.JSONObject all = store.players();
        java.util.Iterator<String> it = all.keys();
        while (it.hasNext()) {
            String d = it.next();
            org.json.JSONObject o = all.optJSONObject(d);
            int slot = o == null ? -1 : o.optInt("slot", -1);
            if (slot < 0 || slot >= local.length || local[slot] != null || !on.contains(d)) continue;
            String name = o.optString("name", "");
            local[slot] = name.isEmpty() ? "Controller" : name;
        }
        // (a controller with no seat yet isn't counted: it takes the next free seat when it's used)
        for (java.util.Map.Entry<Integer, String> e : Phones.players().entrySet()) {
            int slot = e.getKey();
            if (slot >= 0 && slot < local.length && local[slot] == null) { local[slot] = e.getValue(); phone[slot] = true; }
        }
        return arrange(local, phone, order, Hangout.me(), Party.hosting);
    }

    /** The party's seat order, or null when not in one. */
    static List<String> party() { return Party.in() ? Party.seatOrder() : null; }

    static int taken(Seat[] seats) {
        int n = 0;
        for (Seat s : seats) if (s != null && !s.spare) n++;
        return n;
    }

    /**
     * One line for a seat: "Sam · on their TV", "Ana (phone)", "You · no controller yet", "8BitDo Pro 2". On a phone
     * or tablet: "Sam · on their own" (their device is not known) and "You · this phone".
     */
    static String line(android.content.Context c, Seat s) {
        if (s.friend) return s.name + (Device.tv(c) ? " · on their TV" : " · on their own");
        if (s.ownSeat) return Device.tv(c) ? "You · no controller yet" : "You · " + Device.here(c);
        return s.phone ? s.name + " (phone)" : s.name;
    }
}
