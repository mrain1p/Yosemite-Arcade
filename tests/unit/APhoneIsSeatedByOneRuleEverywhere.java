package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Seats.pick: the one rule that seats a phone, between games (Phones), in a stream (StreamParty) and in an in-browser
 * game (PadBridge.addPhone). The TV remote is never a player, so player 1 comes first. Before (review 2026-12-08,
 * PP-C3) the lobby put a phone back on its own seat first and a game put player 1 first: the lobby said "Player 3" and
 * the game then made it Player 1.
 */
public final class APhoneIsSeatedByOneRuleEverywhere {

    private static int pick(Set<Integer> taken, Set<Integer> controllers, int prefer, int next) {
        return Seats.pick(4, s -> !taken.contains(s), controllers::contains, prefer, next);
    }

    private static Set<Integer> set(Integer... s) { return new HashSet<>(Arrays.asList(s)); }

    public static void testPlayerOneFirstWhileNobodyHasIt() {
        T.eq(0, pick(set(), set(), -1, -1), "a first phone is player 1");
        T.eq(0, pick(set(), set(), 2, -1), "also one that held player 3 last time: the game would make it player 1");
    }

    public static void testThenItsOwnSeatFromBefore() {
        T.eq(2, pick(set(0), set(), 2, -1), "player 1 taken: its own seat");
        T.eq(1, pick(set(0, 2), set(), 2, -1), "its own seat taken too: the first free");
    }

    public static void testTheSeatKeptOnPlayersAndControllersComesFirst() {
        T.eq(3, pick(set(), set(), -1, 3), "Add player 4 > A phone");
        T.eq(0, pick(set(3), set(), -1, 3), "taken meanwhile: the rule as ever");
    }

    /** A switched-on controller remembered on a seat takes it back with its first press: a phone sits elsewhere. */
    public static void testASeatAControllerIsRememberedOnComesLast() {
        T.eq(1, pick(set(), set(0), -1, -1), "player 1 is a controller's: the next seat");
        T.eq(1, pick(set(), set(0, 2), 2, -1), "its own seat is a controller's now: the first free one nobody holds");
        T.eq(2, pick(set(0, 1, 3), set(2), -1, -1), "only a controller's seat is free: it takes it after all");
        T.eq(2, pick(set(0), set(1), -1, 1), "a seat kept for it that a controller holds: the first free one nobody holds");
    }

    public static void testEverySeatTakenIsNoSeat() {
        T.eq(-1, pick(set(0, 1, 2, 3), set(), 1, 1), "full");
        T.eq(-1, Seats.pick(0, s -> true, s -> false, 0, 0), "a game with no seat to give (a guest whose one seat is played)");
        T.eq(0, Seats.pick(1, s -> true, s -> false, 2, -1), "a guest's one seat; a number past it is no seat");
    }
}
