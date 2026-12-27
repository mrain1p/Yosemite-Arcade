package com.yosemite.arcade;

/**
 * A line the host relays from its game's room is from someone who is not in the party. One who named themselves
 * like a party member is marked, so the party never reads it as that member's. Review 2026-12-26 (14).
 */
public class ALineFromTheGameIsNeverAPartyMembers {
    public static void testAGuestWithAMembersNameIsMarked() {
        T.eq("Sam (in the game)", Party.relayedName("Sam", true), "the party has a Sam");
    }

    public static void testAnyOtherGuestKeepsTheirName() {
        T.eq("Robin", Party.relayedName("Robin", false), "nobody in the party is called that");
    }
}
