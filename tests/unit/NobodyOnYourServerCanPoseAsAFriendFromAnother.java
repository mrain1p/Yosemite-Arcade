package com.yosemite.arcade;

/**
 * In your own server's hangout a connection's name is whatever its app wrote. A friend on another server is known in
 * the app as "name@host", and only Friends may deliver under such a name, from a connection that proved itself with
 * its key (review 2026-12-26, findings 3 and 7). The rule, FriendBook.claims: a hangout name that is the handle of a
 * friend, a former friend or a blocked person is not heard. The shape of a name decides nothing: someone on your
 * server whose RomM name has an @ in it is one of your server's people like any other.
 */
public class NobodyOnYourServerCanPoseAsAFriendFromAnother {
    private static FriendBook book() {
        FriendBook b = new FriendBook();
        for (String n : new String[]{"sam", "kim"}) {
            FriendBook.Friend f = new FriendBook.Friend();
            f.name = n;
            f.base = "https://arcade.example.org";
            f.key = "rmm_examplekeyexamplekey";
            f.mine = 7;
            f.dev = "dev-" + n;
            b.put(f);
        }
        b.block("eve@evil.example");
        return b;
    }

    public static void testAFriendsHandleInTheHangoutIsNotHeard() {
        FriendBook b = book();
        T.yes(b.claims("sam@arcade.example.org"), "a friend's handle");
        T.yes(b.claims("SAM@Arcade.Example.Org "), "whatever the case");
        T.yes(b.claims("eve@evil.example"), "a blocked one's: the block can't be got round from inside either");
    }

    public static void testAFormerFriendsHandleStaysTheirs() {
        FriendBook b = book();
        b.remove("kim@arcade.example.org");
        T.no(b.isFriend("kim@arcade.example.org"), "no friend any more");
        T.yes(b.claims("kim@arcade.example.org"), "but the name their old messages stand under is still nobody else's");
        T.yes(FriendBook.from(b.json()).claims("kim@arcade.example.org"), "kept across restarts");
        FriendBook.Friend f = new FriendBook.Friend();
        f.name = "kim";
        f.base = "https://arcade.example.org";
        f.key = "rmm_examplekeyexamplekey";
        f.dev = "dev-kim2";
        b.put(f);
        T.yes(b.isFriend("kim@arcade.example.org"), "added again: a friend");
    }

    public static void testSomeoneHereWithAnAtInTheirNameIsOneOfYours() {
        FriendBook b = book();
        T.no(b.isFriend("jo@home"), "not an outside friend: sent through the server's hangout like anyone");
        T.no(b.claims("jo@home"), "and heard there");
        T.no(b.claims("jo@example.com"), "an e-mail address as a RomM name too");
        T.no(new FriendBook().claims("sam@arcade.example.org"), "with no friends at all nothing is dropped");
        T.no(b.claims("sam"), "a plain name");
        T.no(b.claims(null), "nobody");
    }

    public static void testOnlyOnesOnTheListAreSentToAsFriends() {
        FriendBook b = book();
        T.yes(b.isFriend("sam@arcade.example.org"), "on the list");
        T.no(b.isFriend("eve@evil.example"), "blocked is not a friend");
        T.no(b.isFriend("sam"), "the person of that name here is someone else");
    }

    /** The hangout asks before it lists a name or hears a message, and nothing else delivers a handle. */
    public static void testTheHangoutAsks() throws Exception {
        String h = new String(java.nio.file.Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/Hangout.java").toPath()), "UTF-8");
        T.yes(h.contains("!Friends.claims(n)) inRoom.put(k, n)"), "a claimed name is not listed among the room's people");
        T.yes(h.contains("if (listedAs != null && Friends.claims(listedAs)) return;"), "and nothing from it is heard");
        String f = new String(java.nio.file.Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/Friends.java").toPath()), "UTF-8");
        T.yes(f.contains("static boolean is(String name) { return name != null && kept.book.isFriend(name); }"), "a friend is one on the list, not a name's shape");
    }
}
