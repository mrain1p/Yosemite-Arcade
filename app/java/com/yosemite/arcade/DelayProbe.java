package com.yosemite.arcade;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceView;

/**
 * Debug mode's press-to-picture probe: F12 in a running game (adb shell input keyevent KEYCODE_F12) presses a button
 * of player 1 N times and times each press to the first copy of the game's picture that differs, with no camera
 * (PressToPicture: the plan, the comparison, the figures). One per run, owned by StreamActivity; F12 again stops it.
 *
 * Each press: the picture settles, is learnt for a moment (PressToPicture.differs), the press goes out through StreamInput
 * (t0 just before it is queued; the socket says when it left), and copies follow back to back until one differs or
 * WAIT_MS passed. The change's time is the request time of the first copy that differs; the copy before it, which
 * didn't, is the earliest it can have been. A copy's round trip is the error bar. The next key is pressed only after
 * a press that changed the picture, so a menu cursor moves down and up in step even when a press was missed. The first
 * press is a warm-up, not counted: the remote's first press may make the seat's pad and go unseen.
 *
 * The copies are PixelCopy of the game's SurfaceView, whole (the part-of-the-surface call is Android 8's), as
 * FrameGrab takes them, into a small bitmap, on this probe's own thread. Never the video's vsync thread, no
 * Choreographer here (one can't be closed), and no lock of the decoder's or FrameShow's: the copy reads the buffer the
 * decoder last handed to the display. The overlays (stats, cards, the menu) are other views and never in the copy.
 *
 * Main thread: start, presses, stop. The probe's thread: the copies. A stop (the picture gone, the app paused, the game
 * over, a menu, a new picture size, a reconnect) lets go of the button held and still logs what was measured, marked
 * "stopped early".
 */
final class DelayProbe {
    private final StreamActivity a;
    private final PressToPicture.Plan plan;
    private final PressToPicture.Tally tally = new PressToPicture.Tally();
    private final PressToPicture.Seat seat = new PressToPicture.Seat();
    private final HandlerThread thread = new HandlerThread("arcade-probe");
    private final Handler copies, main;
    private final SurfaceView view;
    /** The copy's size and where in it to look (px). */
    private final int w, h;
    private final int[] rect;

    /** Each press, and a stop, starts a new one: answers of an older one are dropped. Written on the main thread. */
    private volatile int gen;

    // ---- main thread ----
    private volatile boolean done; // (the reading thread looks too: seatStats)
    /** Presses made: 0 the warm-up, then the scored ones. */
    private int pressed;
    /** The plan's key pressed next (moves on only after a press that changed the picture). */
    private int keyAt;
    /** The button held now, -1 none. */
    private int held = -1;
    private long t0, t0Up;
    /** When the press left the socket (uptime ms; the writer thread sets it), -1 not yet. */
    private volatile long sentUp = -1;

    // ---- the probe's thread ----
    private Bitmap bitmap;
    private int[] argb, luma;
    private int[] lo, hi;
    private int baseCopies, noFrames;
    private long watchFrom, lastAsk, learnFrom;
    private boolean watching;

    DelayProbe(StreamActivity a, PressToPicture.Plan plan, SurfaceView view, int videoW, int videoH, float[] game) {
        this.a = a;
        this.plan = plan;
        this.view = view;
        main = new Handler(android.os.Looper.getMainLooper()); // (its own: a stop takes back only what the probe posted)
        w = PressToPicture.COPY_W;
        h = Math.max(16, Math.min(512, Math.round(PressToPicture.COPY_W * videoH / (float) Math.max(1, videoW))));
        rect = PressToPicture.rect(w, h, game, plan.region);
        thread.start();
        copies = new Handler(thread.getLooper());
    }

    /** Main thread. */
    void start() {
        DebugLog.add(a, DebugLog.EVENT, "Native stream: press to picture starts: " + plan.n + " presses after one unscored ("
                + plan.words() + "; copies " + w + "x" + h + ", looking at " + (rect[2] - rect[0]) + "x" + (rect[3] - rect[1]) + " px)"
                + (plan.unread == null ? "" : "; not understood, left at the default: " + plan.unread));
        a.probeSeatStats(true);
        settle(PressToPicture.FIRST_SETTLE_MS);
    }

    /** The reading thread: a stream_stats message from the seat. */
    void seatStats(String message) { if (!done) seat.add(message); }

    /** Main thread: wait, then take the baseline. */
    private void settle(long ms) {
        final int g = ++gen;
        main.postDelayed(() -> {
            if (g != gen || done) return;
            if (!a.probeMayGoOn()) { stop("the game isn't in front without a menu any more"); return; }
            copies.post(() -> baseline(g));
            main.postDelayed(() -> { if (g == gen && !done) stop("the copies stopped answering"); }, 3000);
        }, ms);
    }

    /** Main thread, once the baseline is in: the press. */
    private void press(int baselineOf) {
        if (baselineOf != gen || done) return;
        if (!a.probeMayGoOn()) { stop("the game isn't in front without a menu any more"); return; }
        final int g = ++gen; // (the baseline's watch on the copies is over)
        final int button = plan.buttons[keyAt % plan.buttons.length];
        sentUp = -1;
        a.video.probeArm();
        t0Up = SystemClock.uptimeMillis();
        t0 = System.nanoTime();
        if (!a.probePress(button, true, at -> sentUp = at)) { stop("no seat to press on here"); return; }
        held = button;
        main.postDelayed(() -> release(button), PressToPicture.HOLD_MS);
        main.postDelayed(() -> { if (g == gen && !done) stop("the copies stopped answering"); }, PressToPicture.WAIT_MS + 2000);
        final long from = t0;
        copies.post(() -> watch(g, from));
    }

    private void release(int button) {
        if (held != button) return;
        held = -1;
        a.probePress(button, false, null);
    }

    /** Main thread: the answer for press g. changedAt / before: the copies' request times (nanoTime), 0 for a timeout. */
    private void answered(int g, long changedAt, long before, long firstNew) {
        if (g != gen || done) return;
        String key = plan.keys[keyAt % plan.keys.length];
        long up = sentUp;
        int socket = up < 0 ? -1 : (int) Math.max(0, up - t0Up);
        boolean warmUp = pressed == 0;
        pressed++;
        if (changedAt == 0) {
            if (!warmUp) tally.timedOut(key, socket);
        } else {
            if (ms(changedAt - t0) < PressToPicture.MIN_ANSWER_MS) { if (!warmUp) tally.tooSoon(); }
            else if (!warmUp) tally.timed(key, ms(changedAt - t0), ms(Math.max(0, before - t0)), socket, firstNew > t0 ? ms(firstNew - t0) : -1);
            keyAt++; // (only a press that was seen moves on: the cursor goes down and up in step)
        }
        if (pressed > plan.n) { finish(null); return; }
        settle(PressToPicture.SETTLE_MS);
    }

    private static int ms(long ns) { return (int) ((ns + 500_000) / 1_000_000); }

    /** Main thread: stop now (F12 again, or something the probe can't go on through); what was measured is logged. */
    void stop(String why) { finish(why); }

    private void finish(String stoppedWhy) {
        if (done) return;
        done = true;
        gen++;
        main.removeCallbacksAndMessages(null); // (this probe's own Handler: only what the probe posted)
        if (held >= 0) { a.probePress(held, false, null); held = -1; }
        a.video.probeDisarm();
        a.probeSeatStats(false);
        int scored = tally.presses();
        DebugLog.add(a, DebugLog.EVENT, "Native stream: press to picture" + (stoppedWhy == null ? "" : " (stopped early: " + stoppedWhy + ")")
                + " over " + scored + " presses (" + plan.words() + "): " + tally.figures(plan.keys) + "; " + seat.words() + "; " + a.probeContext());
        // (in lines of 40 presses: the event log cuts a line at 2000 characters)
        for (int from = 0; from < scored; from += 40) DebugLog.add(a, DebugLog.EVENT, "Native stream: press to picture, each press (ms, "
                + "[the copy before], s: to the socket, f: first new frame): " + tally.each(from, Math.min(scored, from + 40)));
        thread.quitSafely(); // (a copy still under way answers to nobody: its bitmap is left to the collector)
        a.probeDone(this);
    }

    // ---- the probe's thread: the copies ----------------------------------------------------------------------------

    private void baseline(int g) {
        baseCopies = 0;
        learnFrom = System.nanoTime();
        watching = false;
        copy(g);
    }

    private void watch(int g, long from) {
        watchFrom = from;
        lastAsk = from; // (the first copy's "before" is the press itself)
        watching = true;
        copy(g);
    }

    private void copy(final int g) {
        if (g != gen) return;
        try {
            Surface s = view.getHolder().getSurface();
            if (s == null || !s.isValid()) { toMain(g, () -> stop("the picture went away")); return; }
            if (bitmap == null) { bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); argb = new int[w * h]; }
            final long at = System.nanoTime();
            final Bitmap b = bitmap;
            PixelCopy.request(view, b, result -> copied(g, result, b, at), copies);
        } catch (IllegalArgumentException e) {
            toMain(g, () -> stop("the picture went away"));
        } catch (Throwable e) {
            toMain(g, () -> stop("a copy threw " + e.getClass().getSimpleName()));
        }
    }

    private void copied(int g, int result, Bitmap b, long at) {
        if (g != gen) return;
        long now = System.nanoTime();
        tally.copy(ms(now - at));
        if (result != PixelCopy.SUCCESS) {
            // a moment with no frame on the surface (a decoder being opened again) is let pass a few times
            if (result == PixelCopy.ERROR_SOURCE_NO_DATA && ++noFrames < 5) { copies.postDelayed(() -> copy(g), 4); return; }
            final int r = result;
            toMain(g, () -> stop("the picture can't be copied here (PixelCopy " + r + ")"));
            return;
        }
        noFrames = 0;
        b.getPixels(argb, 0, w, 0, 0, w, h);
        luma = PressToPicture.luma(argb, w, rect, luma);
        if (!watching) {
            if (lo == null || lo.length != luma.length) { lo = new int[luma.length]; hi = new int[luma.length]; }
            PressToPicture.learn(luma, lo, hi, baseCopies == 0);
            if (++baseCopies < PressToPicture.LEARN_COPIES || now - learnFrom < PressToPicture.LEARN_MS * 1_000_000L) { copy(g); return; }
            toMain(g, () -> press(g));
            return;
        }
        if (PressToPicture.differs(luma, lo, hi)) {
            final long before = lastAsk, firstNew = a.video.probeNewAt;
            watching = false;
            toMain(g, () -> answered(g, at, before, firstNew));
            return;
        }
        lastAsk = at;
        if (now - watchFrom > PressToPicture.WAIT_MS * 1_000_000L) {
            watching = false;
            toMain(g, () -> answered(g, 0, 0, 0));
            return;
        }
        copy(g);
    }

    private void toMain(int g, Runnable r) { main.post(() -> { if (g == gen && !done) r.run(); }); }
}
