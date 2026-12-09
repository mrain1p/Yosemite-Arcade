package com.yosemite.arcade;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Auth: who is signed in for a server is one value (SignIn: the token and RomM's web cookies per origin) read and
 * cleared at that server's own origins only (Auth.origins, one spelling), and compared by who it is (SignIn.who).
 * Review 2026-12-08 (SI-C2, SI-C3): three spellings of "the server's origins", and five writers of the sign-in.
 * SI-D4 (0.27.x): a sign-out cleared every server's web sign-in, not only the one signed out of.
 */
public final class ASignInIsOneServersOwnAndChangesWhole {

    private static final String HOME = "http://192.168.0.10:7777", AWAY = "https://romm.example.com",
            OTHER = "https://other.example.com";

    private static Store.Server server(String id, String local, String remote) {
        Store.Server s = new Store.Server();
        s.id = id;
        s.local = local;
        s.remote = remote;
        return s;
    }

    private static android.webkit.CookieManager jar() { return android.webkit.CookieManager.getInstance(); }

    public static void testAServersOriginsAreEachOnceInOneSpelling() {
        Store.Server s = server("o1", "HTTP://192.168.0.10:7777/", "https://Romm.Example.com:443");
        T.eq(java.util.Arrays.asList(HOME, AWAY), Auth.origins(s), "home and away, spelled one way");
        T.eq(Collections.singletonList(AWAY), Auth.origins(server("o2", AWAY, "https://romm.example.com/")), "one address typed twice");
        T.eq(Collections.emptyList(), Auth.origins(null), "no server");
    }

    public static void testTheWebSignInIsReadOnlyWhereThereIsASession() {
        Store.Server s = server("w1", HOME, AWAY);
        jar().setCookie(HOME, "romm_session=abc; Path=/");
        jar().setCookie(HOME, "romm_csrftoken=c1; Path=/");
        jar().setCookie(AWAY, "romm_csrftoken=c2; Path=/"); // a CSRF cookie alone is no sign-in
        try {
            Map<String, Map<String, String>> web = Auth.web(s);
            T.eq(Collections.singleton(HOME), web.keySet(), "only home");
            T.eq("abc", web.get(HOME).get("romm_session"), "its session");
            T.eq("c1", web.get(HOME).get("romm_csrftoken"), "and its CSRF cookie");
            T.yes(Auth.webSignedIn(s), "signed in on the web");
        } finally {
            T.priv(Auth.class, "dropWeb", s);
        }
        T.no(Auth.webSignedIn(s), "dropped");
    }

    /** SI-D4: taking one server's web sign-in off the device leaves another server's. */
    public static void testDroppingOneServersWebSignInLeavesAnothers() {
        Store.Server one = server("d1", HOME, AWAY), two = server("d2", null, OTHER);
        jar().setCookie(AWAY, "romm_session=mine; Path=/");
        jar().setCookie(OTHER, "romm_session=theirs; Path=/");
        T.priv(Auth.class, "dropWeb", one);
        T.no(Auth.webSignedIn(one), "this server's gone");
        T.yes(Auth.webSignedIn(two), "the other server's stays");
        T.priv(Auth.class, "dropWeb", two);
    }

    private static Map<String, Map<String, String>> cookies(String... originSession) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        for (int i = 0; i < originSession.length; i += 3) {
            Map<String, String> j = new LinkedHashMap<>();
            j.put("romm_session", originSession[i + 1]);
            j.put("romm_csrftoken", originSession[i + 2]);
            out.put(originSession[i], j);
        }
        return out;
    }

    /** An answer about a sign-in is kept only for the same person: the token and the sessions, not the CSRF cookie. */
    public static void testWhoItIsIsTheTokenAndTheSessions() {
        String one = new Auth.SignIn("t1", cookies(HOME, "s1", "c1")).who();
        T.eq(one, new Auth.SignIn("t1", cookies(HOME, "s1", "c2")).who(), "a renewed CSRF cookie is the same person");
        T.eq(one, new Auth.SignIn("t1", cookies(HOME, "s1", "c1", AWAY, "s1", "c1")).who(), "the same session shared to away");
        T.no(one.equals(new Auth.SignIn("t1", cookies(HOME, "s2", "c1")).who()), "another session");
        T.no(one.equals(new Auth.SignIn("t2", cookies(HOME, "s1", "c1")).who()), "another token");
        T.no(one.equals(new Auth.SignIn(null, cookies(HOME, "s1", "c1")).who()), "the token dropped");
        T.no(Auth.SignIn.nobody().who().equals(Auth.SignIn.withoutWeb("t1").who()), "a token alone is somebody");
        T.eq(null, Auth.SignIn.token("t1").cookies, "a token only leaves the web sign-in as it is");
        T.yes(Auth.SignIn.nobody().cookies.isEmpty(), "nobody has no web sign-in");
    }
}
