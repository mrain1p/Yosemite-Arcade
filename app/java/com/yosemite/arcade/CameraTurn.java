package com.yosemite.arcade;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.view.Display;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * A phone's camera turned the right way up for friends, on the graphics chip, between the camera and the encoder.
 * The camera draws into a texture here (input()); each picture is drawn again into the encoder's input, turned for
 * the way the phone is held now and cut to the middle 4:3 (CameraFrame works out where), always 320 x 240 sideways
 * as friends' tiles expect. Nothing changes for the receivers.
 *
 * The same picture, mirrored as a mirror is, can also be drawn into your own picture of yourself on screen
 * (setPreview): it never leaves the device.
 *
 * Everything runs on the camera's own thread (the one given). A step the graphics chip refuses throws from start():
 * LocalMedia then sends the camera's picture as it comes, as before. A TV (a USB webcam) never uses this.
 */
final class CameraTurn implements SurfaceTexture.OnFrameAvailableListener, DisplayManager.DisplayListener {

    /** The picture sent: sideways 4:3, the size friends' tiles decode. */
    static final int W = 320, H = 240;

    /**
     * On for everyone (owner's call, 2026-12-07): without the turn a phone held upright sends itself sideways. Set
     * false only if a phone turns out to send itself the wrong way up; Debug mode then still uses the turn.
     */
    static final boolean CHECKED = true;

    /** A phone or tablet whose camera goes through the turn. */
    static boolean use(Context c) { return Device.touch(c) && (CHECKED || new Store(c).debug()); }

    private static final int EGL_RECORDABLE_ANDROID = 0x3142; // (EGLExt has it only from Android 8.0)

    private static final String VS = "attribute vec4 aPos; attribute vec2 aTex; varying vec2 vTex;\n"
            + "void main() { gl_Position = aPos; vTex = aTex; }\n";
    private static final String FS = "#extension GL_OES_EGL_image_external : require\n"
            + "precision mediump float; varying vec2 vTex; uniform samplerExternalOES uTex;\n"
            + "void main() { gl_FragColor = texture2D(uTex, vTex); }\n";

    interface Failed { void failed(Exception e); }

    private final Handler h;
    private final int bw, bh, sensor;
    private final boolean front;
    private final Failed onFail;
    private final DisplayManager dm;
    private final Runnable beforeFrame;
    private final Context app;
    private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
    private EGLContext ctx = EGL14.EGL_NO_CONTEXT;
    private EGLConfig cfg;
    private EGLSurface out = EGL14.EGL_NO_SURFACE, self = EGL14.EGL_NO_SURFACE;
    private int selfW, selfH;
    private int prog, tex, aPos, aTex;
    private SurfaceTexture st;
    private Surface in;
    private volatile int displayDeg;
    /** When the display's way up was last read (camera thread). */
    private long degReadAt;
    /** How often a running camera reads the display's way up again: a display event can come while Android still
     *  reports the hold before, and nothing else says so later, which left the picture one turn behind. */
    private static final long DEG_EVERY_MS = 300;
    private volatile boolean released;
    private boolean failed, noted;
    private final float[] m = new float[16];
    private final FloatBuffer pos = floats(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}), uv = floats(new float[8]);

    /**
     * Makes the turn on the camera thread h (waits for it, a few ms): drawing into encoderInput, for a camera buffer
     * of bw x bh. beforeFrame runs before each picture is drawn (the encoder's finished pictures taken out first, so
     * drawing never waits on a full encoder). Throws when the graphics chip can't. Called on h's thread itself (as
     * LocalMedia does), it is made there and then.
     */
    static CameraTurn start(Handler h, Context c, Surface encoderInput, int bw, int bh, int sensorDeg, boolean front,
                            Runnable beforeFrame, Failed onFail) throws Exception {
        if (h.getLooper() == android.os.Looper.myLooper()) return new CameraTurn(h, c, encoderInput, bw, bh, sensorDeg, front, beforeFrame, onFail);
        final FutureTask<CameraTurn> f = new FutureTask<>(() -> new CameraTurn(h, c, encoderInput, bw, bh, sensorDeg, front, beforeFrame, onFail));
        h.post(f);
        try {
            return f.get(3, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            Throwable t = e.getCause();
            throw t instanceof Exception ? (Exception) t : new IllegalStateException(String.valueOf(t));
        } catch (java.util.concurrent.TimeoutException e) {
            // made late after all: let it go then, on its thread
            h.post(() -> { try { if (f.isDone() && !f.isCancelled()) f.get().release(); } catch (Exception ignored) { } });
            f.cancel(false);
            throw e;
        }
    }

    private CameraTurn(Handler h, Context c, Surface encoderInput, int bw, int bh, int sensorDeg, boolean front,
                       Runnable beforeFrame, Failed onFail) throws Exception {
        this.h = h;
        this.bw = bw;
        this.bh = bh;
        this.sensor = sensorDeg;
        this.front = front;
        this.onFail = onFail;
        this.beforeFrame = beforeFrame;
        app = c.getApplicationContext();
        dm = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
        try {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (dpy == null || dpy == EGL14.EGL_NO_DISPLAY) throw egl("eglGetDisplay");
            int[] ver = new int[2];
            if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) throw egl("eglInitialize");
            int[] attrs = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE};
            EGLConfig[] cs = new EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(dpy, attrs, 0, cs, 0, 1, n, 0) || n[0] < 1 || cs[0] == null) throw egl("eglChooseConfig");
            cfg = cs[0];
            ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) throw egl("eglCreateContext");
            out = EGL14.eglCreateWindowSurface(dpy, cfg, encoderInput, new int[]{EGL14.EGL_NONE}, 0);
            if (out == null || out == EGL14.EGL_NO_SURFACE) throw egl("eglCreateWindowSurface");
            if (!EGL14.eglMakeCurrent(dpy, out, out, ctx)) throw egl("eglMakeCurrent");
            prog = program();
            aPos = GLES20.glGetAttribLocation(prog, "aPos");
            aTex = GLES20.glGetAttribLocation(prog, "aTex");
            if (aPos < 0 || aTex < 0) throw new IllegalStateException("shader inputs missing");
            int[] t = new int[1];
            GLES20.glGenTextures(1, t, 0);
            tex = t[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            gl("texture");
            st = new SurfaceTexture(tex);
            st.setDefaultBufferSize(bw, bh);
            st.setOnFrameAvailableListener(this, h);
            in = new Surface(st);
            displayDeg = rotation();
            if (dm != null) dm.registerDisplayListener(this, h);
        } catch (Exception e) {
            teardown();
            throw e;
        }
    }

    /** What the camera draws into. */
    Surface input() { return in; }

    /**
     * Your own picture of yourself: also drawn into target (w x h px), mirrored; null stops it. Any thread. done runs
     * once the turn no longer draws into the old target (on the camera thread, or at once when the turn is gone).
     */
    void setPreview(final SurfaceTexture target, final int w, final int hh, final Runnable done) {
        boolean posted = !released && h.post(() -> {
            dropSelf();
            if (target != null && !released && !failed) {
                try {
                    EGLSurface e = EGL14.eglCreateWindowSurface(dpy, cfg, target, new int[]{EGL14.EGL_NONE}, 0);
                    if (e == null || e == EGL14.EGL_NO_SURFACE) throw egl("eglCreateWindowSurface (you)");
                    self = e;
                    selfW = w;
                    selfH = hh;
                } catch (Exception ex) {
                    note("Your camera: the picture of yourself didn't start (" + ex.getMessage() + ")");
                }
            }
            if (done != null) done.run();
        });
        if (!posted && done != null) done.run();
    }

    private void dropSelf() {
        if (self != EGL14.EGL_NO_SURFACE) {
            if (out != EGL14.EGL_NO_SURFACE) EGL14.eglMakeCurrent(dpy, out, out, ctx);
            EGL14.eglDestroySurface(dpy, self);
        }
        self = EGL14.EGL_NO_SURFACE;
    }

    @Override public void onFrameAvailable(SurfaceTexture s) {
        if (released || failed) return;
        if (beforeFrame != null) beforeFrame.run();
        long now = android.os.SystemClock.uptimeMillis();
        if (now - degReadAt >= DEG_EVERY_MS) { degReadAt = now; displayDeg = rotation(); }
        try {
            if (!EGL14.eglMakeCurrent(dpy, out, out, ctx)) throw egl("eglMakeCurrent");
            st.updateTexImage();
            st.getTransformMatrix(m);
            draw(W, H, CameraFrame.corners(m, bw, bh, sensor, front, displayDeg, W / (float) H, false));
            EGLExt.eglPresentationTimeANDROID(dpy, out, st.getTimestamp());
            if (!EGL14.eglSwapBuffers(dpy, out)) throw egl("eglSwapBuffers");
        } catch (Exception e) {
            failed = true;
            if (!released && onFail != null) onFail.failed(e);
            return;
        }
        if (self != EGL14.EGL_NO_SURFACE) {
            try {
                if (!EGL14.eglMakeCurrent(dpy, self, self, ctx)) throw egl("eglMakeCurrent (you)");
                draw(selfW, selfH, CameraFrame.corners(m, bw, bh, sensor, front, displayDeg, selfW / (float) Math.max(1, selfH), true));
                if (!EGL14.eglSwapBuffers(dpy, self)) throw egl("eglSwapBuffers (you)");
            } catch (Exception e) {
                note("Your camera: the picture of yourself stopped (" + e.getMessage() + ")");
                dropSelf();
            }
        }
    }

    private void draw(int w, int hh, float[] corners) {
        GLES20.glViewport(0, 0, w, hh);
        GLES20.glUseProgram(prog);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex);
        uv.clear();
        uv.put(corners).position(0);
        pos.position(0);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, pos);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, uv);
        GLES20.glEnableVertexAttribArray(aTex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    // ---- the phone turning: a listener, so a turn from one side straight to the other (no new layout) counts too ----

    @Override public void onDisplayChanged(int id) { if (id == Display.DEFAULT_DISPLAY) displayDeg = rotation(); }
    @Override public void onDisplayAdded(int id) { }
    @Override public void onDisplayRemoved(int id) { }

    private int rotation() {
        try {
            Display d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
            return d == null ? 0 : 90 * d.getRotation();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Stops drawing at once; what the graphics chip holds goes on the camera thread. Any thread. */
    void release() {
        released = true;
        h.post(this::teardown);
    }

    private void teardown() {
        released = true;
        if (dm != null) try { dm.unregisterDisplayListener(this); } catch (Exception ignored) { }
        if (dpy != EGL14.EGL_NO_DISPLAY) {
            dropSelf();
            if (out != EGL14.EGL_NO_SURFACE && ctx != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglMakeCurrent(dpy, out, out, ctx);
                if (prog != 0) GLES20.glDeleteProgram(prog);
                if (tex != 0) GLES20.glDeleteTextures(1, new int[]{tex}, 0);
            }
            prog = tex = 0;
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (out != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, out);
            if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
            EGL14.eglReleaseThread(); // (the display stays: it is shared in the process and counted by Android)
        }
        out = EGL14.EGL_NO_SURFACE;
        ctx = EGL14.EGL_NO_CONTEXT;
        if (st != null) { st.setOnFrameAvailableListener(null); st.release(); st = null; }
        if (in != null) { in.release(); in = null; }
    }

    // ---- small helpers ----

    private int program() {
        int vs = shader(GLES20.GL_VERTEX_SHADER, VS), fs = shader(GLES20.GL_FRAGMENT_SHADER, FS);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, vs);
        GLES20.glAttachShader(p, fs);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        if (ok[0] == 0) {
            String why = GLES20.glGetProgramInfoLog(p);
            GLES20.glDeleteProgram(p);
            throw new IllegalStateException("shader link: " + why);
        }
        return p;
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        if (s == 0) throw new IllegalStateException("glCreateShader");
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String why = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new IllegalStateException("shader: " + why);
        }
        return s;
    }

    private static void gl(String what) {
        int e = GLES20.glGetError();
        if (e != GLES20.GL_NO_ERROR) throw new IllegalStateException(what + ": GL error 0x" + Integer.toHexString(e));
    }

    private static IllegalStateException egl(String what) {
        return new IllegalStateException(what + ": EGL error 0x" + Integer.toHexString(EGL14.eglGetError()));
    }

    private void note(String s) {
        if (noted) return; // once per camera start
        noted = true;
        DebugLog.add(app, DebugLog.EVENT, s);
    }

    private static FloatBuffer floats(float[] v) {
        FloatBuffer b = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(v).position(0);
        return b;
    }
}
