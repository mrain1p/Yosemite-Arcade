package com.yosemite.arcade;

/**
 * What one move of the website view's page meant (plain Java), worked out once from the address it left and the one
 * it is on now; the view then handles each change in turn (MainActivity.onUrlChanged). Review 2026-12-08, WL-C5: it
 * was one 107-line method that worked each of these out on the way, between five early returns.
 */
final class PageChange {

    /** A game (in the browser or RomM's stream page) is on now / was on before. */
    final boolean inGame, wasGame;
    /** RomM's player sent the page to its sign-in (a device signed in with a code has no website sign-in yet): the game never ran. */
    final boolean toSignIn;
    /** An in-browser game ended (its player page was left, not for the sign-in). */
    final boolean gameEnded;
    /** ...and it was the one the app's own game page started: back there. */
    final boolean backToApp;
    /** A game's Stream page on the server: the app's own player takes it (0: not one). */
    final int streamRom;
    /** Just signed in on the server (from a sign-in page to another page). */
    final boolean signedIn;
    /** A signed-in page on the server: its sign-in is shared with the other address. */
    final boolean shareSignIn;
    /** A game's page on the server (/rom/12): where RomM hides Play without WebGL. */
    final boolean gamePage;
    /** RomM's login page on the server, where a password sign-in works: the phone sign-in panel shows. */
    final boolean passwordLogin;

    /**
     * @param ours the page now is on the server (PageSite.ours)
     * @param libraryGame the app's own game page started an in-browser game (MainActivity.libraryGame)
     * @param passwords the server takes a password sign-in (its probe said so, or it wasn't asked)
     */
    PageChange(String previous, String now, boolean ours, boolean libraryGame, boolean passwords) {
        String path = PageRoutes.path(now), before = PageRoutes.path(previous);
        inGame = PageRoutes.isGame(now);
        wasGame = PageRoutes.isGame(previous);
        boolean leftPlayer = PageRoutes.isPlayer(previous) && !inGame;
        toSignIn = leftPlayer && PageRoutes.isSignedOutPage(path);
        gameEnded = leftPlayer && !toSignIn;
        backToApp = gameEnded && libraryGame;
        streamRom = ours ? PageRoutes.streamRom(path) : 0;
        boolean signedOut = PageRoutes.isSignedOutPage(path);
        signedIn = ours && PageRoutes.isSignedOutPage(before) && !signedOut;
        shareSignIn = ours && !signedOut;
        gamePage = ours && PageRoutes.isGamePage(path);
        passwordLogin = ours && path.startsWith("/login") && passwords;
    }

    /** A game started on this move. */
    boolean gameStarted() { return inGame && !wasGame; }

    /** A game started or stopped on this move. */
    boolean gameToggled() { return inGame != wasGame; }
}
