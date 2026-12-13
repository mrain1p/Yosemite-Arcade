package com.yosemite.arcade;

/**
 * One outage of a game's stream connection, as the event log and the tries count it (plain Java): it starts when the
 * connection drops and ends when frames that arrived after the drop are shown again. One "connection lost" line per
 * outage (the Connection test counts them); the tries in a row toward giving up are reset only when it ends.
 * The second in which the connection dropped still shows frames from before it: those don't end the outage (they
 * did, 2026-12-12: the drop was stamped only when the dialog came up, which waits for RomM's answer, so that second
 * reset the tries and the next failed one wrote a second "connection lost" line and earned a fourth try).
 */
final class StreamOutage {
    private volatile long lostAt; // System.nanoTime(): the last drop, its dialog or a reconnect; frames after it are new
    private boolean logged;  // this outage's "connection lost" line is written

    /** The connection dropped (or a reconnect begins) at now. True: write this outage's "connection lost" line. */
    boolean dropped(long now) {
        lostAt = now;
        if (logged) return false;
        logged = true;
        return true;
    }

    /** The connection dropped, its dialog showed or a reconnect was asked for, at now: frames from before it are old. */
    void mark(long now) { lostAt = now; }

    /** The outage is over (the game plays again, a first picture, a reconnect the player picked): the next drop is logged. */
    void fresh() { logged = false; }

    /**
     * One second of the game: frames shown, and when the newest arrived. True when it plays (again, after a drop):
     * frames that arrived after the last drop. A running game that plays again ends the outage (fresh).
     */
    boolean playsAgain(int shownThisSecond, long lastFrameAt) {
        return shownThisSecond > 0 && lastFrameAt > lostAt;
    }
}
