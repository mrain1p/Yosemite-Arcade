package com.yosemite.arcade;

/**
 * 2026-12-07: The owner's voice from a phone reached the emulator's game and was never heard. Android starts a
 * streaming sound output only once the part of its buffer in use is full: 500 ms of room, and a queue that never goes
 * over 300 ms, so no friend's voice ever came out anywhere. VoiceFeed holds the part in use at what is queued until
 * sound comes out. The stand-in below follows Android's rule (AudioFlinger: a new or restarted track is "filling"
 * until what is ready reaches its buffer size).
 */
public final class AFriendsVoiceStartsWithoutAFullBuffer {

    /** An AudioTrack as AudioFlinger treats it. */
    static final class Android implements VoiceFeed.Out {
        final int capacity;
        int size;
        boolean filling = true, takesSize = true;
        long written, head;
        int dry;

        Android(int capacity) { this.capacity = capacity; size = capacity; }

        @Override public int write(byte[] b, int off, int bytes) {
            long room = size - (written - head);
            int frames = (int) Math.max(0, Math.min(bytes / 2, room));
            written += frames;
            return frames * 2;
        }

        @Override public long head() { return head; }

        @Override public int size(int frames) {
            if (!takesSize) return -3; // ERROR_INVALID_OPERATION
            size = Math.max(16, Math.min(frames, capacity));
            return size;
        }

        /** One turn of the mixer: a filling output starts only when full; one empty for a second fills again. */
        void mix(int frames) {
            long ready = written - head;
            if (filling) {
                if (ready < size) return;
                filling = false;
            }
            head += Math.min(ready, frames);
            if (ready > 0) dry = 0;
            else if (++dry >= 50) { filling = true; dry = 0; } // switched off; the next write starts it filling
        }
    }

    private static final int OPUS = 48000, PCM = 16000;

    /** A friend talking: 20 ms bits, the mixer taking 20 ms between them. Ticks done. */
    private static int talk(VoiceFeed f, Android a, int rate, int bits, int tick) {
        int frames = rate / 50;
        byte[] bit = new byte[frames * 2];
        for (int i = 0; i < bits; i++, tick++) {
            f.feed(bit, 0, bit.length, 1000 + tick * 20L);
            a.mix(frames);
        }
        return tick;
    }

    public static void testTheFirstWordsAreHeard() {
        for (int rate : new int[] {OPUS, PCM}) {
            Android a = new Android(rate / 2); // 500 ms of room, as RoomMedia asks
            VoiceFeed f = new VoiceFeed(a, rate, a.capacity);
            talk(f, a, rate, 5, 0);
            T.yes(a.head > 0, rate + " Hz: sound came out after a few bits");
            T.yes(f.playing, rate + " Hz: and the feed says so");
            T.eq(a.capacity, a.size, rate + " Hz: the whole room back once it plays");
            T.yes(a.written - a.head <= rate / 10, rate + " Hz: a small cushion, not half a second");
        }
    }

    /** The event log's "playing" means sound came out: a bit written to an output that hasn't moved is not that. */
    public static void testWrittenIsNotPlaying() {
        Android a = new Android(OPUS / 2);
        VoiceFeed f = new VoiceFeed(a, OPUS, a.capacity);
        byte[] bit = new byte[OPUS / 50 * 2];
        T.eq(VoiceFeed.QUEUED, f.feed(bit, 0, bit.length, 1000), "the first bit is written");
        T.no(f.playing, "but nothing has come out yet");
        a.mix(OPUS / 50);
        f.feed(bit, 0, bit.length, 1020);
        T.yes(f.playing, "the play position moved: now it plays");
    }

    public static void testAVoiceIsHeardAgainAfterAPause() {
        Android a = new Android(OPUS / 2);
        VoiceFeed f = new VoiceFeed(a, OPUS, a.capacity);
        int tick = talk(f, a, OPUS, 20, 0);
        for (int i = 0; i < 100; i++, tick++) a.mix(OPUS / 50); // two seconds of nothing: the output is switched off
        T.yes(a.filling, "the stand-in switched it off");
        long before = a.head;
        talk(f, a, OPUS, 5, tick);
        T.yes(a.head > before, "it starts again with the next words");
    }

    public static void testNeverMoreThan300MsBehind() {
        Android a = new Android(OPUS / 2);
        VoiceFeed f = new VoiceFeed(a, OPUS, a.capacity);
        int tick = talk(f, a, OPUS, 3, 0);
        byte[] bit = new byte[OPUS / 50 * 2];
        int skipped = 0;
        for (int i = 0; i < 40; i++, tick++) { // a burst of late bits, the mixer stalled meanwhile
            if (f.feed(bit, 0, bit.length, 1000 + tick * 20L) != VoiceFeed.QUEUED) skipped++;
            T.yes(a.written - a.head <= OPUS * 3 / 10 + OPUS / 50, "queue at most 300 ms and one bit");
        }
        T.yes(skipped > 0 && f.behind, "the rest skipped, and said");
    }

    /** An output that won't use a smaller part (and so never starts) is given up after a second, never heard. */
    public static void testAnOutputThatNeverStartsIsReplaced() {
        Android a = new Android(OPUS / 2);
        a.takesSize = false;
        VoiceFeed f = new VoiceFeed(a, OPUS, a.capacity);
        byte[] bit = new byte[OPUS / 50 * 2];
        int last = VoiceFeed.QUEUED;
        for (int tick = 0; tick < 100 && last != VoiceFeed.STUCK; tick++) {
            last = f.feed(bit, 0, bit.length, 1000 + tick * 20L);
            a.mix(OPUS / 50);
        }
        T.eq(VoiceFeed.STUCK, last, "replaced once it skipped for a second");
        T.eq(0L, a.head, "nothing ever came out");
        T.no(f.playing, "and the feed doesn't say it played");
    }
}
