package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Someone counts as "On Yosemite Arcade now" while one of their devices is in the hangout, and a device is in it while
 * one of its screens holds it. The native screens hold it through PlayingWatch, a game through StreamActivity; the
 * website and in-browser games (MainActivity) and a phone's controller screen (PadActivity) held nothing, so 8 s after
 * opening them their person read "Not on now" on everyone's chat (seen 2026-12-09 checking 0.27.51) and messages
 * waited for them. Each screen that is not a TvActivity holds it while in front and lets go when it leaves.
 */
public class EveryScreenInFrontKeepsItsPersonOn {

    private static String src(String cls) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + cls + ".java").toPath()),
                StandardCharsets.UTF_8);
    }

    private static String body(String src, String method) {
        int at = src.indexOf("void " + method + "()");
        T.yes(at >= 0, method + " is there");
        int end = src.indexOf("\n    }", at);
        return src.substring(at, end);
    }

    public static void testScreensOutsideTvActivityHoldTheHangoutWhileInFront() throws Exception {
        for (String cls : new String[]{"MainActivity", "PadActivity"}) {
            String s = src(cls);
            T.yes(body(s, "onResume").contains("Hangout.holdWhileUp(this"), cls + " holds the hangout in onResume");
            T.yes(body(s, "onPause").contains("Hangout.release(this)"), cls + " lets it go in onPause");
        }
    }

    public static void testEveryOtherActivityIsATvActivityOrHoldsIt() throws Exception {
        java.io.File dir = new java.io.File(T.repo(), "app/java/com/yosemite/arcade");
        for (java.io.File f : dir.listFiles()) {
            String n = f.getName();
            if (!n.endsWith("Activity.java")) continue;
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            String cls = n.substring(0, n.length() - 5);
            if (!s.contains("class " + cls + " extends Activity")) continue;
            // the native screens' base (PlayingWatch holds it for them), a screen that only hands on (a link, a
            // restart), and the game screen (it holds the hangout for its game)
            boolean passes = cls.equals("TvActivity") || cls.equals("LinkActivity") || cls.equals("RestartActivity")
                    || cls.equals("StreamActivity");
            T.yes(passes || s.contains("Hangout.holdWhileUp(this"), cls + " is a full screen outside TvActivity: it holds the hangout");
        }
    }
}
