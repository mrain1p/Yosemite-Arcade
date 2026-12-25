package com.yosemite.arcade;

import android.util.Base64;
import android.view.KeyEvent;

import java.nio.charset.StandardCharsets;

/**
 * Controllers → the stream, without the web page: Selkies gamepad messages sent the moment a button
 * or stick changes (js,c connect, js,b button, js,a axis, js,h keep-alive, js,d disconnect).
 * Player slot N (1-4) is the stream's gamepad index N-1, so players keep their places.
 *
 * The TV remote is never a player: it has no seat and is never listed. Only while no controller, phone or finger
 * pad plays here do its D-pad and OK move this TV's own seat (player 1's D-pad and A, as a plain "Gamepad"), so a TV
 * with only its remote is not stuck; the moment someone here drives player 1 (p1Taken) that fallback pad leaves the
 * game (dropFallback).
 *
 * Every player here plays on this one connection. The stream server gives a connection one or more gamepad slots
 * (AUTH_SUCCESS / ROLE_UPDATE, setAllowed) and refuses the rest; a player beyond them gets one more slot for this same
 * connection (OwnRoom.claim: the host's TV asks its room, assign_slot with its own publicId; a guest's asks the host,
 * who gives it one the same way), and a slot no player here has used for a while is given back (OwnRoom.release:
 * release_slot, a guest's through the host). The books are OwnSlots'.
 */
final class StreamInput implements PadBridge.Direct {
    private static final int BUTTONS = 17, AXES = 4;

    private final SelkiesSocket socket;
    private final boolean[] announced = new boolean[PadBridge.SLOTS];
    private final float[][] sentB = new float[PadBridge.SLOTS][BUTTONS];
    private final float[][] sentA = new float[PadBridge.SLOTS][AXES];
    private final float[] remote = new float[BUTTONS];
    private final long[] remoteDownAt = new long[BUTTONS];
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final long MIN_PRESS_MS = 80; // shorter than a game frame and the game never sees it
    /** The remote's fallback pad is announced on local slot 0 (this TV's own seat); only while nobody plays here. */
    private boolean fallbackOn;
    private final boolean[] external = new boolean[PadBridge.SLOTS]; // slots held by phones (PhoneHub)
    private final long[][] extDownAt = new long[PadBridge.SLOTS][BUTTONS];
    /** When a player last pressed something that went to the game (elapsedRealtime ms; IdleWatch.played): for "Are you still playing?". */
    volatile long usedAt;
    /** The stream's gamepad indexes the server lets this connection drive (its seats); null = all. */
    private int[] allowed;
    /** Stream index per local slot (-1 = no seat for it). Identity when every index is ours. */
    private int[] map = identity();
    private final String[] extName = new String[PadBridge.SLOTS];
    private PadBridge lastPads;
    /**
     * Where this connection takes one more gamepad slot or gives one back: the host's own room, or, for a guest, the host
     * (asksHost: a guest's slots are the host's to give, asked over the room). Called holding this object's lock: post,
     * don't wait.
     */
    interface OwnRoom {
        /** One more slot for this connection, for a player here (forWhom: their name); answered by claimAnswer. */
        void claim(String forWhom);
        /** Give this slot (1-based) of ours back: no player here uses it. */
        void release(int slot);
        /**
         * A guest's: it asks the host, and only once it holds a seat (the host seats a guest who has none by itself,
         * RoomLink.seatGuests). Without a seat it watches.
         */
        default boolean asksHost() { return false; }
    }
    private OwnRoom ownRoom;
    private OwnSlots own = new OwnSlots(); // (a reconnect's new input takes it over: takeOver)
    private boolean forceRemap;
    /**
     * False until the stream server has named our seat (AUTH_SUCCESS / ROLE_UPDATE, setAllowed): no pad message goes
     * out before, because it would go on this TV's own numbering, which a guest's seat refuses (rule 10).
     */
    private boolean seated;
    /** The game's player number (1-based) each local slot last had, 0 = none yet: kept after it leaves, for "left". */
    private final int[] lastSeat = new int[PadBridge.SLOTS];
    /** Called (holding this object's lock: post, don't wait) when a local slot's game seat changed. */
    volatile Runnable onSeats;

    StreamInput(SelkiesSocket socket) { this.socket = socket; }

    private static int[] identity() {
        int[] m = new int[PadBridge.SLOTS];
        for (int i = 0; i < m.length; i++) m[i] = i;
        return m;
    }

    /** Plays here: a phone on the slot or a controller, and never while the people here chose to watch (sitOut). */
    private boolean active(int s) { return !out && (external[s] || (lastPads != null && lastPads.present(s))); }

    /**
     * The people at this device chose to watch (sitOut): its controllers, phones and finger pad are not players, the
     * remote moves nothing in the game, no seat is asked for and every slot of this connection goes back
     * (OwnSlots.sitOut). The pads stay known, so Take a seat puts them back without anyone pressing.
     */
    private boolean out;

    /**
     * Watch (true) or play again (false). Watching: everything held goes up on its seat, each pad leaves the game, and
     * only then do the slots go back (OwnSlots.OUT_MS later, by the room: the seat sees the buttons up first). Playing
     * again: the pads here are players again and take our seats or ask for one, as when they first came.
     */
    synchronized void sitOut(boolean on) {
        if (out == on) return;
        if (on) {
            for (int s = 0; s < PadBridge.SLOTS; s++) {
                if (!announced[s]) continue;
                for (int i = 0; i < BUTTONS; i++) if (sentB[s][i] != 0f) { sentB[s][i] = 0f; send("js,b," + s + "," + i + ",0"); }
                for (int i = 0; i < AXES; i++) if (sentA[s][i] != 0f) { sentA[s][i] = 0f; send("js,a," + s + "," + i + ",0"); }
                send("js,d," + s);
                announced[s] = false;
            }
            dropFallback();
            releaseRemoteMenuKeys();
            releaseKeysAndMouse();
            probeSlot = -1;
        }
        out = on;
        own.sitOut(on);
        remap();
        if (on) return;
        // playing again: the controllers through the usual way, a phone whose seat did not move (no seat list) by name
        if (lastPads != null) onPadsChanged(lastPads);
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (external[s] && !announced[s]) announce(s, "Phone: " + (extName[s] == null ? "phone" : extName[s]));
        }
    }

    synchronized boolean sittingOut() { return out; }

    /**
     * A reconnect: this new input takes over the one before's seat map, last player numbers and slot books, so every
     * player here keeps the seat it played on once the new connection's seat list comes (seatMap step 1). A fresh
     * input's identity map made two players swap seats, or one land on a seat the server no longer gives us. Call
     * before anything is connected on this input; `before` is closed.
     */
    synchronized void takeOver(StreamInput before) {
        if (before == null || before == this) return;
        synchronized (before) {
            map = before.map.clone();
            System.arraycopy(before.lastSeat, 0, lastSeat, 0, lastSeat.length);
            own = before.own;
            out = before.out; // (watching is the device's choice, not a connection's)
        }
    }

    /** Players beyond the slots this connection holds get one more: from our room (host), or from the host (guest). */
    synchronized void setOwnRoom(OwnRoom room) { ownRoom = room; }

    /**
     * The answer to OwnRoom.claim: > 0 asked (ROLE_UPDATE follows), 0 every slot taken, -1 not now. True when asks in a
     * row went unanswered and the next waits (OwnSlots.TRIES): the one who gives slots doesn't answer.
     */
    synchronized boolean claimAnswer(int got) { return own.answer(got, android.os.SystemClock.uptimeMillis()); }

    /** A seat came free in the room (a guest gave one back or left): a player here who was refused one may ask again. */
    synchronized void seatFreed() { own.freed(); }

    /** This connection may take more slots: the host's always; a guest's once the host gave it a seat. */
    private boolean takesMore() {
        return ownRoom != null && (!ownRoom.asksHost() || (allowed != null && allowed.length > 0));
    }

    /** The room's list changed (each state update): a player still waiting for a slot asks again. */
    synchronized void roomChanged() { if (remap() && lastPads != null) onPadsChanged(lastPads); }

    /** Host only: the 1-based slots this TV plays now (every slot this connection holds, while someone plays here). */
    synchronized java.util.Set<Integer> heldSlots() {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        int[] a = allowed;
        if (a == null) {
            for (int s = 0; s < PadBridge.SLOTS; s++) if (active(s)) out.add(s + 1);
            return out;
        }
        boolean any = false;
        for (int s = 0; s < PadBridge.SLOTS; s++) any |= active(s);
        if (!any) return out; // nobody plays here (the remote is no player): a phone may take player 1
        for (int i : a) out.add(i + 1);
        return out;
    }

    /**
     * The player number the game gives local slot `s` (1-based): its seat now, else the last one it had; 0 = none.
     * Under a seat list players take our free seats in order (and keep them), so a phone kept as player 4 that plays
     * alone is player 1 in the game: labels show this number, not the local one.
     */
    synchronized int gameSeat(int s) {
        if (s < 0 || s >= PadBridge.SLOTS) return 0;
        return map[s] >= 0 ? map[s] + 1 : lastSeat[s];
    }

    /** How many play here: controllers, phones and the finger pad (the remote is never counted: it is no player). */
    synchronized int playersHere() {
        int n = 0;
        for (int s = 0; s < PadBridge.SLOTS; s++) if (active(s)) n++;
        return n;
    }

    /** True when a controller, phone or finger pad plays here (the remote is never counted: it is no player). */
    synchronized boolean anyPlayers() {
        for (int s = 0; s < PadBridge.SLOTS; s++) if (active(s)) return true;
        return false;
    }

    /**
     * Someone here drives the TV's first gamepad: with a seat list anyone here (the first player fills our first seat),
     * with every index ours only a player on slot 0 (a lone controller kept as player 2 leaves player 1 to the remote).
     */
    private boolean p1Taken() {
        for (int s = 0; s < PadBridge.SLOTS; s++) if (active(s) && (allowed != null || s == 0)) return true;
        return false;
    }

    private String nameOf(int s) {
        if (external[s]) return "Phone: " + (extName[s] == null ? "phone" : extName[s]);
        String n = lastPads == null ? null : lastPads.name(s);
        return n == null ? "Controller" : n;
    }

    /**
     * Under a seat list a controller or phone already playing keeps the seat it plays on, so someone joining or
     * leaving moves nobody onto another character. The others fill our free seats in order, whatever player number
     * they are remembered as: a lone controller kept as player 2 still drives the one seat the server gave us. Players
     * beyond our seats wait for one more slot of this connection (OwnRoom.claim, one at a time; a guest asks its host
     * only once it holds a seat). With nobody here the first seat stays mapped: it is this TV's own seat, which the remote's fallback
     * pad moves (it holds no seat of its own).
     * When our own seat list changed (setAllowed), a player whose seat is still in it keeps it; the others fill the
     * free ones in order.
     */
    private int[] seatMap() {
        int[] a = allowed;
        if (a == null) return seated ? identity() : map; // (seat not known yet: the map stays, a reconnect's included)
        int[] m = new int[PadBridge.SLOTS];
        java.util.Arrays.fill(m, -1);
        boolean[] ownUsed = new boolean[a.length];
        // 1. a player already in the game keeps its seat
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (!active(s) || map[s] < 0) continue;
            for (int k = 0; k < a.length; k++) if (a[k] == map[s] && !ownUsed[k]) { ownUsed[k] = true; m[s] = a[k]; break; }
        }
        // 2. the rest take our free seats in order; the first left over asks for one more (host)
        String waiting = null;
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (!active(s) || m[s] >= 0) continue;
            int k = 0;
            while (k < a.length && ownUsed[k]) k++;
            if (k < a.length) { ownUsed[k] = true; m[s] = a[k]; continue; }
            if (waiting == null) waiting = nameOf(s);
        }
        boolean any = false;
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (int s = 0; s < PadBridge.SLOTS; s++) if (active(s)) { any = true; if (m[s] >= 0) used.add(m[s] + 1); }
        if (!any && a.length > 0 && !out) m[0] = a[0]; // (watching: no seat is this device's, the remote's fallback neither)
        // the host's TV with no seat at all and nobody here (a phone by this TV had player 1 and left): it asks for its
        // own seat back, the one the remote's fallback pad moves; not while someone in the room holds player 1
        if (waiting == null && !any && a.length == 0 && !guestP1 && !out && ownRoom != null && !ownRoom.asksHost()) waiting = OWN_SEAT;
        if (ownRoom != null && !closed) {
            long now = android.os.SystemClock.uptimeMillis();
            own.seen(a, used, now);
            // (seatMap runs on every press: OwnSlots lets one ask out at a time, and none for a while after "all taken";
            // a player still waiting asks again when that is over, presses or not)
            if (waiting != null && takesMore()) {
                if (own.mayAsk(now)) { own.asked(now); ownRoom.claim(waiting); }
                askLater(now);
            }
            letGoLater(now);
        }
        return m;
    }

    /** Who asks when the host's device wants its own seat back (seatMap), for the event log. */
    static final String OWN_SEAT = "our own seat (nobody plays here yet)";

    private boolean letGoPending, askPending, closed;
    private final Runnable letGoTask = this::letGo;
    private final Runnable askTask = this::askAgain;

    /** A player waits for a slot: look again when the next ask may go (no answer came, or "all taken" is over). */
    private void askLater(long now) {
        long at = own.nextAsk();
        if (at < 0 || askPending || closed) return;
        askPending = true;
        main.postDelayed(askTask, Math.max(0, at - now));
    }

    private synchronized void askAgain() {
        askPending = false;
        if (!closed) roomChanged();
    }

    /** The next slot to give back, checked when it is due (OwnSlots.nextLetGo). */
    private void letGoLater(long now) {
        long at = own.nextLetGo();
        if (at < 0 || letGoPending || closed) return;
        letGoPending = true;
        main.postDelayed(letGoTask, Math.max(0, at - now));
    }

    /**
     * This input is done: a new connection's input took over (the slots stay with our connection's token, so the new
     * one is told them in its AUTH_SUCCESS) or the game ended. Its check still waiting must not judge the slots by this
     * input's old players and give back one the new input uses (SP-D2).
     */
    synchronized void close() {
        closed = true;
        letGoPending = askPending = false;
        main.removeCallbacks(letGoTask);
        main.removeCallbacks(askTask);
    }

    /**
     * Slots no player here has used for OwnSlots.LET_GO_MS go back to the room (their player number is free again for
     * guests); slots in use stay, and so does one while nobody plays here. Nothing is announced on them: a player who
     * left already said js,d. The server's ROLE_UPDATE then shrinks our list.
     */
    private synchronized void letGo() {
        if (closed || ownRoom == null) { letGoPending = false; return; }
        remap(); // (the books brought up to now; letGoPending still set, so nothing is scheduled meanwhile)
        long now = android.os.SystemClock.uptimeMillis();
        for (int s : own.letGo(now)) ownRoom.release(s);
        letGoPending = false;
        letGoLater(now);
    }

    /**
     * Seats moved between our pads: a pad whose seat changed leaves the server and is announced again on its new
     * one; the others carry on untouched (a player joining doesn't blink anyone else's controller). Forced (our own
     * seat list changed): everything again.
     */
    private boolean remap() {
        if (p1Taken()) dropFallback(); // before the mapping changes, and before a newcomer's js,c on index 0
        int[] m = seatMap();
        boolean all = forceRemap;
        forceRemap = false;
        boolean changed = false;
        boolean[] moved = new boolean[PadBridge.SLOTS];
        // first every leave, then every join: a phone that takes over a gamepad another phone had must not have its
        // join followed by that phone's leave for the same gamepad
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (!all && m[s] == map[s]) continue;
            changed = true;
            moved[s] = true;
            boolean remoteHere = s == 0 && fallbackOn;
            // the old way, while map still says so; not on a slot we no longer hold (the server let that pad go itself)
            if ((announced[s] || remoteHere) && holds(map[s])) send("js,d," + s);
            int[] nm = map.clone(); nm[s] = m[s]; map = nm;
            announced[s] = false;
            if (s == 0) fallbackOn = false;
            java.util.Arrays.fill(sentB[s], 0f);
            java.util.Arrays.fill(sentA[s], 0f);
            if (m[s] >= 0) lastSeat[s] = m[s] + 1;
        }
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (moved[s] && external[s]) announce(s, "Phone: " + (extName[s] == null ? "phone" : extName[s]));
        }
        Runnable r = onSeats;
        if (changed && r != null) r.run();
        return changed;
    }

    /** Does this connection hold the stream's gamepad `index` now (every index without a seat list)? */
    private boolean holds(int index) {
        int[] a = allowed;
        if (index < 0) return false;
        if (a == null) return true;
        for (int i : a) if (i == index) return true;
        return false;
    }

    @Override
    public synchronized void onPadsChanged(PadBridge p) {
        lastPads = p;
        remap();
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (external[s]) continue; // a phone plays this slot
            boolean here = !out && p.present(s); // (watching: a controller here is nobody's pad in the game)
            if (!here) {
                if (announced[s]) { send("js,d," + s); announced[s] = false; }
                continue;
            }
            if (!announced[s]) {
                announce(s, p.name(s));
                java.util.Arrays.fill(sentB[s], 0f);
                java.util.Arrays.fill(sentA[s], 0f);
            }
            for (int i = 0; i < BUTTONS; i++) {
                float v = p.button(s, i);
                if (v != sentB[s][i]) { sentB[s][i] = v; send("js,b," + s + "," + i + "," + num(v)); }
            }
            for (int i = 0; i < AXES; i++) {
                float v = p.axis(s, i);
                if (v != sentA[s][i]) { sentA[s][i] = v; send("js,a," + s + "," + i + "," + num(v)); }
            }
        }
    }

    /**
     * The remote's D-pad / OK in the game. The remote is no player: false (not used) as soon as a controller, phone or
     * finger pad drives player 1 here (p1Taken), or a guest on the https page holds player 1. Until then it moves this
     * TV's own seat as player 1's D-pad and A, a quiet fallback so a TV with only its remote is not stuck.
     */
    synchronized boolean onRemoteKey(KeyEvent e, PadBridge pads) {
        if (pads != null) for (int s = 0; s < PadBridge.SLOTS; s++) if (pads.present(s) && (allowed != null || s == 0)) return false;
        return remoteKey(e.getKeyCode(), e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount());
    }

    /** onRemoteKey with the key as plain numbers (KeyEvent's codes). True when the key is the game's. */
    synchronized boolean remoteKey(int code, boolean down, int repeat) {
        if (guestP1 || p1Taken()) return false;
        int i;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: i = 12; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: i = 13; break;
            case KeyEvent.KEYCODE_DPAD_LEFT: i = 14; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: i = 15; break;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: i = 0; break;
            // remotes with media keys (Fire TV): ⏪ = B, ⏯ = Start, ⏩ = Select
            case KeyEvent.KEYCODE_MEDIA_REWIND: i = 1; break;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: i = 9; break;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: i = 8; break;
            default: return false;
        }
        if (!seated || out) return true; // no seat yet, or watching: the key is ours, but nothing goes to the game
        if (repeat > 0) return true;
        float v = down ? 1f : 0f;
        // a plain pad, lazily, on this TV's own seat: never named or counted as a player (no seat list shows it)
        if (!fallbackOn) { announce(0, null); announced[0] = false; fallbackOn = true; }
        if (remote[i] == v) return true;
        remote[i] = v;
        final int b = i;
        long now = android.os.SystemClock.uptimeMillis();
        if (v > 0) { remoteDownAt[b] = now; send("js,b,0," + b + ",1"); }
        else {
            long wait = MIN_PRESS_MS - (now - remoteDownAt[b]);
            if (wait <= 0) send("js,b,0," + b + ",0");
            else main.postDelayed(() -> { synchronized (this) { if (fallbackOn && remote[b] == 0f) send("js,b,0," + b + ",0"); } }, wait);
        }
        return true;
    }

    /**
     * Someone plays here now (a controller, phone or finger pad), or a guest holds player 1: the remote's fallback pad
     * lets go of what it holds and leaves the game, sent while the old mapping still stands and before anyone's js,c
     * on the same index (else the server drops the pad that just connected).
     */
    private void dropFallback() {
        if (!fallbackOn) return;
        for (int i = 0; i < remote.length; i++) if (remote[i] != 0f) { remote[i] = 0f; send("js,b,0," + i + ",0"); }
        send("js,d,0");
        fallbackOn = false;
    }

    /** The local slot Debug mode's delay probe holds a button on, -1 none (probeButton). */
    private int probeSlot = -1;

    /**
     * Debug mode's press-to-picture probe (DelayProbe): one button of player 1 as it is played here, down or up, its
     * message marked with `sent` (when it left the socket; null: not asked). Player 1 here is the lowest slot someone
     * plays that has a seat; with nobody playing, the remote's fallback pad, announced as the remote's first press does.
     * Through send(), so a guest presses only on its own seats (rule 10). The real pads' books (sentB, the remote's) are
     * left alone: a real press during the probe still goes out after it. The up goes where the down went, and not at
     * all when that pad left the game meanwhile or a real press holds the same button now. False when nothing went:
     * no seat yet, or no seat for player 1 here.
     */
    synchronized boolean probeButton(int button, boolean down, SelkiesSocket.Sent sent) {
        if (!seated || closed || out || button < 0 || button >= BUTTONS) return false;
        int s;
        if (down) {
            s = -1;
            for (int i = 0; i < PadBridge.SLOTS && s < 0; i++) if (active(i) && map[i] >= 0) s = i;
            if (s < 0) {
                // nobody here plays on a seat: the remote's way (someone here waiting for a seat: nothing to press)
                if (guestP1 || p1Taken() || map[0] < 0) return false;
                if (!fallbackOn) { announce(0, null); announced[0] = false; fallbackOn = true; }
                s = 0;
            }
            probeSlot = s;
        } else {
            s = probeSlot;
            probeSlot = -1;
            if (s < 0) return false;
            boolean fallback = s == 0 && fallbackOn && !active(0);
            if (!fallback && !(active(s) && map[s] >= 0)) return false; // its pad left the game: nothing of it is held
            if ((fallback ? remote[button] : sentB[s][button]) != 0f) return false; // a real press holds it now: theirs to let go
        }
        mark = sent;
        try { send("js,b," + s + "," + button + "," + (down ? 1 : 0)); } finally { mark = null; }
        return true;
    }

    /** Let go of everything the remote holds (menu opened, app paused): its key-ups go elsewhere then. */
    synchronized void releaseRemote() { // (as every sender: send reads and clears a phone's mark)
        for (int i = 0; i < remote.length; i++) {
            if (remote[i] != 0f) { remote[i] = 0f; send("js,b,0," + i + ",0"); }
        }
        releaseRemoteMenuKeys();
    }

    private final java.util.Set<Integer> remoteKeysDown = new java.util.HashSet<>();

    /**
     * The remote in the emulator's own menu (RetroArch): its D-pad and OK as keyboard arrows and Return, which that
     * menu reads whoever holds player 1 (the remote is no player; as a pad its OK is the bottom face, Cancel in
     * RetroArch). name: a keysym() name.
     */
    synchronized void remoteMenuKey(String name, boolean down) {
        int k = keysym(name);
        if (k == 0) return;
        if (down ? !remoteKeysDown.add(k) : !remoteKeysDown.remove(k)) return; // (no second down, no stray up)
        send((down ? "kd," : "ku,") + k);
    }

    /** Nothing the remote pressed in the emulator's menu stays down (the menu closed, the game menu opened). */
    synchronized void releaseRemoteMenuKeys() {
        for (int k : remoteKeysDown) send("ku," + k);
        remoteKeysDown.clear();
    }

    private volatile boolean guestP1;

    /** A guest in the stream server's room (a phone on Yosemite Arcade's https page) holds player 1: the remote's fallback goes. */
    synchronized void setGuestP1(boolean held) {
        if (held == guestP1) return;
        guestP1 = held;
        if (held) dropFallback();
        else roomChanged(); // the host's TV left with no seat asks for its own again (seatMap)
    }

    // ---- phones as controllers (PhoneHub) --------------------------------------------------------

    boolean isExternal(int s) { return s >= 0 && s < external.length && external[s]; }

    synchronized void externalConnect(int s, String name) { externalConnect(s, name, null); }

    /**
     * The same for a controller that knows what it holds (the finger controller on this phone's screen, PadSeat):
     * held runs on the main thread each time its pad is announced to the seat (the first seat list, a reconnect, a
     * seat that moved), where nothing counts as pressed yet. It says everything held right now again
     * (externalInput), so a button held through a reconnect is held after it and its lift is sent.
     */
    synchronized void externalConnect(int s, String name, Runnable held) {
        extName[s] = name;
        extHeld[s] = held;
        external[s] = true;
        if (out) return; // watching: known, and announced when the people here take a seat (sitOut)
        if (remap()) { if (lastPads != null) onPadsChanged(lastPads); return; }
        java.util.Arrays.fill(sentB[s], 0f);
        java.util.Arrays.fill(sentA[s], 0f);
        announce(s, "Phone: " + name);
    }

    /** Per phone slot: says again what that controller holds (externalConnect), or null. */
    private final Runnable[] extHeld = new Runnable[PadBridge.SLOTS];

    /** The same, and the first message it sends reports when it went out (the phone's own controller's delay). */
    synchronized void externalInput(int s, boolean button, int i, float v, SelkiesSocket.Sent then) {
        mark = then;
        try { externalInput(s, button, i, v); } finally { mark = null; }
    }

    /** While set (holding the lock), the next message sent is marked with it (TouchDelay). */
    private SelkiesSocket.Sent mark;

    synchronized void externalInput(int s, boolean button, int i, float v) {
        if (!external[s] || out) return;
        // what a phone sends is cut to what a pad can send: 0..1 for a button, -1..1 for a stick
        if (v != v) v = 0f;
        v = Math.max(button ? 0f : -1f, Math.min(1f, v));
        if (button) {
            if (i == 16) return; // Home is the app's (the game menu), never the seat's
            if (i < 0 || i >= BUTTONS || sentB[s][i] == v) return;
            sentB[s][i] = v;
            long now = android.os.SystemClock.uptimeMillis();
            if (v > 0) { extDownAt[s][i] = now; send("js,b," + s + "," + i + "," + num(v)); return; }
            // a quick tap is held long enough for the game to see it (like the remote)
            long wait = MIN_PRESS_MS - (now - extDownAt[s][i]);
            final int slot = s, b = i;
            if (wait <= 0) send("js,b," + s + "," + i + ",0");
            else main.postDelayed(() -> { synchronized (this) { if (external[slot] && !out && sentB[slot][b] == 0f) send("js,b," + slot + "," + b + ",0"); } }, wait);
        } else {
            if (i < 0 || i >= AXES || sentA[s][i] == v) return;
            sentA[s][i] = v;
            send("js,a," + s + "," + i + "," + num(v));
        }
    }

    // ---- keys and pointer from phone pads (keypads, home-computer keys, point-and-click) ----

    private int mouseMask;

    /** X11 keysym for a phone pad key name, or 0. */
    static int keysym(String name) {
        switch (name) {
            case "space": return 0x20;
            case "return": return 0xff0d;
            case "esc": case "runstop": return 0xff1b;   // VICE maps RUN/STOP to Esc
            case "f1": return 0xffbe;
            case "f2": return 0xffbf;
            case "f3": return 0xffc0;
            case "f4": return 0xffc1;
            case "f5": return 0xffc2;
            case "f6": return 0xffc3;
            case "f7": return 0xffc4;
            case "f8": return 0xffc5;
            case "f9": return 0xffc6;
            case "f10": return 0xffc7;
            case "left": return 0xff51;
            case "up": return 0xff52;
            case "right": return 0xff53;
            case "down": return 0xff54;
            case "backspace": return 0xff08;
            case "end": return 0xff57;
            case "rctrl": return 0xffe4;
            case "lalt": return 0xffe9;   // RCA Studio II / Visicom keypad A "0" (MAME)
            // the number pad: RCA Studio II / Visicom keypad B (MAME)
            case "kp0": return 0xffb0;
            case "kp1": return 0xffb1;
            case "kp2": return 0xffb2;
            case "kp3": return 0xffb3;
            case "kp4": return 0xffb4;
            case "kp5": return 0xffb5;
            case "kp6": return 0xffb6;
            case "kp7": return 0xffb7;
            case "kp8": return 0xffb8;
            case "kp9": return 0xffb9;
            case "*": return 0x2a;
            case "#": return 0x23;
            case "-": return 0x2d;
            case "=": return 0x3d;
        }
        if (name.length() == 1) {
            char c = name.charAt(0);
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')) return c;
        }
        return 0;
    }

    private final java.util.Set<Integer> keysDown = new java.util.HashSet<>();

    synchronized void key(String name, boolean down) {
        int k = keysym(name);
        if (k == 0) return;
        if (down) keysDown.add(k); else keysDown.remove(k);
        send((down ? "kd," : "ku,") + k);
    }

    /** Nothing stays pressed after a phone drops (lost Wi-Fi, asleep, removed): keys up, mouse buttons up. */
    private void releaseKeysAndMouse() {
        for (int k : keysDown) send("ku," + k);
        keysDown.clear();
        if (mouseMask != 0) { mouseMask = 0; send("m2,0,0,0,0"); }
    }

    /**
     * A console whose touch screen is the seat's mouse (DS, 3DS, Switch): that screen in the seat's display
     * {left, top, right, bottom} px, else null. With one, a trackpad's movement moves a pointer kept here (SeatPointer)
     * and goes out as an absolute point: the seat draws no pointer, so the app shows it (onPointer) where it is.
     */
    private int[] touchZone;
    private float ptrX = -1, ptrY = -1;
    /** Told (holding this object's lock: post, don't wait) where the pointer is now, in seat px, and whether touch is held. */
    interface PointerShown { void at(float x, float y, boolean held); }
    volatile PointerShown onPointer;

    /** True once the console's touch screen is known in the seat's display (a trackpad then points there). */
    synchronized boolean pointing() { return touchZone != null; }

    synchronized void setTouchZone(int[] zone) {
        if (java.util.Arrays.equals(zone, touchZone)) return;
        touchZone = zone;
        if (zone == null) ptrX = ptrY = -1;
        else if (ptrX >= 0) { float[] p = SeatPointer.step(ptrX, ptrY, 0, 0, zone); ptrX = p[0]; ptrY = p[1]; }
    }

    synchronized void mouse(int dx, int dy) {
        if (touchZone != null) {
            float[] p = SeatPointer.step(ptrX, ptrY, dx, dy, touchZone);
            ptrX = p[0];
            ptrY = p[1];
            pointerOut();
            return;
        }
        send("m2," + dx + "," + dy + "," + mouseMask + ",0");
    }

    synchronized void mouseButtons(int mask) {
        mouseMask = mask & 31;   // 1 left, 2 middle, 4 right, 8 wheel up, 16 wheel down
        if (touchZone != null) {
            mouseMask &= 7; // (no wheel on a touch screen)
            if (ptrX < 0) { float[] p = SeatPointer.step(-1, -1, 0, 0, touchZone); ptrX = p[0]; ptrY = p[1]; }
            pointerOut();
            return;
        }
        send("m2,0,0," + mouseMask + "," + ((mouseMask & 24) != 0 ? 1 : 0));
    }

    /** The trackpad's pointer goes to the seat where it is, with the buttons held, and is shown there. */
    private void pointerOut() {
        int x = Math.round(ptrX), y = Math.round(ptrY);
        send("m," + x + "," + y + "," + mouseMask + ",0");
        PointerShown s = onPointer;
        if (s != null) s.at(x, y, (mouseMask & 1) != 0);
    }

    /**
     * A finger on a console's touch screen in the picture (DS / 3DS lower screen): the seat's mouse goes to x, y (the
     * seat display's own pixels) with the left button (value 1) down or up. Host only: the seat hears the mouse only
     * from whoever holds its keyboard-and-mouse seat.
     */
    synchronized void pointerAt(int x, int y, boolean down) {
        mouseMask = down ? mouseMask | 1 : mouseMask & ~1;
        send("m," + x + "," + y + "," + mouseMask + ",0");
    }

    synchronized void externalGone(int s) {
        if (!external[s]) return;
        releaseKeysAndMouse();
        if (announced[s]) send("js,d," + s); // (not while watching: it left the game then)
        external[s] = false;
        extHeld[s] = null;
        announced[s] = false;
        if (remap() && lastPads != null) onPadsChanged(lastPads);
    }

    /** Every couple of seconds: tells the server the pads are still there. */
    synchronized void keepAlive() {
        for (int s = 0; s < PadBridge.SLOTS; s++) if (announced[s]) send("js,h," + s);
        if (fallbackOn) send("js,h,0");
    }

    /** Server asks for rumble: "rumble,<pad>,<strong>,<weak>,<ms>". */
    static void rumble(String msg, PadBridge pads) {
        String[] f = msg.split(",");
        if (f.length < 5) return;
        try {
            pads.rumble(Integer.parseInt(f[1].trim()), Math.round(Float.parseFloat(f[4])),
                    Float.parseFloat(f[2]), Float.parseFloat(f[3]), 1f);
        } catch (Exception ignored) { }
    }

    private void announce(int s, String name) {
        if (!seated) return; // announced once the seat is known (setAllowed's remap and the caller's onPadsChanged)
        String id = Base64.encodeToString((name == null ? "Gamepad" : name).replaceAll("[^\\x00-\\xFF]", "?")
                .getBytes(StandardCharsets.ISO_8859_1), Base64.NO_WRAP);
        send("js,c," + s + "," + id + "," + AXES + "," + BUTTONS);
        announced[s] = true;
        // a new pad to the seat: a phone's controller that knows what it holds says it again (externalConnect)
        Runnable held = external[s] ? extHeld[s] : null;
        if (held != null) main.post(held);
    }

    /**
     * The stream server's seat for us changed (AUTH_SUCCESS / ROLE_UPDATE): null = we're the controller (every
     * index), else the 0-based indexes of the slots we hold (none = watching). Re-announce afterwards.
     */
    synchronized void setAllowed(int[] slots) {
        boolean first = !seated;
        seated = true;
        if (!first && java.util.Arrays.equals(allowed, slots)) return;
        allowed = slots;
        own.listChanged();
        // the first time everything is announced; after, only players whose seat changed leave and join again (a slot
        // added for a newcomer, or one given back, never blinks a controller that plays on): the caller re-sends the pads
        forceRemap = first;
        remap();
    }

    /**
     * How many players this TV can put into the game: every slot when it takes more (the host; a guest that holds a
     * seat asks its host for more), else our seats (a guest that only watches: none).
     */
    synchronized int seats() { return allowed == null || takesMore() ? PadBridge.SLOTS : Math.min(allowed.length, PadBridge.SLOTS); }

    /** False when every seat this TV may use already has a player (a guest TV whose host can't be asked for more). */
    synchronized boolean roomForOne() {
        if (allowed == null || takesMore()) return true;
        int n = 0;
        for (int s = 0; s < PadBridge.SLOTS; s++) if (active(s)) n++;
        return n < allowed.length;
    }

    /**
     * A guest the stream server gave no player seat (yet): it watches. Each connect starts so, and the host's app hands
     * the guest a seat a few seconds later (RoomLink.seatGuests), so a player here waits for it. A host whose own slot
     * went to a guest is no watcher: its players take more slots (OwnRoom).
     */
    synchronized boolean watching() {
        return allowed != null && allowed.length == 0 && (ownRoom == null || ownRoom.asksHost());
    }

    /** slotFor: no slot yet, as a guest only watches; one comes when the host gives this connection a seat. */
    static final int WAIT = -2;
    /** slotFor: every seat this TV may use has a player. */
    static final int FULL = -1;

    /**
     * A local slot for one more player here (the finger controller on a phone's screen): the first of our seats that no
     * one here holds (`taken`: a controller, or a guest in the room the host seated there), else WAIT while we only
     * watch, else FULL. As a guest our slots are the seats the server gave this connection, packed in order.
     */
    synchronized int slotFor(com.yosemite.arcade.Seats.SeatTest taken) {
        if (watching()) return WAIT;
        int seats = roomForOne() ? seats() : 0;
        for (int s = 0; s < seats; s++) if (!external[s] && !taken.is(s)) return s;
        return FULL;
    }

    /** The player number (1-based) local slot `s` plays in the game now, 0 = none (no seat yet, or not playing). */
    synchronized int seatNow(int s) {
        if (s < 0 || s >= PadBridge.SLOTS || !active(s)) return 0;
        return map[s] >= 0 ? map[s] + 1 : 0;
    }

    /** Our local pad for a stream gamepad index (rumble), or -1. */
    synchronized int localFor(int streamIndex) {
        int[] m = map;
        for (int i = 0; i < m.length; i++) if (m[i] == streamIndex) return i;
        return -1;
    }

    /** The server has named our seat (setAllowed was called on this connection). */
    synchronized boolean seated() { return seated; }

    private void send(String m) {
        if (IdleWatch.played(m)) usedAt = android.os.SystemClock.elapsedRealtime(); // (someone pressed something)
        if (!seated && m.startsWith("js,")) return; // before our seat is known (see seated)
        int[] mp = map;
        if (allowed != null && m.startsWith("js,")) {
            String[] f = m.split(",", 4);
            int local;
            try { local = Integer.parseInt(f[2]); } catch (Exception e) { return; }
            if (local < 0 || local >= mp.length || mp[local] < 0) return; // no seat for this pad: the server would refuse it anyway
            m = "js," + f[1] + "," + mp[local] + (f.length > 3 ? "," + f[3] : "");
        }
        SelkiesSocket.Sent then = mark;
        mark = null;
        if (then == null) socket.sendText(m); else socket.sendText(m, then);
    }

    private static String num(float v) {
        if (v == 0f) return "0";
        if (v == 1f) return "1";
        if (v == -1f) return "-1";
        return String.format(java.util.Locale.ROOT, "%.4f", v);
    }
}
