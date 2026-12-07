package com.yosemite.arcade;

/**
 * FrameGrab.Kept: once the copies of the game's picture stop (failed twice in a row, no frame three times in a row,
 * or one copy threw), the picture kept before is dropped, so the save the game files at its end never gets a picture
 * from long before (review of save-shots, 2026-12-07: a Dolphin game whose copy threw at minute 10 of 120 would have
 * put the minute-10 picture on the new save, with only "added" in the event log).
 */
public class AnOldPictureIsDroppedWhenTheGamesPictureStopsBeingReadable {

    static final byte[] SHOT = {1, 2, 3};

    public static void testACopyThatThrowsDropsThePictureKept() {
        FrameGrab.Kept k = new FrameGrab.Kept();
        k.picture(SHOT);
        T.yes(k.threw("it threw OutOfMemoryError"), "stopped now (said once)");
        T.eq(null, k.latest(), "no old picture for the save");
        T.eq("it threw OutOfMemoryError", k.unreadable(), "and the event log says why");
        T.no(k.threw("again"), "said only once");
        k.picture(SHOT);
        T.eq(null, k.latest(), "nothing is kept after the copies stopped");
    }

    public static void testTwoFailedCopiesInARowStopThem() {
        FrameGrab.Kept k = new FrameGrab.Kept();
        k.picture(SHOT);
        T.no(k.failed("copy error 1"), "one failure is not enough");
        T.eq(SHOT, k.latest(), "the picture stays meanwhile");
        T.yes(k.failed("copy error 1"), "the second in a row stops them");
        T.eq(null, k.latest(), "and drops the picture");
    }

    public static void testAFailureBetweenGoodCopiesStopsNothing() {
        FrameGrab.Kept k = new FrameGrab.Kept();
        T.no(k.failed("x"), "one");
        k.copied();
        T.no(k.failed("x"), "not in a row");
        T.no(k.isOff(), "still copying");
    }

    public static void testThreeCopiesWithNoFrameInARowStopThem() {
        FrameGrab.Kept k = new FrameGrab.Kept();
        k.picture(SHOT);
        T.no(k.noFrame("no frame to copy"), "first");
        T.no(k.noFrame("no frame to copy"), "second");
        T.yes(k.noFrame("no frame to copy"), "the third in a row, not a fourth");
        T.eq(null, k.latest(), "the picture goes with them");
    }

    public static void testAFrameBetweenStartsTheCountAgain() {
        FrameGrab.Kept k = new FrameGrab.Kept();
        k.noFrame("n");
        k.noFrame("n");
        k.copied();
        T.no(k.noFrame("n"), "counted from the good copy");
        T.no(k.isOff(), "still copying");
    }
}
