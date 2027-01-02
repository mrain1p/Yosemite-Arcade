package com.yosemite.arcade;

/**
 * Hangout.next / afterRefusal: which room a device is in. RomM 5.6 lets 16 players into a room and leaves a full
 * room out of its list. A device in a working room stays there and moves only to an older listed room that has
 * place for everyone with it; a device with no room that finds none listed asks for the room it was in last
 * before it opens one, and "Room is full" makes it wait, not open a second. (Proven on a throwaway 5.6.0-alpha.1,
 * 2027-01-02: connection 17 refused, the full room gone from the list.)
 */
public final class AFullHangoutStaysCalm {

    private static final String OLD = "arcadetv-aaa-1111", MINE = "arcadetv-bbb-2222", NEW = "arcadetv-ccc-3333";

    public static void testADeviceInAFullRoomThatIsNoLongerListedStays() {
        T.eq(Hangout.STAY, Hangout.next(MINE, false, null, 0, 0, 16, true, true, false), "nothing listed: ours is full and hidden");
        T.eq(Hangout.STAY, Hangout.next(MINE, false, NEW, 1, 16, 16, true, true, false), "only the overflow room is listed: it is younger");
    }

    public static void testTwoOpenedAtTheSameMomentStillBecomeOne() {
        T.eq(Hangout.JOIN, Hangout.next(MINE, false, OLD, 1, 200, 1, true, true, false), "the older one wins");
        T.eq(Hangout.STAY, Hangout.next(OLD, false, OLD, 2, 200, 2, true, true, false), "the one in the older room stays");
    }

    public static void testTheOverflowMovesOnlyWhenAllOfItFits() {
        T.eq(Hangout.STAY, Hangout.next(NEW, false, OLD, 15, 16, 3, true, true, false), "one place, three here: nobody leaves");
        T.eq(Hangout.JOIN, Hangout.next(NEW, false, OLD, 13, 16, 3, true, true, false), "three places, three here");
        T.eq(Hangout.JOIN, Hangout.next(NEW, false, OLD, 40, 0, 3, true, true, false), "a RomM that names no limit");
    }

    public static void testADeviceRommsListLostJoinsItsOwnRoomAgain() {
        T.eq(Hangout.AGAIN, Hangout.next(MINE, true, MINE, 4, 16, 4, true, true, false), "listed");
        T.eq(Hangout.AGAIN, Hangout.next(MINE, true, null, 0, 0, 4, true, true, false), "full and hidden");
    }

    public static void testWithNoRoomAListedOneIsJoined() {
        T.eq(Hangout.JOIN, Hangout.next(null, false, OLD, 3, 16, 1, true, false, false), "");
        T.eq(Hangout.JOIN, Hangout.next(null, false, OLD, 3, 16, 1, true, true, true), "also when this device can't open one");
    }

    public static void testWithNoneListedTheLastRoomIsAskedBeforeOneIsOpened() {
        T.eq(Hangout.LAST, Hangout.next(null, false, null, 0, 0, 1, true, true, false), "it may be full, which the list doesn't show");
        T.eq(Hangout.OPEN, Hangout.next(null, false, null, 0, 0, 1, true, false, false), "never in one here: open");
        T.eq(Hangout.WAIT, Hangout.next(null, false, null, 0, 0, 1, true, false, true), "RomM won't let this device open one");
        T.eq(Hangout.WAIT, Hangout.next(null, false, null, 0, 0, 1, false, true, false), "RomM gave no list: nothing is known");
    }

    public static void testAFullRoomMeansWaitingAMinuteNotASecondRoom() {
        T.eq(60_000L, Hangout.afterRefusal("Room is full", false, true), "");
        T.eq(0L, Hangout.afterRefusal("Room is full", true, false), "it filled while we moved: back to the room we came from");
    }

    public static void testRommsPasswordCounterIsLeftToRunOut() {
        T.yes(Hangout.afterRefusal("Too many password attempts, try again in a minute", false, false) > 60_000, "asking every 5 s kept it tripped");
    }

    public static void testAKeptRoomThatIsGoneIsForgottenAtOnce() {
        T.eq(500L, Hangout.afterRefusal("Room not found", false, true), "");
        T.eq(500L, Hangout.afterRefusal("Incorrect password", false, true), "");
        T.eq(5000L, Hangout.afterRefusal("Room not found", false, false), "a listed room that went in the meantime: as before");
        T.eq(5000L, Hangout.afterRefusal("Player already in room", false, false), "");
    }
}
