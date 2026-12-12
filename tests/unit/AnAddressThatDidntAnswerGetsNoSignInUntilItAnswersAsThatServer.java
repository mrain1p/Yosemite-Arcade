package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/**
 * Store.Server.unsure, Auth.origins, Auth.carryWeb / share and Store.Server.answersAs (Library.choose): an address
 * saved without having answered as the server ("Save anyway", or the away address typed while only home answered)
 * gets neither the device's token nor RomM's web sign-in, and is used only once it answers with that server's own
 * mark. Review 2026-12-12 (library-signin 1): such an edit carried the sign-in there unchecked, and Library.choose
 * then took whatever RomM answered there, so another RomM at a typo'd or lapsed address got the sign-in.
 */
public final class AnAddressThatDidntAnswerGetsNoSignInUntilItAnswersAsThatServer {

    private static final String HOME = "http://192.168.0.10:7777", AWAY = "https://romm.example.com",
            NEW_AWAY = "https://romm.example.net", MARK = "4.4.0|1a2b";

    private static Store.Server server(String id) {
        Store.Server s = new Store.Server();
        s.id = id;
        s.readdress(HOME, AWAY, true, true);
        s.fingerprint = MARK;
        return s;
    }

    private static Romm.Probe answer(boolean romm, String mark) {
        Romm.Probe p = new Romm.Probe();
        p.isRomm = romm;
        p.fingerprint = mark;
        return p;
    }

    private static android.webkit.CookieManager jar() { return android.webkit.CookieManager.getInstance(); }

    public static void testAnEditedAddressThatDidntAnswerIsNotTheServersOwn() {
        Store.Server s = server("u1");
        s.readdress(HOME, NEW_AWAY, false, false); // home didn't answer either, but it is the one it had
        T.eq(Collections.singleton(NEW_AWAY), s.unsure, "only the new address is unsure");
        T.yes(s.sure(HOME), "home stays its own");
        T.no(s.sure(NEW_AWAY), "the new away address is not, yet");
        T.eq(Collections.singletonList(HOME), Auth.origins(s), "the sign-in goes home only");
    }

    public static void testAnAddressThatAnsweredIsItsOwnAtOnce() {
        Store.Server s = server("u2");
        s.readdress(HOME, NEW_AWAY, false, true);
        T.yes(s.unsure.isEmpty(), "nothing unsure");
        T.eq(Arrays.asList(HOME, NEW_AWAY), Auth.origins(s), "both");
    }

    public static void testSavedAgainWithoutAnAnswerItStaysUnsure() {
        Store.Server s = server("u3");
        s.readdress(HOME, NEW_AWAY, true, false);
        s.readdress(HOME, NEW_AWAY, true, false); // another edit (the name), still no answer there
        T.no(s.sure(NEW_AWAY), "not made sure by being saved twice");
        s.readdress(HOME, NEW_AWAY, true, true); // saved while it answers as this RomM
        T.yes(s.sure(NEW_AWAY), "now it is");
    }

    public static void testOnlyItsOwnMarkMakesAnUnsureAddressCount() {
        Store.Server s = server("u4");
        s.readdress(HOME, NEW_AWAY, true, false);
        T.yes(s.answersAs(NEW_AWAY, answer(true, MARK)), "the same RomM answers there");
        T.no(s.answersAs(NEW_AWAY, answer(true, "4.4.0|ffff")), "another RomM answers there");
        T.no(s.answersAs(NEW_AWAY, answer(false, "")), "nothing answers there");
        T.yes(s.answersAs(HOME, answer(true, "4.5.0|1a2b")), "an address it is sure of: any RomM (an update moves the mark)");
        s.fingerprint = "";
        T.no(s.answersAs(NEW_AWAY, answer(true, "4.4.0|ffff")), "no mark kept: it can't tell, so no");
    }

    public static void testTheWebSignInIsNotCarriedToIt() {
        Store.Server s = server("u5");
        jar().setCookie(AWAY, "romm_session=abc; Path=/");
        jar().setCookie(AWAY, "romm_csrftoken=c1; Path=/");
        try {
            Map<String, Map<String, String>> was = Auth.web(s);
            s.readdress(HOME, NEW_AWAY, true, false);
            Auth.carryWeb(s, was);
            T.eq(null, jar().getCookie(NEW_AWAY), "nothing on the address that didn't answer");
            T.yes(Auth.webSignedIn(s), "it follows to the server's own address");
            T.no(Auth.share(s, HOME, NEW_AWAY), "nor is it shared there");
            T.eq(null, jar().getCookie(NEW_AWAY), "still nothing there");
        } finally {
            T.priv(Auth.class, "dropWeb", s);
            jar().setCookie(AWAY, "romm_session=; Max-Age=0");
            jar().setCookie(AWAY, "romm_csrftoken=; Max-Age=0");
        }
    }
}
