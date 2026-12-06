package com.yosemite.arcade;

/**
 * RommApi.cookie: one cookie's value out of a "name=value; name=value" line. RomM's CSRF header (x-csrftoken) is
 * the romm_csrftoken cookie, and "signed in on RomM's website" means a romm_session cookie is there.
 */
public final class SignInCookiesAreReadByName {

    private static final String BOTH = "romm_session=s3ss10n; romm_csrftoken=t0k3n";

    public static void testEachCookieIsFound() {
        T.eq("s3ss10n", RommApi.cookie(BOTH, "romm_session"), "the first");
        T.eq("t0k3n", RommApi.cookie(BOTH, "romm_csrftoken"), "the second");
        T.eq("t0k3n", RommApi.cookie("romm_csrftoken=t0k3n;romm_session=s3ss10n", "romm_csrftoken"), "without spaces");
    }

    public static void testAMissingCookieIsNullNotEmpty() {
        T.eq(null, RommApi.cookie(BOTH, "other"), "not in the line");
        T.eq(null, RommApi.cookie("", "romm_session"), "an empty line");
        T.eq(null, RommApi.cookie(null, "romm_session"), "no line");
    }

    /** A name that only ends or starts like the one asked for is another cookie. */
    public static void testOnlyTheWholeNameCounts() {
        T.eq("right", RommApi.cookie("xromm_session=wrong; romm_session=right", "romm_session"), "a longer name before it");
        T.eq(null, RommApi.cookie("romm_session_old=wrong", "romm_session"), "a longer name alone");
    }

    public static void testAValueKeepsItsEqualsSigns() {
        T.eq("YWJj==", RommApi.cookie("romm_session=YWJj==; x=1", "romm_session"), "padded base64");
    }

    /** The same name twice (one cookie set for two scopes of an address): the last, the one RomM reads, so the CSRF
     *  header sent from it matches what RomM checks it against. */
    public static void testTheLastOfTwoIsTheOneRommReads() {
        T.eq("second", RommApi.cookie("romm_csrftoken=first; romm_session=s; romm_csrftoken=second", "romm_csrftoken"), "the last");
    }
}
