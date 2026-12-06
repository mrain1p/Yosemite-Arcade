package com.yosemite.arcade;

import java.lang.reflect.Field;

/**
 * A phone page on the TV's own address that the browser put away and brings back (back-forward cache) says hello
 * again with the seat it let go ("hello,<name>,<slot>"), and gets that seat when it is still free. Before
 * 2026-12-06 its hello named no seat, so in a game it could come back as another player.
 */
public class APhoneThatComesBackAsksForItsOwnSeat {

    public static void testTheSeatIsReadFromTheEndOfTheHello() {
        T.eq(2, PhoneHub.helloSeat("Alex,2"), "a page coming back names its seat");
        T.eq("Alex", PhoneHub.helloName("Alex,2"), "the seat is not part of the name");
        T.eq(-1, PhoneHub.helloSeat("Alex,-1"), "a first hello names none");
        T.eq("Alex", PhoneHub.helloName("Alex,-1"), "nor is the 'none'");
    }

    public static void testAPlainHelloStillWorks() {
        // the device tools speak the hub's protocol without a seat
        T.eq(-1, PhoneHub.helloSeat("Tester A"), "no seat named");
        T.eq("Tester A", PhoneHub.helloName("Tester A"), "the whole name");
        T.eq("Tester A,x", PhoneHub.helloName("Tester A,x"), "a comma that isn't a seat stays in the name (cleaned later)");
        T.eq(-1, PhoneHub.helloSeat("Tester A,x"), "and names no seat");
    }

    public static void testOnlyARealSeatCounts() {
        T.eq(-1, PhoneHub.helloSeat("Alex," + PadBridge.SLOTS), "past the last seat");
        T.eq(-1, PhoneHub.helloSeat("Alex,99999999999"), "not a number the TV can read");
        T.eq(0, PhoneHub.helloSeat("Alex,0"), "player 1's seat is a seat");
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
            // no phones and no controllers: a plain hello gets player 1 first, a page coming back its own seat
            T.eq(3, relay.claimSlot("Alex", PhoneHub.helloSeat("Alex,3")), "its seat from before");
            T.eq(0, relay.claimSlot("Alex", PhoneHub.helloSeat("Alex,0")), "player 1's seat too, when it held it");
        } finally {
            g.set(null, before);
        }
    }
}
