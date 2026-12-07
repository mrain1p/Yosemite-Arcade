package com.yosemite.arcade;

/**
 * StreamPicture.kbps: Settings > Streaming & picture > Picture quality. Three steps on the rate asked of the seat.
 * The seat has one encoder per game and takes the rate from the player who started it (a guest's SETTINGS are
 * ignored there), so the choice is the host's and changes the picture for everyone in the game.
 */
public final class PictureQualityIsTheHostsChoice {

    public static void testStandardIsWhatWasAlwaysAsked() {
        T.eq(16000, StreamPicture.kbps(false, StreamPicture.STANDARD, false, false), "1080p");
        T.eq(8000, StreamPicture.kbps(true, StreamPicture.STANDARD, false, false), "720p");
    }

    public static void testLighterAndSharperMoveBothSizes() {
        T.eq(10000, StreamPicture.kbps(false, StreamPicture.LIGHTER, false, false), "1080p lighter");
        T.eq(24000, StreamPicture.kbps(false, StreamPicture.SHARPER, false, false), "1080p sharper");
        T.eq(5000, StreamPicture.kbps(true, StreamPicture.LIGHTER, false, false), "720p lighter");
        T.eq(12000, StreamPicture.kbps(true, StreamPicture.SHARPER, false, false), "720p sharper");
    }

    public static void testAGuestSendsWhatItAlwaysSent() {
        T.eq(16000, StreamPicture.kbps(false, StreamPicture.SHARPER, true, false), "the host's choice counts, not a guest's");
        T.eq(8000, StreamPicture.kbps(true, StreamPicture.LIGHTER, true, false), "720p guest");
    }

    public static void testMobileDataKeepsTheRateItsSettingNames() {
        T.eq(8000, StreamPicture.kbps(true, StreamPicture.SHARPER, false, true), "about 3.6 GB an hour stays true");
        T.eq(16000, StreamPicture.kbps(false, StreamPicture.LIGHTER, false, true), "about 7 GB an hour stays true");
    }

    public static void testAnUnknownStepIsStandard() {
        T.eq(16000, StreamPicture.kbps(false, 7, false, false), "a value no version wrote");
    }
}
