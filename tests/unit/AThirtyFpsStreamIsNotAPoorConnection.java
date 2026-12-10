package com.yosemite.arcade;

/**
 * The stats pill judges frames on screen against the frames that came to be shown, not a fixed 60 or 30. Seen
 * 2026-12-10 on the Google TV Streamer, Pikmin 2 (GameCube): on its title and in its films the server sent 30 frames a
 * second (a still picture's copies) and the TV showed all of them, sound on time; the pill said "Connection poor"
 * ("29 of 60 fps on screen", "Stream struggling"). Under even cadence the copies are left out on purpose, so a still
 * picture showed 0 frames: "30 fps · Connection poor".
 */
public final class AThirtyFpsStreamIsNotAPoorConnection {

    public static void testThirtyFramesSentAndShownIsGood() {
        T.eq(0, StatsVerdict.netQuality(StatsVerdict.frameRatio(30, 30), 0), "30 sent, 30 shown: good");
        T.eq(0, StatsVerdict.netQuality(StatsVerdict.frameRatio(29, 30), 0), "29 of 30: good");
    }

    public static void testAStillPictureUnderEvenCadenceIsNotJudged() {
        T.eq(1.0, StatsVerdict.frameRatio(0, 0), "no new frame to show, none shown");
        T.eq(0, StatsVerdict.netQuality(StatsVerdict.frameRatio(0, 3), 0), "a few new frames: too few to judge");
    }

    public static void testFramesThatCameButWereNotShownStillCount() {
        T.eq(2, StatsVerdict.netQuality(StatsVerdict.frameRatio(35, 60), 0), "35 of 60 that came: poor");
        T.eq(1, StatsVerdict.netQuality(StatsVerdict.frameRatio(50, 60), 0), "50 of 60: uneven");
        T.eq(2, StatsVerdict.netQuality(StatsVerdict.frameRatio(20, 30), 0), "20 of 30 new frames: poor");
        T.eq(2, StatsVerdict.netQuality(StatsVerdict.frameRatio(30, 30), 5), "late sound still makes it poor");
    }
}
