package com.yosemite.arcade;

/**
 * Where the stream screen's game is, written in one place (review 2026-12-08, SM-K3): the phase moves only through
 * the moves below, each named for what happened. It was five flags written all over StreamActivity (playing, ending,
 * serverEnded, spotWaiting, the phase an end began in). Two facts outlive the phase they were learnt in, because the
 * end still reads them: whether the game ran (its picture came up; a problem page in its place takes that back) and
 * whether RomM ended it (then nothing more goes to RomM). The problem page (the loading screen's own) and a phone's
 * player stepping away (StreamAway, which keeps its own clock) stay with their owners and come into the reading
 * (now) as they are. Plain Java, any thread.
 */
final class GamePhase {

    /** STARTING, WAITING_FOR_SPOT, PLAYING, ENDED_BY_SERVER or ENDING; never back from ENDING. */
    private volatile StreamPhase phase = StreamPhase.STARTING;
    private volatile boolean ran;
    private volatile boolean rommEnded;
    /** The reading when the end began, for the event log's summary. */
    private volatile StreamPhase before = StreamPhase.STARTING;

    /**
     * The one reading (StreamPhase.of, which decides when two hold at once). problem: a problem page is up; away: a
     * phone's player stepped away.
     */
    StreamPhase now(boolean problem, boolean away) {
        StreamPhase p = phase;
        return StreamPhase.of(p == StreamPhase.ENDING, rommEnded, problem, away, p == StreamPhase.WAITING_FOR_SPOT, ran);
    }

    /** On the way out: the end began (a save and quit, a release, a let-go). */
    boolean ending() { return phase == StreamPhase.ENDING; }

    /** The game ran: its picture came up and the game showed. Still true while it ends, unless a problem page took its place. */
    boolean ran() { return ran; }

    /** RomM ended the game by itself (or my other device saved and quit it): nothing more goes to RomM for it. */
    boolean endedByRomm() { return rommEnded; }

    /** Waiting for a free spot: the start is asked again by itself. */
    boolean waitingForSpot() { return phase == StreamPhase.WAITING_FOR_SPOT; }

    /** The reading the end began in (STARTING before any end). */
    StreamPhase before() { return before; }

    // ---- the moves ----------------------------------------------------------------------------------------------

    /** The game showed (the loading screen went). */
    synchronized void runs() {
        ran = true;
        if (phase == StreamPhase.STARTING || phase == StreamPhase.WAITING_FOR_SPOT) phase = StreamPhase.PLAYING;
    }

    /** "Wait for a free spot": the start is asked again by itself. Not once the end began. */
    synchronized void waitForSpot() {
        if (phase != StreamPhase.ENDING) phase = StreamPhase.WAITING_FOR_SPOT;
    }

    /** The waiting stopped (Stop waiting, a spot came, another page took the waiting page's place). */
    synchronized void stopWaiting() {
        if (phase == StreamPhase.WAITING_FOR_SPOT) phase = StreamPhase.STARTING;
    }

    /** RomM ended the game, or found it over: kept through the end, which then calls RomM no more. */
    synchronized void rommEnded() {
        rommEnded = true;
        if (phase != StreamPhase.ENDING) phase = StreamPhase.ENDED_BY_SERVER;
    }

    /**
     * The end begins. reading: the phase it begins in, for the summary (null: keep the last one). False when it had
     * begun already: every end after the first does nothing.
     */
    synchronized boolean end(StreamPhase reading) {
        if (phase == StreamPhase.ENDING) return false;
        if (reading != null) before = reading;
        phase = StreamPhase.ENDING;
        return true;
    }

    /** A problem page took the game's place (after its end): the screen's keys are the page's now, not the game's. */
    synchronized void pictureGone() { ran = false; }
}
