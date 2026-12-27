package com.yosemite.arcade;

/**
 * The one who opened a friend link and then gave up (their side timed out on a slow network, was closed, or found it
 * can't keep the maker) says "left", signed with the link's secret, and the maker takes back what the link made. Seen
 * 2026-12-26: the opener gave up after 40 s, the maker finished a moment later and kept a friend who didn't have them.
 * Only the connection that used the link can say it, once, and the link stays used.
 */
public class GivingUpOnAnAddUndoesBothHalves {
    private static final String SECRET = "secretsecretsecret12", CODE = "devicecodedevicecode";
    private static final long T0 = 1_800_000_000_000L;

    private static FriendOffers.Offer used(FriendOffers f) {
        FriendOffers.Offer o = f.make(SECRET, T0);
        String mac = FriendOffers.mac(SECRET, FriendOffers.addWords("bob", "https://b.example", CODE, "asker1", "owner1"));
        T.eq(FriendOffers.Check.OK, f.take(o.id, mac, "bob", "https://b.example", CODE, "asker1", "owner1", T0 + 1000), "used");
        return o;
    }

    private static String left(String id, String asker, String owner) { return FriendOffers.mac(SECRET, FriendOffers.leftWords(id, asker, owner)); }

    public static void testTheOneWhoUsedItCanTakeItBackOnce() {
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = used(f);
        o.made = "bob@b.example";
        T.yes(f.left(o.id, left(o.id, "asker1", "owner1"), "asker1", "owner1") == o, "theirs to say");
        T.yes(o.left, "marked, so an add still being made keeps nothing");
        T.eq("bob@b.example", o.made, "the maker is told which friend it made");
        T.yes(f.left(o.id, left(o.id, "asker1", "owner1"), "asker1", "owner1") == null, "said once");
        T.eq(FriendOffers.Check.USED, f.check(o.id, T0 + 2000), "the link stays spent");
    }

    public static void testNobodyElseCan() {
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = used(f);
        T.yes(f.left(o.id, left(o.id, "asker2", "owner1"), "asker2", "owner1") == null, "another connection, even with the secret");
        T.yes(f.left(o.id, left(o.id, "asker1", "owner1"), "asker2", "owner1") == null, "handed on by someone else in the room");
        T.yes(f.left(o.id, FriendOffers.mac("anothersecretanother", FriendOffers.leftWords(o.id, "asker1", "owner1")), "asker1", "owner1") == null, "without the secret");
        T.yes(f.left(o.id, "", "asker1", "owner1") == null, "unsigned");
        T.yes(f.left("nosuchoffer1", left("nosuchoffer1", "asker1", "owner1"), "asker1", "owner1") == null, "not a link of mine");
        T.no(o.left, "nothing marked");
    }

    public static void testALinkNobodyUsedHasNothingToTakeBack() {
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = f.make(SECRET, T0);
        T.yes(f.left(o.id, left(o.id, "asker1", "owner1"), "asker1", "owner1") == null, "unused");
        T.eq(FriendOffers.Check.OK, f.check(o.id, T0 + 1000), "and it is still good");
    }

    public static void testTheOpenerIsToldItWasTheWait() {
        FriendAdd a = new FriendAdd(FriendLinks.find(FriendLinks.make("https://arcade.example.org", "kim", "arcadefr-abc123", "passwordpassword", SECRET, 0)), "noncenonce12");
        a.fail("slow");
        T.yes(a.says().startsWith("kim’s app didn’t answer in time"), a.says());
    }

    public static void testOnlyANewcomerInMyOwnRoomSaysIt() {
        T.yes(FriendKinds.takes("left", true, false, false), "in my room, from whoever used my link");
        T.no(FriendKinds.takes("left", false, true, true), "never from the owner of a room I visit");
    }
}
