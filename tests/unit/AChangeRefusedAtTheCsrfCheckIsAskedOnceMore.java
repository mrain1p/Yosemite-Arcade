package com.yosemite.arcade;

import com.sun.net.httpserver.HttpExchange;

/**
 * RommApi: a change RomM refused at its CSRF check (403 "CSRF token verification failed", done before anything
 * else) is asked once more after RomM's heartbeat handed out a fresh romm_csrftoken; never in a loop, never for
 * the sign-in itself, never for an address that isn't the server's.
 * Incident (0.27.17, 2026-12-06): off the home network a phone signed in on RomM's website only got 403 on every
 * stream start over the https address ("Signed out of RomM"): no token went, and its CSRF pair there didn't match.
 */
public final class AChangeRefusedAtTheCsrfCheckIsAskedOnceMore {

    private static final String REFUSED = RommApi.CSRF_REFUSED;

    /** RomM's own rule: a change passes with a matching romm_csrftoken cookie and x-csrftoken header; a request
     *  without the cookie gets a fresh one. good: the value it accepts (null: it refuses every change). */
    private static Web.Page romm(final String good) {
        return x -> {
            String ck = x.getRequestHeaders().getFirst("Cookie");
            String have = RommApi.cookie(ck, "romm_csrftoken");
            if (x.getRequestURI().getPath().equals("/api/heartbeat")) {
                if (have == null) x.getResponseHeaders().add("Set-Cookie", "romm_csrftoken=" + (good == null ? "nope" : good) + "; Path=/; SameSite=lax");
                Web.send(x, 200, "application/json", "{}".getBytes("UTF-8"));
                return;
            }
            String head = x.getRequestHeaders().getFirst("x-csrftoken");
            boolean pass = good != null && good.equals(have) && good.equals(head);
            if (pass) Web.send(x, 202, "application/json", "{}".getBytes("UTF-8"));
            else Web.send(x, 403, "text/plain", REFUSED.getBytes("UTF-8"));
        };
    }

    private static void ours(String base) throws Exception {
        // (Auth keeps the server in use as one value: token, id, home, away, reached)
        java.lang.reflect.Field f = Auth.class.getDeclaredField("active");
        f.setAccessible(true);
        java.lang.reflect.Constructor<?> k = f.getType().getDeclaredConstructors()[0];
        k.setAccessible(true);
        f.set(null, k.newInstance(null, null, base == null ? null : Romm.origin(base), null, null));
    }

    public static void testNoCsrfCookieGetsOneAndTheChangeGoesThrough() throws Exception {
        try (Web web = new Web(romm("fresh1"))) {
            ours(web.base);
            RommApi.Reply r = RommApi.call("POST", web.base + "/api/streaming/sessions", "{}");
            T.eq(202, r.code, "the second ask went through");
            T.eq("[POST /api/streaming/sessions, GET /api/heartbeat, POST /api/streaming/sessions]", web.asked.toString(), "asked, mended, asked once more");
        } finally { ours(null); }
    }

    /** A stale cookie is dropped first: RomM only hands out a new one to a request that comes without one. */
    public static void testAStaleCsrfCookieIsReplaced() throws Exception {
        try (Web web = new Web(romm("fresh2"))) {
            ours(web.base);
            android.webkit.CookieManager.getInstance().setCookie(web.base, "romm_csrftoken=stale; Path=/");
            RommApi.Reply r = RommApi.call("PUT", web.base + "/api/roms/1/props", "{}");
            T.eq(202, r.code, "went through with the fresh pair");
            T.eq("fresh2", RommApi.cookie(android.webkit.CookieManager.getInstance().getCookie(web.base), "romm_csrftoken"), "the fresh cookie is kept");
        } finally { ours(null); }
    }

    public static void testARefusalThatStaysIsAskedOnlyOnce() throws Exception {
        try (Web web = new Web(romm(null))) {
            ours(web.base);
            RommApi.Reply r = RommApi.call("POST", web.base + "/api/notifications", "{}");
            T.yes(r.csrf(), "still the CSRF refusal");
            T.eq(3, web.asked.size(), "one more ask, no loop");
        } finally { ours(null); }
    }

    public static void testTheSignInItselfIsNeverAskedAgain() throws Exception {
        try (Web web = new Web(romm("fresh3"))) {
            ours(web.base);
            T.yes(RommApi.call("POST", web.base + "/api/login", null).csrf(), "refused");
            T.eq(1, web.asked.size(), "asked once");
        } finally { ours(null); }
    }

    /** An address that isn't the active server's gets no cookie kept and no second ask. */
    public static void testAnotherAddressIsLeftAlone() throws Exception {
        try (Web web = new Web(romm("fresh4"))) {
            T.yes(RommApi.call("POST", web.base + "/api/streaming/sessions", "{}").csrf(), "refused");
            T.eq(1, web.asked.size(), "asked once");
        }
    }

    public static void testAFormIsAskedOnceMoreToo() throws Exception {
        try (Web web = new Web(romm("fresh5"))) {
            ours(web.base);
            java.util.Map<String, String> f = new java.util.LinkedHashMap<>();
            f.put("name", "Favorites");
            T.eq(202, RommApi.form(web.base + "/api/collections", f).code, "went through");
            T.eq(3, web.asked.size(), "asked, mended, asked once more");
        } finally { ours(null); }
    }
}
