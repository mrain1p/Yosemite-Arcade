package com.yosemite.arcade;

import android.media.MediaCodec;
import android.os.Handler;
import android.view.Choreographer;

import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Hands the decoder's frames to the screen, two ways (Moonlight's names):
 *  - smooth ("balanced", default): decoded frames wait in a queue of at most two; on every screen refresh
 *    (Choreographer, on the picture's refresh thread) exactly one is handed to the screen. Wi-Fi delivers frames in
 *    small clumps; handing them over as they come made two land in one refresh (one lost) and the next refresh repeat
 *    (measured: 45-53 of 60 frames really shown). Costs about one refresh of delay; QueueWait counts it for the end
 *    line and says why the second frame is not let go early.
 *  - lowest latency: the newest decoded frame goes to the screen at once (the decoder's output thread drops the
 *    older ones, {@link VideoDecoder}).
 * In Auto frame rate a 30 fps game whose copies are tiny has them left out, and each game frame stays on screen
 * exactly 2 refreshes (even pacing, no 1-3 judder).
 */
final class FrameShow {

    /** Decoded frames waiting for a refresh, at most. */
    static final int READY = 2;

    private final boolean paced;
    private final VideoStats stats;
    /** Auto frame rate is evening out a 30 fps game (its copies are tiny): copies left out, each frame 2 refreshes. */
    private final BooleanSupplier evenOut;
    private final Runnable onFirst;
    private volatile boolean running = true;
    /** The decoder whose frames wait (null: none open). */
    private volatile MediaCodec codec;
    private final ArrayDeque<Integer> ready = new ArrayDeque<>(); // decoded, waiting for a refresh (paced)
    private final ArrayDeque<Long> readyAt = new ArrayDeque<>();  // when each got in line (System.nanoTime), in step with ready
    /** What that queue costs, for the end line. Smooth pacing only. */
    private final QueueWait queueWait = new QueueWait();
    private int vsyncsSinceRelease = 9;
    private final AtomicBoolean firstShown = new AtomicBoolean();

    /** vsync: the picture's refresh thread; onFirst: the first frame went to the screen (any thread, no lock). */
    FrameShow(Handler vsync, boolean paced, VideoStats stats, BooleanSupplier evenOut, Runnable onFirst) {
        this.paced = paced;
        this.stats = stats;
        this.evenOut = evenOut;
        this.onFirst = onFirst;
        if (paced) vsync.post(() -> Choreographer.getInstance().postFrameCallback(onRefresh));
    }

    boolean paced() { return paced; }

    /** A decoder opened: its frames are the ones shown. */
    void use(MediaCodec c) { codec = c; }

    /** The decoder was released: nothing of it is shown. */
    void released() {
        codec = null;
        clear();
    }

    /** What waits is gone (a flush; the buffers of a decoder released). */
    void clear() {
        synchronized (ready) { ready.clear(); readyAt.clear(); }
    }

    /** No more refreshes are taken. */
    void stop() { running = false; }

    /** A decoded copy of the frame before it (tiny) is left out instead of shown. */
    boolean skips(boolean repeat) { return paced && evenOut.getAsBoolean() && repeat; }

    /**
     * Smooth pacing, the output thread: a decoded frame gets in line for a refresh; the oldest beyond {@link #READY}
     * is dropped.
     */
    void queue(MediaCodec c, int idx, long now) {
        synchronized (ready) {
            ready.addLast(idx);
            readyAt.addLast(now);
            while (ready.size() > READY) { readyAt.pollFirst(); c.releaseOutputBuffer(ready.pollFirst(), false); stats.framesDropped++; }
        }
    }

    /** Lowest latency, the output thread: the newest decoded frame goes to the screen at once. */
    void now(MediaCodec c, int idx, long now) {
        c.releaseOutputBuffer(idx, now);
        stats.framesReleased++;
        firstOut();
    }

    /** Smooth pacing: one decoded frame per screen refresh. */
    private final Choreographer.FrameCallback onRefresh = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            MediaCodec c = codec;
            vsyncsSinceRelease++;
            Integer idx = null;
            boolean hold = evenOut.getAsBoolean() && vsyncsSinceRelease < 2; // each game frame stays 2 refreshes
            if (!hold) synchronized (ready) {
                int depth = ready.size();
                queueWait.refresh(depth, depth == 0 ? 0 : waitedMs(readyAt.peekFirst(), frameTimeNanos), frameTimeNanos / 1_000_000);
                idx = ready.pollFirst();
                readyAt.pollFirst();
            }
            if (idx != null && c != null) {
                try { c.releaseOutputBuffer(idx, frameTimeNanos); stats.framesReleased++; vsyncsSinceRelease = 0; firstOut(); } catch (Exception ignored) { }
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

    /** A frame has been on the screen. */
    boolean firstShown() { return firstShown.get(); }

    /**
     * A frame was handed to the screen or reported rendered (also when a TV never reports rendered frames): the first
     * one is told. No lock on the picture: it is called from the decoder's frame-rendered callback, which on Android 7
     * holds the decoder's own lock, while a stop holds the decoder's lock and waits for that one in MediaCodec.stop():
     * a deadlock (Fire TV froze on quit).
     */
    void firstOut() {
        if (firstShown.compareAndSet(false, true)) onFirst.run();
    }
}
