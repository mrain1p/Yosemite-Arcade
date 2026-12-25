package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashSet;

/**
 * OwnSlots while the people at a device chose to watch (sitOut): every slot of its connection goes back, the last
 * one too, a quarter of a second after its player stopped, so someone else can have the seat at once. Playing again
 * is the usual books (TheHostsSlotsComeAndGoByOneRule).
 */
public final class WatchingFreesEverySeatAtOnce {

    private static HashSet<Integer> set(Integer... s) { return new HashSet<>(Arrays.asList(s)); }

    public static void testTheLastSlotGoesBackToo() {
        OwnSlots o = new OwnSlots();
        o.seen(new int[]{0}, set(1), 1_000);               // player 1 plays here
        o.sitOut(true);
        o.seen(new int[]{0}, set(), 2_000);                // the seat map with nobody playing
        T.eq(2_000L + OwnSlots.OUT_MS, o.nextLetGo(), "due a moment after its player stopped, not kept as this device's own seat");
        T.eq(Arrays.<Integer>asList(), o.letGo(2_000 + OwnSlots.OUT_MS - 1), "not before the held buttons went up");
        T.eq(Arrays.asList(1), o.letGo(2_000 + OwnSlots.OUT_MS), "then player 1 goes back");
        T.eq(Arrays.<Integer>asList(), o.letGo(3_000), "never twice while the server's answer is on its way");
        o.seen(new int[]{}, set(), 3_100);                 // ROLE_UPDATE without it
        T.eq(-1L, o.nextLetGo(), "nothing left to give back");
    }

    public static void testEverySlotGoesNotOnlyTheSpareOnes() {
        OwnSlots o = new OwnSlots();
        o.seen(new int[]{0, 1}, set(1, 2), 0);
        o.sitOut(true);
        o.seen(new int[]{0, 1}, set(), 10_000);
        T.eq(Arrays.asList(1, 2), o.letGo(10_000 + OwnSlots.OUT_MS), "both players' seats");
    }

    public static void testAGiveBackTheRoomMissedIsSentAgain() {
        OwnSlots o = new OwnSlots();
        o.sitOut(true);
        o.seen(new int[]{0}, set(), 0);
        T.eq(Arrays.asList(1), o.letGo(OwnSlots.OUT_MS), "given back");
        o.seen(new int[]{0}, set(), 1_000);                // the server still lists it (the room was down)
        T.eq(Arrays.<Integer>asList(), o.letGo(OwnSlots.OUT_MS + OwnSlots.RELEASE_WAIT_MS - 1), "not at once");
        T.eq(Arrays.asList(1), o.letGo(OwnSlots.OUT_MS + OwnSlots.RELEASE_WAIT_MS), "again after the usual wait");
    }

    public static void testPlayingAgainKeepsTheSeatAndAsksAtOnce() {
        OwnSlots o = new OwnSlots();
        o.sitOut(true);
        o.answer(0, 5_000);                                // (an old "every slot taken" from before)
        T.no(o.mayAsk(6_000), "refused a moment ago");
        o.sitOut(false);
        T.no(o.sittingOut(), "playing again");
        T.yes(o.mayAsk(6_000), "taking a seat asks now, whatever was refused while watching");
        o.seen(new int[]{0}, set(), 7_000);
        T.eq(-1L, o.nextLetGo(), "and the one slot is kept again while nobody presses");
    }
}
