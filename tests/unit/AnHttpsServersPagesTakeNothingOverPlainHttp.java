package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Review 2026-12-24 (finding 8): on an https RomM address the website view still let pictures and media inside a
 * page come over plain http, where someone on the network path can watch or swap them. An https address in use
 * allows none (PageSite.https); a plain-http server keeps the mode it had.
 */
public final class AnHttpsServersPagesTakeNothingOverPlainHttp {

    private static Store.Server server(String local, String remote) {
        Store.Server s = new Store.Server();
        s.id = "s1";
        s.name = "Home";
        s.local = local;
        s.remote = remote;
        return s;
    }

    private static Romm.Probe sentOnTo(String base) {
        Romm.Probe p = new Romm.Probe();
        p.base = base;
        return p;
    }

    public static void testTheAddressInUseDecides() {
        Store.Server s = server("http://192.168.0.10:7777", "https://romm.example.com");
        T.yes(new PageSite(s, "https://romm.example.com", null).https(), "away, https");
        T.yes(new PageSite(s, "HTTPS://romm.example.com/", null).https(), "however it is spelt");
        T.no(new PageSite(s, "http://192.168.0.10:7777", null).https(), "home, plain http: as before");
        T.no(new PageSite(s, "192.168.0.10:7777", null).https(), "an address saved without its scheme is plain http");
        T.no(new PageSite(s, null, null).https(), "no address in use");
    }

    public static void testAnAddressSentOnToHttpsCountsAsHttps() {
        Store.Server s = server("http://romm.example.com", null);
        T.yes(new PageSite(s, "http://romm.example.com", sentOnTo("https://romm.example.com")).https(), "its pages load over https");
        T.no(new PageSite(s, "http://romm.example.com", sentOnTo("http://romm.example.com")).https(), "not sent on: plain http");
    }

    public static void testTheWebsiteViewAsksItWhenItIsBuilt() throws Exception {
        String s = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/MainActivity.java").toPath()),
                StandardCharsets.UTF_8);
        int at = s.indexOf("private void buildWebView() {");
        String body = s.substring(at, s.indexOf("\n    }", at));
        T.yes(body.contains("built.https() ? WebSettings.MIXED_CONTENT_NEVER_ALLOW"), "https: nothing over plain http");
        T.yes(body.contains(": WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE"), "plain http: the mode it had");
        int n = 0;
        for (int i = s.indexOf("setMixedContentMode("); i >= 0; i = s.indexOf("setMixedContentMode(", i + 1)) n++;
        T.eq(1, n, "set in one place");
    }
}
