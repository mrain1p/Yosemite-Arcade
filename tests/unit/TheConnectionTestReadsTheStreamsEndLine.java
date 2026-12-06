package com.yosemite.arcade;

import java.util.regex.Matcher;

/**
 * The Connection test's "Last stream" reads the event log's "Native stream ended" line. That line grew notes in
 * brackets ("6 lost (6 let go behind)", "31 underruns (586 ms left out ...)") and the reader stopped finding any stream.
 */
public class TheConnectionTestReadsTheStreamsEndLine {
    private static Matcher read(String line) {
        Matcher m = ConnectionTestActivity.History.ENDED.matcher(line);
        T.eq(true, m.find(), "the line is read: " + line.substring(0, 60));
        return m;
    }

    public static void testTodaysEndLineWithTheDecodeGate() {
        Matcher m = read("Native stream ended (Quit without saving, not saved) after 111 s: 3334/3495 frames to the screen "
                + "(3317 reported shown), 0 dropped, 6 lost (6 let go behind), 0 on older frames, 7 keyframes, 3 caught up at a "
                + "keyframe, 273 waited for the decoder (it holds 2), paced 108 s (lowest 12 fps), decode avg 111 ms; sound 176 ms "
                + "avg, 243 ms worst, 81 underruns, 49 sound gaps >25 ms (max 55 ms), 0 quiet gates; keyframe reasons {}");
        T.eq("111", m.group(2), "seconds");
        T.eq("6", m.group(5), "lost frames");
        T.eq("176", m.group(6), "sound delay");
        T.eq("81", m.group(7), "underruns");
        T.eq("49", m.group(8), "sound gaps");
    }

    public static void testAnUnderrunNoteInBrackets() {
        Matcher m = read("Native stream ended (Quit without saving, not saved) after 141 s: 7381/8375 frames to the screen "
                + "(7374 reported shown), 805 dropped, 0 lost (0 let go behind), 15 on older frames, 1 keyframes, never paced, "
                + "decode avg 7 ms; sound 28 ms avg, 237 ms worst, 31 underruns (586 ms left out to keep the delay), 80 sound "
                + "gaps >25 ms (max 633 ms), 4 quiet gates");
        T.eq("0", m.group(5), "lost frames");
        T.eq("31", m.group(7), "underruns");
        T.eq("80", m.group(8), "sound gaps");
        T.eq("633", m.group(9), "longest gap");
    }

    public static void testAnOlderLineStillReads() {
        Matcher m = read("Native stream ended (Save and quit) after 60 s: 3500/3600 frames to the screen, 2 dropped, 4 lost, "
                + "2 keyframes, decode avg 7 ms; sound 30 ms avg, 90 ms worst, 3 underruns, 1 sound gaps >25 ms (max 40 ms)");
        T.eq("4", m.group(5), "lost frames");
        T.eq("3", m.group(7), "underruns");
    }
}
