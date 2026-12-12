package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A party's host tells everyone it ended: the people in it, and the people invited who never came in
 * (Party.toldOfTheEnd). On their side the invite leaves the inbox, on the word of that party's host only
 * (TogetherData.endsWith). Two-TV pass 2026-12-11: an invite to a party that had ended still said "Join".
 */
public final class AnEndedPartysInviteGoes {

    private static TogetherData.Entry invite(String from, String host, String pid) {
        TogetherData.Entry e = new TogetherData.Entry();
        e.kind = "party";
        e.from = from;
        e.host = host;
        e.pid = pid;
        return e;
    }

    public static void testSomeoneInvitedWhoNeverCameInIsToldToo() {
        List<String> told = Party.toldOfTheEnd(Arrays.asList("Sam"), Arrays.asList("sam", "kim"), "Michael");
        T.eq(Arrays.asList("Sam", "kim"), told, "Sam is in it (once, however the name is written); Kim was invited and hears it too");
    }

    public static void testTheHostIsNotToldItsOwnNews() {
        List<String> told = Party.toldOfTheEnd(Collections.<String>emptyList(), Arrays.asList("michael", "kim"), "Michael");
        T.eq(Arrays.asList("kim"), told, "the host's own name among the invited is left out");
    }

    public static void testNobodyInvitedNobodyExtra() {
        T.eq(Arrays.asList("Sam"), Party.toldOfTheEnd(Arrays.asList("Sam"), Collections.<String>emptyList(), "Michael"), "only the members");
    }

    public static void testTheHostsWordEndsItsInvite() {
        T.yes(TogetherData.endsWith(invite("Sam", "", "p1"), "p1", "sam"), "Sam invited and hosts: Sam's word ends it");
        T.yes(TogetherData.endsWith(invite("Kim", "Sam", "p1"), "p1", "Sam"), "Kim invited to Sam's party: Sam's word ends it");
        T.yes(TogetherData.endsWith(invite("Kim", "Sam", "p1"), "p1", null), "we were in it and know");
    }

    public static void testNobodyElsesWordDoes() {
        T.no(TogetherData.endsWith(invite("Kim", "Sam", "p1"), "p1", "Kim"), "a member who invited is not the host");
        T.no(TogetherData.endsWith(invite("Sam", "", "p1"), "p1", "Alex"), "a stranger who knows the party's id");
        T.no(TogetherData.endsWith(invite("Sam", "", "p2"), "p1", "Sam"), "another party of Sam's");
    }

    public static void testOtherEntriesStay() {
        TogetherData.Entry msg = invite("Sam", "", "p1");
        msg.kind = "invite";
        T.no(TogetherData.endsWith(msg, "p1", "Sam"), "a game invite is not a party invite");
    }
}
