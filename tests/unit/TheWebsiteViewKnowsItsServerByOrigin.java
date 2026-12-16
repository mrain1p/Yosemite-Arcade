package com.yosemite.arcade;

/**
 * The website view asks "is this address my server?" in one place (PageSite), from one list: the server's own origins
 * (Auth.origins), the address in use and where its check was sent on to. Review 2026-12-08 (WL-C7): it was written
 * seven times, some by host name, some by origin; the page layer went to fewer origins than the bridge trusted.
 */
public final class TheWebsiteViewKnowsItsServerByOrigin {

    private static Store.Server server(String local, String remote) {
        Store.Server s = new Store.Server();
        s.id = "s1";
        s.name = "Home";
        s.local = local;
        s.remote = remote;
        return s;
    }

    public static void testItsAddressesAndNothingElse() {
        PageSite site = new PageSite(server("http://192.168.0.10:7777", "https://romm.example.com"), "https://romm.example.com", null);
        T.yes(site.ours("http://192.168.0.10:7777/rom/1"), "home");
        T.yes(site.ours("https://ROMM.example.com:443/"), "away, one spelling");
        T.no(site.ours("http://192.168.0.10:8096/"), "another service on the same machine");
        T.no(site.ours("https://sso.example.com/authorize"), "a sign-on provider");
        T.no(site.ours(null), "no address");
        T.eq(2, site.origins().size(), "each origin once");
        T.eq("[https://romm.example.com]", site.httpsOrigins().toString(), "threaded cores: https only");
    }

    public static void testWhereItsCheckWasSentOn() {
        Romm.Probe p = new Romm.Probe();
        p.isRomm = true;
        p.base = "https://romm.example.com";
        PageSite site = new PageSite(server(null, "http://romm.example.com"), "http://romm.example.com", p);
        T.yes(site.ours("https://romm.example.com/rom/3"), "the https the http address went on to");
    }

    /**
     * Phase 5 X3 (2026-12-16): an address saved without having answered as this RomM is not the server's until it
     * does, so the page there gets no trust (no phone sign-in, no bridge kinds, no pictures): PageSite added the home
     * and away addresses back after Auth.origins had left the unsure one out.
     */
    public static void testAnAddressThatNeverAnsweredAsThisServerIsNotIt() {
        Store.Server s = server("http://192.168.0.10:7777", "https://romm-typo.example.com");
        s.fingerprint = "4.5.0|abc";
        s.unsure.add("https://romm-typo.example.com");
        Romm.Probe nobody = new Romm.Probe();
        nobody.base = "https://romm-typo.example.com";
        PageSite site = new PageSite(s, s.remote, nobody);
        T.no(site.ours("https://romm-typo.example.com/login"), "the unsure away address, which didn't answer");
        T.yes(site.ours("http://192.168.0.10:7777/"), "the home address it is sure of");
        Romm.Probe another = new Romm.Probe();
        another.isRomm = true; another.fingerprint = "4.5.0|zzz"; another.base = "https://romm-typo.example.com";
        T.no(new PageSite(s, s.remote, another).ours("https://romm-typo.example.com/login"), "another RomM answering there");
        Romm.Probe it = new Romm.Probe();
        it.isRomm = true; it.fingerprint = "4.5.0|abc"; it.base = "https://romm-typo.example.com";
        T.yes(new PageSite(s, s.remote, it).ours("https://romm-typo.example.com/login"), "this server's own mark there");
    }

    public static void testAnAddressSavedWithoutItsScheme() {
        Romm.Probe p = new Romm.Probe(); // (the website view opens an address only after it answered: X3)
        p.isRomm = true;
        p.base = "http://192.168.0.10:7777";
        PageSite site = new PageSite(server("192.168.0.10:7777", null), "http://192.168.0.10:7777", p);
        T.yes(site.ours("http://192.168.0.10:7777/"), "read as http");
        T.eq(null, site.other("http://192.168.0.10:7777"), "no away address to go to");
    }

    public static void testTheOtherAddress() {
        Store.Server s = server("http://192.168.0.10:7777", "https://romm.example.com");
        PageSite site = new PageSite(s, s.local, null);
        T.eq("https://romm.example.com", site.other("http://192.168.0.10:7777/rom/1"), "home -> away");
        T.eq("http://192.168.0.10:7777", site.other("https://romm.example.com/"), "away -> home");
        T.eq(null, site.other("https://sso.example.com/"), "not its address");
    }

    public static void testAProvidersPageIsElsewhere() {
        PageSite site = new PageSite(server(null, "https://romm.example.com"), "https://romm.example.com", null);
        T.yes(site.elsewhere("https://sso.example.com/authorize"), "the provider");
        T.no(site.elsewhere("https://romm.example.com/login"), "RomM's own sign-in");
        T.no(site.elsewhere("about:blank"), "no page");
        T.no(new PageSite(server(null, "https://romm.example.com"), null, null).elsewhere("https://sso.example.com/"),
                "no address in use yet");
    }

    public static void testTheSameServerAtTheSameAddresses() {
        Store.Server s = server("http://192.168.0.10:7777", "https://romm.example.com");
        PageSite site = new PageSite(s, s.remote, null);
        T.yes(site.same(server("http://192.168.0.10:7777", "https://romm.example.com")), "the same");
        T.no(site.same(server("http://192.168.0.10:7777", "https://other.example.com")), "its away address changed");
        T.no(site.same(null), "no server");
    }

    public static void testRoutesTheLibraryOpens() {
        T.eq("/rom/12", PageRoutes.libraryPage("/rom/12/ejs?arcadeplay=1"), "Back from the game page returns to the library");
        T.eq("/search", PageRoutes.libraryPage("/search/"), "a last slash");
        T.eq("https://romm.example.com/rom/12", PageRoutes.reloadable("https://romm.example.com/rom/12/ejs"),
                "a player page is reloaded as its game's page");
        T.eq("https://romm.example.com/search", PageRoutes.reloadable("https://romm.example.com/search"), "any other as it is");
        T.eq("/rom/7", PageRoutes.gamePageOfPlayer("/rom/7/ejs"), "toobig's player path");
        T.eq(null, PageRoutes.gamePageOfPlayer("/rom/7/../../x"), "anything else is no player");
    }
}
