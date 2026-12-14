package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * Debug mode's press-to-picture probe (DelayProbe, PressToPicture): F12 presses a button N times and times each press to
 * the first copy of the picture that differs. Its figures are read as a median (of sorted figures: TouchDelay.median
 * does not sort), mean, min and max, down and up apart, timeouts counted; a still picture's grain never counts as a
 * change, a cursor moving in one corner does; the start command's plan falls back to its defaults part by part; the
 * seat's own stream_stats are read. And the SETTINGS a trial sends (StreamPicture.trialKeys): Turbo always said, off
 * unless the trial turns it on, the trial's keys last.
 */
public final class APressToPictureProbeReadsMedianMeanMinMax {

    public static void testTheFiguresAreOfTheSortedPresses() {
        PressToPicture.Tally t = new PressToPicture.Tally();
        t.timed("down", 90, 80, 2, 40);
        t.timed("up", 50, 44, 1, -1);
        t.timedOut("down", 3);
        t.timed("up", 70, 60, 1, 30);
        t.timed("down", 110, 100, -1, 50);
        T.eq(5, t.presses(), "every scored press, timed out too");
        T.eq(1, t.timeouts(), "one timed out");
        t.tooSoon();
        T.eq(5, t.presses(), "a press whose picture moved by itself is left out");
        T.yes(t.figures(new String[]{"down", "up"}).contains("1 timed out, 1 left out (the picture moved by itself)"), "and counted");
        T.eq(80, t.median(), "the median of 50 70 90 110 (sorted, not in the order pressed)");
        T.eq(80, t.mean(), "the mean of the four that changed");
        T.eq(50, t.min(), "min");
        T.eq(110, t.max(), "max");
        String f = t.figures(new String[]{"down", "up"});
        T.yes(f.startsWith("median 80 ms, mean 80, min 50, max 110, down median 100, up median 60"), f);
        T.yes(f.contains("to the socket 2 ms median"), "the socket's of the presses that left: " + f);
        T.yes(f.contains("first new frame in 40 ms median"), f);
        T.yes(f.contains("1 timed out"), f);
        String each = t.each(0, 5);
        T.yes(each.startsWith("1 down 90 [80] s2 f40, 2 up 50 [44] s1, 3 down out s3"), each);
        T.eq("4 up 70 [60] s1 f30", t.each(3, 4), "a later line starts where the last ended");
    }

    public static void testNoPressThatChangedThePictureSaysSo() {
        PressToPicture.Tally t = new PressToPicture.Tally();
        t.timedOut("start", -1);
        String f = t.figures(new String[]{"start"});
        T.yes(f.startsWith("no press changed the picture"), f);
        T.yes(f.contains("to the socket not seen"), f);
        T.eq(-1, t.min(), "no min");
    }

    public static void testAStillPicturesGrainIsNoChangeButACursorIs() {
        int rw = 64, rh = 48;
        int[] base = new int[rw * rh], lo = new int[rw * rh], hi = new int[rw * rh];
        java.util.Arrays.fill(base, 100);
        PressToPicture.learn(base, lo, hi, true);
        int[] grain = new int[rw * rh];
        for (int i = 0; i < grain.length; i++) grain[i] = 100 + (i % 7) - 3; // +-3 everywhere
        T.no(PressToPicture.differs(grain, lo, hi), "an encoder's grain is the same picture");
        int[] cursor = new int[rw * rh];
        java.util.Arrays.fill(cursor, 100);
        for (int y = 0; y < 6; y++) for (int x = 0; x < 6; x++) cursor[y * rw + x] = 200; // one corner lit
        T.yes(PressToPicture.differs(cursor, lo, hi), "a cursor in one corner is a change");
        int[] speck = new int[rw * rh];
        java.util.Arrays.fill(speck, 100);
        speck[5] = 255; speck[6] = 255;
        T.no(PressToPicture.differs(speck, lo, hi), "two pixels are not a change");
        int[] whole = new int[rw * rh];
        java.util.Arrays.fill(whole, 130);
        T.yes(PressToPicture.differs(whole, lo, hi), "the whole picture brighter is a change");
        // a cursor that spins in its place while the picture is learnt: its swing is the picture, a new place is not
        int[] spin = new int[rw * rh];
        java.util.Arrays.fill(spin, 100);
        for (int y = 20; y < 26; y++) for (int x = 20; x < 26; x++) spin[y * rw + x] = 220;
        PressToPicture.learn(spin, lo, hi, false);
        int[] half = new int[rw * rh];
        java.util.Arrays.fill(half, 100);
        for (int y = 20; y < 26; y++) for (int x = 20; x < 26; x++) half[y * rw + x] = 160;
        T.no(PressToPicture.differs(half, lo, hi), "the cursor at another angle in the same place is the same picture");
        int[] moved = new int[rw * rh];
        java.util.Arrays.fill(moved, 100);
        for (int y = 40; y < 46; y++) for (int x = 20; x < 26; x++) moved[y * rw + x] = 220;
        T.yes(PressToPicture.differs(moved, lo, hi), "the cursor in a new place is a change");
    }

    public static void testTheRegionIsReadOutOfTheGamesOwnPart() {
        // a 4:3 game in a 16:9 picture, copied 128x72: its part is x 0.125..0.875
        int[] r = PressToPicture.rect(128, 72, new float[]{0.125f, 0f, 0.875f, 1f}, new float[]{0f, 0f, 1f, 1f});
        T.eq("[16, 0, 112, 72]", java.util.Arrays.toString(r), "the whole game picture");
        int[] half = PressToPicture.rect(128, 72, new float[]{0.125f, 0f, 0.875f, 1f}, new float[]{0.5f, 0.5f, 1f, 1f});
        T.eq("[64, 36, 112, 72]", java.util.Arrays.toString(half), "its lower right quarter");
        int[] argb = new int[128 * 72];
        argb[36 * 128 + 64] = 0xFFFFFFFF;
        int[] l = PressToPicture.luma(argb, 128, half, null);
        T.eq(48 * 36, l.length, "one luma a pixel of the region");
        T.eq(255, l[0], "white is 255");
        T.eq(0, l[1], "black is 0");
    }

    public static void testThePlanFallsBackPartByPart() {
        PressToPicture.Plan d = PressToPicture.Plan.parse(null);
        T.eq(20, d.n, "20 presses by default");
        T.eq("down/up, the whole game picture", d.words(), "down and up, the whole picture");
        T.eq(13, d.buttons[0], "down is the D-pad's 13");
        T.eq(12, d.buttons[1], "up is 12");
        T.eq(null, d.unread, "nothing left unread");
        PressToPicture.Plan p = PressToPicture.Plan.parse("n=8, keys=a/b, region=0.1:0.2:0.5:0.6");
        T.eq(8, p.n, "n");
        T.eq(0, p.buttons[0], "A");
        T.eq(1, p.buttons[1], "B");
        T.eq("a/b, region 0.10:0.20:0.50:0.60 of the game picture", p.words(), "the region");
        PressToPicture.Plan s = PressToPicture.Plan.parse("keys=start,n=500,region=0.5:0:0.4:1");
        T.eq(9, s.buttons[0], "Start");
        T.eq(20, s.n, "500 is too many: the default");
        T.eq("n=500, region=0.5:0:0.4:1", s.unread, "what was left at its default is said");
        T.eq("start, the whole game picture", s.words(), "a backwards region is the whole picture");
    }

    public static void testTheSeatsOwnFiguresAreRead() {
        PressToPicture.Seat s = new PressToPicture.Seat();
        T.eq("seat: no figures (it sent none)", s.words(), "nothing came");
        s.add("{\"type\":\"stream_stats\",\"displayId\":\"primary\",\"stats\":{\"encoded_fps\":60.0}}"); // (a first window: no encode)
        s.add("{\"type\":\"stream_stats\",\"displayId\":\"primary\",\"stats\":{\"encode_ms\":2.0,\"pipeline_ms\":4.0,"
                + "\"send_ms\":5.0,\"send_min_ms\":3.5,\"send_max_ms\":9.0}}");
        s.add("{\"type\": \"stream_stats\", \"stats\": {\"encode_ms\": 3.0, \"pipeline_ms\": 6.0, \"send_ms\": 7.0,"
                + " \"send_min_ms\": 4.0, \"send_max_ms\": 12.5}}");
        s.add("{\"type\":\"stream_info\",\"info\":{\"encode_ms\":99}}"); // (not the figures)
        s.add("not json");
        T.eq("seat: encode 2.5 ms, capture to encoded 5.0 ms, capture to sent 6.0 ms (3.5 to 12.5)", s.words(), "medians, least and most");
    }

    public static void testATrialsKeysComeLastAndTurboIsAlwaysSaid() throws Exception {
        JSONObject plain = new JSONObject().put("encoder", "h264enc").put("rate_control_mode", "cbr");
        StreamPicture.trialKeys(plain, null);
        T.eq(false, plain.get("video_streaming_mode"), "Turbo off on every ordinary connect (the seat keeps what was sent last)");
        T.no(StreamPicture.turbo(plain), "no Turbo");
        T.no(plain.has("video_crf"), "crf is the seat's own unless a trial sends it");
        JSONObject trial = new JSONObject().put("encoder", "h264enc").put("rate_control_mode", "cbr");
        StreamPicture.trialKeys(trial, "{\"video_streaming_mode\":true,\"rate_control_mode\":\"crf\",\"video_crf\":20}");
        T.yes(StreamPicture.turbo(trial), "the trial's Turbo");
        T.eq("crf", trial.get("rate_control_mode"), "over the app's own key");
        T.eq(20, trial.get("video_crf"), "a key the app never sends");
        T.eq("h264enc", trial.get("encoder"), "the rest stays the app's");
        JSONObject bad = new JSONObject();
        boolean threw = false;
        try { StreamPicture.trialKeys(bad, "turbo please"); } catch (org.json.JSONException e) { threw = true; }
        T.yes(threw, "not a JSON object: refused");
        T.eq(false, bad.get("video_streaming_mode"), "with Turbo off already in");
    }
}
