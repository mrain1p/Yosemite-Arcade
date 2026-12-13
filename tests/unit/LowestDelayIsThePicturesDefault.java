package com.yosemite.arcade;

/**
 * Lowest delay is the picture's default (a Fold on mobile data, 2026-12-13: 50 ms median press-to-picture and 1.5%
 * dropped, Smooth 79 ms and 4.4%). Smooth stays a choice under the same key, so nobody's pick is lost.
 */
public final class LowestDelayIsThePicturesDefault {

    private static String src(String file) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + file);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testANewDeviceGetsLowestDelay() throws Exception {
        String s = src("Store.java");
        T.yes(s.contains("p.getBoolean(\"smoothPacing\", false)"), "nothing chosen: Lowest delay");
        T.yes(s.contains("putBoolean(\"smoothPacing\", on)"), "a choice is kept under the same key");
    }

    public static void testTheStreamAndThePhoneBothReadIt() throws Exception {
        T.yes(src("StreamActivity.java").contains("pacedNow = store.smoothPacing();"), "the stream");
        T.yes(src("PadScreen.java").contains("new VideoPipe(this, store.smoothPacing(),"), "a phone's picture of the TV's game");
    }
}
