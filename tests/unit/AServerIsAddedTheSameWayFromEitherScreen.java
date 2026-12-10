package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * ServerForm.decide: the first-run screen and Settings' Add a server decide what saving typed addresses means one
 * way. Review 2026-12-08 (SI-C1): two copies had drifted apart; first run refused a server whose away address didn't
 * answer from home, the form saved it; the form asked "Same server?" where first run didn't, and the other way round.
 */
public final class AServerIsAddedTheSameWayFromEitherScreen {

    private static final String HOME = "http://192.168.0.10:7777", AWAY = "https://romm.example.com";

    private static ServerForm.Result answers(String base, String fingerprint) {
        ServerForm.Result r = new ServerForm.Result();
        r.typed = base;
        r.base = base;
        r.version = "4.2.1";
        r.fingerprint = fingerprint;
        return r;
    }

    private static ServerForm.Result silent(String typed) {
        ServerForm.Result r = new ServerForm.Result();
        r.typed = typed;
        r.error = "Nothing answered at that address.";
        return r;
    }

    private static Store.Server saved(String local, String remote, String fingerprint) {
        Store.Server s = new Store.Server();
        s.id = "s1";
        s.name = "Yosemite";
        s.local = local;
        s.remote = remote;
        s.fingerprint = fingerprint;
        return s;
    }

    private static final List<Store.Server> NONE_SAVED = new ArrayList<>();

    public static void testTwoDifferentServersAreRefused() {
        ServerForm.Decision d = ServerForm.decide(answers(HOME, "a"), answers(AWAY, "b"), NONE_SAVED, true);
        T.eq(ServerForm.CLASH, d.kind, "adding");
        T.eq(ServerForm.CLASH, ServerForm.decide(answers(HOME, "a"), answers(AWAY, "b"), NONE_SAVED, false).kind, "editing too");
    }

    public static void testNeitherAnsweringIsRefusedWhenAdding() {
        T.eq(ServerForm.NONE, ServerForm.decide(silent(HOME), null, NONE_SAVED, true).kind, "nothing to tell it's RomM");
        T.eq(ServerForm.NONE, ServerForm.decide(silent(HOME), silent(AWAY), NONE_SAVED, false).kind, "an edit asks (the screen's choice)");
    }

    /** At home the away address often can't be reached from inside: the home one answering is enough. */
    public static void testOneAnsweringIsEnoughTheOtherIsSavedAsTyped() {
        ServerForm.Decision d = ServerForm.decide(answers(HOME, "a"), silent(AWAY), NONE_SAVED, true);
        T.eq(ServerForm.SAVE, d.kind, "saved");
        T.eq(HOME, d.local, "where RomM answered");
        T.eq(AWAY, d.remote, "as typed, tried again later");
        T.eq("a", d.fingerprint, "the mark of the one that answered");
    }

    /** "Already saved" is by address in one spelling: https://x:443 is https://x. */
    public static void testAServerAlreadySavedIsUsedHoweverItsAddressIsSpelled() {
        List<Store.Server> have = Arrays.asList(saved(null, "https://Romm.Example.com:443", "a"));
        ServerForm.Decision d = ServerForm.decide(null, answers(AWAY, "a"), have, true);
        T.eq(ServerForm.KNOWN, d.kind, "known");
        T.eq("s1", d.server.id, "that one");
        T.yes(Store.byAddress(have, "https://romm.example.com/") != null, "Store.byAddress the same way");
        T.yes(Store.byAddress(have, "http://romm.example.com") == null, "another scheme is another address");
    }

    public static void testTheSameRomMAtAnotherAddressIsAsked() {
        List<Store.Server> have = Arrays.asList(saved(null, AWAY, "a"));
        ServerForm.Decision d = ServerForm.decide(answers(HOME, "a"), null, have, true);
        T.eq(ServerForm.SAME, d.kind, "asked");
        T.yes(ServerForm.adds(d), "its home address would be added");
        List<Store.Server> full = Arrays.asList(saved("http://192.168.0.11:7777", AWAY, "a"));
        ServerForm.Decision e = ServerForm.decide(answers(HOME, "a"), null, full, true);
        T.eq(ServerForm.SAME, e.kind, "still asked: the mark isn't certain");
        T.no(ServerForm.adds(e), "nothing to add: Use it, or save another");
    }

    public static void testANewServer() {
        List<Store.Server> have = Arrays.asList(saved(null, "https://other.example.com", "z"));
        ServerForm.Decision d = ServerForm.decide(answers(HOME, "a"), answers(AWAY, "a"), have, true);
        T.eq(ServerForm.SAVE, d.kind, "new");
        T.eq(HOME, d.local, "home");
        T.eq(AWAY, d.remote, "away");
    }

    /** What an address is saved as when RomM didn't answer there: always with a scheme. */
    public static void testATypedAddressAlwaysGetsAScheme() {
        T.eq("https://romm.example.com", ServerForm.address("romm.example.com", "https://"), "the switch's");
        T.eq("http://192.168.0.10:7777", ServerForm.address("HTTP://192.168.0.10:7777/", "https://"), "a typed one wins");
        T.eq("http://192.168.0.10:7777", ServerForm.address("192.168.0.10:7777", null), "none: the first tried, http at home");
        T.eq("https://romm.example.com", ServerForm.address("romm.example.com", null), "none: https on the internet");
        T.eq(null, ServerForm.address("  ", null), "nothing typed");
        T.eq(null, ServerForm.saved(null), "not filled in");
    }

    /** An internet address typed in the home field, the away one empty: it is saved as the away address (invite plan A1). */
    public static void testAnInternetAddressTypedAsHomeIsTheAwayOne() {
        ServerForm.Decision d = ServerForm.decide(answers(AWAY, "a"), null, NONE_SAVED, true);
        T.eq(ServerForm.SAVE, d.kind, "saved");
        T.eq(null, d.local, "no home address");
        T.eq(AWAY, d.remote, "the away address");
        T.eq(AWAY, ServerForm.decide(answers(AWAY, "a"), null, NONE_SAVED, false).local, "an edit keeps what was typed where");
    }

    /** An invite to a server saved here by its home address only: asked, never merged by itself; Add to it keeps its profiles. */
    public static void testAnInviteToAHomeOnlyCopyIsAskedAbout() {
        Store.Server homeOnly = saved(HOME, null, "a");
        List<Store.Server> one = new ArrayList<>(Arrays.asList(homeOnly));
        ServerForm.Decision d = ServerForm.decide(null, answers(AWAY, "a"), one, true);
        T.eq(ServerForm.SAME, d.kind, "the same RomM by its answer: asked");
        T.eq(null, homeOnly.remote, "with no answer from the person, its away address stays empty");
        T.yes(ServerForm.adds(d), "Add to it would give it the away address");
    }

    /** An invite to a server saved here under that very address: used as it is, not renamed. */
    public static void testAnInviteToASavedServerUsesIt() {
        Store.Server both = saved(HOME, AWAY, "a");
        ServerForm.Decision d = ServerForm.decide(null, answers(AWAY, "a"), new ArrayList<>(Arrays.asList(both)), true);
        T.eq(ServerForm.KNOWN, d.kind, "known");
        T.eq(both, d.server, "that server");
    }
}
