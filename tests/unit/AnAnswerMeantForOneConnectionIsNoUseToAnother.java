package com.yosemite.arcade;

/**
 * Adding with a link: every signature names the two connections it passes between, as RomM itself names them
 * (review 2026-12-26, finding 4). Before, a friend already in the maker's room could hand the opener's ask on to the
 * maker and the maker's answers back, be taken for the maker, and end up holding the key meant for the maker.
 */
public class AnAnswerMeantForOneConnectionIsNoUseToAnother {
    private static final String SECRET = "secretsecretsecret12", CODE = "devicecodedevicecode", NONCE = "noncenoncenonce1";
    private static final String OPENER = "sid-opener", MAKER = "sid-maker", RELAY = "sid-relay";
    private static final long T0 = 1_800_000_000_000L;

    private static FriendAdd add() {
        return new FriendAdd(FriendLinks.find(FriendLinks.make("https://arcade.example.org", "sam", "arcadefr-abc123", "passwordpassword", SECRET, 0)), NONCE);
    }

    public static void testTheMakersAnswerToTheRelayDoesNotProveTheRelay() {
        // the relay asked the maker with the opener's nonce: the maker signed for (relay, maker)
        String handedOn = FriendOffers.mac(SECRET, FriendOffers.ownerWords(NONCE, RELAY, MAKER));
        FriendAdd a = add();
        a.asked();
        T.no(a.ownerSays(RELAY, OPENER, handedOn, "", ""), "handed on by the relay: not signed for me, nor as coming from it");
        T.eq(FriendAdd.Step.ASKED, a.step(), "nothing moved");
        T.yes(a.ownerSays(MAKER, OPENER, FriendOffers.mac(SECRET, FriendOffers.ownerWords(NONCE, OPENER, MAKER)), "", ""), "the maker's own answer to me");
        T.eq(MAKER, a.owner(), "the maker is the one I talk to");
    }

    public static void testTheOpenersAddHandedOnIsRefusedByTheMaker() {
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = f.make(SECRET, T0);
        // what the opener would sign for a relay it took for the maker
        String mac = FriendOffers.mac(SECRET, FriendOffers.addWords("bob", "https://b.example", CODE, OPENER, RELAY));
        T.eq(FriendOffers.Check.FORGED, f.take(o.id, mac, "bob", "https://b.example", CODE, RELAY, MAKER, T0), "handed on by the relay");
        T.eq(FriendOffers.Check.OK, f.check(o.id, T0), "the link is not spent by it");
        String own = FriendOffers.mac(SECRET, FriendOffers.addWords("bob", "https://b.example", CODE, OPENER, MAKER));
        T.eq(FriendOffers.Check.OK, f.take(o.id, own, "bob", "https://b.example", CODE, OPENER, MAKER, T0), "the opener's own, straight to the maker");
    }

    public static void testTheMakersAddedHandedOnIsNotTaken() {
        FriendAdd a = add();
        a.asked();
        a.ownerSays(MAKER, OPENER, FriendOffers.mac(SECRET, FriendOffers.ownerWords(NONCE, OPENER, MAKER)), "", "");
        a.sent();
        String forRelay = FriendOffers.mac(SECRET, FriendOffers.addedWords("sam", CODE, RELAY, MAKER));
        T.no(a.added(MAKER, OPENER, "sam", CODE, forRelay), "an answer the maker signed for another connection");
        T.yes(a.added(MAKER, OPENER, "sam", CODE, FriendOffers.mac(SECRET, FriendOffers.addedWords("sam", CODE, OPENER, MAKER))), "the one for me");
    }

    public static void testANoIsBoundTheSameWay() {
        FriendAdd a = add();
        a.asked();
        T.no(a.ownerSays(RELAY, OPENER, "", "used", FriendOffers.mac(SECRET, FriendAdd.noWords(NONCE, "used", RELAY, MAKER))), "a no handed on");
        T.no(a.over(), "a good link is not talked dead by it");
    }

    public static void testWithoutAConnectionOfItsOwnNothingIsSigned() {
        FriendAdd a = add();
        a.asked();
        T.no(a.ownerSays(MAKER, "", FriendOffers.mac(SECRET, FriendOffers.ownerWords(NONCE, "", MAKER)), "", ""), "RomM hasn't said who I am yet");
        FriendOffers f = new FriendOffers();
        FriendOffers.Offer o = f.make(SECRET, T0);
        T.eq(FriendOffers.Check.FORGED, f.take(o.id, FriendOffers.mac(SECRET, FriendOffers.addWords("bob", "https://b.example", CODE, OPENER, "")),
                "bob", "https://b.example", CODE, OPENER, "", T0), "nor does the maker take one");
    }
}
