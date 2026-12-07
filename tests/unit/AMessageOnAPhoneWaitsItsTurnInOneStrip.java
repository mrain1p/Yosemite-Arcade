package com.yosemite.arcade;

/**
 * NoteQueue: a phone's messages and notices share one strip, one at a time. A line someone says comes before any
 * notice and cuts one short; lines never cut each other. With the chat open nothing shows, and a line of the
 * conversation it lists counts as read; opening it (or tapping the strip, or the menu's Party tab) reads them. A notice
 * that waited too long goes, unless it must be seen. And where the strip goes across: the middle of the screen, else
 * the middle of the room beside the bar.
 */
public final class AMessageOnAPhoneWaitsItsTurnInOneStrip {

    public static void testALineShowsForItsTimeThenTheNext() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", NoteQueue.GAME, 0, false);
        q.message("Jo", "yo", NoteQueue.GAME, 10, false);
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
        q.message("Sam", "hello", NoteQueue.GAME, 500, false);
        T.eq("hello", q.advance(600, false, true).text, "the line comes at once, before the waiting notice");
        T.eq("Your mic is on", q.advance(600 + NoteQueue.MESSAGE_MS, false, true).text, "the notice after it");
    }

    public static void testOnlyTheNewestSeatIsSaid() {
        NoteQueue q = new NoteQueue();
        q.notice("Your camera is on", 3000, false, null, 0);
        q.notice("You're watching. The host can give you a player seat.", 3000, "seat", 10);
        T.eq("Your camera is on", q.advance(20, false, true).text, "the camera notice first");
        q.notice("You're player 1", 3000, "seat", 500);
        T.eq("You're player 1", q.advance(20 + 3000, false, true).text, "the seat that holds now, not the one before");
        T.eq(null, q.advance(20 + 6000, false, true), "and 'watching' never comes after it");
    }

    public static void testANewerSeatEndsTheOneUp() {
        NoteQueue q = new NoteQueue();
        q.notice("You're watching. The host can give you a player seat.", 3000, "seat", 0);
        T.eq("seat", q.advance(0, false, true).kind, "the watching notice is up");
        q.notice("You're player 2", 3000, "seat", 400);
        T.eq("You're player 2", q.advance(400, false, true).text, "replaced at once");
        q.notice("You're player 2", 3000, "seat", 600);
        T.eq("You're player 2", q.advance(700, false, true).text, "the same seat again keeps the one up");
        T.eq(null, q.advance(400 + 3000, false, true), "and isn't said twice");
    }

    public static void testALineNeverCutsAnotherLine() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "one", NoteQueue.GAME, 0, false);
        NoteQueue.Note first = q.advance(0, false, true);
        q.message("Jo", "two", NoteQueue.GAME, 100, false);
        T.yes(q.advance(200, false, true) == first, "the line up keeps its time");
    }

    public static void testWithTheChatOpenALineIsInTheListOnly() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", NoteQueue.GAME, 0, true);
        T.eq(0, q.unread(), "no count: it is read in the open chat");
        T.eq(null, q.advance(0, true, true), "no strip over the chat");
        T.eq(null, q.advance(0, false, true), "nothing waits for later either");
    }

    public static void testTheCountGrowsUntilTheChatOpens() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "a", NoteQueue.GAME, 0, false);
        q.message("Sam", "b", NoteQueue.GAME, 0, false);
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
        q.message("Sam", "hi", NoteQueue.GAME, 0, false);
        T.eq(null, q.advance(0, false, false), "a dialog is up: nothing");
        T.yes(q.waits(), "the line waits");
        T.eq("hi", q.advance(30_000, false, true).text, "a line never grows old");
    }

    public static void testALineUpKeepsItsTimeThroughAMomentWithoutRoom() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", NoteQueue.GAME, 0, false);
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
        for (int i = 0; i < 6; i++) q.message("Sam", "line " + i, NoteQueue.GAME, i, false);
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
        T.eq(NoteQueue.NOTICE_MAX_MS, r.endsAt(), "about 4 s at most: a passing notice");
    }

    public static void testOnlyAMessageOrANoticeWithAnActionTakesATap() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "hi", NoteQueue.GAME, 0, false);
        q.notice("Sam joined", 3000, false, null, 0);
        q.notice("Jo asks to join", 3000, false, () -> { }, 0);
        T.yes(q.advance(0, false, true).tappable(), "a message opens the chat");
        q.done();
        T.no(q.advance(1, false, true).tappable(), "a plain notice lets a finger through");
        q.done();
        T.yes(q.advance(2, false, true).tappable(), "an ask to join opens where it is answered");
    }

    // ---- 0.27.20 review ----

    /**
     * In a party's game the bar's chat lists the party. Alex's private message came while it was open: nothing showed,
     * nothing counted, and the list didn't have it. A line the open chat doesn't list now waits for it to close.
     */
    public static void testALineTheOpenChatDoesntListWaitsForItToClose() {
        NoteQueue q = new NoteQueue();
        q.message("Alex", "hey", NoteQueue.GAME, 0, false); // (the chat is open on the party: not listed)
        T.eq(null, q.advance(0, true, true), "nothing over the open chat");
        T.eq(1, q.unread(NoteQueue.GAME), "still unread");
        T.eq(0, q.unread(NoteQueue.PARTY), "the party's chat has nothing new");
        q.read(NoteQueue.PARTY); // (the chat it was open on)
        T.eq("hey", q.advance(10, false, true).text, "shown once the chat closes");
    }

    public static void testOpeningTheChatReadsOnlyItsOwnConversation() {
        NoteQueue q = new NoteQueue();
        q.message("Sam", "ready?", NoteQueue.PARTY, 0, false);
        q.message("Alex", "hey", NoteQueue.GAME, 0, false);
        T.eq(2, q.unread(), "two unread in all");
        q.read(NoteQueue.PARTY);
        T.eq(0, q.unread(NoteQueue.PARTY), "the party's line is read");
        T.eq(1, q.unread(NoteQueue.GAME), "Alex's isn't: the party's chat doesn't list it");
        T.eq("hey", q.advance(1, false, true).text, "and it still shows");
        q.read();
        T.eq(0, q.unread(), "the menu's Party tab reads them all");
    }

    public static void testALineUpWhenTheChatOpensComesBackIfTheChatDoesntListIt() {
        NoteQueue q = new NoteQueue();
        q.message("Alex", "hey", NoteQueue.GAME, 0, false);
        T.eq("hey", q.advance(0, false, true).text, "up");
        q.read(NoteQueue.PARTY);
        T.eq(null, q.advance(100, true, true), "the chat opened on the party: it steps aside");
        T.eq("hey", q.advance(200, false, true).text, "and comes back once it closes");
    }

    /** "Alex asks to join" was cut for good by a party line 300 ms later, and dropped after 10 s of waiting. */
    public static void testAnAskToJoinComesBackAfterALineAndNeverGrowsOld() {
        NoteQueue q = new NoteQueue();
        q.notice("Alex asks to join  ·  tap to answer", 12_000, false, () -> { }, 0);
        T.eq(12_000L, q.advance(0, false, true).ms, "an ask shows as long as its caller asked");
        q.message("Sam", "go go", NoteQueue.PARTY, 300, false);
        T.eq("go go", q.advance(300, false, true).text, "the line cuts it short");
        NoteQueue.Note back = q.advance(300 + NoteQueue.MESSAGE_MS, false, true);
        T.eq("Alex asks to join  ·  tap to answer", back.text, "then the ask is back");
        NoteQueue w = new NoteQueue();
        w.notice("Alex asks to join  ·  tap to answer", 12_000, false, () -> { }, 0);
        T.eq(null, w.advance(0, true, true), "the chat is open: it waits");
        T.yes(w.advance(60_000, false, true) != null, "however long: it never grows old");
    }

    public static void testAnAskGoesOnceTheMenusPartyTabIsOpen() {
        NoteQueue q = new NoteQueue();
        q.notice("Alex asks to join  ·  tap to answer", 12_000, false, () -> { }, 0);
        q.notice("Your mic is on", 3000, false, null, 0);
        q.answered();
        T.eq("Your mic is on", q.advance(0, false, true).text, "answered there: the ask doesn't come back, other news stays");
    }

    public static void testANoticeSaidOnceIsKeptLikeAnAsk() {
        NoteQueue q = new NoteQueue();
        q.notice("Others can only ask to join", 12_000, false, null, 0, true);
        q.notice("a", 3000, false, null, 1);
        q.notice("b", 3000, false, null, 2);
        q.notice("c", 3000, false, null, 3);
        q.notice("d", 3000, false, null, 4);
        T.eq("Others can only ask to join", q.advance(NoteQueue.STALE_MS + 10, false, true).text,
                "never pushed out by passing notices, never too old");
    }

    public static void testLongWordsShowLonger() {
        NoteQueue q = new NoteQueue();
        String words = "Your mic and camera are on: tap Mic or Camera to turn them off, then on again whenever";
        q.notice(words, 3000, false, null, 0);
        T.yes(q.advance(0, false, true).ms > NoteQueue.NOTICE_MAX_MS, "more than 60 characters: longer to read");
        T.eq(NoteQueue.LONGEST_MS, NoteQueue.readMs(new String(new char[400]).replace((char) 0, 'x'), 4000), "never past the longest");
        T.eq(4000L, NoteQueue.readMs("short", 4000), "short words: their own time");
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
