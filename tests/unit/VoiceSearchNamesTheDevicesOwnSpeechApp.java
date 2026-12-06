package com.yosemite.arcade;

/**
 * SearchActivity.pickRecognizer: with two speech apps and no default, voice search opened Android's "which app"
 * chooser. The app now names one itself: a known one, then Amazon's, then one that came with the device.
 */
public final class VoiceSearchNamesTheDevicesOwnSpeechApp {

    private static int pick(String[] pkgs, boolean[] system) { return SearchActivity.pickRecognizer(pkgs, system); }

    public static void testTheTvsOwnSpeechScreenFirst() {
        T.eq(1, pick(new String[]{"com.google.android.googlequicksearchbox", "com.google.android.katniss"}, new boolean[]{true, true}),
                "Android TV's own before the Google app");
        T.eq(2, pick(new String[]{"org.example.speech", "com.example.other", "com.google.android.googlequicksearchbox"}, new boolean[]{true, false, false}),
                "a known one before another that came with the device");
    }

    public static void testAmazonsThenTheDevicesOwnThenTheFirst() {
        T.eq(1, pick(new String[]{"org.example.speech", "com.amazon.vizzini", "com.example.sys"}, new boolean[]{false, false, true}),
                "Fire TV's own before any other");
        T.eq(1, pick(new String[]{"org.example.speech", "com.example.sys"}, new boolean[]{false, true}),
                "one that came with the device before one installed later");
        T.eq(0, pick(new String[]{"org.example.a", "org.example.b"}, new boolean[]{false, false}), "none known: the first");
    }

    public static void testNoSpeechApps() {
        T.eq(-1, pick(new String[0], new boolean[0]), "nothing: no mic");
        T.eq(-1, pick(null, null), "nothing at all");
    }
}
