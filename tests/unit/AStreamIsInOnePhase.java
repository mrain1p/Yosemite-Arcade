package com.yosemite.arcade;

/**
 * The stream player's flags read as one phase (StreamPhase.of). Review 2026-12-08: the same combinations were
 * worked out in a dozen places, each slightly differently (a problem shown while ending, a "reconnecting" step
 * over a problem page).
 */
public class AStreamIsInOnePhase {
    public static void testFromStartToPlaying() {
        T.eq(StreamPhase.STARTING, StreamPhase.of(false, false, false, false, false, false), "nothing yet");
        T.eq(StreamPhase.WAITING_FOR_SPOT, StreamPhase.of(false, false, false, false, true, false), "the console is taken");
        T.eq(StreamPhase.PLAYING, StreamPhase.of(false, false, false, false, false, true), "the picture is on");
    }

    public static void testEndingWinsOverEverything() {
        T.eq(StreamPhase.ENDING, StreamPhase.of(true, true, true, true, true, true), "on the way out");
        T.eq(StreamPhase.ENDING, StreamPhase.of(true, false, true, false, false, false), "a problem page while leaving is still leaving");
    }

    public static void testEndedByRomMWinsOverAProblemAndPlaying() {
        T.eq(StreamPhase.ENDED_BY_SERVER, StreamPhase.of(false, true, true, false, false, true), "RomM ended it");
    }

    public static void testAProblemWinsOverWaitingAndPlaying() {
        T.eq(StreamPhase.PROBLEM, StreamPhase.of(false, false, true, false, true, true), "a problem page is up");
    }

    public static void testAwayIsOnlyARunningGame() {
        T.eq(StreamPhase.AWAY, StreamPhase.of(false, false, false, true, false, true), "stepped away from a running game");
        T.eq(StreamPhase.STARTING, StreamPhase.of(false, false, false, true, false, false), "stepped away before it ran");
    }

    public static void testWhatCanStillBeEnded() {
        T.yes(StreamPhase.PLAYING.live(), "playing");
        T.yes(StreamPhase.PROBLEM.live(), "a problem page may still hold the console");
        T.no(StreamPhase.ENDING.live(), "ending");
        T.no(StreamPhase.ENDED_BY_SERVER.live(), "ended by RomM");
    }

    public static void testWhatCountsAsBeingInTheGame() {
        T.yes(StreamPhase.PLAYING.inGame(), "playing");
        T.yes(StreamPhase.AWAY.inGame(), "stepped away, the game still runs");
        T.no(StreamPhase.STARTING.inGame(), "no picture yet");
        T.no(StreamPhase.WAITING_FOR_SPOT.inGame(), "waiting for the console");
        T.no(StreamPhase.PROBLEM.inGame(), "a problem page is over the picture");
        T.no(StreamPhase.ENDED_BY_SERVER.inGame(), "RomM ended it");
        T.no(StreamPhase.ENDING.inGame(), "leaving");
    }
}
