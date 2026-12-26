package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * This device's player seats in the game, one per StreamActivity: which gamepad slots the stream server lets this
 * connection drive (seats: AUTH_SUCCESS / ROLE_UPDATE), what a guest is told about its seat, the host's fallback when
 * the server names none, a controller that joined before its seat came, and this device's own choice to watch or to
 * play (WatchChoice: Just watch, Take a seat). Main thread unless said.
 */
final class StreamSeating {
    private StreamActivity a; // (not final: a listener below is made before the constructor sets this, and reads it only when it runs)

    StreamSeating(StreamActivity a) { this.a = a; }

    /** AUTH_SUCCESS / ROLE_UPDATE {role, slot}: which gamepad slots this connection may drive. */
    void seats(SelkiesSocket from, String json) {
        // the seat is this connection's: a message from one a reconnect replaced (before or while it is posted) is
        // not given to the next one's input (SP-D7, rule 10): WsSlot gives it only while `from` is the connection
        // now, and the posted part asks again
        try {
            JSONObject o = new JSONObject(json);
            int[] allowed;
            // The host is unrestricted only when the server gives it no slot; since the Dec 2026 stream server it
            // holds one slot or more like everyone else and other indexes are refused ("DENIED gamepad input"). There
            // a host with no slot gave its own to a guest (a phone took player 1): it holds none, and players here
            // take more slots for this connection (StreamInput.OwnRoom) instead of driving the guest's.
            boolean host = "controller".equals(o.optString("role"));
            if (host && (o.isNull("slot") || !o.has("slot"))) allowed = a.store.hostHoldsSlot(a.serverId()) ? new int[0] : null;
            else {
                if (host) a.store.setHostHoldsSlot(a.serverId());
                allowed = StationApi.slots(o);
            }
            final int[] a = allowed;
            this.a.main.post(() -> {
                StreamInput in = this.a.input;
                if (in == null || !this.a.link.current(from)) return;
                in.setAllowed(a);
                in.onPadsChanged(this.a.pads);
                if (a != null) {
                    StringBuilder players = new StringBuilder();
                    for (int i : a) players.append(players.length() == 0 ? "" : ", ").append(i + 1);
                    String which = a.length == 0 ? "watching (no player seat yet)" : (a.length > 1 ? "players " : "player ") + players;
                    DebugLog.add(this.a, DebugLog.EVENT, "Native stream: our seat: " + which);
                    if (this.a.guest()) seatNotice(a.length == 0 ? 0 : a[0] + 1);
                }
                // a phone's controller that waited for a seat (a guest the host hadn't seated yet) comes up on it
                if (this.a.touchPad != null) this.a.touchPad.seatsChanged();
                joinedLate();
            });
        } catch (Exception e) {
            a.main.post(() -> unrestricted("its seat message couldn't be read"));
        }
    }

    private String saidSeat;         // the seat a guest was last told
    private final Runnable sayWatching = () -> { if (!a.game.ending()) sayNotice(StreamActivity.WATCHING_NOTE); };

    /**
     * A guest's seat in words (seat 0: none). Every connect and reconnect starts without one and the host's app
     * seats the guest a few seconds later, so "watching" waits SEAT_WAIT_MS for that seat (at once for a watcher's
     * link, where none comes), and a seat already said isn't said again. Main thread.
     */
    private void seatNotice(int seat) {
        a.main.removeCallbacks(sayWatching);
        if (seat > 0) seatAsked = false;
        if (a.watch.watching()) return; // (its own choice, said when it was made; a seat on its way back is no news)
        if (seat > 0) sayNotice("You're player " + seat);
        else if (a.role.watchesOnly()) sayNotice(StreamActivity.WATCHING_NOTE);
        else a.main.postDelayed(sayWatching, StreamActivity.SEAT_WAIT_MS);
    }

    private void sayNotice(String seat) {
        if (seat.equals(saidSeat)) return;
        saidSeat = seat;
        // a phone's strip queues it: only the newest seat is said
        if (a.notes != null) a.notes.notice(seat, 3000, "seat");
        else Overlays.notice(a, a.root, seat);
    }

    /**
     * The host's fallback when the stream server names no seat (a bare AUTH_SUCCESS, an unreadable one, or none 3 s
     * after connecting): every index is ours, as before seats existed, so the pads never sit dead. A guest keeps
     * waiting: without a seat it only watches. Main thread.
     */
    void unrestricted(String why) {
        StreamInput in = a.input;
        if (in == null || in.seated() || a.guest() || a.game.ending()) return;
        DebugLog.add(a, DebugLog.EVENT, "Native stream: the stream server " + why + ", pads go on every index");
        in.setAllowed(null);
        in.onPadsChanged(a.pads);
    }

    final Runnable seatFallback = () -> unrestricted("named no seat 3 s after connecting");

    /** A guest that watched asked the host for a seat again and has neither a seat nor a "none" yet. */
    private boolean seatAsked;

    /** A guest's ask to play again is on its way to the host (the finger controller says so while it waits). */
    boolean seatAsking() { return seatAsked; }

    /** The party the choice is kept for: this game's, when it is the party's game. */
    String watchParty() { return a.partyGame && Party.in() ? Party.id : null; }

    /**
     * May this device switch to watching? Not on a watcher's link (it only watches), and not while phones play
     * through this device: watching is for the whole device, and their seats would go with it.
     */
    boolean canWatch() {
        return !a.role.watchesOnly() && (a.party.hub == null || a.party.hub.players().isEmpty());
    }

    /**
     * "Just watch": the controllers here and the finger controller leave the game with nothing held, and this device's
     * seats go back at once (StreamInput.sitOut), so someone else can have them. A guest says so to the host
     * (RoomLink.WATCHES), which takes its seats and gives it none until it asks. Main thread.
     */
    void justWatch() {
        if (a.game.ending() || !canWatch() || !a.watch.set(true, watchParty())) return;
        seatAsked = false;
        a.main.removeCallbacks(sayWatching);
        if (a.touchPad != null) a.touchPad.hide();
        StreamInput in = a.input;
        if (in != null) in.sitOut(true);
        sayKind();
        DebugLog.add(a, DebugLog.EVENT, "Native stream: this device watches now (its player seats go back)");
        Overlays.notice(a, a.root, StreamActivity.WATCH_NOW);
        a.placing.playersChanged();
    }

    /**
     * "Take a seat": the controllers here are in the game again, without anyone pressing. A guest asks the host first
     * (RoomLink.PLAYS: it is seated at once, or told there is no seat, guestSeatRefused). quiet: a phone scanned in to
     * play here, which says its own line. Main thread.
     */
    void takeSeat(boolean quiet) {
        if (a.game.ending() || !a.watch.set(false, watchParty())) return;
        seatAsked = a.guest();
        sayKind();
        StreamInput in = a.input;
        if (in != null) in.sitOut(false);
        DebugLog.add(a, DebugLog.EVENT, "Native stream: this device plays again" + (a.guest() ? " (asked the host for a seat)" : ""));
        if (a.touchPad != null && a.phase().inGame()) a.touchPad.show(); // (it says itself when it has to wait for its seat)
        else if (!quiet) Overlays.notice(a, a.root, a.guest() ? "Asking the host for a seat" : "You're back in the game");
        a.placing.playersChanged();
    }

    /**
     * A guest that chose says which to the host's room, now and on every room connect (the host forgets what someone
     * said once they are gone from its list). One that never chose says nothing and is seated as ever. The host's own
     * choice needs no word: it gives its own seats back. Any thread.
     */
    void sayKind() {
        RoomLink r = a.party.room;
        WatchChoice w = a.watch;
        if (r != null && a.guest() && w.chosen()) SeatLink.sayKind(r, w.kind(), 1);
    }

    /** A guest: the host has no seat for one more player here (every slot is held, or the game takes no more). Main thread. */
    void guestSeatRefused() {
        StreamInput in = a.input;
        if (in == null || a.game.ending()) return;
        if (seatAsked && in.heldSlots().isEmpty()) { // asked to play after watching, and no seat is free: watching again
            seatAsked = false;
            a.watch.set(true, watchParty());
            if (a.touchPad != null) a.touchPad.hide();
            in.sitOut(true);
            sayKind();
            DebugLog.add(a, DebugLog.EVENT, "Native stream: the host has no free player seat: this device goes on watching");
            Overlays.notice(a, a.root, StreamActivity.NO_SEAT);
            a.placing.playersChanged();
            return;
        }
        in.claimAnswer(0);
        DebugLog.add(a, DebugLog.EVENT, "Native stream: the host has no free player seat for one more player here");
        Overlays.notice(a, a.root, "No free player seat for one more player (the game is full)");
    }

    /** Controllers that joined before a player spot was theirs (a slot asked for): "Player N joined" waits for it. */
    final boolean[] joinWaits = new boolean[PadBridge.SLOTS];

    /** The seats changed: a controller that joined while its player spot was being asked for has it now. Main thread. */
    private void joinedLate() {
        StreamInput in = a.input;
        if (in == null) return;
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (!joinWaits[s]) continue;
            String name = a.pads.name(s);
            if (name == null) { joinWaits[s] = false; continue; } // it went meanwhile
            int seat = in.seatNow(s);
            if (seat == 0) continue;
            joinWaits[s] = false;
            a.party.kit().joined(seat, name, false, PlayMenu.Kind.ADD_PLAYER, PlayMenu.Kind.PLAYERS);
        }
    }
}
