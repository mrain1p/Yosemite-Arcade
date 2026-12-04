package com.yosemite.arcade;

/**
 * StreamScreens.isoTime: RomM's times ("2026-12-03T00:04:51.123456+00:00") are UTC whatever the TV's time zone.
 * The app pairs a save state with the in-game save filed at the same quit by these times (within -5 s..+60 s,
 * SaveArchives.pairedWith), so a zone slip of an hour would pair nothing.
 * WAITING (not compiled, see ../README.md): StreamScreens can't be loaded on the PC (its colours pull in Look,
 * whose static PathInterpolator is Android code). Move isoTime to a plain class, then move this file up one folder.
 */
public final class ServerTimesAreReadAsUtc {

    private static final long T_000451 = java.time.Instant.parse("2026-12-03T00:04:51Z").toEpochMilli();

    public static void testEveryShapeRommSendsIsTheSameMoment() {
        T.eq(T_000451, StreamScreens.isoTime("2026-12-03T00:04:51"), "bare");
        T.eq(T_000451, StreamScreens.isoTime("2026-12-03T00:04:51Z"), "with Z");
        T.eq(T_000451, StreamScreens.isoTime("2026-12-03T00:04:51.123456"), "with microseconds");
        T.eq(T_000451, StreamScreens.isoTime("2026-12-03T00:04:51.123456+00:00"), "with an offset");
    }

    public static void testTheTvsTimeZoneDoesNotMatter() {
        java.util.TimeZone was = java.util.TimeZone.getDefault();
        try {
            for (String zone : new String[]{"America/New_York", "Asia/Tokyo", "UTC"}) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zone));
                T.eq(T_000451, StreamScreens.isoTime("2026-12-03T00:04:51"), "read on a TV in " + zone);
            }
        } finally { java.util.TimeZone.setDefault(was); }
    }

    public static void testAStateAndTheSaveFiledAtItsQuitAreSecondsApart() {
        long state = StreamScreens.isoTime("2026-12-03T00:04:51.100000"), save = StreamScreens.isoTime("2026-12-03T00:04:54.900000");
        T.eq(3000L, save - state, "whole seconds: fractions are dropped on both");
    }

    public static void testWhatIsNotATimeIsZero() {
        T.eq(0L, StreamScreens.isoTime(null), "null");
        T.eq(0L, StreamScreens.isoTime(""), "empty");
        T.eq(0L, StreamScreens.isoTime("2026-12-03"), "a date only");
        T.eq(0L, StreamScreens.isoTime("yesterday at seven pm"), "words");
    }
}
