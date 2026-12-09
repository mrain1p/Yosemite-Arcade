package com.yosemite.arcade;

import android.Manifest;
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
 * This phone as a controller in a game on a TV: no picture, only the console's face (TouchFace) and a player seat
 * (PadConn): one of its own on the stream server with the room's chat, voices and cameras (PadSeat: the TV's https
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
    private FrameLayout root, mediaLayer;
    private LinearLayout head, chipRow, buttons;
    private TextView title, sub, chip, status, message;
    /** Messages and notices: the one strip, never over the controller or its bar (PhoneNotes). */
    private PhoneNotes notes;
    private TouchFace face;
    private QrScanner scanner;
    // (read on the room's and the face page's threads too)
    private volatile RoomMedia roomMedia;
    private volatile LocalMedia mine;
    private android.view.TextureView selfPic;

    private volatile PadLink link;
    private volatile PadConn seat;
    private final PadRoute route = new PadRoute();
    private String fam = "Default", game = "", console = "";
    private int faceH = 272, idx = -1;
    /** The keyboard's height on this device in px (Store.padKeyboard, a usual one before it was seen): the chat's quick pad is as tall. */
    private int kb;
    /** Lines not read yet (PhoneNotes): the count on the bar's Chat. */
    private int unread;
    private boolean up, everUp, ended, resumed, held, keysSaid, keysAsked, waiting;
    private final List<String[]> lines = new ArrayList<>(); // [from, text, "1" = said here]
    private long awayAt, awayMs = AWAY_MS, lastBytes;
    private boolean mineWaits; // the room came in while away: mic and camera start when the player is back (comeBack)
    private int ticks;
    private android.os.PowerManager.WakeLock awayLock;

    @Override public boolean turns() { return true; }

    // ---- start ---------------------------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Device.tv(this) || getIntent().getBooleanExtra(StreamActivity.EXTRA_KEEPER, false) && getIntent().getStringExtra(EXTRA_LINK) == null) {
            // (the game keeper's notification found no controller screen to bring back: the start screen)
            if (!Device.tv(this)) startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        Device.enter(this); // upright by default, turns with the phone (as its rotation lock says), the whole display
        store = new Store(this);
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
        root = new FrameLayout(this);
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

        face = new TouchFace(this, store.debug(), this);
        root.addView(face.view(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // friends' cameras: over the face (sideways it is drawn whole over the screen, and hid them), never over its
        // controls (TouchFace.keep, CameraPlace.clearOf); the tiles take no touch, so a finger beside them reaches the face
        mediaLayer = new FrameLayout(this);
        root.addView(mediaLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addOnLayoutChangeListener((v, l, t, r, bo, ol, ot, or, ob) -> main.post(this::arrange));
        root.getViewTreeObserver().addOnGlobalLayoutListener(this::keyboard);
        setContentView(root);
        Device.edges(getWindow());
        notes = new PhoneNotes(this, root, noteHost);
    }

    /** A code to play with: the seat is taken, the face and the header follow it. Main thread. */
    private void begin(PadLink l) {
        link = l;
        ended = false;
        idx = -1;
        up = everUp = waiting = false;
        keysSaid = keysAsked = false;
        lines.clear();
        game = l.game;
        console = l.console;
        fam = TouchFace.family(this, l.slug);
        faceH = TouchFace.faceHeight(this, fam);
        face.reload();
        title.setText(game.isEmpty() ? "A game" : game);
        message.setVisibility(View.GONE);
        buttons.setVisibility(View.GONE);
        chipRow.setVisibility(View.VISIBLE);
        String name = Hangout.me();
        name = name == null || name.isEmpty() ? "Phone" : name;
        if (l.kind == PadLink.LAN) { // the TV's own page: no room, so no cameras or voices
            seat = new PadLan(this, l, name, this);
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
        Library.WORK.execute(s::open);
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
        PartyService.holdGame(this, game, PadActivity.class);
        PartyService.onSwiped = swiped;
    }

    /** In a TV's game (a seat taken or being taken, also while the player is away): for Notify.game. Main thread. */
    boolean inSeat() { return seat != null && !ended; }

    /** Lets go of the keeper, only if this screen still holds it (a game started since holds it for itself). */
    private void unhold() {
        if (!held) return;
        held = false;
        if (PartyService.onSwiped == swiped) PartyService.onSwiped = null;
        PartyService.dropGame(this); // (does nothing when another screen took the keeper over)
    }

    // ---- the scanner ---------------------------------------------------------------------------------------

    private void scan() {
        if (scanner != null) return;
        scanner = new QrScanner(this, this);
        root.addView(scanner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (resumed) scanner.resume();
        arrange();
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
        int hv = scanner != null || !(tall || ended) ? View.GONE : View.VISIBLE;
        barTop = -1;
        if (head.getVisibility() != hv) head.setVisibility(hv);
        View web = face.view();
        int faceTop = h;
        if (live) {
            int ph = ViewGroup.LayoutParams.MATCH_PARENT;
            if (tall) {
                // (a face the player wants higher: that much stays empty under it)
                ph = TouchFace.uprightHeight(this, w, faceH) + TouchFace.liftPx(this, store.padLift());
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
            load(tall);
            bar();
        } else face.releaseAll();
        int fv = live ? View.VISIBLE : View.GONE;
        if (web.getVisibility() != fv) web.setVisibility(fv);
        RoomMedia rm = roomMedia;
        if (rm != null) {
            int top = head.getVisibility() == View.VISIBLE ? head.getBottom() : 0;
            // the room between the header and the controller; else (sideways, too thin) the top-right corner; never
            // over the face's controls or its bar (CameraPlace.clearOf)
            rm.box(w, h, live && tall && faceTop - top > px(120) ? new float[]{0, top, w, faceTop - top} : null,
                    live ? face.keep(0, tall ? faceTop : 0) : null);
            mediaLayer.setVisibility(live ? View.VISIBLE : View.GONE);
        }
        if (notes != null) notes.place();
    }

    /** Upright with the face shown: its top (the bar's), px from the screen's top; -1 otherwise (arrange). */
    private int barTop = -1;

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
            face.load(fam, tall, new JSONObject().put("tall", tall).put("max", TouchFace.MAX).put("solid", true).put("hide", false)
                    .put("lift", tall ? TouchFace.LIFT_DP[store.padLift()] : 0).put("spread", store.padSpread()));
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
                    .put("micOn", mineOn(false)).put("camOn", mineOn(true)));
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
        if (root == null || isFinishing() || Dlg.topFor(this) != null) return null;
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return null;
        int gap = Ui.dp(this, 8);
        int[] x = NoteQueue.across(w, Ui.dp(this, 16), w - Ui.dp(this, 16), Ui.dp(this, 560));
        boolean live = seat != null && !ended && scanner == null;
        if (live && barTop >= 0) return new int[]{x[0], x[1], barTop - gap, PhoneNotes.BOTTOM};
        if (live) return new int[]{x[0], x[1], Ui.dp(this, TouchFace.BAR_DP) + Ui.dp(this, 4), PhoneNotes.TOP};
        return new int[]{x[0], x[1], h - Ui.dp(this, 48), PhoneNotes.BOTTOM};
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
            if (held && awayAt == 0 && PartyService.holds(this) && !game.isEmpty()) PartyService.holdGame(this, game, PadActivity.class);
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
        if (route.menu(open, SystemClock.uptimeMillis())) face.releaseAll(); // nothing stays held in the game under it
        header();
    }

    @Override public void connection(boolean isUp) {
        up = isUp;
        if (isUp) everUp = true;
        header();
        DebugLog.add(this, DebugLog.EVENT, isUp ? "Controller only: connected" : "Controller only: connection lost, trying again");
    }

    @Override public void rumble(int ms) {
        if (!store.rumble() || ms <= 0) return;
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
        String f = TouchFace.family(this, slug);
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
        LocalMedia m = mine;
        if (m != null) m.keyframe();
    }

    @Override public void roomOpen() {
        main.post(() -> {
            if (seat == null || ended) return;
            // stepped away before the room was in: nothing starts in the background (Android refuses the camera there,
            // and a mic would send whatever they went to); it starts when they are back (comeBack)
            if (mine == null && awayAt != 0) mineWaits = true;
            else if (mine == null) startMine(); else mine.announce();
        });
    }

    /** The seat is over: why, and Scan again / Done. Main thread. */
    private void end(String why) {
        if (ended) return;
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
        mineWaits = false;
        face.releaseAll();
        LocalMedia m = mine;
        mine = null;
        if (m != null) m.stop();
        selfPic = null;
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
        if (s != null && !s.mouse(dx, dy)) main.post(this::noKeys);
    }

    @Override public void mouseButtons(int mask) {
        PadConn s = seat;
        if (s != null && !s.mouseButtons(mask) && mask != 0) main.post(this::noKeys);
    }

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
        // comfort, kept for this phone: a tap goes to the next choice
        final int lift = store.padLift(), buzz = store.padBuzz();
        items.add("Controller height: " + TouchFace.LIFT_NAMES[lift]);
        icons.add(Icons.I.PAD);
        acts.add(() -> {
            store.setPadLift((lift + 1) % TouchFace.LIFT_NAMES.length);
            arrange();
            notice("Controller height: " + TouchFace.LIFT_NAMES[store.padLift()]);
        });
        final int spread = store.padSpread();
        items.add("Button spread: " + TouchFace.SPREAD_NAMES[spread]);
        icons.add(Icons.I.PAD);
        acts.add(() -> {
            store.setPadSpread((spread + 1) % TouchFace.SPREAD_NAMES.length);
            arrange();
            notice("Button spread: " + TouchFace.SPREAD_NAMES[store.padSpread()]);
        });
        items.add("Press buzz: " + TouchFace.BUZZ_NAMES[buzz]);
        icons.add(Icons.I.GAUGE);
        acts.add(() -> {
            store.setPadBuzz((buzz + 1) % TouchFace.BUZZ_NAMES.length);
            face.buzz = store.padBuzz();
            face.buzz(12); // (how it feels now)
            notice("Press buzz: " + TouchFace.BUZZ_NAMES[store.padBuzz()]);
        });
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

    @Override public void keepMoved() { arrange(); } // (friends' cameras keep off the face as it is laid out now)

    @Override public void chatShown(boolean on) {
        if (notes != null) notes.chat(on);
        arrange(); // the sheet's room, or the face's again
    }

    // ---- mic and camera (by the TV the TV never plays this phone's voice: it would echo) -----------------------

    private void startMine() {
        final PadConn s = seat;
        if (s == null || !s.media()) return;
        mine = new LocalMedia(this, new LocalMedia.Sink() {
            @Override public boolean frame(byte[] f) { return s.sendMedia(f); }
            @Override public boolean up() { return s.mediaUp(); }
            @Override public void state(String kind, boolean on) {
                try { s.action(new JSONObject().put("action", kind + "_state").put("state", on ? 1 : 0)); } catch (Exception ignored) { }
                if ("video".equals(kind)) main.post(() -> selfView(on));
                // every way a mic or camera goes on or off (a switch, a camera that stopped): the bar shows what runs
                main.post(() -> { if (!ended) bar(); });
            }
            @Override public void selfChanged() { main.post(() -> selfView(mineOn(true))); }
            @Override public void micStopped(String why) { main.post(() -> { if (!ended) { notice(why); bar(); } }); } // (RM-D3)
            @Override public void stopped(String why, boolean ran) {
                // (a failed start is saved as off by LocalMedia itself now)
                main.post(() -> {
                    if (ended) return;
                    notice(why);
                    bar(); // the camera button says Off
                });
            }
        });
        // nothing starts while Android asks: no mic live behind a question that covers the bar showing it off
        String[] ask = LocalMedia.startAsk(this, byTheTv());
        if (ask.length > 0) { requestPermissions(ask, LocalMedia.START_ASK); return; } // (both start once answered)
        mineStart();
        mineStarted();
    }

    /**
     * Your mic and camera as you left them (Store: on a phone, on until you turned one off), but by the TV the mic
     * stays off until you turn it on: it would carry the TV's sound to the others. What is already on stays. The
     * event log says why the mic starts off.
     */
    private void mineStart() {
        LocalMedia m = mine;
        if (m == null) return;
        if (!m.micOn()) {
            String micWhy = LocalMedia.micOff(this, byTheTv());
            DebugLog.add(this, DebugLog.EVENT, "Your mic: " + (micWhy == null ? "on at the start" : "off (" + micWhy + ")"));
            if (micWhy == null) m.setMic(true);
        }
        if (!m.camOn() && store.sendCam() && LocalMedia.allowed(this, Manifest.permission.CAMERA)) m.setCam(true);
    }

    /** Once a seat: the notice that your mic or camera is on, and how to turn it off. */
    private void mineStarted() {
        bar();
        String t = MediaStart.notice(mineOn(false), mineOn(true), MediaStart.BAR);
        if (t != null && notes != null) notes.notice(t, 5000, false, null, true); // (once a seat: kept until seen)
    }

    /** This phone scanned the TV's own code: it is by the TV. */
    private boolean byTheTv() { return link != null && link.byTheTv(); }

    private boolean mineOn(boolean cam) {
        LocalMedia m = mine;
        return m != null && (cam ? m.camOn() : m.micOn());
    }

    private void toggleMine(boolean cam) {
        LocalMedia m = mine;
        if (m == null) { notice("Your " + (cam ? "camera" : "mic") + " can go on once you're in the game"); return; }
        boolean on = !(cam ? m.camOn() : m.micOn());
        String perm = cam ? Manifest.permission.CAMERA : Manifest.permission.RECORD_AUDIO;
        if (on && !LocalMedia.allowed(this, perm)) {
            requestPermissions(new String[]{perm}, cam ? 42 : 41);
            return;
        }
        setMine(cam, on);
    }

    private void setMine(boolean cam, boolean on) {
        LocalMedia m = mine;
        if (m == null) return;
        boolean ok = cam ? m.setCam(on) : m.setMic(on);
        store.chose(cam, on, ok, byTheTv());
        if (on && !ok) notice(m.problem);
        else if (on) notice(cam ? "Your camera is on: the others see you" : "Your mic is on: the others hear you");
        bar();
        DebugLog.add(this, DebugLog.EVENT, (cam ? "Your camera " : "Your mic ") + (on && ok ? "on" : "off"));
    }

    /** While your camera is on, your own picture first among the camera tiles ("You"; LocalMedia.selfPicture). */
    private void selfView(boolean on) {
        LocalMedia m = mine;
        RoomMedia rm = roomMedia;
        if (rm == null) return;
        boolean want = on && m != null && m.camOn() && m.canPreview() && !ended;
        if (want == (selfPic != null)) return;
        if (!want) {
            selfPic = null;
            rm.self(null);
            return;
        }
        selfPic = m.selfPicture(this, x -> selfPic == x);
        rm.self(selfPic);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        QrScanner q = scanner;
        if (q != null && q.permission(code, results)) return;
        if (code == LocalMedia.START_ASK) { // what Android allowed starts; a refusal stays off quietly (and is remembered)
            LocalMedia.startAsked(this, permissions, results);
            if (mine == null || ended) return;
            mineStart();
            mineStarted();
            return;
        }
        if (code != 41 && code != 42) return;
        boolean granted = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (granted) setMine(code == 42, true);
        else notice("Without that, the others can't " + (code == 42 ? "see" : "hear") + " you");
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
        Device.edges(getWindow());
        QrScanner q = scanner;
        if (q != null) q.resume();
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (face != null) face.releaseAll(); // nothing stays held while the player isn't here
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
        LocalMedia m = mine;
        if (m != null) m.pause();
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
        LocalMedia m = mine;
        if (mineWaits) { mineWaits = false; if (m == null && seat != null && !ended) startMine(); } // the room came in while away
        else if (m != null && m.resume()) bar();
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
