package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/** A phone's chat history (ChatLog): 40 conversations, 200 lines each, 30 days; unread is only what others wrote. */
public class ChatHistoryKeepsItsLimitsAndCountsUnread {

    private static final long DAY = 24 * 3600_000L, NOW = 1_800_000_000_000L;

    private static ChatLog.Line line(String from, String text, long at, boolean mine, String wid) {
        ChatLog.Line l = new ChatLog.Line();
        l.from = from;
        l.text = text;
        l.at = at;
        l.mine = mine;
        l.wid = wid;
        return l;
    }

    private static ChatLog.Talk talk(String key) {
        ChatLog.Talk t = new ChatLog.Talk();
        t.key = key;
        return t;
    }

    public static void testTheSameMessageTwiceIsKeptOnce() {
        ChatLog.Talk t = talk("p:sam");
        T.yes(ChatLog.add(t, line("Sam", "Want to play?", NOW, false, "w1")), "first copy kept");
        T.no(ChatLog.add(t, line("Sam", "Want to play?", NOW + 500, false, "w1")), "same wid again (sent again while waiting)");
        T.eq(1, t.lines.size(), "one line");
    }

    public static void testAReactionSentTwiceIsTwoLines() {
        ChatLog.Talk t = talk("p:sam");
        ChatLog.add(t, line("Sam", "👍", NOW, false, "a"));
        ChatLog.add(t, line("Sam", "👍", NOW + 100, false, "b"));
        T.eq(2, t.lines.size(), "two different messages with the same words");
    }

    public static void testLinesStayInTimeOrder() {
        ChatLog.Talk t = talk("p:sam");
        ChatLog.add(t, line("Sam", "second", NOW + 10, false, "2"));
        ChatLog.add(t, line("Sam", "first", NOW, false, "1")); // a message that waited arrives later
        T.eq("first", t.lines.get(0).text, "the older one first");
    }

    public static void testOnlyOthersLinesAfterLastReadAreUnread() {
        ChatLog.Talk t = talk("party:p1");
        ChatLog.add(t, line("Sam", "old", NOW - 1000, false, "1"));
        t.lastRead = NOW; // read after the old line came
        ChatLog.add(t, line("Sam", "new", NOW + 1000, false, "2"));
        ChatLog.add(t, line("", "Jo joined the party", NOW + 2000, false, "3"));
        T.eq(1, ChatLog.unread(t), "one line by someone after the last read; news lines don't count");
        ChatLog.add(t, line("Me", "hi", NOW + 3000, true, "4"));
        T.eq(0, ChatLog.unread(t), "writing in it reads it");
    }

    public static void testAMessageThatWaitedIsUnreadAndLast() {
        // Sam wrote at 10:00 while I was away; I wrote to Sam at 10:30; Sam's waiting message arrives at 11:00
        long ten = NOW, tenThirty = NOW + 30 * 60_000L;
        List<ChatLog.Talk> all = new ArrayList<>();
        ChatLog.Talk t = talk("p:sam");
        t.title = "Sam";
        all.add(t);
        ChatLog.add(t, line("", "Are you on?", tenThirty, true, "mine"));
        T.yes(ChatLog.add(t, line("Sam", "Want to play?", ten, false, "w1")), "kept");
        T.eq(1, ChatLog.unread(t), "it came after I read the conversation: unread");
        T.eq("Want to play?", t.lines.get(t.lines.size() - 1).text, "it goes at the end");
        T.eq("Want to play?", ChatLog.briefs(all).get(0).last, "the list shows it as the last line");
        T.no(ChatLog.add(t, line("Sam", "Want to play?", ten, false, "w1")), "the same message again is still kept once");
    }

    public static void testThirtyDaysAndTwoHundredLines() {
        List<ChatLog.Talk> all = new ArrayList<>();
        ChatLog.Talk t = talk("p:sam");
        all.add(t);
        ChatLog.add(t, line("Sam", "ancient", NOW - 31 * DAY, false, "old"));
        for (int i = 0; i < 250; i++) ChatLog.add(t, line("Sam", "m" + i, NOW - 1000 + i, false, "w" + i));
        ChatLog.trim(all, NOW);
        T.eq(ChatLog.MAX_LINES, t.lines.size(), "the newest 200 lines");
        T.eq("m249", t.lines.get(t.lines.size() - 1).text, "the newest is kept");
        T.no(t.lines.get(0).text.equals("ancient"), "older than 30 days is gone");
    }

    public static void testFortyConversationsTheMostRecent() {
        List<ChatLog.Talk> all = new ArrayList<>();
        for (int i = 0; i < 45; i++) {
            ChatLog.Talk t = talk("p:n" + i);
            ChatLog.add(t, line("n" + i, "hi", NOW - 100_000 + i, false, "w" + i));
            all.add(t);
        }
        ChatLog.Talk gone = talk("p:empty");
        all.add(gone);
        ChatLog.trim(all, NOW);
        T.eq(ChatLog.MAX_TALKS, all.size(), "40 kept");
        T.eq("p:n44", all.get(0).key, "most recent first");
        T.yes(ChatLog.find(all, "p:n0") == null, "the oldest went");
        T.yes(ChatLog.find(all, "p:empty") == null, "an empty one went");
    }

    public static void testUnreadTotalAddsUp() {
        List<ChatLog.Talk> all = new ArrayList<>();
        ChatLog.Talk a = talk("p:a"), b = talk("p:b");
        ChatLog.add(a, line("A", "1", NOW, false, "1"));
        ChatLog.add(b, line("B", "2", NOW, false, "2"));
        ChatLog.add(b, line("B", "3", NOW + 1, false, "3"));
        all.add(a);
        all.add(b);
        T.eq(3, ChatLog.unreadTotal(all), "1 + 2");
        T.eq("p:sam", ChatLog.personKey("Sam"), "a person's key is lower-case");
    }
}
