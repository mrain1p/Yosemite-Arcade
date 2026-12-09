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
 * window (an open Fold: stacked()), the picture sits at the top, cut to the game's own shape (shape()), and the face
 * at the bottom with a small bar (bar(): Menu; Chat, Mic and Camera when someone is there; the player and the time);
 * friends' cameras take the room between. The bar's Chat opens a sheet in the face's place, sized for the keyboard
 * (sheet()); while the upright game menu is open the bar stays, on top of the menu's sheet (barOnly). On an open Fold or a
 * tablet the face shrinks to leave the picture the full width (TouchFace.stackedScale); half folded on its side like
 * a laptop (Hinge), the picture above the fold and the controller below it. Sideways on a phone, the sideways face
 * lies see-through over the picture. A real
 * controller pressed hides it and gives its seat back; a tap on the picture brings it back.
 *
 * DS and 3DS: the bar's Touch (off by default, kept per console family) shows both screens upright too and lays a
 * see-through zone over the lower screen on the picture: a finger there is the seat's mouse at that point (touchScreen,
 * desk). Host only: a guest doesn't hold the seat's keyboard and mouse.
 */
final class StreamTouchPad implements TouchFace.Sink {
    private final StreamActivity a;
    private final TouchFace face;
    private final String consoleFam; // the console's own face (its touch screen choice and keys go by it)
    private String fam; // the face shown: the console's, or the default pad (Store.padPlain)
    /** The console's touch screen inside the game's picture (touchScreen), or null: no Touch. */
    private final float[] screen;
    /** Touch is on (Store.gameTouch): the lower screen is touched by finger. */
    private boolean touchOn;
    /** Over the lower screen on the picture while Touch is on, or null (no touch screen). */
    private final View zone;
    /** The game inside the stream's picture {left, top, right, bottom} (0..1), as the zone was last placed. */
    private float[] zoneGame;
    /** The finger on the zone (its pointer id, -1 none), where it was sent (the seat's pixels), when it went down. */
    private int finger = -1, fx = -1, fy = -1;
    private long fingerAt;
    /** A tap's release waiting for the shortest press a game sees (TAP_MS), or null. */
    private Runnable upLater;
    /** A tap is held at least this long, or a game reading the pointer once a frame can miss it (as for buttons). */
    private static final long TAP_MS = 80;
    private int faceH; // the upright face's height in design px
    private volatile int slot = -1;
    private boolean shown, started;
    private String name = "Phone";
    /** The keyboard's height on this device in px (Store.padKeyboard, a usual one before it was seen): the chat's quick pad is as tall. */
    private int kb;
    /** Lines not read yet (PhoneNotes): the count on the bar's Chat. */
    private int unread;
    /** Stacked: where the game's picture ends, px from the top of the screen (placePicture); 0 = not placed yet. */
    private int foot;
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener keys = this::keyboard;
    /** A press counts for the delay only when it comes this soon after its finger down (a slide onto a button doesn't). */
    private static final long MATCH_MS = 250;
    private final TouchDelay delay = new TouchDelay();
    /** A folding phone's hinge (Android 11+, a hinge sensor), or null: half folded on its side, the controller below the fold. */
    private final Hinge hinge;

    StreamTouchPad(StreamActivity a, String slug) {
        this.a = a;
        consoleFam = TouchFace.family(a, slug);
        fam = TouchFace.shown(a.store, consoleFam);
        faceH = TouchFace.faceHeight(a, fam);
        face = new TouchFace(a, a.store.debug(), this);
        hinge = Hinge.make(a, a::placePicture);
        screen = touchScreen(slug);
        touchOn = screen != null && a.store.gameTouch(consoleFam);
        kb = Math.round((a.store.padKeyboard() > 0 ? a.store.padKeyboard() : TouchFace.KEYBOARD_DP) * a.getResources().getDisplayMetrics().density);
        face.buzz = a.store.padBuzz();
        if (screen != null) {
            zone = new View(a);
            zone.setVisibility(View.GONE);
            zone.setOnTouchListener(this::onZone);
        } else zone = null;
    }

    /** The pad's layer, to sit over the picture and under everything else on the game screen. */
    View view() { return face.view(); }

    /** The lower screen's touch zone, to sit right over the pad's layer; null for a console without a touch screen. */
    View zone() { return zone; }

    /** The game runs: the controller comes up, unless a real controller is already there. */
    void start() {
        if (started) return;
        started = true;
        // the keyboard lies over the game screen (from Android 11 it never moves the window), over the chat's quick
        // pad, which is as tall: its real height is learned when it shows
        if (a.root != null) a.root.getViewTreeObserver().addOnGlobalLayoutListener(keys);
        a.main.postDelayed(tick, 1000);
        if (a.inFront) resume();
        boolean pad = false;
        for (int s = 0; s < PadBridge.SLOTS && a.pads != null; s++) pad |= a.pads.present(s);
        if (pad) refresh(); else show();
    }

    boolean shown() { return shown; }

    /** The bar's chat is open over the controller, on screen: Back closes it before anything else. Main thread. */
    boolean chatOpen() { return visible() && face.chatOpen(); }

    /** Closes the bar's chat (Back while it is open). Main thread. */
    void closeChat() { face.closeChat(); }

    /** Opens the bar's chat (a tap on a message's strip, PhoneNotes). Main thread. */
    void openChat() { if (visible()) face.openChat(); }

    /** Unread lines: a count on the bar's Chat button. Main thread. */
    void unread(int n) {
        unread = Math.max(0, n);
        bar();
    }

    /**
     * Sideways with the face shown: where the bar ends on the right, px from the screen's left; 0 when it isn't there;
     * -1 while it is there but the page hasn't said where yet (nothing may be placed beside it).
     */
    int barRight() {
        View r = a.root;
        if (r == null || !visible() || stacked(r.getWidth(), r.getHeight())) return 0;
        int right = face.barRight();
        return right > 0 ? right : -1;
    }

    /** The DS / 3DS lower screen's touch zone on the picture: its top, px from the screen's top; -1 when it isn't there. */
    int zoneTop() {
        if (zone == null || zone.getVisibility() != View.VISIBLE) return -1;
        ViewGroup.LayoutParams lp = zone.getLayoutParams();
        return lp instanceof FrameLayout.LayoutParams ? ((FrameLayout.LayoutParams) lp).topMargin : -1;
    }

    /** The game ran and the controller came up once (or a real controller stood in for it): shown() is the truth since. */
    boolean started() { return started; }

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
        if (face.chatOpen()) face.closeChat();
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
        letGo();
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

    /** The game screen went behind (a 5-minute wait, split screen, the notification shade): the hinge isn't listened to. */
    void pause() {
        if (hinge != null) hinge.pause();
    }

    /** The game screen ends: the seat goes, the page goes. */
    void stop() {
        pause();
        letGo();
        release();
        shown = false;
        started = false;
        a.main.removeCallbacks(tick);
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
        return visible() && stacked(w, h) ? room(w, h) : 0;
    }

    /**
     * Stacked: the room the bar and the face take at the bottom when shown, in px, shown or not (also the upright game
     * menu's height): sized for the game's picture at the top, full width (TouchFace.stackedScale; the cut-out's
     * depth and the picture's shape from the game screen). Half folded (Hinge): the half below the fold, the picture
     * above it (the face fits the half and sits at its bottom).
     */
    int room(int w, int h) {
        if (folded()) return h - h / 2;
        // (a face the player wants higher: that much stays empty under it, and the face is sized for what is left)
        int lift = lift();
        return TouchFace.stackedHeight(a.getResources().getDisplayMetrics().density, w, h - lift, a.topInset(), faceH, a.padShape(), a.store.padSize()) + lift;
    }

    /** The player's choice of a higher face (Store.padLift), in px: that much stays empty under it. */
    private int lift() {
        return TouchFace.liftPx(a, a.store.padLift());
    }

    /** A comfort choice changed in the game menu: the buzz at once; height and see-through with the next refresh. Main thread. */
    void comfort() {
        face.buzz = a.store.padBuzz();
        face.buzz(12);
    }

    /**
     * Stacked and shown: what the controller takes at the bottom right now, in px: its room, or with the chat open
     * the chat's sheet (sheet()). Others' cameras leave it free (CameraPlace.stacked's now): while the chat is open
     * they wait in the corner rather than lie over it.
     */
    int taken(int w, int h) {
        int ph = height(w, h);
        return ph > 0 && face.chatOpen() ? sheet(h, ph) : ph;
    }

    /**
     * Stacked with the chat open: the pad's layer as tall as the chat's sheet (TouchFace.chatSheet), in px: in the
     * controller's place (pad px) and the empty room above it, up to the picture's foot. The picture never moves for
     * it, and the keyboard then slides over the sheet's quick pad alone.
     */
    private int sheet(int h, int pad) {
        int sheet = TouchFace.chatSheet(a.getResources().getDisplayMetrics().density, h, kb, pad, foot > 0 ? h - foot : 0);
        return Math.max(pad, Math.min(sheet, h - a.topInset()));
    }

    /**
     * The keyboard came or went. Stacked, it slides over the chat's quick pad and nothing moves; only when it is not
     * as tall as the quick pad was made (the first time on this device, or another keyboard since) the sheet is sized
     * again, once, and the height kept. Sideways the chat is a panel beside the game: it ends above the keyboard.
     */
    private void keyboard() {
        View r = a.root;
        if (r == null) return;
        float d = a.getResources().getDisplayMetrics().density;
        boolean open = visible() && face.chatOpen(), sheet = stacked(r.getWidth(), r.getHeight());
        face.keyboardOver(open && !sheet ? Math.round(Device.keyboardHeight(r) / d) : 0);
        if (!open || !sheet) return;
        int k = TouchFace.keyboardNow(r, kb);
        if (k == 0) return;
        kb = k;
        int dp = Math.round(k / d);
        a.store.setPadKeyboard(dp);
        face.keyboard(dp);
        DebugLog.add(a, DebugLog.EVENT, "Touch controller: the keyboard is " + dp + " dp high here, the chat's quick pad follows");
        a.placePicture();
    }

    /** The game shows and the controller is up (a menu may lie over the face's place). */
    private boolean up() {
        return shown && a.playing && !a.ending && (a.launch == null || a.launch.getVisibility() != View.VISIBLE);
    }

    /** The face (or the chat in its place) shows: up, and no game menu. */
    private boolean visible() {
        return up() && a.panel == null;
    }

    /** The upright game menu is open with the controller up: only the bar is left, on top of the menu's sheet. */
    private boolean barOnly() {
        PlayMenu p = a.panel;
        return up() && p != null && p.sheet();
    }

    /** The bar on top of the open upright game menu, in px (0: no bar there). For what is placed around it. */
    int barOver() {
        return barOnly() ? TouchFace.barPx(a) : 0;
    }

    /** The bar that will stay on top of an upright game menu opened now, in px (0: the controller isn't up). */
    int barForMenu() {
        return up() ? TouchFace.barPx(a) : 0;
    }

    /** Where the face's view starts, px from the screen's top, as refresh last placed it (0 sideways: the whole screen). */
    private int viewTop;

    /**
     * Where a finger works the controller, px on the game screen (TouchFace.keep): others' camera tiles keep off it
     * (CameraPlace.clearOf). Also while the game menu lies over it (its places stay the same, so opening the menu never
     * moves the tiles or the picture); null while the controller is hidden. Main thread.
     */
    float[][] keep() {
        return shown && started ? face.keep(0, viewTop) : null;
    }

    /** Main thread: the face that fits the way the phone is held, shown or not, and where. */
    void refresh() {
        int w = a.root.getWidth(), h = a.root.getHeight();
        boolean bar = barOnly() && w > 0 && h > 0, on = bar || visible() && w > 0 && h > 0;
        View web = face.view();
        if (on) {
            boolean tall = bar || stacked(w, h); // the upright face, under the picture
            ViewGroup.LayoutParams old = web.getLayoutParams();
            // the game menu's sheet is open: the bar alone, standing on the sheet
            int ph = bar ? TouchFace.barPx(a) : tall ? height(w, h) : ViewGroup.LayoutParams.MATCH_PARENT, up = bar ? a.panel.sheetHeight() : 0;
            // the chat is open: its sheet in the controller's place and the empty room above it, sized for the
            // keyboard (sheet()): the picture stays as it is, and nothing moves when typing starts
            if (tall && !bar && face.chatOpen()) ph = sheet(h, ph);
            if (!(old instanceof FrameLayout.LayoutParams) || old.height != ph || ((FrameLayout.LayoutParams) old).bottomMargin != up) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ph, Gravity.BOTTOM);
                lp.bottomMargin = up;
                web.setLayoutParams(lp);
            }
            // (under the menu the face keeps the places it had: the cameras don't move for the menu, keep())
            if (!bar) viewTop = tall ? h - ph - up : 0;
            else face.releaseAll(); // nothing stays held in the game under the menu
            load(tall);
            bar();
        } else face.releaseAll();
        int v = on ? View.VISIBLE : View.GONE;
        if (web.getVisibility() != v) web.setVisibility(v);
    }

    private void load(boolean tall) {
        if (!face.ready()) return;
        try {
            face.load(fam, tall, TouchFace.prefs(a, a.store, consoleFam, new JSONObject()).put("tall", tall).put("max", TouchFace.MAX * TouchFace.size(a.store.padSize()))
                    .put("lift", tall && !folded() ? TouchFace.LIFT_DP[a.store.padLift()] : 0)
                    .put("see", TouchFace.SEE[a.store.padSee()]).put("spread", a.store.padSpread())
                    // sideways over the game: the picture's shape, so the hands keep to the bars beside it
                    .put("pic", tall ? 0 : picShape(sideways(a.consoleSlug()))));
        } catch (Exception e) {
            DebugLog.add(a, DebugLog.ERROR, "Touch controller: couldn't load " + fam + " (" + e + ")");
        }
    }

    /**
     * What the bar shows now (TouchFace.bar): the player and the time; Chat when there is someone to talk to or
     * something was said, with the count of lines not read yet; Mic and Camera when this device has one and someone
     * is there to hear or see (or it is on); Touch on a DS; and whether the game menu is open. Asked every second and
     * when something changes; the page hears of it only when it differs. Main thread.
     */
    void bar() {
        if (!face.ready() || !started) return;
        try {
            int s = slot;
            boolean mic = a.mineOn(false), cam = a.mineOn(true), people = a.peopleHere();
            face.bar(TouchFace.player(new JSONObject(), s < 0 ? 0 : a.seatOf(s), "")
                    .put("clock", TouchFace.clock(a))
                    .put("chat", a.chatSomeone() || unread > 0).put("unread", unread)
                    .put("mic", LocalMedia.hasMic(a) && (people || mic)).put("cam", LocalMedia.hasCamera(a) && (people || cam))
                    .put("micOn", mic).put("camOn", cam)
                    .put("touch", touchable()).put("touchOn", touchOn).put("menu", barOnly()));
        } catch (Exception ignored) { }
    }

    /** Mic or camera went on or off (here or from the game menu): the bar shows it. Main thread. */
    void media() {
        bar();
    }

    /** Every second while the game runs: the bar's time, and who is there. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!started) return;
            if (shown) bar();
            a.main.postDelayed(this, 1000);
        }
    };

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
                return true; // (the bar says the player number: bar(), with the next refresh)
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

    // ---- the lower screen by finger (DS / 3DS, Touch on) -------------------------------------------------

    /** The console has a touch screen and we host the game: a guest doesn't hold the seat's keyboard and mouse. */
    private boolean touchable() {
        return screen != null && !a.joined && !a.inviteMode;
    }

    /** Touch is on here: both screens show (no top-screen cut) and the zone lies over the lower one. */
    boolean touchOn() {
        return touchOn && touchable();
    }

    /** The bar's Touch: on or off, kept for this console family; the picture and the zone follow. Main thread. */
    @Override public void touch() {
        if (!touchable()) return;
        touchOn = !touchOn;
        a.store.setGameTouch(consoleFam, touchOn);
        DebugLog.add(a, DebugLog.EVENT, "Touch controller: lower screen by finger " + (touchOn ? "on" : "off") + " (" + fam + ")");
        a.placePicture();
    }

    /**
     * After every placing of the picture (StreamActivity.placePicture, also when the picture stays where it is): the
     * stream's whole picture is fw x fh px with its top left at left, top, the game in it of shape game (width over
     * height). The zone lies over the game's lower screen while Touch is on, the game runs, no menu or loading page is
     * up and the chat isn't open (its sheet may reach over the lower screen); otherwise it is gone and a finger on it
     * is let go. Main thread.
     */
    void placeZone(float left, float top, float fw, float fh, float game) {
        if (zone == null) return;
        boolean on = touchOn() && fw > 0 && fh > 0 && a.playing && !a.ending && a.panel == null && !face.chatOpen()
                && (a.launch == null || a.launch.getVisibility() != View.VISIBLE);
        if (!on) {
            letGo();
            if (zone.getVisibility() != View.GONE) zone.setVisibility(View.GONE);
            return;
        }
        float[] g = gameIn(game, fw / fh);
        zoneGame = g;
        float gw = g[2] - g[0], gh = g[3] - g[1];
        int l = Math.round(left + (g[0] + screen[0] * gw) * fw), t = Math.round(top + (g[1] + screen[1] * gh) * fh);
        int w = Math.round(left + (g[0] + screen[2] * gw) * fw) - l, h = Math.round(top + (g[1] + screen[3] * gh) * fh) - t;
        ViewGroup.LayoutParams old = zone.getLayoutParams();
        if (!(old instanceof FrameLayout.LayoutParams) || old.width != w || old.height != h
                || ((FrameLayout.LayoutParams) old).leftMargin != l || ((FrameLayout.LayoutParams) old).topMargin != t) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.TOP | Gravity.START);
            lp.leftMargin = l;
            lp.topMargin = t;
            zone.setLayoutParams(lp);
        }
        if (zone.getVisibility() != View.VISIBLE) zone.setVisibility(View.VISIBLE);
    }

    /** A finger on the zone: the first one only, kept inside the lower screen. Main thread. */
    private boolean onZone(View v, android.view.MotionEvent e) {
        int act = e.getActionMasked();
        if (act == android.view.MotionEvent.ACTION_DOWN) {
            if (finger >= 0) letGo(); // (a lift we never heard of)
            Runnable up = upLater;
            if (up != null) { a.main.removeCallbacks(up); up.run(); } // the last tap's release first
            finger = e.getPointerId(0);
            fingerAt = android.os.SystemClock.uptimeMillis();
            face.buzz(8);
            send(v, e.getX(), e.getY(), true);
            return true;
        }
        if (finger < 0) return true;
        if (act == android.view.MotionEvent.ACTION_MOVE) {
            int i = e.findPointerIndex(finger);
            if (i >= 0) send(v, e.getX(i), e.getY(i), false);
        } else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL
                || act == android.view.MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == finger) {
            letGo();
        }
        return true;
    }

    private void send(View v, float x, float y, boolean first) {
        StreamInput in = a.input;
        float[] g = zoneGame;
        if (in == null || g == null || v.getWidth() <= 0 || v.getHeight() <= 0) return;
        int[] d = a.deskSize();
        int[] p = desk(x / v.getWidth(), y / v.getHeight(), g, screen, d[0], d[1]);
        if (!first && p[0] == fx && p[1] == fy) return;
        fx = p[0];
        fy = p[1];
        in.pointerAt(fx, fy, true);
        if (first && a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Touch screen " + fx + "," + fy);
    }

    /** The finger on the zone is lifted (or the zone went): the button goes up where it was, a quick tap after TAP_MS. */
    private void letGo() {
        if (finger < 0) return;
        finger = -1;
        StreamInput in = a.input;
        final int x = fx, y = fy;
        fx = fy = -1;
        if (in == null || x < 0) return;
        long wait = TAP_MS - (android.os.SystemClock.uptimeMillis() - fingerAt);
        if (wait <= 0) { in.pointerAt(x, y, false); return; }
        Runnable up = new Runnable() {
            @Override public void run() {
                if (upLater == this) upLater = null;
                StreamInput now = a.input; // (the stream may have connected again meanwhile)
                if (now != null) now.pointerAt(x, y, false);
            }
        };
        upLater = up;
        a.main.postDelayed(up, wait);
    }

    /**
     * The console's touch screen inside the game's own picture {left, top, right, bottom} (0..1), as the seats lay it
     * out (docs/stream-protocol.md): the DS's lower half; the 3DS's centred 320 of the 400 wide lower half. Null for
     * any other console.
     */
    static float[] touchScreen(String slug) {
        if (slug == null) return null;
        switch (slug) {
            case "nds": case "nintendo-ds-lite": case "nintendo-dsi": case "nintendo-dsi-xl":
                return new float[]{0f, .5f, 1f, 1f};
            case "3ds": case "new-nintendo-3ds":
                return new float[]{.1f, .5f, .9f, 1f};
            default: return null;
        }
    }

    /**
     * The game inside the stream's picture {left, top, right, bottom} (0..1): a game of shape game (width over height)
     * drawn as large as it fits, in the middle of a picture of shape picture (as placePicture lays it out).
     */
    static float[] gameIn(float game, float picture) {
        float cw = game < picture ? game / picture : 1f, ch = game > picture ? picture / game : 1f;
        return new float[]{(1 - cw) / 2, (1 - ch) / 2, (1 + cw) / 2, (1 + ch) / 2};
    }

    /**
     * A finger at u, v (0..1, kept inside) on the touch screen scr of the game (gameIn) → the point in the seat's
     * display of dw x dh px, the absolute mouse's own pixels: {x, y}.
     */
    static int[] desk(float u, float v, float[] game, float[] scr, int dw, int dh) {
        u = Math.max(0f, Math.min(1f, u));
        v = Math.max(0f, Math.min(1f, v));
        float gw = game[2] - game[0], gh = game[3] - game[1];
        float sx = game[0] + (scr[0] + u * (scr[2] - scr[0])) * gw, sy = game[1] + (scr[1] + v * (scr[3] - scr[1])) * gh;
        return new int[]{Math.max(0, Math.min(dw - 1, Math.round(sx * dw))), Math.max(0, Math.min(dh - 1, Math.round(sy * dh)))};
    }

    // ---- where the picture goes ---------------------------------------------------------------------------

    /**
     * Stacked: the picture's foot as just placed (px from the top), for the chat's sheet. With the chat open and the
     * foot somewhere else than the sheet was sized for, the sheet is sized again. Main thread.
     */
    void foot(int px) {
        if (px == foot) return;
        foot = px;
        if (face.chatOpen() && visible()) refresh();
    }

    /**
     * Upright on a screen h px tall: the game menu sheet's height in px. The picture sits at the top, its foot at
     * below px, and never moves for the menu. On a phone the sheet is exactly the controller's own room (room(): the
     * bar and the face), in its place; what doesn't fit scrolls inside the sheet. On a tablet the face stops growing
     * (TouchFace.MAX) while the screen doesn't, so its room can be a quarter of the height, a list of two rows: there the
     * sheet takes up to half the screen, but only out of the empty room between the picture and the controller, never
     * over the picture. Before there is a controller to measure (padRoom 0), a bit over half of the screen (the picture
     * is then placed above it).
     */
    static int menuSheet(int padRoom, int h, float below, boolean tablet) {
        if (padRoom <= 0) return Math.round(h * .55f);
        int s = Math.min(padRoom, h);
        if (!tablet) return s;
        int free = (int) Math.floor(h - below); // from the picture's foot to the bottom of the screen
        return Math.max(s, Math.min(h / 2, free));
    }

    /**
     * Stacked (upright, an open Fold): the game's picture at the top of a w x h px screen, below its top px (the camera
     * cut-out), with padH px at the bottom taken (the controller, or the game menu sheet in its place; 0 for none), the
     * picture of shape (its width over its height): {left, top, width, height} in px. As wide as the screen unless that
     * is too tall for the room between; then as tall as that room, in the middle across. What is left between the
     * picture and the controller is the cameras' (or black).
     */
    static float[] place(int w, int h, int top, int padH, float shape) {
        float room = Math.max(0, h - top - padH), pw = w, ph = w / shape;
        if (ph > room) { ph = room; pw = ph * shape; }
        return new float[]{(w - pw) / 2, top, pw, ph};
    }

    /**
     * Stacked: the px the picture leaves under it (place's padH). menu: a game menu is open (over where the controller
     * was); shown: the controller is shown (not hidden); room: its room (room()); now: what the controller takes now
     * (height(): its room, or 0 hidden). With a menu open the picture keeps what it had without: the controller's room
     * when shown, nothing when hidden (the menu then lies over the picture's foot where that reaches so far). So
     * opening or closing the menu never moves the picture or changes its size.
     */
    static int under(boolean menu, boolean shown, int room, int now) {
        return menu ? (shown ? room : 0) : now;
    }

    /**
     * Nothing under the picture (sideways on a phone or tablet, the face see-through over it): the picture as large as
     * the w x h px screen allows, in its middle: {left, top, width, height} in px.
     */
    static float[] middle(int w, int h, float shape) {
        float pw = w, ph = w / shape;
        if (ph > h) { ph = h; pw = ph * shape; }
        return new float[]{(w - pw) / 2, (h - ph) / 2, pw, ph};
    }

    /**
     * The picture's shape as the page hears it (its "pic" option: the face's hands keep to the bars beside a picture
     * of this shape, drawn as middle() draws it): to three places, so a frame's rounding never loads the face again;
     * 0 (no picture to keep off) for one not known yet.
     */
    static double picShape(float shape) {
        return shape > 0.1f && shape < 10f ? Math.round(shape * 1000) / 1000.0 : 0;
    }

    /** The game picture's shape sideways (both screens of a DS, nothing cut): what middle() draws, as wide over tall. */
    static float sideways(String slug) {
        float[] s = shape(slug, false);
        return s[0] / (s[2] - s[1]);
    }

    // ---- the picture's shape ------------------------------------------------------------------------------

    /**
     * The game's own picture inside the stream: {its width over its height, top and bottom of the part shown (0..1)}.
     * The stream is a 16:9 desktop with the game in the middle and black bars beside it; upright, only the game is
     * shown, full width. DS and 3DS upright show their top screen only (Michael's call), both while Touch is on;
     * sideways both screens.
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
            case "psvita": // Vita3K draws the 960x544 screen full height (2026-12-09)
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
    @Override public void chatShown(boolean on) {
        a.chatShown(on);
        a.placePicture(); // the sheet's room (or the face's again), and what is placed around it
    }
    @Override public void barMoved() { a.barMoved(); }
    /**
     * A setting changed in the controller's settings strip: kept, and the face laid out again at once (a new look is
     * a new face; Size and Height change the room under the picture, so the picture is placed again too).
     */
    @Override public void pref(String key, int v) {
        if (!TouchFace.setPref(a.store, key, v)) return;
        DebugLog.add(a, DebugLog.EVENT, "Touch controller: " + key + " " + v);
        fam = TouchFace.shown(a.store, consoleFam);
        faceH = TouchFace.faceHeight(a, fam);
        face.buzz = a.store.padBuzz();
        if ("buzz".equals(key)) face.buzz(12);
        a.placePicture();
        refresh();
    }

    @Override public void keepMoved() { a.cameras(); } // (others' cameras keep off the face as it is laid out now)
    @Override public void ready() {
        face.keyboard(Math.round(kb / a.getResources().getDisplayMetrics().density));
        refresh();
    }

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
