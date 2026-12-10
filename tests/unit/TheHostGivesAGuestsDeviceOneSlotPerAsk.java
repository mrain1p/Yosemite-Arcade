package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * GuestSeats: the host's books of the extra gamepad slots it gives a guest's device (a guest TV or phone with more
 * players than seats asks over the room, FRAME_SEAT). The lowest free slot the game reads; one ask never becomes two
 * slots; a guest gives back only a spare slot of its own; nothing is given past the game's most players. And the frame
 * itself: who it is for, and that a guest's several slots read as a list everywhere.
 */
public final class TheHostGivesAGuestsDeviceOneSlotPerAsk {

    private static HashSet<Integer> set(Integer... s) { return new HashSet<>(Arrays.asList(s)); }
    private static List<Integer> list(Integer... s) { return Arrays.asList(s); }

    public static void testTheLowestFreeSlotGoesToTheGuest() {
        GuestSeats g = new GuestSeats();
        // the host plays player 1, Alex's TV holds player 2
        T.eq(3, g.ask("alex", list(2), set(1, 2), 0, 1_000), "Alex's second player: player 3");
        T.eq(set(3), g.givingNow(1_100), "player 3 is being given: nobody else gets it meanwhile");
        T.eq(4, g.ask("sam", list(), set(1, 2), 0, 1_200), "Sam asks at the same moment: the next one, never Alex's");
    }

    public static void testOneAskNeverBecomesTwoSlots() {
        GuestSeats g = new GuestSeats();
        T.eq(3, g.ask("alex", list(2), set(1, 2), 0, 1_000), "asked");
        T.eq(3, g.givingTo("alex", 1_500), "being given");
        T.eq(3, g.ask("alex", list(2), set(1, 2), 0, 4_000), "asked again before the room's list showed it: the same slot again");
        T.eq(4, g.ask("alex", list(2, 3), set(1, 2, 3), 0, 4_100), "the list shows player 3: a new ask is for one more player");
        T.eq(0, g.givingTo("alex", 4_100 + GuestSeats.GRANT_MS), "a slot the list never showed is free again after a while");
    }

    public static void testASlotSomeoneElseTookIsNotGivenAgain() {
        GuestSeats g = new GuestSeats();
        T.eq(3, g.ask("alex", list(2), set(1, 2), 0, 1_000), "asked");
        T.eq(4, g.ask("alex", list(2), set(1, 2, 3), 0, 2_000), "player 3 went to someone else meanwhile: the next free one");
    }

    public static void testNoneWhenFullOrPastTheGamesPlayers() {
        GuestSeats g = new GuestSeats();
        T.eq(0, g.ask("alex", list(2), set(1, 2, 3, 4), 0, 1_000), "every slot held");
        T.eq("all four are held", GuestSeats.noneWhy(set(1, 2, 3, 4), 0), "said so in the log");
        T.eq(0, g.ask("alex", list(2), set(1, 2), 2, 1_000), "a two-player game reads no player 3");
        T.eq("the game takes 2 players", GuestSeats.noneWhy(set(1, 2), 2), "said so in the log");
        T.eq(3, g.ask("alex", list(2), set(1, 2), 4, 1_000), "a four-player game: player 3");
        T.eq(4, g.ask("sam", list(1), set(1, 2), 0, 1_000), "player 3 being Alex's, Sam's second player gets player 4");
    }

    public static void testAGuestGivesBackOnlyASpareSlotOfItsOwn() {
        T.yes(GuestSeats.mayGiveBack(list(2, 3), 3), "its second player left: player 3 goes back");
        T.yes(GuestSeats.mayGiveBack(list(2, 3), 2), "its first player left and the second plays on: player 2 goes back");
        T.no(GuestSeats.mayGiveBack(list(2, 3), 4), "never someone else's slot (release_slot frees whoever holds it)");
        T.no(GuestSeats.mayGiveBack(list(2), 2), "never its last: a guest gives up its seat by leaving");
        T.no(GuestSeats.mayGiveBack(null, 2), "a guest the room doesn't list");
    }

    public static void testAGuestThatLeftIsGivenNothing() {
        GuestSeats g = new GuestSeats();
        g.ask("alex", list(2), set(1, 2), 0, 1_000);
        g.gone("alex");
        T.eq(new HashSet<Integer>(), g.givingNow(1_100), "nothing held back for a guest that left");
    }

    public static void testTheFrameSaysWhoItIsFor() {
        byte[] ask = RoomLink.seatFrame(RoomLink.SEAT_ASK, 0, null);
        T.eq(11, ask.length, "an ask: [id 8][type][op][slot]");
        T.eq(StreamParty.FRAME_SEAT, ask[8] & 0xFF, "its type");
        T.eq(RoomLink.SEAT_ASK, ask[9] & 0xFF, "an ask");
        byte[] back = RoomLink.seatFrame(RoomLink.SEAT_GIVE_BACK, 3, null);
        T.eq(3, back[10] & 0xFF, "the slot given back");
        byte[] none = RoomLink.seatFrame(RoomLink.SEAT_NONE, 0, "abcd1234");
        T.yes(RoomLink.seatNoneFor(none, none.length, "abcd1234"), "the host's none reaches the guest it is for");
        T.no(RoomLink.seatNoneFor(none, none.length, "zzzz9999"), "and no other");
        T.no(RoomLink.seatNoneFor(ask, ask.length, "abcd1234"), "an ask is no none");
        T.no(RoomLink.seatNoneFor(none, none.length, ""), "a device that doesn't know its media id yet takes none");
    }

    /** A guest's several seats in words (its line in the room, the people list, its own game menu). (slotsOf reads the room's JSON.) */
    public static void testSeveralSeatsInWords() {
        T.eq("player 2", RoomLink.playerWords(list(2)), "one seat");
        T.eq("players 2 and 3", RoomLink.playerWords(list(2, 3)), "two");
        T.eq("players 2, 3 and 4", RoomLink.playerWords(list(2, 3, 4)), "three");
    }
}
