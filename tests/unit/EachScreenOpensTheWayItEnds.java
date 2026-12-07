package com.yosemite.arcade;

import android.content.pm.ActivityInfo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The manifest gives each screen its way up in the hand, the same value Device.orientationFor asks for on a phone:
 * fullUser for a screen with an upright layout, sensorLandscape for one that stays sideways. Android applies it before
 * any of our code runs, so the screen opens the way it ends. A TV is kept sideways in code (Device.turn).
 * Incident (0.27.17, 2026-12-06): every screen was declared landscape and turned upright only from onCreate, so on a
 * phone held upright each screen showed sideways for a second or two first.
 */
public final class EachScreenOpensTheWayItEnds {

    /** The screens that have no upright layout (turns() is false on a phone): RomM's website, Controller test, Debug. */
    private static final Set<String> SIDEWAYS = new HashSet<>(Arrays.asList(
            ".MainActivity", ".ControllerTestActivity", ".DebugActivity"));

    private static String manifest() throws Exception {
        String m = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        return m.replaceAll("(?s)<!--.*?-->", "");
    }

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    private static int constant(String value) {
        if ("fullUser".equals(value)) return ActivityInfo.SCREEN_ORIENTATION_FULL_USER;
        if ("sensorLandscape".equals(value)) return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
        return Integer.MIN_VALUE; // landscape, portrait, none...: never what a phone screen of ours ends in
    }

    public static void testEachOpaqueScreenDeclaresWhatAPhoneAsksForIt() throws Exception {
        Matcher m = Pattern.compile("<activity\\b([^>]*)>").matcher(manifest());
        int screens = 0;
        while (m.find()) {
            String tag = m.group(1), name = attr(tag, "name"), theme = attr(tag, "theme");
            if (theme != null && theme.contains("Translucent")) continue;
            screens++;
            boolean turns = !SIDEWAYS.contains(name);
            int want = Device.orientationFor(false, turns, false);
            T.eq(want, constant(attr(tag, "screenOrientation")),
                    name + " is declared " + attr(tag, "screenOrientation") + ", a phone asks for "
                            + (turns ? "fullUser" : "sensorLandscape"));
        }
        T.yes(screens >= 20, "the manifest's screens were found, " + screens);
    }

    /** Android 8.0 throws for a see-through window with a fixed way up: those screens declare none. */
    public static void testSeeThroughScreensDeclareNoWayUp() throws Exception {
        Matcher m = Pattern.compile("<activity\\b([^>]*)>").matcher(manifest());
        int seen = 0;
        while (m.find()) {
            String tag = m.group(1), theme = attr(tag, "theme");
            if (theme == null || !theme.contains("Translucent")) continue;
            seen++;
            T.eq(null, attr(tag, "screenOrientation"), attr(tag, "name") + " is see-through");
        }
        T.yes(seen >= 3, "the see-through screens were found, " + seen);
    }

    /** A turn re-arranges a screen; it never makes it again (a running game, a typed field, a party stay). */
    public static void testATurnNeverMakesAScreenAgain() throws Exception {
        Matcher m = Pattern.compile("<activity\\b([^>]*)>").matcher(manifest());
        while (m.find()) {
            String tag = m.group(1), theme = attr(tag, "theme");
            if (theme != null && theme.contains("Translucent")) continue;
            String cc = "|" + attr(tag, "configChanges") + "|";
            for (String k : new String[]{"orientation", "screenSize", "screenLayout", "smallestScreenSize"})
                T.yes(cc.contains("|" + k + "|"), attr(tag, "name") + " handles " + k + " itself");
        }
    }

    public static void testATvIsAlwaysSideways() {
        int land = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        T.eq(land, Device.orientationFor(true, false, false), "a TV, a screen that stays sideways");
        T.eq(land, Device.orientationFor(true, true, false), "a TV, a screen with an upright layout");
        T.eq(land, Device.orientationFor(true, true, true), "a TV, whatever else is said");
    }
}
