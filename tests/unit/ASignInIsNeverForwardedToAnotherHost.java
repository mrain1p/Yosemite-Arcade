package com.yosemite.arcade;

/**
 * RommApi.get / open: a forward (30x) is followed by hand, and each hop is signed only for the address it goes to.
 * Android's own following sent the Cookie and x-csrftoken headers the app sets on to whatever host the forward
 * named (a sign-on gate in front of a server, a moved address): review 2026-12-24, 17 (architecture rule 2).
 */
public final class ASignInIsNeverForwardedToAnotherHost {

    public static void testAGetForwardedElsewhereArrivesWithoutTheSignIn() throws Exception {
        final String[] cookieThere = {"(not asked)"};
        try (Web other = new Web(x -> {
            cookieThere[0] = x.getRequestHeaders().getFirst("Cookie");
            Web.send(x, 200, "application/json", "{\"where\":\"other\"}".getBytes("UTF-8"));
        })) {
            final String there = other.base.replace("127.0.0.1", "localhost") + "/landed";
            try (Web ours = new Web(x -> {
                x.getResponseHeaders().set("Location", there);
                Web.send(x, 302, null, new byte[0]);
            })) {
                android.webkit.CookieManager.getInstance().setCookie(ours.base, "romm_session=secret; Path=/");
                android.webkit.CookieManager.getInstance().setCookie(ours.base, "romm_csrftoken=csrf; Path=/");
                RommApi.Reply r = RommApi.call("GET", ours.base + "/api/heartbeat", null, 5000);
                T.eq(200, r.code, "the answer after the forward");
                T.yes(r.body.contains("other"), "the forward was followed: " + r.body);
                T.yes(cookieThere[0] == null || !cookieThere[0].contains("secret"), "the other host got the sign-in: " + cookieThere[0]);
            }
        }
    }

    public static void testAChangeIsNotFollowedAtAll() throws Exception {
        try (Web other = new Web(x -> Web.send(x, 200, "application/json", "{}".getBytes("UTF-8")))) {
            final String there = other.base.replace("127.0.0.1", "localhost") + "/landed";
            try (Web ours = new Web(x -> {
                x.getResponseHeaders().set("Location", there);
                Web.send(x, 307, null, new byte[0]);
            })) {
                RommApi.Reply r = RommApi.call("POST", ours.base + "/api/thing", "{}", 5000);
                T.eq(307, r.code, "a change takes the forward as its answer");
                T.eq(0, other.asked.size(), "the other host was asked");
            }
        }
    }

    public static void testForwardCodes() {
        T.yes(RommApi.forward(301) && RommApi.forward(302) && RommApi.forward(303) && RommApi.forward(307) && RommApi.forward(308), "the five");
        T.no(RommApi.forward(304) || RommApi.forward(200) || RommApi.forward(404), "nothing else");
    }
}
