package com.yosemite.arcade;

/**
 * Joining a friend's game puts the console's name into RomM's address. The name comes from an invite or a party
 * message, so only a plain slug may pass. Review 2026-12-04 (X2): anything went in, and an empty one started a
 * game of our own instead of joining.
 */
public class OnlyAConsoleNameGoesIntoTheJoinAddress {
    public static void testRealConsoleNamesPass() {
        for (String s : new String[]{"gc", "wiiu", "atari7800", "3do", "sega-cd", "neo_geo"}) T.yes(StreamSession.slug(s), s);
    }

    public static void testPathsAndQueriesDoNot() {
        for (String s : new String[]{"../users/me", "gc/join?x=1", "gc?container=a", "a b", "gc#", "%2e%2e"}) T.no(StreamSession.slug(s), s);
    }

    public static void testNothingIsNotAConsole() {
        T.no(StreamSession.slug(""), "empty");
        T.no(StreamSession.slug(null), "none");
    }
}
