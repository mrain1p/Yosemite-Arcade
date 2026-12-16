package com.yosemite.arcade;

/**
 * Review S4 / S5: a sign-in RomM stopped accepting is noticed from any call, not only Home's next load; and a game
 * whose save was refused for that reason is still RomM's, so its note stays for Resume.
 */
public final class ARefusedSignInIsNoticedEverywhere {

    public static void testOrdinaryCallsCountSignInCallsDoNot() {
        T.yes(Auth.refusalMeansSignIn("https://romm.example/api/search?q=mario"), "a search");
        T.yes(Auth.refusalMeansSignIn("https://romm.example/sub/api/roms/12"), "a game page, server in a sub-folder");
        T.yes(Auth.refusalMeansSignIn("https://romm.example/api/streaming/sessions/snes/heartbeat?claimed_at=1"), "a game's heartbeat");
        T.no(Auth.refusalMeansSignIn("https://romm.example/api/login"), "a wrong password is a 401 of its own");
        T.no(Auth.refusalMeansSignIn("https://romm.example/api/token"), "a code sign-in");
        T.no(Auth.refusalMeansSignIn("https://romm.example/api/users/me"), "the check itself");
        T.no(Auth.refusalMeansSignIn("https://romm.example/api/logout"), "signing out");
        T.no(Auth.refusalMeansSignIn("https://romm.example/api/client-tokens/3"), "signing out's token clean-up");
        T.no(Auth.refusalMeansSignIn("https://romm.example/index.html"), "not RomM's API");
    }

    public static void testARefusedEndKeepsTheGamesNote() {
        T.yes(StreamSession.heldAfter(401, Lockout.NO_ANSWER), "401: RomM still holds it");
        T.yes(StreamSession.heldAfter(403, Lockout.NO_ANSWER), "403 the same");
        T.no(StreamSession.heldAfter(200, Lockout.NO_ANSWER), "answered: ended");
        T.yes(StreamSession.notSavedWords(false, 401, false).contains("sign in again"), "the player is told what to do");
    }
}
