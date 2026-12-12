package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * A phone's notification for a party invite goes when the party ends, on its host's word only (rule 11), as the
 * inbox entry does (TogetherData.endsWith): its tag names the party's host, and Notify.inviteOver cancels the tag
 * under the name of whoever said it ended. Until 0.27.86 anyone who knew the party's id could clear it.
 */
public final class OnlyAPartysHostClearsItsInviteNotification {

    private static JSONObject invite(String pid, String host) {
        JSONObject o = new JSONObject();
        try { o.put("pid", pid); if (host != null) o.put("host", host); } catch (Exception e) { throw new RuntimeException(e); }
        return o;
    }

    public static void testAMembersInviteIsTheHostsToEnd() {
        String tag = Notify.tag("party-invite", "Kim", invite("p1", "Sam"));
        T.eq(Notify.partyTag("sam", "p1"), tag, "Kim invited to Sam's party: Sam's word ends it");
        T.no(tag.equals(Notify.partyTag("Kim", "p1")), "not Kim's, who only invited");
        T.no(tag.equals(Notify.partyTag("Alex", "p1")), "nor a stranger's who knows the id");
    }

    public static void testTheHostsOwnInvite() {
        T.eq(Notify.partyTag("Sam", "p1"), Notify.tag("party-invite", "Sam", invite("p1", null)), "no host named: its sender hosts");
        T.eq(Notify.partyTag("Sam", "p1"), Notify.tag("party-invite", "Sam", invite("p1", "")), "an empty host the same");
    }

    public static void testOnePerParty() {
        T.eq(Notify.tag("party-invite", "Kim", invite("p1", "Sam")), Notify.tag("party-invite", "Sam", invite("p1", "Sam")),
                "invited twice to one party (by Kim and by Sam): one notification");
    }
}
