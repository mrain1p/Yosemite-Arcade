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
        /**
         * "audio" / "video" on or off: the mic as switched; the camera on once its first picture is out (each start,
         * so again after it was opened once more), off as switched or when it went off by itself. Any thread.
         */
        void state(String kind, boolean on);
        /**
         * Whether your own picture can be shown changed (its first picture came, or it went): ask canPreview() again.
         * Any thread.
         */
        default void selfChanged() { }
        /**
         * The camera stopped by itself and is off now (the switch too): why, in a player's words. ran: it had run since
         * it was last switched on (it stopped later), so this was no failed start. A failed start is already remembered
         * as off (Store.mediaFailed): the sink only tells the player. Any thread.
         */
        default void stopped(String why, boolean ran) { }
        /**
         * The same for the mic: it stopped by itself and is off now (the switch too; a failed start is already
         * remembered as off). why: in a player's words. Main thread, after whatever switched it on has finished
         * (its "Your mic is on" is said before this).
         */
        default void micStopped(String why) { }
    }

    private final Context app;
    private final Sink sink;
    private volatile boolean micOn;
    private volatile Thread micThread; // read by the mic loop itself
    // The camera switch as asked (what the switch shows): set at once by setCam, and off by the camera thread when the
    // camera fails. wish counts the changes (guarded by this). stopped: stop() ran, nothing starts again.
    private volatile boolean camOn;
    private int wish;
    private boolean stopped;
    // The camera's own thread, for the life of this (made at the first start, ended once stop() closed everything):
    // every Camera2 open, configure and close and every encoder start and stop happens there, never on the main thread.
    private HandlerThread camThread; // guarded by this
    private volatile Handler camH;
    // The camera as it runs: camera thread only (venc, turn and the textures are read elsewhere, hence volatile).
    private CameraDevice camera;
    private volatile MediaCodec venc;
    private Surface vin;
    private boolean running, opening; // a start is under way or running; Android is opening the camera for it
    private int gen, startWish;       // which start callbacks belong to (a newer one makes them stale); its wish
    private int saidOnFor = -1;       // the wish the running start last told the others "on" for (CameraSteps.sayOnAgain)
    private long lastReopen;          // when a failure last opened the camera again (uptime ms; guarded by this)
    private volatile boolean ran;     // the camera ran (its pictures came) since it was last switched on
    private volatile boolean live;    // this start's pictures come out of the encoder (from its first one until it closes)
    // This start's watch on its pictures (CameraSteps.picture), camera thread: when the open was asked for, when the
    // capture was (0: not yet), the last encoded picture (0: none yet); uptime ms.
    private long askedAt, configuredAt, lastPicAt;
    private volatile CameraTurn turn; // a phone's camera turned upright on the graphics chip (null: sent as it comes)
    private android.graphics.SurfaceTexture previewSt; // the turn's picture of yourself (null: none; guarded by this)
    private int previewW, previewH;
    private volatile long lastKey;
    // What the camera draws into for the encoder and its frame rates; for your own picture from the plain camera (no
    // turn), its buffer and angle.
    private Surface target;
    private Range<Integer> camFps;
    private int bufW, bufH, sensorDeg; // guarded by this
    private boolean external;          // guarded by this
    private volatile boolean selfRefused; // the plain camera wouldn't draw your own picture as well (not asked again)
    private final boolean plainSelf;      // the plain camera may draw your own picture: a TV (canPreview)
    // Your own picture from the plain camera: made with the camera (pendingSelf), shown once its capture runs (selfTex).
    private volatile SelfTexture pendingSelf, selfTex;
    private SelfTile selfTile; // the tile showing it now (main thread)
    private final Handler main = new Handler(android.os.Looper.getMainLooper());
    volatile String problem = ""; // why the last start failed, for a notice

    LocalMedia(Context c, Sink sink) {
        this.app = c.getApplicationContext();
        this.sink = sink;
        this.plainSelf = Device.tv(c);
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
        if (camOn && live) { sink.state("video", true); keyframe(); } // (still starting: its first picture says so)
    }

    /** For good: mic and camera off; the camera's thread ends once the camera is closed. */
    void stop() {
        setMic(false);
        setCam(false);
        Handler h;
        synchronized (this) {
            pausedMic = pausedCam = false;
            stopped = true;
            h = camH;
        }
        if (h != null) h.post(this::syncCam);
    }

    /** Mic and camera that were on when the player stepped away, to come back on with them. */
    private boolean pausedMic, pausedCam;

    /**
     * The player stepped away from the game (a phone's 5-minute wait): mic and camera off for now, the others see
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

    /** The recorder and Android's clean-up of what it hears (echo, noise, level: null where Android has none). Mic thread. */
    private static final class Rec {
        AudioRecord rec;
        AcousticEchoCanceler aec;
        NoiseSuppressor ns;
        AutomaticGainControl agc;

        void release() {
            if (rec != null) { try { rec.stop(); } catch (Exception ignored) { } rec.release(); }
            if (aec != null) aec.release();
            if (ns != null) ns.release();
            if (agc != null) agc.release();
            rec = null; aec = null; ns = null; agc = null;
        }
    }

    /** Mic thread: the microphone opened and recording (16-bit mono at rate). Throws when Android gives none. */
    private static Rec openRec(int rate, int block) {
        Rec r = new Rec();
        try {
            int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            r.rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, block * 8));
            if (r.rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("no microphone");
            int sid = r.rec.getAudioSessionId();
            // the game and the others' voices come out of this device's speaker: keep them out of what we send
            if (AcousticEchoCanceler.isAvailable()) { r.aec = AcousticEchoCanceler.create(sid); if (r.aec != null) r.aec.setEnabled(true); }
            if (NoiseSuppressor.isAvailable()) { r.ns = NoiseSuppressor.create(sid); if (r.ns != null) r.ns.setEnabled(true); }
            if (AutomaticGainControl.isAvailable()) { r.agc = AutomaticGainControl.create(sid); if (r.agc != null) r.agc.setEnabled(true); }
            r.rec.startRecording();
            return r;
        } catch (RuntimeException e) {
            r.release();
            throw e;
        }
    }

    private void micLoop() {
        Thread me = Thread.currentThread();
        Rec r = null;
        MediaCodec enc = null;
        boolean heard = false; // a read gave sound data: the mic ran, so a failure from now on is no failed start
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
            r = openRec(rate, block);
            DebugLog.add(app, DebugLog.EVENT, "Your mic: sending " + (enc != null ? "Opus" : "PCM 16 kHz")
                    + ", echo cancelling " + (r.aec != null && r.aec.getEnabled() ? "on" : "off"));
            byte[] buf = new byte[block];
            long pts = 0, started = SystemClock.uptimeMillis(), asked = 0;
            boolean hushed = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MicWatch watch = new MicWatch();
            while (micOn && micThread == me) {
                int n = r.rec.read(buf, 0, buf.length);
                long ms = SystemClock.uptimeMillis() - started;
                if (n <= 0) { // an error for good after Android's audio server restarted or took the recording away
                    int next = watch.failed(n == AudioRecord.ERROR_DEAD_OBJECT, ms);
                    if (next == MicWatch.GIVE_UP) throw new IllegalStateException("reading it fails (" + n + ")");
                    if (next == MicWatch.REOPEN) {
                        say("reading it fails (" + n + "): opening the microphone again");
                        r.release();
                        r = openRec(rate, block);
                    } else SystemClock.sleep(5);
                    continue;
                }
                heard = true;
                if (ms - asked >= 1000) { asked = ms; hushed = silenced(r.rec); } // asks Android: once a second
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
            micFailed(me, heard, e);
        } finally {
            if (r != null) r.release();
            if (enc != null) { try { enc.stop(); } catch (Exception ignored) { } enc.release(); }
        }
    }

    /**
     * Mic thread: this start of the mic failed (ran: it had sent sound, so it stopped; else it never started). The
     * switch goes off, the others are told, a failed start is remembered as off (Store.mediaFailed: a TV doesn't try
     * it at every game) and you are told (Sink.micStopped), as the camera does. Both on the main thread, after
     * whatever switched it on: its "on" is never written or said after this. A start switched off meanwhile says nothing.
     */
    private void micFailed(Thread me, final boolean ran, Exception e) {
        String why = (ran ? "stopped" : "didn't start") + " (" + e.getClass().getSimpleName()
                + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ")";
        synchronized (this) {
            if (micThread != me) return; // switched off (or off and on) meanwhile: not this start's to say
            micOn = false;
            micThread = null;
            sink.state("audio", false);
        }
        problem = "The microphone " + why;
        DebugLog.add(app, DebugLog.EVENT, "Your mic: " + why + ": switched off");
        main.post(() -> {
            if (!ran) new Store(app).mediaFailed(false);
            sink.micStopped(ran ? "Your mic stopped. Switch it on to try again." : "Your mic didn't start. Switch it on to try again.");
        });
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

    /**
     * true: the camera is starting (or on), or off as asked. Returns at once, any thread: the camera opens and closes on
     * its own thread, which follows the latest wish however quickly it changes (syncCam). One that fails to start
     * turns the switch off again later (Sink.state).
     */
    synchronized boolean setCam(boolean on) {
        if (on == camOn) return true;
        if (on && stopped) return false;
        if (on && !allowed(app, Manifest.permission.CAMERA)) { problem = "Yosemite Arcade may not use the camera"; return false; }
        camOn = on;
        wish++;
        if (on) { lastReopen = 0; ran = false; } // switched on: a failure may open it again once more, and it hasn't run yet
        Handler h = camH;
        if (h == null && on) {
            camThread = new HandlerThread("arcade-camera");
            camThread.start();
            camH = h = new Handler(camThread.getLooper());
        }
        if (h != null) h.post(this::syncCam);
        if (!on) sink.state("video", false); // (on: once its first picture is out, pictured)
        return true;
    }

    // ---- one camera at a time in the app ----

    /**
     * Every LocalMedia whose camera is open, being opened or being closed now. Each game makes its own LocalMedia and
     * the last game's camera closes on its own thread after that game has gone (6-13 s on an emulator); an open while
     * that close still runs got a camera that never sent a picture. A new open waits until no other one holds a camera
     * (CameraSteps.gate, at most GATE_CAP_MS). Guarded by itself.
     */
    private static final java.util.Set<LocalMedia> HOLDERS = new java.util.HashSet<>();

    /** Camera thread: this one holds a camera now (open, opening or closing), or no longer. */
    private void hold(boolean on) {
        synchronized (HOLDERS) { if (on) HOLDERS.add(this); else HOLDERS.remove(this); }
    }

    /** Camera thread: a close (or an open's late close) is done: this one holds no camera once none is open or opening. */
    private void released() { if (camera == null && !opening) hold(false); }

    /**
     * Camera thread: the gate (CameraSteps.gate) for an open that has waited this long; unless it says WAIT this one
     * holds a camera from now on, in the same step, so two games' opens can never both pass it (each was added only
     * once its encoder and turn were made, hundreds of ms later).
     */
    private int passGate(long waited) {
        synchronized (HOLDERS) {
            int gate = CameraSteps.gate(HOLDERS.size() > (HOLDERS.contains(this) ? 1 : 0), waited);
            if (gate != CameraSteps.WAIT) HOLDERS.add(this);
            return gate;
        }
    }

    /**
     * A game's camera is open, being opened or still closing (its game may have gone already): the party call's own
     * camera waits for it as a game's does (PartyCall.media). Any thread.
     */
    static boolean cameraBusy() {
        synchronized (HOLDERS) { return !HOLDERS.isEmpty(); }
    }

    // Opens Android was asked for and never answered, given up on (giveUp): camera thread. Each is closed when its
    // answer still comes; the thread stays until then, so a camera Android opens late is never left open.
    private int strays;

    private long gateSince; // camera thread: when the open due now began to wait for another one's camera (0: none waits)
    private final Runnable gateCheck = this::syncCam;

    // ---- after a failure: opened again once the camera is free ----

    private String camId;  // camera thread: the camera the last start chose (null: none chosen yet)
    private CameraManager.AvailabilityCallback freeWait; // camera thread: the wait for it to be free again (null: none)
    private Runnable freeCap;                            // its end after AVAILABLE_CAP_MS

    /**
     * Camera thread: the next open waits until Android says the camera id is free again (null: any camera), at most
     * CameraSteps.AVAILABLE_CAP_MS, then it is tried once all the same. After a failure of our own the camera is
     * free at once (Android says so as soon as this asks); after the camera service crashed it comes back only
     * seconds later, and an open right away (12 ms after, as before) only wasted the one more try.
     */
    private void awaitFree(final String id) {
        endFreeWait();
        final long since = SystemClock.uptimeMillis();
        final CameraManager.AvailabilityCallback cb = new CameraManager.AvailabilityCallback() {
            @Override public void onCameraAvailable(String c) {
                if (CameraSteps.freeAgain(id, c)) freed(this, "free again after " + (SystemClock.uptimeMillis() - since) + " ms");
            }
        };
        freeWait = cb;
        freeCap = () -> freed(cb, "not free again after " + CameraSteps.AVAILABLE_CAP_MS / 1000 + " s: trying once more");
        camH.postDelayed(freeCap, CameraSteps.AVAILABLE_CAP_MS);
        try {
            ((CameraManager) app.getSystemService(Context.CAMERA_SERVICE)).registerAvailabilityCallback(cb, camH);
        } catch (Exception e) { // (the camera service is gone right now: the cap tries once more)
            DebugLog.add(app, DebugLog.EVENT, "Your camera: can't ask whether it is free (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Camera thread: the wait cb ended (free, or the cap): the camera as the switch now says. */
    private void freed(CameraManager.AvailabilityCallback cb, String line) {
        if (freeWait != cb) return; // over already
        endFreeWait();
        DebugLog.add(app, DebugLog.EVENT, "Your camera: " + line);
        syncCam();
    }

    /** Camera thread: no wait for the camera to be free any more. */
    private void endFreeWait() {
        CameraManager.AvailabilityCallback cb = freeWait;
        freeWait = null;
        if (freeCap != null) camH.removeCallbacks(freeCap);
        freeCap = null;
        if (cb != null) try { ((CameraManager) app.getSystemService(Context.CAMERA_SERVICE)).unregisterAvailabilityCallback(cb); } catch (Exception ignored) { }
    }

    /** Camera thread: the camera as the switch now says (opened or closed); the thread ends once stopped and closed. */
    private void syncCam() {
        boolean want, quit, again;
        int w;
        synchronized (this) {
            want = camOn && !stopped;
            w = wish;
            // switched off and on before this thread closed it: the start goes on, and says "on" again (the off said off)
            again = CameraSteps.sayOnAgain(want, running, live, saidOnFor, w);
            if (again) {
                saidOnFor = w;
                ran = true;
                sink.state("video", true);
            }
        }
        if (again) {
            DebugLog.add(app, DebugLog.EVENT, "Your camera: switched off and on before it closed: on again");
            sink.selfChanged();
        }
        int step = CameraSteps.next(want, running, opening);
        if (step != CameraSteps.OPEN) gateSince = 0;
        if (step == CameraSteps.OPEN && freeWait != null) {
            // after a failure: opened once Android says the camera is free again (awaitFree calls this again)
        } else if (step == CameraSteps.OPEN) {
            long now = SystemClock.uptimeMillis();
            if (gateSince == 0) gateSince = now;
            int gate = passGate(now - gateSince);
            if (gate == CameraSteps.WAIT) {
                camH.removeCallbacks(gateCheck);
                camH.postDelayed(gateCheck, 100);
            } else {
                long waited = now - gateSince;
                gateSince = 0;
                if (gate == CameraSteps.GO_LATE) DebugLog.add(app, DebugLog.EVENT, "Your camera: the last camera still isn't closed after "
                        + CameraSteps.GATE_CAP_MS / 1000 + " s; opening anyway");
                else if (waited > 0) DebugLog.add(app, DebugLog.EVENT, "Your camera: waited " + waited + " ms for the last camera to close");
                openCamera(w);
            }
        }
        else if (step == CameraSteps.CLOSE) closeCamera();
        synchronized (this) {
            quit = stopped && !running && !opening && strays == 0 && camThread != null;
            if (quit) {
                endFreeWait();
                hold(false); // (nothing open or opening: released already; never left holding others back)
                camThread.quitSafely(); // (what is already posted runs first: the turn's graphics, the drain's end)
                camThread = null;
            }
        }
    }

    /**
     * Your own picture of yourself can be shown: drawn by the turn (a phone or tablet, CameraTurn.use), or else by the plain camera
     * as a second picture beside the encoder's, unless that camera refused it. The plain camera only on a TV (a USB
     * webcam, upright as it comes): a phone's plain camera sends you sideways (the encoder ignores Android's turn, which
     * is why CameraTurn exists), so a "You" the right way up would say all is well while the others see you turned.
     * Either only once the camera's first picture came (Sink.selfChanged says when): never a black "You" for a camera
     * that sends nothing.
     */
    boolean canPreview() { return live && camOn && (turn != null || selfTex != null); }

    /**
     * The turn's picture of yourself, mirrored, drawn into st (w x h px); null stops it. Kept for the camera coming on
     * again. done runs once nothing draws into the previous one any more (any thread). Only the turn draws this way:
     * the plain camera's picture of yourself is a texture of its own (SelfTexture), never a tile's.
     */
    synchronized void preview(android.graphics.SurfaceTexture st, int w, int h, Runnable done) {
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
    android.view.TextureView selfPicture(Context c, final java.util.function.Predicate<android.view.View> current) {
        final android.view.TextureView v = new android.view.TextureView(c);
        final SelfTile tile = new SelfTile(v, current);
        selfTile = tile;
        final android.hardware.display.DisplayManager dm = (android.hardware.display.DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        final android.hardware.display.DisplayManager.DisplayListener turned = new android.hardware.display.DisplayManager.DisplayListener() {
            @Override public void onDisplayChanged(int id) { fit(v); }
            @Override public void onDisplayAdded(int id) { }
            @Override public void onDisplayRemoved(int id) { }
        };
        v.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(android.view.View x) { if (dm != null) dm.registerDisplayListener(turned, main); }
            @Override public void onViewDetachedFromWindow(android.view.View x) { if (dm != null) dm.unregisterDisplayListener(turned); }
        });
        v.setSurfaceTextureListener(tile);
        return v;
    }

    /**
     * One "You" tile's picture. From the turn (a phone): the turn draws into the view's own texture. From the plain
     * camera (a TV): the view shows the camera's own texture instead (SelfTexture), put in place of the one the view
     * made itself whenever it made one (shown again, the window back), and only let go of when the view's goes: the
     * camera's capture never changes for it. Main thread.
     */
    private final class SelfTile implements android.view.TextureView.SurfaceTextureListener {
        final android.view.TextureView v;
        final java.util.function.Predicate<android.view.View> current;
        SelfTexture held; // the camera's texture this view shows (null: its own, blank)

        SelfTile(android.view.TextureView v, java.util.function.Predicate<android.view.View> current) {
            this.v = v;
            this.current = current;
        }

        /** The camera's texture in place of the view's own one (st), when there is one and this tile is the one shown. */
        void bind(android.graphics.SurfaceTexture st) {
            SelfTexture t = selfTex;
            if (t == null || st == t.st || !current.test(v) || !t.take(this)) return;
            SelfTexture was = held;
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

        @Override public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int h) {
            if (plainSelf) bind(st);
            else if (current.test(v)) preview(st, w, h, null);
            fit(v);
        }

        @Override public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int h) {
            if (!plainSelf && current.test(v)) preview(st, w, h, null);
            fit(v);
        }

        @Override public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) {
            if (plainSelf) {
                SelfTexture t = held;
                if (t == null || st != t.st) return true; // the view's own: it lets go of it
                held = null;
                st.setOnFrameAvailableListener(null);
                t.drop(this); // the camera's: kept for the next view while the camera runs
                return false;
            }
            preview(null, 0, 0, st::release); // let go only once nothing draws into it any more
            return false;
        }

        @Override public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) { }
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
    private final class SelfTexture {
        final android.graphics.SurfaceTexture st;
        final Surface surface;
        private final SelfHold hold = new SelfHold();

        /** Throws when this device can't make a texture outside a view. Camera size w x h. */
        SelfTexture(int w, int h) {
            // made apart from any view: on no graphics context yet, so it lets go of the name at once, and a view's
            // takes it up when it shows it (the same on Android 7, which has no constructor for a texture without one)
            st = new android.graphics.SurfaceTexture(0);
            st.detachFromGLContext();
            st.setDefaultBufferSize(w, h); // the camera's own size; the view's transform fits it (fit)
            surface = new Surface(st);
        }

        /** tile shows it from now on; false when another one does, or it is gone. */
        boolean take(SelfTile tile) { return hold.take(tile); }

        /** tile's view no longer shows it. */
        void drop(SelfTile tile) { if (hold.drop(tile)) release(); }

        /** tile's view let go of it itself (it shows a newer one). */
        void gone(SelfTile tile) { hold.gone(tile); }

        /** The camera is closed: nothing draws into it any more. */
        void cameraDone() {
            surface.release();
            if (hold.cameraDone()) release();
        }

        private void release() { main.post(st::release); } // after the view that let go of it is done with it
    }

    /** Main thread: the tile shown takes the camera's newly running picture of yourself. */
    private void showSelfTexture() {
        SelfTile tile = selfTile;
        if (tile == null) return;
        android.graphics.SurfaceTexture st = tile.v.getSurfaceTexture();
        if (st != null && tile.v.isAttachedToWindow()) tile.bind(st);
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
     * Camera thread: a start for wish w. A phone or tablet sends its camera turned the right way up (CameraTurn); if
     * the graphics chip can't, or on a TV (a USB webcam), the camera's picture goes to the encoder as it comes.
     */
    private void openCamera(int w) {
        running = true;
        startWish = w;
        int g = ++gen;
        askedAt = SystemClock.uptimeMillis();
        configuredAt = lastPicAt = 0;
        try {
            if (CameraTurn.use(app)) {
                try {
                    openCamera(g, true);
                    return;
                } catch (Exception e) {
                    DebugLog.add(app, DebugLog.EVENT, "Your camera: turning not available (" + e.getMessage() + ")");
                    letGo();
                    hold(true); // (still this start's: it goes on with the plain camera, no other one slips in)
                }
            }
            openCamera(g, false);
        } catch (Exception e) {
            letGo();
            failCamera(g, e, true);
        }
    }

    @SuppressWarnings("MissingPermission")
    private void openCamera(final int g, boolean turned) throws Exception {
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
        int w = best.getWidth() & ~1, h = best.getHeight() & ~1;

        // turned, the picture sent is always 320 x 240 (CameraTurn cuts and scales into it)
        MediaFormat f = MediaFormat.createVideoFormat("video/x-vnd.on2.vp8", turned ? CameraTurn.W : w, turned ? CameraTurn.H : h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 400_000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, 20);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2); // a full picture every 2 s: someone new sees us quickly
        final MediaCodec enc = MediaCodec.createEncoderByType("video/x-vnd.on2.vp8");
        venc = enc;
        enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        vin = enc.createInputSurface();
        enc.start();

        final Handler h2 = camH;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        // Encoded pictures out to the room; camera thread. false: the encoder broke while still in use (closing it sets
        // venc to null first, on this thread), and the camera is closed and opened again like any other failure.
        final java.util.concurrent.Callable<Boolean> drain = () -> {
            if (venc != enc) return true; // closed: nothing to take out
            try {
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
                        pictured(g);
                    }
                    enc.releaseOutputBuffer(oi, false);
                }
                return true;
            } catch (Exception e) {
                if (venc != enc) return true; // closed meanwhile
                // (posted: this may run inside the turn's own frame; a later start's failCamera ignores this one)
                h2.post(() -> failCamera(g, e, false));
                return false;
            }
        };
        // every 10 ms: the encoder's pictures out, and whether they come at all (watch)
        h2.post(new Runnable() {
            @Override public void run() {
                try {
                    if (venc == enc && drain.call() && watch(g)) h2.postDelayed(this, 10);
                } catch (Exception ignored) { } // (drain catches its own)
            }
        });
        Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION), facing = ch.get(CameraCharacteristics.LENS_FACING);
        if (turned) {
            CameraTurn t = CameraTurn.start(h2, app, vin, w, h, so == null ? 0 : so, facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT,
                    () -> { try { drain.call(); } catch (Exception ignored) { } }, e -> failCamera(g, e, false));
            synchronized (this) { // with preview(), so the newest picture of yourself is the one drawn
                turn = t;
                if (previewSt != null) t.setPreview(previewSt, previewW, previewH, null);
            }
            // (the turn draws "You" once the first picture came: pictured)
        }
        synchronized (this) { // for your own picture from the plain camera (fit)
            bufW = w;
            bufH = h;
            sensorDeg = so == null ? 0 : so;
            this.external = facing != null && Build.VERSION.SDK_INT >= 23 && facing == CameraCharacteristics.LENS_FACING_EXTERNAL;
        }
        if (!turned && plainSelf && !selfRefused) {
            try {
                pendingSelf = new SelfTexture(w, h);
            } catch (Exception e) {
                selfRefused = true;
                DebugLog.add(app, DebugLog.EVENT, "Your camera: no picture of yourself on this device (" + e.getMessage() + ")");
            }
        }
        target = turned ? turn.input() : vin; // what the camera draws into
        camFps = lowFps(ch);
        opening = true;
        hold(true); // (others wait for it: CameraSteps.gate; held since the gate let it through)
        final int[] open = {WAITING}; // this open: waiting for Android, answered, or given up (giveUp)
        try {
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice c) {
                    answered(open);
                    if (g != gen) { c.close(); released(); syncCam(); return; } // switched off while it opened
                    camera = c;
                    configure(g, c, pendingSelf);
                }
                @Override public void onDisconnected(CameraDevice c) { gone(c); }
                @Override public void onError(CameraDevice c, int error) { gone(c); }
                private void gone(CameraDevice c) {
                    answered(open);
                    boolean opened = camera != null;
                    c.close();
                    if (camera == c) camera = null;
                    released();
                    if (g == gen) failCamera(g, null, !opened); else syncCam();
                }
            }, h2);
        } catch (Exception e) {
            opening = false;
            released();
            throw e;
        }
        h2.postDelayed(new Runnable() {
            @Override public void run() { giveUp(open, g, this); }
        }, CameraSteps.OPEN_MS);
    }

    /** An open of the camera: Android hasn't answered it yet, has, or it was given up on (giveUp). */
    private static final int WAITING = 0, ANSWERED = 1, GAVE_UP = 2;

    /** Camera thread: Android's first answer to an open (opened, or failed before it did). */
    private void answered(int[] open) {
        if (open[0] == WAITING) opening = false;     // (another open may be under way since one was given up on)
        else if (open[0] == GAVE_UP) strays--;       // (its late answer: the stale start's path closes the camera)
        open[0] = ANSWERED;
    }

    /**
     * Camera thread, CameraSteps.OPEN_MS after an open was asked for: Android still hasn't answered it (seen after
     * the camera service crashed). While its start is the current one the watch fails it (watch) and this looks
     * again a second later; once the start is over (switched off, or failed), the open is given up on: this camera
     * no longer holds the gate for others (who waited GATE_CAP_MS each time), nothing waits for it to open again,
     * and the thread may end; its answer, if it ever comes, closes it.
     */
    private void giveUp(int[] open, int g, Runnable again) {
        if (open[0] != WAITING) return;
        if (g == gen) { camH.postDelayed(again, 1000); return; }
        open[0] = GAVE_UP;
        strays++;
        opening = false;
        DebugLog.add(app, DebugLog.EVENT, "Your camera: Android never answered its open after " + CameraSteps.OPEN_MS / 1000 + " s: let go");
        released();
        syncCam();
    }

    /**
     * Camera thread: the capture session into the encoder (or the turn) and, from the plain camera on a TV, your own
     * picture too (self), both for the camera's whole life: made once per start, never again for what is shown. A
     * camera that can't draw both goes on without your picture (made once more, at the start only).
     */
    private void configure(final int g, final CameraDevice c, final SelfTexture self) {
        try {
            Surface t = target;
            c.createCaptureSession(self == null ? Collections.singletonList(t) : java.util.Arrays.asList(t, self.surface),
                    new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (g != gen) return; // switched off meanwhile (the camera's closing ends it)
                    try {
                        CaptureRequest.Builder b = c.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        b.addTarget(target);
                        if (self != null) b.addTarget(self.surface);
                        Range<Integer> fps = camFps;
                        if (fps != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps);
                        s.setRepeatingRequest(b.build(), null, camH);
                        configuredAt = SystemClock.uptimeMillis(); // its first picture is due within FIRST_MS (watch)
                    } catch (Exception e) { failCamera(g, e, false); return; }
                    if (self != null) { // your own picture runs: "You" shows it once the first picture came (pictured)
                        selfTex = self;
                        main.post(LocalMedia.this::showSelfTexture);
                    }
                }

                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    if (g != gen) return;
                    if (self == null) { failCamera(g, null, false); return; }
                    // this camera can't draw your own picture as well: it goes on sending as before, without it
                    selfRefused = true;
                    DebugLog.add(app, DebugLog.EVENT, "Your camera: the picture of yourself isn't possible with this camera");
                    pendingSelf = null;
                    self.cameraDone();
                    configure(g, c, null);
                }
            }, camH);
        } catch (Exception e) {
            failCamera(g, e, false);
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

    /**
     * Camera thread: this start's pictures, as CameraSteps.picture sees them; false when none came (or they stopped)
     * and the camera was closed for it, to be opened again like any other failure.
     */
    private boolean watch(int g) {
        int seen = CameraSteps.picture(SystemClock.uptimeMillis(), askedAt, configuredAt, lastPicAt);
        if (seen == CameraSteps.FINE) return true;
        failCamera(g, seen == CameraSteps.NO_MORE ? "no picture for " + CameraSteps.GAP_MS / 1000 + " s"
                : configuredAt > 0 ? "no picture after " + CameraSteps.FIRST_MS / 1000 + " s"
                : "not open after " + CameraSteps.OPEN_MS / 1000 + " s");
        return false;
    }

    /**
     * Camera thread: an encoded picture of start g is out. The first one of a start is when the camera really is on:
     * the others are told (Sink.state) and "You" may show (Sink.selfChanged), and from now on a failure is a camera
     * that stopped, not a failed start.
     */
    private void pictured(int g) {
        if (g != gen) return;
        long now = SystemClock.uptimeMillis();
        boolean first = lastPicAt == 0;
        lastPicAt = now;
        if (!first) return;
        DebugLog.add(app, DebugLog.EVENT, "Your camera: first picture after " + (now - askedAt) + " ms");
        synchronized (this) { // with setCam: a switch-off right now is told after this, never before
            if (!camOn || stopped) return;
            live = ran = true;
            saidOnFor = wish;
            sink.state("video", true);
        }
        sink.selfChanged();
    }

    /** Camera thread: start g failed (e: why, if known; early: before the camera even opened). */
    private void failCamera(int g, Exception e, boolean early) {
        failCamera(g, (early ? "didn't start" : "stopped") + (e == null ? "" : " (" + e.getClass().getSimpleName() + ")"));
    }

    /**
     * Camera thread: start g failed (why: for the event log), whatever failed: its capture session, the camera, the
     * encoder, or no pictures came (watch). It is closed and opened once more, the switch staying on; failing again
     * right after (CameraSteps.REOPEN_GAP_MS), the switch goes off, the others are told, and so are you
     * (Sink.stopped). Switched meanwhile, it follows that wish.
     */
    private void failCamera(int g, String why) {
        if (g != gen) return; // an older start's
        closeCamera();
        int next;
        synchronized (this) {
            long now = SystemClock.uptimeMillis();
            next = CameraSteps.afterFailure(camOn, stopped, wish, startWish, now, lastReopen);
            if (next == CameraSteps.REOPEN) lastReopen = now;
            else if (next == CameraSteps.OFF) {
                camOn = false;
                wish++;
                sink.state("video", false); // under the lock, as setCam: a switch-on right after is told after this
            }
        }
        if (next == CameraSteps.FOLLOW) { camH.post(this::syncCam); return; } // switched meanwhile: as the switch says now
        if (next == CameraSteps.REOPEN) {
            DebugLog.add(app, DebugLog.EVENT, "Your camera: " + why + ": opening again");
            awaitFree(camId); // (still on: it opens again once the camera is free)
            return;
        }
        problem = "Your camera " + why;
        DebugLog.add(app, DebugLog.EVENT, "Your camera: " + why + ": switched off");
        // no picture since switched on: it never started, off until switched on (a phone: for this run only; a TV
        // remembers on only when it started); else it stopped, which is no failed start
        if (!ran) new Store(app).mediaFailed(true);
        sink.stopped(ran ?"Your camera stopped. Switch it on to try again." : "Your camera didn't start. Switch it on to try again.", ran);
        syncCam();
    }

    /** Camera thread: this start is over (its callbacks are stale from now on) and all it held is let go. */
    private void closeCamera() {
        letGo();
        running = false;
        gen++;
        if (live) { // its pictures stopped: "You" goes until the next start's first picture
            live = false;
            sink.selfChanged();
        }
    }

    /** Camera thread: everything the camera held, let go: the turn, the camera, your own picture, the encoder. */
    private void letGo() {
        CameraTurn tn = turn;
        turn = null;
        if (tn != null) tn.release(); // stops drawing now; its graphics go on the camera thread, before it ends
        CameraDevice c = camera;
        camera = null;
        if (c != null) try { c.close(); } catch (Exception ignored) { } // (waits until the camera draws no more)
        released(); // closed: another game's camera may open now (unless Android is still opening this one's)
        // closed: nothing draws into your own picture any more; it goes once no view shows it either
        SelfTexture st = selfTex, ps = pendingSelf;
        selfTex = pendingSelf = null;
        if (st != null) st.cameraDone();
        if (ps != null && ps != st) ps.cameraDone();
        MediaCodec v = venc;
        venc = null;
        if (v != null) { try { v.stop(); } catch (Exception ignored) { } try { v.release(); } catch (Exception ignored) { } }
        Surface s = vin;
        vin = null;
        if (s != null) s.release();
        target = null;
    }
}
