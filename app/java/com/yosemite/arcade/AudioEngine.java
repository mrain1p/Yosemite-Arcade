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
 * The queue target adapts: it starts at 40 ms; each run-dry moment (Wi-Fi delivering packets in a
 * clump) raises it 10 ms, up to 80 ms; three calm minutes lower it 5 ms. Above target the output leaves
 * out a sample now and then (arcadeaudio.c), so the delay settles at the target instead of above it.
 */
final class AudioEngine {
    private static final int RATE = 48000, CH = 2;
    private static final int MIN_TARGET_MS = 20, START_TARGET_MS = 40, MAX_TARGET_MS = 80;

    private final ArrayBlockingQueue<byte[]> packets = new ArrayBlockingQueue<>(64);
    private volatile boolean running;
    private Thread thread;
    private MediaCodec decoder;
    private long out;              // NativeAudio handle, 0 when using AudioTrack. Guarded by outLock:
    private final Object outLock = new Object(); // closing it while another thread uses it is a native crash
    private volatile boolean reopen;             // the output device went away: the audio thread opens a new one
    private AudioTrack track;
    private volatile int gainQ8 = 256;
    private int targetMs = START_TARGET_MS;
    private long lastUnderruns, calmSince = System.currentTimeMillis();
    private Long lastTs;           // redundancy: newest timestamp already decoded
    // counters (read by stats)
    volatile long packetsIn, framesDecoded, queueDrops, quietGates, decodeErrors;
    volatile long gaps25, gapMaxMs, gaps25Total, gapMaxTotal; // network: messages more than 25 ms apart
    private long lastArrival;
    private boolean lastWasQuiet;
    private final long[] st = new long[12];
    String output = "starting";

    void start() {
        running = true;
        thread = new Thread(this::run, "arcade-audio");
        thread.start();
    }

    void stop() {
        running = false;
        if (thread != null) thread.interrupt();
        try { if (thread != null) thread.join(500); } catch (InterruptedException ignored) { }
        releaseAll();
    }

    /** 0..100 % (the game's own volume stays as it is on the server). */
    void setVolume(int percent) {
        gainQ8 = Math.max(0, Math.min(256, percent * 256 / 100));
        synchronized (outLock) { if (out != 0) NativeAudio.setGain(out, gainQ8); }
        AudioTrack t = track;
        if (t != null) t.setVolume(gainQ8 / 256f);
    }

    int volume() { return gainQ8 * 100 / 256; }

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
                synchronized (outLock) { if (out != 0) NativeAudio.setQuiet(out); }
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
        if (!packets.offer(p)) { packets.poll(); packets.offer(p); queueDrops++; }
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
            return;
        }
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        short[] pcm = new short[RATE / 10 * CH];
        long pts = 0;
        while (running) {
            byte[] p;
            try { p = packets.poll(20, TimeUnit.MILLISECONDS); } catch (InterruptedException e) { break; }
            if (reopen) { // HDMI re-synced, a receiver or headphones switched: the old output is dead
                reopen = false;
                closeOutput();
                try { openOutput(); } catch (Exception e) { output = "failed: " + e.getMessage(); break; }
            }
            try {
                if (p != null) {
                    int in = decoder.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer b = decoder.getInputBuffer(in);
                        b.clear();
                        b.put(p);
                        decoder.queueInputBuffer(in, 0, p.length, pts, 0);
                        pts += 10_000;
                    }
                }
                int o;
                while ((o = decoder.dequeueOutputBuffer(info, p != null ? 2_000 : 0)) >= 0) {
                    ByteBuffer b = decoder.getOutputBuffer(o);
                    int samples = info.size / 2;
                    if (samples > pcm.length) pcm = new short[samples];
                    b.position(info.offset);
                    b.order(ByteOrder.nativeOrder()).asShortBuffer().get(pcm, 0, samples);
                    decoder.releaseOutputBuffer(o, false);
                    play(pcm, samples / CH);
                }
            } catch (Exception e) {
                decodeErrors++;
                if (decodeErrors > 50) { output = "decoder failed"; break; }
            }
        }
        releaseAll();
    }

    private void play(short[] pcm, int frames) {
        framesDecoded += frames;
        synchronized (outLock) {
            if (out != 0) { NativeAudio.write(out, pcm, frames); return; }
        }
        AudioTrack t = track;
        if (t != null) t.write(pcm, 0, frames * CH, AudioTrack.WRITE_NON_BLOCKING);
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
            synchronized (outLock) {
                out = NativeAudio.open(RATE, CH, target, high);
                if (out != 0) {
                    NativeAudio.setGain(out, gainQ8);
                    NativeAudio.stats(out, st);
                    lastUnderruns = 0;
                    output = "AAudio " + (st[4] == 1 ? "exclusive" : "shared") + (st[5] == 1 ? ", low latency" : "")
                            + ", burst " + st[6];
                    return;
                }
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
                .setBufferSizeInBytes(Math.max(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT), RATE * CH * 2 * 40 / 1000));
        if (Build.VERSION.SDK_INT >= 26) b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
        track = b.build();
        track.setVolume(gainQ8 / 256f);
        track.play();
        output = "AudioTrack" + (NativeAudio.AVAILABLE ? " (AAudio refused)" : "");
    }

    private static int highFor(int targetMs) { return RATE * (targetMs + 50) / 1000; }

    /** Runs on the audio thread when it ends and again from stop(): each piece is released once. */
    private synchronized void releaseAll() {
        MediaCodec d = decoder; decoder = null;
        if (d != null) { try { d.stop(); } catch (Exception ignored) { } try { d.release(); } catch (Exception ignored) { } }
        closeOutput();
    }

    private void closeOutput() {
        synchronized (outLock) {
            long h = out; out = 0;
            if (h != 0) NativeAudio.close(h);
        }
        AudioTrack t = track; track = null;
        if (t != null) { try { t.stop(); } catch (Exception ignored) { } t.release(); }
    }

    // ---- stats (about once a second, from the activity) ----------------------------------

    /** Queue + output delay in ms, -1 when unknown. Also adapts the queue target. */
    int tick() {
        gaps25Total += gaps25; gapMaxTotal = Math.max(gapMaxTotal, gapMaxMs);
        lastGaps25 = gaps25; lastGapMaxMs = gapMaxMs; gaps25 = 0; gapMaxMs = 0;
        synchronized (outLock) {
            if (out == 0) return -1;
            NativeAudio.stats(out, st);
            if (st[11] == 1) { reopen = true; return -1; }
            long now = System.currentTimeMillis();
            long newRuns = st[1] - lastUnderruns;
            lastUnderruns = st[1];
            // a dropout is audible, a few ms more delay isn't: up quickly, down slowly
            if (newRuns > 0 && targetMs < MAX_TARGET_MS) { targetMs += 10; calmSince = now; applyTarget(out); }
            else if (newRuns > 0) calmSince = now;
            else if (now - calmSince > 180_000 && targetMs > MIN_TARGET_MS) { targetMs -= 5; calmSince = now; applyTarget(out); }
        }
        long queueUs = st[0] * 1_000_000L / RATE;
        return st[3] < 0 ? -1 : (int) ((queueUs + st[3]) / 1000);
    }

    long lastGaps25, lastGapMaxMs;

    private void applyTarget(long h) { NativeAudio.setLevels(h, RATE * targetMs / 1000, highFor(targetMs)); }

    long underruns() { return out != 0 ? st[1] : 0; }
    int queueMs() { return out != 0 ? (int) (st[0] * 1000 / RATE) : -1; }
    int targetMs() { return targetMs; }
}
