package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where Yosemite Arcade starts (the TV's home screen launches this). With a server it shows nothing itself and goes
 * straight to the screen picked in Settings (the library, unless changed). Without one it is the first run's step 1
 * (board "Main", design/first-run-build.md, Piece 1): the step header, "Your games, on this TV.", a card for each server
 * saved or found on this network (and typed), then "Got an invite?" and "Type an address". On a TV the focused card is
 * the way forward: OK on a server goes on to the sign-in (SignInActivity, the first run's) in one press, over the tiles
 * of WelcomeArt. Upright on a phone a tap picks a card and the pinned Next goes on (SetupSteps.pinned).
 */
public class StartActivity extends TvActivity {

    private static final int REQ_SIGNIN = 2, REQ_INVITE = 3;

    private Store store;
    private Discovery discovery;
    private ToolsUi t;
    private LibraryUi ui;
    private SetupSteps steps;
    private LinearLayout list;
    /** next: a phone's pinned Next (a TV has none: OK on a card goes on); again: Search again, once the search ended. */
    private TextView next, again;
    private View typedRow, inviteRow;
    /** Shown while no server is listed: how the search goes, or that nothing answered. */
    private View waitCard;
    private TextView waitTitle, waitSub;
    private final List<Choice> choices = new ArrayList<>();
    private Choice picked;
    private int found, scanPct;
    private boolean scanDone, scanning;
    /** A key was pressed: a server that answers later no longer takes the focus. */
    private boolean userMoved;
    private String scanNote;

    /** One server you can pick: a saved one, one found on the network, or one you typed. */
    private static final class Choice {
        Store.Server saved;
        Romm.Probe probe;
        String title, sub;
        /** Typed in the form: its home and / or away address as checked, and the name given (each may be null). */
        ServerForm.Result home, away;
        String typedName;
        /** For found / typed servers: the parts of the line under the name. */
        String addr, version, of;
        int consoles;
        View row;
        TextView titleView, subView, noteView;

        /** It is at this address (one spelling, Romm.origin). */
        boolean has(String base) {
            return (saved != null && (Romm.sameOrigin(base, saved.local) || Romm.sameOrigin(base, saved.remote)))
                    || (probe != null && Romm.sameOrigin(base, probe.base))
                    || Romm.sameOrigin(base, ServerForm.saved(home)) || Romm.sameOrigin(base, ServerForm.saved(away));
        }

        /** Found on the network (not typed, not saved): its card says so in place of its address. */
        boolean found() { return saved == null && probe != null && home == null && away == null; }

        String line() {
            StringBuilder b = new StringBuilder(found() ? "Found on this network" : addr);
            if (version != null && !version.isEmpty()) b.append(" · RomM ").append(version);
            if (consoles > 0) b.append(" · ").append(consoles).append(consoles == 1 ? " console" : " consoles");
            if (of != null) b.append(" · another address of ").append(of);
            return b.toString();
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        // rebuilt by Android while the code screen was on top: still the set-up (the picked server is already
        // active by then, but the answer of the code screen decides where to go)
        if (store.active() == null || (b != null && b.getBoolean(STATE_SETUP))) setup();
        else go();
    }

    private static final String STATE_SETUP = "arcade.setup";

    /**
     * On a phone the first-run set-up turns (it has an upright layout). Otherwise this screen draws nothing: it passes
     * you on and closes in onCreate, so it asks for no way up of its own and the screen it opens decides (the
     * library, Who's playing and Settings open the way the phone is held; RomM's website, as start screen, sideways,
     * one turn from the launcher's upright start, as a screen declared sideways in the manifest would also be).
     */
    @Override
    public boolean turns() { return true; }

    @Override
    String backTitle() { return null; }

    /** The phone turned during the set-up: the same views (what is picked, the search) take the form's sizes. */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm) arrangeSetup();
    }

    private LinearLayout setupCol, setupInner, setupMore;
    private TextView setupTitle, setupLine;
    private View setupEyebrow, setupPinned;

    /**
     * The column for the form: a TV's (and a phone held sideways) the board's 860 px column at the left, the header
     * across the top at the safe area and the eyebrow at 210; upright on a phone one column between the page's edges
     * (Look.edge), the title smaller, the two small cards one under the other, and room at the foot for the pinned
     * buttons. Only places and sizes change: a turn builds nothing again (rule 16).
     */
    private void arrangeSetup() {
        if (setupCol == null) return;
        boolean n = Look.narrow(this);
        int in = ui.inset(), side = t.px(Look.safeX(this, Look.edge(this)));
        int foot = setupPinned == null ? t.px(Look.safeY(this, 40))
                : t.px(n ? 56 + 96 + Look.HAND_N + 32 : 40 + 76 + 32) + 2 * in; // (the pinned buttons' room)
        setupCol.setPadding(side, t.px(Look.safeY(this, n ? 88 : 54)), side, foot);
        steps.arrange();
        setupTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(n ? 68 : 76));
        Look.lineHeight(setupTitle, n ? 1.1f : 1.04f);
        width(setupInner, n ? ViewGroup.LayoutParams.MATCH_PARENT : t.px(860));
        width(setupLine, n ? ViewGroup.LayoutParams.MATCH_PARENT : t.px(760));
        LinearLayout.LayoutParams el = (LinearLayout.LayoutParams) setupEyebrow.getLayoutParams();
        el.topMargin = t.px(n ? 64 : 100); // (wide: the header ends at 110, the eyebrow is at 210)
        setupEyebrow.setLayoutParams(el);
        setupMore.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < setupMore.getChildCount(); i++) {
            View c = setupMore.getChildAt(i);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(n ? ViewGroup.LayoutParams.MATCH_PARENT : 0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, n ? 0 : 1);
            if (i > 0) {
                if (n) cl.topMargin = t.px(18) - 2 * in;
                else cl.leftMargin = t.px(18) - 2 * in;
            }
            c.setLayoutParams(cl);
        }
        if (setupPinned != null) SetupSteps.arrangePinned(this, ui, setupPinned);
    }

    private static void width(View v, int w) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        lp.width = w;
        v.setLayoutParams(lp);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (t != null) out.putBoolean(STATE_SETUP, true);
    }

    @Override
    protected void onDestroy() {
        if (discovery != null) discovery.cancel();
        super.onDestroy();
    }

    @Override
    protected boolean keys(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) userMoved = true;
        return super.keys(e);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if ((req != REQ_SIGNIN && req != REQ_INVITE) || !alive()) return;
        if (result == RESULT_OK) {
            // signed in during the first run: its steps after the sign-in (Check, Make it yours, the Tour) come next
            if (FirstRun.open(this, false)) { if (discovery != null) discovery.cancel(); finish(); return; }
            go();
            return;
        }
        // (RomM's website sign-in: the library's safety net opens the first run's steps once it is signed in)
        if (result == SignInActivity.RESULT_WEB) {
            // RomM's own web sign-in (password or its phone QR) in the website view
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            finish();
            return;
        }
        // Back from the sign-in: pick another server here (the one picked stays saved)
        if (t == null) { setup(); return; }
        if (req == REQ_INVITE) { // (the search stopped when the invite screen opened)
            if (!scanDone && !scanning) scan();
            inviteRow.requestFocus();
            return;
        }
        if (!scanDone && !scanning) scan(); // the search stopped when the sign-in opened
        focusForward();
    }

    @Override
    public void onBackPressed() {
        if (discovery != null) discovery.cancel();
        super.onBackPressed();
    }

    /**
     * The debug test hooks (the extras read in go()) count only with Debug mode on and when the start came through
     * DebugStart, the door only adb can open (Phase 5 X5). StartActivity itself is exported for the launcher.
     */
    private boolean hooks() { return store.debug() && DebugStart.came(getIntent()); }

    private void go() {
        if (discovery != null) discovery.cancel();
        scanning = false; // (a cancelled search never says it's done: Back from the sign-in searches again)
        // test hook (debug mode only): --ei firstRun 3|4|5 owes that first-run step (Check, Make it yours, the Tour) and
        // opens it, for screenshots beside the boards
        int firstRun = getIntent().getIntExtra("firstRun", 0);
        if (hooks() && FirstRun.known(firstRun) != FirstRun.NONE) FirstRun.reached(this, firstRun);
        // the first run is not over: its steps after the sign-in, or (a server saved, then Back and the app opened
        // again) the first run's sign-in again, never the library's, which shows the typed code
        if (FirstRun.owed(this) != FirstRun.NONE) {
            if (FirstRun.open(this, false)) { finish(); return; }
            if (store.active() != null && !FirstRun.signedIn(store)) {
                startActivityForResult(FirstRun.tag(this, new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_SETUP, true)), REQ_SIGNIN);
                return;
            }
        }
        int start = store.startScreen();
        if (start == 1) {
            // RomM's website on top of the library, so Back from it lands in the library
            startActivity(new Intent(this, LibraryActivity.class));
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } else {
            startActivity(new Intent(this, LibraryActivity.class));
            if (start == 2) startActivity(new Intent(this, SettingsActivity.class));
        }
        Profiles.finishAdding(this); // (an "Add someone" the last run left half done: back to who it was)
        // more than one person uses this TV: "Who's playing?" first (Back keeps the one from last time)
        // (not while a party runs in the background: the app was only brought back, the same person carries on)
        if (Profiles.askAtStart(this) && !Party.in()) startActivity(new Intent(this, ProfilesActivity.class).putExtra(ProfilesActivity.EXTRA_AT_START, true));
        // For testing over adb, in debug mode only: `am start -n com.yosemite.arcade/.StartActivity --ei rom 123`
        // opens that game's page (the other screens can't be started from outside the app).
        // test hook (debug mode only): --es playing "Name|Game|romId|platform|container" shows that entry in the
        // library's "Playing now on your server" row, as if another user had opened a game to others
        // test hook (debug mode only): --es token <RomM device token> signs this TV in as that token's user
        // (web sign-in cookies are dropped first), to try a second player without typing a password
        String token = getIntent().getStringExtra("token");
        if (token != null && !token.isEmpty() && hooks() && store.active() != null && Party.in()) {
            // (the party question can't be asked from here: a sign-in from outside never ends a party)
            DebugLog.add(this, DebugLog.EVENT, "Debug: sign-in by a start command refused, this TV is in a party");
            Toasts.show(this, "Not signed in by the test command: " + Device.here(this) + " is in a party", Toasts.WARN);
        } else if (token != null && !token.isEmpty() && hooks() && store.active() != null) {
            DebugLog.add(this, DebugLog.EVENT, "Debug: this TV was signed in by a start command (Debug mode is on)");
            Toasts.show(this, "Signed in by a test command (Debug mode is on)", Toasts.WARN);
            // that token in place of whoever was signed in, the web sign-in dropped (rule 2: the one writer of who)
            Auth.replace(this, store.active(), Auth.SignIn.withoutWeb(token));
        }
        // test hook (debug mode only): --es codec h265enc|av1enc asks the seat for that encoder in games started in
        // this run of the app ('' is H.264 again), to measure a format on this device
        String codec = getIntent().getStringExtra("codec");
        if (codec != null && hooks()) StreamActivity.debugEncoder = codec.isEmpty() ? null : codec;
        // test hooks (debug mode only), for timing trials on this device in games started in this run of the app ('' clears):
        // --es settings '{"video_streaming_mode":true}' sends those SETTINGS keys to the seat over the app's own (Turbo,
        // crf, paint-over); --es probe "n=20,keys=down/up,region=x0:y0:x1:y1" is what F12's press-to-picture probe does
        String settings = getIntent().getStringExtra("settings");
        if (settings != null && hooks()) StreamActivity.debugSettings = settings.trim().isEmpty() ? null : settings;
        String probe = getIntent().getStringExtra("probe");
        if (probe != null && hooks()) StreamActivity.debugProbe = probe.trim().isEmpty() ? null : probe;
        // test hook (debug mode only): --es sound slowfirst opens games on the slow sound output, as when the fast one
        // is taken, so the move to the fast one can be watched; --es sound slow keeps them there (what the player is told)
        String sound = getIntent().getStringExtra("sound");
        if (sound != null && hooks() && NativeAudio.AVAILABLE) {
            NativeAudio.debugSlowFirst(sound.startsWith("slow"));
            AudioEngine.debugStaySlow = sound.equals("slow");
        }
        String playing = getIntent().getStringExtra("playing");
        if (playing != null && hooks()) LibraryActivity.debugPlaying = playing;
        int rom = getIntent().getIntExtra("rom", 0);
        if (rom > 0 && hooks()) Library.openPage(this, rom);
        // test hook (debug mode, phones and tablets only): --es padlink '<a TV's controller code>' opens the controller
        // screen with it (read off the TV's screen with tests/device/QrRead.java); --ei padaway <s> shortens the wait
        // after leaving the app
        String padLink = getIntent().getStringExtra("padlink");
        if (padLink != null && hooks() && Device.touch(this)) {
            startActivity(new Intent(this, PadActivity.class).putExtra(PadActivity.EXTRA_LINK, padLink)
                    .putExtra(PadActivity.EXTRA_AWAY_S, getIntent().getIntExtra("padaway", 0)));
        }
        // test hook (debug mode only): --ez party true opens a party of this TV's own a few seconds in (the app
        // itself only starts one by inviting someone, and a test often has nobody to invite)
        if (getIntent().getBooleanExtra("party", false) && hooks()) debugParty(new android.os.Handler(android.os.Looper.getMainLooper()), 0);
        // test hook (debug mode only): --ez edges true opens Screen edges (the TV-safe line's marks) straight away
        if (getIntent().getBooleanExtra("edges", false) && hooks()) startActivity(new Intent(this, ScreenEdgesActivity.class));
        // test hook (debug mode only): --es popup <key> shows that sample pop-up (Popups) over the library, for a
        // screenshot; --es popup list opens the screen that lists them all
        String popup = getIntent().getStringExtra("popup");
        if (popup != null && hooks()) {
            if (Popups.find(popup) == null) startActivity(new Intent(this, PopupsActivity.class));
            else Popups.whenInFront(popup, new android.os.Handler(android.os.Looper.getMainLooper()), 0);
        }
        finish();
    }

    /** The --ez party hook: from 8 s in, once one of our screens is in front (a cold start may take longer), up to 40 s. */
    private static void debugParty(final android.os.Handler h, final int tries) {
        h.postDelayed(() -> {
            android.app.Activity f = PlayingWatch.front();
            if (Ui.alive(f)) f.startActivity(Party.screen(f));
            else if (tries < 16) debugParty(h, tries + 1);
            else android.util.Log.w("ArcadeTV", "Debug: --ez party found none of our screens in front");
        }, tries == 0 ? 8000 : 2000);
    }

    // ---- the first-run screen ------------------------------------------------------------------------------

    private void setup() {
        FirstRun.owe(this); // a new device: Check, Make it yours and the Tour follow the sign-in
        t = new ToolsUi(this);
        ui = t.ui;
        steps = new SetupSteps(this, ui);
        final boolean tv = Device.tv(this);
        int in = ui.inset();
        FrameLayout content = t.frame("OK", "Continue", "Back", "Leave");
        if (tv) {
            // the tiles fill the screen behind the page; the hints' keys lie over them (no bar of their own here)
            t.root.addView(new WelcomeArt(this), 0, ToolsUi.fill());
            View bar = t.root.getChildAt(t.root.getChildCount() - 1);
            if (bar != content) bar.setBackground(null);
        }
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        sv.setClipChildren(false);
        sv.setFillViewport(true);
        content.addView(sv, ToolsUi.fill());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        setupCol = col; // (its padding is arrangeSetup's: a TV's safe area, a phone's edges)
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // the step header (step 1 showing), across the top
        col.addView(steps.bar(SetupSteps.SERVER, null, null),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setClipChildren(false);
        inner.setClipToPadding(false);
        setupInner = inner;
        col.addView(inner, new LinearLayout.LayoutParams(t.px(860), ViewGroup.LayoutParams.WRAP_CONTENT));
        setupEyebrow = ui.eyebrow("Welcome");
        inner.addView(setupEyebrow, LibraryUi.wrap());
        TextView h = ui.text((tv ? "Your games,\non " : "Your games, on ") + Device.here(this) + ".", 76, Look.TEXT, 700);
        h.setLetterSpacing(-.01f);
        Look.lineHeight(h, 1.04f);
        setupTitle = h;
        inner.addView(h, ToolsUi.top(t.px(14)));
        setupLine = ui.text(tv ? "Yosemite Arcade plays a RomM game library. Pick the server to play from. "
                + "Next you sign in with your phone, with nothing to type here."
                : "Yosemite Arcade plays a RomM game library. Pick the server to play from.", 24, Look.MUTED, 400);
        Look.lineHeight(setupLine, 1.45f);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(t.px(760), ViewGroup.LayoutParams.WRAP_CONTENT);
        pl.topMargin = t.px(22);
        inner.addView(setupLine, pl);

        // the servers: a card each (saved, found, typed); while there is none, one that says how the search goes
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        list.setClipToPadding(false);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        xl.topMargin = t.px(40) - in;
        xl.leftMargin = xl.rightMargin = -in; // (the cards' focus rings: their own room around them)
        inner.addView(list, xl);
        waitCard = waitCard();
        list.addView(waitCard, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        for (Store.Server s : store.servers()) {
            Choice c = new Choice();
            c.saved = s;
            c.title = s.displayName();
            c.sub = "Saved · " + s.summary();
            addChoice(c);
        }

        // a friend's invite (a TV: a code to scan, the link pasted on the phone), or an address typed: two small cards
        LinearLayout more = new LinearLayout(this);
        more.setClipChildren(false);
        more.setClipToPadding(false);
        setupMore = more;
        inviteRow = smallCard(Icons.I.LINK, Look.LAVENDER, "Got an invite?",
                tv ? "Set up from your phone" : "A link a friend sent you to their server", this::invite);
        typedRow = smallCard(Icons.I.KEYBOARD, Look.MUTED, "Type an address", "A server somewhere else", this::typeAddress);
        more.addView(inviteRow);
        more.addView(typedRow);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ml.topMargin = t.px(22) - 2 * in;
        ml.leftMargin = ml.rightMargin = -in;
        inner.addView(more, ml);

        // Search again (quiet), once the search of the network has ended; a phone's Next pinned at the foot with it.
        // A TV has no purple button here: the focused card is the way forward.
        again = ui.button(LibraryUi.TERTIARY, "Search again", null, this::searchAgain);
        again.setVisibility(View.GONE);
        if (tv) {
            LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) again.getLayoutParams();
            al.topMargin = t.px(14) - in;
            al.leftMargin = -in;
            inner.addView(again, al);
        } else {
            next = ui.button(LibraryUi.PRIMARY, "Next", null, this::next);
            setupPinned = SetupSteps.pinned(this, ui, next, again);
            content.addView(setupPinned);
        }
        arrangeSetup();

        if (!choices.isEmpty()) pick(choices.get(0), false);
        showState();
        (choices.isEmpty() ? typedRow : choices.get(0).row).requestFocus();
        scan();
    }

    /**
     * A server's card (board "Main"): its icon in a 72 px tile, the name (32/700) over where it is from (20 MUTED), the
     * https note under them in amber when it has no https address, and "Ready" in green when it answered (found or
     * typed; a saved one wasn't asked). A TV grows it from its left side while focused.
     */
    private View card(Choice c, Runnable click) {
        int in = ui.inset();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(t.px(30) + in, t.px(26) + in, t.px(30) + in, t.px(26) + in);
        r.setMinimumHeight(t.px(Look.HAND_N) + 2 * in);
        face(r, false);
        Look.noShadow(r);
        r.addView(ui.iconTile(Icons.I.SERVER, Look.TEXT, 72, 36, 18, Look.RAISED));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView tt = ui.text(shown(c), 32, Look.TEXT, 700);
        tt.setSingleLine(true);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(tt);
        TextView ss = ui.text(c.sub, 20, Look.MUTED, 400);
        ss.setSingleLine(true);
        ss.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(ss, ToolsUi.top(t.px(6)));
        // what a server leaves out without an https address, and that it can be added later
        TextView note = ui.text(Romm.NO_HTTPS + " Add it later in Settings › Server & sign-in.", 18, Look.AMBER, 400);
        Look.lineHeight(note, 1.4f);
        note.setVisibility(hasHttps(c) ? View.GONE : View.VISIBLE);
        labels.addView(note, ToolsUi.top(t.px(8)));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ll.leftMargin = t.px(24);
        r.addView(labels, ll);
        LinearLayout ready = new LinearLayout(this);
        ready.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(Look.oval(Look.GREEN));
        ready.addView(dot, new LinearLayout.LayoutParams(t.px(12), t.px(12)));
        TextView rt = ui.text("Ready", 19, Look.GREEN, 700);
        LinearLayout.LayoutParams rtl = LibraryUi.wrap();
        rtl.leftMargin = t.px(10);
        ready.addView(rt, rtl);
        ready.setVisibility(c.saved == null ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams rl = LibraryUi.wrap();
        rl.leftMargin = t.px(24);
        r.addView(ready, rl);
        ui.clickable(r, click);
        Look.lift(r, 1.02f);
        // (the board grows it from its left side: the pivot follows the card's size)
        r.addOnLayoutChangeListener((v, l, tp, rt2, b, ol, ot, or, ob) -> {
            v.setPivotX(0);
            v.setPivotY((b - tp) / 2f);
        });
        c.titleView = tt;
        c.subView = ss;
        c.noteView = note;
        return r;
    }

    /** A card's face: the card colour, or (picked, upright on a phone) the chosen fill; the white ring on focus. */
    private void face(View r, boolean chosen) {
        r.setBackground(Look.control(this, ui.round(chosen ? LibraryUi.onFill() : Look.CARD, 22), 22));
    }

    /** The card's name, line and https note again, after the network or the form told more. */
    private void shownAgain(Choice c) {
        if (c.titleView == null) return;
        c.titleView.setText(shown(c));
        c.subView.setText(c.sub);
        c.noteView.setVisibility(hasHttps(c) ? View.GONE : View.VISIBLE);
    }

    /**
     * What a card calls its server, short (newName's rule): a saved one's name, the name typed, its name on the network
     * ("Yosemite" for "RomM on Yosemite"), the saved server it is another address of, else "RomM".
     */
    private static String shown(Choice c) {
        if (c.saved != null) return c.saved.displayName();
        if (c.typedName != null) return c.typedName;
        return c.title.startsWith("RomM on ") ? c.title.substring("RomM on ".length()) : c.title;
    }

    /** The card while no server is listed (nothing to press): how far the search got, or that nothing answered. */
    private View waitCard() {
        int in = ui.inset();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(t.px(30) + in, t.px(26) + in, t.px(30) + in, t.px(26) + in);
        r.setBackground(new android.graphics.drawable.InsetDrawable(ui.round(Look.CARD, 22), in));
        r.addView(ui.iconTile(Icons.I.SERVER, Look.MUTED, 72, 36, 18, Look.RAISED));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        waitTitle = ui.text("", 28, Look.TEXT, 700);
        labels.addView(waitTitle);
        waitSub = ui.text("", 20, Look.MUTED, 400);
        Look.lineHeight(waitSub, 1.4f);
        labels.addView(waitSub, ToolsUi.top(t.px(6)));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ll.leftMargin = t.px(24);
        r.addView(labels, ll);
        r.setFocusable(false);
        return r;
    }

    /** A small card under the servers (23/700 over 18 MUTED, a 30 px icon): Got an invite?, Type an address. */
    private View smallCard(Icons.Icon icon, int tint, String title, String sub, Runnable click) {
        int in = ui.inset();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(t.px(24) + in, t.px(22) + in, t.px(24) + in, t.px(22) + in);
        r.setMinimumHeight(t.px(Look.HAND_N) + 2 * in);
        r.setBackground(Look.control(this, ui.round(Look.CARD, 18), 18));
        Look.noShadow(r);
        r.addView(ui.iconView(icon, tint, 30));
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView tt = ui.text(title, 23, Look.TEXT, 700);
        tt.setSingleLine(true);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(tt);
        TextView ss = ui.text(sub, 18, Look.MUTED, 400);
        ss.setMaxLines(2);
        ss.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(ss, ToolsUi.top(t.px(4)));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ll.leftMargin = t.px(18);
        r.addView(labels, ll);
        ui.clickable(r, click);
        ui.lift(r);
        return r;
    }

    private void addChoice(final Choice c) {
        c.row = card(c, () -> {
            pick(c, false);
            if (next == null) next(); // a TV: OK on a card is that server and on to the sign-in, in one press
        });
        int at = list.indexOfChild(waitCard);
        if (at < 0) at = list.getChildCount();
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (at > 0) l.topMargin = t.px(18) - 2 * ui.inset(); // (18 apart; their rings' room makes the rest)
        list.addView(c.row, at, l);
        choices.add(c);
        showState();
    }

    /** The server to go on with. Upright on a phone the picked card shows it (the chosen fill, its name lavender). */
    private void pick(Choice c, boolean say) {
        picked = c;
        if (next != null) {
            for (Choice x : choices) {
                if (x.row == null) continue;
                face(x.row, x == c);
                x.titleView.setTextColor(x == c ? Look.LAVENDER : Look.TEXT);
            }
        }
        if (say) Toasts.show(this, shown(c) + " picked", Toasts.OK);
    }

    /** The focus back on the way forward: a phone's Next; a TV's picked card, else the first, else Type an address. */
    private void focusForward() {
        if (next != null) { next.requestFocus(); return; }
        View v = picked != null && picked.row != null ? picked.row : !choices.isEmpty() ? choices.get(0).row : typedRow;
        if (v != null) v.requestFocus();
    }

    private static boolean hasHttps(Choice c) {
        return Romm.isHttps(ServerForm.saved(c.home)) || Romm.isHttps(ServerForm.saved(c.away)) || (c.probe != null && Romm.isHttps(c.probe.base))
                || (c.saved != null && (Romm.isHttps(c.saved.local) || Romm.isHttps(c.saved.remote)));
    }

    /** The search's state: the waiting card while no server is listed, and Search again once it has ended. */
    private void showState() {
        if (again != null) again.setVisibility(scanDone ? View.VISIBLE : View.GONE);
        if (waitCard == null) return;
        boolean none = choices.isEmpty();
        waitCard.setVisibility(none ? View.VISIBLE : View.GONE);
        if (!none) return;
        if (!scanDone) {
            waitTitle.setText("Looking for RomM on this network…");
            waitSub.setText((scanning ? scanPct + "% searched. " : "") + "Pick it when it shows up, or type an address.");
        } else if (scanNote != null) {
            waitTitle.setText("No RomM server found");
            waitSub.setText(scanNote + " Type your server's address instead, like romm.example.com or 192.168.1.20:8080.");
        } else {
            waitTitle.setText("No RomM server on this network");
            waitSub.setText("Nothing answered on the usual ports. Type its address instead, like romm.example.com or 192.168.1.20:8080.");
        }
    }

    // ---- finding servers ---------------------------------------------------------------------------------------

    private void scan() {
        if (discovery != null) discovery.cancel();
        scanning = true;
        scanDone = false;
        scanNote = null;
        scanPct = 0;
        if (again != null) again.setVisibility(View.GONE);
        discovery = new Discovery(this);
        discovery.start(new Discovery.Listener() {
            @Override public void onFound(Romm.Probe p) { foundServer(p); }
            @Override public void onProgress(int pct) {
                scanPct = pct;
                showState();
            }
            @Override public void onDone(int n, String note) {
                scanning = false;
                scanDone = true;
                scanNote = note;
                showState();
                // nothing found: Type an address is the way on (unless a key was pressed meanwhile)
                if (choices.isEmpty() && typedRow != null && !userMoved) typedRow.requestFocus();
            }
        });
        showState();
    }

    /** "Search again" after the search ended: the network is searched once more (a server may have been off). */
    private void searchAgain() {
        if (scanning) return;
        found = 0;
        for (Choice c : choices) if (c.saved == null && c.home == null && c.away == null) found++; // found earlier: kept
        focusForward(); // (Search again hides while the search runs)
        scan();
    }

    private void foundServer(Romm.Probe p) {
        // already listed (saved, found before, or typed in the meantime)?
        for (Choice c : choices) if (c.has(p.base)) return;
        found++;
        Choice c = fromProbe(p);
        boolean first = picked == null;
        addChoice(c);
        if (first) {
            pick(c, false);
            // focus moves to it only while nothing was pressed yet: OK on "Type an address" must stay that
            if (!userMoved) c.row.requestFocus();
        }
        describe(c);
    }

    private Choice fromProbe(Romm.Probe p) {
        Choice c = new Choice();
        c.probe = p;
        Store.Server same = store.byAnswer(p);
        c.title = same != null ? same.displayName() : "RomM";
        c.addr = Romm.shortForm(p.base);
        c.version = Romm.shortVersion(p.version);
        c.of = same != null ? same.displayName() : null;
        c.sub = c.line();
        return c;
    }

    /** In the background: the server's name on the network ("Yosemite") and how many consoles it has. */
    private void describe(final Choice c) {
        final Romm.Probe p = c.probe;
        // a reverse name lookup can take seconds: the slow pool, never NET's queue
        Work.SLOW.execute(() -> {
            String host = hostName(p.base);
            int consoles = consoleCount(p.base);
            runOnUiThread(() -> {
                if (!alive() || c.titleView == null) return;
                if (host != null && c.title.equals("RomM")) c.title = "RomM on " + host;
                if (consoles > 0) {
                    c.consoles = consoles;
                    c.sub = c.line();
                }
                shownAgain(c);
            });
        });
    }

    /** The name the network gives the server's address (Yosemite), or null when it has none. */
    private static String hostName(String base) {
        try {
            String h = Romm.host(base);
            if (h == null || h.isEmpty()) return null;
            if (!h.matches("[0-9.]+")) return nice(h);
            String name = InetAddress.getByName(h).getCanonicalHostName();
            if (name == null || name.equals(h) || name.matches("[0-9.]+")) return null;
            return nice(name);
        } catch (Exception e) {
            return null;
        }
    }

    /** A network's name as a server's name; null for one that says nothing (some networks make one up from the address: ip-10-0-2-2). */
    static String nice(String host) {
        String first = host.split("\\.")[0];
        if (first.matches("(.*\\D)?\\d{1,3}(-\\d{1,3}){3}(\\D.*)?")) return null;
        if (first.isEmpty() || first.equalsIgnoreCase("localhost") || first.equalsIgnoreCase("www")) return null;
        return first.substring(0, 1).toUpperCase(Locale.US) + first.substring(1);
    }

    /** Consoles in the library, from RomM's public heartbeat (0 when unknown). */
    private static int consoleCount(String base) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/api/heartbeat").openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            if (c.getResponseCode() != 200) return 0;
            return Math.max(0, Romm.consoles(new JSONObject(Romm.read(c.getInputStream()))));
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** "Got an invite?": what is copied now goes along (read only on this press), else the screen asks for it. */
    private void invite() {
        if (discovery != null) discovery.cancel();
        scanning = false;
        String text = null;
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            android.content.ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence ct = clip.getItemAt(0).coerceToText(this);
                if (ct != null && ServerInvite.find(ct.toString()) != null) text = ct.toString();
            }
        } catch (Exception ignored) { }
        startActivityForResult(new Intent(this, InviteActivity.class).putExtra(InviteActivity.EXTRA_SETUP, true)
                .putExtra(InviteActivity.EXTRA_TEXT, text).putExtra(InviteActivity.EXTRA_PASTED, text != null), REQ_INVITE);
    }

    // ---- type an address: the full form (home and away address with http / https, a name) ----------------------

    /** One address in the form: an http / https switch and the rest of the address. */
    private static final class Addr {
        EditText rest;
        int which;
        boolean chosen; // the switch was pressed: use that scheme, not "try both"

        /** What to check: {typed text, scheme or null: try both}, or null when left empty. Main thread (reads the field). */
        String[] target() {
            String r = rest.getText().toString().trim();
            if (r.isEmpty()) return null;
            return new String[]{r, chosen ? ServerForm.SCHEMES[which] : null};
        }
    }

    /** Background: ServerForm.check of a target (null: not filled in). */
    private static ServerForm.Result check(String[] target) {
        return target == null ? null : ServerForm.check(target[0], target[1]);
    }

    private Addr addressRow(LinearLayout box, String label, int scheme, String hint) {
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = Look.px(this, 14);
        box.addView(Ui.text(this, label, 13, Look.MUTED), ll);
        final Addr a = new Addr();
        a.which = scheme;
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final TextView sw = Ui.button(this, ServerForm.SCHEMES[scheme], null, Look.CARD); // (inside the form dialog)
        sw.setTextSize(16);
        sw.setGravity(Gravity.CENTER);
        sw.setSingleLine(true); // (a fixed width wrapped "https://" over three lines)
        // a raised face: on the dialog's own colour it read as plain text, not as something to press
        sw.setBackground(Look.control(this, Look.round(this, Look.RAISED, 14), 14, Look.CARD, Look.px(this, 3), Look.px(this, 3)));
        sw.setMinWidth((int) Math.ceil(sw.getPaint().measureText(ServerForm.SCHEMES[1])) + sw.getPaddingLeft() + sw.getPaddingRight());
        sw.setOnClickListener(v -> { a.which = 1 - a.which; a.chosen = true; sw.setText(ServerForm.SCHEMES[a.which]); });
        a.rest = Ui.input(this, hint, "");
        a.rest.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.rightMargin = Look.px(this, 12);
        row.addView(sw, sl);
        row.addView(a.rest, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return a;
    }

    private void typeAddress() {
        LinearLayout box = Ui.dialogBox(this);
        box.addView(Ui.text(this, "Fill in one or both. At home Yosemite Arcade uses the home address whenever it answers. "
                + "Without http:// or https:// it tries both.", 15, Look.MUTED));
        // no server found on this network: whoever types is most likely somewhere else (a friend with the address
        // they were sent), so the internet address comes first and gets the cursor (review 2026-12-24, 28)
        final boolean elsewhere = found == 0;
        final Addr first = elsewhere ? addressRow(box, "Address on the internet", 1, "romm.example.com")
                : addressRow(box, "Home-network address", 0, "192.168.1.20:8080");
        final Addr second = elsewhere ? addressRow(box, "Home-network address (optional)", 0, "192.168.1.20:8080")
                : addressRow(box, "Away address (on the internet)", 1, "romm.example.com");
        final Addr home = elsewhere ? second : first, away = elsewhere ? first : second;
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = Look.px(this, 14);
        box.addView(Ui.text(this, "Name (optional)", 13, Look.MUTED), nl);
        final EditText name = Ui.input(this, "Like Living room or Yosemite", "");
        name.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final Dlg d = Ui.showForm(Ui.dialog(this, "Type an address")
                .setView(box)
                .setPositiveButton("Check", (dlg, w) -> check(home.target(), away.target(), name.getText().toString()))
                .setNegativeButton("Cancel", null));
        // Done on the keyboard in the first address: most people have just that one, so it checks at once
        first.rest.setImeOptions(EditorInfo.IME_ACTION_DONE | first.rest.getImeOptions());
        first.rest.setOnEditorActionListener((v, action, e) -> {
            boolean done = action == EditorInfo.IME_ACTION_DONE
                    || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_UP);
            if (!done) return false;
            d.dismiss();
            check(home.target(), away.target(), name.getText().toString());
            return true;
        });
        // the keyboard comes up at once for the first address: typing is the main thing to do here
        first.rest.post(() -> Ui.press(first.rest));
    }

    /**
     * Check what was typed in the background (each address with its scheme); a RomM server joins the list, picked.
     * What is refused is ServerForm's (as Settings' Add a server): two different servers, or neither answering.
     */
    private void check(final String[] home, final String[] away, final String name) {
        if (home == null && away == null) {
            Toasts.show(this, "Type your server's address first", Toasts.WARN);
            return;
        }
        final Dlg wait = Ui.dialog(this, "Checking…").setMessage(Romm.clean((home != null ? home : away)[0]))
                .setBusy(true).setCancelable(false).show();
        Work.SOON.execute(() -> { // (what a press asks, as the server form in Settings)
            final ServerForm.Result hr = check(home), ar = check(away);
            runOnUiThread(() -> {
                if (!alive()) return;
                try { wait.dismiss(); } catch (Exception ignored) { }
                ServerForm.Decision d = ServerForm.decide(hr, ar, store.servers(), true);
                if (d.kind == ServerForm.CLASH || d.kind == ServerForm.NONE) {
                    ServerForm.refuse(this, d);
                    return;
                }
                ServerForm.Result miss = hr != null && !hr.ok() ? hr : ar != null && !ar.ok() ? ar : null;
                if (miss != null) {
                    Toasts.show(this, "The " + (miss == hr ? "home" : "away") + " address didn’t answer: Yosemite Arcade tries it again later", Toasts.WARN);
                }
                typed(hr, ar, name == null ? "" : name.trim());
            });
        });
    }

    /** A checked address: the row it matches (found or saved) gets it, or a new row is added. */
    private void typed(ServerForm.Result hr, ServerForm.Result ar, String name) {
        Choice have = null;
        for (Choice c : choices) {
            for (ServerForm.Result r : new ServerForm.Result[]{hr, ar}) {
                if (r != null && r.ok() && c.has(r.base)) have = c;
            }
        }
        if (have == null || have.saved == null) {
            boolean fresh = have == null;
            if (fresh) have = fromProbe((hr != null && hr.ok() ? hr : ar).probe);
            if (hr != null) have.home = hr;
            if (ar != null) have.away = ar;
            if (!name.isEmpty()) { have.typedName = name; have.title = name; }
            String h = ServerForm.saved(have.home), a = ServerForm.saved(have.away);
            have.addr = h != null && a != null ? Romm.shortForm(h) + " + " + Romm.shortForm(a) : Romm.shortForm(h != null ? h : a);
            have.sub = have.line();
            if (fresh) {
                addChoice(have);
                describe(have);
            } else shownAgain(have);
        }
        pick(have, true);
        // a TV: the card takes the focus, so OK goes on with it; a phone: Next
        if (next != null) next.requestFocus(); else if (have.row != null) have.row.requestFocus();
    }

    // ---- next: save the server, then the first run's sign-in ---------------------------------------------------

    private void next() {
        if (picked == null) {
            Toasts.show(this, "Pick your server first, or type its address", Toasts.WARN);
            typedRow.requestFocus();
            return;
        }
        if (picked.saved != null) {
            // a server this TV already knows: use it (the library asks for a sign-in when it needs one)
            Who.server(this, store, picked.saved.id);
            go();
            return;
        }
        final Choice c = picked;
        ServerForm.Result h = c.home, a = c.away;
        if (h == null && a == null) { // found on the network: its home address, or its away one
            ServerForm.Result r = ServerForm.Result.of(c.probe);
            if (Romm.isLocalUrl(r.base)) h = r; else a = r;
        }
        // what saving it means, as Settings' Add a server decides it (ServerForm)
        final ServerForm.Decision d = ServerForm.decide(h, a, store.servers(), true);
        switch (d.kind) {
            case ServerForm.CLASH:
            case ServerForm.NONE:
                ServerForm.refuse(this, d);
                return;
            case ServerForm.KNOWN: // already saved: what the form adds (the other address, a name) goes into it
                use(ServerForm.merge(store, d.server, d, c.typedName));
                return;
            case ServerForm.SAME:
                ServerForm.askSame(this, d, () -> use(ServerForm.merge(store, d.server, d, c.typedName)),
                        () -> use(ServerForm.create(store, d, newName(c))));
                return;
            default:
                use(ServerForm.create(store, d, newName(c)));
        }
    }

    /** A new server's name (and its card's title): the one you gave it, else its name on the network ("Yosemite"), else "RomM". */
    private static String newName(Choice c) {
        return c.typedName != null ? c.typedName : c.title.startsWith("RomM on ") ? c.title.substring("RomM on ".length()) : "RomM";
    }

    private void use(Store.Server s) {
        if (discovery != null) discovery.cancel();
        scanning = false; // (a cancelled search never says it's done)
        Who.server(this, store, s.id);
        startActivityForResult(FirstRun.tag(this, new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_SETUP, true)), REQ_SIGNIN);
    }
}
