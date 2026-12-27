package com.yosemite.arcade;

/**
 * Signing in as someone, or removing the server in use, never happens under a game of ours or while its save is still
 * on its way: the new sign-in ends the save's tries (rules 8 and 12). Review 2026-12-26 (2): seven ways in to the
 * sign-in screen asked only about a party; with Save and quit still being tried, Settings opened it without a word.
 * The guard now stands at the screen itself, so no way in can miss it.
 */
public class NobodySignsInUnderAGameOrItsSave {
    public static void testTheSignInScreenAsksBeforeAnythingElse() {
        String made = Src.part(Src.read("SignInActivity.java"), "protected void onCreate(Bundle b)", "protected void on");
        T.yes(made.contains("if (Who.stillInGame(this, \"sign in\")) { finish(); return; }"), "the screen closes itself under a game or a save");
        T.yes(Src.before(made, "Who.stillInGame(", "getIntent()"), "before it reads what it was opened for");
    }

    public static void testRemovingTheServerInUseAsksToo() {
        String remove = Src.part(Src.read("ServersActivity.java"), "private void remove(boolean partyAsked)", "    // ----");
        T.yes(Src.before(remove, "Who.stillInGame(this, \"remove the server\")", "Dlg.confirm("), "before the question");
        T.yes(Src.before(remove, "Who.stillInGame(", "Auth.endAtServer("), "and before any sign-in ends");
    }

    public static void testAnEditThatSignsTheServerOutAsksToo() {
        String s = Src.read("ServersActivity.java");
        String edit = Src.part(s, "\"Cancel\", \"Save and sign out\"", "});");
        T.yes(Src.before(edit, "Who.stillInGame(", "forgetSignIns(target)"), "the game's server is not signed out under it");
    }
}
