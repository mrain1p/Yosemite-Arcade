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
        /** One frame, any thread; false when it couldn't go (the connection is backed up, or not connected). */
        boolean frame(byte[] f);
        /** Connected now: frames refused while it isn't are no backlog (still joining, coming back). Any thread. */
        default boolean up() { return true; }
        /** "audio" / "video" switched on or off. */
        void state(String kind, boolean on);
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
    String problem = ""; // why the last start failed, for a notice

    LocalMedia(Context c, Sink sink) {
        this.app = c.getApplicationContext();
        this.sink = sink;
    }

    static boolean hasMic(Context c) { return c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_MICROPHONE); }

    /** This device really sends its voice: it has a mic, the switch is on and Android allows it. */
    static boolean micOn(Context c) { return micOff(c) == null; }

    /** Why this device sends no voice (for the event log), or null when it does. */
    static String micOff(Context c) { return micOff(c, false); }

    /** The same, echoes: a phone's mic by the TV, which starts off until turned on there (Store.sendMedia). */
    static String micOff(Context c, boolean echoes) {
        if (!hasMic(c)) return "no microphone";
        if (!new Store(c).sendMedia(false, echoes)) return echoes ? "by the TV it starts off until turned on here" : "the Your mic switch is off";
        if (!allowed(c, android.Manifest.permission.RECORD_AUDIO)) return "Android doesn't allow the microphone";
        return null;
    }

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

    /** Request code of startAsk's question, on every screen that asks it. */
    static final int START_ASK = 46;

    /**
     * A phone or tablet as a game or party starts: what Android must be asked for so the mic and camera can start on
     * (MediaStart.ask: never chosen, and not allowed yet); echoes: a mic by the TV (never asked, it starts off). Empty
     * on a TV, and once the person has chosen or answered.
     */
    static synchronized String[] startAsk(Context c, boolean echoes) {
        java.util.List<String> l = new java.util.ArrayList<>();
        if (Device.touch(c)) {
            Store s = new Store(c);
            String mic = android.Manifest.permission.RECORD_AUDIO, cam = android.Manifest.permission.CAMERA;
            // (by the TV the mic starts off, whatever was chosen elsewhere: nothing to ask)
            if (!echoes && hasMic(c) && !askedThisRun.contains(mic) && MediaStart.ask(s.mediaChoice(false), true, false, allowed(c, mic))) l.add(mic);
            if (hasCamera(c) && !askedThisRun.contains(cam) && MediaStart.ask(s.mediaChoice(true), true, false, allowed(c, cam))) l.add(cam);
            askedThisRun.addAll(l);
        }
        return l.toArray(new String[0]);
    }

    /**
     * What startAsk asked for this run, each once at most: a question Android dropped isn't asked over and over, and
     * one asked alone (the camera by the TV) leaves the other to be asked when it is wanted.
     */
    private static final java.util.Set<String> askedThisRun = new java.util.HashSet<>();

    /** Android answered startAsk's question: a refusal is the person's choice of off, so it is not asked again. */
    static void startAsked(Context c, String[] permissions, int[] results) {
        Store s = new Store(c);
        for (int i = 0; i < permissions.length && i < results.length; i++)
            if (results[i] != PackageManager.PERMISSION_GRANTED) s.chose(android.Manifest.permission.CAMERA.equals(permissions[i]), false, true);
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
        if (!allowed(app, Manifest.permission.RECORD_AUDIO)) {
            problem = "Yosemite Arcade may not use the microphone";
            DebugLog.add(app, DebugLog.EVENT, "Your mic: " + problem);
            return false;
        }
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
                    DebugLog.add(app, DebugLog.EVENT, "Your mic: no Opus encoder (" + e.getClass().getSimpleName() + "), sending PCM 16 kHz");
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
            DebugLog.add(app, DebugLog.EVENT, "Your mic: sending " + (enc != null ? "Opus" : "PCM 16 kHz")
                    + ", echo cancelling " + (aec != null && aec.getEnabled() ? "on" : "off"));
            byte[] buf = new byte[block];
            long pts = 0, started = SystemClock.uptimeMillis(), asked = 0;
            boolean hushed = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MicWatch watch = new MicWatch();
            while (micOn && micThread == me) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) { SystemClock.sleep(5); continue; }
                long ms = SystemClock.uptimeMillis() - started;
                if (ms - asked >= 1000) { asked = ms; hushed = silenced(rec); } // asks Android: once a second
                say(watch.read(buf, n, ms, hushed));
                if (enc == null) { // 16 kHz PCM (type 4, no flag byte)
                    byte[] f = new byte[9 + n];
                    f[8] = 4;
                    System.arraycopy(buf, 0, f, 9, n);
                    say(watch.sent(sink.frame(f), sink.up()));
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
                        say(watch.sent(sink.frame(f), sink.up()));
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

    /** A line about the mic for the event log (MicWatch says each at most once); null says nothing. */
    private void say(String line) { if (line != null) DebugLog.add(app, DebugLog.EVENT, "Your mic: " + line); }

    /** Android 10+: is Android handing this recording only silence (another app has the mic, a call)? */
    private static boolean silenced(AudioRecord rec) {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            android.media.AudioRecordingConfiguration c = rec.getActiveRecordingConfiguration();
            return c != null && c.isClientSilenced();
        } catch (Exception e) {
            return false;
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

    /** The camera goes through the turn (a phone or tablet): your own picture of yourself can be shown. */
    boolean turned() { return turn != null; }

    /**
     * Your own picture of yourself, mirrored, drawn into st (w x h px); null stops it. Kept for the camera coming on
     * again. done runs once nothing draws into the previous one any more (any thread).
     */
    synchronized void preview(android.graphics.SurfaceTexture st, int w, int h, Runnable done) {
        previewSt = st;
        previewW = w;
        previewH = h;
        CameraTurn t = turn;
        if (t != null) t.setPreview(st, w, h, done);
        else if (done != null) done.run();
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
        if (turned) {
            Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION), facing = ch.get(CameraCharacteristics.LENS_FACING);
            turn = CameraTurn.start(h2, app, vin, w, h, so == null ? 0 : so, facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT,
                    () -> { if (venc == enc) try { drain.run(); } catch (Exception ignored) { } }, this::failCamera);
            if (previewSt != null) turn.setPreview(previewSt, previewW, previewH, null);
        }
        final Surface target = turned ? turn.input() : vin; // what the camera draws into
        final Range<Integer> fps = lowFps(ch);
        cm.openCamera(id, new CameraDevice.StateCallback() {
            @Override public void onOpened(CameraDevice c) {
                if (!camOn || venc != enc) { c.close(); return; } // switched off while it opened
                camera = c;
                try {
                    c.createCaptureSession(Collections.singletonList(target), new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            try {
                                CaptureRequest.Builder b = c.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                                b.addTarget(target);
                                if (fps != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps);
                                s.setRepeatingRequest(b.build(), null, h2);
                            } catch (Exception e) { failCamera(e); }
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) { failCamera(null); }
                    }, h2);
                } catch (Exception e) { failCamera(e); }
            }
            @Override public void onDisconnected(CameraDevice c) { c.close(); failCamera(null); }
            @Override public void onError(CameraDevice c, int error) { c.close(); failCamera(null); }
        }, h2);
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
        synchronized (this) {
            if (!camOn) return;
            camOn = false;
        }
        problem = "The camera stopped" + (e == null ? "" : " (" + e.getClass().getSimpleName() + ")");
        DebugLog.add(app, DebugLog.EVENT, "Your camera: " + problem);
        closeCamera();
        sink.state("video", false);
    }

    private void closeCamera() {
        CameraTurn tn = turn;
        turn = null;
        if (tn != null) tn.release(); // stops drawing now; its graphics go on the camera thread, before it ends
        CameraDevice c = camera;
        camera = null;
        if (c != null) try { c.close(); } catch (Exception ignored) { }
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
