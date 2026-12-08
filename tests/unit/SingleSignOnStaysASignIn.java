package com.yosemite.arcade;

/**
 * With single sign-on the website view may leave the server for the sign-in provider. Review 2026-12-08: once
 * off the server, any address opened, for as long as the page stayed away. A sign-in is a few pages on a few
 * hosts within minutes; past that nothing more opens off the server.
 */
public class SingleSignOnStaysASignIn {
    public static void testTheProvidersPagesOpen() {
        T.yes(MainActivity.awayAllowed(5_000, 1, true), "the provider's next page");
        T.yes(MainActivity.awayAllowed(60_000, 2, false), "a second host of the provider (a second factor)");
    }

    public static void testNotForEver() {
        T.no(MainActivity.awayAllowed(MainActivity.AWAY_MS, 1, true), "long after the sign-in began");
    }

    public static void testNotAnywhere() {
        T.no(MainActivity.awayAllowed(60_000, MainActivity.AWAY_HOSTS, false), "one host more than a sign-in needs");
        T.yes(MainActivity.awayAllowed(60_000, MainActivity.AWAY_HOSTS, true), "a host of the trip again");
    }
}
