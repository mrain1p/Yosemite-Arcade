package com.yosemite.arcade;

/**
 * Who has which profile picture (FaceBook) is told by several sources that disagree in time: RomM itself (no stamp),
 * a device that saved a picture (the time it did), a second device of the same person that started before that and
 * still says "none". RomM cannot take a picture away, so "has one" stays; the later stamp wins; no stamp changes none.
 */
public final class APictureOnceKnownIsNotUnlearnt {
    private static final String B = "http://romm";

    public static void testAnOlderDeviceSayingNoneDoesNotTakeThePictureAway() {
        FaceBook book = new FaceBook();
        T.eq(true, book.learn(B, "Ana", 7, true, 5000), "a device saved one");
        T.eq(false, book.learn(B, "ana", 7, false, 0), "her other device, started earlier, says none: nothing changes");
        T.eq(true, book.of("ANA").has, "still has one");
        T.eq(5000L, book.of("ana").stamp, "and the stamp is kept");
    }

    public static void testTheLaterStampWinsAndNoStampLeavesIt() {
        FaceBook book = new FaceBook();
        book.learn(B, "ana", 7, true, 5000);
        T.eq(false, book.learn(B, "ana", 7, true, 0), "RomM says there is one, not which: as it was");
        T.eq(false, book.learn(B, "ana", 7, true, 4000), "an older save heard late");
        T.eq(true, book.learn(B, "ana", 7, true, 9000), "a newer save: shown again");
        T.eq("7|9000", book.of("ana").key(), "one picture is the account and its stamp");
    }

    public static void testANameOnAnotherAccountOrServerStartsAgain() {
        FaceBook book = new FaceBook();
        book.learn(B, "ana", 7, true, 5000);
        T.eq(true, book.learn(B, "ana", 9, false, 0), "the name now belongs to another account");
        T.eq(false, book.of("ana").has, "which has none");
        T.eq(true, book.learn("http://other", "ana", 9, true, 0), "another server");
        T.eq("/api/users/9/avatar", book.of("ana").path(), "where RomM serves it");
    }

    public static void testNothingIsKeptWithoutAnAccountOrAName() {
        FaceBook book = new FaceBook();
        T.eq(false, book.learn(B, "ana", 0, true, 1), "no account id");
        T.eq(false, book.learn(B, " ", 7, true, 1), "no name");
        T.eq(false, book.learn(null, "ana", 7, true, 1), "no server");
        T.eq(null, book.of("ana"), "nothing known");
        T.eq(null, book.of(null), "nobody");
    }
}
