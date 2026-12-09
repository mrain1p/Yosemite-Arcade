package com.yosemite.arcade;

import java.util.LinkedList;
import java.util.List;

/**
 * Review 2026-12-08 (room-media D7): the room sends our own chat lines back, and RoomLink dropped any incoming line
 * whose words matched one of our last ones, whoever wrote it. A "gg" of ours sent while the room was down stayed in
 * that list and swallowed the next friend's "gg". Now a line is ours by its seat-stamped sender (RoomLink.ownLine);
 * the words count only while either id isn't known yet.
 */
public final class AFriendsChatLineIsNeverTakenForOurOwn {

    private static List<String> sent(String... lines) {
        List<String> l = new LinkedList<>();
        for (String s : lines) l.add(s);
        return l;
    }

    public static void testAFriendsLineWithOurWordsIsShown() {
        List<String> sent = sent("gg");
        T.no(RoomLink.ownLine("friend-1", "me-1", sent, "gg"), "their gg is theirs");
        T.eq(1, sent.size(), "ours still waits for its echo");
    }

    public static void testOurOwnEchoIsDroppedAndForgotten() {
        List<String> sent = sent("gg");
        T.yes(RoomLink.ownLine("me-1", "me-1", sent, "gg"), "our echo");
        T.eq(0, sent.size(), "nothing left behind");
    }

    public static void testOurLineIsOursEvenWithWordsWeNoLongerKeep() {
        T.yes(RoomLink.ownLine("me-1", "me-1", sent(), "an old line"), "by sender, not by words");
    }

    public static void testWhileTheSenderIsUnknownTheWordsDecideOnce() {
        List<String> sent = sent("gg");
        T.yes(RoomLink.ownLine("", "me-1", sent, "gg"), "no sender id: by our words");
        T.no(RoomLink.ownLine("", "me-1", sent, "gg"), "only once");
        List<String> again = sent("lol");
        T.yes(RoomLink.ownLine("me-1", "", again, "lol"), "our own id not known yet: by our words");
        T.no(RoomLink.ownLine(null, null, again, "hi"), "words we never sent");
    }
}
