package com.yosemite.arcade;

/**
 * How a streamed game came to be over when this screen didn't end it, in one place. These ways arrive, in any order:
 *  - a guest: the host's word in the room (with its party) or in the hangout ("game-over"), the room's session_ended,
 *    or RomM and the seat asked after the picture dropped;
 *  - your own game: a heartbeat's 404 or an ask after a drop (RomM calls it over), and my other device's word that it
 *    saved and quit it ("game-ended"), which comes a moment after RomM already calls it over;
 *  - your own game: its emulator stopped on the seat (EmulatorStop: no picture and no sound with the connection up),
 *    while RomM still calls it running.
 * Each was its own flag with its own wait (hostOver, overElsewhere, savedElsewhere, overAsking...), and the orderings
 * between them took a dozen fixes in one day (review 2026-12-08, SM-K2). This decides, and keeps the one end that
 * waits for its word (waitWith); StreamGameOver shows it and finishes. Plain Java, main thread only.
 */
final class GameEnd {

    /** RUNNING: nothing says it's over. The others: over, and how it was found. */
    enum State { RUNNING, HOST_OVER, OWN_OVER, SAVED_ELSEWHERE, STOPPED }

    /** What the caller does with an arrival. */
    enum Act { START, NOW, NOTHING }

    /** At most one "is it still running?" ask after a drop every ASK_EVERY_MS. */
    static final long ASK_EVERY_MS = 5000;
    /** A guest whose game ended without the host's word yet: a moment for it (it says which party is the host's). */
    static final long HOST_WORD_MS = 800;
    /** Your own game found over: a moment for my other device's word before "Session ended". */
    static final long OWN_WORD_MS = 3000;
    /** "Connection lost" waits this long for an ask's answer, so a game that ended never shows it. */
    static final long ASK_ANSWER_MS = 2500;

    private State state = State.RUNNING;
    private boolean waiting;  // over, and waiting a moment for the word that says how
    private boolean asking;   // an ask after a drop is under way
    private long askedAt;
    private boolean hostSaid; // a guest: the host's app said it ended the game (not only the server)
    private Object hostWord;  // a guest: what the host said with its FRAME_END (its party), or null
    private Runnable later;   // the end waiting a moment for the word that says how (posted by the caller), or null

    State state() { return state; }

    /** Over, however it was found: no reconnects, no "Connection lost", nothing more asked. */
    boolean over() { return state != State.RUNNING; }

    /** My other device said it saved and quit this game (so the guests are not told the server ended it). */
    boolean savedElsewhere() { return state == State.SAVED_ELSEWHERE; }

    boolean hostSaid() { return hostSaid; }

    Object hostWord() { return hostWord; }

    // ---- a guest -------------------------------------------------------------------------------------------------

    /**
     * The host's game is over. word: the host's room word (null when it came another way); fromHost: the host's app
     * sent it; endedIt: it says the host ended it (PlayedWith.hostEnded); leftAlready: this screen is ending anyway.
     * START: begin the end (then waitForHostWord); NOW: the word came while waiting for it: end now; NOTHING.
     */
    Act hostOver(Object word, boolean fromHost, boolean endedIt, boolean leftAlready) {
        if (word != null) hostWord = word;
        if (endedIt) hostSaid = true;
        if (state == State.HOST_OVER) {
            if (waiting && (word != null || fromHost)) { waiting = false; return Act.NOW; }
            return Act.NOTHING;
        }
        if (leftAlready || state != State.RUNNING) return Act.NOTHING;
        state = State.HOST_OVER;
        return Act.START;
    }

    /** After START: wait for the host's word only when none came and one could (worthIt: a room up, in front...). */
    boolean waitForHostWord(boolean worthIt) {
        waiting = worthIt && hostWord == null;
        return waiting;
    }

    /** The wait ran out (or the word ended it): the end goes on, and nothing waits any more. */
    void waited() { waiting = false; later = null; }

    /** The end that now waits a moment for the word (the caller posts it too): at most one, kept until taken. */
    void waitWith(Runnable end) { later = end; }

    /**
     * The waiting end, taken back: the word came (hostOver's NOW: run it now; savedOnAnother: drop it, the word says
     * what happened). Null when none waits; a second take gets null, so it runs or is dropped once.
     */
    Runnable takeWaiting() {
        Runnable r = later;
        later = null;
        return r;
    }

    // ---- your own game -------------------------------------------------------------------------------------------

    /** RomM calls your own game over and this screen didn't end it. True: begin, waiting OWN_WORD_MS for the word. */
    boolean ownOver(boolean leftAlready) {
        if (leftAlready || state != State.RUNNING) return false;
        state = State.OWN_OVER;
        waiting = true;
        return true;
    }

    /**
     * My other device saved and quit this game. heed: Lockout.heedEnded (this screen didn't end it itself). True:
     * say so now (and stop waiting to say "Session ended"); false: heard already, or not ours to heed.
     */
    boolean savedOnAnother(boolean heed) {
        if (!heed || state == State.SAVED_ELSEWHERE || state == State.HOST_OVER) return false;
        state = State.SAVED_ELSEWHERE;
        waiting = false;
        return true;
    }

    /**
     * Your own game's emulator stopped on the seat (EmulatorStop). True: end it now (nothing to wait for: no word comes
     * from anywhere); false: over already, or this screen is ending it anyway.
     */
    boolean stopped(boolean leftAlready) {
        if (leftAlready || state != State.RUNNING) return false;
        state = State.STOPPED;
        waiting = false;
        return true;
    }

    // ---- the ask after a drop ------------------------------------------------------------------------------------

    /**
     * Whether a drop is worth asking about at all. A game that runs: always. Your own game still starting: once its
     * first picture came (ended on the server in the start's first seconds, it used to spend its reconnects and say
     * "Connection lost ... check the network"; before the first picture the start itself reads RomM's status). A
     * guest still starting: never, because a host letting someone into a closed game ends it and starts it again,
     * and RomM lists nothing in between.
     */
    static boolean worthAsking(boolean ran, boolean guest, boolean pictureCame) {
        return ran || !guest && pictureCame;
    }

    /** The picture dropped. START: ask now; NOW: one is under way already (its answer decides); NOTHING: don't. */
    Act ask(long now, boolean leftAlready) {
        if (over() || leftAlready) return Act.NOTHING;
        if (asking) return Act.NOW;
        if (askedAt != 0 && now - askedAt < ASK_EVERY_MS) return Act.NOTHING;
        askedAt = now;
        asking = true;
        return Act.START;
    }

    /** The ask's answer is in (over or not). */
    void answered() { asking = false; }
}
