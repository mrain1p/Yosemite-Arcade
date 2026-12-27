package com.yosemite.arcade;

/**
 * A password sign-in whose screen was left before RomM answered (Back from Add someone while "Signing in…" showed)
 * does not land: the device goes back to the sign-in it had. Review 2026-12-26 (6): it stayed, with the last person
 * still shown as playing, and was then kept under that person's name.
 */
public class ASignInLeftBehindDoesNotLand {
    public static void testOnlyAWantedSignInLands() {
        T.yes(PasswordSignIn.lands(true, true), "accepted, its screen still up");
        T.no(PasswordSignIn.lands(true, false), "accepted after the screen was left");
        T.no(PasswordSignIn.lands(false, true), "refused");
    }

    public static void testTheOneFromBeforeIsPutBackBeforeAnythingIsShared() {
        String signIn = Src.part(Src.read("PasswordSignIn.java"), "static String signIn(Context c, Store.Server s, String base, String user, String pass, Wanted wanted)", "\n    }\n");
        T.yes(Src.before(signIn, "Auth.SignIn before = Auth.now(c, s)", "exchange(cm, \"POST\", base + \"/api/login\""), "what the device had is read before RomM is asked");
        T.yes(Src.before(signIn, "Auth.replace(c, s, before)", "Auth.shareBoth(s, base)"), "and put back before the new one goes anywhere");
        T.yes(Src.before(signIn, "return \"left\"", "pairDevice(c, s, base)"), "no device sign-in is made for it either");
    }

    public static void testEveryScreenThatTypesAPasswordSaysWhetherItIsStillWanted() {
        String s = Src.read("SignInActivity.java");
        T.no(s.contains("user, pass)") && s.contains("PasswordSignIn.signIn(this, s, user, pass)"), "a typed password passes the check");
        T.no(s.contains("invite, user, pass, email)"), "a new account passes it too");
        T.yes(s.contains("PasswordSignIn.signIn(this, s, user, pass, this::wanted)"), "a typed password passes the check");
        T.yes(Src.read("InviteActivity.java").contains("PasswordSignIn.signIn(InviteActivity.this, s, user, pass, InviteActivity.this::alive)"), "the invite screen too");
    }
}
