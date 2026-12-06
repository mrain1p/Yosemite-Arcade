package com.yosemite.arcade;

import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.json.JSONObject;

/**
 * The controller on the game screen of a phone or a tablet (never on a TV): the console's face ({@link TouchFace}: the
 * phone pads, played by finger with the phone page's own touch rules).
 *
 * To the game it is one more phone player: it takes a free seat in StreamInput, as a phone on the TV's Wi-Fi does,
 * so seats, extra seats, the party and "who is here" need nothing new. Held upright, and either way up on a near-square
 * window (an open Fold: stacked()), the face sits at the bottom with a small bar (Menu, Hide controller) and the
 * picture above it, cut to the game's own shape (shape()); on a tablet-sized window the face takes at most
 * TouchFace.PAD_SHARE of the height; half folded on its side like a laptop (Hinge), the picture above the fold and the
 * controller below it. Sideways on a phone, the sideways face lies see-through over the picture. A real
 * controller pressed hides it and gives its seat back; a tap on the picture brings it back.
 */
final class StreamTouchPad implements TouchFace.Sink {
    private final StreamActivity a;
    private final TouchFace face;
    private final String fam;
    private final int faceH; // the upright face's height in design px
    private volatile int slot = -1;
    private boolean shown, started;
    private String name = "Phone";
    /** Upright, while the keyboard is up (the chat's field): the pad sits this many px higher, on the keyboard. */
    private int lift;
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener keys = this::keyboard;
    /** A press counts for the delay only when it comes this soon after its finger down (a slide onto a button doesn't). */
    private static final long MATCH_MS = 250;
    private final TouchDelay delay = new TouchDelay();
    /** A folding phone's hinge (Android 11+, a hinge sensor), or null: half folded on its side, the controller below the fold. */
    private final Hinge hinge;

    StreamTouchPad(StreamActivity a, String slug) {
        this.a = a;
        fam = TouchFace.family(a, slug);
        faceH = TouchFace.faceHeight(a, fam);
        face = new TouchFace(a, a.store.debug(), this);
        hinge = Hinge.make(a, a::placePicture);
    }

    /** The pad's layer, to sit over the picture and under everything else on the game screen. */
    View view() { return face.view(); }

    /** The game runs: the controller comes up, unless a real controller is already there. */
    void start() {
        if (started) return;
        started = true;
        // the game screen is full screen, so the keyboard lies over the chat's field: the pad moves up instead
        if (a.root != null) a.root.getViewTreeObserver().addOnGlobalLayoutListener(keys);
        if (a.inFront) resume();
        boolean pad = false;
        for (int s = 0; s < PadBridge.SLOTS && a.pads != null; s++) pad |= a.pads.present(s);
        if (pad) refresh(); else show();
    }

    boolean shown() { return shown; }

    /** The seat the finger controller holds (0-based), or -1: for WHO'S HERE. */
    int slot() { return slot; }

    /** A tap on the picture, or the game menu's "Show controller": the controller back, on a seat of its own. */
    void show() {
        if (shown || !started) return;
        if (!claim()) {
            Overlays.notice(a, a.root, "Every player seat is in use");
            return;
        }
        shown = true;
        refresh();
    }

    /** Hide controller, or a real controller was pressed: gone, and its seat is free again. */
    @Override public void hide() {
        if (!shown) return;
        shown = false;
        face.releaseAll();
        release();
        refresh();
    }

    /**
     * Home on the face: everything held is let go first (as the bar's Menu button does), then the game menu opens
     * (upright, in the controller's place). Main thread.
     */
    private void home() {
        face.releaseAll();
        a.homePressed();
    }

    /** Nothing stays held (the app left the screen, the player stepped away); the seat is kept. Main thread. */
    void releaseAll() {
        face.releaseAll();
    }

    /** A real controller was used: it plays, the finger controller steps aside. */
    void controllerUsed() {
        if (shown) hide();
    }

    /** The stream connected again (a new StreamInput): our seat comes along, as the phones' do. */
    void reconnected(StreamInput in) {
        int s = slot;
        if (s >= 0 && in != null) in.externalConnect(s, name);
    }

    /** The game screen is in front again: the hinge is listened to (only while the game shows). Main thread. */
    void resume() {
        if (hinge != null && started) hinge.resume();
    }

    /** The game screen went behind (a 2-minute wait, split screen, the notification shade): the hinge isn't listened to. */
    void pause() {
        if (hinge != null) hinge.pause();
    }

    /** The game screen ends: the seat goes, the page goes. */
    void stop() {
        pause();
        release();
        shown = false;
        if (a.root != null) a.root.getViewTreeObserver().removeOnGlobalLayoutListener(keys);
        face.destroy();
    }

    /**
     * The face goes under the picture (the upright face) rather than see-through over it: upright, and either way up
     * on a near-square window (an open Fold), where sideways would leave the picture too little room beside it.
     */
    boolean stacked(int w, int h) {
        return h > w || Device.nearSquare(w, h) || folded();
    }

    /** Half folded on its side like a laptop (Hinge): the controller takes the half below the fold. */
    private boolean folded() {
        return hinge != null && hinge.flat();
    }

    /** Stacked and shown: the room the bar and the face take at the bottom, in px (0 when nothing is under the picture). */
    int height(int w, int h) {
        if (!visible() || !stacked(w, h)) return 0;
        if (folded()) return h - h / 2; // the bottom half: the picture right above the fold (the face fits it)
        return TouchFace.stackedHeight(a.getResources().getDisplayMetrics().density, w, h, faceH, Device.tablet(a));
    }

    /** Upright: the room the bar and the face take at the bottom when shown, in px, shown or not (the upright game menu's height). */
    int room(int w, int h) {
        return TouchFace.stackedHeight(a.getResources().getDisplayMetrics().density, Math.min(w, h), h, faceH, Device.tablet(a));
    }

    /** The keyboard came or went: stacked, the pad rides on top of it (the picture behind may be covered meanwhile). */
    private void keyboard() {
        View r = a.root;
        if (r == null) return;
        int k = shown && stacked(r.getWidth(), r.getHeight()) ? Device.keyboardHeight(r) : 0;
        if (k == lift) return;
        lift = k;
        refresh();
    }

    private boolean visible() {
        return shown && a.playing && !a.ending && a.panel == null && (a.launch == null || a.launch.getVisibility() != View.VISIBLE);
    }

    /** Main thread: the face that fits the way the phone is held, shown or not, and where. */
    void refresh() {
        int w = a.root.getWidth(), h = a.root.getHeight();
        boolean on = visible() && w > 0 && h > 0;
        View web = face.view();
        if (on) {
            boolean tall = stacked(w, h); // the upright face, under the picture
            ViewGroup.LayoutParams old = web.getLayoutParams();
            int ph = tall ? height(w, h) : ViewGroup.LayoutParams.MATCH_PARENT, up = tall ? lift : 0;
            if (!(old instanceof FrameLayout.LayoutParams) || old.height != ph || ((FrameLayout.LayoutParams) old).bottomMargin != up) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ph, Gravity.BOTTOM);
                lp.bottomMargin = up;
                web.setLayoutParams(lp);
            }
            load(tall);
        } else face.releaseAll();
        int v = on ? View.VISIBLE : View.GONE;
        if (web.getVisibility() != v) web.setVisibility(v);
    }

    private void load(boolean tall) {
        if (!face.ready()) return;
        try {
            JSONObject o = new JSONObject().put("tall", tall).put("max", TouchFace.MAX).put("name", label())
                    .put("mic", LocalMedia.hasMic(a)).put("cam", LocalMedia.hasCamera(a));
            if (face.load(fam, tall, o)) media();
        } catch (Exception e) {
            DebugLog.add(a, DebugLog.ERROR, "Touch controller: couldn't load " + fam + " (" + e + ")");
        }
    }

    /** Mic or camera went on or off (here or from the game menu): the bar shows it. Main thread. */
    void media() {
        face.media(a.mineOn(false), a.mineOn(true));
    }

    private String label() {
        int s = slot;
        return s < 0 ? "" : "Player " + a.seatOf(s);
    }

    /** A seat of our own: player 1 when no controller has it, else the first free one (as a phone gets). */
    private boolean claim() {
        StreamInput in = a.input;
        if (in == null) return false;
        if (slot >= 0) return true;
        String me = Hangout.me();
        name = me == null || me.isEmpty() ? "Phone" : me;
        int seats = in.roomForOne() ? in.seats() : 0;
        for (int s = 0; s < seats; s++) {
            if ((a.pads == null || !a.pads.present(s)) && !in.isExternal(s) && !a.party.guestHeld.contains(s + 1)) {
                slot = s;
                in.externalConnect(s, name);
                DebugLog.add(a, DebugLog.EVENT, "Touch controller: player " + a.seatOf(s) + " (" + fam + ")");
                face.reload(); // the bar says the player number
                return true;
            }
        }
        return false;
    }

    private void release() {
        int s = slot;
        slot = -1;
        StreamInput in = a.input;
        if (s >= 0 && in != null) in.externalGone(s);
    }

    // ---- the picture's shape ------------------------------------------------------------------------------

    /**
     * The game's own picture inside the stream: {its width over its height, top and bottom of the part shown (0..1)}.
     * The stream is a 16:9 desktop with the game in the middle and black bars beside it; upright, only the game is
     * shown, full width. DS and 3DS upright show their top screen only (Michael's call); sideways both screens.
     * Consoles not listed are taken as 4:3; the wide ones as 16:9 (nothing cut).
     */
    static float[] shape(String slug, boolean upright) {
        if (slug == null) slug = "";
        switch (slug) {
            case "nds": case "nintendo-ds-lite": case "nintendo-dsi": case "nintendo-dsi-xl":
                return new float[]{256 / 384f, 0f, upright ? 0.5f : 1f};
            case "3ds": case "new-nintendo-3ds":
                return new float[]{400 / 480f, 0f, upright ? 0.5f : 1f};
            case "gb": case "gbc": case "game-boy-pocket": case "game-boy-light": case "gamegear":
                return new float[]{10 / 9f, 0f, 1f};
            case "gba": case "game-boy-adavance-sp": case "game-boy-micro": case "pokemon-mini":
                return new float[]{3 / 2f, 0f, 1f};
            case "lynx": case "atari-lynx-mkii": return new float[]{160 / 102f, 0f, 1f};
            case "wonderswan": case "wonderswan-color": case "swancrystal":
            case "pocket-challenge-v2": case "benesse-pocket-challenge-v2": return new float[]{224 / 144f, 0f, 1f};
            case "neo-geo-pocket": case "neo-geo-pocket-color": return new float[]{160 / 152f, 0f, 1f};
            case "virtualboy": return new float[]{384 / 224f, 0f, 1f};
            case "supervision": return new float[]{1f, 0f, 1f};
            case "vectrex": return new float[]{5 / 6f, 0f, 1f};
            // wider than 4:3 as the seats draw them (measured on the stream's picture, 2026-12-05)
            case "atari-st": return new float[]{16 / 10f, 0f, 1f};
            case "fairchild-channel-f": return new float[]{51 / 32f, 0f, 1f};
            case "intellivision": return new float[]{11 / 7f, 0f, 1f};
            case "sega-pico": return new float[]{10 / 7f, 0f, 1f};
            // with the seat's top/bottom border on (2026-12-06) the game is drawn 1316 of the 1920 wide
            case "sg1000": return new float[]{1316 / 1080f, 0f, 1f};
            case "ps3": case "ps4": case "switch": case "wii": case "wiiu": case "xbox360": case "psp":
            case "": return new float[]{16 / 9f, 0f, 1f};
            default: return new float[]{4 / 3f, 0f, 1f};
        }
    }

    // ---- from the face (TouchFace.Sink): presses on the page's thread, the rest on the main thread --------

    @Override public void button(int i, float v) {
        if (i == 16) { if (v > 0 && slot >= 0) a.main.post(this::home); return; } // Home: the app's, never the game's
        StreamInput in = a.input; int s = slot; if (in != null && s >= 0) in.externalInput(s, true, i, v, measure(v));
    }
    @Override public void axis(int i, float v) { StreamInput in = a.input; int s = slot; if (in != null && s >= 0) in.externalInput(s, false, i, v, measure(v)); }
    @Override public void key(String key, boolean down) { StreamInput in = a.input; if (in != null && slot >= 0) in.key(key, down); }
    @Override public void mouse(int dx, int dy) {
        StreamInput in = a.input;
        if (in != null && slot >= 0) in.mouse(Math.max(-200, Math.min(200, dx)), Math.max(-200, Math.min(200, dy)));
    }
    @Override public void mouseButtons(int mask) { StreamInput in = a.input; if (in != null && slot >= 0) in.mouseButtons(mask & 7); }
    @Override public void menu() { a.openMenu(); }
    @Override public void mic() { a.toggleMine(false, null); }
    @Override public void cam() { a.toggleMine(true, null); }
    @Override public String chat() {
        try { return new JSONObject().put("to", a.chatTo() == null ? JSONObject.NULL : a.chatTo()).put("lines", new org.json.JSONArray(a.chatLines())).toString(); }
        catch (Exception e) { return "{}"; }
    }
    @Override public void say(String text) { a.chatSay(text); }
    @Override public void ready() { refresh(); }

    // ---- the press delay --------------------------------------------------------------------------------

    /**
     * The first press value after a finger down on the face (within MATCH_MS): measured to the moment its message
     * goes out (TouchDelay), and the down is used up. Null otherwise (nothing is measured). The page's thread.
     */
    private SelkiesSocket.Sent measure(float v) {
        long seen = face.seenAt, down = face.downAt;
        if (v == 0f || seen == 0 || android.os.SystemClock.uptimeMillis() - seen > MATCH_MS) return null;
        face.seenAt = 0;
        return at -> {
            if (delay.add(seen - down, at - seen) && a.store.debug()) {
                String line = delay.batchLine();
                a.main.post(() -> DebugLog.add(a, DebugLog.EVENT, line));
            }
        };
    }

    /** For the session's summary line: "" when nothing was pressed. */
    String delaySummary() { return delay.summary(); }

    // ---- the game's rumble ------------------------------------------------------------------------------

    /**
     * The game's rumble ("rumble," on the stream, for this controller's seat): strong and weak motors 0..1 for ms.
     * Both 0 stops it. At most 400 ms at a time, as on the phone page. Main thread.
     */
    @SuppressWarnings("deprecation")
    void rumble(float strong, float weak, int ms) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) a.getSystemService(android.content.Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (strong <= 0f && weak <= 0f || ms <= 0) {
                face.rumbleUntil = 0;
                v.cancel();
                return;
            }
            ms = Math.min(400, ms);
            face.rumbleUntil = android.os.SystemClock.uptimeMillis() + ms; // (the face's press buzzes wait meanwhile)
            if (Build.VERSION.SDK_INT >= 26) {
                int amp = v.hasAmplitudeControl() ? rumbleAmplitude(strong, weak) : android.os.VibrationEffect.DEFAULT_AMPLITUDE;
                v.vibrate(android.os.VibrationEffect.createOneShot(ms, amp));
            } else v.vibrate(ms);
        } catch (Exception ignored) { }
    }

    /** One motor here: the strong motor counts fully, the weak one a little over half. 1..255. */
    static int rumbleAmplitude(float strong, float weak) {
        float s = Math.max(strong, weak * 0.6f);
        return Math.max(1, Math.min(255, Math.round(255 * s)));
    }
}
