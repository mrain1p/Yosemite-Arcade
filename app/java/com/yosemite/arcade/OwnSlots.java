package com.yosemite.arcade;

/**
 * Plain Java. A device's own stream connection holds a gamepad slot for each player there: one connection, several
 * slots (the stream server's room: `assign_slot` adds one, `release_slot` gives one back; RomM's own web player does
 * the same). This keeps the books of when to ask for one more and when to give one back. The host asks its room
 * itself (assign_slot with its own publicId); a guest asks the host, who gives or takes a guest's slot (GuestSeats).
 *
 * - **Ask**: a player here has no free slot of ours. One ask at a time (the server answers with ROLE_UPDATE within
 *   milliseconds); asked again only after CLAIM_WAIT_MS without an answer. When every slot is taken the next ask waits
 *   NONE_WAIT_MS, or until a slot comes free (freed); so does the ask after TRIES in a row that brought no answer at
 *   all (a host whose app doesn't give guests more seats: an older one, or RomM's web player).
 * - **Give back**: a slot of ours no player here has used for LET_GO_MS (a phone's Wi-Fi blink keeps its place). When
 *   nobody plays here one slot stays, the lowest: it is this TV's own seat, which the remote's fallback pad moves
 *   until a guest is given it (RoomLink.guestSlot); a guest's, the seat the host gave it.
 * - **Which slot**: the lowest that nobody in the room holds or is being given (next; the host picks a guest's).
 * - **Sitting out** (sitOut: the people here chose to watch): no slot is kept, and each goes back OUT_MS after its
 *   player stopped, so the seat is free for someone else at once. OUT_MS, not 0: the buttons held go up on the
 *   stream's own socket first, and the give-back travels on the room's.
 *
 * Slots are 1-based here (the room's numbers); the stream's gamepad index is slot - 1. Not thread-safe: StreamInput
 * calls it holding its own lock.
 */
final class OwnSlots {
    static final long LET_GO_MS = 30_000;
    static final long CLAIM_WAIT_MS = 3_000;
    static final long NONE_WAIT_MS = 60_000;
    /** A slot given back that the server's list still shows after this is given back again (the room was down). */
    static final long RELEASE_WAIT_MS = 5_000;
    /** Asks in a row that brought no new seat list: the next waits NONE_WAIT_MS (nobody answers them). */
    static final int TRIES = 3;
    /** Sitting out: how long after its player stopped a slot goes back (see the class's notes). */
    static final long OUT_MS = 250;

    /** Per slot we hold: since when no player here uses it (absent: in use). */
    private final java.util.Map<Integer, Long> idleSince = new java.util.HashMap<>();
    /** Slots we asked to give back and still hold, and when (the server's ROLE_UPDATE hasn't come yet): not asked twice. */
    private final java.util.Map<Integer, Long> releasing = new java.util.HashMap<>();
    private java.util.Set<Integer> held = new java.util.TreeSet<>(), used = new java.util.HashSet<>();
    private long askedAt = -1, noneUntil;
    private int unanswered; // asks that went out since our seat list last changed
    private boolean out;    // sitting out: nothing is kept, and a slot goes back OUT_MS after its player stopped

    /** The people here watch (true) or play again (false). Playing again asks at once, whatever was refused before. */
    void sitOut(boolean on) {
        if (out == on) return;
        out = on;
        if (!on) { noneUntil = 0; askedAt = -1; unanswered = 0; }
    }

    boolean sittingOut() { return out; }

    /**
     * The slot to ask for (taken: every slot the room lists, ours included). The one asked for a moment ago and not
     * answered yet (inFlight, 0 = none) again while it is still free, so one ask never becomes two slots; else the
     * lowest of 1..PadBridge.SLOTS nobody holds. 0 when every slot is taken.
     */
    static int next(java.util.Collection<Integer> taken, int inFlight) {
        if (inFlight > 0 && (taken == null || !taken.contains(inFlight))) return inFlight;
        for (int s = 1; s <= PadBridge.SLOTS; s++) if (taken == null || !taken.contains(s)) return s;
        return 0;
    }

    /**
     * What our connection holds now (0-based, as AUTH_SUCCESS / ROLE_UPDATE give it, StationApi.slots) and which of
     * those slots players here use (1-based), at `now` ms. Called on every seat map.
     */
    void seen(int[] heldIdx, java.util.Set<Integer> usedSlots, long now) {
        java.util.Set<Integer> h = new java.util.TreeSet<>();
        if (heldIdx != null) for (int i : heldIdx) h.add(i + 1);
        held = h;
        used = new java.util.HashSet<>(usedSlots);
        idleSince.keySet().retainAll(h);
        releasing.keySet().retainAll(h);
        for (int s : h) {
            if (used.contains(s)) { idleSince.remove(s); releasing.remove(s); } // in use again: a give-back the room never took is forgotten
            else if (!idleSince.containsKey(s)) idleSince.put(s, now);
        }
    }

    /** The slot kept while nobody plays here (the lowest we hold), else 0. */
    private int kept() {
        if (out || !used.isEmpty() || held.isEmpty()) return 0;
        return held.iterator().next();
    }

    /** When slot s (idle since `since`) is due to go back: LET_GO_MS unused (OUT_MS sitting out), or RELEASE_WAIT_MS after a give-back the server didn't take. */
    private long due(int s, long since) {
        Long r = releasing.get(s);
        return r == null ? since + (out ? OUT_MS : LET_GO_MS) : r + RELEASE_WAIT_MS;
    }

    /** Slots to give back now: unused for LET_GO_MS, not the one kept, not just given back. Marks them. */
    java.util.List<Integer> letGo(long now) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        int keep = kept();
        for (java.util.Map.Entry<Integer, Long> e : idleSince.entrySet()) {
            int s = e.getKey();
            if (s == keep || now < due(s, e.getValue())) continue;
            out.add(s);
        }
        java.util.Collections.sort(out);
        for (int s : out) releasing.put(s, now);
        return out;
    }

    /** When letGo has something to give back next (ms, same clock), or -1 for nothing waiting. */
    long nextLetGo() {
        int keep = kept();
        long at = -1;
        for (java.util.Map.Entry<Integer, Long> e : idleSince.entrySet()) {
            if (e.getKey() == keep) continue;
            long t = due(e.getKey(), e.getValue());
            if (at < 0 || t < at) at = t;
        }
        return at;
    }

    /** May we ask for one more slot now? Not while an ask waits for its answer, nor for a while after "none free". */
    boolean mayAsk(long now) {
        if (now < noneUntil) return false;
        return askedAt < 0 || now - askedAt >= CLAIM_WAIT_MS;
    }

    /** We asked (or tried to ask). */
    void asked(long now) { askedAt = now; }

    /** When a player still waiting may ask again (ms, same clock), or -1 when no ask waits on time. */
    long nextAsk() {
        if (askedAt < 0) return noneUntil > 0 ? noneUntil : -1;
        return Math.max(askedAt + CLAIM_WAIT_MS, noneUntil);
    }

    /**
     * The answer to an ask: got > 0 it went out (the host: the slot asked for; a guest: 1, its host picks), and
     * ROLE_UPDATE follows; 0 every slot taken; -1 not now (the room not ready). True when this was the TRIES-th ask in a
     * row to go out with no new seat list after any of them: the next waits NONE_WAIT_MS.
     */
    boolean answer(int got, long now) {
        if (got == 0) { noneUntil = now + NONE_WAIT_MS; askedAt = -1; return false; }
        if (got < 0) return false; // asked again once CLAIM_WAIT_MS are over (a remap, or the room's next list)
        if (++unanswered < TRIES) return false;
        unanswered = 0;
        noneUntil = now + NONE_WAIT_MS;
        return true;
    }

    /** Our seat list changed (ROLE_UPDATE): an ask that waited is answered. */
    void listChanged() { askedAt = -1; unanswered = 0; }

    /** A seat came free in the room (a guest gave one back, someone left): a player here refused one may ask again at once. */
    void freed() { noneUntil = 0; }
}
