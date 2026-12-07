package com.yosemite.arcade;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;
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
 * This device's own microphone and camera, sent to the people it plays with. Phones with Yosemite Arcade installed (and a
 * TV with a USB microphone or webcam) talk and show themselves without any web page: an installed app may use them
 * directly, where a browser page needs https.
 * Frames are the stream server room's format, the same as the phone page's ([8 bytes id the server stamps][type]
 * [flag][data]): voice = type 2, Opus 48 kHz mono (type 4 = 16 kHz 16-bit PCM where Android has no Opus encoder,
 * before Android 10); camera = type 1, VP8, flag 1 on full pictures (one every 2 s and whenever someone new asks).
 * RoomMedia on the TVs and the phone page play these. The sink decides where they go (the game's room).
 */
final class LocalMedia {

    interface Sink {
        /** One frame, any thread; false when it couldn't go (the connection is backed up). */
        boolean frame(byte[] f);
        /** "audio" / "video" switched on or off. */
        void state(String kind, boolean on);
        /** Your own picture can't be shown after all (the camera wouldn't draw it too): ask canPreview() again. Any thread. */
        default void selfChanged() { }
    }

    private final Context app;
    private final Sink sink;
    private volatile boolean micOn, camOn;
    private volatile Thread micThread; // read by the mic loop itself
    private HandlerThread camThread;
    private CameraDevice camera;
    private MediaCodec venc;
    private Surface vin;
    private volatile CameraTurn turn; // a phone's camera turned upright on the graphics chip (null: sent as it comes)
    private android.graphics.SurfaceTexture previewSt; // your own picture of yourself (null: none)
    private int previewW, previewH;
    private volatile long lastKey;
    // The camera as it runs (set while it starts, before the camera opens): its thread, what it draws into for the
    // encoder, its frame rates; and, for your own picture from the plain camera (no turn), its buffer and angle.
    private volatile Handler camH;
    private volatile Surface target;
    private volatile Range<Integer> camFps;
    private int bufW, bufH, sensorDeg; // guarded by this
    private boolean external;          // guarded by this
    private volatile boolean selfRefused; // the plain camera wouldn't draw your own picture as well (this start)
    private final boolean plainSelf;      // the plain camera may draw your own picture: a TV (canPreview)
    // The plain camera's capture session and your own picture in it (camera thread; closeCamera clears them).
    private Session session;
    private android.graphics.SurfaceTexture outSt;
    private Surface out;
    private final java.util.ArrayList<Session> sessions = new java.util.ArrayList<>(); // not closed yet (guarded by itself)
    String problem = ""; // why the last start failed, for a notice

    LocalMedia(Context c, Sink sink) {
        this.app = c.getApplicationContext();
        this.sink = sink;
        this.plainSelf = Device.tv(c);
    }

    static boolean hasMic(Context c) { return c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_MICROPHONE); }

    /** This device really sends its voice: it has a mic, the switch is on and Android allows it. */
    static boolean micOn(Context c) { return hasMic(c) && new Store(c).sendMic() && allowed(c, android.Manifest.permission.RECORD_AUDIO); }

    static boolean hasCamera(Context c) {
        try {
            CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            return cm != null && cm.getCameraIdList().length > 0;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean allowed(Context c, String permission) {
        return Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    boolean micOn() { return micOn; }
    boolean camOn() { return camOn; }

    /** Says our state again (the room connection came back). */
    void announce() {
        if (micOn) sink.state("audio", true);
        if (camOn) { sink.state("video", true); keyframe(); }
    }

    void stop() {
        setMic(false);
        setCam(false);
        pausedMic = pausedCam = false;
    }

    /** Mic and camera that were on when the player stepped away, to come back on with them. */
    private boolean pausedMic, pausedCam;

    /**
     * The player stepped away from the game (a phone's 2-minute wait): mic and camera off for now, the others see
     * them off; the saved switches stay as they are (Android blocks both in the background anyway).
     */
    synchronized void pause() {
        pausedMic |= micOn;
        pausedCam |= camOn;
        setMic(false);
        setCam(false);
    }

    /** Back in the game: what pause() turned off comes on again. True when anything did. */
    synchronized boolean resume() {
        boolean any = pausedMic || pausedCam;
        if (pausedMic) setMic(true);
        if (pausedCam) setCam(true);
        pausedMic = pausedCam = false;
        return any;
    }

    // ---- voice --------------------------------------------------------------------------------------

    /** true: the microphone is on (or was already). */
    synchronized boolean setMic(boolean on) {
        if (on == micOn) return true;
        if (!on) {
            micOn = false;
            Thread t = micThread;
            micThread = null;
            if (t != null) t.interrupt();
            sink.state("audio", false);
            return true;
        }
        if (!allowed(app, Manifest.permission.RECORD_AUDIO)) { problem = "Yosemite Arcade may not use the microphone"; return false; }
        micOn = true;
        micThread = new Thread(this::micLoop, "arcade-mic");
        micThread.start();
        sink.state("audio", true);
        return true;
    }

    private void micLoop() {
        Thread me = Thread.currentThread();
        AudioRecord rec = null;
        MediaCodec enc = null;
        AcousticEchoCanceler aec = null;
        NoiseSuppressor ns = null;
        AutomaticGainControl agc = null;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                try {
                    enc = MediaCodec.createEncoderByType("audio/opus");
                    MediaFormat f = MediaFormat.createAudioFormat("audio/opus", 48000, 1);
                    f.setInteger(MediaFormat.KEY_BIT_RATE, 32000);
                    enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                    enc.start();
                } catch (Exception e) {
                    if (enc != null) try { enc.release(); } catch (Exception ignored) { }
                    enc = null;
                }
            }
            int rate = enc != null ? 48000 : 16000;
            int block = rate / 50 * 2; // 20 ms of 16-bit mono
            int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, block * 8));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("no microphone");
            int sid = rec.getAudioSessionId();
            // the game and the others' voices come out of this device's speaker: keep them out of what we send
            if (AcousticEchoCanceler.isAvailable()) { aec = AcousticEchoCanceler.create(sid); if (aec != null) aec.setEnabled(true); }
            if (NoiseSuppressor.isAvailable()) { ns = NoiseSuppressor.create(sid); if (ns != null) ns.setEnabled(true); }
            if (AutomaticGainControl.isAvailable()) { agc = AutomaticGainControl.create(sid); if (agc != null) agc.setEnabled(true); }
            rec.startRecording();
            byte[] buf = new byte[block];
            long pts = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (micOn && micThread == me) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) { SystemClock.sleep(5); continue; }
                if (enc == null) { // 16 kHz PCM (type 4, no flag byte)
                    byte[] f = new byte[9 + n];
                    f[8] = 4;
                    System.arraycopy(buf, 0, f, 9, n);
                    sink.frame(f);
                    continue;
                }
                int ii = enc.dequeueInputBuffer(10_000);
                if (ii >= 0) {
                    ByteBuffer ib = enc.getInputBuffer(ii);
                    ib.clear();
                    ib.put(buf, 0, n);
                    enc.queueInputBuffer(ii, 0, n, pts, 0);
                    pts += n / 2 * 1_000_000L / 48000;
                }
                int oi;
                while ((oi = enc.dequeueOutputBuffer(info, 0)) >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        ByteBuffer ob = enc.getOutputBuffer(oi);
                        byte[] f = new byte[10 + info.size];
                        f[8] = 2;
                        ob.position(info.offset);
                        ob.get(f, 10, info.size);
                        sink.frame(f);
                    }
                    enc.releaseOutputBuffer(oi, false);
                }
            }
        } catch (Exception e) {
            problem = "The microphone didn't start (" + e.getClass().getSimpleName() + ")";
            DebugLog.add(app, DebugLog.EVENT, "Your mic: " + problem);
            micOn = false;
            sink.state("audio", false);
        } finally {
            if (rec != null) { try { rec.stop(); } catch (Exception ignored) { } rec.release(); }
            if (enc != null) { try { enc.stop(); } catch (Exception ignored) { } enc.release(); }
            if (aec != null) aec.release();
            if (ns != null) ns.release();
            if (agc != null) agc.release();
        }
    }

    // ---- camera -------------------------------------------------------------------------------------

    /** true: the camera is starting (or on). */
    synchronized boolean setCam(boolean on) {
        if (on == camOn) return true;
        if (!on) {
            camOn = false;
            closeCamera();
            sink.state("video", false);
            return true;
        }
        if (!allowed(app, Manifest.permission.CAMERA)) { problem = "Yosemite Arcade may not use the camera"; return false; }
        try {
            openCamera();
            camOn = true;
            sink.state("video", true);
            return true;
        } catch (Exception e) {
            problem = "The camera didn't start (" + e.getClass().getSimpleName() + ")";
            DebugLog.add(app, DebugLog.EVENT, "Your camera: " + problem);
            closeCamera();
            return false;
        }
    }

    /**
     * Your own picture of yourself can be shown: drawn by the turn (a phone in Debug mode), or else by the plain camera
     * as a second picture beside the encoder's, unless that camera refused it. The plain camera only on a TV (a USB
     * webcam, upright as it comes): a phone's plain camera sends you sideways (the encoder ignores Android's turn, which
     * is why CameraTurn exists), so a "You" the right way up would say all is well while the others see you turned.
     */
    boolean canPreview() { return turn != null || camOn && plainSelf && !selfRefused; }

    /**
     * Your own picture of yourself, mirrored, drawn into st (w x h px); null stops it. Kept for the camera coming on
     * again. done runs once nothing draws into the previous one any more (any thread). The plain camera starts its
     * capture again with the picture added or taken away (the encoder keeps its input) and sends a full picture after.
     */
    synchronized void preview(android.graphics.SurfaceTexture st, int w, int h, Runnable done) {
        previewSt = st;
        previewW = w;
        previewH = h;
        CameraTurn t = turn;
        if (t != null) { t.setPreview(st, w, h, done); return; }
        Handler ch = camH;
        if (ch == null || !ch.post(() -> configure(camera, venc, done))) { if (done != null) done.run(); }
    }

    /**
     * Your own picture of yourself as a tile's view: drawn while current says it is the one shown, turned the right
     * way up and mirrored as a mirror is (fit, again when the device turns), let go only once nothing draws into it.
     * Main thread.
     */
    android.view.TextureView selfPicture(Context c, final java.util.function.Predicate<android.view.View> current) {
        final android.view.TextureView v = new android.view.TextureView(c);
        final android.hardware.display.DisplayManager dm = (android.hardware.display.DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        final android.hardware.display.DisplayManager.DisplayListener turned = new android.hardware.display.DisplayManager.DisplayListener() {
            @Override public void onDisplayChanged(int id) { fit(v); }
            @Override public void onDisplayAdded(int id) { }
            @Override public void onDisplayRemoved(int id) { }
        };
        v.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(android.view.View x) {
                if (dm != null) dm.registerDisplayListener(turned, new Handler(android.os.Looper.getMainLooper()));
            }
            @Override public void onViewDetachedFromWindow(android.view.View x) { if (dm != null) dm.unregisterDisplayListener(turned); }
        });
        v.setSurfaceTextureListener(new android.view.TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int h) {
                if (current.test(v)) preview(st, w, h, null);
                fit(v);
            }
            @Override public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int h) {
                if (current.test(v)) preview(st, w, h, null);
                fit(v);
            }
            @Override public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) {
                preview(null, 0, 0, st::release); // let go only once nothing draws into it any more
                return false;
            }
            @Override public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) { }
        });
        return v;
    }

    /** Main thread: the plain camera's picture in v the right way up, mirrored, cut to v's shape (the turn's: as drawn). */
    private void fit(android.view.TextureView v) {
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
        } catch (Exception ignored) { }
    }

    /**
     * A phone or tablet sends its camera turned the right way up (CameraTurn); if the graphics chip can't, or on a
     * TV (a USB webcam), the camera's picture goes to the encoder as it comes.
     */
    private void openCamera() throws Exception {
        if (CameraTurn.use(app)) {
            try {
                openCamera(true);
                return;
            } catch (Exception e) {
                DebugLog.add(app, DebugLog.EVENT, "Your camera: turning not available (" + e.getMessage() + ")");
                closeCamera();
            }
        }
        openCamera(false);
    }

    @SuppressWarnings("MissingPermission")
    private void openCamera(boolean turned) throws Exception {
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        String id = null, external = null, any = null;
        for (String c : cm.getCameraIdList()) {
            Integer facing = cm.getCameraCharacteristics(c).get(CameraCharacteristics.LENS_FACING);
            if (any == null) any = c;
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT && id == null) id = c;
            if (facing != null && Build.VERSION.SDK_INT >= 23 && facing == CameraCharacteristics.LENS_FACING_EXTERNAL && external == null) external = c;
        }
        if (id == null) id = external != null ? external : any;
        if (id == null) throw new IllegalStateException("no camera");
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
        int w = best.getWidth() & ~1, h = best.getHeight() & ~1;

        // turned, the picture sent is always 320 x 240 (CameraTurn cuts and scales into it)
        MediaFormat f = MediaFormat.createVideoFormat("video/x-vnd.on2.vp8", turned ? CameraTurn.W : w, turned ? CameraTurn.H : h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 400_000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, 20);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2); // a full picture every 2 s: someone new sees us quickly
        venc = MediaCodec.createEncoderByType("video/x-vnd.on2.vp8");
        venc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        vin = venc.createInputSurface();
        venc.start();

        camThread = new HandlerThread("arcade-camera");
        camThread.start();
        final Handler h2 = new Handler(camThread.getLooper());
        final MediaCodec enc = venc;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        final Runnable drain = () -> { // encoded pictures out to the room (throws once the encoder stopped)
            int oi;
            while ((oi = enc.dequeueOutputBuffer(info, 0)) >= 0) {
                if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                    ByteBuffer ob = enc.getOutputBuffer(oi);
                    byte[] fr = new byte[10 + info.size];
                    fr[8] = 1;
                    fr[9] = (byte) ((info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0 ? 1 : 0);
                    ob.position(info.offset);
                    ob.get(fr, 10, info.size);
                    if (!sink.frame(fr) && fr[9] == 1) lastKey = 0; // a lost full picture: ask for the next one
                }
                enc.releaseOutputBuffer(oi, false);
            }
        };
        h2.post(new Runnable() {
            @Override public void run() {
                if (venc != enc) return;
                try {
                    drain.run();
                } catch (Exception e) {
                    return; // stopped
                }
                h2.postDelayed(this, 10);
            }
        });
        Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION), facing = ch.get(CameraCharacteristics.LENS_FACING);
        if (turned) {
            turn = CameraTurn.start(h2, app, vin, w, h, so == null ? 0 : so, facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT,
                    () -> { if (venc == enc) try { drain.run(); } catch (Exception ignored) { } }, this::failCamera);
            if (previewSt != null) turn.setPreview(previewSt, previewW, previewH, null);
        }
        synchronized (this) { // for your own picture from the plain camera (fit)
            bufW = w;
            bufH = h;
            sensorDeg = so == null ? 0 : so;
            this.external = facing != null && Build.VERSION.SDK_INT >= 23 && facing == CameraCharacteristics.LENS_FACING_EXTERNAL;
        }
        selfRefused = false;
        target = turned ? turn.input() : vin; // what the camera draws into
        camFps = lowFps(ch);
        camH = h2;
        cm.openCamera(id, new CameraDevice.StateCallback() {
            @Override public void onOpened(CameraDevice c) {
                if (!camOn || venc != enc) { c.close(); return; } // switched off while it opened
                camera = c;
                configure(c, enc, null);
            }
            @Override public void onDisconnected(CameraDevice c) { c.close(); failCamera(null); }
            @Override public void onError(CameraDevice c, int error) { c.close(); failCamera(null); }
        }, h2);
    }

    /**
     * Camera thread: the capture session into the encoder (or the turn) and, from the plain camera while it is wanted,
     * your own picture too. Made again only when that picture comes or goes; the session before it closes first, and
     * then what it drew into is let go and done runs.
     * What it looks at and sets is decided under this, as closeCamera clears it: a camera switched off meanwhile
     * leaves no session behind for the next start to take as its own.
     */
    private void configure(CameraDevice c, MediaCodec enc, Runnable done) {
        Session old = null, s = null;
        Surface oldOut = null, o = null;
        synchronized (this) {
            boolean open = c != null && camera == c && venc == enc && enc != null; // not open (yet): the opening picks it up
            android.graphics.SurfaceTexture want = turn == null && plainSelf && !selfRefused ? previewSt : null;
            if (open && !(session != null && want == outSt)) { // (else as it is)
                old = session;
                oldOut = out;
                outSt = want;
                Surface n = null;
                if (want != null) {
                    try {
                        want.setDefaultBufferSize(bufW, bufH); // the camera's own size; the view's transform fits it (fit)
                        n = new Surface(want);
                    } catch (Exception e) { outSt = null; } // (already let go: no picture of yourself)
                }
                out = o = n;
                session = s = new Session(c, enc, n, old != null);
            }
        }
        if (s == null) { if (done != null) done.run(); return; }
        final Surface gone = oldOut;
        Runnable after = () -> { if (gone != null) gone.release(); if (done != null) done.run(); };
        if (old == null) after.run(); else old.whenClosed(after);
        try {
            Surface t = target;
            c.createCaptureSession(o == null ? Collections.singletonList(t) : java.util.Arrays.asList(t, o), s, camH);
        } catch (Exception e) {
            s.flush();
            failCamera(e);
        }
    }

    /** One capture session: what it draws into besides the encoder (your own picture, or null), and what waits for its end. */
    private final class Session extends CameraCaptureSession.StateCallback {
        final CameraDevice c;
        final MediaCodec enc;
        final Surface self;
        final boolean again; // made again (your own picture came or went): a full picture after
        private final java.util.ArrayList<Runnable> whenClosed = new java.util.ArrayList<>();
        private boolean closed;

        Session(CameraDevice c, MediaCodec enc, Surface self, boolean again) {
            this.c = c;
            this.enc = enc;
            this.self = self;
            this.again = again;
            synchronized (sessions) { sessions.add(this); }
        }

        void whenClosed(Runnable r) {
            boolean now;
            synchronized (this) { now = closed; if (!now) whenClosed.add(r); }
            if (now) r.run();
        }

        /** It draws nothing any more: what waited for that runs. Any thread, once. */
        void flush() {
            java.util.ArrayList<Runnable> rs;
            synchronized (this) { closed = true; rs = new java.util.ArrayList<>(whenClosed); whenClosed.clear(); }
            synchronized (sessions) { sessions.remove(this); }
            for (Runnable r : rs) r.run();
        }

        @Override public void onConfigured(CameraCaptureSession s) {
            if (session != this || camera != c || venc != enc) return; // a newer one is on its way (this closes then)
            try {
                CaptureRequest.Builder b = c.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                b.addTarget(target);
                if (self != null) b.addTarget(self);
                Range<Integer> fps = camFps;
                if (fps != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps);
                s.setRepeatingRequest(b.build(), null, camH);
                if (again) keyframe(); // the others' pictures pick up at once after the short gap
            } catch (Exception e) { failCamera(e); }
        }

        @Override public void onConfigureFailed(CameraCaptureSession s) {
            flush();
            if (session != this || camera != c) return;
            if (self == null) { failCamera(null); return; }
            // this camera can't draw your own picture as well: it goes on sending as before, without it
            selfRefused = true;
            DebugLog.add(app, DebugLog.EVENT, "Your camera: the picture of yourself isn't possible with this camera");
            session = null;
            outSt = null;
            out = null;
            self.release();
            configure(c, enc, null);
            sink.selfChanged();
        }

        @Override public void onClosed(CameraCaptureSession s) { flush(); }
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

    private void failCamera(Exception e) {
        synchronized (this) { // closed under this, as setCam does (configure decides under it too)
            if (!camOn) return;
            camOn = false;
            closeCamera();
        }
        problem = "The camera stopped" + (e == null ? "" : " (" + e.getClass().getSimpleName() + ")");
        DebugLog.add(app, DebugLog.EVENT, "Your camera: " + problem);
        sink.state("video", false);
    }

    private void closeCamera() {
        CameraTurn tn = turn;
        turn = null;
        if (tn != null) tn.release(); // stops drawing now; its graphics go on the camera thread, before it ends
        CameraDevice c = camera;
        camera = null;
        camH = null;
        if (c != null) try { c.close(); } catch (Exception ignored) { }
        // closed: nothing draws into your own picture any more, so what waited for that goes now
        java.util.ArrayList<Session> left;
        synchronized (sessions) { left = new java.util.ArrayList<>(sessions); }
        for (Session s : left) s.flush();
        session = null;
        outSt = null;
        Surface o = out;
        out = null;
        if (o != null) o.release();
        MediaCodec v = venc;
        venc = null;
        if (v != null) { try { v.stop(); } catch (Exception ignored) { } try { v.release(); } catch (Exception ignored) { } }
        Surface s = vin;
        vin = null;
        if (s != null) s.release();
        HandlerThread t = camThread;
        camThread = null;
        if (t != null) t.quitSafely();
    }
}
