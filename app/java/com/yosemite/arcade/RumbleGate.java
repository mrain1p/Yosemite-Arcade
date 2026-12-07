package com.yosemite.arcade;

/**
 * How often one controller's motor is told to rumble. A game can send rumble many times a frame (PS2 and GameCube
 * emulators do), and each one is a call into Android's input system; a flood of them has crashed Android 14's
 * system process on other apps. So: at most one start every EVERY_MS, a start that would change nothing is left
 * out, and a stop always goes through at once (once: a stop while nothing runs is left out too).
 * Plain Java, one per player seat; the caller keeps the newest rumble that was told to wait and sends it when due.
 */
final class RumbleGate {
    static final long EVERY_MS = 80;
    /** ask()'s answers that are not a wait. */
    static final long NOW = 0, DROP = -1;

    private boolean started;
    private long sentAt, until;
    private int amp;

    /**
     * A rumble of this strength (0 = stop) for ms, arriving at now (any steady clock, ms): NOW = send it, DROP =
     * leave it out, else how many ms to wait before sending the newest one that waits.
     */
    long ask(int strength, int ms, long now) {
        boolean running = started && now < until;
        if (strength <= 0) return running ? NOW : DROP;
        if (running && strength == amp && now + ms <= until) return DROP; // the same, and it would end no later
        if (!started || now - sentAt >= EVERY_MS) return NOW;
        return sentAt + EVERY_MS - now;
    }

    /** The caller did send it (a start, or a stop with strength 0). */
    void sent(int strength, int ms, long now) {
        if (strength <= 0) { until = now; return; } // a stop doesn't count as a start: the next start isn't held up by it
        started = true;
        sentAt = now;
        until = now + ms;
        amp = strength;
    }
}
