package com.yosemite.arcade;

/**
 * TileDecode: a friend's camera tile whose decoder failed to start, broke, or was found released makes it again with
 * a later frame (RETRY_MS later, then less often while it keeps failing, up to MAX_RETRY_MS) and then waits for that
 * friend's next full picture, while the friend keeps sending. It never stays black for good.
 */
public final class AFriendsCameraTileNeverGivesUpOnItsDecoder {

    private static final boolean KEY = true, DELTA = false;

    public static void testADecoderThatFailedToStartIsMadeAgainWithALaterFrame() {
        TileDecode t = new TileDecode();
        t.surface(true);
        T.yes(t.mayMake(1_000), "the picture is there: a decoder is made");
        t.made(false); // "currently at Released state"
        T.eq(TileDecode.DROP, t.frame(DELTA, 1_100), "a frame right after: not tried again yet");
        T.eq(TileDecode.MAKE, t.frame(DELTA, 1_000 + TileDecode.RETRY_MS), "half a second later: made again");
        T.eq(TileDecode.DROP, t.frame(DELTA, 1_000 + TileDecode.RETRY_MS + 20), "being made: frames wait");
        t.made(true);
        T.eq(TileDecode.WAIT_KEY, t.frame(DELTA, 1_700), "made: it waits for a full picture (asked for)");
        T.eq(TileDecode.FEED, t.frame(KEY, 1_800), "the full picture: decoded");
        T.eq(TileDecode.FEED, t.frame(DELTA, 1_850), "and the pictures after it");
    }

    public static void testADecoderThatBrokeIsMadeAgainAndWaitsForAFullPicture() {
        TileDecode t = new TileDecode();
        t.surface(true);
        t.mayMake(0);
        t.made(true);
        T.eq(TileDecode.FEED, t.frame(KEY, 100), "decoding");
        t.broke();
        T.eq(TileDecode.MAKE, t.frame(DELTA, 700), "broken: made again with the next frame");
        t.made(true);
        T.eq(TileDecode.WAIT_KEY, t.frame(DELTA, 720), "a picture made from the middle would be garbage: waits");
        T.eq(TileDecode.FEED, t.frame(KEY, 900), "the friend's next full picture");
    }

    public static void testItKeepsTryingForAsLongAsFramesComeLessOftenWhileItFails() {
        TileDecode t = new TileDecode();
        t.surface(true);
        t.mayMake(0);
        t.made(false);
        java.util.List<Long> at = new java.util.ArrayList<>();
        for (long now = 0; now < 60_000; now += 50) {
            if (t.frame(DELTA, now) == TileDecode.MAKE) { at.add(now); t.made(false); }
        }
        T.eq(500L, at.get(0), "the first failure: tried again half a second later");
        T.eq(1_500L, at.get(1), "then a second later");
        T.eq(3_500L, at.get(2), "then two seconds later");
        T.eq(7_500L, at.get(3), "then four");
        T.eq(11_500L, at.get(4), "and never more than four seconds apart");
        T.eq(59_500L, at.get(at.size() - 1), "never given up while frames come");
    }

    public static void testADecoderThatStartsOrANewSurfaceBringsTheQuickRetryBack() {
        TileDecode t = new TileDecode();
        t.surface(true);
        for (int i = 0; i < 6; i++) t.made(false);
        T.eq(TileDecode.MAX_RETRY_MS, t.gap(), "failing over and over: the longest gap");
        t.made(true);
        T.eq(TileDecode.RETRY_MS, t.gap(), "a decoder that started: quick again");
        t.broke();
        T.eq(TileDecode.RETRY_MS, t.gap(), "and when it breaks later, the first retry is quick");
        for (int i = 0; i < 6; i++) t.made(false);
        t.surface(false);
        t.surface(true);
        T.eq(TileDecode.RETRY_MS, t.gap(), "a new picture surface: quick again");
    }

    public static void testNoSurfaceNoDecoder() {
        TileDecode t = new TileDecode();
        T.eq(TileDecode.DROP, t.frame(KEY, 0), "no picture surface yet: nothing to decode into");
        T.no(t.mayMake(0), "and nothing made");
        t.surface(true);
        t.mayMake(0);
        t.made(true);
        t.surface(false);
        T.no(t.hasDecoder(), "the surface went: the decoder went with it");
        T.eq(TileDecode.DROP, t.frame(KEY, 1_000), "dropped while there's no surface");
    }
}
