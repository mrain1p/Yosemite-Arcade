package com.yosemite.arcade;

import java.util.HashMap;
import java.util.Map;

/**
 * Architecture rule 11: in the hangout only "here" is sent to the whole room (Kinds). Everything else, party-open,
 * game-over and party-closed included, counts only when it came privately, where RomM says which connection sent
 * it; and a message always counts under the name RomM lists for that connection, never one written in it.
 * Review 2026-12-04 (X1, X3): party messages sent to the room under someone else's name were taken as real.
 * 2026-12-06: game-over and party-closed still came from the room, so a copied name could end a joined game.
 * Review 2026-12-08: party-open's room copy was only for apps before 0.27.28 (no shims for old versions); an open
 * party's id went to the whole room with it.
 */
public class OnlyHereGoesToEveryone {
    public static void testHereIsTheOneRoomKind() {
        T.yes(Kinds.room("here"), "here");
        for (Kinds.Kind k : Kinds.all().values()) T.eq("here".equals(k.name), k.room, k.name);
    }

    public static void testGameOverAndPartyListingsAreNotTakenFromTheRoom() {
        for (String t : new String[]{"game-over", "party-closed", "party-open"}) T.no(Kinds.room(t), t);
    }

    public static void testPartyMessagesAreNotTakenFromTheRoom() {
        for (String t : new String[]{"party-state", "party-end", "party-leave", "party-join", "party-call", "party-chat", "party-invite"})
            T.no(Kinds.room(t), t);
    }

    public static void testMessagesAndInvitesAreNotTakenFromTheRoom() {
        for (String t : new String[]{"msg", "invite", "ask", "answer", ""}) T.no(Kinds.room(t), t);
    }

    /** 2026-12-08: a room message's key is only written in it, and every member can read every key. */
    public static void testARoomWordCountsOnlyUntilThatConnectionSpokePrivately() {
        T.yes(Hangout.takesWord(true, false), "a private word, first time");
        T.yes(Hangout.takesWord(true, true), "a private word, again");
        T.yes(Hangout.takesWord(false, false), "a room word from a connection that never spoke privately (an older app)");
        T.no(Hangout.takesWord(false, true), "a room word under the key of a connection that speaks privately");
    }

    /**
     * 2026-12-08, found on the first device run: 0.27.27 answers a newcomer's "here" privately, but tells a
     * visibility change and an open party to the room only. Held to its private word, it stayed "visible" and its
     * open party never showed on a newer device that had joined after it.
     */
    public static void testAnOlderAppsPrivateAnswerDoesNotSilenceItsRoomWord() {
        T.no(Hangout.vouches(true, "0.27.27"), "the last version that told its changes to the room only");
        T.no(Hangout.vouches(true, "0.24.0"), "an old app");
        T.no(Hangout.vouches(true, ""), "an app that names no version");
        T.yes(Hangout.vouches(true, Hangout.WORD_SINCE), "the first version that tells them privately");
        T.yes(Hangout.vouches(true, BuildInfo.VERSION), "this version");
        T.yes(Hangout.vouches(true, "0.28.0"), "a later one");
        T.no(Hangout.vouches(false, "0.28.0"), "a room word never vouches, whatever version it names");
    }

    private static Map<String, String> listed() {
        Map<String, String> m = new HashMap<>();
        m.put("alice#k1", "Alice");
        m.put("bob#k2", "Bob");
        return m;
    }

    public static void testARoomMessageCountsUnderTheListedName() {
        T.eq("Alice", Hangout.senderName(false, "here", "alice#k1", listed()), "listed connection");
    }

    public static void testARoomMessageFromAnUnlistedConnectionIsDropped() {
        T.eq(null, Hangout.senderName(false, "here", "mallory#k9", listed()), "not on RomM's list");
        T.eq(null, Hangout.senderName(false, "here", "mallory#k9", listed()), "a beacon waits for RomM's list");
        T.eq(null, Hangout.senderName(false, "here", "", listed()), "no connection at all");
    }

    public static void testARoomPartyListingIsDroppedEvenFromAListedConnection() {
        T.eq(null, Hangout.senderName(false, "party-open", "alice#k1", listed()), "room party-open");
        T.eq(null, Hangout.senderName(false, "party-closed", "alice#k1", listed()), "room party-closed");
        T.eq(null, Hangout.senderName(false, "game-over", "alice#k1", listed()), "room game-over");
    }

    public static void testAPrivateMessageCountsOnlyUnderTheListedName() {
        T.eq("Bob", Hangout.senderName(true, "game-over", "bob#k2", listed()), "private game-over");
        T.eq(null, Hangout.senderName(true, "msg", "mallory#k9", listed()), "RomM lists no name for it");
    }
}
