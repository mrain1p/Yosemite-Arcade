package com.yosemite.arcade;

/**
 * Review S6: the server's mark (version and console folders) was written only when the server was saved, so after a
 * RomM update an away address saved unchecked ("Save anyway") was refused for good. It is now kept up to date from
 * an answer at an address the server is sure of, never from the unsure address itself.
 */
public final class AServersMarkIsKeptUpToDate {

    private static final String HOME = "https://romm.home.example", AWAY = "https://romm.away.example";

    private static Store.Server server() {
        Store.Server s = new Store.Server();
        s.id = "s1";
        s.local = HOME;
        s.remote = AWAY;
        s.fingerprint = "5.4.1|gba,snes";
        s.unsure.add(Romm.origin(AWAY));
        return s;
    }

    private static Romm.Probe romm(String fp) {
        Romm.Probe p = new Romm.Probe();
        p.isRomm = true;
        p.fingerprint = fp;
        return p;
    }

    public static void testANewMarkFromItsOwnAddressIsKept() {
        Store.Server s = server();
        T.eq("5.5.0|gba,snes", s.markToLearn(HOME, romm("5.5.0|gba,snes")), "after a RomM update");
        T.eq(null, s.markToLearn(HOME, romm("5.4.1|gba,snes")), "the same mark: nothing to keep");
        T.eq(null, s.markToLearn(HOME, romm("")), "no mark in the answer");
    }

    public static void testTheUnsureAddressNeverSetsItsOwnMark() {
        Store.Server s = server();
        T.eq(null, s.markToLearn(AWAY, romm("5.5.0|gba,snes")), "an unchecked address can't vouch for itself");
        T.eq(null, s.markToLearn("https://elsewhere.example", romm("5.5.0|gba,snes")), "an address that isn't this server's");
    }

    public static void testOnceKeptTheUnsureAddressIsKnownAgain() {
        Store.Server s = server();
        T.no(s.answersAs(AWAY, romm("5.5.0|gba,snes")), "before: the old mark refuses it");
        s.fingerprint = s.markToLearn(HOME, romm("5.5.0|gba,snes"));
        T.yes(s.answersAs(AWAY, romm("5.5.0|gba,snes")), "after: it answers as this server");
    }
}
