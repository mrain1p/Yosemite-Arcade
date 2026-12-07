package com.yosemite.arcade;

/**
 * TileDecode: a friend's camera tile whose decoder failed to start, broke, or was found released makes it again with
 * a later frame (at most every RETRY_MS) and then waits for that friend's next full picture, while the friend keeps
 * sending. It never stays black for good.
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

    public static void testItKeepsTryingForAsLongAsFramesCome() {
        TileDecode t = new TileDecode();
        t.surface(true);
        t.mayMake(0);
        t.made(false);
        int makes = 0;
        for (long now = 0; now < 10_000; now += 50) {
            if (t.frame(DELTA, now) == TileDecode.MAKE) { makes++; t.made(false); }
        }
        T.eq((int) (10_000 / TileDecode.RETRY_MS) - 1, makes, "tried again every half second, never given up");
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
