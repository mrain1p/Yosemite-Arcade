package com.yosemite.arcade;

/**
 * A home address is a private one (192.168.1.20:8080), and the same address on another Wi-Fi (a cafe's, a
 * friend's) can be anyone's. Phase 5 X2 (2026-12-16): any RomM answering at a sure home address was taken as this
 * server and sent its sign-in, on whatever network the device was. Now an address on a local network, or any plain
 * http one, is this server only when RomM answers there with most of the consoles this server last had.
 */
public final class AHomeAddressIsThisServerOnlyWithItsConsoles {

    private static final String HOME = "http://192.168.1.20:8080", AWAY = "https://romm.example.com";

    private static Store.Server server(String... consoles) {
        Store.Server s = new Store.Server();
        s.id = "s1";
        s.name = "Home";
        s.local = HOME;
        s.remote = AWAY;
        for (String c : consoles) s.consoles.add(c);
        return s;
    }

    private static Romm.Probe romm(String... consoles) {
        Romm.Probe p = new Romm.Probe();
        p.isRomm = true;
        p.version = "4.5.0";
        for (String c : consoles) p.consoles.add(c);
        return p;
    }

    public static void testAnotherRommAtTheSameHomeAddress() {
        Store.Server s = server("gba", "n64", "nes", "psx", "snes");
        T.no(s.answersAs(HOME, romm("genesis", "nes")), "someone else's RomM on another network");
        T.no(s.answersAs(HOME, romm()), "a RomM with no consoles");
    }

    public static void testThisServerAfterAnUpdateOrANewConsole() {
        Store.Server s = server("gba", "n64", "nes", "psx", "snes");
        T.yes(s.answersAs(HOME, romm("gba", "n64", "nes", "psx", "snes")), "the same consoles");
        T.yes(s.answersAs(HOME, romm("gba", "n64", "nes", "psx", "snes", "saturn")), "a console added");
        T.yes(s.answersAs(HOME, romm("gba", "n64", "nes", "psx")), "one of five removed (7 in 10 kept)");
        T.no(s.answersAs(HOME, romm("gba", "n64", "nes")), "two of five removed is not enough to tell");
    }

    public static void testAServerSavedBeforeThisCheck() {
        T.yes(server().answersAs(HOME, romm("gba")), "nothing known yet: it passes, and teaches its consoles");
    }

    public static void testAnHttpsInternetAddressHasItsCertificate() {
        Store.Server s = server("gba", "n64", "nes");
        T.yes(s.answersAs(AWAY, romm("psx")), "an https internet address is not checked by its consoles");
        T.no(Store.Server.checkedByConsoles(AWAY), "https on the internet");
        T.yes(Store.Server.checkedByConsoles(HOME), "a private address");
        T.yes(Store.Server.checkedByConsoles("http://romm.example.com"), "plain http on the internet");
        T.yes(Store.Server.checkedByConsoles("https://nas.local"), "https on a local name");
    }

    public static void testNoRommIsNeverThisServer() {
        Romm.Probe nothing = new Romm.Probe();
        T.no(server().answersAs(HOME, nothing), "nothing answered");
        T.no(server().answersAs(HOME, null), "not asked");
    }
}
