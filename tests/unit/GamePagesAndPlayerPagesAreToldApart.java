package com.yosemite.arcade;

/**
 * MainActivity reads RomM's page address to know what is on screen: a game page, RomM's in-browser player
 * (the game runs on the TV: Back opens the game menu, the page process is restarted afterwards) or a stream page.
 * Reloading or stepping Back into a player page loses the game (0.7.0), and a game the library started must be
 * recognised when it ends (0.16.0). The helpers are private in the app: reached through T.priv.
 * (They read the path with android.net.Uri: here the stand-in in tests/unit/fakes answers.)
 */
public final class GamePagesAndPlayerPagesAreToldApart {

    private static final String HOME = "http://192.168.0.10:7777", AWAY = "https://romm.example.com";

    private static boolean is(String what, String url) { return (Boolean) T.priv(MainActivity.class, what, url); }

    public static void testThePlayerPage() {
        for (String u : new String[]{HOME + "/rom/16669/ejs", AWAY + "/rom/1/ejs/", AWAY + "/rom/42/jsdos", HOME + "/rom/16669/ejs?arcadeplay=1"}) {
            T.yes(is("isPlayerUrl", u), "the in-browser player: " + u);
            T.yes(is("isGameUrl", u), "a game is on: " + u);
            T.no(is("isStreamUrl", u), "not a stream: " + u);
        }
    }

    public static void testTheStreamPage() {
        for (String u : new String[]{AWAY + "/rom/16669/stream", AWAY + "/rom/16669/stream/", AWAY + "/streaming/?token=abc", AWAY + "/stream/x"}) {
            T.yes(is("isStreamUrl", u), "a stream: " + u);
            T.yes(is("isGameUrl", u), "a game is on: " + u);
            T.no(is("isPlayerUrl", u), "not the in-browser player: " + u);
        }
    }

    public static void testEverythingElseIsNotAGame() {
        for (String u : new String[]{HOME + "/rom/16669", HOME + "/rom/16669/", HOME + "/", HOME + "/search?q=ejs", HOME + "/platform/7",
                HOME + "/rom/16669/ejs/extra", HOME + "/rom/abc/ejs", HOME + "/collection/stream", "", null}) {
            T.no(is("isGameUrl", u), "no game is on: " + u);
        }
    }

    public static void testWhichGameAnAddressIsAbout() {
        T.eq(16669, T.priv(MainActivity.class, "romIdOf", HOME + "/rom/16669"), "a game page");
        T.eq(16669, T.priv(MainActivity.class, "romIdOf", AWAY + "/rom/16669/ejs?arcadeplay=1"), "its player");
        T.eq(16669, T.priv(MainActivity.class, "romIdOf", AWAY + "/rom/16669/stream"), "its stream");
        T.eq(0, T.priv(MainActivity.class, "romIdOf", HOME + "/platform/16669"), "a console page");
        T.eq(0, T.priv(MainActivity.class, "romIdOf", ""), "nothing");
        T.eq(0, T.priv(MainActivity.class, "romIdOf", new Object[]{null}), "null");
    }

    /** A route the library asked for ("/rom/ID/ejs?arcadeplay=1"): which game it starts. */
    public static void testWhichGameAPlayerRouteStarts() {
        T.eq(16669, T.priv(MainActivity.class, "ejsRom", "/rom/16669/ejs?arcadeplay=1"), "the player route");
        T.eq(0, T.priv(MainActivity.class, "ejsRom", "/rom/16669"), "a game page starts nothing");
        T.eq(0, T.priv(MainActivity.class, "ejsRom", "/rom/16669/stream"), "a stream isn't the in-browser player");
        T.eq(0, T.priv(MainActivity.class, "ejsRom", new Object[]{null}), "no route");
    }

    public static void testSignedOutPages() {
        for (String p : new String[]{"/login", "/login?next=/rom/1/ejs", "/setup", "/register", "/reset-password/abc"}) {
            T.yes((Boolean) T.priv(MainActivity.class, "isSignedOutPage", p), "signed out: " + p);
        }
        for (String p : new String[]{"/", "/rom/1", "/search", "/user/login-history"}) {
            T.no((Boolean) T.priv(MainActivity.class, "isSignedOutPage", p), "signed in: " + p);
        }
    }
}
