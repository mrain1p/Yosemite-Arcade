package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * OwnSlots: the books of the host connection's own gamepad slots (see TheHostsPlayersShareOneConnection for the whole
 * path). Which slot is asked for (RoomLink.claimOwn: the lowest nobody in the room holds or is being given), when one
 * goes back (30 s unused, one kept while nobody plays), and that nothing is asked or given back twice.
 */
public final class TheHostsSlotsComeAndGoByOneRule {

    private static HashSet<Integer> set(Integer... s) { return new HashSet<>(Arrays.asList(s)); }

    public static void testTheLowestFreeSlotIsAskedFor() {
        T.eq(2, OwnSlots.next(set(1), 0), "we hold player 1: player 2");
        T.eq(3, OwnSlots.next(set(1, 2), 0), "a guest holds player 2: player 3");
        T.eq(1, OwnSlots.next(set(2), 0), "a guest holds player 2 and we hold none: player 1");
        T.eq(2, OwnSlots.next(set(1, 3), 2), "player 2 asked a moment ago, no answer yet: asked again, never a second slot");
        T.eq(4, OwnSlots.next(set(1, 2, 3), 2), "player 2 went to someone meanwhile: the next free one");
        T.eq(0, OwnSlots.next(set(1, 2, 3, 4), 0), "every slot taken");
        T.eq(1, OwnSlots.next(null, 0), "an empty room");
    }

    public static void testASlotGoesBackAfterThirtySecondsUnused() {
        OwnSlots o = new OwnSlots();
        o.seen(new int[]{0, 1}, set(1, 2), 1_000);
        T.eq(-1L, o.nextLetGo(), "both in use: nothing waits");
        o.seen(new int[]{0, 1}, set(1), 5_000);           // player 2 left
        T.eq(35_000L, o.nextLetGo(), "due 30 s after it was last used");
        T.eq(Arrays.<Integer>asList(), o.letGo(34_999), "not before");
        T.eq(Arrays.asList(2), o.letGo(35_000), "then player 2 goes");
        T.eq(Arrays.<Integer>asList(), o.letGo(39_999), "never twice while the server's answer is on its way");
        T.eq(40_000L, o.nextLetGo(), "unless the server still lists it 5 s later (the room was down)");
        T.eq(Arrays.asList(2), o.letGo(40_000), "then it is given back again");
        o.seen(new int[]{0}, set(1), 40_100);              // ROLE_UPDATE {"slot":1}
        T.eq(-1L, o.nextLetGo(), "the books follow the server's list");
    }

    public static void testAGiveBackTheRoomNeverTookIsForgottenOnceTheSlotIsUsedAgain() {
        OwnSlots o = new OwnSlots();
        o.seen(new int[]{0, 1}, set(1), 0);                // player 2 idle from the start
        T.eq(Arrays.asList(2), o.letGo(30_000), "given back after 30 s");
        o.seen(new int[]{0, 1}, set(1, 2), 31_000);        // the room never took it, and player 2 plays again
        o.seen(new int[]{0, 1}, set(1), 60_000);           // idle again, much later
        T.eq(Arrays.<Integer>asList(), o.letGo(61_000), "a fresh 30 s, not the old give-back's 5 s");
        T.eq(Arrays.asList(2), o.letGo(90_000), "then it goes");
    }

    public static void testASlotUsedAgainStopsItsClock() {
        OwnSlots o = new OwnSlots();
        o.seen(new int[]{0, 1}, set(1), 0);
        o.seen(new int[]{0, 1}, set(1, 2), 20_000);        // back within the 30 s
        o.seen(new int[]{0, 1}, set(1), 25_000);           // gone again: a new 30 s
        T.eq(Arrays.<Integer>asList(), o.letGo(40_000), "not counted from the first time");
        T.eq(Arrays.asList(2), o.letGo(55_000), "30 s after the second");
    }

    public static void testNobodyHereKeepsTheLowestSlot() {
        OwnSlots o = new OwnSlots();
        o.seen(new int[]{1, 2}, set(), 0);                 // we hold players 2 and 3, nobody plays
        T.eq(Arrays.asList(3), o.letGo(30_000), "player 3 goes; player 2 stays as this TV's own seat");
        OwnSlots p = new OwnSlots();
        p.seen(new int[]{0, 1}, set(2), 0);                // only player 2 plays
        T.eq(Arrays.asList(1), p.letGo(30_000), "with someone playing, every unused slot goes, the first too");
    }

    public static void testOneAskAtATime() {
        OwnSlots o = new OwnSlots();
        T.yes(o.mayAsk(0), "the first ask");
        o.asked(0);
        T.no(o.mayAsk(2_999), "not while it waits for its answer");
        T.yes(o.mayAsk(3_000), "again when no answer came in 3 s");
        o.asked(3_000);
        o.listChanged();                                   // ROLE_UPDATE
        T.yes(o.mayAsk(3_010), "the next player asks at once");
        o.asked(3_010);
        o.answer(0, 3_020);                                // every slot taken
        T.no(o.mayAsk(50_000), "a minute's rest after \"all taken\"");
        T.eq(63_020L, o.nextAsk(), "a waiting player looks again then");
        T.yes(o.mayAsk(63_020), "then again");
        o.asked(63_020);
        o.answer(0, 63_030);
        o.freed();                                         // a guest gave a slot back
        T.yes(o.mayAsk(63_040), "at once");
    }

    public static void testLetGoListsInOrder() {
        OwnSlots o = new OwnSlots();
        o.seen(new int[]{0, 1, 2, 3}, set(1), 0);
        List<Integer> go = o.letGo(30_000);
        T.eq(Arrays.asList(2, 3, 4), go, "the three unused, lowest first");
    }
}
