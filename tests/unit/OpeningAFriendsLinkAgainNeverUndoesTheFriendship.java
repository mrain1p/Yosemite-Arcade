package com.yosemite.arcade;

/**
 * Someone on the list sends their link again and it is opened (and then cancelled, or it runs out). Before, the new
 * key was filed under the RomM device the friendship's working key lives under, and giving up deleted both: the
 * friendship ended on both sides (review 2026-12-26, finding 1). Now: one who is on the list is refused at once with
 * "already", before anything is made, and the keys under a device a friend is known by are never deleted by an add.
 */
public class OpeningAFriendsLinkAgainNeverUndoesTheFriendship {
    private static FriendBook book() {
        FriendBook b = new FriendBook();
        FriendBook.Friend f = new FriendBook.Friend();
        f.name = "sam";
        f.base = "https://arcade.example.org";
        f.key = "rmm_examplekeyexamplekey";
        f.mine = 7;
        f.dev = "dev-sam";
        b.put(f);
        return b;
    }

    public static void testOneOnTheListIsRefusedBeforeAnythingIsMade() {
        FriendBook b = book();
        T.eq("already", b.whyNot("sam@arcade.example.org", ""), "the link's maker's side: their real name is on my list");
        T.eq("already", b.whyNot("SAM@Arcade.Example.org", "dev-new"), "whatever the case");
        T.eq(null, b.whyNot("kim@arcade.example.org", "dev-new"), "someone new goes on");
        T.eq(null, b.whyNot("sam@other.example", "dev-new"), "the same name on another server is someone else");
    }

    public static void testAFriendsKeysAreNeverDeletedByAnAddThatGaveUp() {
        FriendBook b = book();
        T.no(b.spare("dev-sam"), "the device a friend's key is filed under");
        T.yes(b.spare("dev-new"), "one made for the add alone");
        T.no(b.spare(""), "none was made");
        b.remove("sam@arcade.example.org");
        T.yes(b.spare("dev-sam"), "once they are off the list it is nobody's");
    }

    public static void testItSaysSo() {
        FriendAdd a = new FriendAdd(FriendLinks.find(FriendLinks.make("https://arcade.example.org", "sam", "arcadefr-abc123", "passwordpassword",
                "secretsecretsecret12", 0)), "noncenoncenonce1");
        a.fail("already");
        T.eq("sam is already your friend.", a.says(), "plainly");
        FriendAdd b = new FriendAdd(a.link, "noncenoncenonce1");
        b.fail("onlist");
        T.eq("You’re already on sam’s friends list. If sam isn’t on yours, ask them to remove you, then to send a new link.", b.says(),
                "the maker's list has me and mine lost them (the app was installed again): what to do");
    }
}
