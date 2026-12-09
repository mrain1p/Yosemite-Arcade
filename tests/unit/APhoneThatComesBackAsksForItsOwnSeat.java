package com.yosemite.arcade;

import java.lang.reflect.Field;

/**
 * A phone page on the TV's own address that the browser put away and brings back (back-forward cache) says hello
 * again with the seat it let go ("hello,<name>,<slot>"), and gets that seat when it is still free. Before
 * 2026-12-06 its hello named no seat, so in a game it could come back as another player.
 */
public class APhoneThatComesBackAsksForItsOwnSeat {

    public static void testTheSeatIsReadFromTheEndOfTheHello() {
        T.eq(2, LanWords.helloSeat("Alex,2"), "a page coming back names its seat");
        T.eq("Alex", LanWords.helloName("Alex,2"), "the seat is not part of the name");
        T.eq(-1, LanWords.helloSeat("Alex,-1"), "a first hello names none");
        T.eq("Alex", LanWords.helloName("Alex,-1"), "nor is the 'none'");
    }

    public static void testAPlainHelloStillWorks() {
        // the device tools speak the hub's protocol without a seat
        T.eq(-1, LanWords.helloSeat("Tester A"), "no seat named");
        T.eq("Tester A", LanWords.helloName("Tester A"), "the whole name");
        T.eq("Tester A,x", LanWords.helloName("Tester A,x"), "a comma that isn't a seat stays in the name (cleaned later)");
        T.eq(-1, LanWords.helloSeat("Tester A,x"), "and names no seat");
    }

    public static void testOnlyARealSeatCounts() {
        T.eq(-1, LanWords.helloSeat("Alex," + PadBridge.SLOTS), "past the last seat");
        T.eq(-1, LanWords.helloSeat("Alex,99999999999"), "not a number the TV can read");
        T.eq(0, LanWords.helloSeat("Alex,0"), "player 1's seat is a seat");
    }

    public static void testBetweenGamesItGetsItsSeatBackWhenFree() throws Exception {
        Field g = Phones.class.getDeclaredField("game");
        g.setAccessible(true);
        Object before = g.get(null);
        g.set(null, null);
        try {
            Field f = Phones.class.getDeclaredField("RELAY");
            f.setAccessible(true);
            PhoneHub.Host relay = (PhoneHub.Host) f.get(null);
            // no phones and no controllers: player 1 first, as the game will seat it (Seats.pick, the one rule; PP-C3:
            // the lobby said "Player 4" and the game then made it Player 1). Its own seat from before comes next:
            // APhoneIsSeatedByOneRuleEverywhere.
            T.eq(0, relay.claimSlot("Alex", LanWords.helloSeat("Alex,3")), "player 1 while nobody has it");
            T.eq(0, relay.claimSlot("Alex", LanWords.helloSeat("Alex,0")), "player 1's seat, when it held it");
        } finally {
            g.set(null, before);
        }
    }
}
