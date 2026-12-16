package com.yosemite.arcade;

import java.net.URL;

/** Phase 5 (2026-12-16) low findings: the small checks that close them. */
public final class LowSecurityFindingsStayFixed {

    /** X13: a name never carries invisible direction changes, zero-width characters or control characters. */
    public static void testANameIsShownWithoutInvisibleCharacters() {
        T.eq("Sam", Romm.plainName("S\u200Bam"), "zero-width space");
        T.eq("Sam live", Romm.plainName("Sam \u202Elive\u202C"), "a direction change is dropped, the letters stay in order");
        T.eq("Sam  Lee", Romm.plainName("  Sam\n\tLee  "), "one line");
        T.eq("Zoë 🎮", Romm.plainName("Zoë 🎮"), "letters and emoji stay");
        T.eq("", Romm.plainName(null), "nothing");
        T.eq("Alex", LanWords.clean("Al\u2066ex"), "a phone's name too");
    }

    /** X18: an update's file and checksum come from GitHub's own hosts over https, at every hop. */
    public static void testAnUpdateComesOnlyFromGitHub() throws Exception {
        T.yes(Updates.fromGitHub(new URL("https://github.com/o/r/releases/download/v1/a.apk")), "github.com");
        T.yes(Updates.fromGitHub(new URL("https://objects.githubusercontent.com/x")), "its file host");
        T.yes(Updates.fromGitHub(new URL("https://api.github.com/repos/o/r/releases")), "its API");
        T.no(Updates.fromGitHub(new URL("http://github.com/o/r/a.apk")), "plain http");
        T.no(Updates.fromGitHub(new URL("https://github.com.example.net/a.apk")), "a lookalike host");
        T.no(Updates.fromGitHub(new URL("https://evilgithubusercontent.com/a.apk")), "a name that only ends the same");
    }

    /** X17: the party call's camera and microphone go to its own page's exact origin only. */
    public static void testTheCallPageIsKnownByItsExactOrigin() {
        T.yes(PartyCall.ownPage("https://appassets.androidplatform.net"), "its own page");
        T.yes(PartyCall.ownPage("https://appassets.androidplatform.net/"), "with a slash");
        T.no(PartyCall.ownPage("https://appassets.androidplatform.net.example.com"), "a longer host starting the same");
        T.no(PartyCall.ownPage("http://appassets.androidplatform.net"), "plain http");
        T.no(PartyCall.ownPage("https://appassets.androidplatform.net:8443"), "another port");
        T.no(PartyCall.ownPage(null), "none");
    }

    /** X14: two servers never share a stored emulator file; one server's home and away addresses do. */
    public static void testTwoServersNeverShareAStoredCore() throws Exception {
        String a = CoreCache.key(new URL("http://192.168.0.10:7777/assets/core.js"), "s1");
        T.no(a.equals(CoreCache.key(new URL("http://192.168.0.10:7777/assets/core.js"), "s2")), "another server, same path");
        T.eq(a, CoreCache.key(new URL("http://romm.example.com/assets/core.js"), "s1"), "the same server's other address");
    }
}
