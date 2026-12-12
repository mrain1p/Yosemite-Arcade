package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Controllers can be dimmed (Michael, 2026-12-12: "sometimes they are too bright relative to your game"): Bright,
 * Dim, Dimmer, kept per device (Store.padDim, the phone page's arcade.padDim). The app's words and the pages' agree.
 */
public final class ControllerBrightnessIsTheSameEverywhere {

    public static void testTheAppKeepsTheChoice() {
        T.eq("Bright", TouchFace.DIM_NAMES[0], "0 is as drawn, the default");
        T.eq(3, TouchFace.DIM_NAMES.length, "three steps");
    }

    public static void testThePagesSayTheSame() throws Exception {
        String js = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/pad_touch.js").toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("dim: \\[([^\\]]*)\\], buzz").matcher(js);
        T.yes(m.find(), "pad_touch.js has PadTouch.VALUES.dim");
        StringBuilder want = new StringBuilder();
        for (String n : TouchFace.DIM_NAMES) want.append(want.length() > 0 ? ", " : "").append('\'').append(n).append('\'');
        T.eq(want.toString(), m.group(1), "the strip's words are the app's, in the same numbers");
        T.yes(js.contains("dim: 'Brightness'"), "the setting is called Brightness on the strip");
        String tp = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/touchpad.html").toPath()), StandardCharsets.UTF_8);
        T.yes(tp.contains("row('dim', 'pDim')"), "the app's page lists it");
        String ph = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/phone.html").toPath()), StandardCharsets.UTF_8);
        T.yes(ph.contains("arcade.padDim"), "the phone page keeps it");
    }
}
