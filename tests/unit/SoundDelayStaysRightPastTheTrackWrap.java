package com.yosemite.arcade;

/**
 * On Android 7 / Fire OS 6 the sound goes through AudioTrack, whose play position keeps only 32 bits: after about
 * 24.8 h of one stream it wraps while our count of written frames doesn't. Bug #21 (2026-12-06): the stats then said
 * the sound was about 89,000,000 ms behind the picture.
 */
public class SoundDelayStaysRightPastTheTrackWrap {
    private static final long WRAP = 1L << 32;

    public static void testBeforeTheWrap() {
        T.eq(2400L, AudioEngine.behind(100_000L, 97_600L), "plain difference");
        T.eq(0L, AudioEngine.behind(5000L, 5000L), "all heard");
    }

    public static void testAfterTheHeadPositionWraps() {
        T.eq(500L, AudioEngine.behind(WRAP + 1000, 500L), "head position wrapped to 500");
        // getPlaybackHeadPosition() returns a signed int: past 2^31 it reads negative
        int head = (int) (0x80000000L + 500);
        T.yes(head < 0, "the head position really reads negative here");
        T.eq(1000L, AudioEngine.behind(0x80000000L + 1500, head), "negative int head position");
    }

    public static void testAfterTheTimestampWraps() {
        // the timestamp's frame position wraps too, and the time since it was taken is added on top
        T.eq(300L, AudioEngine.behind(2 * WRAP + 10_000, 9_700L), "second wrap");
        T.eq(-20L, AudioEngine.behind(WRAP + 10, 30L), "slightly ahead (extrapolated): negative, the caller clamps to 0");
    }
}
