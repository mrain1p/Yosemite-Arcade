package com.yosemite.arcade;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Surface;

import java.util.ArrayDeque;

import java.nio.ByteBuffer;

/**
 * Stream picture: Selkies video messages (0x04, 12-byte header + H.264) → hardware decoder → screen.
 *
 * Decoder: the TV's dedicated low-latency one when it has it (Google TV Streamer:
 * c2.mtk.avc.decoder.lowlatency), else a hardware decoder with the low-latency feature, else the
 * default with Moonlight's low-latency keys.
 *
 * Feeding the decoder, three threads: the network thread decides on each frame as it arrives (DecodeGate) and queues
 * a copy; "arcade-video-in" waits for a free decoder input buffer and hands it over (opening the decoder at a
 * keyframe); "arcade-video-out" takes decoded frames. The network thread never waits for the decoder, so sound and
 * the socket keep flowing while it is behind. A decoder that stays behind gets fewer frames: DecodePace asks the
 * server for a lower frame rate (DECODE_PACE), once a second, from the host's connection only.
 *
 * Showing frames, two ways (Moonlight's names):
 *  - smooth ("balanced", default): decoded frames wait in a queue of at most two; on every screen
 *    refresh (Choreographer) exactly one is handed to the screen. Wi-Fi delivers frames in small clumps;
 *    handing them over as they come made two land in one refresh (one lost) and the next refresh repeat
 *    (measured: 45-53 of 60 frames really shown). Costs about one refresh of delay; QueueWait counts it for the
 *    end line and says why the second frame is not let go early.
 *  - lowest latency: the newest decoded frame goes to the screen at once, older ones are dropped.
 * framesShown counts what Android reports as really rendered (OnFrameRenderedListener).
 *
 * Header (big-endian): u8 0x04, u8 flags (low nibble 1 = keyframe, high nibble the codec: 1 H.264, 2 VP8, 3 VP9,
 * 4 AV1, 5 H.265, the seat's own numbers), u16 frame id, u16 stripe y, u16 width, u16 height, u16 reference frame id.
 * The pipe decodes whatever codec the frames say, opening the device's decoder for it at a keyframe. The app asks the
 * seat for H.264 (every device decodes it in hardware); the others arrive only from a debug start command so far.
 */
final class VideoPipe {

    interface Listener {
        /** The picture can't continue without a keyframe (start, decoder error, a missing frame). */
        void needKeyframe(String why);
        /** A frame we let go (host only): the server's encoder then builds the next frames on one we have. */
        void lostFrame(int id);
        /** First frame on screen. */
        void onFirstFrame(int width, int height);
        /** The picture came at another size after the first (the decoder opened again for it): the screen's shape follows. */
        default void onSize(int width, int height) { }
        /**
         * The decoder can't keep up: ask the server for this many frames a second (0: as many as the stream has). Called
         * with the decision it says, under one lock (no other pace call comes between): queue it, nothing slow.
         * @param why null: the decoder's own change; else what says it (a rest, a new connection), and the caller logs
         */
        void decodePace(int fps, String why);
    }

    /** The frame rate the stream is asked for (StreamActivity's SETTINGS): a pace that rises to it asks for nothing. */
    static final int STREAM_FPS = 60;

    private final Listener listener;
    private volatile Surface surface;
    private volatile MediaCodec codec;
    private volatile String codecName = "";
    private int openCodec; // the header's codec number the open decoder is for (0: none). Guarded by this

    /** Android's name for the header's codec number; null for one this pipe does not decode. */
    static String mimeOf(int codecId) {
        switch (codecId) {
            case 1: return "video/avc";
            case 2: return "video/x-vnd.on2.vp8";
            case 3: return "video/x-vnd.on2.vp9";
            case 4: return "video/av01";
            case 5: return "video/hevc";
            default: return null;
        }
    }
    // Android's own software decoder: it seems to freeze on a gap in the frames (H.264 frame_num) rather than take a
    // frame built past a lost one (a phone emulator's picture stood still, 2026-12-06; not yet proven), so a frame it
    // lets go is repaired by a keyframe instead of LOST_FRAME.
    private volatile boolean software;
    private int width, height;
    /**
     * This pipe's connection is the stream's host: its LOST_FRAME and DECODE_PACE reach the server (rule 10). A guest's
     * frames let go are repaired by a keyframe, and it asks for no pace (that sets the capture rate of everyone's game).
     */
    volatile boolean host = true;

    // ---- the gate: the network thread decides, the feed thread hands over (all under feedLock) ----
    private final Object feedLock = new Object();
    private final DecodeGate gate = new DecodeGate();
    private final DecodePace pace = new DecodePace(STREAM_FPS);
    /**
     * A pace is decided and said in one step: the tick, a rest and a new size run on different threads, and one that
     * came between another's decision and its DECODE_PACE would be overtaken by it (the server left holding a pace
     * DecodePace thinks is off). DecodePace's own lock isn't used for this: the decoder threads count frames under it.
     */
    private final Object paceSay = new Object();
    private final ArrayDeque<Frame> feed = new ArrayDeque<>();  // decided on, waiting for a decoder input buffer
    private final ArrayDeque<Frame> spare = new ArrayDeque<>(); // copies to reuse (the socket reuses its buffer)
    private Frame feeding;           // the one the feed thread is handing over
    private volatile int superseded; // a flush or a new decoder: frames queued before it are not fed
    private Thread feedThread;
    private int lastId = -1;
    private long lastAskMs;
    // the decoder's own backlog: pts of the last frame handed to it, and of the last one it turned out; less what it
    // holds even while keeping up
    private volatile long fed, lastOut;
    private final DecoderHold hold = new DecoderHold();
    // A flush fails the output thread's calls: the waiting dequeue is cancelled, and every call fails at once until the
    // flush is done (MediaCodec isn't "executing" while FLUSHING). The output thread carries on while flushing is set,
    // and once more after it (flushGen moves on when the flush is done).
    private volatile boolean flushing;
    private volatile int flushGen;
    private volatile boolean opening; // a decoder is being opened: what waits for it is not the decoder falling behind
    private volatile boolean everPaced;
    volatile long framesLost, olderRefs; // olderRefs: frames built on an older frame than the last (normal)
    volatile long gateDrops, flushes, pacedSeconds, inputWaits; // inputWaits: frames that waited for a decoder input buffer
    volatile int lowestPace;
    private Thread outThread;
    private volatile boolean running = true;
    private final java.util.concurrent.atomic.AtomicBoolean firstShown = new java.util.concurrent.atomic.AtomicBoolean();
    // stats
    volatile long framesIn, framesShown, framesDropped, keyframes, bytesIn;
    volatile long decodeUsSum, decodeCount, decodeUsMax;
    private final long[] queuedAt = new long[64]; // by pts slot: when each frame went into the decoder
    private final boolean paced;
    private final ArrayDeque<Integer> ready = new ArrayDeque<>(); // decoded, waiting for a refresh (paced)
    private final ArrayDeque<Long> readyAt = new ArrayDeque<>();  // when each got in line (System.nanoTime), in step with ready
    /** What that queue costs, for the end line. Smooth pacing only. */
    private final QueueWait queueWait = new QueueWait();
    private final Handler vsync;
    /**
     * One refresh thread for the app's life, shared by each game's pipe in turn: the Choreographer Android makes for
     * it can't be closed, so a thread per game left one behind at every game's end (StrictMode: "dispose not called").
     * A stopped pipe's callbacks see running false and post nothing more.
     */
    private static HandlerThread vsyncThread;

    private static synchronized android.os.Looper vsyncLooper() {
        if (vsyncThread == null || !vsyncThread.isAlive()) {
            vsyncThread = new HandlerThread("arcade-video-vsync", Process.THREAD_PRIORITY_URGENT_DISPLAY);
            vsyncThread.start();
        }
        return vsyncThread.getLooper();
    }
    volatile long framesReleased;
    // Game frame rate: the server always streams 60; a 30 fps game sends every frame twice, the copy tiny
    // (nothing changed). Count the frames that carry a picture change; in Auto, a 30 fps game's copies are
    // left out and each game frame stays on screen exactly 2 refreshes (even pacing, no 1-3 judder).
    volatile long framesNew, repeatsSkipped;
    volatile boolean autoRate = true;
    private volatile boolean game30, copiesTiny30; // detected 30 fps game / and its copies are tiny (can be left out)
    private final boolean[] repeatAt = new boolean[64]; // by pts slot
    private double bigAvg = 20_000;
    private int winFrames, winNew, votes30, votes60, winAlt, altVotes30, altVotes60, prevLen, prevLen2;
    private int vsyncsSinceRelease = 9;

    VideoPipe(Listener listener, boolean paced) {
        this.listener = listener;
        this.paced = paced;
        vsync = new Handler(vsyncLooper());
        if (paced) vsync.post(() -> Choreographer.getInstance().postFrameCallback(onRefresh));
        vsync.postDelayed(paceTick, 1000);
    }

    /** Once a second: does the decoder keep up? (Host only: a guest asks for no pace.) */
    private final Runnable paceTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            vsync.postDelayed(this, 1000);
            if (!host) return;
            int cap;
            synchronized (paceSay) {
                int changed = pace.second();
                cap = pace.stated();
                if (changed != DecodePace.UNCHANGED) {
                    if (changed > 0) everPaced = true;
                    listener.decodePace(changed, null);
                }
            }
            if (cap > 0) {
                pacedSeconds++;
                if (lowestPace == 0 || cap < lowestPace) lowestPace = cap;
            }
        }
    };

    /**
     * A new connection: the pace is said again (0 to clear one asked for earlier), unless this stream was never paced.
     * Resting (the host stepped away or its picture is hidden) it is 0: a kept pace waits until the decoder is behind again.
     */
    void restatePace() {
        synchronized (paceSay) {
            if (everPaced && host) listener.decodePace(pace.stated(), "a new connection");
        }
    }

    /**
     * The host stops decoding its picture (stepped away, the picture hidden, the stream ending): the pace caps everyone's
     * capture, so it comes off; what was learnt is kept. True when the server held one: DECODE_PACE 0 went out (host).
     */
    boolean restPace(String why) {
        synchronized (paceSay) {
            if (!pace.rest()) return false;
            if (host) listener.decodePace(0, why);
            return true;
        }
    }

    /**
     * Decode backlog: frames decided on and not yet turned out by the decoder, less those it holds even while keeping
     * up (DecoderHold). Under feedLock.
     */
    private int backlog() {
        if (opening) return 0;
        return feed.size() + (feeding != null ? 1 : 0) + hold.behind(fed - lastOut);
    }

    /** Smooth pacing: one decoded frame per screen refresh. */
    private final Choreographer.FrameCallback onRefresh = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            MediaCodec c = codec;
            vsyncsSinceRelease++;
            Integer idx = null;
            boolean hold = autoRate && copiesTiny30 && vsyncsSinceRelease < 2; // each game frame stays 2 refreshes
            if (!hold) synchronized (ready) {
                int depth = ready.size();
                queueWait.refresh(depth, depth == 0 ? 0 : waitedMs(readyAt.peekFirst(), frameTimeNanos), frameTimeNanos / 1_000_000);
                idx = ready.pollFirst();
                readyAt.pollFirst();
            }
            if (idx != null && c != null) {
                try { c.releaseOutputBuffer(idx, frameTimeNanos); framesReleased++; vsyncsSinceRelease = 0; firstOut(); } catch (Exception ignored) { }
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    /** How long a frame that got in line at {@code at} has waited at the refresh of {@code frameTimeNanos} (same clock). */
    private static int waitedMs(Long at, long frameTimeNanos) {
        return at == null ? 0 : (int) Math.max(0, Math.min(1000, (frameTimeNanos - at) / 1_000_000));
    }

    /** Smooth pacing's queue in words, for the stream's end line ("" in lowest delay: it has no queue). */
    String queueSummary() { return paced ? queueWait.summary() : ""; }

    String decoderName() { return codecName; }

    /** Frames the decoder holds even while it keeps up (for the stats). */
    int decoderHolds() { return hold.held(); }

    /** Game runs at about 30 fps (detected), for the stats. */
    boolean game30() { return game30; }

    /** Auto frame rate is evening out a 30 fps game (its copies are tiny, so they're left out). */
    boolean evenCadence() { return autoRate && paced && copiesTiny30; }

    /** Network thread: is this frame a copy of the last one (tiny)? Also votes on the game's frame rate. */
    private boolean countRate(int len) {
        boolean repeat = len < 1500 && len < bigAvg / 8;
        if (!repeat) { framesNew++; winNew++; bigAvg += (len - bigAvg) * 0.02; }
        // A constant-bitrate encoder still spends bits on a copy (it sharpens the same picture), so copies
        // aren't tiny there; but a 30 fps game then gives a steady small/big/small/big rhythm a 60 fps game doesn't.
        if (prevLen2 > 0 && ((prevLen < prevLen2) != (len < prevLen))
                && Math.min(len, prevLen) < 0.85 * Math.max(len, prevLen)) winAlt++;
        prevLen2 = prevLen; prevLen = len;
        if (++winFrames >= 60) { // about a second
            if (winNew >= 24 && winNew <= 36) { votes30++; votes60 = 0; }
            else if (winNew > 45) { votes60++; votes30 = 0; }
            // fewer than 24: a still screen (menu, pause): no vote
            if (votes30 >= 2) copiesTiny30 = true;
            if (votes60 >= 2) copiesTiny30 = false;
            if (winNew >= 24) { // not a still screen
                if (winAlt >= 48) { altVotes30++; altVotes60 = 0; }
                else if (winAlt <= 30) { altVotes60++; altVotes30 = 0; }
            }
            boolean alt30 = altVotes30 >= 2 ? true : altVotes60 >= 2 ? false : game30 && !copiesTiny30;
            game30 = copiesTiny30 || alt30;
            winFrames = 0; winNew = 0; winAlt = 0;
        }
        return repeat;
    }

    /** The surface is ready (or gone, with null). Frames before that are skipped; a keyframe follows. */
    synchronized void setSurface(Surface s) {
        surface = s;
        releaseCodec();
        synchronized (feedLock) {
            gate.configured();
            dropQueued();
            lastAskMs = SystemClock.uptimeMillis();
        }
        if (s == null) return;
        if (feedThread == null) {
            feedThread = new Thread(this::feedLoop, "arcade-video-in");
            feedThread.setDaemon(true);
            feedThread.start();
        }
        listener.needKeyframe("surface ready");
    }

    /** A copy of one frame on its way to the decoder. */
    private static final class Frame {
        byte[] data = new byte[0];
        int len, w, h, gen, codec;
        boolean key, flush, repeat;
    }

    /**
     * Network thread: decides on the frame (DecodeGate) and queues a copy for the feed thread. Never waits for the
     * decoder.
     */
    void onFrame(byte[] d, int len) {
        if (len <= 12) return;
        boolean repeat = countRate(len);
        framesIn++;
        bytesIn += len;
        boolean key = (d[1] & 0x0F) == 1;
        int codecId = (d[1] >> 4) & 0x0F;
        int id = ((d[2] & 0xFF) << 8) | (d[3] & 0xFF);
        int w = ((d[6] & 0xFF) << 8) | (d[7] & 0xFF), h = ((d[8] & 0xFF) << 8) | (d[9] & 0xFF);
        int ref = ((d[10] & 0xFF) << 8) | (d[11] & 0xFF);
        if (mimeOf(codecId) == null) { listener.needKeyframe("unknown codec " + codecId); return; }
        if (surface == null || !running) return; // a frame still on its way after stop() must not reopen the decoder
        if (key) keyframes++;
        long now = SystemClock.uptimeMillis();
        boolean report = false;
        String ask = null;
        synchronized (feedLock) {
            int waiting = backlog();
            int decision = gate.decide(key, id, ref, waiting, now);
            if (decision != DecodeGate.NO_KEY) pace.decided(waiting, decision != DecodeGate.DECODE);
            if (decision == DecodeGate.FLUSH) {
                // all that waits predicts from before this keyframe and would only show late: it goes, and the
                // keyframe is decoded in its place
                flushes++;
                dropQueued();
            }
            switch (decision) {
                case DecodeGate.FLUSH:
                case DecodeGate.DECODE:
                    if (!key && ref != lastId) olderRefs++;
                    lastId = id;
                    Frame f = spare.isEmpty() ? new Frame() : spare.pollFirst();
                    int n = len - 12;
                    if (f.data.length < n) f.data = new byte[Math.max(n, 64 * 1024)];
                    System.arraycopy(d, 12, f.data, 0, n);
                    f.len = n; f.w = w; f.h = h; f.key = key; f.repeat = repeat; f.codec = codecId;
                    f.flush = decision == DecodeGate.FLUSH;
                    f.gen = superseded;
                    feed.addLast(f);
                    feedLock.notifyAll();
                    break;
                case DecodeGate.DROP:
                case DecodeGate.DEPENDENT:
                    framesLost++;
                    if (decision == DecodeGate.DROP) gateDrops++;
                    if (host && !software) report = true; // the server's encoder predicts past it
                    else { // a guest can't say so; Android's software decoder would freeze on the gap
                        gate.invalidated();
                        ask = host ? "frame let go (software decoder)" : "frame let go (guest)";
                    }
                    break;
                case DecodeGate.DROP_FOR_KEY:
                    framesLost++;
                    gateDrops++;
                    ask = "decoder behind";
                    break;
                case DecodeGate.STALE:
                    framesLost++;
                    ask = "frames lost for 1 s";
                    break;
                default: // NO_KEY: asked already; again once a second, in case that keyframe never came
                    if (now - lastAskMs >= 1000) ask = "no keyframe yet";
            }
            if (ask != null) lastAskMs = now;
        }
        if (report) listener.lostFrame(id);
        if (ask != null) listener.needKeyframe(ask);
    }

    /** Throws away what waits for the decoder (and the frame being handed over). Under feedLock. */
    private void dropQueued() {
        superseded++;
        Frame f;
        while ((f = feed.pollFirst()) != null) spareFrame(f);
    }

    private void spareFrame(Frame f) {
        if (spare.size() < 8) spare.addLast(f);
    }

    /** The feed thread: hands each frame to the decoder, waiting as long as it takes for a free input buffer. */
    private void feedLoop() {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY); } catch (Exception ignored) { }
        while (running) {
            Frame f;
            synchronized (feedLock) {
                while (running && feed.isEmpty()) {
                    try { feedLock.wait(200); } catch (InterruptedException e) { return; }
                }
                if (!running) return;
                f = feed.pollFirst();
                feeding = f;
            }
            try {
                feedOne(f);
            } finally {
                synchronized (feedLock) { feeding = null; spareFrame(f); }
            }
        }
    }

    private void feedOne(Frame f) {
        MediaCodec c;
        synchronized (this) {
            if (!running || surface == null || f.gen != superseded) return;
            if (f.key) {
                // the output side died (decoder error): start the decoder over with this keyframe
                boolean outDead = codec != null && outThread != null && !outThread.isAlive();
                if (codec == null || outDead || f.w != width || f.h != height || f.codec != openCodec) {
                    if (width != 0 && (f.w != width || f.h != height)) newSize();
                    releaseCodec();
                    if (!openCodec(f.w, f.h, f.codec)) { noDecoder(); return; }
                } else if (f.flush) {
                    flushCodec();
                }
            }
            c = codec;
            if (c == null || f.codec != openCodec) return; // waiting for a keyframe (asked for)
        }
        // Wait for a free input buffer, without the pipe's lock (a new screen or stop() may release the decoder
        // meanwhile). A frame is never called lost here: the gate lets frames go only when the backlog stands.
        int in;
        boolean waited = false;
        while (true) {
            try {
                in = c.dequeueInputBuffer(10_000);
            } catch (Exception e) {
                if (running && codec == c) decoderError(c, e);
                return;
            }
            if (in >= 0) break;
            if (!waited) { waited = true; inputWaits++; }
            if (!running || codec != c || f.gen != superseded) return; // released, or a keyframe made it pointless
        }
        synchronized (this) {
            if (codec != c) return;
            try {
                ByteBuffer b = c.getInputBuffer(in);
                b.clear();
                b.put(f.data, 0, f.len);
                long pts = fed + 1; // a counter: when it went in, and how many the decoder holds
                queuedAt[(int) (pts & 63)] = System.nanoTime();
                repeatAt[(int) (pts & 63)] = f.repeat;
                c.queueInputBuffer(in, 0, f.len, pts, f.key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                fed = pts;
            } catch (Exception e) {
                decoderError(c, e);
            }
        }
    }

    /**
     * A keyframe while behind: the decoder forgets what it holds and starts at this keyframe. Holding this pipe, on
     * the feed thread (never in the middle of waiting for an input buffer). A decoder that won't flush starts over.
     */
    private void flushCodec() {
        MediaCodec c = codec;
        synchronized (ready) { ready.clear(); readyAt.clear(); } // its decoded frames are gone with the flush
        flushing = true;
        boolean ok;
        try {
            c.flush();
            lastOut = fed;
            ok = true;
        } catch (Exception e) {
            ok = false;
        } finally {
            flushGen++;
            flushing = false;
        }
        if (!ok) {
            releaseCodec();
            if (!openCodec(width, height, openCodec)) noDecoder();
        }
    }

    /** The picture changed size: the pace learnt for the old size doesn't hold. */
    private void newSize() {
        synchronized (paceSay) {
            if (pace.reset() && host) listener.decodePace(0, null);
        }
    }

    private void noDecoder() {
        synchronized (feedLock) { gate.configured(); dropQueued(); lastAskMs = SystemClock.uptimeMillis(); }
        listener.needKeyframe("no decoder");
    }

    private void decoderError(MediaCodec c, Exception e) {
        synchronized (this) { if (codec == c) releaseCodec(); }
        synchronized (feedLock) { gate.configured(); dropQueued(); lastAskMs = SystemClock.uptimeMillis(); }
        listener.needKeyframe("decoder error: " + e.getMessage());
    }

    void stop() {
        running = false;
        synchronized (feedLock) { dropQueued(); feedLock.notifyAll(); }
        synchronized (this) { releaseCodec(); }
        vsync.removeCallbacksAndMessages(null); // (the thread stays for the next game)
    }

    /**
     * First frame handed to the screen (also when a TV never reports rendered frames). No lock on this pipe: it is
     * called from the decoder's frame-rendered callback, which on Android 7 holds the decoder's own lock, while
     * stop() holds this pipe and waits for that decoder lock in MediaCodec.stop(): a deadlock (Fire TV froze on quit).
     */
    private void firstOut() {
        if (firstShown.compareAndSet(false, true)) listener.onFirstFrame(width, height);
    }

    // ---- decoder ------------------------------------------------------------------------------

    private boolean openCodec(int w, int h, int codecId) {
        opening = true;
        try {
            return tryOpen(w, h, codecId);
        } finally {
            opening = false;
        }
    }

    private boolean tryOpen(int w, int h, int codecId) {
        String mime = mimeOf(codecId);
        if (mime == null) return false;
        String name = pickDecoder(mime);
        for (int attempt = 0; attempt < 3; attempt++) {
            MediaCodec c = null;
            try {
                c = name != null ? MediaCodec.createByCodecName(name) : MediaCodec.createDecoderByType(mime);
                MediaFormat f = MediaFormat.createVideoFormat(mime, w, h);
                if (attempt < 2) {
                    if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
                    f.setInteger(MediaFormat.KEY_PRIORITY, 0); // real time
                }
                if (attempt == 0 && c.getName().toLowerCase(java.util.Locale.ROOT).contains("mtk")) {
                    f.setInteger("vdec-lowlatency", 1); // MediaTek (Moonlight)
                }
                c.configure(f, surface, null, 0);
                c.setOnFrameRenderedListener((mc, pts, nanoTime) -> {
                    framesShown++;
                    firstOut();
                }, vsync);
                c.start();
                lastOut = fed; // nothing of the old decoder's is waiting any more
                hold.reset(); // and how many frames this one holds is learnt again
                codec = c;
                openCodec = codecId;
                codecName = c.getName();
                String n = codecName.toLowerCase(java.util.Locale.ROOT);
                software = n.startsWith("c2.android.") || n.startsWith("omx.google.");
                boolean resized = firstShown.get() && (w != width || h != height);
                width = w; height = h;
                if (resized) listener.onSize(w, h); // (only posts: no lock taken under this pipe's)
                startOutput(c);
                return true;
            } catch (Exception e) {
                if (c != null) c.release();
            }
        }
        return false;
    }

    /** The TV's low-latency H.264 decoder if it has one; null = Android's default. */
    static String pickDecoder() { return pickDecoder(MediaFormat.MIMETYPE_VIDEO_AVC); }

    /** The device's best decoder for a format: hardware first, a low-latency one before any other; null = Android's default. */
    static String pickDecoder(String mime) {
        String best = null;
        int bestScore = -1;
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (i.isEncoder()) continue;
            boolean avc = false;
            for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime)) avc = true;
            if (!avc) continue;
            String n = i.getName().toLowerCase(java.util.Locale.ROOT);
            if (n.contains("secure")) continue;
            int score = 0;
            boolean software = Build.VERSION.SDK_INT >= 29 ? i.isSoftwareOnly() : n.startsWith("omx.google") || n.startsWith("c2.android");
            if (!software) score += 10;
            try {
                if (Build.VERSION.SDK_INT >= 30 && i.getCapabilitiesForType(mime)
                        .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) score += 5;
            } catch (Exception ignored) { }
            if (n.endsWith(".lowlatency") || n.contains("low-latency") || n.contains("lowlatency")) score += 5;
            if (score > bestScore) { bestScore = score; best = i.getName(); }
        }
        return best;
    }

    private void startOutput(final MediaCodec c) {
        outThread = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int seenFlush = flushGen;
            while (running && codec == c) {
                try {
                    int idx = c.dequeueOutputBuffer(info, 20_000);
                    if (idx < 0) continue;
                    turnedOut(info.presentationTimeUs);
                    long now = System.nanoTime();
                    long us = (now - queuedAt[(int) (info.presentationTimeUs & 63)]) / 1000;
                    if (us > 0 && us < 1_000_000) {
                        decodeUsSum += us; decodeCount++;
                        if (us > decodeUsMax) decodeUsMax = us;
                    }
                    if (paced && autoRate && copiesTiny30 && repeatAt[(int) (info.presentationTimeUs & 63)]) {
                        c.releaseOutputBuffer(idx, false); // a copy of the frame already queued
                        repeatsSkipped++;
                        continue;
                    }
                    if (paced) {
                        synchronized (ready) {
                            ready.addLast(idx);
                            readyAt.addLast(now);
                            while (ready.size() > 2) { readyAt.pollFirst(); c.releaseOutputBuffer(ready.pollFirst(), false); framesDropped++; }
                        }
                        continue;
                    }
                    // lowest latency: newest only, drop the older ones already decoded
                    int next;
                    while ((next = c.dequeueOutputBuffer(info, 0)) >= 0) {
                        turnedOut(info.presentationTimeUs);
                        c.releaseOutputBuffer(idx, false);
                        framesDropped++;
                        idx = next;
                    }
                    c.releaseOutputBuffer(idx, now);
                    framesReleased++;
                    firstOut();
                } catch (Exception e) {
                    if (flushing) { // a keyframe is flushing the decoder under us: every call fails until it is done
                        try { Thread.sleep(1); } catch (InterruptedException ie) { break; }
                        continue;
                    }
                    if (flushGen != seenFlush) { seenFlush = flushGen; continue; } // one call caught by a flush just done
                    if (running && codec == c) { // it failed: the feed thread starts it over at the next keyframe
                        synchronized (feedLock) { gate.invalidated(); lastAskMs = SystemClock.uptimeMillis(); }
                        listener.needKeyframe("decoder output stopped");
                    }
                    break;
                }
            }
        }, "arcade-video-out");
        outThread.start();
    }

    /** Output thread: the decoder turned out the frame handed to it as pts. */
    private void turnedOut(long pts) {
        hold.turnedOut(pts, fed);
        if (pts > lastOut) lastOut = pts;
        pace.decoded();
    }

    private void releaseCodec() {
        MediaCodec c = codec;
        codec = null;
        synchronized (ready) { ready.clear(); readyAt.clear(); } // buffers of the old decoder
        if (c == null) return;
        try { c.stop(); } catch (Exception ignored) { }
        try { c.release(); } catch (Exception ignored) { }
        Thread t = outThread;
        if (t != null && t != Thread.currentThread()) {
            try { t.join(200); } catch (InterruptedException ignored) { }
        }
    }
}
