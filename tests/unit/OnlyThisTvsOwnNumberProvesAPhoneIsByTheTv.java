package com.yosemite.arcade;

/**
 * A phone that scanned this TV's own QR is "by the TV": it may get the keyboard and mouse, works the TV's menu, and
 * the TV doesn't play its voice. Review 2026-12-04 (X5): saying so was enough. Now the phone has to send back the number from the QR.
 * This server doesn't host the phone page (RomM 5.5), so the path can't be tried on a device here: these tests are
 * the check.
 */
public class OnlyThisTvsOwnNumberProvesAPhoneIsByTheTv {
    private static final int MINE = 4321;

    public static void testTheTvsOwnNumberIsBelieved() {
        T.yes(RoomLink.scannedHere(true, MINE, MINE, 0), "the number from this TV's QR");
        T.no(RoomLink.wrongClaim(true, MINE, MINE), "and it is no strike");
    }

    public static void testSayingSoIsNotEnough() {
        T.no(RoomLink.scannedHere(true, 2, MINE, 0), "height 2: what versions before 0.27 sent");
        T.no(RoomLink.scannedHere(true, MINE + 1, MINE, 0), "a guessed number");
        T.yes(RoomLink.wrongClaim(true, 2, MINE), "a wrong claim counts");
        T.yes(RoomLink.wrongClaim(true, MINE + 1, MINE), "a wrong guess counts");
    }

    public static void testAPhoneElsewhereIsNoStrike() {
        T.no(RoomLink.scannedHere(true, 1, MINE, 0), "height 1 = not by the TV");
        T.no(RoomLink.wrongClaim(true, 1, MINE), "and it claimed nothing");
    }

    public static void testThreeWrongTriesAndEvenTheRightNumberIsIgnored() {
        T.yes(RoomLink.scannedHere(true, MINE, MINE, 2), "two wrong tries: still believed");
        T.no(RoomLink.scannedHere(true, MINE, MINE, 3), "three: not any more");
    }

    /**
     * 2026-12-07: a guest TV took any number as "by the TV", so it never played the voice of a phone by the host's
     * TV. Only its own number counts there too.
     */
    public static void testAGuestTvBelievesOnlyItsOwnNumberToo() {
        T.no(RoomLink.scannedHere(false, 7777, MINE, 0), "a phone by the host's TV is not by this one");
        T.yes(RoomLink.scannedHere(false, MINE, MINE, 0), "a phone that scanned this guest TV's code is");
        T.no(RoomLink.scannedHere(false, 1, MINE, 0), "not by any TV");
        T.no(RoomLink.wrongClaim(false, 7777, MINE), "a guest TV counts no strikes");
    }

    /** Review 2026-12-06: a phone by the host TV drove a guest TV's game menu. Its menu takes only its own phones. */
    public static void testOnlyAPhoneThatScannedThisTvWorksItsMenu() {
        T.yes(RoomLink.scannedHere(false, MINE, MINE, 0), "a guest TV: a phone that scanned its own code");
        T.no(RoomLink.scannedHere(false, 7777, MINE, 0), "a guest TV: a phone by the host TV");
        T.no(RoomLink.scannedHere(false, 1, MINE, 0), "a guest TV: a phone by no TV");
        T.yes(RoomLink.scannedHere(true, MINE, MINE, 0), "the host: its own phone");
        T.no(RoomLink.scannedHere(true, 7777, MINE, 0), "the host: a phone by a guest TV");
        T.no(RoomLink.scannedHere(true, MINE, MINE, 3), "the host: three wrong tries still count");
    }

    public static void testTheNumberFitsWhatTheStreamServerPassesOn() {
        T.yes(RoomLink.LOCAL >= 1000 && RoomLink.LOCAL <= 16384, "1000..16384, got " + RoomLink.LOCAL);
        T.eq(String.valueOf(RoomLink.LOCAL), RoomLink.localKey(), "the QR carries the same number");
    }
}
