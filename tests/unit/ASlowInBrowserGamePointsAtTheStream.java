package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 2026-12-25: in-browser games stutter on some TVs and nothing said that the same game streams smoothly. The game's
 * page (tv.js) reads the emulator's own frame count; the app keeps the middle value and, back on the game's page of a
 * game that also streams, says once that streaming is smoother. Only when clearly below full speed (under 45 frames
 * a second over a minute or more): a 50-a-second game at full speed must never get the note.
 */
public class ASlowInBrowserGamePointsAtTheStream {
    private static String read(String f) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), f).toPath()), StandardCharsets.UTF_8);
    }

    public static void testFullSpeedAt60And50SaysNothing() {
        T.no(PageBridge.belowFullSpeed(600, 120), "60 a second is full speed");
        T.no(PageBridge.belowFullSpeed(500, 120), "a 50-a-second game at full speed is not slow");
        T.no(PageBridge.belowFullSpeed(455, 120), "between 45 and 60 nothing is said");
    }

    public static void testClearlySlowAfterAMinuteIsSaid() {
        T.yes(PageBridge.belowFullSpeed(380, 30), "38 a second over a minute is below full speed");
        T.no(PageBridge.belowFullSpeed(380, 29), "under a minute of play is too little to say");
        T.no(PageBridge.belowFullSpeed(0, 0), "nothing measured says nothing");
    }

    public static void testTheMessageIsReadOrDropped() {
        int[] s = PageBridge.speed("598:60");
        T.yes(s != null && s[0] == 598 && s[1] == 60, "frames x10 and steps");
        T.eq(null, PageBridge.speed("fast"), "not a speed");
        T.eq(null, PageBridge.speed("598"), "one number is not one");
        T.eq(null, PageBridge.speed("-5:60"), "a negative speed is not one");
        T.eq(null, PageBridge.speed("99999:60"), "an absurd speed is not one");
    }

    public static void testPausedAndFastForwardedStepsDoNotCount() throws Exception {
        String js = read("app/assets/tv.js");
        T.yes(js.contains("e.paused || e.isFastForward || e.isSlowMotion || document.hidden"), "tv.js leaves out steps where the game did not run at its own speed");
        String page = read("app/java/com/yosemite/arcade/GameActivity.java");
        T.yes(page.contains("if (!streamed()) return;"), "the note is only for a game that also streams");
    }
}
