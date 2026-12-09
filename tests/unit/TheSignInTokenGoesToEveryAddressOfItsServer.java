package com.yosemite.arcade;

/**
 * Romm.origin / Auth.redirected: the token goes to a server's addresses however they are spelled, and to the address
 * RomM really answered on when one of them moved the app on (http -> https of the same name), never anywhere else.
 * Incident (0.27.17, 2026-12-06): an away address saved as http is redirected to https, and the token stopped
 * going there; with a website sign-in whose CSRF pair didn't match, every stream start got 403.
 */
public final class TheSignInTokenGoesToEveryAddressOfItsServer {

    public static void testOneSpellingPerOrigin() {
        T.eq("https://romm.example.com", Romm.origin("https://romm.example.com"), "plain");
        T.eq("https://romm.example.com", Romm.origin("https://Romm.Example.com:443/api/roms?x=1"), "case, own port, path");
        T.eq("http://192.168.0.10:8080", Romm.origin("http://192.168.0.10:8080/"), "a real port stays");
        T.eq("http://192.168.0.10", Romm.origin("HTTP://192.168.0.10:80"), "http's own port goes");
        T.eq("https://romm.example.com", Romm.origin("wss://romm.example.com/ws/socket.io"), "a websocket counts as its web address");
        T.eq(null, Romm.origin("romm.example.com"), "no scheme is no address");
        T.eq(null, Romm.origin(null), "nothing");
    }

    public static void testARedirectToTheSameNameCounts() {
        T.eq("https://romm.example.com", Auth.redirected("https://romm.example.com", "http://192.168.0.10:8080", "http://romm.example.com"), "http -> https");
        T.eq("http://192.168.0.10:8090", Auth.redirected("http://192.168.0.10:8090", "http://192.168.0.10:8080", null), "another port");
    }

    public static void testAnotherHostNeverCounts() {
        T.eq(null, Auth.redirected("https://elsewhere.example.net", "http://192.168.0.10:8080", "http://romm.example.com"), "another host");
        T.eq(null, Auth.redirected("https://romm.example.com.evil.example", null, "https://romm.example.com"), "a longer name");
    }

    public static void testAnAddressAlreadyKnownIsNotARedirect() {
        T.eq(null, Auth.redirected("https://romm.example.com:443", null, "https://romm.example.com"), "the same address spelled otherwise");
    }
}
