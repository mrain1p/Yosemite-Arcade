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
    /** Their name as their own RomM says it, once it is known (the link's is only what its sender wrote). */
    private String friend = "";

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
    static String noWords(String nonce, String whyNot, String asker, String owner) { return "no|" + nonce + "|" + whyNot + "|" + asker + "|" + owner; }

    /** Their name: RomM's once known, until then the one the link carries. */
    synchronized String name() { return friend.isEmpty() ? link.name : friend; }

    /**
     * A connection answers "I made it". True only for the right proof, and only once: that connection is the owner.
     * A "no" with a reason (used, expired) ends it when it comes signed as well; unsigned it is ignored, so nobody
     * else in the room can talk a good link dead.
     */
    synchronized boolean ownerSays(String from, String me, String proof, String whyNot, String whyProof) {
        if (step != Step.ASKED && step != Step.WAITING) return false;
        if (from == null || from.isEmpty() || me == null || me.isEmpty()) return false;
        if (whyNot != null && !whyNot.isEmpty()) {
            if (FriendOffers.same(whyProof, FriendOffers.mac(link.secret, noWords(nonce, whyNot, me, from)))) fail(whyNot);
            return false;
        }
        // signed for my connection and theirs: an answer the maker gave someone else, handed on, is not for me
        if (!FriendOffers.same(proof, FriendOffers.mac(link.secret, FriendOffers.ownerWords(nonce, me, from)))) return false;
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
    synchronized boolean added(String from, String me, String name, String code, String mac) {
        if (step != Step.SENT || from == null || !from.equals(owner)) return false;
        if (!FriendLinks.token(code, 16, 128) || !FriendOffers.same(mac, FriendOffers.mac(link.secret, FriendOffers.addedWords(name, code, me, from)))) return false;
        step = Step.COLLECTING;
        return true;
    }

    /** The owner says no after all (its side failed). Only the owner's word counts. */
    synchronized boolean refused(String from, String whyNot) {
        if (over() || owner.isEmpty() || !owner.equals(from)) return false;
        fail(whyNot == null || whyNot.isEmpty() ? "failed" : whyNot);
        return true;
    }

    /** Both keys are held. verified: their name as their own RomM gave it for the key. */
    synchronized boolean done(String verified) {
        if (step != Step.COLLECTING) return false;
        if (verified != null && !verified.isEmpty()) friend = verified;
        step = Step.DONE;
        return true;
    }

    /** Their real name is known, and it didn't go on (they are on the list already, or blocked): the end says it. */
    synchronized void known(String verified) { if (verified != null && !verified.isEmpty()) friend = verified; }

    synchronized void fail(String reason) {
        if (over()) return;
        step = Step.FAILED;
        why = reason == null ? "failed" : reason;
    }

    /** The link's own end has passed (by this device's clock, with a minute's grace for two clocks that differ). */
    boolean ranOut(long now) { return link.expires > 0 && now > link.expires + 60_000L; }

    /** What the screen says while it goes on, and at its end. */
    /** A link from someone on my own server: said before anything is asked (FriendsUi), and by an add that got that far. */
    static String sameWords(String n) {
        return n + " is on your own server, so there’s nothing to add: they’re on your list whenever they have Yosemite Arcade open.";
    }

    synchronized String says() {
        String n = name();
        switch (step) {
            case WAITING: return "Waiting for " + n + "’s Yosemite Arcade. It has to be open to finish.";
            case ASKED: return "Finding " + n + "…";
            case PAIRING: case SENT: case COLLECTING: return "Adding " + n + "…";
            case DONE: return n + " is your friend now.";
            default:
                if ("own".equals(why)) return "That’s your own link. Send it to the friend you want to add.";
                if ("already".equals(why)) return n + " is already your friend.";
                if ("slow".equals(why)) return n + "’s app didn’t answer in time, so nothing was added. Ask " + n + " for a new link.";
                if ("same".equals(why)) return sameWords(n);
                if ("onlist".equals(why)) return "You’re already on " + n + "’s friends list. If " + n + " isn’t on yours, ask them to remove you, then to send a new link.";
                if ("address".equals(why)) return "Your server’s address isn’t one a friend can be given. Friends need an https address.";
                if ("theiraddress".equals(why)) return n + "’s app can’t reach your server at its home address from where they are. Add them when you’re on the same network, or give your server an https address.";
                if ("signin".equals(why)) return "Yosemite Arcade isn’t signed in to your server yet. Sign in, then open the link again.";
                if ("password".equals(why)) return "Adding a friend needs one sign-in with your password on this device  ·  see “Turn on messages and parties” on Play together. Then open the link again.";
                if ("pair".equals(why)) return "Your own server didn’t make the key a friend needs. Try again in a moment.";
                if ("reach".equals(why)) return n + "’s server didn’t answer. Check your connection, then open the link again.";
                return FriendOffers.refusedWords(why, n);
        }
    }
}
