package com.yosemite.arcade;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Process;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Stream sound: Selkies audio messages (0x01, Opus 10 ms, optional redundancy) → Opus decoder
 * (MediaCodec) → a short queue → AAudio low-latency output (NativeAudio), or AudioTrack when the
 * native library isn't there.
 *
 * The queue target adapts: it starts at 30 ms; each run-dry moment (Wi-Fi delivering packets in a
 * clump) raises it 10 ms, up to 80 ms; a calm minute lowers it 5 ms. Above target the output leaves
 * out a sample now and then (arcadeaudio.c), so the delay settles at the target instead of above it.
 *
 * AAudio has two outputs. The fast one ("exclusive", straight to the sound hardware) adds about 10 ms on the Google
 * TV Streamer; the other ("shared") goes through the TV's mixer and adds about 190 ms there. A device has one fast
 * output, and it can be taken when a game starts: by another app's sound, or kept by the system's sound service after
 * an app's sound ended (seen on the Streamer, 2026-12-07: taken until the TV restarted). AAudio then hands out the
 * slow one without a word. So while a game plays on the slow output the fast one is asked for again now and then
 * (tryFast), and the game moves to it when it is free: one short gap, then sound that is in step with the picture.
 */
final class AudioEngine {
    private static final int RATE = 48000, CH = 2;
    private static final int MIN_TARGET_MS = 20, START_TARGET_MS = 30, MAX_TARGET_MS = 80;
    /** Calm this long (no dropout) lowers the target 5 ms. Was 3 minutes: 12 minutes from 40 to 20 (review 2026-12-07). */
    private static final long CALM_MS = 60_000;

    private final ArrayBlockingQueue<byte[]> packets = new ArrayBlockingQueue<>(64);
    private volatile boolean running;
    /** The engine stopped by itself (its output couldn't open again, or the decoder kept failing): silence until a new one. */
    volatile boolean died;
    private int errorRun; // decoder errors in a row (a good packet clears it): sporadic ones over a long game are fine
    private volatile Thread thread; // started on the network thread (onOpen), stopped from the main one
    private MediaCodec decoder;
    /**
     * The AAudio output's handle, 0 when using AudioTrack. Guarded by outLock: closing it while another thread uses it
     * is a native crash. Every call on it is made holding outLock, and an output is closed only after it was taken out
     * of here under the lock, so the close (up to 200 ms: arcadeaudio.c waits for the output to stop) runs with the lock
     * let go, and the sound thread, the stats and the network thread never wait for it (review SP-K9).
     */
    private long out;
    private final Object outLock = new Object();
    private volatile boolean reopen;             // the output device went away: the audio thread opens a new one
    private volatile boolean fast;               // the open output is AAudio's fast (exclusive) one
    private long nextFastTry;                    // when the fast output is asked for again (0: not looking). Under outLock
    private int fastTries;                       // under outLock
    private volatile boolean fastTrying;
    /** Test only (debug mode): a game that opened on the slow output stays there (to see what the player is told). */
    static volatile boolean debugStaySlow;
    private long underrunsBefore;                // of the AAudio outputs this game closed. Under outLock
    /** The fast output is asked for again 5 s after a game opened on the slow one, then at twice the wait, up to 5 minutes. */
    static long fastRetryMs(int tries) { return Math.min(300_000L, 5_000L << Math.min(Math.max(tries, 0), 6)); }
    private volatile AudioTrack track;
    private volatile int gainQ8 = 256;
    private volatile int targetMs = START_TARGET_MS;
    private long lastUnderruns, calmSince = System.currentTimeMillis();
    private Long lastTs;           // redundancy: newest timestamp already decoded
    // counters (read by stats)
    volatile long packetsIn, quietGates, decodeErrors;
    /** Time from a packet going into the decoder to its sound coming out, in microseconds (the sound thread). */
    volatile long decodeUsSum, decodeCount;
    volatile long gaps25, gapMaxMs, gaps25Total, gapMaxTotal; // network: messages more than 25 ms apart
    private long lastArrival;
    private boolean lastWasQuiet;
    private final long[] st = new long[12];
    volatile String output = "starting"; // (written by the sound thread, read by the stats and the event log)
    /** The system's own delay for the AudioTrack output (mixer + HDMI), -1 when unknown or AAudio. */
    volatile int outputMs = -1;
    /** AudioTrack path: what the output adds after the track's own buffer (mixer + HAL), in frames; 0 when unknown. */
    private volatile long trackAfterFrames;

    // AudioTrack path (no AAudio: Android 7 = Fire OS 6): our own queue in front of the AudioTrack, kept like
    // arcadeaudio.c keeps its ring (start at the target, refill after running dry, trim back after a burst).
    // Without it every Wi-Fi hiccup was a dropout and the burst after it overflowed the AudioTrack and was lost.
    // Kept small: these outputs already add a lot themselves (Fire TV Stick 4K: 187 ms), and stalls longer than
    // ~100 ms are Wi-Fi trouble no sensible cushion hides (seen up to 1.2 s on 2.4 GHz). Measured there: more
    // cushion (up to 200 ms) left the sound 300 ms behind the picture and still had dropouts.
    // Starts at the minimum: a good network never pays for a cushion; dropouts grow it, calm shrinks it again.
    private static final int TRACK_START_MS = 20, TRACK_MIN_MS = 20, TRACK_MAX_MS = 100;
    private final android.media.AudioTimestamp trackTs = new android.media.AudioTimestamp();
    /** Debug: what the queue target did ("+20 -> 100 ms"), read and cleared by the activity. */
    volatile String targetNote;
    private final Object ringLock = new Object();
    private final short[] ring = new short[RATE * CH]; // 1 s
    private int ringHead, ringLevel;                    // frames; head = oldest. Guarded by ringLock
    private boolean ringPlaying, ringQuiet;              // guarded by ringLock
    private volatile Thread writer;
    private volatile long trackWritten, trackUnderruns, trackDropped, trackOpenedAt;

    /** The calls on an AAudio output: NativeAudio on a device; a stand-in in the unit tests (any of them can fail). */
    interface Outputs {
        long open(int rate, int channels, int targetFrames, int highFrames, boolean fastOnly);
        int write(long h, short[] pcm, int frames);
        void stats(long h, long[] out);
        void setLevels(long h, int targetFrames, int highFrames);
        void setGain(long h, int gainQ8);
        void setQuiet(long h);
        void close(long h);
    }

    private static final Outputs AAUDIO = new Outputs() {
        public long open(int rate, int channels, int target, int high, boolean fastOnly) { return NativeAudio.open(rate, channels, target, high, fastOnly); }
        public int write(long h, short[] pcm, int frames) { return NativeAudio.write(h, pcm, frames); }
        public void stats(long h, long[] out) { NativeAudio.stats(h, out); }
        public void setLevels(long h, int target, int high) { NativeAudio.setLevels(h, target, high); }
        public void setGain(long h, int gainQ8) { NativeAudio.setGain(h, gainQ8); }
        public void setQuiet(long h) { NativeAudio.setQuiet(h); }
        public void close(long h) { NativeAudio.close(h); }
    };
    private final Outputs aaudio;

    AudioEngine() { this(AAUDIO); }
    AudioEngine(Outputs aaudio) { this.aaudio = aaudio; }

    /**
     * Starts the sound thread, once: a second start while one runs does nothing (review S7: a connection being
     * replaced could start a second thread on the same decoder, crackling until the next reconnect, and leave the
     * first fast output open for good). Any thread.
     */
    synchronized void start() {
        Thread t = thread;
        if (running && t != null && t.isAlive()) return;
        running = true;
        thread = new Thread(this::run, "arcade-audio");
        thread.start();
    }

    void stop() {
        Thread t;
        synchronized (this) {
            running = false;
            t = thread;
            thread = null;
        }
        // the wait is outside the lock: the sound thread's last step (releaseAll) needs it, and held here the
        // wait always ran its full half second on the main thread (review 2026-12-24, 34)
        if (t != null) {
            t.interrupt();
            try { t.join(500); } catch (InterruptedException ignored) { }
        }
        releaseAll();
    }

    /** 0..100 % (the game's own volume stays as it is on the server). */
    void setVolume(int percent) {
        gainQ8 = Math.max(0, Math.min(256, percent * 256 / 100));
        synchronized (outLock) { if (out != 0) aaudio.setGain(out, gainQ8); }
        AudioTrack t = track;
        if (t != null) t.setVolume(gainQ8 / 256f);
    }

    /** One Selkies audio message (data[0] == 0x01). Called on the network thread: copies what it keeps. */
    void offer(byte[] data, int len) {
        long now = System.nanoTime();
        if (lastArrival != 0 && !lastWasQuiet) { // how evenly sound arrives (10 ms packets); silence doesn't count
            long gap = (now - lastArrival) / 1_000_000;
            if (gap > 25) gaps25++;
            if (gap > gapMaxMs) gapMaxMs = gap;
        }
        lastArrival = now;
        lastWasQuiet = false;
        if (len <= 2) {
            if (len == 2 && (data[1] & 0x80) != 0) { // server's silence gate: nothing to play until sound returns
                quietGates++;
                lastWasQuiet = true;
                synchronized (outLock) { if (out != 0) aaudio.setQuiet(out); }
                synchronized (ringLock) { ringQuiet = true; }
            }
            return;
        }
        int n = data[1] & 0x7F;
        if (n == 0) { lastTs = null; push(data, 2, len - 2); return; }
        if (len < 6 + n * 4 + 1) { lastTs = null; return; }
        long pts = ((data[2] & 0xFFL) << 24) | ((data[3] & 0xFF) << 16) | ((data[4] & 0xFF) << 8) | (data[5] & 0xFF);
        int i = 6;
        long[] ts = new long[n + 1];
        int[] lens = new int[n + 1];
        for (int k = 0; k < n; k++) {
            int e = ((data[i + 1] & 0xFF) << 16) | ((data[i + 2] & 0xFF) << 8) | (data[i + 3] & 0xFF);
            ts[k] = (pts - ((e >> 10) & 16383)) & 0xFFFFFFFFL;
            lens[k] = e & 1023;
            i += 4;
        }
        i += 1; // primary block header
        int sum = i;
        for (int k = 0; k < n; k++) sum += lens[k];
        if (sum > len) { lastTs = null; return; }
        ts[n] = pts;
        lens[n] = len - sum;
        if (lastTs == null) { // first packet: just the newest block
            lastTs = pts;
            push(data, sum, lens[n]);
            return;
        }
        int off = i;
        long newest = lastTs;
        for (int k = 0; k <= n; k++) {
            long d = (ts[k] - newest) & 0xFFFFFFFFL;
            if (d != 0 && d < 0x80000000L) { push(data, off, lens[k]); newest = ts[k]; } // newer: a block we missed or the new one
            off += lens[k];
        }
        lastTs = newest;
    }

    private void push(byte[] data, int off, int len) {
        if (len <= 0) return;
        byte[] p = new byte[len];
        System.arraycopy(data, off, p, 0, len);
        packetsIn++;
        if (!packets.offer(p)) { packets.poll(); packets.offer(p); }
    }

    // ---- decode + output thread ---------------------------------------------------------

    private void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        try {
            openOutput();
            openDecoder();
        } catch (Exception e) {
            output = "failed: " + e.getMessage();
            running = false;
            died = true;
            return;
        }
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        short[] pcm = new short[RATE / 10 * CH];
        long pts = 0;
        // Packets in the decoder whose sound has not come out yet. While one is, the loop looks again every 2 ms
        // instead of waiting for the next packet: a decoder slower than the 2 ms wait below had its sound picked up
        // only when the next packet came, 10 ms later, every time (review 2026-12-13).
        long fedIn = 0, takenOut = 0;
        long[] fedAt = new long[64];
        long lastOutAt = System.nanoTime();
        while (running) {
            byte[] p;
            boolean waiting = fedIn > takenOut;
            if (waiting && System.nanoTime() - lastOutAt > 100_000_000L) { takenOut = fedIn; waiting = false; } // it gives fewer out than in
            try { p = packets.poll(waiting ? 2 : 20, TimeUnit.MILLISECONDS); } catch (InterruptedException e) { break; }
            if (reopen) { // HDMI re-synced, a receiver or headphones switched: the old output is dead
                reopen = false;
                closeOutput();
                try { openOutput(); } catch (Exception e) { output = "failed: " + e.getMessage(); died = true; break; }
            }
            try {
                if (p != null) {
                    int in = decoder.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer b = decoder.getInputBuffer(in);
                        b.clear();
                        b.put(p);
                        decoder.queueInputBuffer(in, 0, p.length, pts, 0);
                        if (fedIn == takenOut) lastOutAt = System.nanoTime();
                        fedAt[(int) (fedIn++ & 63)] = System.nanoTime();
                        pts += 10_000; // a counter only: the sound is played as it comes, never by its time
                    }
                }
                int o;
                while ((o = decoder.dequeueOutputBuffer(info, p != null ? 2_000 : 0)) >= 0) {
                    long now = System.nanoTime();
                    lastOutAt = now;
                    if (takenOut < fedIn) {
                        long us = (now - fedAt[(int) (takenOut++ & 63)]) / 1000;
                        if (us >= 0 && us < 1_000_000) { decodeUsSum += us; decodeCount++; }
                    }
                    ByteBuffer b = decoder.getOutputBuffer(o);
                    int samples = info.size / 2;
                    if (samples > pcm.length) pcm = new short[samples];
                    b.position(info.offset);
                    b.order(ByteOrder.nativeOrder()).asShortBuffer().get(pcm, 0, samples);
                    decoder.releaseOutputBuffer(o, false);
                    play(pcm, samples / CH);
                }
                errorRun = 0;
            } catch (Exception e) {
                decodeErrors++;
                if (++errorRun > 50) { output = "decoder failed"; died = true; break; }
            }
        }
        releaseAll();
    }

    private void play(short[] pcm, int frames) {
        synchronized (outLock) {
            if (out != 0) { aaudio.write(out, pcm, frames); return; }
        }
        if (track != null) ringPut(pcm, frames);
    }

    private void ringPut(short[] pcm, int frames) {
        int cap = ring.length / CH;
        if (frames <= 0 || frames > cap) return;
        synchronized (ringLock) {
            if (ringLevel + frames > cap) { int drop = ringLevel + frames - cap; skip(drop); trackDropped += drop; }
            int tail = (ringHead + ringLevel) % cap;
            int first = Math.min(frames, cap - tail);
            System.arraycopy(pcm, 0, ring, tail * CH, first * CH);
            if (first < frames) System.arraycopy(pcm, first * CH, ring, 0, (frames - first) * CH);
            ringLevel += frames;
            if (!ringPlaying && ringLevel >= RATE * targetMs / 1000) { ringPlaying = true; ringQuiet = false; } // sound again
            ringLock.notifyAll();
        }
    }

    /** Drops the oldest frames. Caller holds ringLock. */
    private void skip(int frames) {
        frames = Math.min(frames, ringLevel);
        ringHead = (ringHead + frames) % (ring.length / CH);
        ringLevel -= frames;
    }

    /** Feeds the AudioTrack from the queue in 5 ms pieces; the blocking write paces it at the output's own rate. */
    private void writeLoop(AudioTrack t) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        final int chunk = RATE / 200, cap = ring.length / CH;
        short[] buf = new short[chunk * CH];
        while (writer == Thread.currentThread()) {
            synchronized (ringLock) {
                if (!ringPlaying) { // filling up to the target (start, or after running dry)
                    try { ringLock.wait(20); } catch (InterruptedException e) { return; }
                    continue;
                }
                int target = RATE * targetMs / 1000, high = highFor(targetMs);
                if (ringLevel > high) { int drop = ringLevel - target; skip(drop); trackDropped += drop; } // burst after a hiccup
                else if (ringLevel > target + RATE / 100 && ringLevel > chunk) { skip(1); trackDropped++; } // ~0.4%: creep back
                if (ringLevel < chunk) { // ran dry: silence until the queue is back at the target
                    // the first seconds arrive in bursts while the stream settles: not a reason to add delay for good
                    if (!ringQuiet && System.currentTimeMillis() - trackOpenedAt > 5_000) trackUnderruns++;
                    ringPlaying = false;
                    continue;
                }
                int first = Math.min(chunk, cap - ringHead);
                System.arraycopy(ring, ringHead * CH, buf, 0, first * CH);
                if (first < chunk) System.arraycopy(ring, 0, buf, first * CH, (chunk - first) * CH);
                skip(chunk);
            }
            int w = t.write(buf, 0, chunk * CH); // blocks while the AudioTrack is full
            if (w < 0) {
                // the output died under us (HDMI re-sync, a receiver switching): open a new one, as the AAudio path
                // does. Not when closeOutput stopped this thread itself.
                if (writer == Thread.currentThread()) reopen = true;
                break;
            }
            trackWritten += w / CH;
        }
    }

    private void openDecoder() throws Exception {
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, RATE, CH);
        ByteBuffer head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN);
        head.put("OpusHead".getBytes("US-ASCII")).put((byte) 1).put((byte) CH).putShort((short) 0)
                .putInt(RATE).putShort((short) 0).put((byte) 0);
        head.flip();
        f.setByteBuffer("csd-0", head);
        f.setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0, 0L));
        f.setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0, 80_000_000L));
        decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS);
        decoder.configure(f, null, null, 0);
        decoder.start();
    }

    private void openOutput() {
        int target = RATE * targetMs / 1000, high = highFor(targetMs);
        if (NativeAudio.AVAILABLE) {
            long h = aaudio.open(RATE, CH, target, high, false); // (tens of ms: not under the lock; out is 0 until then)
            if (h != 0) synchronized (outLock) {
                out = h;
                aaudio.setGain(h, gainQ8);
                aaudio.stats(h, st);
                lastUnderruns = 0;
                fast = st[4] == 1;
                fastTries = 0;
                nextFastTry = fast ? 0 : System.currentTimeMillis() + fastRetryMs(0);
                output = describe();
                return;
            }
        }
        AudioAttributes.Builder attrs = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC);
        // Android 7 (Fire OS 6) has no AAudio or performance mode: its way to ask for the fast mixer is this flag
        if (Build.VERSION.SDK_INT < 26) attrs.setFlags(0x100); // AudioAttributes.FLAG_LOW_LATENCY (API 24, deprecated in 26)
        AudioTrack.Builder b = new AudioTrack.Builder()
                .setAudioAttributes(attrs.build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                // as small as the output allows: the queue in front of it is the cushion
                .setBufferSizeInBytes(Math.max(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT), RATE * CH * 2 * 20 / 1000));
        if (Build.VERSION.SDK_INT >= 26) b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
        AudioTrack t = b.build();
        t.setVolume(gainQ8 / 256f);
        synchronized (ringLock) { ringHead = 0; ringLevel = 0; ringPlaying = false; ringQuiet = false; }
        if (trackOpenedAt == 0) targetMs = TRACK_START_MS; // first open (the field starts at the AAudio value)
        else if (targetMs < TRACK_START_MS) targetMs = TRACK_START_MS; // a reopen keeps what was learned
        trackWritten = 0;
        trackOpenedAt = System.currentTimeMillis();
        lastUnderruns = trackUnderruns;
        calmSince = System.currentTimeMillis();
        t.play();
        track = t;
        Thread w = new Thread(() -> writeLoop(t), "arcade-audio-out");
        writer = w;
        w.start();
        int sysMs = -1; // the system's own figure for this output (hidden AudioTrack.getLatency(): buffer + mixer + HAL)
        try { sysMs = (Integer) AudioTrack.class.getMethod("getLatency").invoke(t); } catch (Throwable ignored) { }
        outputMs = sysMs;
        // the system's figure is the track's buffer plus the mixer and HAL behind it (AudioTrack.cpp: mAfLatency + buffer)
        trackAfterFrames = sysMs > 0 ? Math.max(0, (long) sysMs * RATE / 1000 - t.getBufferSizeInFrames()) : 0;
        output = "AudioTrack, buffer " + (t.getBufferSizeInFrames() * 1000 / RATE) + " ms"
                + (sysMs > 0 ? ", output " + sysMs + " ms" : "")
                + (NativeAudio.AVAILABLE ? " (AAudio refused)" : "");
    }

    private static int highFor(int targetMs) { return RATE * (targetMs + 50) / 1000; }

    /** The AAudio output in words, from its stats. Under outLock. */
    private String describe() {
        return "AAudio " + (st[4] == 1 ? "exclusive" : "shared") + (st[5] == 1 ? ", low latency" : "") + ", burst " + st[6];
    }

    /**
     * Its own short thread (opening an output takes tens of ms, and the sound thread must keep feeding the one that
     * plays): asks for the fast output; when it is free the game moves to it. What the slow output still held is not
     * played (it was that far behind the picture), and the new one starts once its queue is at the target.
     * All or nothing: whatever fails, one output is left playing and the other is closed, outside the lock.
     */
    private void tryFast() {
        long drop = 0;          // the output to close once the lock is let go: the fast one, or the slow one after a move
        boolean moved = false;
        try {
            long h = aaudio.open(RATE, CH, RATE * targetMs / 1000, highFor(targetMs), true);
            if (h == 0) return;
            drop = h;
            synchronized (outLock) {
                if (!running || out == 0 || fast) return; // the game ended or its output changed meanwhile (h is closed below)
                long[] was = new long[st.length], now = new long[st.length];
                aaudio.stats(out, was);
                aaudio.setGain(h, gainQ8);
                aaudio.stats(h, now);
                // nothing from here on calls out of Java: the move happens whole, or not at all
                drop = out;
                out = h;
                moved = true;
                System.arraycopy(now, 0, st, 0, st.length);
                underrunsBefore += was[1];
                lastUnderruns = 0;
                calmSince = System.currentTimeMillis();
                fast = true;
                nextFastTry = 0;
                output = describe() + " (slow output first)";
            }
            targetNote = "the fast sound output is free: moved to it";
        } catch (Throwable t) { // (the event log says what happened in debug mode)
            targetNote = "moving to the fast sound output failed (" + t + "): "
                    + (moved ? "playing on the fast one, the slow one closed" : "stayed on the slow one, the fast one closed");
        } finally {
            try { if (drop != 0) aaudio.close(drop); }
            catch (Throwable t) { targetNote = "closing the " + (moved ? "slow" : "fast") + " sound output failed: " + t; }
            fastTrying = false;
        }
    }

    /** The open output is AAudio's fast one. */
    boolean fast() { return fast; }
    /** An output that adds more than this is the slow one (the Streamer's: 190 ms; its fast ones: 12 and 27). */
    static final int LATE_MS = 100;
    static boolean late(int deviceMs) { return deviceMs > LATE_MS; }
    /** AAudio gave the slow output: not the exclusive one, and late by its own measure. */
    boolean slow() { return out != 0 && !fast && late(deviceMs()); }
    /** What the output itself adds, in ms (-1 unknown): AAudio's own figure, or the system's for an AudioTrack. */
    int deviceMs() { return out != 0 ? (st[3] < 0 ? -1 : (int) (st[3] / 1000)) : outputMs; }

    /**
     * Frames written but not heard yet. AudioTrack's play position (timestamp or head position) keeps only its low
     * 32 bits, so it wraps after about 24.8 h at 48 kHz while our written count doesn't: the signed 32-bit
     * difference is right whatever the wrap, as long as the real backlog is under 2^31 frames (it is a few hundred ms).
     */
    static long behind(long written, long heard32) { return (int) (written - heard32); }

    /**
     * AudioTrack path: frames written but not heard yet. The timestamp's position is carried forward to now, but while
     * the track has run dry (our queue empty: nothing written, Wi-Fi) its play position stands still and that
     * carrying forward runs past what was written: the Fire TV said "1 ms behind the picture" with an output of
     * 149 ms. So it never counts less than what is still in the track (written past its head position) plus what the
     * output adds after the track (mixer and HAL, afterFrames): a frame written now is heard no sooner than that.
     * heardAt: the timestamp's position carried to now, or null without a timestamp.
     */
    static long trackBehind(long written, Long heardAt, long head32, long afterFrames) {
        long floor = Math.max(0, behind(written, head32)) + Math.max(0, afterFrames);
        return heardAt == null ? floor : Math.max(floor, behind(written, heardAt));
    }

    /**
     * The longest output delay (after our queue) a timestamp may report and be believed: a Bluetooth speaker is a few
     * hundred ms. More is a broken timestamp (an emulator's shared output reported minutes, growing), so the figure is
     * unknown rather than absurd.
     */
    static final int OUTPUT_BELIEVED_MS = 1000;

    /** How far the sound is behind: our queue (frames) plus the output's own delay (us); -1 when that isn't believable. */
    static int heardMs(long queuedFrames, long outputUs) {
        if (outputUs < 0 || outputUs > OUTPUT_BELIEVED_MS * 1000L) return -1;
        return (int) ((Math.max(0, queuedFrames) * 1_000_000L / RATE + outputUs) / 1000);
    }

    /** Runs on the audio thread when it ends and again from stop(): each piece is released once. */
    private synchronized void releaseAll() {
        MediaCodec d = decoder; decoder = null;
        if (d != null) { try { d.stop(); } catch (Exception ignored) { } try { d.release(); } catch (Exception ignored) { } }
        closeOutput();
    }

    private void closeOutput() {
        long h;
        synchronized (outLock) { h = out; out = 0; }
        if (h != 0) aaudio.close(h); // outside the lock: nothing can reach h any more
        AudioTrack t = track; track = null;
        Thread w = writer; writer = null;
        if (t != null) try { t.pause(); } catch (Exception ignored) { } // wakes a write that is waiting for room
        if (w != null && w != Thread.currentThread()) {
            w.interrupt();
            try { w.join(300); } catch (InterruptedException ignored) { }
        }
        if (t != null) { try { t.stop(); } catch (Exception ignored) { } t.release(); }
    }

    // ---- stats (about once a second, from the activity) ----------------------------------

    /** Queue + output delay in ms, -1 when unknown. Also adapts the queue target. */
    int tick() {
        long packets = packetsIn;
        flowing = packets != packetsAtTick;
        packetsAtTick = packets;
        gaps25Total += gaps25; gapMaxTotal = Math.max(gapMaxTotal, gapMaxMs);
        lastGaps25 = gaps25; gaps25 = 0; gapMaxMs = 0;
        AudioTrack t = track;
        if (t != null) { // AudioTrack path: the same rule as below, with more room (Wi-Fi sticks have bursty arrival)
            long now = System.currentTimeMillis();
            long newRuns = trackUnderruns - lastUnderruns;
            lastUnderruns = trackUnderruns;
            // a dropout costs more than a little delay, but sound far behind the picture feels sluggish: capped lower
            // than the network's worst stalls, and back down after 30 calm seconds
            if (newRuns > 0 && targetMs < TRACK_MAX_MS) {
                targetMs = Math.min(TRACK_MAX_MS, targetMs + 20); calmSince = now;
                targetNote = newRuns + " dropout(s): queue target " + targetMs + " ms";
            } else if (newRuns > 0) calmSince = now;
            else if (now - calmSince > 30_000 && targetMs > TRACK_MIN_MS) {
                targetMs = Math.max(TRACK_MIN_MS, targetMs - 10); calmSince = now;
                targetNote = "30 calm seconds: queue target " + targetMs + " ms";
            }
            int level;
            synchronized (ringLock) { level = ringLevel; }
            long inTrack; // written but not heard yet: from the output's timestamp when it has one (includes the TV's own delay)
            try {
                long written = trackWritten;
                Long heard = t.getTimestamp(trackTs)
                        ? trackTs.framePosition + (System.nanoTime() - trackTs.nanoTime) * RATE / 1_000_000_000L : null;
                inTrack = trackBehind(written, heard, t.getPlaybackHeadPosition(), trackAfterFrames);
            } catch (Exception e) { return -1; }
            return heardMs(level, inTrack * 1_000_000L / RATE);
        }
        synchronized (outLock) {
            if (out == 0) return -1;
            aaudio.stats(out, st);
            if (st[11] == 1) { reopen = true; return -1; }
            long now = System.currentTimeMillis();
            long newRuns = st[1] - lastUnderruns;
            lastUnderruns = st[1];
            // a dropout is audible, a few ms more delay isn't: up quickly, down slowly
            if (newRuns > 0 && targetMs < MAX_TARGET_MS) { targetMs += 10; calmSince = now; applyTarget(out); }
            else if (newRuns > 0) calmSince = now;
            else if (now - calmSince > CALM_MS && targetMs > MIN_TARGET_MS) { targetMs -= 5; calmSince = now; applyTarget(out); }
            if (!fast && nextFastTry != 0 && now >= nextFastTry && !fastTrying && !debugStaySlow) { // not the exclusive output
                int dev = deviceMs();
                if (dev >= 0 && !late(dev)) nextFastTry = 0;   // a shared output on the fast path (seen: 27 ms): nothing to gain
                else if (dev < 0) nextFastTry = now + 5_000;   // not measured yet
            }
            if (!fast && nextFastTry != 0 && now >= nextFastTry && !fastTrying && !debugStaySlow) { // on the slow output: is the fast one free now?
                fastTrying = true;
                nextFastTry = now + fastRetryMs(++fastTries);
                Thread look = new Thread(this::tryFast, "arcade-audio-fast");
                look.setDaemon(true);
                look.start();
            }
        }
        return heardMs(st[0], st[3]);
    }

    long lastGaps25;
    /** Sound arrived since the tick before (a silent game sends none: its queue stands empty). */
    volatile boolean flowing;
    private long packetsAtTick;

    private void applyTarget(long h) { aaudio.setLevels(h, RATE * targetMs / 1000, highFor(targetMs)); }

    long underruns() { return out != 0 ? underrunsBefore + st[1] : trackUnderruns; }
    int queueMs() { return out != 0 ? (int) (st[0] * 1000 / RATE) : track != null ? ringLevel * 1000 / RATE : -1; }
    /** AudioTrack path: frames left out to keep the delay at the target (bursts, sender clock). */
    long trackDropped() { return trackDropped; }
    int targetMs() { return targetMs; }
}
