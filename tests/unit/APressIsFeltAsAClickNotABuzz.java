package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A touch controller's vibration (TouchFace.buzzFor): pad_touch.js says what the finger did (a press, a release, the
 * D-pad onto a new direction, a thumb onto a stick, the Touch pad held) and the app plays the phone's own tuned click
 * or tick for it on Android 10+, else a pulse as short as a key's click. A long one-shot only buzzes (the 2026-12-13
 * review: Strong was a 32 ms buzz). The phone page does the same with the browser's pulses.
 */
public final class APressIsFeltAsAClickNotABuzz {

    public static void testTheEffectsAreAndroidsOwn() {
        T.eq(android.os.VibrationEffect.EFFECT_CLICK, TouchFace.EFFECT_CLICK, "click");
        T.eq(android.os.VibrationEffect.EFFECT_TICK, TouchFace.EFFECT_TICK, "tick");
        T.eq(android.os.VibrationEffect.EFFECT_HEAVY_CLICK, TouchFace.EFFECT_HEAVY_CLICK, "heavy click");
    }

    public static void testAndroid10PlaysAClickOrATick() {
        T.eq(TouchFace.EFFECT_CLICK, TouchFace.buzzFor("press", 1, 29).effect, "a press: a click");
        T.eq(TouchFace.EFFECT_HEAVY_CLICK, TouchFace.buzzFor("press", 2, 29).effect, "Strong: a heavy click, not a longer buzz");
        T.eq(TouchFace.EFFECT_TICK, TouchFace.buzzFor("dir", 1, 34).effect, "the D-pad onto a new way: a tick (it comes often)");
        T.eq(TouchFace.EFFECT_TICK, TouchFace.buzzFor("stick", 1, 34).effect, "a thumb onto a stick: a tick");
        T.eq(TouchFace.EFFECT_CLICK, TouchFace.buzzFor("dir", 2, 34).effect, "Strong: a click");
        T.eq(TouchFace.EFFECT_HEAVY_CLICK, TouchFace.buzzFor("hold", 1, 29).effect, "the Touch pad held: a heavy click");
        TouchFace.Buzz r = TouchFace.buzzFor("release", 1, 30);
        T.eq(TouchFace.EFFECT_TICK, r.effect, "a release: a tick");
        T.yes(r.onlyIfReal, "only where the phone has a real one: a stand-in would buzz on every release");
        T.no(TouchFace.buzzFor("press", 1, 30).onlyIfReal, "a press always plays (its stand-in is still a short pulse)");
        T.eq(TouchFace.EFFECT_CLICK, TouchFace.buzzFor("12", 1, 29).effect, "anything else counts as a press");
        T.eq(TouchFace.EFFECT_CLICK, TouchFace.buzzFor(null, 1, 29).effect, "and nothing too");
    }

    public static void testOlderPhonesGetAShortPulse() {
        for (int sdk : new int[]{24, 26, 28}) {
            for (String k : TouchFace.BUZZ_KINDS) {
                for (int level = 1; level <= 2; level++) {
                    TouchFace.Buzz b = TouchFace.buzzFor(k, level, sdk);
                    T.eq(-1, b.effect, "no predefined effect before Android 10 (" + k + ")");
                    T.yes(b.ms <= 20, k + " at level " + level + ": never over 20 ms, was " + b.ms);
                    T.yes(b.amp >= 0 && b.amp <= 255, "an amplitude Android takes");
                    if (!"release".equals(k)) T.yes(b.ms > 0, k + " is felt");
                }
            }
            T.eq(0, TouchFace.buzzFor("release", 2, sdk).ms, "a release: nothing (only a buzz could say it)");
            T.yes(TouchFace.buzzFor("press", 2, sdk).amp > TouchFace.buzzFor("press", 1, sdk).amp, "Strong is stronger where the motor can be");
        }
    }

    /** pad_touch.js asks for exactly these kinds, and the phone page has a pulse for each, none over 20 ms. */
    public static void testThePagesSayTheSameKinds() throws Exception {
        String js = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/pad_touch.js").toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("buzz\\('(\\w+)'\\)").matcher(js);
        java.util.Set<String> asked = new java.util.TreeSet<>();
        while (m.find()) asked.add(m.group(1));
        java.util.Set<String> known = new java.util.TreeSet<>(java.util.Arrays.asList(TouchFace.BUZZ_KINDS));
        T.eq(known, asked, "pad_touch.js asks for the app's kinds, all of them");
        String ph = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/phone.html").toPath()), StandardCharsets.UTF_8);
        Matcher b = Pattern.compile("var BUZZ_MS = \\{([^}]*)\\}").matcher(ph);
        T.yes(b.find(), "phone.html has BUZZ_MS");
        Matcher e = Pattern.compile("(\\w+): \\[(\\d+), (\\d+)\\]").matcher(b.group(1));
        java.util.Set<String> paged = new java.util.TreeSet<>();
        while (e.find()) {
            paged.add(e.group(1));
            T.yes(Integer.parseInt(e.group(2)) <= 20 && Integer.parseInt(e.group(3)) <= 20, e.group(1) + ": never over 20 ms on the phone page");
        }
        T.eq(known, paged, "the phone page has a pulse for each kind");
        String tp = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/touchpad.html").toPath()), StandardCharsets.UTF_8);
        T.yes(tp.contains("buzz: function (kind) { A.buzz(kind); }"), "the app's page passes the kind on (TouchFace's bridge takes a String)");
    }
}
