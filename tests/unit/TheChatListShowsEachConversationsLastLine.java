package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/** The chat screen's list (ChatLog.briefs): newest first, the last line as it reads, unread counts; and a line's state words. */
public class TheChatListShowsEachConversationsLastLine {

    private static final long NOW = 1_800_000_000_000L;

    private static ChatLog.Line line(String from, String text, long at, boolean mine) {
        ChatLog.Line l = new ChatLog.Line();
        l.from = from;
        l.text = text;
        l.at = at;
        l.mine = mine;
        l.wid = from + at;
        return l;
    }

    private static ChatLog.Talk talk(String key, String title) {
        ChatLog.Talk t = new ChatLog.Talk();
        t.key = key;
        t.title = title;
        return t;
    }

    public static void testNewestFirstWithTheLastLineAsItReads() {
        List<ChatLog.Talk> all = new ArrayList<>();
        ChatLog.Talk sam = talk("p:sam", "Sam");
        ChatLog.add(sam, line("Sam", "Want to play?", NOW, false));
        ChatLog.add(sam, line("", "Sure", NOW + 10, true));
        ChatLog.Talk party = talk("party:p1", "Jo’s party");
        ChatLog.add(party, line("Jo", "GG", NOW + 20, false));
        ChatLog.Talk news = talk("party:p2", "Al’s party");
        ChatLog.add(news, line("", "Al started Mario Kart", NOW - 50, false));
        all.add(sam);
        all.add(news);
        all.add(party);
        all.add(talk("p:empty", "Nobody")); // nothing in it: not listed
        List<ChatLog.Brief> b = ChatLog.briefs(all);
        T.eq(3, b.size(), "empty conversations are left out");
        T.eq("party:p1", b.get(0).key, "the newest first");
        T.eq("Jo: GG", b.get(0).last, "a party line says who wrote it");
        T.yes(b.get(0).party, "a party is marked");
        T.eq(1, b.get(0).unread, "one unread line");
        T.eq("You: Sure", b.get(1).last, "our own last line");
        T.eq(0, b.get(1).unread, "answering read it");
        T.eq("Al started Mario Kart", b.get(2).last, "a party's own news as it is");
        T.eq(0, b.get(2).unread, "news never counts as unread");
    }

    public static void testATitleIsAlwaysThere() {
        List<ChatLog.Talk> all = new ArrayList<>();
        ChatLog.Talk t = talk("p:sam", "");
        ChatLog.add(t, line("Sam", "hi", NOW, false));
        all.add(t);
        T.eq("sam", ChatLog.briefs(all).get(0).title, "a person's key gives the name");
    }

    public static void testWhatALineWeWroteSays() {
        T.eq("Waiting for Sam", ChatLog.stateWord("waiting", "Sam"), "kept until they are on");
        T.eq("Not delivered", ChatLog.stateWord("failed", "Sam"), "too old or dropped");
        T.eq("Sent", ChatLog.stateWord("sent", "Sam"), "a waiting one went");
        T.eq("", ChatLog.stateWord("", "Sam"), "an ordinary line says nothing");
    }
}
