package com.yosemite.arcade;

/**
 * "Are you still playing?": a game nobody has touched for a while is asked about, and saved and closed when nobody
 * answers, so a console left running (the TV switched off, a phone put down) is free for others again.
 *
 * Only the counting and what counts as a press (played), with the times handed in (ms on one steady clock): the game screen says when someone pressed
 * something (used), asks every second what to do (tick) and shows the question. Time counts only while tick says the
 * game is one this applies to (counts: the player's own game, in front, nobody else in it); whenever it is not, or
 * the screen stopped asking for a while (it was behind, the player away), the wait starts afresh, so the question
 * never comes right after a pause.
 */
final class IdleWatch {
    /** What tick answers: nothing to do, show the question, take the question away (someone played), or save and close. */
    static final int NOTHING = 0, ASK = 1, WITHDRAW = 2, CLOSE = 3;
    /** How long the question waits for an answer. */
    static final long ANSWER_MS = 120_000;
    /** tick not called for this long: the screen wasn't running, the wait starts afresh. */
    static final long GAP_MS = 10_000;

    /** The choices in Settings, in minutes (0 = never asked), and their names. The first is the default. */
    static final int[] MINUTES = {10, 30, 60, 0};
    static final String[] NAMES = {"10 min", "30 min", "1 hour", "Never"};

    private final long limitMs;
    private long usedAt, tickedAt, askedAt; // askedAt 0: the question isn't up

    /** limitMs: how long nobody may press anything before the question (0 or less: never asked). */
    /** The time without a press it asks after (the setting it was made with). */
    long limitMs() { return limitMs; }

    IdleWatch(long limitMs, long now) {
        this.limitMs = limitMs;
        usedAt = tickedAt = now;
    }

    /** Someone pressed something at this time (a time already known does nothing). */
    void used(long at) {
        if (at > usedAt) usedAt = at;
    }

    /** Asked every second. counts: the game is one the question applies to right now. */
    int tick(long now, boolean counts) {
        boolean gap = now - tickedAt > GAP_MS;
        tickedAt = now;
        if (limitMs <= 0) return NOTHING;
        if (!counts || gap) {
            usedAt = now;
            if (askedAt == 0) return NOTHING;
            askedAt = 0;
            return WITHDRAW;
        }
        if (askedAt != 0) {
            if (usedAt > askedAt) { askedAt = 0; return WITHDRAW; } // someone is playing after all
            return now - askedAt >= ANSWER_MS ? CLOSE : NOTHING;
        }
        if (now - usedAt < limitMs) return NOTHING;
        askedAt = now;
        return ASK;
    }

    /** "Keep playing": the question is answered, the wait starts afresh. */
    void keep(long now) {
        askedAt = 0;
        usedAt = now;
    }

    /** The question is up. */
    boolean asking() { return askedAt != 0; }

    /** While the question is up: ms left to answer (0 when it isn't, or the time is over). */
    long left(long now) {
        return askedAt == 0 ? 0 : Math.max(0, ANSWER_MS - (now - askedAt));
    }

    /** A stick counts only pushed this far: a worn one rests off centre and wobbles, and that is nobody playing. */
    static final float STICK = 0.5f;

    /**
     * Whether a message to the game (StreamInput.send) is someone playing: a button or key going down, a stick pushed
     * well over, the mouse. Not a release, the keep-alive, a controller coming or going (a reconnect announces them
     * all again), or a resting stick's wobble: a controller left lying must not keep the game open.
     */
    static boolean played(String m) {
        if (m.startsWith("kd,") || m.startsWith("m,")) return true;
        if (m.startsWith("m2,")) return !m.equals("m2,0,0,0,0");
        boolean button = m.startsWith("js,b,");
        if (!button && !m.startsWith("js,a,")) return false;
        try {
            float v = Math.abs(Float.parseFloat(m.substring(m.lastIndexOf(',') + 1)));
            return button ? v > 0f : v >= STICK;
        } catch (NumberFormatException e) { return false; }
    }

    /** "2:00", "0:07": the time left to answer, as the question shows it. */
    static String clock(long ms) {
        long s = (ms + 999) / 1000;
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    /** "10 minutes", "1 hour": the wait in words. */
    static String words(int minutes) {
        if (minutes < 60) return minutes + (minutes == 1 ? " minute" : " minutes");
        return minutes / 60 + (minutes == 60 ? " hour" : " hours");
    }
}
