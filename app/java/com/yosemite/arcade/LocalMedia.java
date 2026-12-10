package com.yosemite.arcade;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraManager;

/**
 * This device's own microphone and camera, sent to the people it plays with. Phones with Yosemite Arcade installed (and a
 * TV with a USB microphone or webcam) talk and show themselves without any web page: an installed app may use them
 * directly, where a browser page needs https.
 * Frames are the stream server room's format, the same as the phone page's ([8 bytes id the server stamps][type]
 * [flag][data]): voice = type 2, Opus 48 kHz mono (type 4 = 16 kHz 16-bit PCM where Android has no Opus encoder,
 * before Android 10); camera = type 1, VP8, flag 1 on full pictures (one every 2 s and whenever someone new asks).
 * RoomMedia on the TVs and the phone page play these. The sink decides where they go (the game's room).
 *
 * This is the screens' one face for it: what the device has and may use, and Android's question as a game starts
 * (statics); the two switches, stepping away and back. The work is done by MicSend (the microphone), CameraSend (the
 * camera on its own thread, following CameraState) and SelfView (your own picture, "You").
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
        default void camStopped(String why, boolean ran) { }
        /**
         * The same for the mic: it stopped by itself and is off now (the switch too; a failed start is already
         * remembered as off). why: in a player's words. Main thread, after whatever switched it on has finished
         * (its "Your mic is on" is said before this).
         */
        default void micStopped(String why) { }
    }

    private final Context app;
    private final Sink sink;
    private final MicSend mic;
    private final CameraSend cam;
    private final SelfView self;
    volatile String problem = ""; // why the last start failed, for a notice

    LocalMedia(Context c, Sink sink) {
        this.app = c.getApplicationContext();
        this.sink = sink;
        this.self = new SelfView(app, Device.tv(c));
        this.mic = new MicSend(app, this, sink);
        this.cam = new CameraSend(app, this, sink, self);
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
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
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

    boolean micOn() { return mic.on(); }
    boolean camOn() { return cam.on(); }

    /** Says our state again (the room connection came back). */
    void announce() {
        if (mic.on()) sink.state("audio", true);
        if (cam.on() && cam.live()) { sink.state("video", true); cam.keyframe(); } // (still starting: its first picture says so)
    }

    /** For good: mic and camera off; the camera's thread ends once the camera is closed. */
    void stop() {
        stopped = true;
        setMic(false);
        setCam(false);
        synchronized (this) { pausedMic = pausedCam = false; }
        cam.stop();
    }

    /** stop() ran: the mic never opens again for this game (the camera has the same in CameraState). */
    private volatile boolean stopped;

    /** Mic and camera that were on when the player stepped away, to come back on with them. */
    private boolean pausedMic, pausedCam;

    /**
     * The player stepped away from the game (a phone's 5-minute wait): mic and camera off for now, the others see
     * them off; the saved switches stay as they are (Android blocks both in the background anyway).
     */
    synchronized void pause() {
        pausedMic |= mic.on();
        pausedCam |= cam.on();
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

    /** true: the microphone is on (or was already), or off as asked (MicSend). */
    boolean setMic(boolean on) { return !(on && stopped) && mic.set(on); }

    /**
     * true: the camera is starting (or on), or off as asked. Returns at once, any thread: the camera opens and closes on
     * its own thread, which follows the latest wish however quickly it changes (CameraSend, CameraState). One that
     * fails to start turns the switch off again later (Sink.state).
     */
    boolean setCam(boolean on) { return cam.set(on); }

    /** A full picture now (someone new joined or asked); at most twice a second. */
    void keyframe() { cam.keyframe(); }

    /**
     * A game's camera is open, being opened or still closing (its game may have gone already): the party call's own
     * camera waits for it as a game's does (PartyCall.media). Any thread.
     */
    static boolean cameraBusy() { return CameraSend.busy(); }

    /**
     * Your own picture of yourself can be shown: drawn by the turn (a phone or tablet, CameraTurn.use), or else by the plain camera
     * as a second picture beside the encoder's, unless that camera refused it. The plain camera only on a TV (a USB
     * webcam, upright as it comes): a phone's plain camera sends you sideways (the encoder ignores Android's turn, which
     * is why CameraTurn exists), so a "You" the right way up would say all is well while the others see you turned.
     * Either only once the camera's first picture came (Sink.selfChanged says when): never a black "You" for a camera
     * that sends nothing.
     */
    boolean canPreview() { return cam.live() && cam.on() && self.ready(); }

    /** The turn's picture of yourself drawn into st (SelfView.preview). */
    void preview(android.graphics.SurfaceTexture st, int w, int h, Runnable done) { self.preview(st, w, h, done); }

    /** Your own picture of yourself as a tile's view, drawn while current says it is the one shown (SelfView.picture). Main thread. */
    android.view.TextureView selfPicture(Context c, java.util.function.Predicate<android.view.View> current) {
        return self.picture(c, current);
    }
}
