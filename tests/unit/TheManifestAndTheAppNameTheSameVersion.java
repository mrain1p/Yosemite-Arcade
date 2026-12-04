package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The version is written in two places that must be bumped together: app/AndroidManifest.xml (what Android and the
 * updater's installer check see) and BuildInfo.VERSION (what the app shows, sends to the hangout and compares
 * with GitHub's latest release).
 * Incident (2026-12-03): two releases went out with the same versionCode 63 from two branches. This test can't see
 * other branches; it only keeps one checkout consistent with itself.
 */
public final class TheManifestAndTheAppNameTheSameVersion {

    private static String manifest() throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
    }

    private static String attr(String name) throws Exception {
        Matcher m = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(manifest());
        T.yes(m.find(), "the manifest has android:" + name);
        return m.group(1);
    }

    public static void testVersionNameIsBuildInfoVersion() throws Exception {
        T.eq(attr("versionName"), BuildInfo.VERSION, "BuildInfo.VERSION against the manifest's versionName");
    }

    public static void testVersionCodeIsAPositiveNumber() throws Exception {
        T.yes(attr("versionCode").matches("[1-9]\\d*"), "versionCode is a whole number above 0, was " + attr("versionCode"));
    }

    /** Three numbers, so both comparers read it and a later 0.26.10 still sorts after 0.26.9. */
    public static void testTheVersionIsThreeNumbers() {
        T.yes(BuildInfo.VERSION.matches("\\d+\\.\\d+\\.\\d+"), "x.y.z, was " + BuildInfo.VERSION);
    }
}
