package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceView;

/**
 * The game's picture as the stream player last showed it, kept as a small JPEG for the in-game save the game files as
 * it ends (SavePictureUpload). A copy of what the decoder put on the game's SurfaceView (PixelCopy, Android 7+), the
 * game's own part of the stream's picture (the bars beside a 4:3 game left out), WIDTH px wide.
 *
 * Taken when the game menu opens (what the player saw before choosing Save and quit or Quit without saving) and now
 * and then while the game shows (an end without the menu). Never on the main thread: the copy, the cut and the JPEG
 * happen on this class's own thread, and the video itself is never touched (the copy reads the frame the display
 * already has). A device whose decoder output can't be read says why once and is not asked again in this game; the
 * picture kept before that is dropped with it (Kept), so a save never gets a picture from long before the game ended.
 */
final class FrameGrab {

    /** The picture's width (RomM's own state pictures are about this size). */
    static final int WIDTH = 640;
    /** How often the picture is taken again while the game shows, besides when the menu opens. */
    static final long EVERY_MS = 30_000;

    private final Context app;
    private final HandlerThread thread = new HandlerThread("arcade-frame");
    private final Handler handler;
    private final Kept kept = new Kept();
    private volatile boolean busy;
    private Bitmap whole;

    FrameGrab(Context c) {
        app = c.getApplicationContext();
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    /** The last picture kept (JPEG), or null (none yet, or the copies stopped since: unreadable() says why). */
    byte[] latest() { return kept.latest(); }

    /** The decoder's output can't be read on this device: why (once known), else null. */
    String unreadable() { return kept.unreadable(); }

    /**
     * Main thread: take the picture now. videoW / videoH: the stream's picture size; part: the game's own part of it
     * {x0, y0, x1, y1} (0..1). Nothing while a copy is under way or the picture can't be read here.
     */
    void take(final SurfaceView view, int videoW, int videoH, float[] part) {
        if (kept.isOff() || busy || view == null || videoW <= 0 || videoH <= 0 || part == null) return;
        float pw = part[2] - part[0], ph = part[3] - part[1];
        if (pw <= 0.05f || ph <= 0.05f || pw > 1.001f || ph > 1.001f) return;
        // the whole stream picture at a size that makes the game's own part WIDTH px wide, then that part cut out
        // (PixelCopy takes a part of the picture only from Android 8: one way for all)
        final int outW = WIDTH, outH = Math.max(16, Math.round(WIDTH * (ph * videoH) / (pw * videoW)));
        final int fullW = Math.min(4096, Math.round(outW / pw)), fullH = Math.min(4096, Math.round(outH / ph));
        final int x = Math.max(0, Math.min(fullW - outW, Math.round(part[0] * fullW)));
        final int y = Math.max(0, Math.min(fullH - outH, Math.round(part[1] * fullH)));
        if (outW > fullW || outH > fullH) return;
        busy = true;
        handler.post(() -> copy(view, fullW, fullH, x, y, outW, outH));
    }

    /** This picture's thread: the copy, then the cut and the JPEG in its answer. */
    private void copy(SurfaceView view, int fullW, int fullH, int x, int y, int outW, int outH) {
        try {
            Surface s = view.getHolder().getSurface();
            if (s == null || !s.isValid()) { busy = false; return; } // (the game screen is away: nothing to read, not a fault)
            if (whole == null || whole.getWidth() != fullW || whole.getHeight() != fullH) {
                if (whole != null) whole.recycle();
                whole = Bitmap.createBitmap(fullW, fullH, Bitmap.Config.ARGB_8888);
            }
            final Bitmap b = whole;
            PixelCopy.request(view, b, result -> done(result, b, x, y, outW, outH), handler);
        } catch (IllegalArgumentException e) {
            busy = false; // the surface went away between the check and the copy
        } catch (Throwable e) {
            busy = false;
            said(kept.threw("it threw " + e.getClass().getSimpleName()));
        }
    }

    private void done(int result, Bitmap b, int x, int y, int outW, int outH) {
        try {
            if (result != PixelCopy.SUCCESS) {
                said(result == PixelCopy.ERROR_SOURCE_NO_DATA ? kept.noFrame(error(result)) : kept.failed(error(result)));
                return;
            }
            kept.copied();
            Bitmap cut = Bitmap.createBitmap(b, x, y, outW, outH);
            try {
                if (blank(cut)) return; // a black screen (a load, a fade) never replaces the picture kept
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(64 * 1024);
                if (cut.compress(Bitmap.CompressFormat.JPEG, 85, out)) kept.picture(out.toByteArray());
            } finally {
                if (cut != b) cut.recycle();
            }
        } catch (Throwable e) {
            said(kept.threw("it threw " + e.getClass().getSimpleName()));
        } finally {
            busy = false;
        }
    }

    /** The copies just stopped (Kept said so): said once in the event log. */
    private void said(boolean stoppedNow) {
        if (!stoppedNow) return;
        DebugLog.add(app, DebugLog.EVENT, "Save picture: the game's picture can't be read on " + android.os.Build.MODEL
                + " (" + kept.unreadable() + "); in-game saves get no picture from this game");
    }

    /**
     * The picture kept and when the copies stop (plain Java, unit-tested; any thread). They stop after FAILS failed
     * copies in a row, NO_FRAME in a row with no frame on the surface (a moment between frames, a decoder being made
     * again), or one that threw. Stopping drops the picture kept: it may be from long before the game's end, and an
     * old picture on a new save is worse than none.
     */
    static final class Kept {
        static final int FAILS = 2, NO_FRAME = 3;
        private byte[] jpeg;
        private boolean off;
        private String offWhy;
        private int failsInARow, noFrameInARow;

        synchronized byte[] latest() { return jpeg; }
        synchronized boolean isOff() { return off; }
        synchronized String unreadable() { return off ? offWhy : null; }

        /** A copy came back (the picture itself may still be blank and not kept). */
        synchronized void copied() { failsInARow = 0; noFrameInARow = 0; }

        synchronized void picture(byte[] j) { if (!off && j != null) jpeg = j; }

        /** No frame on the surface just now. True: the copies stopped now. */
        synchronized boolean noFrame(String why) { return ++noFrameInARow >= NO_FRAME && stop(why); }

        /** A copy failed. True: the copies stopped now. */
        synchronized boolean failed(String why) { return ++failsInARow >= FAILS && stop(why); }

        /** A copy threw (out of memory, a device's own fault). True: the copies stopped now. */
        synchronized boolean threw(String why) { return stop(why); }

        private boolean stop(String why) {
            if (off) return false;
            off = true;
            offWhy = why;
            jpeg = null;
            return true;
        }
    }

    private static String error(int code) {
        switch (code) {
            case PixelCopy.ERROR_SOURCE_NO_DATA: return "no frame to copy";
            case PixelCopy.ERROR_SOURCE_INVALID: return "the picture's surface can't be copied";
            case PixelCopy.ERROR_DESTINATION_INVALID: return "the copy's bitmap was refused";
            case PixelCopy.ERROR_TIMEOUT: return "the copy timed out";
            default: return "copy error " + code;
        }
    }

    /** Next to nothing to see: every one of a grid of points nearly black. */
    private static boolean blank(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        for (int i = 1; i < 12; i++) for (int j = 1; j < 9; j++) {
            int p = b.getPixel(w * i / 12, h * j / 9);
            if (((p >> 16) & 0xFF) + ((p >> 8) & 0xFF) + (p & 0xFF) > 60) return false;
        }
        return true;
    }

    /** The game screen is gone: the thread ends once what it was doing is done. The picture kept stays readable. */
    void close() {
        handler.post(() -> { if (whole != null) { whole.recycle(); whole = null; } });
        thread.quitSafely();
    }
}
