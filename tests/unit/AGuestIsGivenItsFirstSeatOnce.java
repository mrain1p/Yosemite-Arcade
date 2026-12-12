package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashSet;

/**
 * The host gives a guest one first seat, not one per thing the guest says. A phone's words over the room (what it
 * wants, the TV it sits by) each run the seating again on the list the room sent last, which doesn't show the seat
 * just sent; that seat counts as taken meanwhile (firstSeats), so the same phone was handed the next one as well.
 * Seen 2026-12-11 on the Fire TV as host, Game.com (its pad asks for the keyboard with a second word): the seat's log
 * "slot change: null -> 2", then "2 -> [2,3]", a reconnect later "[2,3] -> [2,3,4]"; the TV said "joined as players
 * 2 and 3" and the phone page, which read one seat only, stood on "Waiting". Now a guest sent its first seat is left
 * alone until the room lists it, or five seconds pass (the send was lost: it is sent again).
 */
public final class AGuestIsGivenItsFirstSeatOnce {

    public static void testAGuestJustSentASeatIsNotSentAnother() {
        T.no(RoomLink.firstSeatPending(null, 10_000, 5_000), "never sent one: it gets its first seat");
        T.yes(RoomLink.firstSeatPending(10_000L, 10_000, 5_000), "sent this instant (its second word, same list): left alone");
        T.yes(RoomLink.firstSeatPending(10_000L, 14_999, 5_000), "still not listed 5 s later: left alone");
        T.no(RoomLink.firstSeatPending(10_000L, 15_000, 5_000), "five seconds and the room never listed it: sent again");
    }

    /** What went wrong, in the seating's own terms: the seat just sent is taken, so a second run picks the next one. */
    public static void testTheSecondRunWouldHavePickedTheNextSeat() {
        HashSet<Integer> taken = new HashSet<>();
        taken.add(1); // (someone plays at the TV)
        int first = RoomLink.guestSlot(taken);
        T.eq(2, first, "the phone's first seat: player 2 (player 1 plays at the TV)");
        taken.add(first); // (firstSeats: sent, not listed yet)
        T.eq(3, RoomLink.guestSlot(taken), "a second run for the same phone would give player 3 too");
        T.yes(RoomLink.firstSeatPending(10_000L, 10_050, 5_000), "so that run never comes: the phone was sent one 50 ms ago");
    }
}
