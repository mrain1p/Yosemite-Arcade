package com.yosemite.arcade;

/**
 * NoteQueue: a phone's messages and notices share one strip, one at a time. A line someone says comes before any
 * notice and cuts one short; lines never cut each other. With the chat open nothing shows and nothing counts as
 * unread; opening it (or tapping the strip, or the menu's Party tab) reads them all. A notice that waited too long
 * goes. And where the strip goes across: the middle of the screen, else the middle of the room beside the bar.
 */
public final class AMessageOnAPhoneWaitsItsTurnInOneStrip {

    public static void testALineShowsForItsTimeThenTheNext() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", 0, false);
        q.message("Jo", "yo", 10, false);
        NoteQueue.Note n = q.advance(20, false, true);
        T.eq("hi", n.text, "the first line first");
        T.eq("Sam", n.who, "who said it");
        T.yes(q.advance(20 + NoteQueue.MESSAGE_MS - 1, false, true) == n, "it stays its whole time");
        T.eq("yo", q.advance(20 + NoteQueue.MESSAGE_MS, false, true).text, "then the next one");
        T.eq(null, q.advance(20 + 2 * NoteQueue.MESSAGE_MS, false, true), "then nothing");
    }

    public static void testALineCutsANoticeShortAndGoesFirst() {
        NoteQueue q = new NoteQueue();
        q.notice("Sam joined", 3000, false, null, 0);
        q.notice("Your mic is on", 3000, false, null, 0);
        T.eq("Sam joined", q.advance(0, false, true).text, "a notice shows");
        q.message("Sam", "hello", 500, false);
        T.eq("hello", q.advance(600, false, true).text, "the line comes at once, before the waiting notice");
        T.eq("Your mic is on", q.advance(600 + NoteQueue.MESSAGE_MS, false, true).text, "the notice after it");
    }

    public static void testALineNeverCutsAnotherLine() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "one", 0, false);
        NoteQueue.Note first = q.advance(0, false, true);
        q.message("Jo", "two", 100, false);
        T.yes(q.advance(200, false, true) == first, "the line up keeps its time");
    }

    public static void testWithTheChatOpenALineIsInTheListOnly() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", 0, true);
        T.eq(0, q.unread(), "no count: it is read in the open chat");
        T.eq(null, q.advance(0, true, true), "no strip over the chat");
        T.eq(null, q.advance(0, false, true), "nothing waits for later either");
    }

    public static void testTheCountGrowsUntilTheChatOpens() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "a", 0, false);
        q.message("Sam", "b", 0, false);
        T.eq(2, q.unread(), "two unread");
        q.advance(0, false, true);
        q.read();
        T.eq(0, q.unread(), "opening the chat clears it");
        T.eq(null, q.current(), "the strip goes");
        T.eq(null, q.advance(1, false, true), "and the lines that waited are read too");
    }

    public static void testNoticesWaitWhileTheChatIsOpenButGrowOld() {
        NoteQueue q = new NoteQueue();
        q.notice("State saved", 3000, false, null, 0);
        T.eq(null, q.advance(0, true, true), "nothing over the open chat");
        q.read();
        T.eq("State saved", q.advance(1000, false, true).text, "a notice is still news once the chat closes");
        NoteQueue old = new NoteQueue();
        old.notice("Sam joined", 3000, false, null, 0);
        T.eq(null, old.advance(NoteQueue.STALE_MS, false, true), "one that waited too long is old news");
        T.no(old.waits(), "and is gone");
    }

    public static void testNoRoomNothingShowsAndItWaits() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", 0, false);
        T.eq(null, q.advance(0, false, false), "a dialog is up: nothing");
        T.yes(q.waits(), "the line waits");
        T.eq("hi", q.advance(30_000, false, true).text, "a line never grows old");
    }

    public static void testALineUpKeepsItsTimeThroughAMomentWithoutRoom() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", 0, false);
        NoteQueue.Note n = q.advance(0, false, true);
        T.eq(null, q.advance(100, false, false), "the phone turns: nowhere to show it for a moment");
        T.yes(q.advance(200, false, true) == n, "back, it is still up (not lost)");
        T.eq(null, q.advance(NoteQueue.MESSAGE_MS, false, true), "and goes when its time is over");
    }

    public static void testTheSameNoticeIsNotSaidTwice() {
        NoteQueue q = new NoteQueue();
        q.notice("Saving…", 3000, false, null, 0);
        q.notice("Saving…", 3000, false, null, 10);
        q.advance(10, false, true);
        T.no(q.waits(), "one of them");
        q.notice("Saving…", 3000, false, null, 20);
        T.no(q.waits(), "not again while it is up");
    }

    public static void testOnlySoManyWait() {
        NoteQueue q = new NoteQueue();
        for (int i = 0; i < 6; i++) q.message("Sam", "line " + i, i, false);
        T.eq(6, q.unread(), "every line counts");
        T.eq("line 3", q.advance(10, false, true).text, "the oldest waiting lines went (they are in the chat)");
        NoteQueue n = new NoteQueue();
        for (int i = 0; i < 5; i++) n.notice("notice " + i, 3000, false, null, i);
        T.eq("notice 2", n.advance(10, false, true).text, "the oldest notices went");
    }

    public static void testANoticeTakesItsCallersTimeWithinBounds() {
        NoteQueue q = new NoteQueue();
        q.notice("short", 500, false, null, 0);
        q.advance(0, false, true);
        T.eq(NoteQueue.NOTICE_MIN_MS, q.endsAt(), "at least the shortest");
        NoteQueue r = new NoteQueue();
        r.notice("long", 12_000, false, null, 0);
        r.advance(0, false, true);
        T.eq(NoteQueue.NOTICE_MAX_MS, r.endsAt(), "about 4 s at most: it is one line");
    }

    public static void testOnlyAMessageOrANoticeWithAnActionTakesATap() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", 0, false);
        q.notice("Sam joined", 3000, false, null, 0);
        q.notice("Jo asks to join", 3000, false, () -> { }, 0);
        T.yes(q.advance(0, false, true).tappable(), "a message opens the chat");
        q.done();
        T.no(q.advance(1, false, true).tappable(), "a plain notice lets a finger through");
        q.done();
        T.yes(q.advance(2, false, true).tappable(), "an ask to join opens where it is answered");
    }

    public static void testAcrossTheMiddleWhenItFits() {
        T.eq(new int[]{200, 600}, NoteQueue.across(1000, 16, 984, 600), "the screen's middle");
        T.eq(new int[]{16, 968}, NoteQueue.across(1000, 16, 984, 2000), "no wider than the room");
    }

    public static void testAcrossBesideTheBar() {
        // a bar to 400 on the left: the middle (300..700) would lie over it, so the middle of what is left
        T.eq(new int[]{496, 400}, NoteQueue.across(1000, 408, 984, 400), "beside the bar, in its own middle");
        T.eq(new int[]{408, 576}, NoteQueue.across(1000, 408, 984, 900), "the whole room beside the bar");
        T.eq(0, NoteQueue.across(1000, 600, 500, 400)[1], "no room: nothing");
    }
}
