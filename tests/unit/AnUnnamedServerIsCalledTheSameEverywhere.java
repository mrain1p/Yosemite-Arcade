package com.yosemite.arcade;

/**
 * Store.Server decides "unnamed" once: no name, a blank one, or just an address. A title says "RomM", a sentence
 * says "your server", and a real name is shown trimmed in both.
 * Incident (review 2, 2026-12-06): four screens worked it out themselves; the Games screen read a blank name as a
 * name and showed "Games stream from ." while Settings said "RomM".
 */
public final class AnUnnamedServerIsCalledTheSameEverywhere {

    private static Store.Server named(String name) {
        Store.Server s = new Store.Server();
        s.name = name;
        return s;
    }

    public static void testNoNameIsUnnamed() {
        T.yes(named(null).unnamed(), "null name");
        T.eq("RomM", named(null).displayName(), "title");
        T.eq("your server", named(null).inSentence(), "sentence");
    }

    public static void testBlankIsUnnamed() {
        T.yes(named("").unnamed(), "empty name");
        T.yes(named("   ").unnamed(), "spaces only");
        T.eq("your server", named("").inSentence(), "empty in a sentence");
        T.eq("RomM", named("   ").displayName(), "spaces as a title");
    }

    public static void testAnAddressIsNotAName() {
        T.yes(named("192.168.0.10:8080").unnamed(), "address with a port");
        T.eq("your server", named(" 192.168.0.10 ").inSentence(), "address with spaces");
    }

    public static void testARealNameIsTrimmed() {
        T.no(named(" Yosemite ").unnamed(), "a real name");
        T.eq("Yosemite", named(" Yosemite ").displayName(), "title trimmed");
        T.eq("Yosemite", named(" Yosemite ").inSentence(), "sentence trimmed");
    }

    public static void testNoServerReadsAsYourServer() {
        T.eq("your server", Store.Server.inSentence(null), "no server at all");
    }
}
