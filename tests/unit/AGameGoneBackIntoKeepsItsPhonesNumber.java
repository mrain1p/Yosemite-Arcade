package com.yosemite.arcade;

/**
 * A phone that scanned the TV's code carries the TV's number (RoomLink.LOCAL), which was new per app run. Test J
 * (2026-12-06): after the app was closed and the TV went back into the game, that phone's Home was ignored and the
 * menu note never showed, because the new run had another number. The game's claim note now keeps the numbers, and
 * the run that goes back in takes them too (RoomLink.keep).
 */
public class AGameGoneBackIntoKeepsItsPhonesNumber {

    public static void testAKeptNumberCountsAsThisTvs() {
        int old = RoomLink.LOCAL == 5000 ? 5001 : 5000;
        try {
            RoomLink.keep(new int[]{old});
            T.yes(RoomLink.isLocal(old), "the earlier run's number");
            T.yes(RoomLink.isLocal(RoomLink.LOCAL), "and this run's");
            T.no(RoomLink.isLocal(old + 7), "not any other");
            int[] n = RoomLink.numbers();
            T.eq(2, n.length, "both are said (the menu frame goes once per number)");
            T.eq(RoomLink.LOCAL, n[n.length - 1], "this run's last");
        } finally { RoomLink.keep(null); }
    }

    public static void testAGameOfThisRunKeepsNone() {
        RoomLink.keep(null);
        T.eq(1, RoomLink.numbers().length, "only this run's number");
        T.no(RoomLink.isLocal(RoomLink.LOCAL + 1), "an old one no longer counts");
    }

    public static void testOnlyNumbersAQrCanCarryAreKept() {
        try {
            RoomLink.keep(new int[]{1, 999, 20000, RoomLink.LOCAL});
            T.eq(1, RoomLink.numbers().length, "too small, too large or this run's own: nothing kept");
            RoomLink.keep(new int[]{1001, 1002, 1003, 1004, 1005});
            T.eq(4, RoomLink.numbers().length, "three earlier runs at most, and this run's");
            T.no(RoomLink.isLocal(1001) && RoomLink.LOCAL != 1001, "the oldest goes first");
        } finally { RoomLink.keep(null); }
    }
}
