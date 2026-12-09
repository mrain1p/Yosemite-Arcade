package com.yosemite.arcade;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

/**
 * Your own picture of yourself, "You", from your camera (LocalMedia's): never sent anywhere. A phone or tablet's camera
 * goes through the turn (CameraTurn), which draws "You" into the tile's own texture (preview). A TV's USB webcam (the
 * plain camera) draws it beside the encoder's picture into a texture of its own (Texture), part of the capture for the
 * camera's whole life. The camera (CameraSend, its own thread) says what it runs; the screen asks for a tile's view
 * (picture, main thread).
 */
final class SelfView {

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** The plain camera may draw your own picture: a TV (LocalMedia.canPreview). */
    private final boolean plain;

    private volatile CameraTurn turn;  // the camera's turn now (null: none, or the plain camera)
    private SurfaceTexture previewSt;  // the turn's picture of yourself (null: none; guarded by this)
    private int previewW, previewH;
    // the plain camera's picture geometry, for fit (guarded by this)
    private int bufW, bufH, sensorDeg;
    private boolean external;
    private volatile boolean refused;  // the plain camera wouldn't draw your own picture as well (not asked again)
    // Your own picture from the plain camera: made with the camera (pending), shown once its capture runs (shown).
    private volatile Texture pending, shown;
    private Tile tile; // the tile showing it now (main thread)

    SelfView(Context app, boolean plain) {
        this.app = app;
        this.plain = plain;
    }

    /** A picture of yourself can be drawn now: by the turn, or by the plain camera's running capture. */
    boolean ready() { return turn != null || shown != null; }

    // ---- from the camera (its thread) ----

    /** The camera's turn started (t) or went (null): it draws the newest picture of yourself asked for. */
    synchronized void turn(CameraTurn t) {
        turn = t;
        if (t != null && previewSt != null) t.setPreview(previewSt, previewW, previewH, null);
    }

    /** The plain camera's picture: w x h px as the sensor (sensorDeg) gives it; external: a USB camera. */
    synchronized void geometry(int w, int h, int sensorDeg, boolean external) {
        bufW = w;
        bufH = h;
        this.sensorDeg = sensorDeg;
        this.external = external;
    }

    /** A plain camera's start: its texture for your own picture, made now (null on a phone, or where it can't be). */
    Texture make(int w, int h) {
        if (!plain || refused) return null;
        try {
            pending = new Texture(w, h);
        } catch (Exception e) {
            refused = true;
            DebugLog.add(app, DebugLog.EVENT, "Your camera: no picture of yourself on this device (" + e.getMessage() + ")");
        }
        return pending;
    }

    /** The texture made for this start (make), for its capture. */
    Texture pending() { return pending; }

    /** t's capture runs: the tile shown takes it ("You" shows it once the first picture came). */
    void running(Texture t) {
        shown = t;
        main.post(this::showTexture);
    }

    /** This camera can't draw your own picture as well: it goes on without it, and isn't asked again. */
    void refused(Texture t) {
        refused = true;
        DebugLog.add(app, DebugLog.EVENT, "Your camera: the picture of yourself isn't possible with this camera");
        pending = null;
        t.cameraDone();
    }

    /** The camera is closed: nothing draws into your own picture any more; it goes once no view shows it either. */
    void cameraDone() {
        Texture st = shown, ps = pending;
        shown = pending = null;
        if (st != null) st.cameraDone();
        if (ps != null && ps != st) ps.cameraDone();
    }

    // ---- from the screen ----

    /**
     * The turn's picture of yourself, mirrored, drawn into st (w x h px); null stops it. Kept for the camera coming on
     * again. done runs once nothing draws into the previous one any more (any thread). Only the turn draws this way:
     * the plain camera's picture of yourself is a texture of its own (Texture), never a tile's.
     */
    synchronized void preview(SurfaceTexture st, int w, int h, Runnable done) {
        previewSt = st;
        previewW = w;
        previewH = h;
        CameraTurn t = turn;
        if (t != null) t.setPreview(st, w, h, done);
        else if (done != null) done.run();
    }

    /**
     * Your own picture of yourself as a tile's view: drawn while current says it is the one shown, turned the right
     * way up and mirrored as a mirror is (fit, again when the device turns), let go only once nothing draws into it.
     * Main thread.
     */
    TextureView picture(Context c, final java.util.function.Predicate<View> current) {
        final TextureView v = new TextureView(c);
        final Tile t = new Tile(v, current);
        tile = t;
        final android.hardware.display.DisplayManager dm = (android.hardware.display.DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        final android.hardware.display.DisplayManager.DisplayListener turned = new android.hardware.display.DisplayManager.DisplayListener() {
            @Override public void onDisplayChanged(int id) { fit(v); }
            @Override public void onDisplayAdded(int id) { }
            @Override public void onDisplayRemoved(int id) { }
        };
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) { if (dm != null) dm.registerDisplayListener(turned, main); }
            @Override public void onViewDetachedFromWindow(View x) { if (dm != null) dm.unregisterDisplayListener(turned); }
        });
        v.setSurfaceTextureListener(t);
        return v;
    }

    /**
     * One "You" tile's picture. From the turn (a phone): the turn draws into the view's own texture. From the plain
     * camera (a TV): the view shows the camera's own texture instead (Texture), put in place of the one the view
     * made itself whenever it made one (shown again, the window back), and only let go of when the view's goes: the
     * camera's capture never changes for it. Main thread.
     */
    private final class Tile implements TextureView.SurfaceTextureListener {
        final TextureView v;
        final java.util.function.Predicate<View> current;
        Texture held; // the camera's texture this view shows (null: its own, blank)

        Tile(TextureView v, java.util.function.Predicate<View> current) {
            this.v = v;
            this.current = current;
        }

        /** The camera's texture in place of the view's own one (st), when there is one and this tile is the one shown. */
        void bind(SurfaceTexture st) {
            Texture t = shown;
            if (t == null || st == t.st || !current.test(v) || !t.take(this)) return;
            Texture was = held;
            held = t;
            try {
                v.setSurfaceTexture(t.st); // (lets go of st: the view's own, or the last camera's, done with)
            } catch (Exception e) {
                held = was;
                t.drop(this);
                DebugLog.add(app, DebugLog.EVENT, "Your camera: the picture of yourself didn't show (" + e.getMessage() + ")");
                return;
            }
            if (was != null) was.gone(this);
            fit(v);
        }

        @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
            if (plain) bind(st);
            else if (current.test(v)) preview(st, w, h, null);
            fit(v);
        }

        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
            if (!plain && current.test(v)) preview(st, w, h, null);
            fit(v);
        }

        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
            if (plain) {
                Texture t = held;
                if (t == null || st != t.st) return true; // the view's own: it lets go of it
                held = null;
                st.setOnFrameAvailableListener(null);
                t.drop(this); // the camera's: kept for the next view while the camera runs
                return false;
            }
            preview(null, 0, 0, st::release); // let go only once nothing draws into it any more
            return false;
        }

        @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }
    }

    /**
     * Your own picture from the plain camera (a TV): a texture this owns, not a view's, one of the capture's outputs for
     * the camera's whole life. "You" coming and going (the People setting, a dialog, the window hidden, the tile made
     * again) only puts it in a view or takes it out (TextureView.setSurfaceTexture); the capture is never made again
     * for it, so what the others see never stops for it. While no view shows it, its pictures are dropped, not waited
     * for: Android's camera service runs an output whose reader is a texture in async mode, where a new picture takes
     * the place of one not taken yet, so the encoder's pictures never wait on it.
     * Let go (main thread) once the camera no longer draws into it and no view shows it. Any thread.
     */
    final class Texture {
        final SurfaceTexture st;
        final Surface surface;
        private final SelfHold hold = new SelfHold();

        /** Throws when this device can't make a texture outside a view. Camera size w x h. */
        Texture(int w, int h) {
            // made apart from any view: on no graphics context yet, so it lets go of the name at once, and a view's
            // takes it up when it shows it (the same on Android 7, which has no constructor for a texture without one)
            st = new SurfaceTexture(0);
            st.detachFromGLContext();
            st.setDefaultBufferSize(w, h); // the camera's own size; the view's transform fits it (fit)
            surface = new Surface(st);
        }

        /** tile shows it from now on; false when another one does, or it is gone. */
        boolean take(Tile tile) { return hold.take(tile); }

        /** tile's view no longer shows it. */
        void drop(Tile tile) { if (hold.drop(tile)) release(); }

        /** tile's view let go of it itself (it shows a newer one). */
        void gone(Tile tile) { hold.gone(tile); }

        /** The camera is closed: nothing draws into it any more. */
        void cameraDone() {
            surface.release();
            if (hold.cameraDone()) release();
        }

        private void release() { main.post(st::release); } // after the view that let go of it is done with it
    }

    /** Main thread: the tile shown takes the camera's newly running picture of yourself. */
    private void showTexture() {
        Tile t = tile;
        if (t == null) return;
        SurfaceTexture st = t.v.getSurfaceTexture();
        if (st != null && t.v.isAttachedToWindow()) t.bind(st);
    }

    /** Main thread: the plain camera's picture in v the right way up, mirrored, cut to v's shape (the turn's: as drawn). */
    private void fit(TextureView v) {
        int vw = v.getWidth(), vh = v.getHeight();
        if (vw <= 0 || vh <= 0) return;
        float[] m;
        synchronized (this) {
            m = turn != null || bufW == 0 ? null : CameraFrame.selfView(vw, vh, bufW, bufH, sensorDeg, external, displayDeg());
        }
        android.graphics.Matrix x = new android.graphics.Matrix();
        if (m != null) x.setValues(m);
        v.setTransform(x);
    }

    private int displayDeg() {
        try {
            android.hardware.display.DisplayManager dm = (android.hardware.display.DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
            android.view.Display d = dm == null ? null : dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
            return d == null ? 0 : 90 * d.getRotation();
        } catch (Exception e) {
            return 0;
        }
    }
}
