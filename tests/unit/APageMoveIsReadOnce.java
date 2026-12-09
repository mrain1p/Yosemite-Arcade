package com.yosemite.arcade;

/**
 * Each move of the website view's page is read once (PageChange), and the view handles each part in turn. Review
 * 2026-12-08 (WL-C5): one long method worked them out on the way. What must hold: a game's end is told from RomM's
 * player sending the page to its sign-in (the game never ran), a Stream page on the server goes to the app's own
 * player, and nothing off the server counts as signing in or as RomM's login.
 */
public final class APageMoveIsReadOnce {

    private static final String AWAY = "https://romm.example.com";

    private static PageChange move(String from, String to) { return new PageChange(from, to, true, false, true); }

    public static void testAGameStartsAndEnds() {
        PageChange start = move(AWAY + "/rom/12", AWAY + "/rom/12/ejs");
        T.yes(start.gameStarted(), "the player opened");
        T.no(start.gameEnded, "nothing ended");
        PageChange end = move(AWAY + "/rom/12/ejs", AWAY + "/rom/12");
        T.yes(end.gameEnded, "the player was left");
        T.yes(end.gameToggled(), "a game stopped");
        T.no(end.backToApp, "the website's own game: stays on the website");
        T.yes(new PageChange(AWAY + "/rom/12/ejs", AWAY + "/rom/12", true, true, true).backToApp,
                "the app's game page started it: back there");
    }

    public static void testThePlayerSendingToTheSignInIsNoEnd() {
        PageChange c = move(AWAY + "/rom/12/ejs", AWAY + "/login?next=/rom/12/ejs");
        T.yes(c.toSignIn, "asked to sign in first");
        T.no(c.gameEnded, "the game never ran");
        T.no(c.backToApp, "so it doesn't go back to the game page");
    }

    public static void testAStreamPageGoesToTheAppsOwnPlayer() {
        T.eq(12, move(AWAY + "/rom/12", AWAY + "/rom/12/stream").streamRom, "a game's Stream page");
        T.eq(0, new PageChange(AWAY + "/rom/12", "https://other.example/rom/12/stream", false, false, true).streamRom,
                "not on the server: not ours to stream");
        T.eq(0, move(AWAY + "/", AWAY + "/rom/12").streamRom, "a game's page isn't a stream");
    }

    public static void testSigningIn() {
        PageChange c = move(AWAY + "/login", AWAY + "/");
        T.yes(c.signedIn, "from the sign-in to RomM's home");
        T.yes(c.shareSignIn, "its sign-in goes to the other address");
        T.no(move(AWAY + "/login", AWAY + "/login?next=/").signedIn, "still on the sign-in");
        T.no(new PageChange(AWAY + "/login", "https://sso.example.com/authorize", false, false, true).signedIn,
                "off to a sign-on provider is no sign-in");
    }

    public static void testThePhoneSignInOnlyOnRommsPasswordLogin() {
        T.yes(move(AWAY + "/", AWAY + "/login").passwordLogin, "RomM's login");
        T.no(new PageChange(AWAY + "/", AWAY + "/login", true, false, false).passwordLogin, "a server without password sign-in");
        T.no(new PageChange(AWAY + "/", "https://sso.example.com/login", false, false, true).passwordLogin, "a provider's login");
    }

    public static void testAGamesPageOnTheServer() {
        T.yes(move(AWAY + "/", AWAY + "/rom/12").gamePage, "/rom/12");
        T.no(move(AWAY + "/", AWAY + "/rom/12/ejs").gamePage, "its player isn't its page");
    }
}
