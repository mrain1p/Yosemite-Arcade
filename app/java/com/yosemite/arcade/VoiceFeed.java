package com.yosemite.arcade;

/**
 * Plain Java: one friend's voice fed to its own sound output (RoomMedia.Voice), 16-bit mono PCM in bits of about
 * 20 ms. A small cushion when the queue ran dry, and never more than 300 ms behind.
 *
 * Android starts a streaming output (after play(), and again after it ran empty long enough to be switched off) only
 * once the part of its buffer in use is full. The output has 500 ms of room and the queue stays under 300 ms, so a
 * friend's voice never came out at all (2026-12-07). While it waits to start, the part in use is held at exactly
 * what is queued (Out.size), so every bit fills it; once sound comes out (the play position moves) the whole room is
 * given back, for a queue that grows after dropouts.
 */
final class VoiceFeed {

    /** The sound output: an AudioTrack in the app, a stand-in that follows Android's start rule in the tests. */
    interface Out {
        /** Writes without waiting: the bytes taken (maybe fewer), or below 0 when the output is dead. */
        int write(byte[] b, int off, int bytes);
        /** Frames played so far (Android keeps 32 bits). */
        long head();
        /** The part of the buffer used from now on, in frames: the size it took, or below 0 when it can't. */
        int size(int frames);
    }

    /** What a bit did: queued, skipped (too far behind), or the output needs replacing (stuck, dead). */
    static final int QUEUED = 0, SKIPPED = 1, STUCK = 2, DEAD = 3;
    /** Every bit skipped this long: the output stopped moving (skipping alone drains it in 300 ms). */
    static final long STUCK_MS = 1000;

    private final Out out;
    private final int rate, room;
    private long written;
    private long holdHead = -1;   // waiting for sound to come out: the play position then (-1: it plays)
    private long stuckSince = -1; // since when every bit was skipped (-1: not skipping)
    /** Sound has come out of this output (its play position moved). */
    boolean playing;
    /** At least one bit was skipped as too far behind. */
    boolean behind;
    /** Why the output is dead (DEAD): what the write said. */
    int error;

    VoiceFeed(Out out, int rate, int room) {
        this.out = out;
        this.rate = rate;
        this.room = room;
    }

    /** One bit of n bytes; now: uptime in ms. QUEUED, SKIPPED, STUCK or DEAD. */
    int feed(byte[] b, int off, int n, long now) {
        long head = out.head() & 0xFFFFFFFFL;
        if (holdHead >= 0 && head > holdHead) { // sound comes out: the whole room again
            holdHead = -1;
            playing = true;
            out.size(room);
        }
        long queued = written - head;
        if (queued > rate * 3L / 10) { // too far behind: skip this bit
            behind = true;
            if (stuckSince < 0) stuckSince = now;
            return now - stuckSince > STUCK_MS ? STUCK : SKIPPED;
        }
        stuckSince = -1;
        int frames = n / 2, quiet = 0;
        if (queued < rate / 50) { // ran dry (or the first words): 60 ms of quiet first, so it doesn't stutter
            quiet = rate * 6 / 100;
            if (holdHead < 0) holdHead = head; // and the output may have to start again
        }
        if (holdHead >= 0) { // waiting to start: what is queued after this bit is a full buffer
            int want = (int) queued + quiet + frames;
            int got = out.size(want);
            if (got > want) quiet += got - want; // its smallest buffer is bigger: quiet fills it
        }
        if (quiet > 0) {
            int q = out.write(new byte[quiet * 2], 0, quiet * 2);
            if (q < 0) { error = q; return DEAD; }
            written += q / 2;
        }
        int w = out.write(b, off, frames * 2);
        if (w < 0) { error = w; return DEAD; }
        written += w / 2;
        return QUEUED;
    }
}
