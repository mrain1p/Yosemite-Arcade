package com.yosemite.arcade;

/**
 * Plain Java. The host's books of the extra gamepad slots it gives guests' devices. A guest's TV or phone with more
 * players than seats asks the host over the room (FRAME_SEAT, RoomLink.askSeat): only the host (the room's controller)
 * may give or take a slot. The host gives one with `assign_slot` and the guest's publicId; the guest's stream socket
 * then says ROLE_UPDATE with the longer list. A guest gives a slot back the same way (its player gone 30 s, OwnSlots);
 * the host sends `release_slot`.
 *
 * - **Give**: the lowest slot nobody in the room holds or is being given, and only one the game reads (the game's most
 *   players, when RomM knows it). Else none ("all taken": the guest waits a while before it asks again).
 * - **One ask, one slot**: an ask from a guest whose last slot isn't in the room's list yet gets that same slot again
 *   (the server's list follows within milliseconds; GRANT_MS covers a slow room), never a second one.
 * - **Give back**: only a slot that guest holds, and never its last one (a guest gives up its seat by leaving).
 * - The host never takes a guest's slot on its own: only when that guest leaves (the server frees a member's slots
 *   when its room socket closes; RoomLink.seatGuests unseats one offline for 20 s).
 *
 * Slots are 1-based (the room's numbers). Not thread-safe: RoomLink calls it holding its own lock.
 */
final class GuestSeats {
    /** A slot given that the room's list doesn't show after this is free again for anyone. */
    static final long GRANT_MS = 5_000;

    /** guest publicId -> {slot being given, since when}. */
    private final java.util.Map<String, long[]> giving = new java.util.HashMap<>();

    private void expire(long now) {
        java.util.Iterator<long[]> it = giving.values().iterator();
        while (it.hasNext()) if (now - it.next()[1] >= GRANT_MS) it.remove();
    }

    /**
     * A guest asks for one more slot. held: the slots it holds now (the room's list); taken: every slot the room lists
     * (this guest's too) and the ones the host's own connection uses or is taking; most: the game's most players
     * (0: not known). Returns the slot to give it (the one being given, again, while the list doesn't show it yet), or
     * 0 when there is none.
     */
    int ask(String guest, java.util.Collection<Integer> held, java.util.Set<Integer> taken, int most, long now) {
        expire(now);
        long[] g = giving.get(guest);
        if (g != null) {
            int s = (int) g[0];
            if (!held.contains(s) && !taken.contains(s)) { g[1] = now; return s; } // not listed yet: the same one again
            giving.remove(guest); // given (or someone else has it now): this ask is for one more
        }
        java.util.Set<Integer> busy = new java.util.HashSet<>(taken);
        busy.addAll(held);
        busy.addAll(givingNow(now));
        int s = OwnSlots.next(busy, 0);
        if (s == 0 || (most > 0 && s > most)) return 0;
        giving.put(guest, new long[]{s, now});
        return s;
    }

    /** The slot being given to this guest right now, not listed yet, else 0 (an ask that gets it again is no new one). */
    int givingTo(String guest, long now) {
        long[] g = giving.get(guest);
        return g != null && now - g[1] < GRANT_MS ? (int) g[0] : 0;
    }

    /** Slots being given to guests now, not listed yet: nobody else is given them meanwhile. */
    java.util.Set<Integer> givingNow(long now) {
        expire(now);
        java.util.Set<Integer> out = new java.util.HashSet<>();
        for (long[] g : giving.values()) out.add((int) g[0]);
        return out;
    }

    /** That guest left: nothing is being given to it. */
    void gone(String guest) { giving.remove(guest); }

    /** May a guest holding `held` give `slot` back? Only one it holds, and never its last. */
    static boolean mayGiveBack(java.util.Collection<Integer> held, int slot) {
        return held != null && held.size() > 1 && held.contains(slot);
    }

    /** Why there is no slot for a guest: the game reads no more players, or every slot is held. */
    static String noneWhy(java.util.Set<Integer> busy, int most) {
        int s = OwnSlots.next(busy, 0);
        return s > 0 && most > 0 && s > most ? "the game takes " + most + (most == 1 ? " player" : " players") : "all four are held";
    }
}
