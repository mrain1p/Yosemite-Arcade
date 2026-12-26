package com.yosemite.arcade;

/**
 * FriendBook: one person's friends on other servers, kept on the device. Removing takes one off, blocking also
 * remembers who (server and name) for good; what friends see of you is decided by the app that sends it.
 */
public class AFriendIsKeptUntilRemovedAndABlockedOneNeverComesBack {
    private static FriendBook.Friend friend(String name, String base, String dev) {
        FriendBook.Friend f = new FriendBook.Friend();
        f.name = name;
        f.base = base;
        f.key = "rmm_examplekeyexamplekey";
        f.mine = 7;
        f.dev = dev;
        return f;
    }

    public static void testWhatIsKeptComesBackTheSame() {
        FriendBook b = new FriendBook();
        b.put(friend("sam", "https://arcade.example.org", "dev-1"));
        b.put(friend("kim", "http://192.168.0.20:8080", "dev-2"));
        b.setSee(FriendBook.SEE_PLAYING);
        b.block("eve@evil.example");
        FriendBook r = FriendBook.from(b.json());
        T.eq((Object) 2, (Object) r.all().size(), "two friends");
        T.eq("sam@arcade.example.org", r.all().get(0).handle(), "first");
        T.eq("rmm_examplekeyexamplekey", r.byHandle("SAM@arcade.example.org").key, "the key, found whatever the case");
        T.eq((Object) 7L, (Object) r.byHandle("sam@arcade.example.org").mine, "my key's number there");
        T.eq((Object) FriendBook.SEE_PLAYING, (Object) r.see(), "the setting");
        T.yes(r.isBlocked("Eve@evil.example"), "the blocked one");
    }

    public static void testNothingKeptIsAnEmptyListAndOnlineOnly() {
        for (String s : new String[]{null, "", "not json", "{}"}) {
            FriendBook b = FriendBook.from(s);
            T.yes(b.none(), "no friends from " + s);
            T.eq((Object) FriendBook.SEE_ONLINE, (Object) b.see(), "the default: Online only");
        }
    }

    public static void testTwoSamsOnTwoServersAreTwoPeople() {
        FriendBook b = new FriendBook();
        b.put(friend("sam", "https://arcade.example.org", "dev-1"));
        b.put(friend("sam", "https://games.example.net", "dev-2"));
        T.eq((Object) 2, (Object) b.all().size(), "two");
        FriendBook.Friend old = b.put(friend("sam", "https://arcade.example.org", "dev-3"));
        T.eq("dev-1", old.dev, "added again: the old one is handed back (its keys are deleted)");
        T.eq((Object) 2, (Object) b.all().size(), "still two");
    }

    public static void testAKeyIsAFriendsOnlyWhileTheyAreOnTheList() {
        FriendBook b = new FriendBook();
        b.put(friend("sam", "https://arcade.example.org", "dev-1"));
        T.eq("sam", b.byDev("dev-1").name, "known by the device RomM files the key under");
        T.eq(null, b.byDev("dev-9"), "someone else's key");
        T.eq(null, b.byDev(""), "no device");
        b.remove("sam@arcade.example.org");
        T.eq(null, b.byDev("dev-1"), "removed: their key is nobody's, whatever RomM still lists");
        T.no(b.isBlocked("sam@arcade.example.org"), "removed is not blocked");
    }

    public static void testABlockedPersonStaysBlockedUntilUnblocked() {
        FriendBook b = new FriendBook();
        b.put(friend("sam", "https://arcade.example.org", "dev-1"));
        T.eq("sam", b.block("sam@arcade.example.org").name, "off the list");
        T.yes(b.none(), "gone");
        T.yes(FriendBook.from(b.json()).isBlocked("sam@arcade.example.org"), "kept");
        b.block("sam@arcade.example.org");
        T.eq((Object) 1, (Object) b.blocked().size(), "once");
        b.unblock("SAM@arcade.example.org");
        T.no(b.isBlocked("sam@arcade.example.org"), "unblocked");
    }

    public static void testTheAppDecidesWhatItTellsFriends() throws Exception {
        T.yes(FriendBook.hello(FriendBook.SEE_PLAYING, "Mario Kart").getBoolean("on"), "on");
        T.eq("Mario Kart", FriendBook.hello(FriendBook.SEE_PLAYING, "Mario Kart").optString("game"), "and the game");
        T.yes(FriendBook.hello(FriendBook.SEE_ONLINE, "Mario Kart").getBoolean("on"), "online only: on");
        T.no(FriendBook.hello(FriendBook.SEE_ONLINE, "Mario Kart").has("game"), "online only never sends the game's name");
        T.no(FriendBook.hello(FriendBook.SEE_NOTHING, "Mario Kart").getBoolean("on"), "appear offline: off");
        T.no(FriendBook.hello(FriendBook.SEE_NOTHING, "Mario Kart").has("game"), "and no game");
        T.eq((Object) FriendBook.SEE_ONLINE, (Object) FriendBook.from("{\"see\":9}").see(), "a setting that is none: Online only");
    }

    public static void testWhatARowSays() {
        T.eq("Other server", FriendBook.OTHER, "the mark");
        T.eq("Offline", FriendBook.line(false, "Mario Kart"), "off (an old game name is not shown)");
        T.eq("Online", FriendBook.line(true, ""), "on");
        T.eq("Playing Mario Kart", FriendBook.line(true, "Mario Kart"), "playing");
    }
}
