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

    /** The keyframes grew a note in brackets: how many were asked from here and how many asks were held back. */
    public static void testTheKeyframesNote() {
        Matcher m = read("Native stream ended (Quit without saving, not saved) after 186 s: 10812/11160 frames to the screen "
                + "(10790 reported shown), 0 dropped, 41 lost (41 let go behind), 0 on older frames, 7 keyframes (2 asked here, "
                + "5 held back), 1 caught up at a keyframe, 12 waited for the decoder (it holds 2), never paced, decode avg 9 ms; "
                + "sound 60 ms avg, 140 ms worst, 2 underruns, 3 sound gaps >25 ms (max 70 ms), 0 quiet gates; keyframe reasons "
                + "{frame let go (guest)=4, still no keyframe=3}");
        T.eq("186", m.group(2), "seconds");
        T.eq("10812", m.group(3), "frames to the screen");
        T.eq("41", m.group(5), "lost frames");
        T.eq("60", m.group(6), "sound delay");
        T.eq("2", m.group(7), "underruns");
        T.eq("3", m.group(8), "sound gaps");
        T.eq("70", m.group(9), "longest gap");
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

    /** Seen on the TV (2026-12-07): Last stream read "Battle City in container http://... at 2026-12-07T21:58:47...". */
    public static void testTheLastStreamNamesTheGameAndNothingElse() {
        Matcher m = ConnectionTestActivity.History.CLAIMED.matcher("Native stream: claimed nes (Nintendo Entertainment System) for "
                + "Battle City in container http://seat:3000 at 2026-12-07T21:58:47.202761+00:00 on disc 2, after 4 s waiting for "
                + "the console to free up");
        T.eq(true, m.find(), "the claimed line is read");
        T.eq("Battle City", m.group(1), "the game's name without the seat's address and the time");
        m = ConnectionTestActivity.History.JOINED.matcher("Native stream: joined (Mario Kart 8 Deluxe)");
        T.eq(true, m.find(), "the joined line is read");
        T.eq("Mario Kart 8 Deluxe", m.group(1), "a joined game's name without its brackets");
    }

    public static void testAnOlderLineStillReads() {
        Matcher m = read("Native stream ended (Save and quit) after 60 s: 3500/3600 frames to the screen, 2 dropped, 4 lost, "
                + "2 keyframes, decode avg 7 ms; sound 30 ms avg, 90 ms worst, 3 underruns, 1 sound gaps >25 ms (max 40 ms)");
        T.eq("4", m.group(5), "lost frames");
        T.eq("3", m.group(7), "underruns");
    }

    /**
     * The log cut every line at 400 characters: the end line lost its sound figures there and nothing was read. Then at
     * 1200: a phone game with the 30 fps, touch and network notes ran past it and lost "network ...", its last field.
     * Built here as StreamStats.summary writes it, every note in, each at its longest.
     */
    public static void testTheLongestEndLineIsKeptWhole() {
        String line = "Native stream ended (Quit without saving, a guest: nothing of theirs to save, was ended by server) after "
                + "12391 s: 723322/723387 frames to the screen (722491 reported shown), 1163 dropped, game 30 fps (361200 copies "
                + "left out, streamed at 30 for 11700 s, 12 checks, 2 back to 60, 1850 caught twice, the server kept 60), "
                + "120 lost (112 let go behind), 1340 on older frames, 21 keyframes (19 asked here, 240 held back), 13 caught up "
                + "at a keyframe, 2273 waited for the decoder (it holds 4), "
                + "paced 1108 s (lowest 12 fps), server bitrate last 16000 kbps (lowest 5658, opened at 16000), picture 15890 kbps avg, connection poor 12x, "
                + "network delay over 6195 pings: 48 ms median / 138 ms for the slowest tenth, worst 14000 ms (12 unanswered), decode avg "
                + "11 ms; sound 192 ms avg, 1202 ms worst, 131 underruns (1586 ms left out to keep the delay), 149 sound gaps "
                + ">25 ms (max 1255 ms), 14 quiet gates, sound queue 41 ms avg over 11200 s of sound (target 60 ms); keyframe reasons {surface ready=3, "
                + "frames lost for 1 s=6, decoder behind=9, no keyframe yet=2, frame let go (guest)=40, still no keyframe=12, "
                + "built on an older frame (software decoder)=8, decoder output stopped=1}; AAudio exclusive, low latency, burst 192; decoder "
                + "c2.mtk.avc.decoder.lowlatency; lowest delay: 12000 frames held a refresh (two came for one), 340 let go (12 to "
                + "end a line), 11800 of the held reported shown; touch delay over 500 presses: Android to the pad 4 ms median, "
                + "pad to the game's message 12 ms median / 38 ms for the slowest tenth; away 1300 s (not in the counts); "
                + "network mobile data (changed 12x)";
        String stored = "13:30:04  EVENT  " + line;
        T.yes(stored.length() < DebugLog.LINE_MAX, "a line with every note in it fits: " + stored.length());
        Matcher m = read(line);
        T.eq("192", m.group(6), "sound delay");
        T.eq("1255", m.group(9), "longest gap");
    }
}
