package com.yosemite.arcade;

import android.Manifest;
import android.content.Context;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.Collections;

/**
 * Your camera, sent to the game's room (LocalMedia's): VP8 (frame type 1, flag 1 on full pictures: one every 2 s and
 * whenever someone new asks). The switch (set) returns at once; the camera's own thread opens, configures and closes
 * the camera and starts and stops its encoder, never the main thread, doing what CameraState says. A phone or tablet
 * sends its camera turned the right way up (CameraTurn); a TV's USB webcam goes to the encoder as it comes, with your
 * own picture beside it (SelfView). One camera at a time in the app (HOLDERS).
 */
final class CameraSend {

    private final Context app;
    private final LocalMedia owner; // (its problem: why the last start failed)
    private final LocalMedia.Sink sink;
    private final SelfView self;
    /** The switch and the start running: all the camera's state, under its own lock. */
    private final CameraState st = new CameraState();

    // The camera's own thread, for the life of this (made at the first start, ended once stop() closed everything).
    private HandlerThread thread; // guarded by st
    private volatile Handler h;
    // What the running start holds: camera thread (venc is read elsewhere, hence volatile).
    private CameraDevice camera;
    private volatile MediaCodec venc;
    private Surface vin, target; // the encoder's input; what the camera draws into (vin, or the turn's)
    private CameraTurn turn;     // a phone's camera turned upright on the graphics chip (null: sent as it comes)
    private Range<Integer> fps;
    private String camId;        // the camera the last start chose (null: none chosen yet; a failure waits for it)
    private CameraManager.AvailabilityCallback freeWait; // the wait for it to be free again (null: none)
    private Runnable freeCap;                            // its end after AVAILABLE_CAP_MS
    private volatile long lastKey;
    private final Runnable gateCheck = this::sync;

    CameraSend(Context app, LocalMedia owner, LocalMedia.Sink sink, SelfView self) {
        this.app = app;
        this.owner = owner;
        this.sink = sink;
        this.self = self;
    }

    boolean on() { return st.on(); }

    /** Its pictures come now (from a start's first one until it closes). */
    boolean live() { return st.live(); }

    /**
     * true: the camera is starting (or on), or off as asked. Returns at once, any thread: the camera thread follows
     * the latest wish however quickly it changes (sync). One that fails to start turns the switch off again later.
     */
    boolean set(boolean on) {
        synchronized (st) {
            if (on == st.on()) return true;
            if (on && st.stopped()) return false;
            if (on && !LocalMedia.allowed(app, Manifest.permission.CAMERA)) {
                owner.problem = "Yosemite Arcade may not use the camera";
                DebugLog.add(app, DebugLog.EVENT, "Your camera: " + owner.problem);
                return false;
            }
            st.switched(on);
            Handler hh = h;
            if (hh == null && on) {
                thread = new HandlerThread("arcade-camera");
                thread.start();
                h = hh = new Handler(thread.getLooper());
            }
            if (hh != null) hh.post(this::sync);
            if (!on) sink.state("video", false); // (on: once its first picture is out, pictured)
            return true;
        }
    }

    /** For good: the camera off (set(false) first); its thread ends once the camera is closed. */
    void stop() {
        Handler hh;
        synchronized (st) {
            st.stop();
            hh = h;
        }
        if (hh != null) hh.post(this::sync);
    }

    /** A full picture now (someone new joined or asked); at most twice a second. */
    void keyframe() {
        MediaCodec v = venc;
        long now = SystemClock.uptimeMillis();
        if (v == null || now - lastKey < 500) return;
        lastKey = now;
        try {
            Bundle b = new Bundle();
            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            v.setParameters(b);
        } catch (Exception e) {
            DebugLog.add(app, DebugLog.EVENT, "Your camera: couldn't ask for a full picture (" + e + ")");
        }
    }

    // ---- one camera at a time in the app ----

    /**
     * Every CameraSend whose camera is open, being opened or being closed now. Each game makes its own LocalMedia and
     * the last game's camera closes on its own thread after that game has gone (6-13 s on an emulator); an open while
     * that close still runs got a camera that never sent a picture. A new open waits until no other one holds a camera
     * (CameraState.gate, at most GATE_CAP_MS). Guarded by itself; taken before any CameraState's lock, never after.
     */
    private static final java.util.Set<CameraSend> HOLDERS = new java.util.HashSet<>();

    /** A game's camera is open, being opened or still closing (its game may have gone already). Any thread. */
    static boolean busy() {
        synchronized (HOLDERS) { return !HOLDERS.isEmpty(); }
    }

    /** Camera thread: this one holds a camera now (open, opening or closing), or no longer. */
    private void hold(boolean on) {
        synchronized (HOLDERS) { if (on) HOLDERS.add(this); else HOLDERS.remove(this); }
    }

    /** Camera thread: a close (or an open's late close) is done: this one holds no camera once none is open or opening. */
    private void released() { if (camera == null && !st.opening()) hold(false); }

    // ---- the camera thread: as the switch says ----

    /** Camera thread: the camera as the switch now says (opened or closed); the thread ends once stopped and closed. */
    private void sync() {
        boolean again;
        synchronized (st) { // switched off and on before this thread closed it: the start goes on, and says "on" again
            again = st.onAgain();
            if (again) sink.state("video", true);
        }
        if (again) {
            DebugLog.add(app, DebugLog.EVENT, "Your camera: switched off and on before it closed: on again");
            sink.selfChanged();
        }
        int step = st.next();
        if (step == CameraState.OPEN) {
            long now = SystemClock.uptimeMillis();
            int gate;
            synchronized (HOLDERS) { // passing the gate and taking it are one step: two games' opens never both pass
                gate = st.gate(now, HOLDERS.size() > (HOLDERS.contains(this) ? 1 : 0));
                if (gate != CameraState.WAIT) HOLDERS.add(this);
            }
            if (gate == CameraState.WAIT) {
                h.removeCallbacks(gateCheck);
                h.postDelayed(gateCheck, 100);
            } else {
                long waited = st.waited();
                if (gate == CameraState.GO_LATE) DebugLog.add(app, DebugLog.EVENT, "Your camera: the last camera still isn't closed after "
                        + CameraState.GATE_CAP_MS / 1000 + " s; opening anyway");
                else if (waited > 0) DebugLog.add(app, DebugLog.EVENT, "Your camera: waited " + waited + " ms for the last camera to close");
                open();
            }
        } else if (step == CameraState.CLOSE) close();
        HandlerThread quit = null;
        synchronized (st) {
            if (st.mayQuit() && thread != null) {
                quit = thread;
                thread = null;
            }
        }
        if (quit != null) {
            endFreeWait();
            hold(false); // (nothing open or opening: released already; never left holding others back)
            quit.quitSafely(); // (what is already posted runs first: the turn's graphics, the encoder's last pictures)
        }
    }

    // ---- after a failure: opened again once the camera is free ----

    /**
     * Camera thread: the next open waits until Android says the camera id is free again (null: any camera), at most
     * CameraState.AVAILABLE_CAP_MS, then it is tried once all the same. After a failure of our own the camera is
     * free at once (Android says so as soon as this asks); after the camera service crashed it comes back only
     * seconds later, and an open right away (12 ms after, as before) only wasted the one more try.
     */
    private void awaitFree(final String id) {
        endFreeWait();
        st.waitFree(true);
        final long since = SystemClock.uptimeMillis();
        final CameraManager.AvailabilityCallback cb = new CameraManager.AvailabilityCallback() {
            @Override public void onCameraAvailable(String c) {
                if (CameraState.freeAgain(id, c)) freed(this, "free again after " + (SystemClock.uptimeMillis() - since) + " ms");
            }
        };
        freeWait = cb;
        freeCap = () -> freed(cb, "not free again after " + CameraState.AVAILABLE_CAP_MS / 1000 + " s: trying once more");
        h.postDelayed(freeCap, CameraState.AVAILABLE_CAP_MS);
        try {
            ((CameraManager) app.getSystemService(Context.CAMERA_SERVICE)).registerAvailabilityCallback(cb, h);
        } catch (Exception e) { // (the camera service is gone right now: the cap tries once more)
            DebugLog.add(app, DebugLog.EVENT, "Your camera: can't ask whether it is free (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Camera thread: the wait cb ended (free, or the cap): the camera as the switch now says. */
    private void freed(CameraManager.AvailabilityCallback cb, String line) {
        if (freeWait != cb) return; // over already
        endFreeWait();
        DebugLog.add(app, DebugLog.EVENT, "Your camera: " + line);
        sync();
    }

    /** Camera thread: no wait for the camera to be free any more. */
    private void endFreeWait() {
        st.waitFree(false);
        CameraManager.AvailabilityCallback cb = freeWait;
        freeWait = null;
        if (freeCap != null) h.removeCallbacks(freeCap);
        freeCap = null;
        if (cb != null) try { ((CameraManager) app.getSystemService(Context.CAMERA_SERVICE)).unregisterAvailabilityCallback(cb); } catch (Exception ignored) { }
    }

    // ---- a start ----

    /**
     * Camera thread: a start (it passed the gate). A phone or tablet sends its camera turned the right way up
     * (CameraTurn); if the graphics chip can't, or on a TV (a USB webcam), the camera's picture goes to the encoder
     * as it comes.
     */
    private void open() {
        CameraState.Run r = st.begin(SystemClock.uptimeMillis());
        try {
            if (CameraTurn.use(app)) {
                try {
                    open(r, true);
                    return;
                } catch (Exception e) {
                    DebugLog.add(app, DebugLog.EVENT, "Your camera: turning not available (" + e.getMessage() + ")");
                    letGo();
                    hold(true); // (still this start's: it goes on with the plain camera, no other one slips in)
                }
            }
            open(r, false);
        } catch (Exception e) {
            letGo();
            fail(r, e, true);
        }
    }

    @SuppressWarnings("MissingPermission")
    private void open(final CameraState.Run r, boolean turned) throws Exception {
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        String id = null, external = null, any = null;
        for (String c : cm.getCameraIdList()) {
            Integer facing = cm.getCameraCharacteristics(c).get(CameraCharacteristics.LENS_FACING);
            if (any == null) any = c;
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT && id == null) id = c;
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_EXTERNAL && external == null) external = c;
        }
        if (id == null) id = external != null ? external : any;
        if (id == null) throw new IllegalStateException("no camera");
        camId = id; // (a failure waits for this one to be free again: awaitFree)
        CameraCharacteristics ch = cm.getCameraCharacteristics(id);
        StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] sizes;
        if (turned) sizes = map == null ? null : map.getOutputSizes(android.graphics.SurfaceTexture.class); // into the turn's texture
        else {
            sizes = map == null ? null : map.getOutputSizes(MediaCodec.class);
            if (sizes == null || sizes.length == 0) sizes = map == null ? null : map.getOutputSizes(android.graphics.SurfaceTexture.class);
        }
        if (sizes == null || sizes.length == 0) throw new IllegalStateException("no camera sizes");
        // small (the tiles are 256x192): about 320 wide; turned, about 640, so the middle cut of an upright picture keeps detail
        Size best = turned ? pick(sizes, 640, 1280) : pick(sizes, 320, 720);
        int w = best.getWidth() & ~1, hh = best.getHeight() & ~1;

        // turned, the picture sent is always 320 x 240 (CameraTurn cuts and scales into it)
        MediaFormat f = MediaFormat.createVideoFormat("video/x-vnd.on2.vp8", turned ? CameraTurn.W : w, turned ? CameraTurn.H : hh);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 400_000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, 20);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2); // a full picture every 2 s: someone new sees us quickly
        final MediaCodec enc = MediaCodec.createEncoderByType("video/x-vnd.on2.vp8");
        venc = enc;
        final Handler h2 = h;
        // Encoded pictures out to the room as the encoder has them (its callback, on this camera thread), never by a poll
        // (RM-C12: every 10 ms for the camera's whole life). A failure while still in use (closing it sets venc to null
        // first, on this thread) closes the camera and opens it again like any other; posted, never from inside the
        // encoder's own callback, where it would stop and release it.
        enc.setCallback(new MediaCodec.Callback() {
            @Override public void onInputBufferAvailable(MediaCodec c, int i) { } // (its input is a surface)
            @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat now) { }
            @Override public void onOutputBufferAvailable(MediaCodec c, int oi, MediaCodec.BufferInfo info) {
                if (venc != enc) return; // closed: nothing to take out
                try {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        ByteBuffer ob = enc.getOutputBuffer(oi);
                        byte[] fr = new byte[10 + info.size];
                        fr[8] = 1;
                        fr[9] = (byte) ((info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0 ? 1 : 0);
                        ob.position(info.offset);
                        ob.get(fr, 10, info.size);
                        if (!sink.frame(fr) && fr[9] == 1) lastKey = 0; // a lost full picture: ask for the next one
                        pictured(r);
                    }
                    enc.releaseOutputBuffer(oi, false);
                } catch (Exception e) {
                    if (venc == enc) h2.post(() -> fail(r, e, false));
                }
            }
            @Override public void onError(MediaCodec c, MediaCodec.CodecException e) {
                if (venc == enc) h2.post(() -> fail(r, e, false));
            }
        }, h2);
        enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        vin = enc.createInputSurface();
        enc.start();

        // every WATCH_MS: whether its pictures come at all (watch)
        h2.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    if (venc == enc && watch(r)) h2.postDelayed(this, CameraState.WATCH_MS);
                } catch (Exception e) {
                    DebugLog.add(app, DebugLog.ERROR, "Your camera: its watch stopped (" + e + ")");
                }
            }
        }, CameraState.WATCH_MS);
        Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION), facing = ch.get(CameraCharacteristics.LENS_FACING);
        if (turned) {
            CameraTurn t = CameraTurn.start(h2, app, vin, w, hh, so == null ? 0 : so, facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT,
                    null, e -> fail(r, e, false)); // (no drain before each picture: the encoder hands its pictures out itself)
            turn = t;
            self.turn(t); // (it draws "You" once the first picture came: pictured)
        }
        self.geometry(w, hh, so == null ? 0 : so, facing != null && facing == CameraCharacteristics.LENS_FACING_EXTERNAL);
        if (!turned) self.make(w, hh); // (a TV: your own picture beside the encoder's)
        target = turned ? turn.input() : vin;
        fps = lowFps(ch);
        st.asked(r);
        hold(true); // (others wait for it: CameraState.gate; held since the gate let it through)
        try {
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice c) {
                    if (!st.answered(r)) { c.close(); released(); sync(); return; } // switched off while it opened
                    camera = c;
                    st.opened(r);
                    configure(r, c, self.pending());
                }
                @Override public void onDisconnected(CameraDevice c) { gone(c); }
                @Override public void onError(CameraDevice c, int error) { gone(c); }
                private void gone(CameraDevice c) {
                    boolean current = st.answered(r), opened = camera != null;
                    c.close();
                    if (camera == c) camera = null;
                    released();
                    if (current) fail(r, null, !opened); else sync();
                }
            }, h2);
        } catch (Exception e) {
            st.notAsked(r);
            released();
            throw e;
        }
        h2.postDelayed(new Runnable() {
            @Override public void run() { overdue(r, this); }
        }, CameraState.OPEN_MS);
    }

    /**
     * Camera thread, CameraState.OPEN_MS after r's open was asked for, while Android hasn't answered it (seen after
     * the camera service crashed): while r is current the watch fails it and this looks again a second later; once
     * it is over the open is given up on (CameraState.openOverdue) and the thread may end.
     */
    private void overdue(CameraState.Run r, Runnable again) {
        int o = st.openOverdue(r);
        if (o == CameraState.LATER) { h.postDelayed(again, 1000); return; }
        if (o != CameraState.LET_GO) return;
        DebugLog.add(app, DebugLog.EVENT, "Your camera: Android never answered its open after " + CameraState.OPEN_MS / 1000 + " s: let go");
        released();
        sync();
    }

    /**
     * Camera thread: the capture session into the encoder (or the turn) and, from the plain camera on a TV, your own
     * picture too (mine), both for the camera's whole life: made once per start, never again for what is shown. A
     * camera that can't draw both goes on without your picture (made once more, at the start only).
     */
    private void configure(final CameraState.Run r, final CameraDevice c, final SelfView.Texture mine) {
        try {
            Surface t = target;
            c.createCaptureSession(mine == null ? Collections.singletonList(t) : java.util.Arrays.asList(t, mine.surface),
                    new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (!st.current(r)) return; // switched off meanwhile (the camera's closing ends it)
                    try {
                        CaptureRequest.Builder b = c.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        b.addTarget(target);
                        if (mine != null) b.addTarget(mine.surface);
                        Range<Integer> range = fps;
                        if (range != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range);
                        s.setRepeatingRequest(b.build(), null, h);
                        st.configured(r, SystemClock.uptimeMillis()); // its first picture is due within FIRST_MS (watch)
                    } catch (Exception e) { fail(r, e, false); return; }
                    if (mine != null) self.running(mine); // "You" shows it once the first picture came (pictured)
                }

                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    if (!st.current(r)) return;
                    if (mine == null) { fail(r, null, false); return; }
                    self.refused(mine); // it goes on sending as before, without your own picture
                    configure(r, c, null);
                }
            }, h);
        } catch (Exception e) {
            fail(r, e, false);
        }
    }

    /** A camera size about near px wide (at least 240, at most most), 4:3 preferred; else the last one listed. */
    private static Size pick(Size[] sizes, int near, int most) {
        Size best = null;
        for (Size s : sizes) {
            if (s.getWidth() < 240 || s.getWidth() > most) continue;
            boolean fourThree = Math.abs(s.getWidth() * 3 - s.getHeight() * 4) < 8;
            if (best == null) { best = s; continue; }
            boolean bestFT = Math.abs(best.getWidth() * 3 - best.getHeight() * 4) < 8;
            if (fourThree && !bestFT || fourThree == bestFT && Math.abs(s.getWidth() - near) < Math.abs(best.getWidth() - near)) best = s;
        }
        return best != null ? best : sizes[sizes.length - 1];
    }

    /** A frame rate range of about 15-24 (enough for a face; less to send). */
    private static Range<Integer> lowFps(CameraCharacteristics ch) {
        Range<Integer>[] r = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (r == null) return null;
        Range<Integer> best = null;
        for (Range<Integer> x : r) {
            if (x.getUpper() < 15 || x.getUpper() > 30) continue;
            if (best == null || x.getUpper() < best.getUpper()) best = x;
        }
        return best;
    }

    // ---- its pictures ----

    /**
     * Camera thread: r's pictures, as CameraState.picture sees them; false when none came (or they stopped) and the
     * camera was closed for it, to be opened again like any other failure.
     */
    private boolean watch(CameraState.Run r) {
        int seen = st.watch(r, SystemClock.uptimeMillis());
        if (seen == CameraState.FINE) return true;
        fail(r, seen == CameraState.NO_MORE ? "no picture for " + CameraState.GAP_MS / 1000 + " s"
                : seen == CameraState.NO_FIRST ? "no picture after " + CameraState.FIRST_MS / 1000 + " s"
                : "not open after " + CameraState.OPEN_MS / 1000 + " s");
        return false;
    }

    /**
     * Camera thread: an encoded picture of r is out. The first one of a start is when the camera really is on: the
     * others are told (Sink.state) and "You" may show (Sink.selfChanged), and from now on a failure is a camera that
     * stopped, not a failed start.
     */
    private void pictured(CameraState.Run r) {
        long now = SystemClock.uptimeMillis();
        int k;
        synchronized (st) { // with set: a switch-off right now is told after this, never before
            k = st.pictured(r, now);
            if (k == CameraState.FIRST) sink.state("video", true);
        }
        if (k == CameraState.FIRST || k == CameraState.FIRST_UNSAID)
            DebugLog.add(app, DebugLog.EVENT, "Your camera: first picture after " + (now - r.askedAt) + " ms");
        if (k == CameraState.FIRST) sink.selfChanged();
    }

    /** Camera thread: start r failed (e: why, if known; early: before the camera even opened). */
    private void fail(CameraState.Run r, Exception e, boolean early) {
        fail(r, (early ? "didn't start" : "stopped") + (e == null ? "" : " (" + e.getClass().getSimpleName() + ")"));
    }

    /**
     * Camera thread: start r failed (why: for the event log), whatever failed: its capture session, the camera, the
     * encoder, or no pictures came (watch). It is closed and opened once more, the switch staying on; failing again
     * right after (CameraState.REOPEN_GAP_MS), the switch goes off, the others are told, and so are you
     * (Sink.camStopped). Switched meanwhile, it follows that wish.
     */
    private void fail(CameraState.Run r, String why) {
        if (!st.current(r)) return; // an older start's
        close();
        int next;
        synchronized (st) {
            next = st.failed(r, SystemClock.uptimeMillis());
            if (next == CameraState.OFF) sink.state("video", false); // under the lock, as set: a switch-on right after is told after this
        }
        if (next == CameraState.FOLLOW) { h.post(this::sync); return; } // switched meanwhile: as the switch says now
        if (next == CameraState.REOPEN) {
            DebugLog.add(app, DebugLog.EVENT, "Your camera: " + why + ": opening again");
            awaitFree(camId); // (still on: it opens again once the camera is free)
            return;
        }
        owner.problem = "Your camera " + why;
        DebugLog.add(app, DebugLog.EVENT, "Your camera: " + why + ": switched off");
        // no picture since switched on: it never started, off until switched on (a phone: for this run only; a TV
        // remembers on only when it started); else it stopped, which is no failed start
        boolean ran = st.ran();
        if (!ran) new Store(app).mediaFailed(true);
        sink.camStopped(ran ? "Your camera stopped. Switch it on to try again." : "Your camera didn't start. Switch it on to try again.", ran);
        sync();
    }

    /** Camera thread: this start is over (its callbacks are stale from now on) and all it held is let go. */
    private void close() {
        letGo();
        if (st.close()) sink.selfChanged(); // its pictures stopped: "You" goes until the next start's first picture
    }

    /** Camera thread: everything the camera held, let go: the turn, the camera, your own picture, the encoder. */
    private void letGo() {
        CameraTurn tn = turn;
        turn = null;
        self.turn(null);
        if (tn != null) tn.release(); // stops drawing now; its graphics go on the camera thread, before it ends
        CameraDevice c = camera;
        camera = null;
        if (c != null) try { c.close(); } catch (Exception ignored) { } // (waits until the camera draws no more)
        released(); // closed: another game's camera may open now (unless Android is still opening this one's)
        self.cameraDone(); // closed: nothing draws into your own picture any more; it goes once no view shows it either
        MediaCodec v = venc;
        venc = null;
        if (v != null) { try { v.stop(); } catch (Exception ignored) { } try { v.release(); } catch (Exception ignored) { } }
        Surface s = vin;
        vin = null;
        if (s != null) s.release();
        target = null;
    }
}
