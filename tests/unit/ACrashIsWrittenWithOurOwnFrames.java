package com.yosemite.arcade;

/**
 * CrashLog.describe: the one line the event log keeps for a crash. Review 2026-12-08 (crosscut C2): a Java crash
 * left its trace only in logcat, gone by the time a player reported it, so the line has to say what and where on
 * its own: the exception, the root cause, and the first frames of the app's own code (not Android's).
 */
public final class ACrashIsWrittenWithOurOwnFrames {

    private static StackTraceElement at(String cls, String method, int line) {
        return new StackTraceElement(cls, method, cls.substring(cls.lastIndexOf('.') + 1) + ".java", line);
    }

    public static void testTheRootCauseAndOurFramesAreNamed() {
        IllegalStateException root = new IllegalStateException("no seat");
        root.setStackTrace(new StackTraceElement[] {
                at("android.os.Handler", "dispatchMessage", 99),
                at("com.yosemite.arcade.StreamInput", "trimExtras", 220),
                at("com.yosemite.arcade.StreamInput", "lambda$seatMap$1", 208),
                at("com.yosemite.arcade.StreamActivity", "connect", 2262),
                at("com.yosemite.arcade.StreamActivity", "onCreate", 700),
        });
        RuntimeException top = new RuntimeException("wrapped", root);
        String s = CrashLog.describe(top);
        T.yes(s.startsWith("RuntimeException: wrapped (cause IllegalStateException: no seat)"), s);
        T.yes(s.contains(", at StreamInput.trimExtras:220 ← StreamInput.lambda$seatMap$1:208 ← StreamActivity.connect:2262"), s);
        T.yes(!s.contains("onCreate"), "three of our frames are enough: " + s);
        T.yes(!s.contains("Handler"), "Android's frames are left out when ours are there: " + s);
    }

    public static void testWithNoFrameOfOursTheFirstFrameIsNamed() {
        NullPointerException e = new NullPointerException();
        e.setStackTrace(new StackTraceElement[] { at("android.media.AudioTrack", "write", 12) });
        T.eq("NullPointerException, at android.media.AudioTrack.write:12", CrashLog.describe(e), "no message, Android's frame");
    }
}
