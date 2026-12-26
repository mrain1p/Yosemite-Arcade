package com.yosemite.arcade;

/**
 * Prefs: the registry of where settings are kept. Reset empties every file, a removed server takes every key kept
 * under its id (and no other server's), and a person's own settings keep their type when they move between the
 * device and their profile (review 2026-12-08: ST-C1, ST-D2, ST-D9).
 */
public final class EachSettingHasOneOwner {

    public static void testResetKnowsEveryFile() {
        java.util.List<String> f = java.util.Arrays.asList(Prefs.FILES);
        for (String n : new String[]{"arcade", "game_counts", "played_per_console", "party", "outbox", "setup_tips", "friends"})
            T.yes(f.contains(n), n + " is emptied by Reset");
    }

    public static void testARemovedServerTakesItsOwnKeysOnly() {
        String id = "abc";
        for (String k : new String[]{"token_abc", "profiles_abc", "hostSlot.abc", "hiddenPeople.abc",
                "streamServerSettings.abc", "disc.abc.dana.12", "claim.abc.dana"})
            T.yes(Prefs.serverKey(k, id), k + " goes with the server");
        for (String k : new String[]{"token_abcd", "profiles_abcd", "disc.abcd.dana.12", "claim.abcd.x",
                "hiddenPeople.abcd", "servers", "active", "hidden", "debug"})
            T.no(Prefs.serverKey(k, id), k + " stays");
    }

    public static void testAPersonsSettingsKeepTheirType() {
        boolean seen = false;
        for (Prefs.Key k : Prefs.PERSON) {
            if (k.name.equals("togetherSeen")) { seen = true; T.yes(k.type == Prefs.Type.LONG, "the inbox mark is a long, as TogetherData writes it"); }
            if (k.name.equals("hidden")) T.yes(k.type == Prefs.Type.BOOL, "Visibility is a switch");
        }
        T.yes(seen, "the inbox mark is one of the person's own");
    }
}
