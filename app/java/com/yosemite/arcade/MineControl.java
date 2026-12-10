package com.yosemite.arcade;

import android.Manifest;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.TextureView;

import org.json.JSONObject;

/**
 * Your mic and camera in a game's room, for whichever screen plays it (the controller screen, PadActivity; the game
 * screen): the LocalMedia, your own picture among the room's camera tiles ("You"), Android's questions and the
 * switches. Made once the game's room is in; the screen gives it where frames go (Room), how it shows things (Screen)
 * and the room's tiles. Main thread unless said.
 *
 * Mic and camera start as you left them (Store, MediaStart: a phone on until turned off, a TV off until turned on;
 * a phone's mic by the TV off until turned on there, echoes), never while you have stepped away (start waits until
 * back), and not while Android's question is open (it covers the bar that would show them on).
 */
final class MineControl {

    /** Request codes of Android's questions: the mic or the camera switched on (START_ASK is LocalMedia's). */
    static final int ASK_MIC = 41, ASK_CAM = 42;

    /** Where your frames go: the game's room connection. Any thread. */
    interface Room {
        /** One frame; false when it couldn't go. */
        boolean send(byte[] frame);
        /** The room is connected now. */
        boolean up();
        /** A room action (the mic's and camera's state). */
        void action(JSONObject a);
    }

    /** The screen this plays on. Main thread. */
    interface Screen {
        /** A short notice to the player. */
        void notice(String text);
        /** What runs changed (a switch, one that went off by itself, back from away): the switches and the bar show it. */
        void changed();
        /** Mic and camera started as you left them: the once-a-game notice that they are on, and the bar. */
        void started();
        /** The player is away from the game now (a phone's wait): nothing starts. */
        boolean away();
        /** The game is over here: nothing more is said or started. */
        boolean over();
    }

    private final Activity a;
    private final Screen screen;
    private final java.util.function.BooleanSupplier echoes; // a phone's mic by the TV (it would carry the TV's sound)
    private final RoomMedia tiles;
    private final LocalMedia media;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextureView selfPic; // your own picture among the tiles now (null: none)
    private boolean waits;       // the room came in while away: they start once the player is back

    MineControl(Activity a, final Room room, Screen screen, java.util.function.BooleanSupplier echoes, RoomMedia tiles) {
        this.a = a;
        this.screen = screen;
        this.echoes = echoes;
        this.tiles = tiles;
        media = new LocalMedia(a, new LocalMedia.Sink() {
            @Override public boolean frame(byte[] f) { return room.send(f); }
            @Override public boolean up() { return room.up(); }
            @Override public void state(String kind, boolean on) {
                try { room.action(new JSONObject().put("action", kind + "_state").put("state", on ? 1 : 0)); } catch (Exception ignored) { }
                if ("video".equals(kind)) main.post(() -> selfView(on)); // you see yourself, a phone or a TV with a webcam
                // every way a mic or camera goes on or off (a switch, a camera that stopped, coming back from away):
                // the switches and the bar show what really runs now
                main.post(() -> { if (!screen.over()) screen.changed(); });
            }
            @Override public void selfChanged() { main.post(() -> selfView(on(true))); }
            @Override public void camStopped(String why, boolean ran) { main.post(() -> wentOff(why)); } // (a failed start is remembered off already)
            @Override public void micStopped(String why) { main.post(() -> wentOff(why)); }
        });
    }

    /** The microphone or camera switch as it is now (cam: the camera). Any thread. */
    boolean on(boolean cam) { return cam ? media.camOn() : media.micOn(); }

    /** A friend asked for a full picture of your camera. Any thread. */
    void keyframe() { media.keyframe(); }

    /** The room connection came back: says our state again. Any thread. */
    void announce() { media.announce(); }

    /**
     * The room is in: mic and camera start as you left them. Away, they wait until back; a phone that was never asked
     * asks Android first, and nothing starts until it answers (asked).
     */
    void start() {
        if (screen.away()) { waits = true; return; }
        String[] ask = LocalMedia.startAsk(a, echoes.getAsBoolean());
        if (ask.length > 0) { a.requestPermissions(ask, LocalMedia.START_ASK); return; } // (both start once answered)
        begin();
    }

    /** Your mic and camera as you left them (what is already on stays), then the screen says so (Screen.started). */
    private void begin() {
        if (!media.micOn()) { // the event log says why it starts off
            String micWhy = LocalMedia.micOff(a, echoes.getAsBoolean());
            DebugLog.add(a, DebugLog.EVENT, "Your mic: " + (micWhy == null ? "on at the start" : "off (" + micWhy + ")"));
            if (micWhy == null) media.setMic(true);
        }
        if (!media.camOn() && new Store(a).sendCam() && LocalMedia.allowed(a, Manifest.permission.CAMERA)) media.setCam(true);
        screen.started();
    }

    /** The player switched the mic or the camera (cam); Android is asked first when it doesn't allow it yet. */
    void toggle(boolean cam) {
        boolean on = !on(cam);
        String perm = cam ? Manifest.permission.CAMERA : Manifest.permission.RECORD_AUDIO;
        if (on && !LocalMedia.allowed(a, perm)) {
            a.requestPermissions(new String[]{perm}, cam ? ASK_CAM : ASK_MIC);
            return;
        }
        set(cam, on);
    }

    /** The mic or camera switched to on: remembered (Store.chose), said, and shown. */
    private void set(boolean cam, boolean on) {
        boolean ok = cam ? media.setCam(on) : media.setMic(on);
        new Store(a).chose(cam, on, ok, echoes.getAsBoolean());
        if (on && !ok) screen.notice(media.problem);
        else if (on) screen.notice(cam ? "Your camera is on: the others see you" : "Your mic is on: the others hear you");
        screen.changed();
        DebugLog.add(a, DebugLog.EVENT, (cam ? "Your camera " : "Your mic ") + (on && ok ? "on" : "off"));
    }

    /**
     * Android answered one of this one's questions (START_ASK, ASK_MIC, ASK_CAM): what it allowed starts; a refusal at
     * the start stays off quietly (and is remembered); a switch refused says why it matters. False: not this one's.
     */
    boolean answered(int code, String[] permissions, int[] results) {
        if (code == LocalMedia.START_ASK) {
            LocalMedia.startAsked(a, permissions, results);
            if (!screen.over()) begin();
            return true;
        }
        if (code != ASK_MIC && code != ASK_CAM) return false;
        boolean granted = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        // the game ended while Android asked: nothing starts over its end card, and nothing is remembered for it
        if (screen.over()) return true;
        if (granted) set(code == ASK_CAM, true);
        else screen.notice("Without that, the others can't " + (code == ASK_CAM ? "see" : "hear") + " you");
        return true;
    }

    /**
     * Android answered a question of a screen whose MineControl may be gone already (the game ended while it asked):
     * m's answered; without one, a refusal at the start is still remembered. False: not one of these questions.
     */
    static boolean answered(MineControl m, Activity a, int code, String[] permissions, int[] results) {
        if (m != null) return m.answered(code, permissions, results);
        if (code == LocalMedia.START_ASK) LocalMedia.startAsked(a, permissions, results);
        return code == LocalMedia.START_ASK || code == ASK_MIC || code == ASK_CAM;
    }

    /** The player stepped away: mic and camera off for now (the others see them off); the switches stay as they are. */
    void away() { media.pause(); }

    /** Back: what away turned off comes on again, or, when the room came in meanwhile, they start now. */
    void back() {
        if (waits) {
            waits = false;
            if (!screen.over()) start();
        } else if (media.resume()) screen.changed();
    }

    /** For good (the game is over here): mic and camera off, "You" gone. */
    void stop() {
        waits = false;
        media.stop();
        selfPic = null; // (the tiles go with the room's RoomMedia)
    }

    /** Your mic or camera went off by itself: you are told why, and the switches say Off. */
    private void wentOff(String why) {
        if (screen.over()) return;
        screen.notice(why);
        screen.changed();
    }

    /**
     * While your camera is on (a phone, a TV with a USB webcam) your own picture shows first among the camera tiles,
     * mirrored, labelled "You"; never sent anywhere (LocalMedia.selfPicture draws it).
     */
    private void selfView(boolean on) {
        if (tiles == null) return;
        boolean want = on && media.camOn() && media.canPreview() && !screen.over();
        if (want == (selfPic != null)) return;
        if (!want) {
            selfPic = null;
            tiles.self(null); // its view goes (the camera's own capture stays as it is: LocalMedia.selfPicture)
            return;
        }
        selfPic = media.selfPicture(a, x -> selfPic == x);
        tiles.self(selfPic);
    }
}
