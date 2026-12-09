package com.yosemite.arcade;

/**
 * The website view reads RomM's page address to know what is on screen: a game page, RomM's in-browser player
 * (the game runs on the TV: Back opens the game menu, the page process is restarted afterwards) or a stream page.
 * Reloading or stepping Back into a player page loses the game (0.7.0), and a game the library started must be
 * recognised when it ends (0.16.0). The one place that reads them is PageRoutes.
 * (It reads the path with android.net.Uri: here the stand-in in tests/unit/fakes answers.)
 */
public final class GamePagesAndPlayerPagesAreToldApart {

    private static final String HOME = "http://192.168.0.10:7777", AWAY = "https://romm.example.com";

    private static boolean is(String what, String url) {
        switch (what) {
            case "isPlayerUrl": return PageRoutes.isPlayer(url);
            case "isStreamUrl": return PageRoutes.isStream(url);
            default: return PageRoutes.isGame(url);
        }
    }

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
        T.eq(16669, PageRoutes.romOf(HOME + "/rom/16669"), "a game page");
        T.eq(16669, PageRoutes.romOf(AWAY + "/rom/16669/ejs?arcadeplay=1"), "its player");
        T.eq(16669, PageRoutes.romOf(AWAY + "/rom/16669/stream"), "its stream");
        T.eq(0, PageRoutes.romOf(HOME + "/platform/16669"), "a console page");
        T.eq(0, PageRoutes.romOf(""), "nothing");
        T.eq(0, PageRoutes.romOf(null), "null");
    }

    /** A route the library asked for ("/rom/ID/ejs?arcadeplay=1"): which game it starts. */
    public static void testWhichGameAPlayerRouteStarts() {
        T.eq(16669, PageRoutes.playerRom("/rom/16669/ejs?arcadeplay=1"), "the player route");
        T.eq(0, PageRoutes.playerRom("/rom/16669"), "a game page starts nothing");
        T.eq(0, PageRoutes.playerRom("/rom/16669/stream"), "a stream isn't the in-browser player");
        T.eq(0, PageRoutes.playerRom(null), "no route");
    }

    public static void testSignedOutPages() {
        for (String p : new String[]{"/login", "/login?next=/rom/1/ejs", "/setup", "/register", "/reset-password/abc"}) {
            T.yes(PageRoutes.isSignedOutPage(p), "signed out: " + p);
        }
        for (String p : new String[]{"/", "/rom/1", "/search", "/user/login-history"}) {
            T.no(PageRoutes.isSignedOutPage(p), "signed in: " + p);
        }
    }
}
