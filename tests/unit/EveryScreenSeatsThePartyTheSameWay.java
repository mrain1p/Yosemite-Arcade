package com.yosemite.arcade;

import java.util.Arrays;
import java.util.List;

/**
 * Seats: the one list of who holds players 1-4 before a game, read by Play together's "On this TV" card and by
 * Players & controllers.
 * Incident (0.27.6, 2026-12-04): in a party of two the party screen showed two seats taken, the card said
 * "0 of 4" with four empty rows, and Players & controllers showed four "Add player" cards.
 */
public final class EveryScreenSeatsThePartyTheSameWay {

    private static String[] local(String... names) { return Arrays.copyOf(names, 4); }

    // The seat lines as a TV words them: Device decides "TV" once per run, so it is told here (no Context in tests).
    static {
        try {
            java.lang.reflect.Field tv = Device.class.getDeclaredField("tv");
            tv.setAccessible(true);
            tv.set(null, Boolean.TRUE);
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }

    private static String show(Seats.Seat[] seats) {
        StringBuilder b = new StringBuilder();
        for (Seats.Seat s : seats) {
            if (b.length() > 0) b.append(" | ");
            b.append(s == null ? "-" : Seats.line(null, s) + (s.spare ? " (spare)" : ""));
        }
        return b.toString();
    }

    public static void testWithoutAPartyPlayersKeepTheNumberTheyHaveHere() {
        Seats.Seat[] s = Seats.arrange(local(null, "Pad A", null, "Bo"), new boolean[]{false, false, false, true}, null, "Mia", false);
        T.eq("- | Pad A | - | Bo (phone)", show(s), "gaps stay");
        T.eq(1, s[1].slot, "the card knows which player here it is");
        T.eq(2, Seats.taken(s), "two of four");
    }

    public static void testAHostWithAControllerIsPlayerOneAndTheFriendPlayerTwo() {
        List<String> order = Arrays.asList("Mia", "Sam");
        Seats.Seat[] s = Seats.arrange(local("Pad A"), null, order, "mia", true);
        T.eq("Pad A | Sam · on their TV | - | -", show(s), "host first");
        T.eq(2, Seats.taken(s), "two of four");
    }

    /** The party leaves a host with only the remote out of its seat order: the friend is player 1. */
    public static void testAHostWithOnlyTheRemoteWatchesAndTheFriendIsPlayerOne() {
        Seats.Seat[] s = Seats.arrange(local(), null, Arrays.asList("Sam"), "Mia", true);
        T.eq("Sam · on their TV | - | - | -", show(s), "as the party screen's seat chips");
    }

    public static void testAloneInAPartyTheRemoteHoldsPlayerOne() {
        Seats.Seat[] s = Seats.arrange(local(), null, Arrays.asList("Mia"), "Mia", true);
        T.eq("You · TV remote | - | - | -", show(s), "the remote plays when nobody else does");
    }

    public static void testAControllerKeptAsPlayerThreeMovesUpInAParty() {
        Seats.Seat[] s = Seats.arrange(local(null, null, "Pad C"), null, Arrays.asList("Mia", "Sam"), "Mia", true);
        T.eq("Pad C | Sam · on their TV | - | -", show(s), "players pack onto the seats in order");
        T.eq(2, s[0].slot, "still this TV's player 3");
    }

    public static void testTheHostsSecondPlayerSitsBeforeTheFriend() {
        Seats.Seat[] s = Seats.arrange(local("Pad A", "Ana"), new boolean[]{false, true, false, false}, Arrays.asList("Mia", "Sam"), "Mia", true);
        T.eq("Pad A | Ana (phone) | Sam · on their TV | -", show(s), "this TV's players, then friends");
    }

    public static void testOnAMembersTvTheHostComesFirst() {
        Seats.Seat[] s = Seats.arrange(local(), null, Arrays.asList("Mia", "Sam"), "Sam", false);
        T.eq("Mia · on their TV | You · TV remote | - | -", show(s), "a guest's remote gets a seat");
    }

    /** A friend's game gives each TV one seat: a member's second controller has none. */
    public static void testAMembersSecondControllerIsShownAsSpare() {
        Seats.Seat[] s = Seats.arrange(local("Pad A", "Pad B"), null, Arrays.asList("Mia", "Sam"), "Sam", false);
        T.eq("Mia · on their TV | Pad A | Pad B (spare) | -", show(s), "kept on the page, not counted");
        T.eq(2, Seats.taken(s), "two of four");
    }

    public static void testNoMoreThanFourSeats() {
        Seats.Seat[] s = Seats.arrange(local("A", "B", "C"), null, Arrays.asList("Mia", "Sam", "Alex"), "Mia", true);
        T.eq("A | B | C | Sam · on their TV", show(s), "the fifth has no seat");
    }
}
