package com.yosemite.arcade;

/**
 * Removing a person under Who's playing, or signing out, gives back the keys their friends on other servers handed
 * this device, and forgets their friend list here. Review 2026-12-26 (13): only removing the whole server did; the
 * keys stayed on the device and went on opening the friends' servers.
 */
public class APersonTakenOffTheDeviceGivesTheirFriendKeysBack {
    public static void testAListIsKeptPerServerAndPersonInAnyCase() {
        T.eq("s1|sam", Friends.keptUnder("s1", "Sam"), "one list per person on a server");
    }

    public static void testRemovingAPersonGivesThemBack() {
        String remove = Src.part(Src.read("Profiles.java"), "static void remove(Activity a, String profileId)", "\n    }\n");
        T.yes(Src.before(remove, "Friends.leaving(a, s.id, gone.name)", "synchronized (LOCK)"), "before the person is taken off the list");
    }

    public static void testSigningOutGivesThemBackWhileTheRoomIsStillTheirs() {
        String out = Src.part(Src.read("SettingsProfile.java"), "if (Who.stillInGame(a, \"sign out\")) return;", "Toasts.show");
        T.yes(Src.before(out, "Profiles.friendsOfActiveGo(a)", "Auth.signOut(a)"), "before the sign-in ends");
        T.yes(Src.before(out, "Profiles.friendsOfActiveGo(a)", "Who.person(true)"), "and before the room that tells the friends closes");
    }

    public static void testTheListItselfGoes() {
        String leaving = Src.part(Src.read("Friends.java"), "static void leaving(Context c, final String serverId, String name)", "\n    }\n");
        T.yes(leaving.contains("Prefs.file(c, Prefs.FRIENDS).edit().remove(who)"), "nothing of it stays for the next person");
        T.yes(leaving.contains("dropMine(f.base, f.key, f.mine)"), "and each key is deleted on the friend's server");
    }
}
