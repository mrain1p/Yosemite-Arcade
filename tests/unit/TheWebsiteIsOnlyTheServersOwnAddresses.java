package com.yosemite.arcade;

/**
 * The website view decides by address what is RomM's own page: what opens in it, which frames the controller bridge
 * trusts with more than pad snapshots, which pictures and emulator cores come from the app's copies, and where the
 * phone sign-in's typed password may go. Review 2026-12-08 (WL-D15): it went by host name alone, so another service
 * on the same machine (a NAS's own pages on another port) counted as RomM.
 */
public final class TheWebsiteIsOnlyTheServersOwnAddresses {

    private static final String HOME = "http://192.168.0.10:7777", AWAY = "https://romm.example.com";

    public static void testTheServersOwnAddresses() {
        T.yes(MainActivity.onServer(HOME + "/rom/12/ejs?arcadeplay=1", HOME, AWAY), "home");
        T.yes(MainActivity.onServer(AWAY + "/", HOME, AWAY), "away");
        T.yes(MainActivity.onServer(AWAY, HOME, AWAY), "an origin alone (what a frame's message carries)");
        T.yes(MainActivity.onServer("https://ROMM.example.com:443/search", HOME, AWAY), "one spelling: case and the scheme's own port");
        T.yes(MainActivity.onServer(HOME + "/x", "192.168.0.10:7777"), "an address kept without its scheme is http");
    }

    public static void testAnotherServiceOnTheSameMachineIsNot() {
        T.no(MainActivity.onServer("http://192.168.0.10:8096/web/index.html", HOME, AWAY), "the same machine, another port");
        T.no(MainActivity.onServer("http://romm.example.com/", HOME, AWAY), "the away name over plain http");
        T.no(MainActivity.onServer("https://romm.example.com.other.net/", HOME, AWAY), "a name that only starts the same");
        T.no(MainActivity.onServer("https://sso.example.com/authorize", HOME, AWAY), "a sign-on provider");
    }

    /** An address typed as http that RomM answers on https: the probe's address is one of the server's. */
    public static void testWhereTheServerSentTheAppOn() {
        T.yes(MainActivity.onServer("https://romm.example.com/rom/3", "http://romm.example.com", "https://romm.example.com"),
                "the https the http address went on to");
    }

    public static void testNothingIsNotTheServer() {
        T.no(MainActivity.onServer(null, HOME, AWAY), "no address");
        T.no(MainActivity.onServer("", HOME, AWAY), "an empty one");
        T.no(MainActivity.onServer("about:blank", HOME, AWAY), "a blank page");
        T.no(MainActivity.onServer("null", HOME, AWAY), "an opaque origin");
        T.no(MainActivity.onServer(HOME, null, null), "a server with no addresses");
    }

    /**
     * The phone sign-in on RomM's login page (SI-C4: now the app's one password sign-in, no longer RomM's page script)
     * then opens the page's "next" on the same server, never another site.
     */
    public static void testAfterThePhoneSignInThePageStaysOnTheServer() {
        T.eq("/rom/12", MainActivity.nextAfterLogin(AWAY + "/login?next=%2From%2F12"), "where it was asked for");
        T.eq("/", MainActivity.nextAfterLogin(AWAY + "/login"), "nothing asked: home");
        T.eq("/", MainActivity.nextAfterLogin(AWAY + "/login?next=%2F%2Fother.example"), "//other.example is another site");
        T.eq("/", MainActivity.nextAfterLogin(AWAY + "/login?next=%2F%5Cother.example"), "/\\other.example too");
        T.eq("/", MainActivity.nextAfterLogin(AWAY + "/login?next=https%3A%2F%2Fother.example%2F"), "a full address");
    }
}
