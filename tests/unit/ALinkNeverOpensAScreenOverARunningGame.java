package com.yosemite.arcade;

/**
 * A link shared or tapped while a game of ours is on never opens a screen over it: the game comes back to the front
 * and says why. Only a game's invite link did that; a friend's link opened Play together with every screen above it
 * cleared, the game among them, and a guest's game closed with no question (review 2026-12-26, 5: seen on the phone
 * emulator, "Native stream ended (Closed, a guest…)" right after the link). A server invite went the same way.
 */
public class ALinkNeverOpensAScreenOverARunningGame {
    public static void testAnyLinkWaitsForTheGame() {
        T.yes(LinkActivity.staysInTheGame(true, true), "a game is on and the link would open a screen");
        T.no(LinkActivity.staysInTheGame(false, true), "no game: the link opens");
        T.no(LinkActivity.staysInTheGame(true, false), "not a link of ours: nothing to hold back");
    }

    public static void testTheGuardStandsBeforeEveryKindOfLink() {
        String handle = Src.part(Src.read("LinkActivity.java"), "private void handle(Intent i)", "\n    }\n");
        T.yes(Src.before(handle, "staysInTheGame(Notify.game() != null, invite || friend)", "new Intent(this, InviteActivity.class)"), "a server invite");
        T.yes(Src.before(handle, "staysInTheGame(Notify.game() != null, invite || friend)", "FriendsUi.intent(this, text)"), "a friend's link");
        T.yes(Src.before(handle, "staysInTheGame(Notify.game() != null, true)", "new Intent(this, JoinActivity.class)"), "a game's invite or a TV's code");
    }
}
