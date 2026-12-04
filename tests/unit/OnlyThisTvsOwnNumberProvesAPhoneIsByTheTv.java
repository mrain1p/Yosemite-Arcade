package com.yosemite.arcade;

/**
 * A phone that scanned this TV's own QR is "by the TV": it may get the keyboard and mouse, and the TV doesn't play
 * its voice. Review 2026-12-04 (X5): saying so was enough. Now the phone has to send back the number from the QR.
 * This server doesn't host the phone page (RomM 5.5), so the path can't be tried on a device here: these tests are
 * the check.
 */
public class OnlyThisTvsOwnNumberProvesAPhoneIsByTheTv {
    private static final int MINE = 4321;

    public static void testTheTvsOwnNumberIsBelieved() {
        T.yes(RoomLink.byTheTv(true, MINE, MINE, 0), "the number from this TV's QR");
        T.no(RoomLink.wrongClaim(true, MINE, MINE), "and it is no strike");
    }

    public static void testSayingSoIsNotEnough() {
        T.no(RoomLink.byTheTv(true, 2, MINE, 0), "height 2: what versions before 0.27 sent");
        T.no(RoomLink.byTheTv(true, MINE + 1, MINE, 0), "a guessed number");
        T.yes(RoomLink.wrongClaim(true, 2, MINE), "a wrong claim counts");
        T.yes(RoomLink.wrongClaim(true, MINE + 1, MINE), "a wrong guess counts");
    }

    public static void testAPhoneElsewhereIsNoStrike() {
        T.no(RoomLink.byTheTv(true, 1, MINE, 0), "height 1 = not by the TV");
        T.no(RoomLink.wrongClaim(true, 1, MINE), "and it claimed nothing");
    }

    public static void testThreeWrongTriesAndEvenTheRightNumberIsIgnored() {
        T.yes(RoomLink.byTheTv(true, MINE, MINE, 2), "two wrong tries: still believed");
        T.no(RoomLink.byTheTv(true, MINE, MINE, 3), "three: not any more");
    }

    public static void testAGuestTvTakesTheClaim() {
        T.yes(RoomLink.byTheTv(false, 7777, MINE, 0), "it can't check another TV's number");
        T.no(RoomLink.byTheTv(false, 1, MINE, 0), "not by the TV");
        T.no(RoomLink.wrongClaim(false, 7777, MINE), "a guest TV counts no strikes");
    }

    public static void testTheNumberFitsWhatTheStreamServerPassesOn() {
        T.yes(RoomLink.LOCAL >= 1000 && RoomLink.LOCAL <= 16384, "1000..16384, got " + RoomLink.LOCAL);
        T.eq(String.valueOf(RoomLink.LOCAL), RoomLink.localKey(), "the QR carries the same number");
    }
}
