package com.yosemite.arcade;

import java.util.Map;
import java.util.TreeMap;

/**
 * RomM 5.6 names its consoles only to who is signed in (seen on 5.6.0-alpha.1, 2027-01-02). The app told its own server
 * at a home address by them, so after that update the home address was refused, and every 5.6 server had the same
 * mark as every other. Now the server's own covers tell it (Witness), and no consoles make no mark.
 */
public final class ARommThatHidesItsConsolesIsKnownByItsCovers {

    private static final String HOME = "http://192.168.1.20:8080", AWAY = "https://romm.example.com";

    private static Store.Server server(boolean coversKnown) {
        Store.Server s = new Store.Server();
        s.id = "s1";
        s.local = HOME;
        s.remote = AWAY;
        s.fingerprint = "5.5.2|1a2b";
        for (String c : new String[]{"gba", "n64", "nes"}) s.consoles.add(c);
        if (coversKnown) s.covers.put("/assets/romm/resources/roms/1/1/cover/small.png", "aa");
        return s;
    }

    private static Romm.Probe hidden(String... seenAs) {
        Romm.Probe p = new Romm.Probe();
        p.isRomm = true;
        p.version = "5.6.0";
        p.hidden = true;
        for (String id : seenAs) p.seenAs.add(id);
        return p;
    }

    public static void testTheHomeAddressAfterTheUpdate() {
        T.yes(server(true).answersAs(HOME, hidden("s1")), "its own covers are there");
        T.no(server(true).answersAs(HOME, hidden()), "another RomM 5.6 at the same address on another Wi-Fi");
        T.no(server(true).answersAs(HOME, hidden("s2")), "another saved server");
        T.yes(server(false).answersAs(HOME, hidden()), "no covers known yet: it passes, and teaches them");
    }

    public static void testAnAddressSavedUncheckedNeedsTheCovers() {
        Store.Server s = server(true);
        s.unsure.add(Romm.origin(AWAY));
        T.yes(s.answersAs(AWAY, hidden("s1")), "the same RomM answers there");
        T.no(s.answersAs(AWAY, hidden()), "another one does");
        Store.Server none = server(false);
        none.unsure.add(Romm.origin(AWAY));
        T.no(none.answersAs(AWAY, hidden()), "no covers known: it can't tell, so no");
    }

    public static void testTwoHiddenServersAreNotTakenForEachOther() {
        Store.Server other = server(true);
        other.id = "s2";
        other.fingerprint = "";
        java.util.List<Store.Server> saved = java.util.Arrays.asList(server(true), other);
        T.eq(null, Store.byAnswer(saved, hidden()), "no mark and no covers: a new server");
        T.eq("s2", Store.byAnswer(saved, hidden("s2")).id, "known by its covers");
    }

    public static void testWhichVersionsHideThem() {
        T.no(Romm.hidesConsoles("5.4.1"), "5.4.1");
        T.no(Romm.hidesConsoles("5.5.2"), "5.5.2");
        T.yes(Romm.hidesConsoles("5.6.0-alpha.1"), "5.6.0-alpha.1");
        T.yes(Romm.hidesConsoles("5.10.0"), "5.10");
        T.yes(Romm.hidesConsoles("6.0.0"), "6.0");
        T.yes(Romm.hidesConsoles("development"), "a development build");
    }

    public static void testTwoCoversMustMatch() {
        final Map<String, String> known = new TreeMap<>(), there = new TreeMap<>();
        for (String k : new String[]{"a", "b", "c", "d", "e"}) known.put(k, "sha-" + k);
        T.no(Witness.matches(known, there::get), "none of them there");
        there.put("a", "sha-a");
        T.no(Witness.matches(known, there::get), "one is not enough");
        there.put("b", "another picture");
        T.no(Witness.matches(known, there::get), "another picture at the same path doesn't count");
        there.put("e", "sha-e");
        T.yes(Witness.matches(known, there::get), "two are, though covers were changed since");
        T.no(Witness.matches(new TreeMap<String, String>(), there::get), "none known");
    }

    public static void testACoversPath() {
        T.eq("/assets/romm/resources/roms/2/3/cover/small.png", Witness.path("/assets/romm/resources/roms/2/3/cover/small.png?ts=2027-01-02 08:58:48"), "as RomM names it");
        T.eq("/assets/romm/resources/roms/2/3/cover/small.png", Witness.path("roms/2/3/cover/small.png"), "the older short form");
        T.eq(null, Witness.path("https://elsewhere.example/a.png"), "never another address");
        T.eq(null, Witness.path(""), "no cover");
    }
}
