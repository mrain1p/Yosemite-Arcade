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

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where Yosemite Arcade starts (the TV's home screen launches this). With a server it shows nothing itself and goes
 * straight to the screen picked in Settings (the library, unless changed). Without one it is the first-run screen
 * (board "Setup"): "Where is your RomM server?" with the servers found on this network (and any saved ones), Type an
 * address, Next, and three step cards; Next goes on to the code sign-in (SignInActivity), then the library.
 */
public class HomeActivity extends TvActivity {

    private static final int REQ_SIGNIN = 2;

    private Store store;
    private Discovery discovery;
    private ToolsUi t;
    private LibraryUi ui;
    private LinearLayout list;
    private TextView line, next, again;
    private View typedRow, httpsNote;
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
        /** Typed in the form: its home and / or away address and the name given (each may be null). */
        String home, away, typedName;
        /** For found / typed servers: the parts of the line under the name. */
        String addr, version, of;
        int consoles;
        View row;
        TextView titleView, subView, mark;

        String line() {
            StringBuilder b = new StringBuilder(addr);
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

    private LinearLayout setupCol, setupSteps;
    private TextView setupTitle;

    /**
     * Upright on a phone: one column between the page's edges, the title smaller, the rows across it and the three
     * steps one under the other. Sideways: the centred 800 px column of the board. Only sizes change.
     */
    private void arrangeSetup() {
        if (setupCol == null || !Device.touch(this)) return;
        boolean n = Look.narrow(this);
        int in = ui.inset(), edge = t.px(Look.edge(this));
        setupCol.setPadding(edge, t.px(44), edge, t.px(40));
        setupTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(n ? 48 : 64));
        int wide = n ? ViewGroup.LayoutParams.MATCH_PARENT : t.px(800);
        for (View v : new View[]{line, httpsNote}) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            lp.width = wide;
            v.setLayoutParams(lp);
        }
        LinearLayout.LayoutParams xl = (LinearLayout.LayoutParams) list.getLayoutParams();
        xl.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : t.px(800) + 2 * in;
        xl.leftMargin = xl.rightMargin = n ? -in : 0;
        list.setLayoutParams(xl);
        setupSteps.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < setupSteps.getChildCount(); i++) {
            View st = setupSteps.getChildAt(i);
            LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) st.getLayoutParams();
            sl.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
            sl.height = n ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
            sl.weight = n ? 0 : 1;
            sl.leftMargin = !n && i > 0 ? t.px(24) : 0;
            sl.topMargin = n && i > 0 ? t.px(12) : 0;
            st.setLayoutParams(sl);
        }
        LinearLayout.LayoutParams stl = (LinearLayout.LayoutParams) setupSteps.getLayoutParams();
        stl.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : t.px(1100);
        setupSteps.setLayoutParams(stl);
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
        if (req != REQ_SIGNIN || isFinishing()) return;
        if (result == RESULT_OK) { go(); return; }
        if (result == SignInActivity.RESULT_WEB) {
            // RomM's own web sign-in (password or its phone QR) in the website view
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            finish();
            return;
        }
        // Back from the code screen: pick another server here (the one picked stays saved)
        if (next == null) { setup(); return; }
        if (!scanDone && !scanning) scan(); // the search stopped when the code screen opened
        next.requestFocus();
    }

    @Override
    public void onBackPressed() {
        if (discovery != null) discovery.cancel();
        super.onBackPressed();
    }

    private void go() {
        if (discovery != null) discovery.cancel();
        int start = store.startScreen();
        if (start == 1) {
            // RomM's website on top of the library, so Back from it lands in the library
            startActivity(new Intent(this, LibraryActivity.class));
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } else {
            startActivity(new Intent(this, LibraryActivity.class));
            if (start == 2) startActivity(new Intent(this, SettingsActivity.class));
        }
        // more than one person uses this TV: "Who's playing?" first (Back keeps the one from last time)
        // (not while a party runs in the background: the app was only brought back, the same person carries on)
        if (Profiles.askAtStart(this) && !Party.in()) startActivity(new Intent(this, ProfilesActivity.class).putExtra(ProfilesActivity.EXTRA_AT_START, true));
        // For testing over adb, in debug mode only: `am start -n com.yosemite.arcade/.HomeActivity --ei rom 123`
        // opens that game's page (the other screens can't be started from outside the app).
        // test hook (debug mode only): --es playing "Name|Game|romId|platform|container" shows that entry in the
        // library's "Playing now on your server" row, as if another user had opened a game to others
        // test hook (debug mode only): --es token <RomM device token> signs this TV in as that token's user
        // (web sign-in cookies are dropped first), to try a second player without typing a password
        String token = getIntent().getStringExtra("token");
        if (token != null && !token.isEmpty() && store.debug() && store.active() != null && Party.in()) {
            // (the party question can't be asked from here: a sign-in from outside never ends a party)
            DebugLog.add(this, DebugLog.EVENT, "Debug: sign-in by a start command refused, this TV is in a party");
            Toasts.show(this, "Not signed in by the test command: " + Device.here(this) + " is in a party", Toasts.WARN);
        } else if (token != null && !token.isEmpty() && store.debug() && store.active() != null) {
            DebugLog.add(this, DebugLog.EVENT, "Debug: this TV was signed in by a start command (Debug mode is on)");
            Toasts.show(this, "Signed in by a test command (Debug mode is on)", Toasts.WARN);
            Auth.signOut(this);
            store.setToken(store.active().id, token);
            Auth.load(this);
        }
        // test hook (debug mode only): --es codec h265enc|av1enc asks the seat for that encoder in games started in
        // this run of the app ('' is H.264 again), to measure a format on this device
        String codec = getIntent().getStringExtra("codec");
        if (codec != null && store.debug()) StreamActivity.debugEncoder = codec.isEmpty() ? null : codec;
        // test hook (debug mode only): --es sound slowfirst opens games on the slow sound output, as when the fast one
        // is taken, so the move to the fast one can be watched; --es sound slow keeps them there (what the player is told)
        String sound = getIntent().getStringExtra("sound");
        if (sound != null && store.debug() && NativeAudio.AVAILABLE) {
            NativeAudio.debugSlowFirst(sound.startsWith("slow"));
            AudioEngine.debugStaySlow = sound.equals("slow");
        }
        String playing = getIntent().getStringExtra("playing");
        if (playing != null && store.debug()) LibraryActivity.debugPlaying = playing;
        int rom = getIntent().getIntExtra("rom", 0);
        if (rom > 0 && store.debug()) Library.openPage(this, rom);
        // test hook (debug mode, phones and tablets only): --es padlink '<a TV's controller code>' opens the controller
        // screen with it (read off the TV's screen with tests/device/QrRead.java); --ei padaway <s> shortens the wait
        // after leaving the app
        String padLink = getIntent().getStringExtra("padlink");
        if (padLink != null && store.debug() && Device.touch(this)) {
            startActivity(new Intent(this, PadActivity.class).putExtra(PadActivity.EXTRA_LINK, padLink)
                    .putExtra(PadActivity.EXTRA_AWAY_S, getIntent().getIntExtra("padaway", 0)));
        }
        // test hook (debug mode only): --ez party true opens a party of this TV's own a few seconds in (the app
        // itself only starts one by inviting someone, and a test often has nobody to invite)
        if (getIntent().getBooleanExtra("party", false) && store.debug()) debugParty(new android.os.Handler(android.os.Looper.getMainLooper()), 0);
        finish();
    }

    /** The --ez party hook: from 8 s in, once one of our screens is in front (a cold start may take longer), up to 40 s. */
    private static void debugParty(final android.os.Handler h, final int tries) {
        h.postDelayed(() -> {
            android.app.Activity f = PlayingWatch.front();
            if (f != null && !f.isFinishing()) f.startActivity(Party.screen(f));
            else if (tries < 16) debugParty(h, tries + 1);
            else android.util.Log.w("ArcadeTV", "Debug: --ez party found none of our screens in front");
        }, tries == 0 ? 8000 : 2000);
    }

    // ---- the first-run screen ------------------------------------------------------------------------------

    private void setup() {
        t = new ToolsUi(this);
        ui = t.ui;
        int in = ui.inset();
        FrameLayout content = t.frame("OK", "Choose", "Back", "Leave Yosemite Arcade");
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        sv.setClipChildren(false);
        sv.setFillViewport(true);
        content.addView(sv, ToolsUi.fill());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(t.px(96), t.px(44), t.px(96), t.px(40));
        setupCol = col;
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // logo (with the name), the question, what to do
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.logo_lockup); // the mark with the name beside it, as wide as the picture is
        logo.setAdjustViewBounds(true);
        col.addView(logo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, t.px(108)));
        col.addView(ui.eyebrow("Welcome"), centered(20));
        TextView h = ui.text("Where is your RomM server?", 64, Look.TEXT, 700);
        setupTitle = h;
        h.setGravity(Gravity.CENTER);
        Look.lineHeight(h, 1f);
        col.addView(h, centered(12));
        line = t.body("");
        line.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(t.px(800), ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = t.px(18);
        col.addView(line, ll);

        // the servers to pick from, then Type an address
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        list.setClipToPadding(false);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(t.px(800) + 2 * in, ViewGroup.LayoutParams.WRAP_CONTENT);
        xl.topMargin = t.px(18 + 24) - in;
        col.addView(list, xl);
        for (Store.Server s : store.servers()) {
            Choice c = new Choice();
            c.saved = s;
            c.title = s.displayName();
            c.sub = s.summary() + " · saved on " + Device.here(this);
            addChoice(c);
        }
        // (how far the network search got is in the line above, not a row of its own: the board fits two rows)
        typedRow = row("Type an address", "http://… or https://…", true, this::typeAddress, null);
        list.addView(typedRow, rowLp());

        // the picked server has no https address: what that leaves out, and that it can be added later
        httpsNote = noHttpsNote();
        httpsNote.setVisibility(View.GONE);
        LinearLayout.LayoutParams hn = new LinearLayout.LayoutParams(t.px(800), ViewGroup.LayoutParams.WRAP_CONTENT);
        hn.topMargin = t.px(14) - in;
        col.addView(httpsNote, hn);

        // Next stays centred; "Search again" shows up at its right once the search of the network has ended
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setClipChildren(false);
        actions.setClipToPadding(false);
        actions.addView(t.spacer(), new LinearLayout.LayoutParams(0, 1, 1));
        next = ui.button(LibraryUi.PRIMARY, "Next", null, this::next);
        actions.addView(next);
        FrameLayout right = new FrameLayout(this);
        right.setClipChildren(false);
        right.setClipToPadding(false);
        again = ui.button(LibraryUi.TERTIARY, "Search again", null, this::searchAgain);
        again.setVisibility(View.GONE);
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                again.getLayoutParams().height, Gravity.START | Gravity.CENTER_VERTICAL);
        al.leftMargin = t.px(16) - 2 * in;
        right.addView(again, al);
        actions.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = t.px(18 + 20) - 2 * in;
        col.addView(actions, nl);

        // the three steps of the set-up
        LinearLayout steps = new LinearLayout(this);
        setupSteps = steps;
        String[][] st = {{"Pick your server", "The RomM server you host yourself"},
                {"Sign in", Device.tv(this) ? "Scan a code and sign in on your phone; nothing to type on the TV"
                        : "Type your username and password, or use a code or another phone"},
                {"Your library", "Your own game collection, played from your server"}};
        for (int i = 0; i < st.length; i++) {
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) sl.leftMargin = t.px(24);
            steps.addView(step(i + 1, st[i][0], st[i][1]), sl);
        }
        LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(t.px(1100), ViewGroup.LayoutParams.WRAP_CONTENT);
        stl.topMargin = t.px(18 + 26) - in;
        col.addView(steps, stl);
        arrangeSetup();

        if (!choices.isEmpty()) pick(choices.get(0), false);
        showLine();
        (choices.isEmpty() ? typedRow : choices.get(0).row).requestFocus();
        scan();
    }

    private LinearLayout.LayoutParams centered(float top) {
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.topMargin = t.px(top);
        l.gravity = Gravity.CENTER_HORIZONTAL;
        return l;
    }

    /** Rows are 14 apart on the board; their focus insets (7 + 7) already make that gap. */
    private LinearLayout.LayoutParams rowLp() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** A server row (.srow, 104 high): name (26) over its address (18 MUTED), a "Picked" mark, the chevron. */
    private View row(String title, String sub, boolean placeholder, Runnable click, Choice c) {
        int in = ui.inset();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(t.px(28) + in, t.px(10) + in, t.px(28) + in, t.px(10) + in);
        r.setMinimumHeight(t.px(104) + 2 * in);
        r.setBackground(Look.control(this, ui.round(Look.CARD, 18), 18));
        Look.noShadow(r);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView tt = ui.text(title, 26, placeholder ? Look.DIM : Look.TEXT, 500);
        tt.setSingleLine(true);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(tt);
        TextView ss = ui.text(sub, 18, Look.MUTED, 400);
        ss.setSingleLine(true);
        ss.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(ss, ToolsUi.top(t.px(4)));
        r.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView mark = ui.text("", 18, Look.GREEN, 700);
        mark.setVisibility(View.GONE);
        LinearLayout.LayoutParams ml = LibraryUi.wrap();
        ml.leftMargin = t.px(14);
        ml.gravity = Gravity.CENTER_VERTICAL;
        r.addView(mark, ml);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(t.px(26), t.px(26));
        cl.leftMargin = t.px(14);
        r.addView(ui.iconView(Icons.I.CHEV, Look.MUTED, 26), cl);
        ui.clickable(r, click);
        ui.lift(r);
        if (c != null) { c.titleView = tt; c.subView = ss; c.mark = mark; }
        return r;
    }

    /** A step card: number in a 40 px circle (filled for the step you're on), title 21/700, line 17 MUTED. */
    private View step(int n, String title, String sub) {
        LinearLayout c = new LinearLayout(this);
        c.setBackground(ui.round(Look.CARD, 24));
        c.setPadding(t.px(24), t.px(22), t.px(24), t.px(22));
        TextView num = ui.text(String.valueOf(n), 18, n == 1 ? Look.PAGE_DARK_TEXT : Look.MUTED, 700);
        num.setGravity(Gravity.CENTER);
        if (n == 1) num.setBackground(Look.oval(Look.TEXT));
        else {
            android.graphics.drawable.GradientDrawable ring = Look.oval(0);
            ring.setStroke(t.px(2), Look.FAINT);
            num.setBackground(ring);
        }
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(t.px(40), t.px(40));
        nl.gravity = Gravity.TOP;
        c.addView(num, nl);
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(ui.text(title, 21, Look.TEXT, 700));
        TextView s = ui.text(sub, 17, Look.MUTED, 400);
        Look.lineHeight(s, 1.4f);
        text.addView(s, ToolsUi.top(t.px(4)));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = t.px(16);
        c.addView(text, tl);
        return c;
    }

    private void addChoice(final Choice c) {
        c.row = row(c.title, c.sub, false, () -> {
            pick(c, true);
            next.requestFocus();
        }, c);
        int at = list.indexOfChild(typedRow);
        if (at < 0) at = list.getChildCount();
        list.addView(c.row, at, rowLp());
        choices.add(c);
    }

    private void pick(Choice c, boolean say) {
        picked = c;
        for (Choice x : choices) {
            if (x.mark == null) continue;
            x.mark.setText(x == c ? "● Picked" : "");
            x.mark.setVisibility(x == c ? View.VISIBLE : View.GONE);
        }
        if (httpsNote != null) httpsNote.setVisibility(hasHttps(c) ? View.GONE : View.VISIBLE);
        if (say) Toasts.show(this, c.title + " picked", Toasts.OK);
    }

    private static boolean hasHttps(Choice c) {
        return Romm.isHttps(c.home) || Romm.isHttps(c.away) || (c.probe != null && Romm.isHttps(c.probe.base))
                || (c.saved != null && (Romm.isHttps(c.saved.local) || Romm.isHttps(c.saved.remote)));
    }

    /** A card with an amber stripe at its left (something to know before going on); nothing to press. */
    private View noHttpsNote() {
        LinearLayout n = new LinearLayout(this);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{ui.round(Look.AMBER, 18), ui.round(Look.CARD, 18)});
        l.setLayerInset(1, t.px(6), 0, 0, 0);
        n.setBackground(l);
        n.setPadding(t.px(28), t.px(16), t.px(24), t.px(16));
        TextView s = ui.text(Romm.NO_HTTPS + " Add it later in Settings › Server & sign-in.", 18, Look.MUTED, 400);
        Look.lineHeight(s, 1.4f);
        n.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return n;
    }

    private void showLine() {
        if (line == null) return;
        String then = Device.say(this, " You sign in on the next screen, with your phone.", " You sign in on the next screen.");
        int saved = store.servers().size();
        // while the search runs, how far it got (the board has no row for it)
        String looking = scanDone || !scanning ? "" : " Still looking (" + scanPct + "%)…";
        String s;
        if (found == 1) s = "Yosemite Arcade found one on this network. Pick it, or type an address." + looking + then;
        else if (found > 1) s = "Yosemite Arcade found " + found + " on this network. Pick yours, or type an address." + looking + then;
        else if (!scanDone) s = (saved > 0 ? "Pick a saved server, or wait while Yosemite Arcade looks for RomM on this network"
                : "Yosemite Arcade is looking for RomM on this network") + (scanning ? " (" + scanPct + "%)… " : ". ")
                + (saved > 0 ? "" : "Pick it when it shows up, or type an address.") + then;
        else if (scanNote != null) s = scanNote + " Type your server's address instead, like 192.168.1.20:8080." + then;
        else s = (saved > 0 ? "No other RomM server answered on this network. Pick a saved one, or type an address."
                : "No RomM server answered on the usual ports. Type its address instead, like 192.168.1.20:8080.") + then;
        line.setText(s);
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
                showLine();
            }
            @Override public void onDone(int n, String note) {
                scanning = false;
                scanDone = true;
                scanNote = note;
                showLine();
                if (again != null) again.setVisibility(View.VISIBLE);
            }
        });
        showLine();
    }

    /** "Search again" after the search ended: the network is searched once more (a server may have been off). */
    private void searchAgain() {
        if (scanning) return;
        found = 0;
        for (Choice c : choices) if (c.saved == null && c.home == null && c.away == null) found++; // found earlier: kept
        next.requestFocus();
        scan();
    }

    private void foundServer(Romm.Probe p) {
        // already listed (saved, found before, or typed in the meantime)?
        for (Choice c : choices) {
            if (c.saved != null && (p.base.equalsIgnoreCase(c.saved.local) || p.base.equalsIgnoreCase(c.saved.remote))) return;
            if (c.probe != null && c.probe.base.equalsIgnoreCase(p.base)) return;
            if (p.base.equalsIgnoreCase(c.home) || p.base.equalsIgnoreCase(c.away)) return;
        }
        found++;
        Choice c = fromProbe(p);
        boolean first = picked == null;
        addChoice(c);
        if (first) {
            pick(c, false);
            // focus moves to it only while nothing was pressed yet: OK on "Type an address" must stay that
            if (!userMoved) c.row.requestFocus();
        }
        showLine();
        describe(c);
    }

    private Choice fromProbe(Romm.Probe p) {
        Choice c = new Choice();
        c.probe = p;
        Store.Server same = store.byFingerprint(p.fingerprint);
        c.title = same != null ? same.displayName() : "RomM";
        c.addr = Romm.shortForm(p.base);
        c.version = shortVersion(p.version);
        c.of = same != null ? same.displayName() : null;
        c.sub = c.line();
        return c;
    }

    private static String shortVersion(String v) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+\\.\\d+)").matcher(v == null ? "" : v);
        return m.find() ? m.group(1) : v == null || v.isEmpty() ? "" : v;
    }

    /** In the background: the server's name on the network ("RomM on Yosemite") and how many consoles it has. */
    private void describe(final Choice c) {
        final Romm.Probe p = c.probe;
        // a thread of its own: a reverse name lookup can take seconds and mustn't hold up the shared workers
        new Thread(() -> {
            String host = hostName(p.base);
            int consoles = consoleCount(p.base);
            runOnUiThread(() -> {
                if (isFinishing() || c.titleView == null) return;
                if (host != null && c.title.equals("RomM")) {
                    c.title = "RomM on " + host;
                    c.titleView.setText(c.title);
                }
                if (consoles > 0) {
                    c.consoles = consoles;
                    c.sub = c.line();
                    c.subView.setText(c.sub);
                }
            });
        }, "arcade-describe").start();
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

    private static String nice(String host) {
        String first = host.split("\\.")[0];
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
            JSONObject hb = new JSONObject(Romm.read(c.getInputStream()));
            JSONObject fs = hb.optJSONObject("FILESYSTEM");
            JSONArray plats = fs == null ? null : fs.optJSONArray("FS_PLATFORMS");
            return plats == null ? 0 : plats.length();
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---- type an address: the full form (home and away address with http / https, a name) ----------------------

    private static final String[] SCHEMES = {"http://", "https://"};

    /** One address in the form: an http / https switch and the rest of the address. */
    private static final class Addr {
        EditText rest;
        int which;
        boolean chosen; // the switch was pressed: use that scheme, not "try both"

        /** What to check: {typed text, scheme or null}, or null when left empty. Main thread (reads the field). */
        String[] target() {
            String r = rest.getText().toString().trim();
            if (r.isEmpty()) return null;
            if (Romm.hasScheme(r)) return new String[]{r, ""};
            return new String[]{r, chosen ? SCHEMES[which] : null};
        }
    }

    /** Background: an address with its scheme, or with none given both are tried (http first at home). */
    private static Romm.Probe probe(String[] target) {
        if (target == null) return null;
        if (target[1] == null) return Romm.resolve(target[0]);
        return Romm.probe(Romm.clean(target[1] + target[0]), 8000);
    }

    private Addr addressRow(LinearLayout box, String label, int scheme, String hint) {
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = Look.px(this, 14);
        box.addView(Ui.text(this, label, 13, Ui.MUTED), ll);
        final Addr a = new Addr();
        a.which = scheme;
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final TextView sw = Ui.button(this, SCHEMES[scheme], null, Look.CARD); // (inside the form dialog)
        sw.setTextSize(16);
        sw.setGravity(Gravity.CENTER);
        sw.setSingleLine(true); // (a fixed width wrapped "https://" over three lines)
        // a raised face: on the dialog's own colour it read as plain text, not as something to press
        sw.setBackground(Look.control(this, Look.round(this, Look.RAISED, 14), 14, Look.CARD, Look.px(this, 3), Look.px(this, 3)));
        sw.setMinWidth((int) Math.ceil(sw.getPaint().measureText(SCHEMES[1])) + sw.getPaddingLeft() + sw.getPaddingRight());
        sw.setOnClickListener(v -> { a.which = 1 - a.which; a.chosen = true; sw.setText(SCHEMES[a.which]); });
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
                + "Without http:// or https:// it tries both.", 15, Ui.MUTED));
        final Addr home = addressRow(box, "Home-network address", 0, "192.168.1.20:8080");
        final Addr away = addressRow(box, "Away address (on the internet)", 1, "romm.example.com");
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = Look.px(this, 14);
        box.addView(Ui.text(this, "Name (optional)", 13, Ui.MUTED), nl);
        final EditText name = Ui.input(this, "Like Living room or Yosemite", "");
        name.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final Dlg d = Ui.showForm(Ui.dialog(this, "Type an address")
                .setView(box)
                .setPositiveButton("Check", (dlg, w) -> check(home.target(), away.target(), name.getText().toString()))
                .setNegativeButton("Cancel", null));
        // Done on the keyboard in the home address: most servers have just that one, so it checks at once
        home.rest.setImeOptions(EditorInfo.IME_ACTION_DONE | home.rest.getImeOptions());
        home.rest.setOnEditorActionListener((v, action, e) -> {
            boolean done = action == EditorInfo.IME_ACTION_DONE
                    || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_UP);
            if (!done) return false;
            d.dismiss();
            check(home.target(), away.target(), name.getText().toString());
            return true;
        });
        // the keyboard comes up at once for the home address: typing is the main thing to do here
        home.rest.post(() -> Ui.press(home.rest));
    }

    /** Check what was typed in the background (each address with its scheme); a RomM server joins the list, picked. */
    private void check(final String[] home, final String[] away, final String name) {
        if (home == null && away == null) {
            Toasts.show(this, "Type your server's address first", Toasts.WARN);
            return;
        }
        final Dlg wait = Ui.dialog(this, "Checking…").setMessage(Romm.clean((home != null ? home : away)[0]))
                .setCancelable(false).show();
        new Thread(() -> {
            String err = null;
            final Romm.Probe hp = probe(home);
            if (hp != null && !hp.isRomm) err = "Home address " + home[0] + ": " + (hp.error == null ? "nothing answered." : hp.error);
            final Romm.Probe ap = err == null ? probe(away) : null;
            if (ap != null && !ap.isRomm) err = "Away address " + away[0] + ": " + (ap.error == null ? "nothing answered." : ap.error);
            if (err == null && hp != null && ap != null && !hp.fingerprint.isEmpty() && !ap.fingerprint.isEmpty()
                    && !hp.fingerprint.equals(ap.fingerprint)) {
                err = "The home and away addresses answer as two different RomM servers. Add one of them now and the "
                        + "other later in Settings › Server & sign-in.";
            }
            final String error = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try { wait.dismiss(); } catch (Exception ignored) { }
                if (error != null) {
                    Ui.dialog(this, "Couldn't use that address").setMessage(error).setPositiveButton("OK", null).show();
                    return;
                }
                typed(hp, ap, name == null ? "" : name.trim());
            });
        }, "arcade-check").start();
    }

    /** A checked address: the row it matches (found or saved) gets it, or a new row is added. */
    private void typed(Romm.Probe hp, Romm.Probe ap, String name) {
        Choice have = null;
        for (Choice c : choices) {
            for (Romm.Probe p : new Romm.Probe[]{hp, ap}) {
                if (p == null) continue;
                if (c.probe != null && c.probe.base.equalsIgnoreCase(p.base)) have = c;
                if (p.base.equalsIgnoreCase(c.home) || p.base.equalsIgnoreCase(c.away)) have = c;
                if (c.saved != null && (p.base.equalsIgnoreCase(c.saved.local) || p.base.equalsIgnoreCase(c.saved.remote))) have = c;
            }
        }
        if (have == null || have.saved == null) {
            boolean fresh = have == null;
            if (fresh) have = fromProbe(hp != null ? hp : ap);
            if (hp != null) have.home = hp.base;
            if (ap != null) have.away = ap.base;
            if (!name.isEmpty()) { have.typedName = name; have.title = name; }
            have.addr = have.home != null && have.away != null
                    ? Romm.shortForm(have.home) + " + " + Romm.shortForm(have.away)
                    : Romm.shortForm(have.home != null ? have.home : have.away);
            have.sub = have.line();
            if (fresh) {
                addChoice(have);
                describe(have);
            } else if (have.titleView != null) {
                have.titleView.setText(have.title);
                have.subView.setText(have.sub);
            }
        }
        pick(have, true);
        next.requestFocus();
    }

    // ---- next: save the server, then the code sign-in --------------------------------------------------------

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
        final Romm.Probe p = c.probe;
        boolean typedBoth = c.home != null && c.away != null;
        final boolean local = c.home != null || (c.away == null && Romm.isLocalUrl(p.base));
        final String base = c.home != null ? c.home : c.away != null ? c.away : p.base;
        Store.Server known = store.byAddress(base);
        if (known == null && typedBoth) known = store.byAddress(c.away);
        if (known != null) {
            // already saved: what the form adds (the other address, a name) goes into it
            if (c.home != null && known.local == null) known.local = c.home;
            if (c.away != null && known.remote == null) known.remote = c.away;
            if (c.typedName != null) known.name = c.typedName;
            store.save(known);
            use(known);
            return;
        }
        final Store.Server same = typedBoth ? null : store.byFingerprint(p.fingerprint);
        if (same != null && (local ? same.local == null : same.remote == null)) {
            Ui.dialog(this, "Same server?")
                    .setMessage("This looks like " + same.displayName() + ". Save " + Romm.shortForm(base) + " as its "
                            + (local ? "home-network" : "away (internet)") + " address? At home Yosemite Arcade then uses "
                            + "the faster home address by itself.")
                    .setPositiveButton("Yes, link them", (d, w) -> {
                        if (local) same.local = base; else same.remote = base;
                        if (c.typedName != null) same.name = c.typedName;
                        store.save(same);
                        use(same);
                    })
                    .setNegativeButton("No, it's a different server", (d, w) -> saveNew(c, base, local))
                    .show();
            return;
        }
        saveNew(c, base, local);
    }

    /** A new server: the name you gave it, else its name on the network ("Yosemite"), else "RomM". */
    private void saveNew(Choice c, String base, boolean local) {
        String name = c.typedName != null ? c.typedName
                : c.title.startsWith("RomM on ") ? c.title.substring("RomM on ".length()) : "RomM";
        Store.Server s = store.newServer(name);
        if (c.home != null || c.away != null) {
            s.local = c.home;
            s.remote = c.away;
        } else if (local) s.local = base;
        else s.remote = base;
        s.fingerprint = c.probe.fingerprint;
        store.save(s);
        use(s);
    }

    private void use(Store.Server s) {
        if (discovery != null) discovery.cancel();
        scanning = false; // (a cancelled search never says it's done)
        Who.server(this, store, s.id);
        startActivityForResult(new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_SETUP, true), REQ_SIGNIN);
    }
}
