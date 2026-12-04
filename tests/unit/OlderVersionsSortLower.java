package com.yosemite.arcade;

/**
 * Version numbers are compared part by part as numbers: 0.10.0 is newer than 0.9.3, and the two places that
 * compare them (Updates.compare for the updater, Hangout.older for "their app is too old for messages") agree.
 */
public final class OlderVersionsSortLower {

    /** Releases in the order they came out (CLAUDE.md), ending with the installed one. */
    private static final String[] HISTORY = {"0.6.1", "0.6.2", "0.7.0", "0.7.1", "0.7.2", "0.8.0", "0.8.4", "0.9.0", "0.9.5",
            "0.10.0", "0.11.0", "0.12.2", "0.13.0", "0.17.9", "0.18.0", "0.21.5", "0.22.0", "0.23.0", "0.24.0", "0.24.1",
            "0.24.5", "0.25.0", "0.25.7", "0.26.0", "0.26.9", "0.26.10", "0.27.0", "1.0.0", "1.0.1", "10.0.0"};

    public static void testEveryReleaseIsNewerThanTheOneBefore() {
        for (int i = 1; i < HISTORY.length; i++) {
            String old = HISTORY[i - 1], next = HISTORY[i];
            T.yes(Updates.compare(next, old) > 0, "updater: " + next + " is newer than " + old);
            T.yes(Updates.compare(old, next) < 0, "updater: " + old + " is older than " + next);
            T.yes(Hangout.older(old, next), "hangout: " + old + " is older than " + next);
            T.no(Hangout.older(next, old), "hangout: " + next + " is not older than " + old);
        }
    }

    /** As text "0.10.0" sorts before "0.9.3": the parts are numbers. */
    public static void testTenIsMoreThanNine() {
        T.eq(1, Updates.compare("0.10.0", "0.9.3"), "0.10.0 against 0.9.3");
        T.eq(-1, Updates.compare("0.26.9", "0.26.10"), "0.26.9 against 0.26.10");
        T.yes(Hangout.older("0.9.3", "0.10.0"), "0.9.3 is older than 0.10.0");
        T.no(Hangout.older("0.26.10", "0.26.9"), "0.26.10 is not older than 0.26.9");
    }

    public static void testTheSameVersionIsNeitherOlderNorNewer() {
        for (String v : HISTORY) {
            T.eq(0, Updates.compare(v, v), v + " against itself");
            T.no(Hangout.older(v, v), v + " is not older than itself");
        }
    }

    public static void testAMissingLastPartCountsAsZero() {
        T.eq(0, Updates.compare("0.26", "0.26.0"), "0.26 is 0.26.0");
        T.no(Hangout.older("0.24", "0.24.0"), "0.24 is not older than 0.24.0");
        T.no(Hangout.older("0.24.0", "0.24"), "nor the other way round");
        T.yes(Hangout.older("0.24", "0.24.1"), "0.24 is older than 0.24.1");
    }

    /** The updater must not offer a test build the release it was made from (0.25.0-dev against 0.25.0). */
    public static void testATestBuildOfAVersionIsThatVersion() {
        T.eq(0, Updates.compare("0.25.0-dev", "0.25.0"), "a -dev build");
        T.eq(-1, Updates.compare("0.25.0-dev", "0.25.1"), "the next release is still newer");
        T.no(Hangout.older("0.25.0-dev", "0.25.0"), "hangout: a -dev build is not older");
    }

    /**
     * Private delivery of messages came with 0.24.0 (Hangout.PRIVATE_SINCE). A TV that says "here" without a
     * version is kept as "" and must count as too old; 0.24.0 itself and later must not.
     */
    public static void testNoVersionAtAllIsOlderThanAnything() {
        T.yes(Hangout.older("", Hangout.PRIVATE_SINCE), "\"\" is older than " + Hangout.PRIVATE_SINCE);
        T.yes(Hangout.older("", "0.0.1"), "\"\" is older than 0.0.1");
        T.yes(Hangout.older("0.23.0", Hangout.PRIVATE_SINCE), "0.23.0 can't get private messages");
        T.no(Hangout.older("0.24.0", Hangout.PRIVATE_SINCE), "0.24.0 can");
        T.no(Hangout.older(BuildInfo.VERSION, Hangout.PRIVATE_SINCE), "this build can");
    }

    public static void testJunkNeverThrows() {
        for (String junk : new String[]{"", ".", "..", "abc", "1..2", "v", "0.x.1", "999999999999.1"}) {
            Updates.compare(junk, "0.26.9");
            Updates.compare("0.26.9", junk);
            Hangout.older(junk, "0.26.9");
            Hangout.older("0.26.9", junk);
        }
    }
}
