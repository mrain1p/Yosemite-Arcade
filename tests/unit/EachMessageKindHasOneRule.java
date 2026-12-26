package com.yosemite.arcade;

/**
 * Kinds: one row per hangout message kind, read in one place each (Hangout.incoming, Hangout.deliver,
 * Party.message). Review 2026-12-08: anyone could write in a party's chat (TG-D2), an invite's host came from the
 * message (TG-D3), and an invite-only party let anyone in (TG-D1), because each receiver decided these alone.
 */
public class EachMessageKindHasOneRule {
    public static void testEveryKindTheAppSendsHasARow() {
        String[] sent = {"here", "msg", "got", "ask", "answer", "invite", "friend-invite", "game-over", "game-moved", "game-ended",
                "party-open", "party-closed", "party-invite", "party-invited", "party-join", "party-refused",
                "party-leave", "party-suggest", "party-ready", "party-phones", "party-chat", "party-call",
                "party-state", "party-end"};
        for (String t : sent) T.yes(Kinds.of(t) != null, t);
        T.eq((Object) sent.length, (Object) Kinds.all().size(), "no row nobody sends");
    }

    public static void testAKindWeDontKnowHasNoRow() {
        T.eq(null, Kinds.of("party-everything"), "made up");
        T.eq(null, Kinds.of(null), "none");
        T.no(Kinds.keeps("party-everything"), "a made-up kind never waits");
    }

    public static void testOnlyMessagesForAPersonWait() {
        for (String t : new String[]{"msg", "ask", "answer", "invite", "party-invite"}) T.yes(Kinds.keeps(t), t);
        for (String t : new String[]{"here", "game-over", "party-chat", "party-state", "party-join"}) T.no(Kinds.keeps(t), t);
    }

    public static void testAnInvitesHostIsItsSender() {
        T.yes(Kinds.of("invite").hostIsSender, "a game invite: only its host invites");
        T.yes(Kinds.of("party-open").hostIsSender, "an open party: its host says so");
        T.no(Kinds.of("party-invite").hostIsSender, "any member may invite to the party");
    }

    public static void testOnlyMembersSpeakInAParty() {
        for (String t : new String[]{"party-chat", "party-suggest", "party-ready", "party-phones", "party-call",
                "party-leave", "party-invited"}) {
            T.no(Kinds.partySenderOk(t, false, false, true), t + " from someone not in it");
            T.yes(Kinds.partySenderOk(t, true, false, false), t + " from a member");
        }
    }

    public static void testOnlyTheHostSaysWhatThePartyIs() {
        for (String t : new String[]{"party-state", "party-end", "party-refused"}) {
            T.no(Kinds.partySenderOk(t, true, false, true), t + " from a member");
            T.yes(Kinds.partySenderOk(t, true, true, false), t + " from the host");
        }
    }

    public static void testAJoinNeedsAnOpenPartyAnInviteOrAPlace() {
        T.no(Kinds.partySenderOk("party-join", false, false, false), "invite-only, not invited");
        T.yes(Kinds.partySenderOk("party-join", false, false, true), "open, or invited");
        T.yes(Kinds.partySenderOk("party-join", true, false, false), "a member saying their new connection");
    }

    public static void testAPersonIsHiddenOnlyWhenEveryDeviceSaysSo() {
        T.no(Hangout.allHidden(java.util.Arrays.asList(true, false)), "TV hidden, phone shown");
        T.yes(Hangout.allHidden(java.util.Arrays.asList(true, true)), "both hidden");
        T.no(Hangout.allHidden(new java.util.ArrayList<Boolean>()), "nothing heard");
    }

    public static void testAPersonsVersionIsTheirOldestDevice() {
        T.eq("0.27.9", Hangout.oldest(java.util.Arrays.asList("0.27.29", "0.27.9", "0.27.10")), "oldest");
        T.eq("", Hangout.oldest(new java.util.ArrayList<String>()), "none");
    }
}
