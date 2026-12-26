package com.yosemite.arcade;

/**
 * FriendAdd: the side that opened a friend's link. A step only moves forward from the step before it; only the
 * connection that proved it holds the link's secret is heard; a "no" counts only when signed; and while the
 * friend's app is off it waits and says so.
 */
public class AddingAFriendMovesOnlyThroughItsSteps {
    private static final String SECRET = "secretsecretsecret12", CODE = "devicecodedevicecode", NONCE = "noncenoncenonce1";

    private static FriendAdd add() {
        return new FriendAdd(FriendLinks.find(FriendLinks.make("https://arcade.example.org", "sam", "arcadefr-abc123", "passwordpassword", SECRET, 0)), NONCE);
    }

    /** My connection in their room, as RomM names it; theirs is "sid1". */
    private static final String ME = "mysid";

    private static String proof() { return FriendOffers.mac(SECRET, FriendOffers.ownerWords(NONCE, ME, "sid1")); }

    public static void testTheWholeWay() {
        FriendAdd a = add();
        T.eq(FriendAdd.Step.WAITING, a.step(), "starts waiting");
        T.yes(a.asked(), "someone is there");
        T.yes(a.ownerSays("sid1", ME, proof(), "", ""), "the maker proves itself");
        T.eq(FriendAdd.Step.PAIRING, a.step(), "pairing");
        T.yes(a.sent(), "sent");
        T.yes(a.added("sid1", ME, "sam", CODE, FriendOffers.mac(SECRET, FriendOffers.addedWords("sam", CODE, ME, "sid1"))), "their answer");
        T.eq(FriendAdd.Step.COLLECTING, a.step(), "collecting");
        T.yes(a.done("sam"), "done");
        T.eq("sam is your friend now.", a.says(), "says so");
    }

    public static void testWhileTheirAppIsOffItWaitsAndSaysSo() {
        FriendAdd a = add();
        T.eq("Waiting for sam’s Yosemite Arcade. It has to be open to finish.", a.says(), "waiting");
        a.asked();
        a.alone();
        T.eq(FriendAdd.Step.WAITING, a.step(), "everyone left again: waiting, not failed");
        T.no(a.over(), "still going");
    }

    public static void testSomeoneWithoutTheSecretIsNotTheMaker() {
        FriendAdd a = add();
        a.asked();
        T.no(a.ownerSays("evil", ME, FriendOffers.mac("anothersecretanother", FriendOffers.ownerWords(NONCE, ME, "evil")), "", ""), "another secret");
        T.no(a.ownerSays("evil", ME, FriendOffers.mac(SECRET, FriendOffers.ownerWords("anothernonce12345", ME, "evil")), "", ""), "an answer to another ask (replayed)");
        T.no(a.ownerSays("evil", ME, "", "", ""), "no proof");
        T.eq(FriendAdd.Step.ASKED, a.step(), "nothing moved");
    }

    public static void testAnUnsignedNoCannotTalkAGoodLinkDead() {
        FriendAdd a = add();
        a.asked();
        T.no(a.ownerSays("evil", ME, "", "used", "notasignature"), "unsigned no");
        T.no(a.over(), "still going");
        T.no(a.ownerSays("sid1", ME, "", "used", FriendOffers.mac(SECRET, FriendAdd.noWords(NONCE, "used", ME, "sid1"))), "the maker's signed no");
        T.eq(FriendAdd.Step.FAILED, a.step(), "ended");
        T.eq("This link was already used. Ask sam for a new one.", a.says(), "says why");
    }

    public static void testOnlyTheMakerIsHeardAfterwards() {
        FriendAdd a = add();
        a.asked();
        a.ownerSays("sid1", ME, proof(), "", "");
        a.sent();
        String mac = FriendOffers.mac(SECRET, FriendOffers.addedWords("sam", CODE, ME, "sid1"));
        T.no(a.added("sid2", ME, "sam", CODE, mac), "another connection");
        T.no(a.refused("sid2", "failed"), "another connection's no");
        T.no(a.added("sid1", ME, "sam", CODE, "wrong"), "unsigned");
        T.no(a.added("sid1", ME, "eve", CODE, mac), "another name than signed");
        T.eq(FriendAdd.Step.SENT, a.step(), "nothing moved");
        T.yes(a.refused("sid1", "failed"), "the maker's own no");
        T.eq(FriendAdd.Step.FAILED, a.step(), "ended");
    }

    public static void testAStepNeverComesTwiceOrOutOfTurn() {
        FriendAdd a = add();
        T.no(a.sent(), "sent before the maker is known");
        T.no(a.done("sam"), "done before anything");
        a.asked();
        a.ownerSays("sid1", ME, proof(), "", "");
        T.no(a.ownerSays("sid2", ME, proof(), "", ""), "a second maker");
        T.eq("sid1", a.owner(), "the first stays");
        T.no(a.asked(), "asking again");
        a.fail("failed");
        T.no(a.sent(), "after the end");
        a.fail("expired");
        T.eq("failed", a.why(), "the first reason stays");
    }

    public static void testTheLinksOwnEndIsHeld() {
        FriendAdd a = new FriendAdd(FriendLinks.find(FriendLinks.make("https://arcade.example.org", "sam", "arcadefr-abc123", "passwordpassword", SECRET, 1_800_000_000_000L)), NONCE);
        T.no(a.ranOut(1_800_000_000_000L + 30_000L), "a minute's grace for two clocks");
        T.yes(a.ranOut(1_800_000_000_000L + 61_000L), "over");
        T.no(add().ranOut(Long.MAX_VALUE / 2), "a link that names no end is ended by its maker only");
    }
}
