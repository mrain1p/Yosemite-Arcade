package com.yosemite.arcade;

/**
 * On Android 7 / Fire OS 6 the sound goes through AudioTrack. 0.27.51 on the Fire TV (2026-12-09): the stats said
 * "1 ms behind the picture" next to "output 149 ms". The queue had run dry, the track's play position stood still,
 * and the timestamp carried forward to now ran past everything written. A frame written now is heard no sooner than
 * what is still in the track plus the mixer and HAL behind it.
 */
public class TheSoundDelayNeverReadsBelowTheOutputsOwn {
    private static final long MS = 48; // frames per ms at 48 kHz

    public static void testARunDryTrackStillCountsTheOutputBehindIt() {
        // Fire TV: output 149 ms, track buffer 32 ms, so 117 ms after the track
        long after = 117 * MS, written = 480_000;
        long heard = written + 20 * MS; // the timestamp carried forward 20 ms past the last frame written
        T.eq(-20 * MS, AudioEngine.behind(written, heard), "the old reading: past what was written (shown as 0)");
        T.eq(117 * MS, AudioEngine.trackBehind(written, heard, written, after), "all of the track played: the output's own part");
    }

    public static void testAGoodTimestampIsKept() {
        long after = 117 * MS, written = 480_000;
        // the HDMI path adds more than the system's figure: the timestamp says so and is believed
        T.eq(180 * MS, AudioEngine.trackBehind(written, written - 180 * MS, written - 10 * MS, after), "timestamp above the floor");
    }

    public static void testWithoutATimestampTheOutputIsAddedToTheTrack() {
        long after = 117 * MS, written = 480_000;
        T.eq(127 * MS, AudioEngine.trackBehind(written, null, written - 10 * MS, after), "10 ms in the track + 117 after it");
        T.eq(10 * MS, AudioEngine.trackBehind(written, null, written - 10 * MS, 0), "the output's part unknown: the track alone");
    }

    public static void testTheWrapStillHolds() {
        long wrap = 1L << 32, written = wrap + 1000;
        int head = 500; // the 32-bit head position wrapped
        T.eq(500 + 117 * MS, AudioEngine.trackBehind(written, null, head, 117 * MS), "past the wrap");
    }

    public static void testTheFigureInMs() {
        // the Fire TV's case end to end: 1 ms queued, track run dry, 117 ms after it
        long inTrack = AudioEngine.trackBehind(480_000, 480_000 + 20 * MS, 480_000, 117 * MS);
        T.eq(118, AudioEngine.heardMs(1 * MS, inTrack * 1_000_000L / 48_000), "1 ms queue + 117 ms output");
    }
}
