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
 * so seats, more slots for the host's connection, the party and "who is here" need nothing new. Held upright, and either way up on a near-square
 * window (an open Fold: stacked()), the picture sits at the top, cut to the game's own shape (shape()), and the face
 * at the bottom with a small bar (bar(): Menu; Chat, Mic and Camera when someone is there; the player and the time);
 * friends' cameras take the room between. The bar's Chat opens a sheet in the face's place, sized for the keyboard
 * (GameLayout.chatSheet), brief where that doesn't fit under the picture (an open Fold); while the upright game menu is open the bar stays, on top of the menu's sheet (barOnly). On
 * an open Fold or a tablet the face shrinks to leave the picture the full width (TouchFace.stackedScale); half folded
 * on its side like a laptop (Hinge), the picture above the fold and the controller below it. Sideways on a phone, the
 * sideways face lies see-through over the picture. Where all of it goes is the game screen's one plan (GameLayout):
 * this class says what it is (layoutIn) and puts its view and the touch zone where the plan says (apply, placeZone).
 * A real controller pressed hides it and gives its seat back; a tap on the picture brings it back.
 *
 * DS, 3DS and Switch: the bar's Touch (off by default, kept per console family) shows a DS's both screens upright too
 * and lays a see-through zone over the touch screen on the picture (a DS's lower screen, the whole Switch picture): a
 * finger there is the seat's mouse at that point (touchScreen, desk), except on the face's own controls, which stay the
 * face's (onFace). Host only: a guest doesn't hold the seat's keyboard and mouse.
 */
final class StreamTouchPad implements TouchFace.Sink {
    private final StreamActivity a;
    private final TouchFace face;
    private final String consoleFam; // the console's own face (its touch screen choice and keys go by it)

    /** The console has a face of its own (not only the default pad): the game menu's Controller choice means something. */
    boolean ownFace() { return !"Default".equals(consoleFam); }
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
    /**
     * The controller should be on the screen: it came up at the start or was asked back, and neither Hide nor a real
     * controller sent it away. While it waits for a seat (a guest the host hasn't seated yet) it comes up by itself once
     * one is there (seatsChanged).
     */
    private boolean wanted;
    private String name = "Phone";
    /** The keyboard's height on this device in px (Store.padKeyboard, a usual one before it was seen): the chat's quick pad is as tall. */
    private int kb;
    /**
     * The chat's sheet is brief as last placed (GameLayout.Plan.chatBrief: the whole one doesn't fit under the
     * picture), and the keyboard over the screen's foot while it is open there (px, 0: down): the sheet then ends above it.
     */
    private boolean brief;
    private int kbUp;
    /** Lines not read yet (PhoneNotes): the count on the bar's Chat. */
    private int unread;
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
        screen = touchScreen(slug);
        faceH = TouchFace.faceHeight(a, fam, screen != null);
        face = new TouchFace(a, a.store.debug(), this);
        hinge = Hinge.make(a, a.placing::placePicture);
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
        if (pad) { refresh(); return; }
        wanted = true;
        int got = claim();
        if (got >= 0) onScreen();
        else if (got == StreamInput.FULL) Overlays.notice(a, a.root, FULL);
        // (WAIT: a guest's seat comes from the host's app within seconds, and the seat's own notice says if it doesn't)
    }

    static final String FULL = "Every player seat is in use";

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

    /** The game ran and the controller came up once (or a real controller stood in for it): shown() is the truth since. */
    boolean started() { return started; }

    /** The seat the finger controller holds (0-based), or -1: for WHO'S HERE. */
    int slot() { return slot; }

    /**
     * A tap on the picture, or the game menu's "Show controller": the controller back, on a seat of its own. Without
     * one the player hears why: every seat is in use, or (a guest the host hasn't given a seat) they only watch; then
     * it comes up as soon as a seat is given.
     */
    void show() {
        if (shown || !started) return;
        if (a.watch.watching()) { a.seating.takeSeat(false); return; } // "Show controller" while watching is taking a seat (it comes back here)
        wanted = true;
        int got = claim();
        if (got >= 0) onScreen();
        else Overlays.notice(a, a.root, got != StreamInput.WAIT ? FULL : a.seating.seatAsking() ? "Asking the host for a seat" : StreamActivity.WATCHING_NOTE);
    }

    /**
     * The stream server changed our seats (AUTH_SUCCESS / ROLE_UPDATE): a controller that waited for a seat comes up
     * on it now. Main thread.
     */
    void seatsChanged() {
        if (!started || shown || !wanted || claim() < 0) return;
        shown = true;
        a.placing.placePicture(); // (as at the start: the tiles and the message strip keep off the controller that came)
    }

    private void onScreen() {
        shown = true;
        refresh();
    }

    /** Hide controller, or a real controller was pressed: gone, and its seat is free again. */
    @Override public void hide() {
        wanted = false;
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
        a.menu.homePressed();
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

    /**
     * The stream connected again (a new StreamInput): our seat comes along, as the phones' do, and once the new
     * connection knows its seats the face says again what is held (sayHeld): a button held through the reconnect is
     * held after it, and its lift is sent.
     */
    void reconnected(StreamInput in) {
        int s = slot;
        if (s >= 0 && in != null) in.externalConnect(s, name, sayHeld);
    }

    /** For StreamInput, each time our pad is new to the seat: what the fingers hold right now, again. Main thread. */
    private final Runnable sayHeld = this::heldAgain;

    private void heldAgain() { face.sayHeld(); }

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

    /** The face goes under the picture (the upright face) rather than see-through over it (GameLayout.stacked). */
    boolean stacked(int w, int h) {
        return GameLayout.stacked(w, h, folded());
    }

    /** Half folded on its side like a laptop (Hinge): the controller takes the half below the fold. */
    private boolean folded() {
        return hinge != null && hinge.flat();
    }

    /**
     * Stacked: the room the bar and the face take at the bottom when shown, in px, shown or not (also the upright game
     * menu's height, GameLayout.menuSheet): sized for the game's picture at the top, full width (TouchFace.stackedScale; the cut-out's
     * depth and the picture's shape from the game screen). Half folded (Hinge): the half below the fold, the picture
     * above it (the face fits the half and sits at its bottom).
     */
    int room(int w, int h) {
        if (folded()) return h - h / 2;
        // (a face the player wants higher: that much of its panel lies under it, and the face is sized for what is left)
        int want = TouchFace.stackedRoom(a.getResources().getDisplayMetrics().density, w, h, a.topInset(), faceH, a.padShape(), a.store.padSize(), lift());
        return keepAThird(want, h, a.topInset());
    }

    /** A short window (split screen): the picture keeps a third of it, the face gets at most the rest. Plain logic. */
    static int keepAThird(int want, int h, int topInset) {
        return Math.min(want, Math.max(0, h - topInset - h / 3));
    }

    /** The player's choice of a higher face (Store.padLift), in px: that much of the face's panel lies under it. */
    private int lift() {
        return TouchFace.liftPx(a, a.store.padLift());
    }

    /** A comfort choice changed in the game menu: the buzz at once; height and see-through with the next refresh. Main thread. */
    void comfort() {
        face.buzz = a.store.padBuzz();
        face.buzz("press");
    }

    /**
     * The keyboard came or went. Stacked, it slides over the chat's quick pad and nothing moves; only when it is not
     * as tall as the quick pad was made (the first time on this device, or another keyboard since) the sheet is sized
     * again, once, and the height kept. Sideways the chat is a panel beside the game: it ends above the keyboard. So
     * does a brief sheet (an open Fold: GameLayout.Plan.chatBrief), which grows over the picture's foot while it is up.
     */
    private void keyboard() {
        View r = a.root;
        if (r == null) return;
        float d = a.getResources().getDisplayMetrics().density;
        boolean open = visible() && face.chatOpen(), sheet = stacked(r.getWidth(), r.getHeight());
        int over = open && (!sheet || brief) ? Device.keyboardHeight(r) : 0;
        face.keyboardOver(Math.round(over / d));
        int up = sheet && brief ? over : 0;
        if (up != kbUp) {
            kbUp = up;
            a.placing.placePicture(); // (the brief sheet ends above the keyboard, or back in the room under the picture)
        }
        if (!open || !sheet) return;
        int k = TouchFace.keyboardNow(r, kb);
        if (k == 0) return;
        kb = k;
        int dp = Math.round(k / d);
        a.store.setPadKeyboard(dp);
        face.keyboard(dp);
        DebugLog.add(a, DebugLog.EVENT, "Touch controller: the keyboard is " + dp + " dp high here, the chat's quick pad follows");
        a.placing.placePicture();
    }

    /** The game shows and the controller is up (a menu may lie over the face's place; GameLayout counts it from In.live). */
    private boolean up() {
        return shown && a.game.ran() && !a.game.ending() && (a.launch == null || a.launch.getVisibility() != View.VISIBLE);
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

    /** Where the face's view starts, px from the screen's top, as apply last placed it (0 sideways: the whole screen). */
    private int viewTop;

    /** Main thread: the face that fits the way the phone is held, shown or not, and where (the game screen's plan as it is now). */
    void refresh() { apply(a.placing.layout()); }

    /**
     * The game screen's plan (GameLayout; null before the screen has a size): the face shown or not, the upright one
     * under the picture or the sideways one over it, at the plan's height. Upright with the chat open that is the chat's
     * sheet, sized for the keyboard, so the picture stays as it is and nothing moves when typing starts; under the open
     * upright game menu, the bar alone, standing on the sheet. Main thread.
     */
    void apply(GameLayout.Plan p) {
        boolean on = p != null && p.face;
        View web = face.view();
        if (on) {
            ViewGroup.LayoutParams old = web.getLayoutParams();
            int ph = p.faceHeight < 0 ? ViewGroup.LayoutParams.MATCH_PARENT : p.faceHeight, up = p.faceBelow;
            if (!(old instanceof FrameLayout.LayoutParams) || old.height != ph || ((FrameLayout.LayoutParams) old).bottomMargin != up) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ph, Gravity.BOTTOM);
                lp.bottomMargin = up;
                web.setLayoutParams(lp);
            }
            // (under the menu the face keeps the places it had: the cameras don't move for the menu, In.keepTop)
            if (!p.barOnly) viewTop = p.faceTop;
            else face.releaseAll(); // nothing stays held in the game under the menu
            // upright, the chat's form for the room under the picture (whole, or brief)
            brief = p.tall && p.chatBrief;
            face.chatBrief(brief);
            load(p.tall);
            bar();
        } else face.releaseAll();
        int v = on ? View.VISIBLE : View.GONE;
        if (web.getVisibility() != v) web.setVisibility(v);
    }

    /** What the controller adds to the game screen's layout (GameLayout.In) for a w x h px window. Main thread. */
    void layoutIn(GameLayout.In in, int w, int h) {
        in.pad = true;
        in.shown = shown;
        in.folded = folded();
        in.room = room(w, h);
        in.chat = chatOpen();
        in.kb = kb;
        in.kbUp = kbUp;
        in.barRight = barRight();
        // where a finger works the face (TouchFace.keep): others' camera tiles keep off it (CameraPlace.clearOf), also
        // while the game menu lies over it; none while hidden. GameLayout counts it from where the view is now
        in.keep = shown && started ? face.keep(0, 0) : null;
        in.keepTop = viewTop;
        in.touchScreen = screen;
    }

    private void load(boolean tall) {
        if (!face.ready()) return;
        try {
            face.load(fam, tall, TouchFace.prefs(a, a.store, consoleFam, new JSONObject()).put("tall", tall).put("max", TouchFace.MAX * TouchFace.size(a.store.padSize()))
                    .put("lift", tall && !folded() ? TouchFace.LIFT_DP[a.store.padLift()] : 0).put("pPic", a.store.picPlace())
                    .put("see", TouchFace.SEE[a.store.padSee()]).put("spread", a.store.padSpread())
                    // the picture is here: its touch screen is touched on it (the bar's Touch), not on a pad (touchpad.html)
                    .put("noPad", screen != null).put("h", faceH)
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
            boolean mic = a.mineOn(false), cam = a.mineOn(true), people = a.chat.peopleHere();
            face.bar(TouchFace.player(new JSONObject(), s < 0 ? 0 : a.seatOf(s), "")
                    .put("clock", TouchFace.clock(a))
                    .put("chat", a.chat.chatSomeone() || unread > 0).put("unread", unread)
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

    /**
     * A seat of our own: player 1 when no controller has it, else the first free one (as a phone gets). Our local slot,
     * or StreamInput.WAIT (a guest only watching until the host gives it a seat) or FULL.
     */
    private int claim() {
        StreamInput in = a.input;
        if (in == null) return StreamInput.FULL;
        if (slot >= 0) return slot;
        String me = Hangout.me();
        name = me == null || me.isEmpty() ? "Phone" : me;
        int s = in.slotFor(x -> (a.pads != null && a.pads.present(x)) || a.party.guestHeld.contains(x + 1));
        if (s < 0) return s;
        slot = s;
        in.externalConnect(s, name, sayHeld);
        DebugLog.add(a, DebugLog.EVENT, "Touch controller: player " + a.seatOf(s) + " (" + fam + ")");
        return s; // (the bar says the player number: bar(), with the next refresh)
    }

    private void release() {
        int s = slot;
        slot = -1;
        StreamInput in = a.input;
        if (s >= 0 && in != null) in.externalGone(s);
    }

    // ---- the touch screen by finger (DS, 3DS, Switch; Touch on) -------------------------------------------------

    /** The console has a touch screen and we host the game: a guest doesn't hold the seat's keyboard and mouse. */
    private boolean touchable() {
        return screen != null && !a.guest();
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
        DebugLog.add(a, DebugLog.EVENT, "Touch controller: touch screen by finger " + (touchOn ? "on" : "off") + " (" + fam + ")");
        a.placing.placePicture();
    }

    /**
     * After every placing of the picture (StreamActivity.placePicture, also when the picture stays where it is): the
     * zone where the plan puts it, {left, top, width, height} px over the game's lower screen, with game the game inside
     * the stream's picture (GameLayout.gameIn). The plan has it while Touch is on, the game runs, no menu or loading
     * page is up and the chat isn't open (its sheet may reach over the lower screen); otherwise (null) it is gone and a
     * finger on it is let go. Main thread.
     */
    void placeZone(int[] at, float[] game) {
        if (zone == null) return;
        if (at == null || game == null) {
            letGo();
            if (zone.getVisibility() != View.GONE) zone.setVisibility(View.GONE);
            return;
        }
        zoneGame = game;
        int l = at[0], t = at[1], w = at[2], h = at[3];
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

    /**
     * A finger on the zone: the first one only, kept inside the touch screen. One that comes down on the face's own
     * controls (sideways they may lie over the picture) is the face's: the zone lets it through to the view under it.
     * Main thread.
     */
    private boolean onZone(View v, android.view.MotionEvent e) {
        int act = e.getActionMasked();
        if (act == android.view.MotionEvent.ACTION_DOWN && onFace(v.getLeft() + e.getX(), v.getTop() + e.getY())) return false;
        if (act == android.view.MotionEvent.ACTION_DOWN) {
            if (finger >= 0) letGo(); // (a lift we never heard of)
            Runnable up = upLater;
            if (up != null) { a.main.removeCallbacks(up); up.run(); } // the last tap's release first
            finger = e.getPointerId(0);
            fingerAt = android.os.SystemClock.uptimeMillis();
            face.buzz("stick"); // (a thumb onto the touch screen: a tick, as onto a stick)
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

    /** x, y (px on the game screen) is where a finger works the face as it shows now (TouchFace.keep). Main thread. */
    private boolean onFace(float x, float y) {
        if (!visible() || face.view().getVisibility() != View.VISIBLE) return false;
        return inAny(face.keep(0, viewTop), x, y);
    }

    /** x, y lies in one of the boxes {left, top, right, bottom}. */
    static boolean inAny(float[][] boxes, float x, float y) {
        if (boxes == null) return false;
        for (float[] b : boxes) if (b != null && x >= b[0] && x < b[2] && y >= b[1] && y < b[3]) return true;
        return false;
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
     * out (docs/stream-protocol.md): the DS's lower half; the 3DS's centred 320 of the 400 wide lower half; the whole
     * Switch picture (Eden takes a click on its window as a touch, but only a game it runs handheld listens: the seats
     * run handheld only the games that need touch, skill arcade-server); the Vita's whole front screen (Vita3K takes a
     * click on its window as a touch: a tap on BonkBots' menu started the game, 2026-12-11). Null for any other console.
     */
    static float[] touchScreen(String slug) {
        if (slug == null) return null;
        switch (slug) {
            case "nds": case "nintendo-ds-lite": case "nintendo-dsi": case "nintendo-dsi-xl":
                return new float[]{0f, .5f, 1f, 1f};
            case "3ds": case "new-nintendo-3ds":
                return new float[]{.1f, .5f, .9f, 1f};
            case "switch": case "psvita":
                return new float[]{0f, 0f, 1f, 1f};
            default: return null;
        }
    }

    /**
     * A finger at u, v (0..1, kept inside) on the touch screen scr of the game (GameLayout.gameIn) → the point in the seat's
     * display of dw x dh px, the absolute mouse's own pixels: {x, y}.
     */
    static int[] desk(float u, float v, float[] game, float[] scr, int dw, int dh) {
        u = Math.max(0f, Math.min(1f, u));
        v = Math.max(0f, Math.min(1f, v));
        float gw = game[2] - game[0], gh = game[3] - game[1];
        float sx = game[0] + (scr[0] + u * (scr[2] - scr[0])) * gw, sy = game[1] + (scr[1] + v * (scr[3] - scr[1])) * gh;
        return new int[]{Math.max(0, Math.min(dw - 1, Math.round(sx * dw))), Math.max(0, Math.min(dh - 1, Math.round(sy * dh)))};
    }

    /**
     * The picture's shape as the page hears it (its "pic" option: the face's hands keep to the bars beside a picture
     * of this shape, drawn as GameLayout.middle draws it): to three places, so a frame's rounding never loads the face again;
     * 0 (no picture to keep off) for one not known yet.
     */
    static double picShape(float shape) {
        return shape > 0.1f && shape < 10f ? Math.round(shape * 1000) / 1000.0 : 0;
    }

    /** The game picture's shape sideways (both screens of a DS, nothing cut): what GameLayout.middle draws, as wide over tall. */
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
    @Override public void mouseButtons(int mask) { StreamInput in = a.input; if (in != null && slot >= 0) in.mouseButtons(mask); }
    @Override public void menu() { a.menu.openMenu(); }
    @Override public void mic() { a.toggleMine(false); }
    @Override public void cam() { a.toggleMine(true); }
    @Override public String chat() {
        try { return new JSONObject().put("to", a.chat.chatTo() == null ? JSONObject.NULL : a.chat.chatTo()).put("lines", new org.json.JSONArray(a.chat.chatLines())).toString(); }
        catch (Exception e) { return "{}"; }
    }
    @Override public void say(String text) { a.chat.chatSay(text); }
    @Override public void chatShown(boolean on) {
        a.chatShown(on);
        a.placing.placePicture(); // the sheet's room (or the face's again), and what is placed around it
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
        faceH = TouchFace.faceHeight(a, fam, screen != null);
        face.buzz = a.store.padBuzz();
        if ("buzz".equals(key)) face.buzz("press");
        a.placing.placePicture();
        refresh();
    }

    @Override public void keepMoved() { a.placing.cameras(); } // (others' cameras keep off the face as it is laid out now)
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
            if (a.store.padBuzz() == 0) return; // (review S17: the controller strip's Vibration: Off stops the game's rumble too)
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
