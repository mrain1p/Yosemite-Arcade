package com.yosemite.arcade;

/**
 * A party member's own words (invited someone, ready, a suggestion, their phones, a chat line) count only from the
 * connection they are in the party from (architecture rule 11), as join, leave and call already did. Review
 * 2026-12-26 (1): a second connection under a member's name marked them ready and let an outsider into an
 * invite-only party (tests/device/copycat.mjs against a real party).
 */
public class APartyMembersWordCountsOnlyFromTheirConnection {
    public static void testTheKindsAMemberSaysForThemselves() {
        for (String k : new String[]{"party-invited", "party-suggest", "party-ready", "party-phones", "party-chat"})
            T.yes(Party.memberWord(k), k);
        for (String k : new String[]{"party-join", "party-leave", "party-call", "party-state", "party-end", "party-open"})
            T.no(Party.memberWord(k), k + " has its own rule");
    }

    public static void testTheirOwnConnectionSpeaks() {
        T.yes(Party.speaksFor("zed#k1", "zed#k1", true), "the connection they joined from");
    }

    public static void testACopyBesideItSpeaksForNobody() {
        T.no(Party.speaksFor("zed#k1", "zed#k9", true), "a copied name, or another device of theirs");
        T.no(Party.speaksFor("zed#k1", "", true), "no connection named");
        T.no(Party.speaksFor("zed#k1", null, false), "none named, even when theirs is gone");
    }

    public static void testAReconnectSpeaksOnceTheOldConnectionIsGone() {
        T.yes(Party.speaksFor("zed#k1", "zed#k2", false), "their new connection, before its party-join came");
    }

    public static void testWithNoneKnownYetTheNameIsAllThereIs() {
        T.yes(Party.speaksFor(null, "zed#k1", false), "the host hasn't said their connection yet");
        T.yes(Party.speaksFor("", "zed#k1", false), "the same");
    }
}
