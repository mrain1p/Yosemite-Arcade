package com.yosemite.arcade;

/**
 * Joining a party with no invite in hand (an open party from the list, a game's end card, a notification) still pins
 * the host's connection: the one its open-party listing came from. Review 2026-12-26 (7): with none pinned, the first
 * party-state from any connection under the host's name was taken for the host's.
 */
public class AJoinWithoutAnInviteKnowsTheHostsConnection {
    public static void testTheListingsConnectionIsTheHosts() {
        T.eq("host#k1", Party.listedHostKey("p1", "host#k1", true, "p1"), "this party's listing, its connection still here");
    }

    public static void testAnotherPartysListingSaysNothing() {
        T.eq("", Party.listedHostKey("p2", "host#k1", true, "p1"), "the host lists another party now");
        T.eq("", Party.listedHostKey(null, "", false, "p1"), "nothing listed");
    }

    public static void testAConnectionThatIsGoneIsNotPinned() {
        T.eq("", Party.listedHostKey("p1", "host#k1", false, "p1"), "gone: the host's next connection says (takesOver)");
        T.eq("", Party.listedHostKey("p1", "", true, "p1"), "a listing without a connection");
    }

    public static void testAListingStaysItsFirstConnections() {
        // the same rule as a party's host: a second connection under the name doesn't replace a listing that is here
        T.no(Party.takesOver("host#k1", "host#k9", true), "a copied name's party-open");
        T.yes(Party.takesOver("host#k1", "host#k2", false), "the host's reconnect");
    }
}
