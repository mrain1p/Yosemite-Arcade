package com.yosemite.arcade;

/**
 * The name in a friend link is what its sender wrote. Who they are is what their own RomM says for the key they gave
 * (review 2026-12-26, findings 2 and 5): a link that says "sam" from someone else on sam's server must not land on
 * the RomM device sam is known by (or its sender would be taken for sam), must not get round a block, and the words
 * at the end name the real person.
 */
public class ALinksWrittenNameNeverDecidesWhoAFriendIs {
    private static final String SECRET = "secretsecretsecret12", CODE = "devicecodedevicecode", NONCE = "noncenoncenonce1";

    private static FriendBook book() {
        FriendBook b = new FriendBook();
        FriendBook.Friend f = new FriendBook.Friend();
        f.name = "sam";
        f.base = "https://arcade.example.org";
        f.key = "rmm_examplekeyexamplekey";
        f.mine = 7;
        f.dev = "dev-sam";
        b.put(f);
        b.block("eve@arcade.example.org");
        return b;
    }

    public static void testTwoPeopleNeverShareOneDevice() {
        // mallory's link said "sam"; her real name is known once her key is collected
        T.eq("failed", book().whyNot("mallory@arcade.example.org", "dev-sam"), "her key would sit where sam's does: not kept");
        T.eq(null, book().whyNot("mallory@arcade.example.org", "dev-of-this-add"), "under a device of its own she is herself");
    }

    public static void testWhoIsFoundByADeviceIsTheOneItWasMadeFor() {
        FriendBook b = book();
        T.eq("sam@arcade.example.org", b.byDev("dev-sam").handle(), "sam's device proves sam");
        T.eq(null, b.byDev("dev-of-this-add"), "another proves nobody until its friend is kept");
    }

    public static void testABlockHoldsWhateverTheLinkSays() {
        // eve's link said "kim": the check on the written name let it through; the real name stops it
        T.eq("failed", book().whyNot("eve@arcade.example.org", "dev-of-this-add"), "blocked, by the name RomM gave");
        T.eq("failed", book().whyNot("EVE@arcade.example.org", ""), "whatever the case");
    }

    public static void testTheEndNamesTheRealPerson() {
        FriendAdd a = new FriendAdd(FriendLinks.find(FriendLinks.make("https://arcade.example.org", "sam", "arcadefr-abc123", "passwordpassword", SECRET, 0)), NONCE);
        T.eq("sam", a.name(), "until RomM says who: the link's word");
        a.asked();
        a.ownerSays("sid1", "mysid", FriendOffers.mac(SECRET, FriendOffers.ownerWords(NONCE, "mysid", "sid1")), "", "");
        a.sent();
        a.added("sid1", "mysid", "sam", CODE, FriendOffers.mac(SECRET, FriendOffers.addedWords("sam", CODE, "mysid", "sid1")));
        T.yes(a.done("mallory"), "done");
        T.eq("mallory", a.name(), "RomM's name");
        T.eq("mallory is your friend now.", a.says(), "the words name who it really is");
    }

    public static void testARefusalNamesTheRealPersonToo() {
        FriendAdd a = new FriendAdd(FriendLinks.find(FriendLinks.make("https://arcade.example.org", "kim", "arcadefr-abc123", "passwordpassword", SECRET, 0)), NONCE);
        a.known("sam");
        a.fail("already");
        T.eq("sam is already your friend.", a.says(), "already");
    }

    public static void testALinkFromMyOwnServerSaysSoAndAddsNobody() {
        FriendAdd a = new FriendAdd(FriendLinks.find(FriendLinks.make("https://arcade.example.org", "kim", "arcadefr-abc123", "passwordpassword", SECRET, 0)), NONCE);
        a.fail("same");
        T.yes(a.over(), "over before anything is asked");
        T.yes(a.says().startsWith("kim is on your own server"), "says why: " + a.says());
    }
}
