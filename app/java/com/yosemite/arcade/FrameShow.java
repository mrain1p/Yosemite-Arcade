package com.yosemite.arcade;

import android.media.MediaCodec;
import android.os.Build;
import android.os.Handler;
import android.view.Choreographer;

import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Hands the decoder's frames to the screen, two ways (Moonlight's names):
 *  - smooth ("balanced", the player's choice): decoded frames wait in a queue of at most two; on every screen refresh
 *    (Choreographer, on the picture's refresh thread) exactly one is handed to the screen. Wi-Fi delivers frames in
 *    small clumps; handing them over as they come made two land in one refresh (one lost) and the next refresh repeat
 *    (measured: 45-53 of 60 frames really shown). Costs about one refresh of delay; QueueWait counts it for the end
 *    line and says why the second frame is not let go early.
 *  - lowest latency (the default): each decoded frame goes to the screen at once, except the second of two that came for the same
 *    refresh, which waits until just after the first is taken and is shown one refresh later instead of being lost
 *    ({@link FrameHold}: the rule, and when it lets a held frame go). The refresh thread tells it each refresh and the
 *    screen's cut-off. A device that says no cut-off (none from Android 13's frame timeline, no presentation deadline)
 *    holds nothing: the decoder's output thread then drops the older decoded frames, as before
 *    ({@link VideoDecoder}).
 * In Auto frame rate under smooth, a 30 fps game whose copies are tiny has them left out, and each game frame stays
 * on screen exactly 2 refreshes (even pacing, no 1-3 judder).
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

    // ---- lowest latency's one-frame hold: all under the hold's lock ----
    private final FrameHold hold = new FrameHold();
    /** Before Android 13: the display's app vsync offset and presentation deadline (ns; 0 unknown). */
    private final long appVsyncOffset, presentationDeadline;
    private MediaCodec heldCodec;            // the decoder the held frame is of (null: none held)
    private int heldIdx;
    private long heldPts;
    /** By pts slot: a frame that was held a refresh, until the screen reports it shown. */
    private final boolean[] wasHeld = new boolean[64];

    /**
     * vsync: the picture's refresh thread; onFirst: the first frame went to the screen (any thread, no lock);
     * appVsyncOffset, presentationDeadline: the display's (Display), for the screen's cut-off before Android 13.
     */
    FrameShow(Handler vsync, boolean paced, VideoStats stats, BooleanSupplier evenOut, Runnable onFirst,
              long appVsyncOffset, long presentationDeadline) {
        this.paced = paced;
        this.stats = stats;
        this.evenOut = evenOut;
        this.onFirst = onFirst;
        this.appVsyncOffset = appVsyncOffset;
        this.presentationDeadline = presentationDeadline;
        if (paced) vsync.post(() -> Choreographer.getInstance().postFrameCallback(onRefresh));
        else if (Build.VERSION.SDK_INT >= 33) vsync.post(() -> Timeline.start(this));
        else vsync.post(() -> Choreographer.getInstance().postFrameCallback(onGrid));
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
        synchronized (hold) { heldCodec = null; hold.forget(); }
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
            while (ready.size() > READY) {
                readyAt.pollFirst();
                int old = ready.pollFirst();
                try { c.releaseOutputBuffer(old, false); } catch (Exception ignored) { } // (a flush took it already)
                stats.framesDropped++;
            }
        }
    }

    /** Lowest latency, the output thread: the newest decoded frame goes to the screen at once. */
    void now(MediaCodec c, int idx, long now) {
        c.releaseOutputBuffer(idx, now);
        stats.framesReleased++;
        firstOut();
    }

    /**
     * Lowest latency, the output thread: the screen's cut-off is known, so each decoded frame goes through the hold
     * ({@link #decided}); false: it isn't, the caller keeps only the newest of what is decoded ({@link #now}).
     */
    boolean holds(long now) {
        synchronized (hold) { return hold.ready(now); }
    }

    /** Lowest latency with the hold, the output thread: a decoded frame (pts: its counter) at {@code now}. */
    void decided(MediaCodec c, int idx, long pts, long now) {
        synchronized (hold) {
            if (heldCodec != null && heldCodec != c) { heldCodec = null; hold.forget(); } // of a decoder gone
            switch (hold.decide(now)) {
                case FrameHold.HOLD:
                    heldCodec = c; heldIdx = idx; heldPts = pts;
                    return;
                case FrameHold.HOLD_HELD_GOES:
                    letHeldGo();
                    heldCodec = c; heldIdx = idx; heldPts = pts;
                    return;
                case FrameHold.SHOW_HELD_GOES:
                    letHeldGo();
                    break;
                case FrameHold.SHOW_CATCH_UP:
                    stats.framesDropped++; // the held frame handed over before this one: the screen lets it go
                    break;
                default:
                    break;
            }
        }
        now(c, idx, now);
    }

    /** The held frame is let go without being shown. Under the hold's lock. */
    private void letHeldGo() {
        MediaCodec h = heldCodec;
        heldCodec = null;
        if (h == null) return;
        try { h.releaseOutputBuffer(heldIdx, false); } catch (Exception ignored) { } // (a flush took it already)
        stats.framesDropped++;
    }

    /** Lowest latency, the output thread: how long it may wait for the next decoded frame (µs), a frame being held. */
    long waitUs(long now, long otherwise) {
        synchronized (hold) {
            if (heldCodec == null) return otherwise;
            return Math.max(0, Math.min(otherwise, (hold.holdUntil() - now) / 1000));
        }
    }

    /** Lowest latency, the output thread: the held frame goes to the screen once its time has come. */
    void releaseDue(MediaCodec c, long now) {
        synchronized (hold) {
            if (heldCodec == null || now < hold.holdUntil()) return;
            if (heldCodec != c) { heldCodec = null; hold.forget(); return; }
            heldCodec = null;
            hold.handedHeld(now);
            wasHeld[(int) (heldPts & 63)] = true;
            stats.framesHeld++;
            try { c.releaseOutputBuffer(heldIdx, now); stats.framesReleased++; }
            catch (Exception e) { stats.framesDropped++; } // (a flush took it between the hold and now: one frame, never the picture)
        }
    }

    /**
     * The screen reported the frame of {@code pts} shown (the refresh thread). No lock, as {@link #firstOut}: the
     * callback may hold the decoder's own lock (a count only; a race costs one).
     */
    void rendered(long pts) {
        int i = (int) (pts & 63);
        if (wasHeld[i]) { wasHeld[i] = false; stats.heldShown++; }
    }

    /** Lowest latency before Android 13: each refresh, the cut-off from the display's own numbers. */
    private final Choreographer.FrameCallback onGrid = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            long cutoff = FrameHold.leadBefore(frameTimeNanos, appVsyncOffset, presentationDeadline);
            synchronized (hold) { hold.refresh(frameTimeNanos, cutoff); }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    /** Lowest latency from Android 13: each refresh, the screen's own deadline for its next picture. */
    private static final class Timeline implements Choreographer.VsyncCallback {
        private final FrameShow show;

        private Timeline(FrameShow show) { this.show = show; }

        static void start(FrameShow show) {
            if (Build.VERSION.SDK_INT >= 33) Choreographer.getInstance().postVsyncCallback(new Timeline(show));
        }

        @Override public void onVsync(Choreographer.FrameData d) {
            if (!show.running || Build.VERSION.SDK_INT < 33) return;
            long deadline = d.getPreferredFrameTimeline().getDeadlineNanos();
            synchronized (show.hold) { show.hold.refresh(d.getFrameTimeNanos(), deadline); }
            Choreographer.getInstance().postVsyncCallback(this);
        }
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

    /** Smooth pacing's queue in words, or lowest delay's hold, for the stream's end line. */
    String queueSummary() {
        if (paced) return queueWait.summary();
        synchronized (hold) {
            return "lowest delay: " + hold.summary() + (hold.held > 0 ? ", " + stats.heldShown + " of the held reported shown" : "");
        }
    }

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
