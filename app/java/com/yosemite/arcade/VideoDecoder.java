package com.yosemite.arcade;

import android.media.MediaCodec;
import android.os.Handler;
import android.os.Process;
import android.view.Surface;

import java.nio.ByteBuffer;

/**
 * The stream picture's hardware decoder and its two threads. "arcade-video-in" takes each frame VideoPipe queued
 * ({@link FrameFeed}) and waits as long as it takes for a free decoder input buffer to hand it over, opening the decoder
 * at a keyframe ({@link Decoders} chooses which, and its low-latency keys) and flushing it for a keyframe that came
 * while behind. "arcade-video-out" takes decoded frames and gives them to {@link FrameShow}.
 *
 * Its lock guards the decoder's open, flush and release and each hand-over. Lock order: this, then the feed lock
 * (FrameFeed) or the pace lock (VideoPipe.paceSay), never the other way. The frame-rendered callback takes no lock
 * here (FrameShow.firstOut).
 */
final class VideoDecoder {

    /** What the decoder tells the pipe. */
    interface Owner {
        /**
         * A keyframe at another size or in another format than the decoder's (the seat moved a game from H.265 to
         * H.264): the pace learnt for the old one doesn't hold. Under this lock.
         */
        void newSize();
        /** No decoder now (none opened, or it failed): what waits is dropped and a keyframe asked for. */
        void restart(String why);
        /** The output side failed by itself: the feed thread starts the decoder over at the next keyframe, asked for. */
        void outputStopped();
        /** The decoder turned out a frame. Output thread. */
        void decoded();
        /** A decoder opened at a new size after the first picture. Under this lock: only post. */
        void resized(int width, int height);
    }

    private final Owner owner;
    private final FrameFeed frames;
    private final FrameShow show;
    private final VideoStats stats;
    private final Handler vsync;
    private volatile boolean running = true;
    private volatile Surface surface;
    private volatile MediaCodec codec;
    private volatile String codecName = "";
    private int openCodec; // the header's codec number the open decoder is for (0: none). Guarded by this
    private volatile int codecShown; // the same, for readers without the lock (the stats tick, CodecChoice)
    // the open attempt (Decoders.keys) the decoder opened with, and the pts fed before it: nothing turned out since = lastOut <= openFed
    private volatile int openAttempt;
    private volatile long openFed;

    // Android's own software decoder: it seems to freeze on a gap in the frames (H.264 frame_num) rather than take a
    // frame built past a lost one (a phone emulator's picture stood still, 2026-12-06; not yet proven), so a frame it
    // lets go is repaired by a keyframe instead of LOST_FRAME.
    private volatile boolean software;
    private int width, height;
    private Thread feedThread, outThread;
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
    private final long[] queuedAt = new long[64]; // by pts slot: when each frame went into the decoder
    private final boolean[] repeatAt = new boolean[64]; // by pts slot: a copy of the frame before

    /** vsync: the picture's refresh thread (the frame-rendered callbacks come there). */
    VideoDecoder(Owner owner, FrameFeed frames, FrameShow show, VideoStats stats, Handler vsync) {
        this.owner = owner;
        this.frames = frames;
        this.show = show;
        this.stats = stats;
        this.vsync = vsync;
    }

    /** The surface (null: gone). Under this lock: the decoder drawing on the old one is released. */
    synchronized void setSurface(Surface s) {
        surface = s;
        release();
    }

    boolean hasSurface() { return surface != null; }

    /** Starts the feed thread (once). Under this lock. */
    synchronized void start() {
        if (feedThread == null) {
            feedThread = new Thread(this::feedLoop, "arcade-video-in");
            feedThread.setDaemon(true);
            feedThread.start();
        }
    }

    /** The picture ends: the threads stop at their next look (the owner then closes the feed and releases). */
    void stop() { running = false; }

    String name() { return codecName; }

    /** The header's codec number the latest decoder opened for (0: none yet). Any thread. */
    int codec() { return codecShown; }

    /** Android's software decoder (it freezes on a gap: a frame let go is repaired by a keyframe). */
    boolean software() { return software; }

    int width() { return width; }

    int height() { return height; }

    /** Frames handed to the decoder and not yet turned out, less those it holds even while keeping up. */
    int behind() { return hold.behind(fed - lastOut); }

    /** A decoder is being opened: what waits for it is not the decoder falling behind. */
    boolean opening() { return opening; }

    /** Frames the decoder holds even while it keeps up (for the stats). */
    int holds() { return hold.held(); }

    // ---- the feed thread ------------------------------------------------------------------------

    /** Hands each frame to the decoder, waiting as long as it takes for a free input buffer. */
    private void feedLoop() {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY); } catch (Exception ignored) { }
        while (running) {
            FrameFeed.Frame f;
            try { f = frames.take(); } catch (InterruptedException e) { return; }
            if (f == null) return; // closed
            try {
                feedOne(f);
            } finally {
                frames.done(f);
            }
        }
    }

    private void feedOne(FrameFeed.Frame f) {
        MediaCodec c;
        synchronized (this) {
            if (!running || surface == null || frames.stale(f)) return;
            if (f.key) {
                // the output side died (decoder error): start the decoder over with this keyframe
                boolean outDead = codec != null && outThread != null && !outThread.isAlive();
                if (codec == null || outDead || f.w != width || f.h != height || f.codec != openCodec) {
                    if (width != 0 && (f.w != width || f.h != height || openCodec != 0 && f.codec != openCodec)) owner.newSize();
                    release();
                    if (!open(f.w, f.h, f.codec)) { noDecoder(); return; }
                } else if (f.flush) {
                    flush();
                }
            }
            c = codec;
            if (c == null || f.codec != openCodec) return; // waiting for a keyframe (asked for)
        }
        // Wait for a free input buffer, without this lock (a new screen or a stop may release the decoder
        // meanwhile). A frame is never called lost here: the gate lets frames go only when the backlog stands.
        int in;
        boolean waited = false;
        while (true) {
            try {
                in = c.dequeueInputBuffer(10_000);
            } catch (Exception e) {
                if (running && codec == c) failed(c, e);
                return;
            }
            if (in >= 0) break;
            if (!waited) { waited = true; stats.inputWaits++; }
            if (!running || codec != c || frames.stale(f)) return; // released, or a keyframe made it pointless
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
                failed(c, e);
            }
        }
    }

    /**
     * A keyframe while behind: the decoder forgets what it holds and starts at this keyframe. Under this lock, on the
     * feed thread (never in the middle of waiting for an input buffer). A decoder that won't flush starts over.
     */
    private void flush() {
        MediaCodec c = codec;
        show.clear(); // its decoded frames are gone with the flush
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
            release();
            if (!open(width, height, openCodec)) noDecoder();
        }
    }

    private void noDecoder() {
        owner.restart("no decoder");
    }

    private void failed(MediaCodec c, Exception e) {
        synchronized (this) { if (codec == c) { brokeEarly(); release(); } }
        owner.restart("decoder error: " + e.getMessage());
    }

    /**
     * The open decoder failed. If not one frame came out of it since it opened, the keys it opened with are suspect:
     * it opens with the next attempt's from now on (Decoders.brokeAt). Under this lock, or on the output thread.
     */
    private void brokeEarly() {
        if (lastOut > openFed) return; // it decoded: the keys work, something else went wrong
        int next = Decoders.brokeAt(codecName, openAttempt);
        if (next >= 0) stats.decoderStepDown = codecName + " opens with keys " + next + " of " + (Decoders.ATTEMPTS - 1);
    }

    // ---- open and release -----------------------------------------------------------------------

    private boolean open(int w, int h, int codecId) {
        opening = true;
        try {
            return tryOpen(w, h, codecId);
        } finally {
            opening = false;
        }
    }

    private boolean tryOpen(int w, int h, int codecId) {
        String mime = Decoders.mimeOf(codecId);
        if (mime == null) return false;
        String name = Decoders.pick(mime);
        for (int attempt = Decoders.firstAttempt(name); attempt < Decoders.ATTEMPTS; attempt++) {
            MediaCodec c = null;
            try {
                c = name != null ? MediaCodec.createByCodecName(name) : MediaCodec.createDecoderByType(mime);
                c.configure(Decoders.format(mime, w, h, attempt, c.getName()), surface, null, 0);
                c.setOnFrameRenderedListener((mc, pts, nanoTime) -> {
                    stats.framesShown++;
                    show.rendered(pts);
                    show.firstOut();
                }, vsync);
                c.start();
                lastOut = fed; // nothing of the old decoder's is waiting any more
                hold.reset(); // and how many frames this one holds is learnt again
                codec = c;
                show.use(c);
                openCodec = codecId;
                codecShown = codecId;
                codecName = c.getName();
                openAttempt = attempt;
                openFed = fed;
                software = Decoders.software(codecName);
                boolean resized = show.firstShown() && (w != width || h != height);
                width = w; height = h;
                if (resized) owner.resized(w, h); // (only posts: no lock taken under this one)
                startOutput(c);
                return true;
            } catch (Exception e) {
                if (c != null) c.release();
            }
        }
        return false;
    }

    /** Releases the decoder (none open: nothing). Under this lock. */
    synchronized void release() {
        MediaCodec c = codec;
        codec = null;
        show.released(); // buffers of the old decoder
        if (c == null) return;
        try { c.stop(); } catch (Exception ignored) { }
        try { c.release(); } catch (Exception ignored) { }
        Thread t = outThread;
        if (t != null && t != Thread.currentThread()) {
            try { t.join(200); } catch (InterruptedException ignored) { }
        }
    }

    // ---- the output thread ----------------------------------------------------------------------

    private void startOutput(final MediaCodec c) {
        outThread = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int seenFlush = flushGen;
            boolean lowest = !show.paced();
            while (running && codec == c) {
                try {
                    // lowest latency: a frame held for the next refresh goes to the screen when its time comes
                    int idx = c.dequeueOutputBuffer(info, lowest ? show.waitUs(System.nanoTime(), 20_000) : 20_000);
                    if (lowest) show.releaseDue(c, System.nanoTime());
                    if (idx < 0) continue;
                    turnedOut(info.presentationTimeUs);
                    long now = System.nanoTime();
                    long us = (now - queuedAt[(int) (info.presentationTimeUs & 63)]) / 1000;
                    if (us > 0 && us < 1_000_000) {
                        stats.decodeUsSum += us; stats.decodeCount++;
                        if (us > stats.decodeUsMax) stats.decodeUsMax = us;
                    }
                    if (show.skips(repeatAt[(int) (info.presentationTimeUs & 63)])) {
                        c.releaseOutputBuffer(idx, false); // a copy of the frame already queued
                        stats.repeatsSkipped++;
                        continue;
                    }
                    if (show.paced()) {
                        show.queue(c, idx, now);
                        continue;
                    }
                    if (show.holds(now)) { // each frame through the one-frame hold (FrameShow, FrameHold)
                        show.decided(c, idx, info.presentationTimeUs, now);
                        continue;
                    }
                    // lowest latency, the screen's cut-off not known: newest only, drop the older ones already decoded
                    int next;
                    while ((next = c.dequeueOutputBuffer(info, 0)) >= 0) {
                        turnedOut(info.presentationTimeUs);
                        c.releaseOutputBuffer(idx, false);
                        stats.framesDropped++;
                        idx = next;
                    }
                    show.now(c, idx, now);
                } catch (Exception e) {
                    if (flushing) { // a keyframe is flushing the decoder under us: every call fails until it is done
                        try { Thread.sleep(1); } catch (InterruptedException ie) { break; }
                        continue;
                    }
                    if (flushGen != seenFlush) { seenFlush = flushGen; continue; } // one call caught by a flush just done
                    if (running && codec == c) { // it failed: the feed thread starts it over at the next keyframe
                        brokeEarly();
                        owner.outputStopped();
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
        owner.decoded();
    }
}
