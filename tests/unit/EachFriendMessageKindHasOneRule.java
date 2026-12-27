package com.yosemite.arcade;

/**
 * FriendKinds: one row per message kind of the friends rooms, and one gate (takes). Architecture rule 11 for friends
 * on other servers: nothing is taken from the room, a newcomer may only ask to be added or show a key, and
 * everything between friends counts only from a connection that proved to be that friend.
 */
public class EachFriendMessageKindHasOneRule {
    public static void testEveryKindHasARow() {
        String[] sent = {"ask", "owner", "add", "added", "refused", "left", "key", "nokey", "hello", "msg", "got", "invite", "removed"};
        for (String t : sent) T.yes(FriendKinds.of(t) != null, t);
        T.eq((Object) sent.length, (Object) FriendKinds.all().size(), "no row nobody sends");
        T.eq(null, FriendKinds.of("party-invite"), "parties are not carried");
        T.eq(null, FriendKinds.of(null), "none");
    }

    public static void testAStrangerInMyRoomMayOnlyAskOrShowAKey() {
        for (String t : new String[]{"ask", "add", "left", "key"}) T.yes(FriendKinds.takes(t, true, false, false), t);
        for (String t : new String[]{"hello", "msg", "got", "invite", "removed"}) T.no(FriendKinds.takes(t, true, false, false), t + " from an unproved connection");
        for (String t : new String[]{"owner", "added", "refused", "nokey"}) T.no(FriendKinds.takes(t, true, false, true), t + " is an owner's word, and my room's owner is me");
    }

    public static void testAProvedFriendInMyRoomIsHeard() {
        for (String t : new String[]{"hello", "msg", "got", "invite", "removed"}) T.yes(FriendKinds.takes(t, true, false, true), t);
    }

    public static void testInAFriendsRoomOnlyItsOwnerIsHeard() {
        for (String t : new String[]{"hello", "msg", "got", "invite", "removed", "owner", "added", "refused", "nokey"}) {
            T.yes(FriendKinds.takes(t, false, true, true), t + " from the owner");
            T.no(FriendKinds.takes(t, false, false, true), t + " from another visitor");
        }
        for (String t : new String[]{"ask", "add", "left", "key"}) T.no(FriendKinds.takes(t, false, true, true), t + ": I am a visitor there, nobody asks me");
    }

    public static void testAMadeUpKindIsNeverTaken() {
        T.no(FriendKinds.takes("party-state", true, true, true), "made up");
        T.no(FriendKinds.takes("", true, true, true), "empty");
    }

    public static void testWhatTheAppSendsAFriendTheHangoutsWay() {
        for (String t : new String[]{"msg", "got", "friend-invite"}) {
            T.yes(FriendKinds.carries(t), t);
            T.yes(Kinds.of(t) != null, t + " has its hangout rule");
            T.no(Kinds.room(t), t + " is never a room message");
        }
        for (String t : new String[]{"invite", "ask", "answer", "party-invite", "party-state", "here", "game-over"}) T.no(FriendKinds.carries(t), t);
        T.yes(Kinds.of("friend-invite").hostIsSender, "a friend's invite: its host is the friend it came from");
        T.yes(Kinds.keeps("friend-invite"), "it waits for the next of our screens");
    }
}
