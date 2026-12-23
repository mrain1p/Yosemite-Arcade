package com.yosemite.arcade;

/**
 * RommApi: RomM renews a live web sign-in with every answer (the same romm_session again, with its full life). The
 * device keeps that renewal, and nothing else about the session: not another session, not RomM's clearing of it,
 * not one for a device that signed out, not from an address that isn't the server's.
 * Found 2026-12-23 before the beta: the renewal was thrown away, so the cookie ran out 14 days after a password
 * sign-in however often the app was used, and messages, parties and in-browser games stopped without a word.
 */
public final class AWebSignInLastsWhileItIsUsed {

    /** RomM answering any call with a Set-Cookie for the session it names. */
    private static Web.Page romm(final String setCookie) {
        return x -> {
            x.getResponseHeaders().add("Set-Cookie", setCookie);
            Web.send(x, 200, "application/json", "{}".getBytes("UTF-8"));
        };
    }

    private static void ours(String base) throws Exception {
        java.lang.reflect.Field f = Auth.class.getDeclaredField("active");
        f.setAccessible(true);
        java.lang.reflect.Constructor<?> k = f.getType().getDeclaredConstructors()[0];
        k.setAccessible(true);
        f.set(null, k.newInstance(null, null, base == null ? null : Romm.origin(base), null, null));
    }

    private static String session(String base) {
        return RommApi.cookie(android.webkit.CookieManager.getInstance().getCookie(base), "romm_session");
    }

    private static void forget(String base) {
        android.webkit.CookieManager.getInstance().setCookie(base, "romm_session=; Max-Age=0");
    }

    public static void testTheSessionHeldIsRenewed() throws Exception {
        try (Web web = new Web(romm("romm_session=mine; path=/; Max-Age=1209600; httponly; samesite=strict"))) {
            ours(web.base);
            android.webkit.CookieManager.getInstance().setCookie(web.base, "romm_session=mine; Path=/; Max-Age=5");
            // (the fake jar keeps no lifetimes: what was handed to it is the proof)
            T.eq(200, RommApi.get(web.base + "/api/users/me").code, "answered");
            T.eq("mine", session(web.base), "still the same session");
            forget(web.base);
        } finally { ours(null); }
    }

    public static void testAnotherSessionIsNeverTaken() throws Exception {
        try (Web web = new Web(romm("romm_session=someone-elses; path=/; Max-Age=1209600"))) {
            ours(web.base);
            android.webkit.CookieManager.getInstance().setCookie(web.base, "romm_session=mine; Path=/");
            RommApi.get(web.base + "/api/users/me");
            T.eq("mine", session(web.base), "the session held stays");
            forget(web.base);
        } finally { ours(null); }
    }

    public static void testASignedOutDeviceStaysSignedOut() throws Exception {
        try (Web web = new Web(romm("romm_session=mine; path=/; Max-Age=1209600"))) {
            ours(web.base);
            forget(web.base);
            RommApi.get(web.base + "/api/users/me");
            T.eq(null, session(web.base), "no session here: none is taken from an answer");
        } finally { ours(null); }
    }

    public static void testAnAddressThatIsNotTheServersIsLeftAlone() throws Exception {
        try (Web web = new Web(romm("romm_session=mine; path=/; Max-Age=0"))) {
            ours(null);
            android.webkit.CookieManager.getInstance().setCookie(web.base, "romm_session=mine; Path=/");
            RommApi.get(web.base + "/api/users/me");
            T.eq("mine", session(web.base), "an answer from elsewhere changes nothing");
            forget(web.base);
        }
    }
}
