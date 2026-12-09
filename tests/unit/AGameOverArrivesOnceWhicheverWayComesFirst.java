package com.yosemite.arcade;

/**
 * GameEnd: a game's end found from here arrives four ways, in any order; each ordering does the right thing once.
 * (These are the orderings fixed one by one on 2026-12-07.)
 */
public final class AGameOverArrivesOnceWhicheverWayComesFirst {

    private static final Object WORD = new Object();

    public static void testTheHostsWordAfterTheRoomsEndEndsTheWaitAtOnce() {
        GameEnd e = new GameEnd();
        T.eq(GameEnd.Act.START, e.hostOver(null, false, false, false), "the room's end: begin");
        T.yes(e.waitForHostWord(true), "no word yet: a moment for it");
        T.eq(GameEnd.Act.NOW, e.hostOver(WORD, true, true, false), "the word comes: end now");
        T.yes(e.hostSaid(), "the host said it ended it");
        T.eq(GameEnd.Act.NOTHING, e.hostOver(null, true, false, false), "a third word: nothing more");
    }

    public static void testTheHostsWordFirstNeedsNoWait() {
        GameEnd e = new GameEnd();
        T.eq(GameEnd.Act.START, e.hostOver(WORD, true, true, false), "the word first: begin");
        T.no(e.waitForHostWord(true), "the word is here: no wait");
        T.eq(GameEnd.Act.NOTHING, e.hostOver(null, false, false, false), "the room's end after it: nothing");
        T.yes(e.hostWord() == WORD, "the word is kept for the card");
    }

    public static void testAServerEndIsNotTheHostSayingSo() {
        GameEnd e = new GameEnd();
        e.hostOver(WORD, true, false, false); // the host's app said the server ended it
        T.no(e.hostSaid(), "not 'the host ended the game'");
    }

    public static void testAGuestWhoLeftHearsNothing() {
        GameEnd e = new GameEnd();
        T.eq(GameEnd.Act.NOTHING, e.hostOver(WORD, true, true, true), "left already");
        T.no(e.over(), "and nothing is over from here");
    }

    public static void testOwnGameFoundOverThenSavedOnAnotherSaysWhatHappened() {
        GameEnd e = new GameEnd();
        T.yes(e.ownOver(false), "a heartbeat's 404: begin, waiting for the word");
        T.yes(e.savedOnAnother(true), "the other device's word: say so now");
        T.yes(e.savedElsewhere(), "saved elsewhere, not 'Session ended'");
        T.no(e.savedOnAnother(true), "said once");
    }

    public static void testSavedOnAnotherFirstThenA404DoesNothingMore() {
        GameEnd e = new GameEnd();
        T.yes(e.savedOnAnother(true), "the word first");
        T.no(e.ownOver(false), "the 404 after it: nothing more");
    }

    public static void testTwo404sBeginOnce() {
        GameEnd e = new GameEnd();
        T.yes(e.ownOver(false), "first");
        T.no(e.ownOver(false), "second");
    }

    public static void testAWordThisScreenNeedNotHeedIsIgnored() {
        GameEnd e = new GameEnd();
        T.no(e.savedOnAnother(false), "this screen ended it itself");
        T.no(e.over(), "still running as far as this goes");
    }

    public static void testAskAtMostOneAtATimeAndOneEveryFiveSeconds() {
        GameEnd e = new GameEnd();
        T.eq(GameEnd.Act.START, e.ask(1000, false), "first drop: ask");
        T.eq(GameEnd.Act.NOW, e.ask(1500, false), "another drop meanwhile: the ask under way decides");
        e.answered();
        T.eq(GameEnd.Act.NOTHING, e.ask(3000, false), "within 5 s: no new ask");
        T.eq(GameEnd.Act.START, e.ask(6000, false), "after 5 s: ask again");
    }

    public static void testTheWordWhileWaitingRunsTheWaitingEndOnce() {
        GameEnd e = new GameEnd();
        Runnable end = () -> { };
        e.hostOver(null, false, false, false);
        T.yes(e.waitForHostWord(true), "the room's end: a moment for the word");
        e.waitWith(end);
        T.eq(GameEnd.Act.NOW, e.hostOver(WORD, true, true, false), "the word comes");
        T.yes(e.takeWaiting() == end, "the waiting end is taken, to run now");
        T.yes(e.takeWaiting() == null, "and only once");
        T.eq(GameEnd.Act.NOTHING, e.hostOver(WORD, true, true, false), "another word: nothing waits, nothing more");
    }

    public static void testSavedOnAnotherTakesBackTheWaitingSessionEnded() {
        GameEnd e = new GameEnd();
        Runnable sessionEnded = () -> { };
        T.yes(e.ownOver(false), "a heartbeat's 404: begin");
        e.waitWith(sessionEnded);
        T.yes(e.savedOnAnother(true), "my other device's word");
        T.yes(e.takeWaiting() == sessionEnded, "'Session ended' is taken back, never shown");
        T.yes(e.takeWaiting() == null, "nothing left waiting");
    }

    public static void testAWaitThatRanOutLeavesNothingWaiting() {
        GameEnd e = new GameEnd();
        T.yes(e.ownOver(false), "begin");
        e.waitWith(() -> { });
        e.waited();
        T.yes(e.takeWaiting() == null, "the end ran: a late word takes nothing back");
        T.no(e.savedOnAnother(false), "and a word this screen need not heed changes nothing");
    }

    public static void testNoAskOnceOverOrLeaving() {
        GameEnd e = new GameEnd();
        T.eq(GameEnd.Act.NOTHING, e.ask(1000, true), "leaving");
        e.ownOver(false);
        T.eq(GameEnd.Act.NOTHING, e.ask(10_000, false), "over");
    }
}
