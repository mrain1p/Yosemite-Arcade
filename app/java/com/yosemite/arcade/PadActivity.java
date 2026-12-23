package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * This phone as a controller in a game on a TV: the console's face (TouchFace) and a player seat, and no picture but
 * a DS or 3DS's lower screen while the bar's Touch is on (PadScreen: "The touch screen on this phone", below). The seat
 * is a PadConn: one of its own on the stream server with the room's chat, voices and cameras (PadSeat: the TV's https
 * code or a player link), or one of the TV's own phones on its Wi-Fi (PadLan: the TV's local code, between games
 * too; chat, no mic or camera). A phone or tablet only: on a TV it closes
 * at once. Opened with a code or link (EXTRA_LINK, read by PadLink); without one, or for "Scan again", it shows the
 * scanner (QrScanner) first.
 *
 * Upright (the default; it turns with the phone): the face and its bar at the bottom, a header above (the game,
 * whose TV, the player number, what is going on) and friends' cameras in the room between. Sideways: the sideways
 * face fills the screen, drawn whole (touchpad.html's solid option), its bar a strip on top.
 *
 * Sizes count design px from the long side (Device.LongSide), as on the game screen held upright: the header keeps
 * one size either way the phone is held, and a dialog over it upright is a sheet along the bottom.
 *
 * While the TV's game menu is open (the TV says so, PadRoute), buttons and the left stick work the menu. Home sends
 * the TV's own menu open or closed when the code came from the TV's screen; else it opens this screen's menu. Back
 * opens the menu too: leaving the game is always asked.
 *
 * Leaving the app: everything held is let go at once; the seat is kept for 5 minutes (the game keeper,
 * PartyService, keeps the app running meanwhile), then given back. The host frees a dropped phone's player number
 * after 20 s, so coming back after Android cut the connection may give another number.
 */
public class PadActivity extends Activity implements Device.Turning, Device.LongSide, TouchFace.Sink, PadSeat.Listener,
        QrScanner.Listener, PhoneNotes.Owner {

    /** The code or link (PadLink.parse reads it). None: the scanner first. */
    static final String EXTRA_LINK = "link";
    /** Debug mode only: the wait after leaving the app, in seconds, instead of 5 minutes (a test needn't wait). */
    static final String EXTRA_AWAY_S = "awayS";
    /** How long the seat waits for the player after they leave the app. */
    static final long AWAY_MS = PartyService.AWAY_MS;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Store store;
    private boolean countedUp; // this screen counts as a game screen up (MediaStart.game)
    /** Wi-Fi low-latency mode while this screen is in front: a press goes out at once, rumble and the room's answers come back at once. */
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    private FrameLayout root, mediaLayer;
    private LinearLayout head, chipRow, buttons;
    private TextView title, sub, chip, status, message;
    /** Messages and notices: the one strip, never over the controller or its bar (PhoneNotes). */
    private PhoneNotes notes;
    private TouchFace face;
    /** A DS or 3DS's lower screen, shown here while Touch is on and the TV touches for this phone (canScreen). */
    private PadScreen screen;
    /** Where it shows now {left, top, width, height} px, or null (arrange). */
    private int[] picAt;
    private QrScanner scanner;
    // (read on the room's and the face page's threads too)
    private volatile RoomMedia roomMedia;
    private volatile MineControl mine; // your mic and camera, once the room is in

    private volatile PadLink link;
    private volatile PadConn seat;
    private final PadRoute route = new PadRoute();
    private String fam = "Default", consoleFam = "Default", game = "", console = ""; // fam: the face shown (TouchFace.shown)
    private int faceH = 272, idx = -1;
    /** The keyboard's height on this device in px (Store.padKeyboard, a usual one before it was seen): the chat's quick pad is as tall. */
    private int kb;
    /** Lines not read yet (PhoneNotes): the count on the bar's Chat. */
    private int unread;
    private boolean up, everUp, ended, resumed, held, keysSaid, keysAsked, waiting;
    private final List<String[]> lines = new ArrayList<>(); // [from, text, "1" = said here]
    private long awayAt, awayMs = AWAY_MS, lastBytes;
    private int ticks;
    private android.os.PowerManager.WakeLock awayLock;

    @Override public boolean turns() { return true; }

    // ---- start ---------------------------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Device.tv(this) || getIntent().getBooleanExtra(StreamActivity.EXTRA_KEEPER, false) && getIntent().getStringExtra(EXTRA_LINK) == null) {
            // (the game keeper's notification found no controller screen to bring back: the start screen)
            if (!Device.tv(this)) startActivity(new Intent(this, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        Device.enter(this); // upright by default, turns with the phone (as its rotation lock says), the whole display
        store = new Store(this);
        if (MediaStart.newGame(Party.in(), false)) store.mediaOff(); // a controller for a game: mic and camera start off
        MediaStart.game(true);
        countedUp = true;
        kb = Math.round((store.padKeyboard() > 0 ? store.padKeyboard() : TouchFace.KEYBOARD_DP) * getResources().getDisplayMetrics().density);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int s = getIntent().getIntExtra(EXTRA_AWAY_S, 0);
        if (s > 0 && store.debug()) awayMs = s * 1000L;
        build();
        PadLink l = PadLink.parse(getIntent().getStringExtra(EXTRA_LINK));
        if (l == null) scan(); else begin(l);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra(StreamActivity.EXTRA_KEEPER, false)) return; // back to the running seat: nothing new
        PadLink l = PadLink.parse(i.getStringExtra(EXTRA_LINK));
        if (l != null && (seat == null || ended)) { hideScanner(); begin(l); }
    }

    private void build() {
        root = new FrameLayout(this) {
            // a finger on the face's controls is the face's, also while another is on the touch screen (PadScreen.dispatch)
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
                PadScreen s = screen;
                return s == null ? super.dispatchTouchEvent(e) : s.dispatch(e, super::dispatchTouchEvent);
            }
        };
        root.setBackgroundColor(Look.PAGE);

        head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(px(48), px(56), px(48), px(24));
        TextView eyebrow = text("CONTROLLER", 22, Look.LAVENDER, 700);
        eyebrow.setLetterSpacing(0.16f);
        head.addView(eyebrow);
        title = text("", 48, Look.TEXT, 700);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(title, below(10));
        sub = text("", 30, Look.MUTED, 400);
        sub.setMaxLines(2);
        head.addView(sub, below(8));
        chipRow = new LinearLayout(this);
        chipRow.setGravity(Gravity.CENTER_VERTICAL);
        chip = text("", 26, Look.WHITE, 700);
        chip.setPadding(px(20), 0, px(20), 0);
        chip.setGravity(Gravity.CENTER);
        chipRow.addView(chip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52)));
        status = text("", 28, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        sl.leftMargin = px(20);
        chipRow.addView(status, sl);
        head.addView(chipRow, below(24));
        message = text("", 32, Look.AMBER, 400);
        Look.lineHeight(message, 1.35f);
        message.setVisibility(View.GONE);
        head.addView(message, below(28));
        buttons = new LinearLayout(this);
        buttons.setVisibility(View.GONE);
        buttons.addView(button("Scan again", true, v -> scanAgain()), new LinearLayout.LayoutParams(0, px(Look.TAP_N), 1));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, px(Look.TAP_N), 1);
        dl.leftMargin = px(20);
        buttons.addView(button("Done", false, v -> finish()), dl);
        head.addView(buttons, below(36));
        root.addView(head, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // the console's touch screen (Touch on): its picture under the face, what takes the finger over it (sideways
        // the face lies over the whole screen)
        screen = new PadScreen(this, store, screenOwner);
        root.addView(screen.view(), new FrameLayout.LayoutParams(0, 0));
        face = new TouchFace(this, store.debug(), this);
        root.addView(face.view(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(screen.zone(), new FrameLayout.LayoutParams(0, 0));

        // friends' cameras: over the face (sideways it is drawn whole over the screen, and hid them), never over its
        // controls (TouchFace.keep, CameraPlace.clearOf); the tiles take no touch, so a finger beside them reaches the face
        mediaLayer = new FrameLayout(this);
        root.addView(mediaLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addOnLayoutChangeListener((v, l, t, r, bo, ol, ot, or, ob) -> main.post(this::arrange));
        // (the header came back or its words wrapped: what stands under it, the touch screen's picture, is placed again)
        head.addOnLayoutChangeListener((v, l, t, r, bo, ol, ot, or, ob) -> { if (bo != ob && screen != null && screen.on()) main.post(this::arrange); });
        root.getViewTreeObserver().addOnGlobalLayoutListener(this::keyboard);
        setContentView(root);
        Device.edges(getWindow());
        notes = new PhoneNotes(this, root, noteHost);
    }

    /** A code to play with: the seat is taken, the face and the header follow it. Main thread. */
    private void begin(PadLink l) {
        awake(true); // a game to play: the screen stays on
        link = l;
        ended = false;
        idx = -1;
        up = everUp = waiting = false;
        keysSaid = keysAsked = false;
        lines.clear();
        game = l.game;
        console = l.console;
        consoleFam = TouchFace.family(this, l.slug);
        slug = l.slug == null ? "" : l.slug;
        touchOn = false;
        fam = TouchFace.shown(store, consoleFam);
        faceH = TouchFace.faceHeight(this, fam);
        face.reload();
        title.setText(game.isEmpty() ? "A game" : game);
        message.setVisibility(View.GONE);
        buttons.setVisibility(View.GONE);
        chipRow.setVisibility(View.VISIBLE);
        String name = Profiles.myName(this); // (the account's name: the hangout may not be in yet)
        name = name.isEmpty() ? "Phone" : name;
        if (l.kind == PadLink.LAN) { // the TV's own page: no room, so no cameras or voices
            seat = new PadLan(l, name, this);
            DebugLog.add(this, DebugLog.EVENT, "Controller only: joining through the " + l.devWord() + "'s Wi-Fi page");
        } else {
            roomMedia = new RoomMedia(this, mediaLayer, Look.k(this), RoomMedia.CAMERAS
                    | (UiPrefs.padVoices(this, l.byTheTv()) ? RoomMedia.VOICES : 0), this::arrange);
            roomMedia.asker(id -> { PadConn c = seat; if (c != null) c.wantKey(id); }); // a tile waiting for its first picture
            seat = new PadSeat(this, l, name, this);
            String host = android.net.Uri.parse(l.origin).getHost();
            DebugLog.add(this, DebugLog.EVENT, "Controller only: joining a game on " + l.station + (l.byTheTv() ? " (the code from the screen)" : " (a player link)"));
            if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Controller only: connecting via " + host + " " + l.station);
        }
        final PadConn s = seat;
        Work.NET.execute(s::open);
        hold();
        Notify.gameUp(); // (in a game now: a notification's tap brings this screen back, without Join)
        header();
        main.removeCallbacks(tick);
        main.postDelayed(tick, 1000);
        arrange();
    }

    /** The game keeper holds the seat (its quiet notification keeps the app running when the player steps away). */
    private void hold() {
        if (held || PartyService.holdingGameScreen()) return; // (a game of this phone's own is held: that one keeps it)
        held = true; // (another controller screen's seat, left behind: this one, in front, takes the keeper over)
        PartyService.holdGame(this, game, PadActivity.class, swiped);
    }

    /** In a TV's game (a seat taken or being taken, also while the player is away): for Notify.game. Main thread. */
    boolean inSeat() { return seat != null && !ended; }

    /** Lets go of the keeper, only if this screen still holds it (a game started since holds it for itself). */
    private void unhold() {
        if (!held) return;
        held = false;
        PartyService.dropGame(this); // (its swiped hook goes with it; does nothing when another screen took the keeper over)
    }

    // ---- the scanner ---------------------------------------------------------------------------------------

    private void scan() {
        awake(false); // (S13: the camera page sleeps as the phone does; no game plays here)
        if (scanner != null) return;
        scanner = new QrScanner(this, this);
        root.addView(scanner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (resumed) scanner.resume();
        arrange();
    }

    /** The screen kept on only while a game is being played from here (review S13). */
    private void awake(boolean on) {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void hideScanner() {
        QrScanner q = scanner;
        if (q == null) return;
        scanner = null;
        q.pause();
        root.removeView(q);
    }

    @Override public void onCode(String text) {
        PadLink l = PadLink.parse(text);
        hideScanner();
        if (l != null) begin(l); else scan();
    }

    @Override public void onBack() { finish(); }

    private void scanAgain() {
        stopSeat();
        scan();
    }

    // ---- layout ----------------------------------------------------------------------------------------------

    /** Places the header, the face and the cameras for the way the phone is held now. Main thread. */
    private void arrange() {
        if (root == null) return;
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0) return;
        boolean tall = h > w;
        boolean live = seat != null && !ended && scanner == null;
        syncScreen();
        boolean pic = live && screen.on();
        float shape = pic ? PadScreen.shape(slug) : 0;
        // upright: what the bar and the face take at the bottom (a face the player wants higher: that much stays empty
        // under it; never taller than a short window)
        int pad = live && tall ? Math.min(h, TouchFace.uprightHeight(this, w, faceH, store.padSize()) + TouchFace.liftPx(this, store.padLift())) : 0;
        // the touch screen shows here: the header stays only where the picture is still PIC_LEAST of the screen wide
        // under it (the bar has the player and the time)
        boolean headFits = !pic || !tall || GameLayout.place(w, h, head.getHeight(), pad, shape)[2] >= PIC_LEAST * w;
        int hv = scanner != null || !(tall || ended) || !headFits ? View.GONE : View.VISIBLE;
        barTop = -1;
        if (head.getVisibility() != hv) {
            head.setVisibility(hv);
            main.post(this::arrange); // (once it is laid out: what counts from its foot)
        }
        View web = face.view();
        int faceTop = h;
        picAt = null;
        if (live) {
            int ph = ViewGroup.LayoutParams.MATCH_PARENT;
            if (tall) {
                ph = pad;
                // the chat is open: its sheet in the face's place and the room above it, up to the header, as tall
                // as the keyboard needs (nothing moves for the keyboard)
                if (face.chatOpen()) {
                    int top = head.getVisibility() == View.VISIBLE ? head.getBottom() : 0;
                    ph = Math.min(h, TouchFace.chatSheet(getResources().getDisplayMetrics().density, h, kb, ph, top > 0 ? h - top : 0));
                }
            }
            ViewGroup.LayoutParams old = web.getLayoutParams();
            if (!(old instanceof FrameLayout.LayoutParams) || old.height != ph)
                web.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ph, Gravity.BOTTOM));
            if (tall) faceTop = h - ph;
            barTop = tall ? faceTop : -1;
            if (pic) {
                // upright: standing on the controller as it is without the chat (it never moves for the chat), under
                // the header or the camera cut-out; sideways: in the middle, between the face's hands (load: pic;
                // the face says where its controls are once it is laid out: keepMoved)
                float[] at = tall ? GameLayout.place(w, h, hv == View.VISIBLE ? head.getBottom() : topInset(), pad, shape)
                        : PadScreen.between(w, h, Look.dp(this, HINGE_DP), shape, face.drawnFace(0, 0), Look.dp(this, TOP_BAND_DP), Look.dp(this, SIDE_MARGIN_DP), Look.dp(this, SIDE_GAP_DP)); // (Android's dp = the page's css px: the hinge and the tray are drawn there)
                if (tall) at[1] = h - pad - at[3];
                picAt = new int[]{Math.round(at[0]), Math.round(at[1]), Math.round(at[2]), Math.round(at[3])};
                screen.place(picAt[0], picAt[1], picAt[2], picAt[3], !face.chatOpen() && !route.menuOpen(SystemClock.uptimeMillis()));
            }
            load(tall);
            face.hole(pic && !tall ? picAt : null);
            bar();
        } else face.releaseAll();
        int fv = live ? View.VISIBLE : View.GONE;
        if (web.getVisibility() != fv) web.setVisibility(fv);
        RoomMedia rm = roomMedia;
        if (rm != null) {
            int top = head.getVisibility() == View.VISIBLE ? head.getBottom() : 0;
            // the room between the header and the controller (or the touch screen standing on it); else (sideways, too
            // thin) the top-right corner; never over the face's controls or its bar (CameraPlace.clearOf), nor over a
            // touch screen worked by finger
            int foot = picAt != null && tall ? picAt[1] : faceTop;
            float[][] keep = live ? face.keep(0, tall ? faceTop : 0) : null;
            if (keep != null && picAt != null) {
                keep = java.util.Arrays.copyOf(keep, keep.length + 1);
                keep[keep.length - 1] = new float[]{picAt[0], picAt[1], picAt[0] + picAt[2], picAt[1] + picAt[3]};
            }
            rm.box(w, h, live && tall && foot - top > px(120) ? new float[]{0, top, w, foot - top} : null, keep);
            mediaLayer.setVisibility(live ? View.VISIBLE : View.GONE);
        }
        if (notes != null) notes.place();
    }

    /** Upright with the face shown: its top (the bar's), px from the screen's top; -1 otherwise (arrange). */
    private int barTop = -1;

    /** Upright, the touch screen's picture is at least this much of the screen's width, or the header gives way to it. */
    static final float PIC_LEAST = 0.75f;
    /** Sideways: the shoulder buttons, tucked into the top corners, lie within this of the top. */
    static final int TOP_BAND_DP = 60;
    /** Sideways: the console's hinge strip along the top, holding the shoulder buttons and the bar (touchpad.html #hinge, PadTouch.HINGE). */
    static final int HINGE_DP = 52;
    /** Sideways: this much of the console's body stays between the hinge strip, the touch screen and the bottom (its frame and tray are 14 dp of it). */
    static final int SIDE_MARGIN_DP = 20;
    /** Sideways: the touch screen stays this far from the nearer hand's buttons (its frame and most of its tray lie in it). */
    static final int SIDE_GAP_DP = 12;

    /** How far the camera cut-out reaches down at the top, px (0 without one, or before Android 9): a picture with no header over it starts below. */
    private int topInset() {
        if (android.os.Build.VERSION.SDK_INT >= 28 && root != null) {
            android.view.WindowInsets in = root.getRootWindowInsets();
            android.view.DisplayCutout cut = in == null ? null : in.getDisplayCutout();
            if (cut != null) return Math.max(0, cut.getSafeInsetTop());
        }
        return 0;
    }

    /**
     * The keyboard came or went. Upright it slides over the chat's quick pad and nothing moves; only when it is not as
     * tall as the quick pad was made (the first time on this device) the sheet is sized again, once, and the height
     * kept. Sideways the chat is a panel beside the face: it ends above the keyboard, so its field stays in view.
     */
    private void keyboard() {
        if (root == null || face == null) return;
        float d = getResources().getDisplayMetrics().density;
        boolean open = face.chatOpen() && seat != null && !ended, tall = root.getHeight() > root.getWidth();
        face.keyboardOver(open && !tall ? Math.round(Device.keyboardHeight(root) / d) : 0);
        if (!open || !tall) return;
        int k = TouchFace.keyboardNow(root, kb);
        if (k == 0) return;
        kb = k;
        int dp = Math.round(k / d);
        store.setPadKeyboard(dp);
        face.keyboard(dp);
        arrange();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        Device.resized(this); // (a Fold opened or closed: the window's new size; the seat and the face carry on)
        main.post(this::arrange);
    }

    private void load(boolean tall) {
        if (!face.ready()) return;
        try {
            face.buzz = store.padBuzz();
            // Touch on: the touch screen shows here and is touched on its picture (pic), the face stays as it is;
            // sideways it is see-through over the picture, its hands beside it (as on a phone's own game screen).
            // Where it can't show, the controller area is one touch surface instead (the TV's ring, a DS's pointer)
            boolean pic = screen.on();
            JSONObject o = TouchFace.prefs(this, store, consoleFam, new JSONObject()).put("tall", tall)
                    .put("surface", touchOn && !pic ? slug : "").put("dev", dev())
                    .put("max", TouchFace.MAX * TouchFace.size(store.padSize())).put("solid", tall || !pic).put("hide", false)
                    .put("lift", tall ? TouchFace.LIFT_DP[store.padLift()] : 0).put("spread", store.padSpread());
            // (sideways: the console's own body around the touch screen, as a real one's lower half)
            if (pic && !tall) o.put("shell", true).put("pic", StreamTouchPad.picShape(PadScreen.shape(slug)));
            o.put("noScreens", pic); // (a DS's Screens swaps the emulator's two screens: here each device shows its own)
            face.load(fam, tall, o);
        } catch (Exception e) {
            DebugLog.add(this, DebugLog.ERROR, "Touch controller: couldn't load " + fam + " (" + e + ")");
        }
    }

    /**
     * What the face's bar shows now (TouchFace.bar): the player and the time, Chat with the count of lines not read
     * yet, Mic and Camera with a seat of its own in the room (not through the TV's Wi-Fi page). Asked every second and
     * when something changes; the page hears of it only when it differs. Main thread.
     */
    private void bar() {
        PadConn c = seat;
        if (c == null || ended || face == null || !face.ready()) return;
        boolean direct = c.media();
        try {
            face.bar(TouchFace.player(new JSONObject(), idx + 1, "No seat yet")
                    .put("clock", TouchFace.clock(this))
                    .put("chat", true).put("unread", unread)
                    .put("mic", direct && LocalMedia.hasMic(this)).put("cam", direct && LocalMedia.hasCamera(this))
                    .put("micOn", mineOn(false)).put("camOn", mineOn(true))
                    .put("touch", touchShown()).put("touchOn", touchOn));
        } catch (Exception ignored) { }
    }

    /** The header's words: the game, whose device, the seat and what is going on. Main thread. */
    private void header() {
        if (link == null) return;
        PadConn s = seat;
        if (game.isEmpty() && s != null && !s.game().isEmpty()) {
            game = s.game();
            title.setText(game);
        }
        String where = PadRoute.on(s == null ? "" : s.host(), dev());
        put(sub, console.isEmpty() ? Character.toUpperCase(where.charAt(0)) + where.substring(1) : console + " · " + where);
        if (put(chip, idx >= 0 ? "Player " + (idx + 1) : "No seat yet"))
            chip.setBackground(Look.round(this, idx >= 0 ? Look.SEATS[idx % Look.SEATS.length] : Look.RAISED, 26));
        String st;
        if (!up) st = everUp ? "Reconnecting…" : "Connecting…";
        else if (route.menuOpen(SystemClock.uptimeMillis())) st = "The " + dev() + "'s menu is open: this controller works it";
        else if (waiting) st = "Waiting for the next game " + where;
        else if (idx < 0) st = "Waiting for a free player seat";
        else if (s != null && !s.media()) st = "Through the " + dev() + "'s Wi-Fi: no mic or camera here";
        else st = "";
        put(status, st);
        status.setTextColor(!up && everUp ? Look.AMBER : Look.MUTED);
    }

    /** Sets a line's words when they changed (the header is asked every second: no new layout for the same words). */
    private static boolean put(TextView t, String s) {
        if (s.contentEquals(t.getText())) return false;
        t.setText(s);
        return true;
    }

    /** The host's device word for text read here ("the TV's menu"). */
    private String dev() {
        PadConn s = seat;
        return s != null ? s.dev() : link.devWord(); // (only asked while there is a code)
    }

    /** A short line: the message strip's (PhoneNotes), at lower priority than what people say. */
    private void notice(String text) {
        if (notes != null) notes.notice(text, NoteQueue.NOTICE_MAX_MS);
    }

    @Override public PhoneNotes notes() { return notes; }

    private final PhoneNotes.Host noteHost = new PhoneNotes.Host() {
        @Override public int[] slot() { return noteSlot(); }
        @Override public boolean chatOpen() { return face != null && face.chatOpen(); }
        @Override public void openChat() { if (seat != null && !ended && face != null) face.openChat(); }
        @Override public void unread(int n) { unread = Math.max(0, n); bar(); }
    };

    /**
     * Where the message strip goes now (PhoneNotes.Host.slot): upright just above the face's bar, in the cameras' room;
     * sideways just under the bar's strip, at the top of the face, where no face has a button; with no face (the
     * scanner, a seat that ended) near the screen's foot. None while a dialog (the menu) is up. Main thread.
     */
    private int[] noteSlot() {
        if (root == null || !Ui.alive(this) || Dlg.topFor(this) != null) return null;
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return null;
        int gap = Look.dp(this, 8);
        int[] x = NoteQueue.across(w, Look.dp(this, 16), w - Look.dp(this, 16), Look.dp(this, 560));
        boolean live = seat != null && !ended && scanner == null;
        // (never on the touch screen worked by finger: above it upright, or none; the bar counts what isn't read)
        if (live && barTop >= 0 && picAt != null) return picAt[1] - gap - Look.dp(this, GameLayout.NOTE_DP) < topInset() ? null : new int[]{x[0], x[1], picAt[1] - gap, PhoneNotes.BOTTOM};
        if (live && barTop >= 0) return new int[]{x[0], x[1], barTop - gap, PhoneNotes.BOTTOM};
        if (live) return new int[]{x[0], x[1], Look.dp(this, TouchFace.BAR_DP) + Look.dp(this, 4), PhoneNotes.TOP};
        return new int[]{x[0], x[1], h - Look.dp(this, 48), PhoneNotes.BOTTOM};
    }

    /** Every second while a seat lives: the header (the TV's menu word runs out by itself), and Debug mode's line. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            PadConn s = seat;
            if (s == null || ended) return;
            header();
            bar();
            if (++ticks % 60 == 0 && store.debug()) {
                long now = s.bytesIn(), d = now >= lastBytes ? now - lastBytes : now;
                lastBytes = now;
                DebugLog.add(PadActivity.this, DebugLog.EVENT, "Controller only: " + d / 1024 + " KB received in the last minute");
            }
            main.postDelayed(this, 1000);
        }
    };

    // ---- the seat (PadSeat.Listener; main thread unless it says otherwise) -------------------------------------

    @Override public void seated(int index) {
        idx = index;
        if (index >= 0) {
            DebugLog.add(this, DebugLog.EVENT, "Touch controller: player " + (index + 1) + " (" + fam + ")");
            // (its name, now known). Not while away: the keeper already has the game and its countdown, and a
            // reconnect then would clear the countdown and start the keeper from the background.
            if (held && awayAt == 0 && PartyService.holds(this) && !game.isEmpty()) PartyService.holdGame(this, game, PadActivity.class, swiped);
        }
        header();
        arrange();
    }

    @Override public void people(String text) {
        DebugLog.add(this, DebugLog.EVENT, "Controller only: " + text);
        notice(text);
    }

    @Override public void chat(String from, String text) {
        lines.add(new String[]{from, text, ""});
        while (lines.size() > 40) lines.remove(0);
        if (notes != null) notes.message(from, text);
    }

    @Override public void tvMenu(boolean open) {
        // only a phone by the TV works its menu (the TV takes our presses only then): else the word changes nothing
        if (link == null || !link.byTheTv()) return;
        long now = SystemClock.uptimeMillis();
        boolean was = route.menuOpen(now);
        if (route.menu(open, now)) face.releaseAll(); // nothing stays held in the game under it
        if (open && touchOn && !screen.on()) touch(); // the buttons back: they work the menu (with the touch screen shown they never left)
        // the touch screen shown here takes no finger under the menu (a finger on it lets go): placed again as it opens
        // or closes, and when the TV stops saying it is open (PadRoute.MENU_MS)
        main.removeCallbacks(menuGone);
        if (open) main.postDelayed(menuGone, PadRoute.MENU_MS + 50);
        if (was != route.menuOpen(now) && screen.on()) arrange();
        header();
    }

    private final Runnable menuGone = this::arrange;

    @Override public void connection(boolean isUp) {
        up = isUp;
        if (isUp) everUp = true;
        header();
        DebugLog.add(this, DebugLog.EVENT, isUp ? "Controller only: connected" : "Controller only: connection lost, trying again");
    }

    @Override public void rumble(int ms) {
        if (!store.rumble() || store.padBuzz() == 0 || ms <= 0) return; // (S17: Vibration: Off on the strip stops it too)
        int d = Math.min(400, ms);
        face.rumbleUntil = SystemClock.uptimeMillis() + d; // (the face's own press buzzes wait meanwhile)
        TouchFace.vibrate(this, d);
    }

    @Override public void keys(boolean mineNow) {
        notice(mineNow ? "Keys and mouse are yours" : "Another phone has the keys and mouse now");
    }

    @Override public void ended(String why) { end(why); }

    @Override public void lobby(boolean wait) {
        waiting = wait;
        if (wait) face.releaseAll();
        header();
    }

    @Override public void game(String slug, String name, String con) {
        if (slug != null && !slug.isEmpty() && !slug.equals(this.slug)) { // another console: Touch is off again
            this.slug = slug;
            if (touchOn) { face.releaseAll(); letGoOfTouch(); touchOn = false; face.reload(); }
        }
        consoleFam = TouchFace.family(this, slug);
        String f = TouchFace.shown(store, consoleFam);
        boolean changed = !name.equals(game) && !name.isEmpty();
        if (!name.isEmpty()) game = name;
        console = con;
        title.setText(game.isEmpty() ? "A game" : game);
        if (!f.equals(fam)) { // the new game's console: its face
            face.releaseAll();
            fam = f;
            faceH = TouchFace.faceHeight(this, f);
            face.reload();
        }
        if (changed && everUp) notice("Now playing " + game);
        header();
        arrange();
    }

    @Override public void mediaPeople(java.util.Map<String, RoomMedia.Person> people) {
        RoomMedia rm = roomMedia;
        if (rm != null) rm.setPeople(people);
    }

    @Override public void mediaFrame(byte[] data, int len) {
        RoomMedia rm = roomMedia;
        if (rm != null) rm.onFrame(data, len);
    }

    @Override public void keyframeWanted() {
        MineControl m = mine;
        if (m != null) m.keyframe();
    }

    @Override public void roomOpen() {
        main.post(() -> {
            if (seat == null || ended) return;
            // (stepped away before the room was in: nothing starts in the background, Android refuses the camera
            // there and a mic would send whatever they went to; it starts when they are back, MineControl.back)
            if (mine == null) startMine(); else mine.announce();
        });
    }

    /** The seat is over: why, and Scan again / Done. Main thread. */
    private void end(String why) {
        if (ended) return;
        awake(false); // (S13: the game is over: the phone may sleep)
        DebugLog.add(this, DebugLog.EVENT, "Controller only: ended (" + why + ")");
        stopSeat();
        ended = true;
        message.setText(why);
        message.setVisibility(View.VISIBLE);
        buttons.setVisibility(View.VISIBLE);
        chipRow.setVisibility(View.GONE);
        if (notes != null) notes.read(); // (the game is over: its lines are no news any more)
        arrange();
    }

    /** Lets go of the seat, the room's media and mine (the face page stays for the next code). */
    private void stopSeat() {
        main.removeCallbacks(tick);
        main.removeCallbacks(awayOver);
        releaseAwayLock();
        awayAt = 0;
        face.releaseAll();
        screen.stop(); // (while there is still a seat to tell)
        picAt = null;
        MineControl m = mine;
        mine = null;
        if (m != null) m.stop();
        RoomMedia rm = roomMedia;
        roomMedia = null;
        if (rm != null) rm.stop();
        mediaLayer.removeAllViews();
        PadConn s = seat;
        seat = null;
        if (s != null) s.stop();
        unhold();
    }

    /** The player leaves on purpose (Leave, or away too long). */
    private void leave(String why) {
        DebugLog.add(this, DebugLog.EVENT, "Controller only: left (" + why + ")");
        stopSeat();
        finish();
    }

    // ---- presses (TouchFace.Sink): on the page's thread; the rest on the main thread --------------------------

    @Override public void button(int i, float v) {
        PadConn s = seat;
        if (s == null) return;
        if (i == 16) { // Home: never the game's. The TV's menu, else this screen's
            boolean tv = s.home(v);
            if (v > 0) main.post(() -> {
                if (tv) DebugLog.add(this, DebugLog.EVENT, "Game menu: Home on a touch controller (to the " + dev() + ")");
                else menu();
            });
            return;
        }
        if (route.button(i, v, SystemClock.uptimeMillis())) s.padFrame(0, i, v);
        else s.press(true, i, v);
    }

    @Override public void axis(int i, float v) {
        PadConn s = seat;
        if (s == null) return;
        if (route.axis(i, v, SystemClock.uptimeMillis())) s.padFrame(1, i, v);
        else s.press(false, i, v);
    }

    @Override public void key(String key, boolean down) {
        PadConn s = seat;
        if (s != null && !s.key(key, down) && down) main.post(this::noKeys);
    }

    @Override public void mouse(int dx, int dy) {
        PadConn s = seat;
        if (s != null && touchOn) { s.touch(dx, dy, touchMask); return; } // Touch: the TV's ring (the DS never comes here)
        if (s != null && !s.mouse(dx, dy)) main.post(this::noKeys);
    }

    @Override public void mouseButtons(int mask) {
        PadConn s = seat;
        if (s != null && touchOn) { touchMask = mask & 1; s.touch(0, 0, touchMask); return; }
        if (s != null && !s.mouseButtons(mask) && mask != 0) main.post(this::noKeys);
    }

    // ---- Touch (Michael, 2026-12-11: the DS and 3DS faces became the console's buttons only, as the Switch's) ----
    private String slug = "";
    private volatile boolean touchOn;
    private volatile int touchMask;

    /**
     * A touch held on the TV is let go of before Touch turns off (the TV's menu, the bar's Touch, another console).
     * The page's own release comes later and, with Touch off by then, went the mouse's way: until 0.27.86 the TV's
     * touch stayed pressed in the game.
     */
    private void letGoOfTouch() {
        PadConn s = seat;
        if (s != null && touchOn && touchMask != 0) s.touch(0, 0, 0);
        touchMask = 0;
    }

    /**
     * The bar's Touch: for a console with a touch screen (TouchFace.touchKind). The DS anywhere (its own pointer, by the
     * pad); the others only where the TV can be told (its Wi-Fi page, or its own code: PadConn.touch).
     */
    private boolean touchShown() {
        String k = TouchFace.touchKind(slug);
        if ("stylus".equals(k)) return true;
        return "mouse".equals(k) && link != null && (link.kind == PadLink.LAN || link.byTheTv());
    }

    /**
     * The bar's Touch tapped. Where the touch screen can show here (canScreen) it shows, touched on its picture, the
     * face as it is; the choice is kept for the console, as the game screen's is (Store.gameTouch). Elsewhere the
     * controller area becomes one touch surface (touchpad.html, PadTouch.touchSurface), or the face again.
     */
    @Override public void touch() {
        face.releaseAll();
        letGoOfTouch();
        touchOn = !touchOn && touchShown();
        if (canScreen()) {
            store.setGameTouch(consoleFam, touchOn);
            screenSaid(touchOn);
        }
        face.reload();
        arrange();
        bar();
    }

    /** Says where the console's two screens are now, and what changes it: the bar's Touch is the one switch. */
    private void screenSaid(boolean here) {
        notice(here ? "The lower screen is on your phone, the top one on the " + dev() + ". Touch puts both back on the " + dev() + "."
                : "Both screens are on the " + dev() + ". Touch brings the lower one to your phone.");
    }

    // ---- The touch screen on this phone (PadScreen) --------------------------------------------------------------
    // A DS or 3DS's lower screen, with Touch on, where this phone has a stream connection of its own (PadSeat: never
    // the TV's Wi-Fi page) and the TV whose code it scanned said it touches for it (PadConn.tvTouches: the TV that
    // started the game; a guest's TV never says so, and Touch stays the touch surface there). That TV shows the upper
    // screen alone meanwhile (StreamParty). Away from the app the picture stops coming.

    private boolean canScreen() {
        PadConn s = seat;
        PadLink l = link;
        return s != null && !ended && l != null && l.byTheTv() && s.canShow() && s.tvTouches() && PadScreen.has(slug);
    }

    /** The picture comes while Touch is on, it can show and the player is here; else it stops. Main thread. */
    private void syncScreen() {
        PadConn s = seat;
        boolean want = touchOn && scanner == null && awayAt == 0 && canScreen();
        if (want == screen.on()) return;
        if (want) screen.start(s, slug); else screen.stop();
        face.reload(); // (the face for it: see-through beside the picture sideways, or the touch surface again)
    }

    /** The TV touches for this phone: the touch screen can show here, and does when it did the last time (Store.gameTouch). */
    @Override public void tvTouches() {
        if (seat == null || ended) return;
        DebugLog.add(this, DebugLog.EVENT, "Controller only: the " + dev() + " touches for this phone: its touch screen can show here");
        if (!touchOn && canScreen() && store.gameTouch(consoleFam)) { face.releaseAll(); touchOn = true; screenSaid(true); }
        else if (!touchOn && canScreen()) screenSaid(false); // (a first time: that it can, and how)
        face.reload();
        arrange();
        bar();
    }

    private final PadScreen.Owner screenOwner = new PadScreen.Owner() {
        @Override public void pictureChanged() { arrange(); }
        @Override public boolean onFace(float x, float y) {
            View web = face.view();
            // (what is drawn of it, not its wider touch areas: the touch screen comes up to the drawings)
            return web.getVisibility() == View.VISIBLE && StreamTouchPad.inAny(face.drawn(0, web.getTop()), x, y);
        }
        @Override public void buzz(String kind) { face.buzz(kind); }
    };

    /** A key or the mouse touched while they aren't this phone's: said once what happens. */
    private void noKeys() {
        if (link == null) return;
        if (!link.byTheTv()) {
            if (keysSaid) return;
            keysSaid = true;
            notice("Keys and mouse work only with the code on the " + dev() + "'s own screen");
        } else if (!keysAsked) {
            keysAsked = true;
            notice("Asking for the keys and mouse…");
        }
    }

    @Override public void menu() {
        face.releaseAll();
        final PadConn s = seat;
        if (s == null || ended) return;
        final boolean voices = UiPrefs.padVoices(this, link.byTheTv());
        final List<String> items = new ArrayList<>();
        final List<Icons.Icon> icons = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (s.media()) { // (the TV's Wi-Fi page has no voices to play)
            items.add("Others' voices on " + Device.here(this) + ": " + (voices ? "On" : "Off"));
            icons.add(Icons.I.PEOPLE);
            acts.add(() -> {
                UiPrefs.setPadVoices(this, link.byTheTv(), !voices);
                RoomMedia rm = roomMedia;
                if (rm != null) rm.setMode(RoomMedia.CAMERAS | (!voices ? RoomMedia.VOICES : 0));
                notice(!voices ? "Others' voices play here" : "Others' voices are off here");
            });
            // the game screen's camera settings on this device (CameraPlace): each tap moves to the next choice
            final int layout = store.camLayout(), next = (layout + 1) % CameraPlace.LAYOUT_NAMES.length;
            items.add("Others' cameras: " + CameraPlace.LAYOUT_NAMES[layout]);
            icons.add(Icons.I.CAMERA);
            acts.add(() -> {
                store.setCamLayout(next);
                camsChanged("Others' cameras: " + CameraPlace.LAYOUT_NAMES[next]);
            });
            final int pct = store.camOpacity();
            int at = 0;
            for (int i = 0; i < CameraPlace.OPACITY.length; i++) if (CameraPlace.OPACITY[i] == pct) at = i;
            final int nextPct = CameraPlace.OPACITY[(at + 1) % CameraPlace.OPACITY.length];
            items.add("Camera opacity over the game: " + pct + "%");
            icons.add(Icons.I.CAMERA);
            acts.add(() -> {
                store.setCamOpacity(nextPct);
                camsChanged("Camera opacity over the game: " + nextPct + "%");
            });
            final boolean fade = store.camFade();
            items.add("Fade quiet cameras: " + (fade ? "On" : "Off"));
            icons.add(Icons.I.CAMERA);
            acts.add(() -> {
                store.setCamFade(!fade);
                camsChanged("Fade quiet cameras: " + (!fade ? "On" : "Off"));
            });
        }
        // the controller's settings: the strip on the controller itself (the same as the phone page's), where each
        // change shows at once
        items.add("Controller settings");
        icons.add(Icons.I.PAD);
        acts.add(face::settings);
        items.add("Leave the game");
        icons.add(Icons.I.PLAY);
        acts.add(() -> Dlg.confirm(this, "Leave the game?", "Your player seat is given back. The game goes on on the "
                + dev() + ".", "Stay", "Leave", false, () -> leave("Leave")));
        Ui.dialog(this, game.isEmpty() ? "Controller" : game)
                .setSubtitle((idx >= 0 ? "Player " + (idx + 1) + " " : "") + PadRoute.on(s.host(), dev()))
                .setItems(items.toArray(new CharSequence[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> {
                    d.dismiss();
                    acts.get(w).run();
                })
                .setNegativeButton("Close", null).show();
    }

    /** A camera setting changed here: said, and the tiles placed again now (the same settings as the game screen's). */
    private void camsChanged(String said) {
        RoomMedia rm = roomMedia;
        if (rm != null) rm.settingsChanged();
        notice(said);
        DebugLog.add(this, DebugLog.EVENT, "Cameras: " + said);
    }

    @Override public void hide() { } // (no Hide on this screen: the face is all there is)

    @Override public void mic() { toggleMine(false); }

    @Override public void cam() { toggleMine(true); }

    @Override public String chat() {
        try {
            JSONArray l = new JSONArray();
            for (int i = Math.max(0, lines.size() - 8); i < lines.size(); i++) {
                String[] x = lines.get(i);
                boolean me = !x[2].isEmpty();
                l.put(new JSONArray().put(me ? "You" : x[0]).put(Messages.shown(x[1])).put(me));
            }
            return new JSONObject().put("to", seat == null ? JSONObject.NULL : "everyone in this game").put("lines", l).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    @Override public void say(String text) {
        String t = text == null ? "" : text.trim();
        PadConn s = seat;
        if (t.isEmpty() || s == null) return;
        s.chat(t);
        lines.add(new String[]{"You", t, "1"});
    }

    @Override public void ready() {
        face.keyboard(Math.round(kb / getResources().getDisplayMetrics().density));
        arrange();
    }

    @Override public void keepMoved() { arrange(); }

    /** A setting changed in the controller's settings strip: kept, and the face laid out again at once. */
    @Override public void pref(String key, int v) {
        if (!TouchFace.setPref(store, key, v)) return;
        DebugLog.add(this, DebugLog.EVENT, "Touch controller: " + key + " " + v);
        String f = TouchFace.shown(store, consoleFam);
        if (!f.equals(fam)) { face.releaseAll(); fam = f; faceH = TouchFace.faceHeight(this, f); face.reload(); }
        face.buzz = store.padBuzz();
        if ("buzz".equals(key)) face.buzz("press");
        arrange();
    } // (friends' cameras keep off the face as it is laid out now)

    @Override public void chatShown(boolean on) {
        if (notes != null) notes.chat(on);
        arrange(); // the sheet's room, or the face's again
    }

    // ---- mic and camera (by the TV the TV never plays this phone's voice: it would echo) -----------------------

    private void startMine() {
        final PadConn s = seat;
        if (s == null || !s.media()) return;
        mine = new MineControl(this, new MineControl.Room() {
            @Override public boolean send(byte[] f) { return s.sendMedia(f); }
            @Override public boolean up() { return s.mediaUp(); }
            @Override public void action(JSONObject a) { s.action(a); }
        }, new MineControl.Screen() {
            @Override public void notice(String text) { PadActivity.this.notice(text); }
            @Override public void changed() { bar(); }
            @Override public void started() { // once a seat: the notice that your mic or camera is on, and how to turn it off
                bar();
                String t = MediaStart.notice(mineOn(false), mineOn(true), MediaStart.BAR);
                if (t != null && notes != null) notes.notice(t, 5000, false, null, true); // (once a seat: kept until seen)
            }
            @Override public boolean away() { return awayAt != 0; }
            @Override public boolean over() { return ended; }
        }, this::byTheTv, roomMedia);
        mine.start();
    }

    /** This phone scanned the TV's own code: it is by the TV. */
    private boolean byTheTv() { return link != null && link.byTheTv(); }

    private boolean mineOn(boolean cam) {
        MineControl m = mine;
        return m != null && m.on(cam);
    }

    private void toggleMine(boolean cam) {
        MineControl m = mine;
        if (m == null) { notice("Your " + (cam ? "camera" : "mic") + " can go on once you're in the game"); return; }
        m.toggle(cam);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        QrScanner q = scanner;
        if (q != null && q.permission(code, results)) return;
        MineControl.answered(mine, this, code, permissions, results);
    }

    // ---- the screen's life ----------------------------------------------------------------------------------------

    @Override
    public void onBackPressed() {
        if (scanner != null || ended || seat == null) { finish(); return; }
        if (face.chatOpen()) { face.closeChat(); return; } // an open chat closes first
        menu(); // leaving the game is always asked
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        Hangout.holdWhileUp(this, store); // the controller screen: still on Yosemite Arcade for the others
        Device.edges(getWindow());
        wifiLock = Ui.wifiLowLatency(this, wifiLock, true);
        QrScanner q = scanner;
        if (q != null) q.resume();
    }

    @Override
    protected void onPause() {
        resumed = false;
        Hangout.release(this);
        if (face != null) face.releaseAll(); // nothing stays held while the player isn't here
        wifiLock = Ui.wifiLowLatency(this, wifiLock, false);
        QrScanner q = scanner;
        if (q != null) q.pause();
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) Device.edges(getWindow()); // the system bars came back with the keyboard or a dialog: away again
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (awayAt != 0) comeBack();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (seat != null && !ended && !isFinishing() && awayAt == 0) goAway();
    }

    /** The player left the app: mic and camera off for now, friends' voices quiet; the seat waits awayMs. */
    private void goAway() {
        awayAt = SystemClock.elapsedRealtime();
        syncScreen(); // (the touch screen's picture stops coming: nobody looks, and the TV shows both screens again)
        MineControl m = mine;
        if (m != null) m.away();
        RoomMedia rm = roomMedia;
        if (rm != null) rm.pause(true);
        if (held) PartyService.away(this, System.currentTimeMillis() + awayMs, true);
        main.removeCallbacks(awayOver);
        main.postDelayed(awayOver, awayMs);
        try { // the screen off: without this the processor may sleep, and the seat's keep-alive with it
            awayLock = ((android.os.PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "arcade:pad");
            awayLock.setReferenceCounted(false);
            awayLock.acquire(awayMs + 10_000);
        } catch (Exception e) { awayLock = null; }
        DebugLog.add(this, DebugLog.EVENT, "Controller only: left the app, the seat waits " + awayMs / 1000 + " s");
    }

    private void comeBack() {
        long away = SystemClock.elapsedRealtime() - awayAt;
        awayAt = 0;
        main.removeCallbacks(awayOver);
        releaseAwayLock();
        if (held) PartyService.back(this);
        RoomMedia rm = roomMedia;
        if (rm != null) rm.pause(false);
        MineControl m = mine;
        if (m != null) m.back(); // (the room came in while away: they start now)
        arrange(); // (the touch screen's picture again, where it showed)
        DebugLog.add(this, DebugLog.EVENT, "Controller only: back after " + away / 1000 + " s");
    }

    /** Away for the whole wait: the seat is given back. */
    private final Runnable awayOver = () -> {
        if (awayAt == 0 || seat == null) return;
        String g = game.isEmpty() ? "the game" : game;
        boolean wasHeld = held && PartyService.holds(this); // (another game holds the keeper now: no word over it)
        leave("away " + awayMs / 1000 + " s");
        if (wasHeld) PartyService.gameEnded(this, "Gave back your player seat in " + g + " after " + PartyService.AWAY_SAYS + " away");
    };

    /** Swiped away from Recents while the seat waited: given back now. */
    private final Runnable swiped = () -> { if (!isDestroyed() && seat != null) leave("swiped away"); };

    private void releaseAwayLock() {
        android.os.PowerManager.WakeLock l = awayLock;
        awayLock = null;
        if (l != null) try { l.release(); } catch (Exception ignored) { }
    }

    @Override
    protected void onDestroy() {
        if (countedUp) { countedUp = false; MediaStart.game(false); }
        main.removeCallbacksAndMessages(null);
        if (notes != null) notes.stop();
        if (store != null) {
            stopSeat();
            hideScanner();
            if (face != null) face.destroy();
        }
        super.onDestroy();
    }

    // ---- pieces (design px from the long side: Look.k on a LongSide screen) ---------------------------------------

    private int px(float v) { return Look.px(this, v); }

    private TextView text(String s, float size, int color, int weight) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        t.setTypeface(Look.font(weight));
        return t;
    }

    /** Across the header, this many design px under the line before. */
    private LinearLayout.LayoutParams below(int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = px(top);
        return l;
    }

    /** A pill: the one primary (purple) action, or a quiet one. */
    private TextView button(String label, boolean primary, View.OnClickListener click) {
        TextView b = text(label, 30, Look.TEXT, 700);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(Look.round(this, primary ? Look.ACCENT : Look.RAISED, Look.TAP_N / 2f));
        b.setClickable(true);
        b.setOnClickListener(click);
        return b;
    }
}
