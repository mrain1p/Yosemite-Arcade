package com.yosemite.arcade;

/**
 * Adding yourself with a friend's link, step by step, on the device that opened the link (plain Java; Friends does
 * the network between the steps). The other side is FriendOffers.take.
 * <pre>
 *   WAITING     in their room, their app isn't there (yet): it says it is waiting, and goes on by itself when it comes
 *   ASKED       asked each connection there "did you make this link?" (only the maker can answer: owner)
 *   PAIRING     the maker proved itself: making a profile-only key for them on my own server
 *   SENT        sent my name, my server and that key's code, signed with the link's secret
 *   COLLECTING  they answered with theirs: picking it up at their server
 *   DONE        both hold a key; each is on the other's list
 *   FAILED      why says it; nothing is kept
 * </pre>
 * A step only moves forward, and only from the step before it: an answer that comes twice, late, or from someone who
 * can't sign with the secret changes nothing.
 * Unit tests: AddingAFriendMovesOnlyThroughItsSteps.
 */
final class FriendAdd {

    enum Step { WAITING, ASKED, PAIRING, SENT, COLLECTING, DONE, FAILED }

    final FriendLinks.Link link;
    final String offer, nonce;
    private Step step = Step.WAITING;
    private String why = "";
    /** The connection that proved it made the link: from then on only it is heard. */
    private String owner = "";

    FriendAdd(FriendLinks.Link link, String nonce) {
        this.link = link;
        this.offer = FriendOffers.id(link.secret);
        this.nonce = nonce;
    }

    synchronized Step step() { return step; }
    synchronized String why() { return why; }
    synchronized String owner() { return owner; }
    synchronized boolean over() { return step == Step.DONE || step == Step.FAILED; }

    /** Someone is in the room and was asked. False: not while a later step is on. */
    synchronized boolean asked() {
        if (step != Step.WAITING && step != Step.ASKED) return false;
        step = Step.ASKED;
        return true;
    }

    /** Everyone asked has left again (the maker's app closed): back to waiting. */
    synchronized void alone() { if (step == Step.ASKED) step = Step.WAITING; }

    /** What a signed "no" is signed over. */
    static String noWords(String nonce, String whyNot) { return "no|" + nonce + "|" + whyNot; }

    /**
     * A connection answers "I made it". True only for the right proof, and only once: that connection is the owner.
     * A "no" with a reason (used, expired) ends it when it comes signed as well; unsigned it is ignored, so nobody
     * else in the room can talk a good link dead.
     */
    synchronized boolean ownerSays(String from, String proof, String whyNot, String whyProof) {
        if (step != Step.ASKED && step != Step.WAITING) return false;
        if (whyNot != null && !whyNot.isEmpty()) {
            if (FriendOffers.same(whyProof, FriendOffers.mac(link.secret, noWords(nonce, whyNot)))) fail(whyNot);
            return false;
        }
        if (!FriendOffers.same(proof, FriendOffers.mac(link.secret, FriendOffers.ownerWords(nonce)))) return false;
        owner = from;
        step = Step.PAIRING;
        return true;
    }

    /** My own pairing is made and its code went to the owner. */
    synchronized boolean sent() {
        if (step != Step.PAIRING) return false;
        step = Step.SENT;
        return true;
    }

    /** The owner's answer with its own code. True: go and collect it. */
    synchronized boolean added(String from, String name, String code, String mac) {
        if (step != Step.SENT || from == null || !from.equals(owner)) return false;
        if (!FriendLinks.token(code, 16, 128) || !FriendOffers.same(mac, FriendOffers.mac(link.secret, FriendOffers.addedWords(name, code)))) return false;
        step = Step.COLLECTING;
        return true;
    }

    /** The owner says no after all (its side failed). Only the owner's word counts. */
    synchronized boolean refused(String from, String whyNot) {
        if (over() || owner.isEmpty() || !owner.equals(from)) return false;
        fail(whyNot == null || whyNot.isEmpty() ? "failed" : whyNot);
        return true;
    }

    synchronized boolean done() {
        if (step != Step.COLLECTING) return false;
        step = Step.DONE;
        return true;
    }

    synchronized void fail(String reason) {
        if (over()) return;
        step = Step.FAILED;
        why = reason == null ? "failed" : reason;
    }

    /** The link's own end has passed (by this device's clock, with a minute's grace for two clocks that differ). */
    boolean ranOut(long now) { return link.expires > 0 && now > link.expires + 60_000L; }

    /** What the screen says while it goes on, and at its end. */
    synchronized String says() {
        String n = link.name;
        switch (step) {
            case WAITING: return "Waiting for " + n + "’s Yosemite Arcade. It has to be open to finish.";
            case ASKED: return "Finding " + n + "…";
            case PAIRING: case SENT: case COLLECTING: return "Adding " + n + "…";
            case DONE: return n + " is your friend now.";
            default:
                if ("own".equals(why)) return "That’s your own link. Send it to the friend you want to add.";
                if ("already".equals(why)) return n + " is already your friend.";
                if ("signin".equals(why)) return "Yosemite Arcade isn’t signed in to your server yet. Sign in, then open the link again.";
                if ("pair".equals(why)) return "Your own server didn’t make the key a friend needs. Try again in a moment.";
                if ("reach".equals(why)) return n + "’s server didn’t answer. Check your connection, then open the link again.";
                return FriendOffers.refusedWords(why, n);
        }
    }
}
