package com.yosemite.arcade;

/**
 * RommApi.Reply tells RomM's refusals apart: 401 is signed out; a 403 with RomM's CSRF body is a website sign-in
 * whose CSRF pair didn't match on that address (not a sign-out); any other 403 is an account that may not do it.
 * Incident (0.27.17, 2026-12-06): a CSRF 403 on a stream start said "Signed out of RomM".
 */
public final class ARefusalSaysWhyItWasRefused {

    public static void testACsrfRefusalIsNotASignOut() {
        RommApi.Reply r = new RommApi.Reply(403, "CSRF token verification failed");
        T.yes(r.csrf(), "csrf");
        T.no(r.signedOut(), "not signed out");
        T.no(r.forbidden(), "not forbidden");
    }

    public static void testAnotherForbiddenIsTheAccounts() {
        RommApi.Reply r = new RommApi.Reply(403, "{\"detail\":\"Forbidden\"}");
        T.yes(r.forbidden(), "forbidden");
        T.no(r.csrf(), "not csrf");
        T.no(r.signedOut(), "not signed out");
    }

    public static void test401IsSignedOut() {
        RommApi.Reply r = new RommApi.Reply(401, "{\"detail\":\"Not authenticated\"}");
        T.yes(r.signedOut(), "signed out");
        T.no(r.csrf(), "not csrf");
        T.no(r.forbidden(), "not forbidden");
    }

    public static void testNoAnswerIsNoneOfThem() {
        RommApi.Reply r = new RommApi.Reply(0, null);
        T.no(r.csrf() || r.signedOut() || r.forbidden(), "no answer is not a refusal");
    }
}
