package com.yosemite.arcade;

/**
 * GamePhase: the stream screen's phase is written by its moves alone (review 2026-12-08, SM-K3), and what the end
 * still needs (the game ran, RomM ended it) outlives the phase it was learnt in. StreamRole: rule 10 as a question.
 */
public class AGamesPhaseMovesOnlyThroughItsMoves {

    public static void testAStartThatWaitsForASpotThenRuns() {
        GamePhase g = new GamePhase();
        T.eq(StreamPhase.STARTING, g.now(false, false), "nothing yet");
        g.waitForSpot();
        T.yes(g.waitingForSpot(), "waiting");
        T.eq(StreamPhase.PROBLEM, g.now(true, false), "the waiting page is the loading screen's own page");
        T.eq(StreamPhase.WAITING_FOR_SPOT, g.now(false, false), "waiting, the page taken by a question");
        g.stopWaiting();
        T.eq(StreamPhase.STARTING, g.now(false, false), "a spot came: the start goes on");
        g.runs();
        T.yes(g.ran(), "the game showed");
        T.eq(StreamPhase.PLAYING, g.now(false, false), "playing");
        T.eq(StreamPhase.AWAY, g.now(false, true), "stepped away from it");
    }

    public static void testAnEndBeginsOnceAndKeepsWhereItBegan() {
        GamePhase g = new GamePhase();
        g.runs();
        T.yes(g.end(StreamPhase.AWAY), "the first end begins");
        T.no(g.end(StreamPhase.PLAYING), "a second does nothing");
        T.eq(StreamPhase.AWAY, g.before(), "the summary names where it began");
        T.yes(g.ending(), "on the way out");
        T.yes(g.ran(), "a game that showed is still one that ran while it ends");
        T.eq(StreamPhase.ENDING, g.now(true, true), "ending wins over a problem page and away");
        g.waitForSpot();
        T.no(g.waitingForSpot(), "no waiting once ending");
    }

    public static void testALetGoKeepsTheLastReading() {
        GamePhase g = new GamePhase();
        T.yes(g.end(null), "let go");
        T.eq(StreamPhase.STARTING, g.before(), "nothing said where");
    }

    public static void testRommsEndOutlivesThePhaseItCameIn() {
        GamePhase g = new GamePhase();
        g.runs();
        g.rommEnded();
        T.eq(StreamPhase.ENDED_BY_SERVER, g.now(true, true), "RomM ended it, over a problem page and away");
        g.end(g.now(false, false));
        T.yes(g.endedByRomm(), "the end still knows: it calls RomM no more");
        T.eq(StreamPhase.ENDED_BY_SERVER, g.before(), "and the summary says so");
    }

    public static void testAProblemPageTakesTheGamesKeys() {
        GamePhase g = new GamePhase();
        g.runs();
        g.end(g.now(false, false));
        g.pictureGone();
        T.no(g.ran(), "the problem page has the keys now");
        T.eq(StreamPhase.ENDING, g.now(true, false), "still on the way out");
    }

    public static void testOnlyTheHostSteersTheSharedPicture() {
        T.no(StreamRole.HOST.guest(), "the host is no guest");
        for (StreamRole r : new StreamRole[]{StreamRole.JOINED, StreamRole.INVITE, StreamRole.INVITE_WATCHING}) {
            T.yes(r.guest(), r + " is a guest: no host messages");
        }
        T.no(StreamRole.JOINED.byInvite(), "a Join is on our own server");
        T.yes(StreamRole.INVITE_WATCHING.byInvite(), "a watcher's link is an invite too");
        T.yes(StreamRole.INVITE_WATCHING.watchesOnly(), "and no seat comes");
        T.no(StreamRole.INVITE.watchesOnly(), "a player's link gets a seat");
    }
}
