package com.yosemite.arcade;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Party pinning (architecture rule 11): once a party knows the connection of its host (a member's hostKey) or of
 * a member (the host's Party.at), another connection under the same name takes over only when the known one is
 * gone (a real reconnect). A copied name can then no longer take the party over, end it or drop a member.
 * Review 2026-12-06 (X3, #24): one party-state under the host's name moved hostKey to the copier.
 */
public class APartyTrustsOneConnectionPerPerson {
    public static void testTheFirstConnectionIsTaken() {
        T.yes(Party.takesOver("", "host#k1", false), "nothing known yet");
        T.yes(Party.takesOver(null, "host#k1", false), "nothing known yet (null)");
    }

    public static void testTheSameConnectionStays() {
        T.yes(Party.takesOver("host#k1", "host#k1", true), "same connection");
    }

    public static void testAnotherConnectionUnderTheNameIsRefusedWhileTheKnownOneIsHere() {
        T.no(Party.takesOver("host#k1", "host#k9", true), "copied name or another device");
    }

    public static void testAReconnectTakesOverOnceTheOldConnectionIsGone() {
        T.yes(Party.takesOver("host#k1", "host#k2", false), "the old connection is gone");
    }

    public static void testNoConnectionNeverReplacesAKnownOne() {
        T.no(Party.takesOver("host#k1", "", false), "a message without a connection");
    }

    public static void testAnEndBeforeTheHostIsKnownCountsOnlyFromItsOnlyConnection() {
        Set<String> one = new LinkedHashSet<>();
        one.add("host#k1");
        T.yes(Party.onlyConnection(one, "host#k1"), "the host's one connection");
        T.no(Party.onlyConnection(one, "host#k9"), "a connection not listed under the host's name");
        Set<String> two = new LinkedHashSet<>(one);
        two.add("host#k9");
        T.no(Party.onlyConnection(two, "host#k1"), "two under the host's name: wait for a party-state");
    }

    // Review 2026-12-06: a party that is already over sends no party-state. With two connections under the host's
    // name (another device of theirs, or one RomM still lists) both answer "over", and the member sat in a dead party.
    public static void testAnEndWithNoPartyStateAfterItStillEndsTheParty() {
        // the host has two connections; the party-end came from k1 and nothing named the host's connection since
        T.yes(Party.endStands("p1", "p1", false, "", "host#k1", "host#k1"), "no party-state followed: the end stands");
    }

    public static void testAPartyStateInTheWaitDecidesInstead() {
        // a party-state named the host's connection (hostKey set; endFrom cleared): that settled it either way
        T.no(Party.endStands("p1", "p1", false, "host#k9", "", "host#k1"), "the host's party-state came: the party goes on");
    }

    public static void testOnlyTheLatestEarlyEndWaitsOnAndOnlyForItsParty() {
        T.no(Party.endStands("p1", "p1", false, "", "host#k9", "host#k1"), "a later party-end has its own wait");
        T.no(Party.endStands("p1", "p2", false, "", "host#k1", "host#k1"), "this TV is in another party now");
        T.no(Party.endStands("p1", null, false, "", "host#k1", "host#k1"), "the party is already over");
        T.no(Party.endStands("p1", "p1", true, "", "host#k1", "host#k1"), "hosting: no host to wait for");
        T.no(Party.endStands("p1", "p1", false, "", "", ""), "a party-end without a connection never ends it");
    }
}
