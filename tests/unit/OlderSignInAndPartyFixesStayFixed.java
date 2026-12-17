package com.yosemite.arcade;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Regression tests for fixes from 0.27.73 to 0.27.81 that had none (review 2026-12-15, Phase 2's list):
 * the away sign-in is not overwritten by home's older one (0.27.81), a sign-in carried over never goes to an
 * address the server no longer has (0.27.75), kept pictures are kept per server (0.27.73), and a party invite or
 * message says "not sent" when the hangout isn't connected (0.27.73).
 */
public final class OlderSignInAndPartyFixesStayFixed {

    private static final String HOME = "http://192.168.0.20:8080", AWAY = "https://arcade.example.org",
            OLD = "https://old.example.org";

    private static android.webkit.CookieManager jar() { return android.webkit.CookieManager.getInstance(); }

    private static Store.Server server(String id, String local, String remote) {
        Store.Server s = new Store.Server();
        s.id = id;
        s.local = local;
        s.remote = remote;
        return s;
    }

    private static void clear(String... origins) {
        for (String o : origins) for (String n : new String[]{"romm_session", "romm_csrftoken"}) jar().setCookie(o, n + "=; Max-Age=0");
    }

    /** 0.27.81 (SI-D1): signed in away from home, the newer away sign-in wins over home's older cookie. */
    public static void testTheAddressJustSignedInOnWins() {
        Store.Server s = server("r1", HOME, AWAY);
        jar().setCookie(HOME, "romm_session=old; Path=/");
        jar().setCookie(AWAY, "romm_session=new; Path=/");
        try {
            Auth.shareBoth(s, AWAY);
            T.eq("romm_session=new", jar().getCookie(HOME), "home now has the away sign-in");
            T.eq("romm_session=new", jar().getCookie(AWAY), "away keeps its own");
        } finally { clear(HOME, AWAY); }
    }

    /** 0.27.75: a web sign-in carried after an address change goes to the server's own addresses only. */
    public static void testACarriedSignInNeverGoesToAnAddressTheServerNoLongerHas() {
        Store.Server s = server("r2", HOME, AWAY);
        Map<String, Map<String, String>> was = new LinkedHashMap<>();
        Map<String, String> c = new LinkedHashMap<>();
        c.put("romm_session", "kept");
        was.put(OLD, c);
        try {
            Auth.carryWeb(s, was);
            T.eq(null, jar().getCookie(OLD), "nothing written to the address it no longer has");
            T.yes(Auth.webSignedIn(s), "it is on the server's own addresses");
        } finally { clear(HOME, AWAY, OLD); }
    }

    /** 0.27.73: the same picture path on two servers is two kept pictures. */
    public static void testKeptPicturesArePerServer() throws Exception {
        java.lang.reflect.Field f = Auth.class.getDeclaredField("active");
        f.setAccessible(true);
        Object was = f.get(null);
        Class<?> act = Class.forName("com.yosemite.arcade.Auth$Active");
        java.lang.reflect.Constructor<?> make = act.getDeclaredConstructor(String.class, String.class, String.class, String.class, String.class);
        make.setAccessible(true);
        try {
            f.set(null, make.newInstance(null, "one", null, null, null));
            Object a = T.priv(ImageCache.class, "key", "/assets/romm/resources/roms/1/cover/big.png", null);
            f.set(null, make.newInstance(null, "two", null, null, null));
            Object b = T.priv(ImageCache.class, "key", "/assets/romm/resources/roms/1/cover/big.png", null);
            T.no(a.equals(b), "two servers, two keys");
        } finally { f.set(null, was); }
    }

    /** 0.27.73 (SA-D2): with the hangout not connected an invite or a message isn't "sent": it says so. */
    public static void testAPartySendSaysNotSentWhenNotConnected() {
        String id = Party.id;
        try {
            Party.id = "p-test";
            T.no(Party.invite(Collections.singletonList("alex")), "an invite while not connected is not sent");
            Party.members.add("alex");
            T.no(Party.say("hello"), "a message to the others while not connected is not sent");
        } finally {
            Party.id = id;
            Party.members.remove("alex");
        }
    }
}
