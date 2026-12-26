package com.yosemite.arcade;

/**
 * A friend link's secret (FriendOffers): good once and for ten minutes, never sent again after the link (both sides
 * prove they hold it with a signature), and what the screen says about the time left.
 */
public class AFriendLinkWorksOnceAndForTenMinutes {
    private static final String SECRET = "secretsecretsecret12", CODE = "devicecodedevicecode";
    private static final long T0 = 1_800_000_000_000L;

    private static String mac(String name, String base, String code) { return FriendOffers.mac(SECRET, FriendOffers.addWords(name, base, code, "asker1", "owner1")); }

    public static void testItWorksOnce() {
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = f.make(SECRET, T0);
        T.eq(FriendOffers.Check.OK, f.check(o.id, T0 + 1000), "fresh");
        T.eq(FriendOffers.Check.OK, f.take(o.id, mac("bob", "https://b.example", CODE), "bob", "https://b.example", CODE, "asker1", "owner1", T0 + 1000), "the first use");
        T.eq(FriendOffers.Check.USED, f.take(o.id, mac("eve", "https://e.example", CODE), "eve", "https://e.example", CODE, "asker1", "owner1", T0 + 2000), "a second");
        T.eq(FriendOffers.Check.USED, f.check(o.id, T0 + 2000), "says used");
        T.no(f.any(T0 + 2000), "nothing left to wait for");
    }

    public static void testItEndsAfterTenMinutes() {
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = f.make(SECRET, T0);
        T.eq((Object) (T0 + 600_000L), (Object) o.expires(), "ten minutes");
        T.yes(f.any(T0 + 599_000L), "still good");
        T.eq(FriendOffers.Check.EXPIRED, f.take(o.id, mac("bob", "https://b.example", CODE), "bob", "https://b.example", CODE, "asker1", "owner1", T0 + 600_000L), "at its end");
        T.no(f.any(T0 + 600_000L), "none good");
    }

    public static void testWithoutTheSecretNothingIsTaken() {
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = f.make(SECRET, T0);
        T.eq(FriendOffers.Check.FORGED, f.take(o.id, FriendOffers.mac("anothersecretanother", FriendOffers.addWords("bob", "https://b.example", CODE, "asker1", "owner1")),
                "bob", "https://b.example", CODE, "asker1", "owner1", T0), "signed with another secret");
        T.eq(FriendOffers.Check.FORGED, f.take(o.id, mac("bob", "https://b.example", CODE), "bob", "https://evil.example", CODE, "asker1", "owner1", T0), "another server than signed");
        T.eq(FriendOffers.Check.FORGED, f.take(o.id, "", "bob", "https://b.example", CODE, "asker1", "owner1", T0), "unsigned");
        T.eq(FriendOffers.Check.FORGED, f.take(o.id, mac("bob", "https://b.example", CODE), "bob", "https://b.example", CODE, "asker2", "owner1", T0),
                "signed for another connection than the one it came from (handed on by someone in the room)");
        T.eq(FriendOffers.Check.FORGED, f.take(o.id, mac("bob", "https://b.example", CODE), "bob", "https://b.example", CODE, "asker1", "relay", T0),
                "signed for another maker's connection than mine");
        T.eq(FriendOffers.Check.OK, f.check(o.id, T0), "a forged try does not spend the link");
        T.eq(FriendOffers.Check.UNKNOWN, f.check("nosuchoffer1", T0), "not one of mine");
    }

    public static void testTheIdSaysNothingOfTheSecret() {
        String id = FriendOffers.id(SECRET);
        T.eq((Object) 12, (Object) id.length(), "short");
        T.no(SECRET.contains(id) || id.contains(SECRET.substring(0, 6)), "not a piece of it");
        T.eq(id, FriendOffers.id(SECRET), "the same each time");
        T.no(id.equals(FriendOffers.id("secretsecretsecret13")), "another secret, another id");
    }

    public static void testANewLinkTakesTheOldOneBack() {
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = f.make(SECRET, T0);
        f.drop(o.id);
        T.eq(FriendOffers.Check.UNKNOWN, f.check(o.id, T0), "gone");
    }

    public static void testTheScreenCountsItDown() {
        T.eq("Works once, for 10 more minutes", FriendOffers.left(T0 + 600_000L, T0), "new");
        T.eq("Works once, for 1 more minute", FriendOffers.left(T0 + 60_000L, T0), "one minute");
        T.eq("Works once, for 30 more seconds", FriendOffers.left(T0 + 30_000L, T0), "seconds");
        T.eq("This link has run out", FriendOffers.left(T0, T0), "over");
    }

    public static void testAnEndedLinkSaysSoPlainly() {
        T.eq("This link has expired. Ask sam for a new one.", FriendOffers.refusedWords("expired", "sam"), "expired");
        T.eq("This link was already used. Ask sam for a new one.", FriendOffers.refusedWords("used", "sam"), "used");
        T.eq("expired", FriendOffers.why(FriendOffers.Check.EXPIRED), "word");
        T.eq("used", FriendOffers.why(FriendOffers.Check.USED), "word");
    }
}
