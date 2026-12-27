package com.yosemite.arcade;

/**
 * What is typed on the sign-in screen (a password, an invite's new account and its token) goes only to the server the
 * screen was opened for. Review 2026-12-26 (12): the form asked "which server is in use" when it was sent, so one left
 * open over a server switch posted the first server's invite and the typed password to the second.
 */
public class AFormGoesOnlyToTheServerItWasOpenedFor {
    public static void testTheSameServerMaySend() {
        T.yes(SignInActivity.sameServer("s1", "s1"), "still the server in use");
    }

    public static void testAnotherServerMayNot() {
        T.no(SignInActivity.sameServer("s1", "s2"), "another one is in use now");
        T.no(SignInActivity.sameServer("s1", null), "none is");
        T.no(SignInActivity.sameServer(null, "s1"), "opened with none");
    }

    public static void testNothingOnTheScreenSendsToWhicheverServerIsInUse() {
        String s = Src.read("SignInActivity.java");
        T.no(s.contains("PasswordSignIn.signIn(SignInActivity.this, store.active()"), "the phone page's sign-in");
        T.no(s.contains("PasswordSignIn.register(SignInActivity.this, store.active()"), "the phone page's new account");
        String made = Src.part(s, "private void made(final String user", "Work.NET.execute");
        T.yes(made.contains("final Store.Server s = here();"), "a new account typed on the TV");
        String typed = Src.part(s, "private void typed(final String user", "Work.NET.execute");
        T.yes(typed.contains("final Store.Server s = here();"), "a password typed on the TV");
    }
}
