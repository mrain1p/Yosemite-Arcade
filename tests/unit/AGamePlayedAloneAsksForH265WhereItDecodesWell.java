package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * CodecChoice: H.265 only for a game nobody else sees, on a seat that encodes it on its graphics card, on a device
 * measured to decode it well (its H.264 time first, then one trial game); a game only ever moves from H.265 back to
 * H.264, never the other way. The seat's facts come from server_settings' encoder_backends and stream_info, in the
 * shapes the stream server 2.3.0 sends (settings/mod.rs encoder_backends, stats/mod.rs stream_info_message).
 */
public final class AGamePlayedAloneAsksForH265WhereItDecodesWell {

    public static void testItIsOffForPlayers() {
        T.no(CodecChoice.FOR_PLAYERS, "no game of a player's chooses H.265 (2026-12-14: no payoff a player sees)");
        CodecChoice c = new CodecChoice();
        T.eq(CodecChoice.H264, c.stayOff(), "a game that may not choose asks H.264");
        T.eq(CodecChoice.H264, c.asked(), "and goes on asking it");
        T.eq("H.265 is off for players", c.firstWhy(), "it says why");
        CodecChoice.Device d = new CodecChoice.Device();
        T.eq(null, c.end(d), "and the device learns nothing from it");
    }

    private static final String NVENC_SEAT = "{\"type\":\"server_settings\",\"settings\":{"
            + "\"encoder\":{\"value\":\"h264enc\",\"overridden\":false,\"allowed\":[\"h264enc\",\"h265enc\",\"vp8enc\",\"vp9enc\",\"av1enc\",\"jpeg\"]},"
            + "\"video_bitrate\":{\"value\":16000,\"overridden\":false,\"min\":100,\"max\":1000000},"
            + "\"encoder_backends\":{\"value\":{"
            + "\"h264\":{\"hardware\":\"nvenc\",\"software\":\"x264\",\"fullcolor\":{\"hardware\":true,\"software\":true},"
            + "\"ten_bit\":{\"hardware\":{\"chroma_420\":false,\"chroma_444\":false},\"software\":{\"chroma_420\":true,\"chroma_444\":true}},\"cbr_streams\":true},"
            + "\"h265\":{\"hardware\":\"nvenc\",\"software\":\"x265\",\"fullcolor\":{\"hardware\":true,\"software\":true},"
            + "\"ten_bit\":{\"hardware\":{\"chroma_420\":true,\"chroma_444\":true},\"software\":{\"chroma_420\":true,\"chroma_444\":false}},\"cbr_streams\":true},"
            + "\"av1\":{\"hardware\":\"nvenc\",\"software\":null,\"fullcolor\":{\"hardware\":false,\"software\":null},"
            + "\"ten_bit\":{\"hardware\":{\"chroma_420\":true,\"chroma_444\":false},\"software\":null},\"cbr_streams\":true}}}}}";

    private static JSONObject settings(String json) throws Exception { return new JSONObject(json).getJSONObject("settings"); }

    public static void testTheSeatSaysWhetherItsGraphicsCardEncodesH265() throws Exception {
        T.eq(CodecChoice.HW, CodecChoice.seat(settings(NVENC_SEAT)), "h265enc offered, nvenc for h265");
        T.eq("nvenc", CodecChoice.seatEngine(settings(NVENC_SEAT)), "the engine's name for the event log");
        String cpuOnly = NVENC_SEAT.replace("\"h265\":{\"hardware\":\"nvenc\"", "\"h265\":{\"hardware\":null");
        T.eq(CodecChoice.NO, CodecChoice.seat(settings(cpuOnly)), "x265 only: no hardware encoder");
        String notOffered = NVENC_SEAT.replace("\"h265enc\",", "");
        T.eq(CodecChoice.NO, CodecChoice.seat(settings(notOffered)), "h265enc not among the encoders allowed");
        String early = "{\"settings\":{\"encoder\":{\"value\":\"h264enc\",\"allowed\":[\"h264enc\",\"h265enc\"]}}}";
        T.eq("", CodecChoice.seat(settings(early)), "no encoder_backends before the seat looked at its card: not known");
        T.eq("", CodecChoice.seat(null), "no settings");
    }

    public static void testStreamInfoInSoftwareIsReadFromTheHostsMessage() throws Exception {
        String sw = "{\"type\":\"stream_info\",\"displayId\":\"primary\",\"info\":{\"backend\":\"wayland\",\"capture\":\"readback\","
                + "\"zero_copy\":false,\"encoder\":\"x265\",\"hardware\":false,\"encoder_reason\":\"no engine\",\"codec\":\"h265\","
                + "\"fullcolor\":false,\"bit_depth\":8,\"gpu_present\":true,\"hardware_expected\":true}}";
        T.yes(CodecChoice.hevcInSoftware(new JSONObject(sw).getJSONObject("info")), "x265 on the seat's processor");
        String hw = sw.replace("\"hardware\":false", "\"hardware\":true").replace("x265", "nvenc");
        T.no(CodecChoice.hevcInSoftware(new JSONObject(hw).getJSONObject("info")), "NVENC");
        String avcSw = sw.replace("\"codec\":\"h265\"", "\"codec\":\"h264\"");
        T.no(CodecChoice.hevcInSoftware(new JSONObject(avcSw).getJSONObject("info")), "H.264 in software is none of H.265's business");
        T.no(CodecChoice.hevcInSoftware(new JSONObject("{\"codec\":\"h265\"}")), "no hardware field: not known, nothing moves");
    }

    private static CodecChoice.Device device(String verdict, double avcMs) {
        CodecChoice.Device d = new CodecChoice.Device();
        d.hevcDecoder = "OMX.MTK.VIDEO.DECODER.HEVC";
        d.avcDecoder = "OMX.MTK.VIDEO.DECODER.AVC";
        if (avcMs > 0) { d.avcFor = d.avcDecoder; d.avcMs = avcMs; d.avcGames = 1; }
        if (verdict != null) { d.verdict = verdict; d.verdictFor = d.hevcDecoder; }
        return d;
    }

    public static void testEveryConditionHoldsH264() {
        CodecChoice.Device good = device(CodecChoice.GOOD, 6);
        T.eq(null, CodecChoice.notHevc(true, CodecChoice.HW, good), "alone, an NVENC seat, a good verdict: H.265");
        T.yes(CodecChoice.notHevc(false, CodecChoice.HW, good) != null, "someone else sees the picture");
        T.yes(CodecChoice.notHevc(true, CodecChoice.NO, good) != null, "the seat has no hardware H.265 encoder");
        T.yes(CodecChoice.notHevc(true, "", good) != null, "the seat not heard from yet");
        CodecChoice.Device none = device(CodecChoice.GOOD, 6);
        none.hevcDecoder = null;
        T.yes(CodecChoice.notHevc(true, CodecChoice.HW, none) != null, "no hardware H.265 decoder on this device");
        T.yes(CodecChoice.notHevc(true, CodecChoice.HW, device(CodecChoice.BAD, 6)) != null, "too slow here");
        T.yes(CodecChoice.notHevc(true, CodecChoice.HW, device(null, 0)) != null, "no H.264 time yet: this game measures it");
        T.eq(null, CodecChoice.notHevc(true, CodecChoice.HW, device(null, 6)), "H.264 known, no verdict: the trial");
        CodecChoice.Device updated = device(CodecChoice.BAD, 6);
        updated.hevcDecoder = "c2.mtk.hevc.decoder";
        T.eq(null, CodecChoice.notHevc(true, CodecChoice.HW, updated), "another decoder (a firmware update): tried again");
        T.eq("", updated.verdict(), "the kept verdict was another decoder's");
    }

    public static void testAGameOfItsOwnAsksAtConnectAndDebugsCodecWins() {
        CodecChoice c = new CodecChoice();
        T.eq(CodecChoice.H265, c.connect(0, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false), "alone and good");
        T.no(c.trial(), "a verdict is kept: no trial");
        T.eq(CodecChoice.H265, c.connect(5_000, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false), "a reconnect keeps it");
        T.eq(CodecChoice.H264, c.connect(9_000, false, CodecChoice.HW, device(CodecChoice.GOOD, 6), false), "a reconnect with someone in: H.264");
        T.eq(CodecChoice.H264, c.connect(30_000, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false), "and never back to H.265 in this game");
        T.eq(" (H.264), H.265 -> H.264 at 9 s (someone else sees the picture)", c.endWords(CodecChoice.AVC, 0), "the end line");

        CodecChoice unknownSeat = new CodecChoice();
        T.eq(CodecChoice.H264, unknownSeat.connect(0, true, "", device(CodecChoice.GOOD, 6), false), "the seat not known at the first connect");
        T.eq(CodecChoice.H264, unknownSeat.connect(5_000, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false),
                "known by the reconnect: still H.264 in this game (H.265 only at a game's first connect)");

        CodecChoice forced = new CodecChoice();
        T.eq(CodecChoice.H264, forced.connect(0, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), true), "Debug mode's codec decides itself");
        T.eq(null, forced.end(device(null, 0)), "and the game teaches nothing");
    }

    /** One stats tick a second at 60 frames, each `ms` to decode; returns the move back's reason, if any. */
    private static String run(CodecChoice c, long[] clock, long[] counts, int seconds, int codec, double ms, boolean alone) {
        String why = null;
        for (int i = 0; i < seconds && why == null; i++) {
            clock[0] += 1000;
            counts[0] += 60;                       // frames in
            counts[1] += (long) (60 * ms * 1000);  // decode us
            counts[2] += 60;                       // decoded
            why = c.tick(clock[0], alone, codec, counts[0], counts[1], counts[2], false);
        }
        return why;
    }

    public static void testATrialThatDecodesWellIsGood() {
        CodecChoice c = new CodecChoice();
        long[] clock = {0}, counts = {0, 0, 0};
        T.eq(CodecChoice.H265, c.connect(0, true, CodecChoice.HW, device(null, 6), false), "H.264 known, no verdict: the trial");
        T.yes(c.trial(), "the trial");
        T.eq(null, run(c, clock, counts, 22, CodecChoice.HEVC, 8, true), "8 ms against 6: within half again and 4 ms");
        T.eq(null, c.takeVerdict(), "3 s skipped and 20 s measured are not over yet");
        T.eq(null, run(c, clock, counts, 3, CodecChoice.HEVC, 8, true), "still H.265");
        T.eq(CodecChoice.GOOD, c.takeVerdict(), "good");
        T.yes(Math.abs(c.verdictMs() - 8) < 0.01, "its figure: " + c.verdictMs());
        T.eq(null, c.takeVerdict(), "said once");
    }

    public static void testATrialThatDecodesSlowlyGoesBackAtOnceAndIsBad() {
        CodecChoice c = new CodecChoice();
        long[] clock = {0}, counts = {0, 0, 0};
        c.connect(0, true, CodecChoice.HW, device(null, 6), false);
        String why = run(c, clock, counts, 40, CodecChoice.HEVC, 20, true);
        T.yes(why != null && why.startsWith("H.265 decodes in 20.0 ms here, H.264 in 6.0"), "the Fire TV's 20 ms against 6: " + why);
        T.eq(CodecChoice.BAD, c.takeVerdict(), "bad");
        T.eq(CodecChoice.H264, c.asked(), "H.264 now");
        T.eq(CodecChoice.H264, c.connect(clock[0] + 1000, true, CodecChoice.HW, device(CodecChoice.BAD, 6), false), "a reconnect stays on H.264");
    }

    public static void testATrialCutShortDecidesNothing() {
        CodecChoice c = new CodecChoice();
        long[] clock = {0}, counts = {0, 0, 0};
        c.connect(0, true, CodecChoice.HW, device(null, 6), false);
        T.eq(null, run(c, clock, counts, 10, CodecChoice.HEVC, 20, true), "10 s in: not decided yet");
        T.eq(null, run(c, clock, counts, 2, CodecChoice.HEVC, 20, false), "someone joined: a phone says it is a controller within a moment");
        T.eq("someone else sees the picture", run(c, clock, counts, 1, CodecChoice.HEVC, 20, false), "still there 2 s on: back to H.264");
        T.eq(null, c.takeVerdict(), "no verdict from a trial cut short");
        T.eq(null, run(c, clock, counts, 30, CodecChoice.AVC, 6, true), "H.264 from then on, alone again or not");
        T.eq(null, c.takeVerdict(), "still none");
    }

    public static void testTheBadLineIsHalfAgainAndFourMsAtLeast() {
        T.no(CodecChoice.tooSlow(10, 6), "6 ms: the line is 10");
        T.yes(CodecChoice.tooSlow(10.1, 6), "over it");
        T.no(CodecChoice.tooSlow(12, 8), "8 ms: half again, 12");
        T.yes(CodecChoice.tooSlow(12.5, 8), "over it");
        T.yes(CodecChoice.tooSlow(13, 30), "over 12 ms is too slow even where H.264 is slower still");
    }

    public static void testTheH264TimeComesFromAMinuteOrMoreOfH264() {
        CodecChoice shortGame = new CodecChoice();
        long[] clock = {0}, counts = {0, 0, 0};
        T.eq(CodecChoice.H264, shortGame.connect(0, true, CodecChoice.HW, device(null, 0), false), "no H.264 time: the baseline game");
        run(shortGame, clock, counts, 30, CodecChoice.AVC, 6, true);
        CodecChoice.Device d = device(null, 0);
        T.eq(null, shortGame.end(d), "30 s teaches nothing");

        CodecChoice c = new CodecChoice();
        clock[0] = 0; counts[0] = counts[1] = counts[2] = 0;
        c.connect(0, false, CodecChoice.HW, device(null, 0), false);
        run(c, clock, counts, 70, CodecChoice.AVC, 6, false);
        T.yes(c.end(d) != null, "a game with others teaches H.264's time too");
        T.eq(1, d.avcGames, "one game");
        T.yes(Math.abs(d.avcMs - 6) < 0.01, "6 ms: " + d.avcMs);
        T.eq(d.avcDecoder, d.avcFor, "kept for this decoder");
        T.eq(null, CodecChoice.notHevc(true, CodecChoice.HW, d), "so the next game alone is the trial");
    }

    public static void testAGoodVerdictIsCheckedAgainAtAGamesEnd() {
        CodecChoice c = new CodecChoice();
        long[] clock = {0}, counts = {0, 0, 0};
        c.connect(0, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false);
        T.eq(null, run(c, clock, counts, 60, CodecChoice.HEVC, 14, true), "no trial: a slow game plays on");
        CodecChoice.Device d = device(CodecChoice.GOOD, 6);
        String said = c.end(d);
        T.yes(said != null && said.contains("too slow"), "14 ms against 6 at the end: " + said);
        T.eq(CodecChoice.BAD, d.verdict, "bad from now on");

        CodecChoice fine = new CodecChoice();
        clock[0] = 0; counts[0] = counts[1] = counts[2] = 0;
        fine.connect(0, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false);
        run(fine, clock, counts, 60, CodecChoice.HEVC, 8, true);
        CodecChoice.Device kept = device(CodecChoice.GOOD, 6);
        T.eq(null, fine.end(kept), "8 ms: nothing to say");
        T.eq(CodecChoice.GOOD, kept.verdict, "still good");
    }

    /** Frames come and none decodes; returns the move back's reason. */
    private static String frozen(CodecChoice c, boolean outOfTries) {
        String why = null;
        long frames = 0;
        for (int s = 1; s <= 10 && why == null; s++) why = c.tick(s * 1000L, true, 0, frames += 60, 0, 0, outOfTries);
        return why;
    }

    public static void testFramesThatNeverDecodeGoBackToH264() {
        CodecChoice trial = new CodecChoice();
        trial.connect(0, true, CodecChoice.HW, device(null, 6), false);
        T.eq("no H.265 frame decoded in 5 s", frozen(trial, true), "the decoder never opened: a frozen picture otherwise");
        T.eq(CodecChoice.BAD, trial.takeVerdict(), "in the trial, with no way left to open it: not on this device again");

        CodecChoice ways = new CodecChoice();
        ways.connect(0, true, CodecChoice.HW, device(null, 6), false);
        T.eq("no H.265 frame decoded in 5 s", frozen(ways, false), "ways left to open it: H.264 for this game");
        T.eq(null, ways.takeVerdict(), "but no verdict (the next game opens it the next way)");

        CodecChoice good = new CodecChoice();
        good.connect(0, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false);
        T.eq("no H.265 frame decoded in 5 s", frozen(good, true), "a good device's decoder stuck once");
        T.eq(null, good.takeVerdict(), "outside the trial a stall decides nothing");
    }

    public static void testTheSecondTheFormatChangesInCountsToNeither() {
        CodecChoice c = new CodecChoice();
        long[] clock = {0}, counts = {0, 0, 0};
        c.connect(0, false, CodecChoice.HW, device(null, 0), false);
        run(c, clock, counts, 10, CodecChoice.HEVC, 20, false);
        run(c, clock, counts, 1, CodecChoice.AVC, 20, false); // (the second the decoder moved: H.265 frames in it)
        run(c, clock, counts, 70, CodecChoice.AVC, 6, false);
        CodecChoice.Device d = device(null, 0);
        c.end(d);
        T.yes(Math.abs(d.avcMs - 6) < 0.01, "H.264's time is H.264's alone: " + d.avcMs);
    }

    public static void testTheSeatInSoftwareMovesTheGameBack() {
        CodecChoice c = new CodecChoice();
        c.connect(0, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false);
        T.eq("the seat encodes H.265 in software", c.software(4_000), "at once");
        T.eq(CodecChoice.H264, c.asked(), "H.264");
        T.eq(null, c.software(5_000), "nothing left to move");
        CodecChoice avc = new CodecChoice();
        avc.connect(0, false, CodecChoice.HW, device(CodecChoice.GOOD, 6), false);
        T.eq(null, avc.software(1_000), "a game on H.264 has nothing to move");
    }

    public static void testTheSeatsOwnHardwareNoMovesTheGameBack() {
        CodecChoice c = new CodecChoice();
        c.connect(0, true, CodecChoice.HW, device(CodecChoice.GOOD, 6), false);
        T.eq("the seat has no hardware H.265 encoder", c.noHardware(1_000), "a kept hw was another seat's");
        T.eq(CodecChoice.H264, c.asked(), "H.264");
    }

    public static void testASeatSeenInSoftwareStaysSoADay() {
        String sw = CodecChoice.softwareSeen(1_000);
        T.eq(sw, CodecChoice.keep(sw, CodecChoice.HW, 60_000), "the next connect's server_settings still names nvenc");
        T.yes(CodecChoice.notHevc(true, CodecChoice.keep(sw, CodecChoice.HW, 60_000), device(CodecChoice.GOOD, 6)) != null, "so H.264");
        T.eq(CodecChoice.HW, CodecChoice.keep(sw, CodecChoice.HW, 1_000 + CodecChoice.SW_KEEP_MS), "a day on: tried again");
        T.eq(CodecChoice.NO, CodecChoice.keep(sw, CodecChoice.NO, 60_000), "a seat that says none: none");
        T.eq(sw, CodecChoice.keep(sw, "", 60_000), "nothing said keeps it");
        T.eq(CodecChoice.HW, CodecChoice.keep(CodecChoice.NO, CodecChoice.HW, 60_000), "a seat that now has a card");
        T.eq(CodecChoice.HW, CodecChoice.keep("", CodecChoice.HW, 0), "first heard");
    }

    public static void testTheSeatsFactIsKeptPerServer() {
        T.yes(Prefs.serverKey("seatHevc.abc", "abc"), "goes with its server");
        T.no(Prefs.serverKey("seatHevc.abcd", "abc"), "not another's");
    }
}
