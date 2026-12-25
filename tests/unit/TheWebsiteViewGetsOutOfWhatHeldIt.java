package com.yosemite.arcade;

/**
 * Three things seen on the Streamer on 2026-12-24 (RomM 5.5.2), each of which held or misled the website view:
 * the remote never left RomM's turning 3D cover; "Close the game" on a hung page built the new view on the hung
 * process, so RomM opened blank and still didn't answer; and RomM's own cut-short play-time call counted as an
 * error at every quit. Read from the source: none of the three can run on the PC.
 */
public final class TheWebsiteViewGetsOutOfWhatHeldIt {

    private static String read(String path) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)), "UTF-8").replace("\r\n", "\n");
    }

    public static void testTheArrowsLeaveTheTurningCover() throws Exception {
        String js = read("app/assets/tv.js");
        int at = js.indexOf("closest('.r-box3d')");
        T.yes(at > 0, "the page layer knows RomM's 3D cover");
        String after = js.substring(at, Math.min(js.length(), at + 400));
        T.yes(after.contains("nearest(box, e.key)"), "an arrow on it goes to the nearest thing that way");
        T.yes(after.contains("stopImmediatePropagation"), "and never reaches the cover, which would only turn");
    }

    public static void testAGamesCanvasIsNoLargerThanTheScreen() throws Exception {
        String js = read("app/assets/tv.js");
        int at = js.indexOf("Object.defineProperty(window, 'devicePixelRatio'");
        T.yes(at > 0, "the page layer answers for the pixel ratio EmulatorJS sizes its canvas by");
        String body = js.substring(at, Math.min(js.length(), at + 1400));
        T.yes(body.contains("Math.min(r, MAX / w)"), "a full-width canvas is 1920 wide at most, and never larger than the device's own");
        T.yes(body.contains("'devicePixelContentBoxSize'") && body.contains("t.tagName !== 'CANVAS'"), "the size RetroArch really reads is held too, for a canvas only");
        T.yes(js.substring(at - 700, at).contains("if (cfg.width > 0) (function () {"), "on a TV only: a phone's page keeps its own");
    }

    public static void testAHungPagesProcessGoesWithIt() throws Exception {
        String src = read("app/java/com/yosemite/arcade/MainActivity.java");
        int ask = src.indexOf("private void pageHung()");
        String hung = src.substring(ask, src.indexOf("\n    }\n", ask));
        T.yes(hung.contains("replaceHung(b)"), "Close the game replaces the hung page");
        T.no(hung.contains("rebuildWith("), "never with a new view alone: it would share the hung process");
        int at = src.indexOf("private void replaceHung(");
        String body = src.substring(at, src.indexOf("\n    }\n", at));
        T.yes(body.contains("mayEndPageProcess()") && body.contains("rp.terminate()"), "the process is ended where that is allowed");
        T.yes(body.indexOf("life.recycling(null)") < body.indexOf("rp.terminate()"), "and the new view is expected before it ends");
    }

    public static void testRommsCutShortPlayTimeCallIsNoError() throws Exception {
        String src = read("app/java/com/yosemite/arcade/MainActivity.java");
        int at = src.indexOf("boolean expected = ");
        T.yes(src.substring(at, at + 900).contains("Failed to submit play session"), "expected, as the page closes under it");
    }

    public static void testTheMotionSettingIsSetUnderBothNames() throws Exception {
        String js = read("app/assets/tv.js");
        T.yes(js.contains("/^user:\\d+:settings\\.v2\\.reducedMotion$/"), "RomM 5.5 keeps it under the person's name");
        T.no(js.contains("localStorage.setItem('settings.v2.reducedMotion'"), "one place sets it: setReducedMotion");
    }
}
