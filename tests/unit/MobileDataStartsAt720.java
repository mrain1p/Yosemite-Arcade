package com.yosemite.arcade;

/**
 * StreamPicture: a phone or tablet starting its own game on mobile data (any metered network) streams at 720p unless
 * "On mobile data" says 1080p. A TV and every guest follow Stream picture alone, as before. The size is fixed for
 * the game at its first connect, because r, resizes the seat's display for everyone in it.
 */
public final class MobileDataStartsAt720 {

    public static void testATvFollowsStreamPictureOnly() {
        T.no(StreamPicture.small(true, false, false, true, 720, null), "a TV is never on mobile data: its setting counts");
        T.yes(StreamPicture.small(true, false, true, false, 1080, null), "Stream picture 720p");
        T.no(StreamPicture.small(true, false, false, false, 720, Boolean.TRUE), "a TV reads its setting on every connect");
    }

    public static void testAPhoneOnMobileDataStartsAt720() {
        T.yes(StreamPicture.small(false, false, false, true, 720, null), "metered, default: 720p");
        T.no(StreamPicture.small(false, false, false, true, 1080, null), "metered, On mobile data 1080p");
        T.no(StreamPicture.small(false, false, false, false, 720, null), "on Wi-Fi the mobile setting doesn't count");
        T.yes(StreamPicture.small(false, false, true, true, 1080, null), "Stream picture 720p wins over everything");
    }

    public static void testAGuestKeepsWhatItAlwaysSent() {
        T.no(StreamPicture.small(false, true, false, true, 720, null), "a guest on mobile data: the host picks the size");
        T.yes(StreamPicture.small(false, true, true, false, 1080, null), "a guest's own Stream picture as before");
    }

    public static void testTheFirstConnectDecidesForTheWholeGame() {
        T.yes(StreamPicture.small(false, false, false, false, 720, Boolean.TRUE), "left the house at 720p: stays 720p on Wi-Fi");
        T.no(StreamPicture.small(false, false, false, true, 720, Boolean.FALSE), "started on Wi-Fi at 1080p: stays 1080p on mobile data");
    }
}
