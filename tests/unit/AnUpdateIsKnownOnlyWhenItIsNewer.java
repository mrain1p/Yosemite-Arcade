package com.yosemite.arcade;

/**
 * "Is an update known" is one test, Updates.newer: Settings (the update card, the list's line under Updates & about,
 * opening on the chip), the library's and Search's Update chip, and forgetting a version installed since all ask it.
 */
public final class AnUpdateIsKnownOnlyWhenItIsNewer {

    public static void testNothingHeardOfIsNoUpdate() {
        T.no(Updates.newer(""), "nothing found");
        T.no(Updates.newer(null), "nothing stored");
    }

    public static void testThisVersionOrOlderIsNoUpdate() {
        T.no(Updates.newer(BuildInfo.VERSION), "this version itself");
        T.no(Updates.newer("0.1.0"), "an old one");
        T.no(Updates.newer(BuildInfo.VERSION + "-dev"), "a test build of this version");
    }

    public static void testANewerOneIsAnUpdate() {
        T.yes(Updates.newer("999.0.0"), "a far newer one");
        String[] p = BuildInfo.VERSION.split("\\.");
        String next = p[0] + "." + p[1] + "." + (Integer.parseInt(p[2].replaceAll("\\D.*", "")) + 1);
        T.yes(Updates.newer(next), next + ", the next patch");
    }
}
