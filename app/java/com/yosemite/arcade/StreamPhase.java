package com.yosemite.arcade;

/**
 * Where a streamed game is, as one word. The stream player (StreamActivity) keeps this in a handful of flags
 * written in different places (ending, playing, serverEnded, spotWaiting, the problem page, the away watch);
 * this is the one reading of them, in the order that decides when two are set at once. New code asks
 * StreamActivity.phase() instead of combining flags itself, and the event log names the phase with each
 * summary. The flags are still what is written: each one that moves in here is one less place to get the
 * combination wrong.
 */
enum StreamPhase {
    /** Before the first picture: claiming the console, connecting, the start screen. */
    STARTING,
    /** The console is taken: waiting for it, asking again by itself. */
    WAITING_FOR_SPOT,
    /** The game runs and its picture is on screen. */
    PLAYING,
    /** The game runs, the phone stepped away from the app: kept for a while, then saved. */
    AWAY,
    /** A problem page is up ("Try again", "Back"). */
    PROBLEM,
    /** RomM ended the game by itself (idle, an admin, another device): nothing left to end from here. */
    ENDED_BY_SERVER,
    /** On the way out: the picture is gone, the save or the release is being asked for or is done. */
    ENDING;

    /** The one reading of the flags. Later ones win over earlier ones in this list: ending, ended by RomM, a problem, away, waiting, playing. */
    static StreamPhase of(boolean ending, boolean serverEnded, boolean problem, boolean away, boolean spotWaiting, boolean playing) {
        if (ending) return ENDING;
        if (serverEnded) return ENDED_BY_SERVER;
        if (problem) return PROBLEM;
        if (away && playing) return AWAY;
        if (spotWaiting) return WAITING_FOR_SPOT;
        return playing ? PLAYING : STARTING;
    }

    /** Whether the game is the player's to end from here: a save and quit, or a release, has something to act on. */
    boolean live() { return this == PLAYING || this == AWAY || this == STARTING || this == WAITING_FOR_SPOT || this == PROBLEM; }

    /** Whether the game's picture is up and the player is in it: nothing in the way (a problem page, the waiting page), nothing over. */
    boolean inGame() { return this == PLAYING || this == AWAY; }

    /** As the event log writes it. */
    String word() { return name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '); }
}
