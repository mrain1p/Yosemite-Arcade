package com.yosemite.arcade;

import android.content.pm.ActivityInfo;

/**
 * The trailer (TrailerPlayer): YouTube's player is never covered. In the hand, and on a TV in full screen, the 16:9
 * video is as large as the room left beside the controls' columns and outside the display's cut-out (fullBox); the
 * TV's card is TV_CARD of the screen with the video 16:9 across it. A YouTube error is said in plain words, only a
 * real video id goes into the player's page, and in the hand the page is held sideways while it plays.
 */
public class ATrailersControlsNeverCoverThePlayer {

    private static boolean overlaps(int ax, int aw, int bx, int bw) { return ax < bx + bw && bx < ax + aw; }

    public static void testOnA20By9PhoneTheVideoKeepsFullHeightAndTheColumnsSitBesideIt() {
        int w = 1920, h = 864, col = 140; // a 2400 x 1080 phone sideways, in the layer's px
        int[] b = TrailerPlayer.fullBox(w, h, col, 0, 0, 0);
        T.eq(864, b[3], "full height");
        T.eq(1536, b[2], "16:9 of it");
        T.eq((w - 1536) / 2, b[0], "centred");
        T.no(overlaps(b[4], col, b[0], b[2]), "the left column is beside the video");
        T.no(overlaps(b[5], col, b[0], b[2]), "the right column is beside the video");
        T.yes(b[5] + col <= w && b[4] >= 0, "both on the screen");
    }

    public static void testOnANarrowerScreenTheVideoGivesWayToTheColumns() {
        int w = 1920, h = 1080, col = 140; // 16:9: no black room of its own
        int[] b = TrailerPlayer.fullBox(w, h, col, 0, 0, 0);
        T.eq(w - 2 * col, b[2], "as wide as the room between the columns");
        T.eq(Math.round(b[2] * 9 / 16f), b[3], "still 16:9");
        T.no(overlaps(b[4], col, b[0], b[2]) || overlaps(b[5], col, b[0], b[2]), "no column over the video");
    }

    public static void testNothingGoesInTheCutOut() {
        int w = 1920, h = 864, col = 140, cut = 80;
        int[] b = TrailerPlayer.fullBox(w, h, col, 0, cut, 0);
        T.yes(b[4] >= cut, "the left column starts after the cut-out");
        T.yes(b[0] >= cut + col, "the video too");
        T.eq(w - b[0] - b[2], b[0], "the video stays centred");
    }

    public static void testANoteTakesRoomUnderTheVideoNotOverIt() {
        int w = 1920, h = 864, col = 140, note = 120;
        int[] b = TrailerPlayer.fullBox(w, h, col, note, 0, 0);
        T.yes(b[1] + b[3] <= h - note, "the video ends above the note");
    }

    public static void testATvInFullScreenFillsTheScreen() {
        int[] b = TrailerPlayer.fullBox(1920, 1080, 0, 0, 0, 0);
        T.eq(0, b[0], "from the left edge");
        T.eq(0, b[1], "from the top");
        T.eq(1920, b[2], "the whole width");
        T.eq(1080, b[3], "the whole height");
    }

    public static void testTheTvsCardIsOneShareOfTheScreen() {
        T.eq(Math.round(1920 * TrailerPlayer.TV_CARD), TrailerPlayer.cardWidth(), "TV_CARD of 1920");
        T.yes(TrailerPlayer.TV_CARD >= .6f && TrailerPlayer.TV_CARD <= .8f, "a large card, the page still around it");
        int w = TrailerPlayer.videoWidth();
        T.eq(TrailerPlayer.cardWidth() - 2 * TrailerPlayer.VIDEO_IN, w, "the video across the card, VIDEO_IN in from each side");
        T.eq(Math.round(w * 9 / 16f), TrailerPlayer.videoHeight(w), "16:9");
        T.yes(TrailerPlayer.VIDEO_IN + TrailerPlayer.videoHeight(w) + 260 <= 1080, "the line and the controls fit under it on the screen");
    }

    public static void testTheVideosSquareCornersStayInsideTheCardsRoundOnes() {
        // the WebView is never clipped (old WebViews draw the video black inside a round clip): its corner point
        // (VIDEO_IN, VIDEO_IN) must lie inside the card's corner circle of radius CARD_R
        double r = TrailerPlayer.CARD_R, d = TrailerPlayer.VIDEO_IN;
        T.yes(d >= r || Math.hypot(r - d, r - d) <= r, "the corner is on the card, not outside its round edge");
    }

    public static void testYouTubesRefusalsAreSaidPlainly() {
        String owner = TrailerPlayer.errorWords(150, "this TV");
        T.eq(owner, TrailerPlayer.errorWords(101, "this TV"), "101 and 150 are the same refusal");
        T.yes(owner.contains("only allowed on YouTube"), "says why: " + owner);
        T.yes(owner.contains("gone"), "a video taken down gives 150 too, so it says that may be why: " + owner);
        T.yes(TrailerPlayer.errorWords(5, "this phone").contains("this phone"), "names the device");
        for (int c : new int[]{2, 5, 100, 101, 150, 153, 999})
            T.no(TrailerPlayer.errorWords(c, "this TV").toLowerCase().matches(".*\\b(open|watch it)\\b.*"), "never sends them out to YouTube: " + c);
        for (int c : new int[]{2, 5, 100, 101, 150, 153, 999})
            T.no(TrailerPlayer.errorWords(c, "this TV").matches(".*\\b(error|embed|iframe|API)\\b.*"), "no jargon for " + c);
    }

    public static void testOnlyARealVideoIdGoesIntoThePage() {
        T.eq("c2LTcQwmOV4", TrailerPlayer.videoId("c2LTcQwmOV4"), "an id");
        T.eq("6Ms0VUS_pz4", TrailerPlayer.videoId(" 6Ms0VUS_pz4 "), "trimmed, _ and - kept");
        T.eq(null, TrailerPlayer.videoId("abc';alert(1)//"), "no quotes or code");
        T.eq(null, TrailerPlayer.videoId("https://youtu.be/abc"), "not an address");
        T.eq(null, TrailerPlayer.videoId(""), "empty");
        T.eq(null, TrailerPlayer.videoId(null), "none");
    }

    public static void testTheFirstPictureIsYouTubesOwnForThatVideo() {
        T.eq("https://i.ytimg.com/vi/c2LTcQwmOV4/hqdefault.jpg", TrailerPlayer.thumbUrl("c2LTcQwmOV4", true), "the large one first");
        T.eq("https://i.ytimg.com/vi/c2LTcQwmOV4/mqdefault.jpg", TrailerPlayer.thumbUrl("c2LTcQwmOV4", false), "then the smaller");
    }

    public static void testTimesReadAsAPlayerShowsThem() {
        T.eq("0:00", TrailerPlayer.clock(0), "start");
        T.eq("0:07", TrailerPlayer.clock(7.9), "seconds, down");
        T.eq("2:31", TrailerPlayer.clock(151), "minutes");
        T.eq("1:02:05", TrailerPlayer.clock(3725), "hours");
        T.eq("0:00", TrailerPlayer.clock(Double.NaN), "not known yet");
    }

    public static void testInTheHandThePageIsHeldSidewaysWhileItPlays() {
        T.eq(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Device.orientationFor(false, true, false, true), "a phone: sideways");
        T.eq(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Device.orientationFor(false, true, true, true), "an open Fold too");
        T.eq(ActivityInfo.SCREEN_ORIENTATION_FULL_USER, Device.orientationFor(false, true, false, false), "then free again");
        T.eq(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Device.orientationFor(true, false, false, true), "a TV as always");
    }
}
