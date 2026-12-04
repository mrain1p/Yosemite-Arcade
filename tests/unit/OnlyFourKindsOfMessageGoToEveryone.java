package com.yosemite.arcade;

/**
 * Architecture rule 11: in the hangout only "here", "party-open", "party-closed" and "game-over" are sent to the
 * whole room. Everything else counts only when it came privately, where RomM says which connection sent it.
 * Review 2026-12-04 (X1, X3): party messages sent to the room under someone else's name were taken as real.
 */
public class OnlyFourKindsOfMessageGoToEveryone {
    public static void testTheFourRoomKinds() {
        for (String t : new String[]{"here", "party-open", "party-closed", "game-over"}) T.yes(Hangout.broadcastKind(t), t);
    }

    public static void testPartyMessagesAreNotTakenFromTheRoom() {
        for (String t : new String[]{"party-state", "party-end", "party-leave", "party-join", "party-call", "party-chat", "party-invite"})
            T.no(Hangout.broadcastKind(t), t);
    }

    public static void testMessagesAndInvitesAreNotTakenFromTheRoom() {
        for (String t : new String[]{"msg", "invite", "ask", "answer", ""}) T.no(Hangout.broadcastKind(t), t);
    }
}
