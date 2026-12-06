package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/** Messages a phone keeps for someone away (OutboxQueue): in order, once, never too old, at most 20 a person. */
public class AWaitingMessageGoesOnceToItsOwnPerson {

    private static final long NOW = 1_800_000_000_000L;

    private static OutboxQueue.Item item(String to, String text, long wrote) {
        OutboxQueue.Item i = new OutboxQueue.Item();
        i.to = to;
        i.text = text;
        i.wid = to + "-" + text;
        i.wrote = wrote;
        return i;
    }

    public static void testTheOldestGoesFirst() {
        List<OutboxQueue.Item> q = new ArrayList<>();
        OutboxQueue.add(q, item("Sam", "one", NOW));
        OutboxQueue.add(q, item("Jo", "hi Jo", NOW + 1));
        OutboxQueue.add(q, item("sam", "two", NOW + 2));
        T.eq("one", OutboxQueue.next(q, "SAM").text, "Sam's first message first (names in any case)");
        T.yes(OutboxQueue.done(q, "Sam-one"), "it went");
        T.eq("two", OutboxQueue.next(q, "Sam").text, "then the second");
        T.eq("hi Jo", OutboxQueue.next(q, "Jo").text, "Jo's is Jo's");
    }

    public static void testOneThatWentNeverGoesAgain() {
        List<OutboxQueue.Item> q = new ArrayList<>();
        OutboxQueue.add(q, item("Sam", "one", NOW));
        T.yes(OutboxQueue.done(q, "Sam-one"), "went once");
        T.no(OutboxQueue.done(q, "Sam-one"), "not a second time");
        T.yes(OutboxQueue.next(q, "Sam") == null, "nothing left for Sam");
    }

    public static void testNothingGoesToAnOlderAppOrSomeoneAway() {
        T.yes(OutboxQueue.canDeliver(true, true, false), "both on, a new enough app");
        T.no(OutboxQueue.canDeliver(true, true, true), "their Yosemite Arcade is too old for a private message");
        T.no(OutboxQueue.canDeliver(true, false, false), "they aren't there (or only RomM still lists them)");
        T.no(OutboxQueue.canDeliver(false, true, false), "we aren't in the hangout");
    }

    public static void testADayOldMessageNoLongerGoes() {
        List<OutboxQueue.Item> q = new ArrayList<>();
        OutboxQueue.add(q, item("Sam", "old", NOW - OutboxQueue.KEEP_MS - 1));
        OutboxQueue.add(q, item("Sam", "new", NOW - 1000));
        List<OutboxQueue.Item> gone = OutboxQueue.expire(q, NOW);
        T.eq(1, gone.size(), "one too old");
        T.eq("old", gone.get(0).text, "the old one");
        T.eq("new", OutboxQueue.next(q, "Sam").text, "the new one still waits");
    }

    public static void testAtMostTwentyAPerson() {
        List<OutboxQueue.Item> q = new ArrayList<>();
        OutboxQueue.add(q, item("Jo", "keep", NOW));
        for (int i = 0; i < OutboxQueue.PER_PERSON; i++) OutboxQueue.add(q, item("Sam", "m" + i, NOW + i));
        List<OutboxQueue.Item> dropped = OutboxQueue.add(q, item("Sam", "last", NOW + 100));
        T.eq(1, dropped.size(), "one fell off");
        T.eq("m0", dropped.get(0).text, "Sam's oldest");
        T.eq("keep", OutboxQueue.next(q, "Jo").text, "someone else's stays");
        T.eq(OutboxQueue.PER_PERSON + 1, q.size(), "20 for Sam and Jo's one");
        T.eq(2, OutboxQueue.recipients(q).size(), "two people wait");
    }
}
