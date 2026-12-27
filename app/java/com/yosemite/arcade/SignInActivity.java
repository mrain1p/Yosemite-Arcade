package com.yosemite.arcade;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Signing this TV in to RomM (board "SignIn"), three ways, best first:
 *
 * - **With your phone** (default when the server takes passwords): a QR code opens a small page this TV serves on
 *   the home network; you type your RomM username and password there and the TV signs in by itself
 *   (PasswordSignIn: RomM's web sign-in, so live updates, messages and parties work, plus this TV's own device
 *   sign-in approved with it). Nothing is typed on the TV.
 * - **Approve with a code**: RomM's device pairing. The TV shows a short code; you approve it on a phone or computer
 *   that's already signed in to RomM. Works from anywhere, but gives only the device sign-in.
 * - **Type it on the TV**: the same password sign-in with the remote.
 *
 * On a phone or tablet the first screen is typing (the username and password on the screen itself), then the code,
 * then another phone; its page server starts only when that is picked.
 *
 * Servers that turned passwords off (OIDC only) get the code, and RomM's own website sign-in as the other way.
 * Started by the first-run screen with EXTRA_SETUP: then it answers RESULT_OK when signed in, RESULT_WEB for the
 * website sign-in, and the first-run screen goes on from there.
 *
 * With RomM's invite (EXTRA_INVITE, from InviteActivity; design/invite-plan.md A2) it first asks RomM whether the invite
 * is still good (PasswordSignIn.inviteState) and opens on "Make your account" (RomM's register, then the password
 * sign-in: PasswordSignIn.register): typed on a phone; on a TV on the phone page (stage MAKE) or with the remote. "Already
 * have an account" is the sign-in. An invite used up or run out opens on the sign-in, saying so, never on a form RomM
 * would refuse.
 *
 * Started while the first run is owed (FirstRun.EXTRA; design/first-run-build.md, Piece 2) it is step 2 of the setup:
 * the step header on top, the boards' layouts (SignIn on a TV, PhoneSignIn in the hand), and never the typed code:
 * a TV with no home network types with the remote, a server with passwords off goes to RomM's website sign-in.
 */
public class SignInActivity extends TvActivity {

    static final String EXTRA_SETUP = "setup";
    /** What Back goes back to, for the hints bar ("Server & sign-in" from Settings); "Not now" when not given. */
    static final String EXTRA_BACK = "back";
    /** RomM's invite for the server in use (its token): a new account can be made with it. Never logged. */
    static final String EXTRA_INVITE = "invite";
    static final int RESULT_WEB = RESULT_FIRST_USER + 1;

    private Store store;
    private ToolsUi t;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout sect;
    private TextView code, status, step2, note;
    private ImageView qr;
    private String deviceCode;  // CODE: the code RomM gave (null while it is asked for)
    private long expiresAt;
    private int intervalMs = 5000;
    private boolean setup;
    /** The server this screen was opened for: what is typed here (a password, an invite's new account) goes to it only. */
    private Store.Server at;

    /** Whether a form opened for one server may still be sent: only while that server is the one in use. */
    static boolean sameServer(String openedFor, String inUse) { return openedFor != null && openedFor.equals(inUse); }

    /**
     * The server in use, while it is still the one this screen was opened for; null once another is (a switch from a
     * link or a notification with this form left open): its invite and whatever was typed would go to the wrong RomM
     * (review 2026-12-26, 12).
     */
    private Store.Server here() {
        Store.Server now = store.active();
        return now != null && at != null && sameServer(at.id, now.id) ? now : null;
    }

    /** A sign-in that is under way is still wanted: this screen is up and its server is still the one in use. Any thread. */
    private boolean wanted() { return alive() && here() != null; }
    /** New code was pressed: say the new code in a toast once it's here. */
    private boolean announce;
    /** What the server allows: passwords (phone page, typing on the TV), its own single sign-on. */
    private boolean passwords = true, oidc;
    /** The address a typed password goes to is plain http (read with the probe): the screens say it travels unencrypted. */
    private volatile boolean plainAddress;
    private PhoneLogin phone;   // PHONE: the page another phone signs in on

    /**
     * The screen showing. Each way's own state lives only while its mode does (PHONE: phone; CODE: code, deviceCode and
     * the timers on main), and leave() ends it. SIGNED_IN is the last: nothing replaces "Signed in" (a key pressed
     * meanwhile must not drop the screen's close, SI-D2); the code's timers stop and the screen closes itself.
     */
    private enum Mode { NONE, PHONE, CODE, TYPING, SIGNED_IN }
    private Mode mode = Mode.NONE;

    /**
     * Leaves the way showing for another: its phone page stops, its code and timers go. False once signed in: then
     * nothing may change the screen.
     */
    private boolean leave() {
        if (mode == Mode.SIGNED_IN) return false;
        main.removeCallbacksAndMessages(null);
        deviceCode = null;
        code = null;
        stopPhone();
        return true;
    }
    /** The screen's two columns, its heading and its row of buttons (placed again when the phone turns). */
    private LinearLayout left, right, btnRow;
    private TextView heading;
    private EditText userField, passField, emailField;
    /** RomM's invite (EXTRA_INVITE) and what RomM says of it: "live", "used" or "unknown" (asked in onCreate). */
    private String invite, inviteState = "unknown";
    /** A new account is being made: one at a time (RomM uses the invite up on the first). */
    private boolean making;

    // ---- the first run (FirstRun.EXTRA): step 2 of the setup ----------------------------------------------------------
    /** Started as part of the first run: the step header, the boards' layouts, never the typed code. */
    private boolean first;
    private SetupSteps steps;
    /** The page under the hints bar; in the hand its scrolling part, and the first run's page in it (header, sect). */
    private FrameLayout content;
    private ScrollView scroll;
    private LinearLayout firstPage;
    private View header;
    /** In the hand, the first run's purple button (and the quiet one) at the foot, riding on the keyboard. */
    private View pinnedBox;
    /** How high the keyboard stands, in this screen's px (0: down). */
    private int keyboard;
    /** The status card's dot and its pulse (a TV in the first run). */
    private View dot, halo;
    private ValueAnimator pulse;

    /** The eye in the password field: show it, hide it (drawn like the redesign's icons). */
    private static final Icons.Icon EYE = new Icons.Icon("M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z",
            null, 2, false, false);
    private static final Icons.Icon EYE_OFF = new Icons.Icon("M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0zM4 4l16 16",
            null, 2, false, false);

    @Override
    public boolean turns() { return true; }

    /** In the first run no Back bar upright: the step header is the top of the page (Android's own Back stays). */
    @Override
    String backTitle() { return FirstRun.in(getIntent()) ? null : super.backTitle(); }

    /** The first run on a TV: the SignIn board's sizes. */
    private boolean firstTv() { return first && Device.tv(this); }

    /** The phone turned: the same views take the form's arrangement. A code on screen stays (no new code is asked for). */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm) arrange();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        // every way in to signing in as someone ends here: never under a game of ours, or while its save is still on
        // its way (the new sign-in would end the save's tries: rule 8, 12; review 2026-12-26, 2)
        if (Who.stillInGame(this, "sign in")) { finish(); return; }
        at = store.active();
        setup = getIntent().getBooleanExtra(EXTRA_SETUP, false);
        first = FirstRun.in(getIntent());
        invite = getIntent().getStringExtra(EXTRA_INVITE);
        t = new ToolsUi(this);
        String back = getIntent().getStringExtra(EXTRA_BACK);
        FrameLayout content = t.frame("OK", "Choose", "Back", setup ? (back != null ? back : "Pick another server") : back != null ? back : "Not now");
        this.content = content;
        sect = new LinearLayout(this);
        sect.setClipChildren(false);
        sect.setClipToPadding(false);
        sect.setPadding(t.px(96), t.px(96), t.px(96), 0);
        if (first) { // step 2 of the setup: the header with the server as step 1's answer
            steps = new SetupSteps(this, t.ui);
            header = steps.bar(SetupSteps.SIGN_IN, serverName(), null);
        }
        // as tall as the left column: the QR sits centred beside the steps, as on the board
        if (Device.touch(this)) {
            // a phone: the page scrolls (upright the code goes under the steps; typing, the keyboard takes room)
            ScrollView sv = new ScrollView(this);
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            sv.setClipChildren(false);
            content.addView(sv, ToolsUi.fill());
            scroll = sv;
            if (first) { // the header scrolls with the page; the purple button is pinned at the foot and rides the keyboard
                firstPage = new LinearLayout(this);
                firstPage.setOrientation(LinearLayout.VERTICAL);
                firstPage.setClipChildren(false);
                firstPage.setClipToPadding(false);
                firstPage.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                firstPage.addView(sect, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                sv.addView(firstPage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                // Android 11 and later: the window stays put and the button rides on the keyboard (its height is read
                // from the insets). Below that, a window the keyboard doesn't adjust never learns it is up
                // (StreamActivity's note), so the window shrinks for it instead and keyboard stays 0
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
                    content.getViewTreeObserver().addOnGlobalLayoutListener(this::keyboardMoved);
                } else getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                arrangeFirst();
            } else sv.addView(sect, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            if (first) { // the SignIn board: a glow behind, the header in the safe area, the columns from 200 down
                FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(t.px(900), t.px(900), Gravity.TOP | Gravity.END);
                gl.rightMargin = t.px(120);
                gl.topMargin = t.px(90);
                content.addView(glow(), gl);
                FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
                hl.leftMargin = hl.rightMargin = t.px(Look.safeX(this, 96));
                hl.topMargin = t.px(Look.safeY(this, 54));
                content.addView(header, hl);
                sect.setPadding(t.px(Look.safeX(this, 96)), t.px(200), t.px(Look.safeX(this, 96)), 0);
            }
            content.addView(sect, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        final Store.Server s = store.active();
        // the page is built once the server said what it allows (up to some seconds on a slow link or away from
        // home): until then one line says what is going on (review 2026-12-24, 27)
        final TextView checking = t.ui.text("Checking " + serverName() + "…", firstTv() ? 24 : 22, Look.MUTED, 400);
        sect.addView(checking);
        // what the server allows decides the first screen; the code is the fallback for everything
        Work.NET.execute(() -> {
            String base = s == null ? null : Library.base(s);
            plainAddress = base != null && !Romm.isHttps(base);
            Romm.Probe p = base == null ? null : Romm.probe(base, 4000);
            // the invite: run out by its own word, else RomM is asked (servers that check it first: no account is made)
            final String st = invite == null ? null : ServerInvite.ranOut(invite, System.currentTimeMillis() / 1000) ? "used"
                    : PasswordSignIn.inviteState(base, invite, p == null ? null : p.version);
            runOnUiThread(() -> {
                if (!alive()) return;
                sect.removeView(checking);
                if (p != null && p.isRomm) { passwords = p.passwordLogin; oidc = p.oidc; }
                if (st != null) {
                    inviteState = st;
                    DebugLog.add(this, DebugLog.EVENT, "Invite: RomM says it is " + st);
                }
                if (invite != null && passwords) { // a friend's invite: the account first, while the invite is good
                    boolean dead = "used".equals(inviteState);
                    if (Device.touch(this)) { if (dead) deadInvite(); else showMake(); return; }
                    if (dead) Toasts.show(this, ServerInvite.words("used"), Toasts.WARN, 6000);
                    if (showPhone()) return;
                    if (first) { showRemote(!dead); return; } // (the first run: the remote, never the code)
                    showCode(); // (no home network for the phone page: the remote, over the code)
                    if (dead) typeOnTv(); else makeOnTv();
                    return;
                }
                if (passwords && Device.touch(this)) { showTyping(); return; } // typing first on a phone
                if (passwords && showPhone()) return;
                if (first) { // never the code in the setup: the remote (no home network), or RomM's website (passwords off)
                    if (passwords) showRemote(false); else otherWay();
                    return;
                }
                showCode();
            });
        });
    }

    // the status card's pulse rests while the screen is hidden (the app in the back, the screensaver)
    @Override
    protected void onStart() {
        super.onStart();
        if (pulse != null) pulse.resume();
    }

    @Override
    protected void onStop() {
        if (pulse != null) pulse.pause();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        stopPulse();
        stopPhone();
        super.onDestroy();
    }

    // ---- the first run's frame ------------------------------------------------------------------------------------------

    /** The SignIn board's glow behind the QR (rgba(146,5,242,.20) fading out), in the accent the player picked. */
    private View glow() {
        View g = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        int c = Look.ACCENT & 0x00FFFFFF;
        d.setColors(new int[]{c | 0x33000000, c});
        d.setGradientRadius(t.px(450));
        g.setBackground(d);
        g.setFocusable(false);
        return g;
    }

    /** In the hand: the header Look.edge from the sides; the purple button at the foot, placed for the form. */
    private void arrangeFirst() {
        if (firstPage == null) return;
        boolean n = Look.narrow(this);
        int edge = t.px(Look.edge(this));
        LinearLayout.LayoutParams hl = (LinearLayout.LayoutParams) header.getLayoutParams();
        hl.leftMargin = hl.rightMargin = edge;
        hl.topMargin = t.px(n ? 88 : 54);
        header.setLayoutParams(hl);
        if (steps != null) steps.arrange();
        placeBottom();
    }

    /** The first run in the hand: a step's purple button (and a quiet one, or null) pinned at the foot. */
    private void pin(View primary, View quiet) {
        dropPinned();
        if (content == null || scroll == null) return;
        pinnedBox = SetupSteps.pinned(this, t.ui, primary, quiet);
        content.addView(pinnedBox);
        placeBottom();
    }

    private void dropPinned() {
        if (pinnedBox != null && pinnedBox.getParent() == content) content.removeView(pinnedBox);
        pinnedBox = null;
        placeBottom();
    }

    /** The pinned buttons sit on the keyboard; the page scrolls in the room above them. */
    private void placeBottom() {
        if (scroll == null || !first) return;
        int room = 0;
        if (pinnedBox != null) {
            SetupSteps.arrangePinned(this, t.ui, pinnedBox);
            FrameLayout.LayoutParams pl = (FrameLayout.LayoutParams) pinnedBox.getLayoutParams();
            pl.bottomMargin += keyboard;
            pinnedBox.setLayoutParams(pl);
            boolean quiet = pinnedBox.getTag() instanceof View[] && ((View[]) pinnedBox.getTag())[1] != null;
            room = Look.narrow(this) ? t.px(56 + 96 + (quiet ? Look.HAND_N : 0) + 24) : t.px(40 + 76 + 24);
        }
        FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) scroll.getLayoutParams();
        if (sl.bottomMargin == room + keyboard) return;
        sl.bottomMargin = room + keyboard;
        scroll.setLayoutParams(sl);
    }

    /** The keyboard came up or went down (the window doesn't move for it): the button rides on it, the field shows. */
    private void keyboardMoved() {
        if (!alive() || scroll == null) return;
        int k = Math.round(Device.keyboardHeight(getWindow().getDecorView()) / Device.scale(this));
        if (k == keyboard) return;
        boolean up = k > keyboard;
        keyboard = k;
        placeBottom();
        final View f = getCurrentFocus();
        if (up && f instanceof EditText) f.post(() -> {
            Rect r = new Rect();
            f.getDrawingRect(r);
            f.requestRectangleOnScreen(r);
        });
    }

    /** For someone a friend sent here: an account is the server owner's to make (the app makes none without an invite). */
    private static final String NO_ACCOUNT = "No account yet? Ask whoever runs the server.";

    private String serverName() {
        Store.Server s = store.active();
        return s == null ? "RomM" : s.displayName();
    }

    /** Where a typed name and password go, in one line; with an http address, that they travel unencrypted (SECURITY.md). */
    private String goesTo() {
        return "They go to " + serverName() + " and aren't kept on " + Device.here(this) + "." + plainWords();
    }

    /** "" for an https address; else the warning, as a sentence that follows another. */
    private String plainWords() {
        return plainAddress ? " Its address isn't https, so they travel unencrypted: sign in on a Wi-Fi you trust." : "";
    }

    /** Left column (heading + steps) and right column (QR on white + a line under it); returns the left one. */
    private LinearLayout columns(String heading, String... steps) { return page(null, heading, null, steps); }

    /**
     * The same with the first run's eyebrow (null: "Sign in to" the server) and a line under the heading (null: none).
     * On a TV in the first run at the SignIn board's sizes: the left column 860 wide, the QR on a 520 plate at x 1120.
     */
    private LinearLayout page(String eyebrow, String heading, String body, String... steps) {
        sect.removeAllViews();
        btnRow = null;
        stopPulse();
        dot = halo = null;
        dropPinned();
        boolean big = firstTv();
        LibraryUi ui = t.ui;
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        sect.addView(left, new LinearLayout.LayoutParams(t.px(big ? 860 : 880), ViewGroup.LayoutParams.WRAP_CONTENT));
        left.addView(ui.eyebrow(eyebrow != null ? eyebrow : "Sign in to " + serverName()));
        TextView h = ui.text(heading, big ? 72 : 56, Look.TEXT, 700);
        Look.lineHeight(h, big ? 1.04f : 1.05f);
        left.addView(h, ToolsUi.top(t.px(big ? 14 : 10)));
        this.heading = h;
        if (body != null) {
            TextView p = ui.text(body, big ? 24 : 22, Look.MUTED, 400);
            Look.lineHeight(p, 1.45f);
            if (big) p.setMaxWidth(t.px(760));
            left.addView(p, ToolsUi.top(t.px(big ? 20 : 12)));
        }
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        step2 = null;
        for (int i = 0; i < steps.length; i++) list.addView(step(i + 1, steps[i]), ToolsUi.top(i == 0 ? 0 : t.px(big ? 22 : 10)));
        left.addView(list, ToolsUi.top(t.px(big ? 40 : 28)));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(big ? Gravity.CENTER_HORIZONTAL | Gravity.TOP : Gravity.CENTER);
        qr = new ImageView(this);
        qr.setBackground(ui.round(Look.WHITE, big ? 36 : 27));
        int qp = t.px(big ? 44 : 27);
        qr.setPadding(qp, qp, qp, qp);
        right.addView(qr, new LinearLayout.LayoutParams(t.px(big ? 520 : 390), t.px(big ? 520 : 390)));
        note = ui.text("", big ? 21 : 19, big ? Look.MUTED : Look.DIM, 400);
        note.setGravity(Gravity.CENTER);
        note.setMaxLines(2);
        note.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl;
        if (big) { // the Wi-Fi mark before the line, the two centred under the plate
            note.setCompoundDrawables(Icons.draw(Icons.I.WIFI, Look.MUTED, t.px(26)), null, null, null);
            note.setCompoundDrawablePadding(t.px(12));
            note.setMaxWidth(t.px(620));
            nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nl.topMargin = t.px(34);
        } else {
            nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nl.topMargin = t.px(40);
        }
        right.addView(note, nl);
        LinearLayout.LayoutParams rl = big ? new LinearLayout.LayoutParams(t.px(620), ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        rl.leftMargin = t.px(big ? 1120 - 96 - 860 : 56); // (the board's right column starts at x 1120)
        sect.addView(right, rl);
        this.left = left;
        this.right = right;
        arrange();
        return left;
    }

    /**
     * On a phone or tablet: sideways the two columns of the board; upright one column between the page's edges, the
     * code (smaller) under the steps and the buttons one under the other across it. Only sizes and places change.
     * The typing screen has no code. A TV keeps the board as built.
     */
    private void arrange() {
        if (first && Device.touch(this)) arrangeFirst();
        if (left == null || !Device.touch(this)) return;
        boolean n = Look.narrow(this);
        int edge = t.px(Look.edge(this));
        sect.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        // (the first run: the step header is above; the board's 88 between it and the eyebrow upright)
        sect.setPadding(edge, t.px(first ? (n ? 88 : 48) : (n ? 48 : 96)), edge, n ? t.px(60) : 0);
        LinearLayout.LayoutParams ll = (LinearLayout.LayoutParams) left.getLayoutParams();
        ll.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : t.px(880);
        left.setLayoutParams(ll);
        LinearLayout.LayoutParams rl = (LinearLayout.LayoutParams) right.getLayoutParams();
        rl.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
        rl.height = n ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
        rl.weight = n ? 0 : 1;
        rl.leftMargin = n ? 0 : t.px(56);
        rl.topMargin = n ? t.px(40) : 0;
        right.setLayoutParams(rl);
        right.setVisibility(mode == Mode.TYPING ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams ql = (LinearLayout.LayoutParams) qr.getLayoutParams();
        ql.width = ql.height = t.px(n ? 300 : 390);
        qr.setLayoutParams(ql);
        LinearLayout.LayoutParams nl = (LinearLayout.LayoutParams) note.getLayoutParams();
        nl.topMargin = t.px(n ? 20 : 40);
        note.setLayoutParams(nl);
        heading.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(n ? (first ? 64 : 44) : 56));
        if (code != null) code.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(n ? 72 : 96));
        if (btnRow == null) return;
        int in = t.ui.inset();
        btnRow.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < btnRow.getChildCount(); i++) {
            View b = btnRow.getChildAt(i);
            LinearLayout.LayoutParams ol = (LinearLayout.LayoutParams) b.getLayoutParams();
            ol.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
            ol.leftMargin = !n && i > 0 ? t.px(16) - 2 * in : 0;
            ol.topMargin = n && i > 0 ? t.px(12) - 2 * in : 0;
            b.setLayoutParams(ol);
        }
        LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) btnRow.getLayoutParams();
        bl.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        bl.rightMargin = n ? -in : 0;
        btnRow.setLayoutParams(bl);
    }

    /** The row of buttons under the left column; the first one takes focus. */
    private void buttons(LinearLayout left, Object... labelsAndActions) {
        LibraryUi ui = t.ui;
        int in = ui.inset();
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        TextView first = null;
        boolean board = firstTv();
        // RomM's website sign-in (orWeb) goes on its own line under the row, a text button: three raised buttons in
        // one row run past the left column
        int count = labelsAndActions.length;
        Runnable web = null;
        if (count >= 2 && labelsAndActions[count - 2] == WEB) { web = (Runnable) labelsAndActions[count - 1]; count -= 2; }
        for (int i = 0; i + 1 < count; i += 2) {
            TextView b = ui.button(LibraryUi.SECONDARY, (String) labelsAndActions[i], null, (Runnable) labelsAndActions[i + 1]);
            if (board) { // the SignIn board's raised button: 68 high, 22 bold, 32 at the sides
                b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(22));
                b.setPadding(t.px(32) + in, 0, t.px(32) + in, 0);
                b.getLayoutParams().height = t.px(68) + 2 * in;
            }
            if (first == null) { first = b; row.addView(b); continue; }
            LinearLayout.LayoutParams ol = (LinearLayout.LayoutParams) b.getLayoutParams();
            ol.leftMargin = t.px(16) - 2 * in;
            row.addView(b, ol);
        }
        LinearLayout.LayoutParams bl = ToolsUi.top(t.px(30) - in);
        bl.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        bl.leftMargin = -in;
        left.addView(row, bl);
        if (web != null) {
            TextView w = ui.button(LibraryUi.TERTIARY, "Sign in on RomM's website", null, web);
            if (board) w.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(22));
            LinearLayout.LayoutParams wl = (LinearLayout.LayoutParams) w.getLayoutParams();
            wl.topMargin = t.px(12) - 2 * in;
            wl.leftMargin = -in;
            left.addView(w, wl);
        }
        btnRow = row;
        arrange();
        if (first != null) first.requestFocus();
    }

    private TextView statusLine(LinearLayout left, String s, int topPx) {
        status = t.ui.text(s, 20, Look.MUTED, 400);
        Look.lineHeight(status, 1.4f);
        left.addView(status, ToolsUi.top(t.px(topPx)));
        return status;
    }

    /**
     * A numbered step (.step): number in a 30 px circle, text 22 SOFT, 48 high. On a TV in the first run the SignIn
     * board's: a 44 px raised circle with the number 20 bold, text 24.
     */
    private LinearLayout step(int n, String s) {
        boolean big = firstTv();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(t.px(big ? 44 : 48));
        TextView b = t.ui.text(String.valueOf(n), big ? 20 : 16, big ? Look.TEXT : Look.MUTED, 700);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Look.oval(big ? Look.RAISED : Look.KEY));
        r.addView(b, new LinearLayout.LayoutParams(t.px(big ? 44 : 30), t.px(big ? 44 : 30)));
        TextView x = t.ui.text(s, big ? 24 : 22, big ? Look.TEXT : Look.SOFT, 400);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        xl.leftMargin = t.px(big ? 20 : 18);
        r.addView(x, xl);
        if (n == 2) step2 = x;
        return r;
    }

    private void setStatus(String s, int color) {
        if (status == null) return;
        status.setText(s);
        status.setTextColor(color);
        if (dot != null) { // the status card: green while it waits or worked, the colour of a problem otherwise
            boolean bad = color == Look.RED || color == Look.AMBER;
            dot.setBackground(Look.oval(bad ? color : Look.GREEN));
            if (halo != null) halo.setVisibility(bad ? View.INVISIBLE : View.VISIBLE);
        }
    }

    /**
     * The SignIn board's status card (a TV in the first run): a green dot that pulses (1.6 s, easing out), what this
     * screen waits for, and a line under it. setStatus writes its first line.
     */
    private void statusCard(LinearLayout left, String waiting, String line) {
        LibraryUi ui = t.ui;
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setBackground(ui.round(Look.CARD, 18));
        card.setPadding(t.px(26), t.px(22), t.px(26), t.px(22));
        FrameLayout mark = new FrameLayout(this);
        mark.setClipChildren(false);
        View ring = new View(this);
        ring.setBackground(Look.oval(Look.GREEN));
        ring.setAlpha(0f);
        View core = new View(this);
        core.setBackground(Look.oval(Look.GREEN));
        mark.addView(ring, new FrameLayout.LayoutParams(t.px(14), t.px(14)));
        mark.addView(core, new FrameLayout.LayoutParams(t.px(14), t.px(14)));
        card.addView(mark, new LinearLayout.LayoutParams(t.px(14), t.px(14)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        status = ui.text(waiting, 22, Look.TEXT, 700);
        words.addView(status);
        words.addView(ui.text(line, 18, Look.MUTED, 400), ToolsUi.top(t.px(4)));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = t.px(18);
        card.addView(words, wl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(t.px(760), ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = t.px(44);
        left.addView(card, cl);
        dot = core;
        halo = ring;
        // the board's box-shadow growing from 0 to 16 px around the 14 px dot while it fades from .55 to nothing
        stopPulse();
        pulse = ValueAnimator.ofFloat(0f, 1f);
        pulse.setDuration(1600);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setInterpolator(new DecelerateInterpolator());
        pulse.addUpdateListener(an -> {
            float f = (float) an.getAnimatedValue(), s = 1f + f * 32f / 14f;
            ring.setScaleX(s);
            ring.setScaleY(s);
            ring.setAlpha(.55f * (1f - f));
        });
        pulse.start();
    }

    private void stopPulse() {
        if (pulse != null) pulse.cancel();
        pulse = null;
    }

    private void otherWay() {
        if (setup) { setResult(RESULT_WEB); finish(); return; }
        // RomM's own web sign-in (its single sign-on) in the website view
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        finish();
    }

    // ---- with your phone ------------------------------------------------------------------------------

    /** The phone page and its QR; false when this TV has no home-network address to serve it on. */
    private boolean showPhone() {
        if (mode == Mode.SIGNED_IN) return true; // (nothing to show, and no "not on a home network" either)
        final PhoneLogin[] self = new PhoneLogin[1];
        PhoneLogin fresh = self[0] = new PhoneLogin(this, new PhoneLogin.Handler() {
            @Override public String signIn(String user, String pass) {
                Store.Server s = here();
                return s == null ? "error:the server changed" : PasswordSignIn.signIn(SignInActivity.this, s, user, pass, SignInActivity.this::wanted);
            }
            @Override public String register(String user, String pass, String email) {
                Store.Server s = here();
                return s == null ? "error:the server changed" : PasswordSignIn.register(SignInActivity.this, s, invite, user, pass, email, SignInActivity.this::wanted);
            }
            @Override public void onSignedIn() {
                main.post(() -> { if (phone == self[0]) signedIn(store.active(), null); });
            }
            @Override public void onExpired(boolean timedOut) {
                main.post(() -> {
                    if (phone != self[0] || !alive() || mode == Mode.SIGNED_IN) return;
                    showPhone(); // a fresh link, never a dead QR on screen
                    if (!timedOut) setStatus("Too many tries with the wrong password. Scan the new code to try again.", Look.RED);
                });
            }
        });
        fresh.setServerName(serverName());
        boolean make = invite != null && !"used".equals(inviteState);
        if (invite != null) fresh.stage(make ? PhoneLogin.MAKE : PhoneLogin.SIGNIN, make ? null : ServerInvite.words("used"));
        String link = fresh.start();
        if (link == null) return false; // (no home network: the way showing stays, its code still running)
        leave();
        phone = fresh;
        mode = Mode.PHONE;
        boolean tv = Device.tv(this);
        if (firstTv()) { // the first run: the SignIn board (no code to approve)
            String here = Device.here(this);
            LinearLayout left = make
                    ? page("Your account", "Make your account\nwith your phone",
                            "Pick a name and password on your phone instead of with the remote. " + Device.hereCap(this)
                                    + " signs itself in the moment you're done.",
                            "Scan the code with your phone's camera",
                            "Pick your " + serverName() + " name and password there",
                            "That's it: " + here + " signs in by itself")
                    : page("Sign in", "Sign in with\nyour phone",
                            "Type your name and password on your phone instead of with the remote. " + Device.hereCap(this)
                                    + " signs itself in the moment you're done." + (invite == null ? " " + NO_ACCOUNT : ""),
                            "Scan the code with your phone's camera",
                            "Type the user name and password of your " + serverName() + " account there",
                            "That's it: " + here + " signs in by itself");
            statusCard(left, "Waiting for your phone", "Your password goes from your phone to " + here + " only");
            String typeHere = "Type on " + here + " instead";
            if (make) buttons(left, orWeb(typeHere, (Runnable) this::makeOnTv, "I have an account: sign in", (Runnable) this::typeOnTv));
            else buttons(left, orWeb(typeHere, (Runnable) this::typeOnTv));
            qr.setImageBitmap(Ui.qr(link, t.px(432)));
            note.setText("Your phone needs to be on the same Wi-Fi as " + here);
            return true;
        }
        if (make) { // a friend's invite: the account is made on the phone
            LinearLayout left = columns(tv ? "Make your account with your phone" : "Make your account with another phone",
                    tv ? "Scan this code with your phone's camera" : "Scan this code with that phone's camera",
                    "Pick a username and a password there",
                    Device.hereCap(this) + " makes your account and signs in by itself");
            statusLine(left, tv ? "Your phone needs to be on the same Wi-Fi as this TV. Already have an account there? The page has Sign in."
                    : "That phone needs to be on the same Wi-Fi as " + Device.here(this) + ".", 40);
            if (tv) buttons(left, "Type it on the TV", (Runnable) this::makeOnTv, "I have an account: sign in", (Runnable) this::typeOnTv);
            else buttons(left, "Type it here", (Runnable) this::showMake);
            qr.setImageBitmap(Ui.qr(link, t.px(336)));
            note.setText("Same Wi-Fi only · " + Romm.shortForm(link.substring(0, link.lastIndexOf('/'))));
            return true;
        }
        LinearLayout left = columns(tv ? "Sign in with your phone" : "Sign in with another phone",
                tv ? "Scan this code with your phone's camera" : "Scan this code with that phone's camera",
                "Type your RomM username and password there",
                Device.hereCap(this) + " signs in by itself");
        statusLine(left, tv ? "Your phone needs to be on the same Wi-Fi as this TV. Nothing is typed or kept on the TV."
                : "That phone needs to be on the same Wi-Fi as " + Device.here(this) + ". Nothing is typed or kept on it.", 40);
        if (first) buttons(left, orWeb(tv ? "Type it on the TV" : "Type it here", (Runnable) this::typeHere)); // (never the code)
        else buttons(left, "Approve with a code", (Runnable) this::showCode,
                tv ? "Type it on the TV" : "Type it here", (Runnable) this::typeHere);
        qr.setImageBitmap(Ui.qr(link, t.px(336)));
        note.setText("Same Wi-Fi only · " + Romm.shortForm(link.substring(0, link.lastIndexOf('/'))));
        return true;
    }

    /** orWeb's mark in a buttons() list: RomM's website sign-in, on its own line under the row. */
    private static final Object WEB = new Object();

    /**
     * The first run's buttons, and RomM's website sign-in after them when the server has its own single sign-on (an
     * account without a password there has no other way in without the code).
     */
    private Object[] orWeb(Object... labelsAndActions) {
        if (!oidc) return labelsAndActions;
        Object[] all = java.util.Arrays.copyOf(labelsAndActions, labelsAndActions.length + 2);
        all[labelsAndActions.length] = WEB;
        all[labelsAndActions.length + 1] = (Runnable) this::otherWay;
        return all;
    }

    /**
     * The first run on a TV with no home network (the phone page has nowhere to be served): typing with the remote,
     * never the code. The form opens at once; this stays behind it. In the hand: typing on the screen itself.
     */
    private void showRemote(boolean make) {
        if (Device.touch(this)) { if (make) showMake(); else showTyping(); return; }
        if (!leave()) return;
        mode = Mode.TYPING;
        LinearLayout left = page(make ? "Your account" : "Sign in", make ? "Make your account\nwith the remote" : "Sign in with\nthe remote",
                Device.hereCap(this) + " isn't on a home network right now, so your phone can't reach it. Type your name and"
                        + " password with the remote instead.");
        right.setVisibility(View.GONE);
        statusLine(left, goesTo(), 40);
        Runnable type = make ? this::makeOnTv : this::typeOnTv;
        buttons(left, orWeb("Type with the remote", type, "Try your phone again", (Runnable) this::usePhone));
        if (make) makeOnTv(); else typeOnTv();
    }

    private void stopPhone() {
        if (phone != null) phone.stop();
        phone = null;
    }

    /** "Type it here": on a phone or tablet the typing screen, on a TV the form for the remote. */
    private void typeHere() {
        if (Device.touch(this)) showTyping();
        else typeOnTv();
    }

    /** Another phone signs in for this one (its page server starts now, not before). */
    private void usePhone() {
        if (!showPhone()) Toasts.show(this, Device.hereCap(this) + " isn't on a home network right now", Toasts.WARN);
    }

    // ---- typing it here (a phone or tablet) -----------------------------------------------------------------

    /**
     * A phone's first way: the username and password typed on the screen itself, then quieter, a code or another
     * phone. The page for another phone isn't served until that is picked.
     */
    private void showTyping() {
        if (!leave()) return;
        mode = Mode.TYPING;
        if (first) { typeFirst(false); return; }
        LinearLayout left = columns("Type your RomM username and password");
        int in = t.ui.inset();
        userField = field("Username", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_NEXT);
        passField = field("Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE);
        passField.setOnEditorActionListener((v, action, e) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            submitTyped();
            return true;
        });
        left.addView(userField, ToolsUi.top(t.px(4))); // under the (empty) list of steps, 28 below the heading
        left.addView(passField, ToolsUi.top(t.px(12)));
        TextView go = t.ui.button(LibraryUi.PRIMARY, "Sign in", null, this::submitTyped);
        LinearLayout.LayoutParams gl = (LinearLayout.LayoutParams) go.getLayoutParams();
        gl.width = ViewGroup.LayoutParams.MATCH_PARENT;
        gl.topMargin = t.px(28) - in;
        gl.leftMargin = gl.rightMargin = -in;
        left.addView(go, gl);
        statusLine(left, goesTo(), 16);
        if (invite != null && !"used".equals(inviteState)) // (from Make your account: the way back to it)
            buttons(left, "Make an account instead", (Runnable) this::showMake, "Approve with a code instead", (Runnable) this::showCode);
        else buttons(left, "Approve with a code instead", (Runnable) this::showCode, "Use another phone", (Runnable) this::usePhone);
        go.requestFocus(); // with a controller: Sign in, between the fields and the other ways
    }

    // ---- a new account from a friend's invite (EXTRA_INVITE) ---------------------------------------------------------

    /** On a phone or tablet: username, password and an optional email typed here; RomM makes the account. */
    private void showMake() {
        if (!leave()) return;
        mode = Mode.TYPING;
        if (first) { typeFirst(true); return; }
        LinearLayout left = columns("Make your account");
        int in = t.ui.inset();
        userField = field("Username", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_NEXT);
        passField = field("Password (6 characters or more)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_NEXT);
        emailField = field("Email (you can leave it empty)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_DONE);
        emailField.setOnEditorActionListener((v, action, e) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            submitMade();
            return true;
        });
        left.addView(userField, ToolsUi.top(t.px(4)));
        left.addView(passField, ToolsUi.top(t.px(12)));
        left.addView(emailField, ToolsUi.top(t.px(12)));
        TextView go = t.ui.button(LibraryUi.PRIMARY, "Make my account", null, this::submitMade);
        LinearLayout.LayoutParams gl = (LinearLayout.LayoutParams) go.getLayoutParams();
        gl.width = ViewGroup.LayoutParams.MATCH_PARENT;
        gl.topMargin = t.px(28) - in;
        gl.leftMargin = gl.rightMargin = -in;
        left.addView(go, gl);
        statusLine(left, "Letters, numbers, _ and - in the username. " + goesTo(), 16);
        buttons(left, "I have an account: sign in", (Runnable) this::showTyping, "Use another phone", (Runnable) this::usePhone);
        go.requestFocus();
    }

    /**
     * The first run in the hand (board PhoneSignIn): "Make your account" (make) or "Sign in", a name and a password (with
     * an eye to show it), RomM's refusal on the line under them, and the purple button pinned at the foot, riding on the
     * keyboard. No email, no code, no other phone. RomM's website sign-in is the quiet button when the server has one.
     */
    private void typeFirst(boolean make) {
        boolean live = invite != null && !"used".equals(inviteState);
        LinearLayout left = page("Your account", make ? "Make your account" : "Sign in",
                (make ? "Pick a name and password for " + serverName() + ". "
                        : "Type the user name and password of your account on " + serverName() + ". " + (live ? "" : NO_ACCOUNT + " "))
                        + Device.hereCap(this) + " stays signed in." + plainWords());
        int in = t.ui.inset();
        userField = field("", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, EditorInfo.IME_ACTION_NEXT);
        passField = field("", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE);
        emailField = null;
        passField.setOnEditorActionListener((v, action, e) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            if (make) submitMade(); else submitTyped();
            return true;
        });
        left.addView(fieldLabel("Your name"), ToolsUi.top(0)); // (28 under the line, as the empty list of steps keeps)
        left.addView(userField, ToolsUi.top(t.px(12)));
        left.addView(fieldLabel("Password"), ToolsUi.top(t.px(32)));
        left.addView(withEye(passField), ToolsUi.top(t.px(12)));
        statusLine(left, "", 20); // RomM's answer: red for a refusal, amber for an invite used up
        LinearLayout works = new LinearLayout(this);
        works.setGravity(Gravity.CENTER_VERTICAL);
        works.addView(t.ui.iconView(Icons.I.CHECK, Look.GREEN, 36));
        TextView wt = t.ui.text("Messages, parties and every game work", 28, Look.MUTED, 400);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = t.px(20);
        works.addView(wt, wl);
        left.addView(works, ToolsUi.top(t.px(20)));
        if (make) left.addView(linkLine("Already have an account? ", "Sign in", this::showTyping), linkPlace());
        else if (live) left.addView(linkLine("No account yet? ", "Make an account", this::showMake), linkPlace());
        TextView go = t.ui.button(LibraryUi.PRIMARY, make ? "Make my account" : "Sign in", null, make ? this::submitMade : this::submitTyped);
        TextView web = null;
        if (oidc) {
            web = t.ui.button(LibraryUi.TERTIARY, "Sign in on RomM's website", null, this::otherWay);
            web.getLayoutParams().height = t.px(t.ui.hand(62)) + 2 * in;
        }
        if (scroll != null) pin(go, web);
        else { // (a TV never comes here: it signs in on the phone page or with the remote; kept whole all the same)
            LinearLayout.LayoutParams gl = (LinearLayout.LayoutParams) go.getLayoutParams();
            gl.width = ViewGroup.LayoutParams.MATCH_PARENT;
            gl.topMargin = t.px(28) - in;
            gl.leftMargin = gl.rightMargin = -in;
            left.addView(go, gl);
            if (web != null) left.addView(web);
        }
        go.requestFocus(); // with a controller: the purple button first
    }

    /** A field's name above it (PhoneSignIn: "Your name", "Password"). */
    private TextView fieldLabel(String s) {
        return t.ui.text(s, 28, Look.MUTED, 400);
    }

    /** The password field with an eye at its end: shows the password, or hides it again. */
    private View withEye(final EditText f) {
        FrameLayout box = new FrameLayout(this);
        int eye = t.px(Look.TAP_N);
        f.setPadding(f.getPaddingLeft(), f.getPaddingTop(), eye, f.getPaddingBottom());
        box.addView(f, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final FrameLayout b = new FrameLayout(this);
        final ImageView icon = t.ui.iconView(EYE, Look.MUTED, 40);
        b.addView(icon, new FrameLayout.LayoutParams(t.px(40), t.px(40), Gravity.CENTER));
        b.setBackground(Look.control(this, new GradientDrawable(), LibraryUi.PILL));
        b.setContentDescription("Show password");
        t.ui.clickable(b, () -> {
            boolean shown = (f.getInputType() & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
            int at = f.getSelectionEnd();
            Typeface face = f.getTypeface();
            f.setInputType(InputType.TYPE_CLASS_TEXT | (shown ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
            f.setTransformationMethod(shown ? PasswordTransformationMethod.getInstance() : HideReturnsTransformationMethod.getInstance());
            f.setTypeface(face);
            f.setSelection(Math.max(0, Math.min(at, f.length())));
            icon.setImageDrawable(Icons.draw(shown ? EYE : EYE_OFF, Look.MUTED));
            b.setContentDescription(shown ? "Show password" : "Hide password");
        });
        box.addView(b, new FrameLayout.LayoutParams(eye, eye, Gravity.END | Gravity.CENTER_VERTICAL));
        return box;
    }

    /** "Already have an account? Sign in": the sentence quiet, its last words the link (lavender, bold). */
    private TextView linkLine(String lead, String link, Runnable click) {
        TextView b = t.ui.button(LibraryUi.TERTIARY, lead + link, null, click);
        SpannableStringBuilder sb = new SpannableStringBuilder(lead);
        int at = sb.length();
        sb.append(link);
        sb.setSpan(new ForegroundColorSpan(Look.LAVENDER), at, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD), at, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(sb);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(Look.text(this, 22)));
        return b;
    }

    /** Where the link line goes: under the tick line, its text in line with the page (a finger's height upright). */
    private LinearLayout.LayoutParams linkPlace() {
        int in = t.ui.inset();
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, t.px(t.ui.hand(62)) + 2 * in);
        l.topMargin = t.px(8) - in;
        l.leftMargin = -in - t.px(10);
        return l;
    }

    /** The invite is used up or ran out: the sign-in, saying so (no form RomM would refuse). */
    private void deadInvite() {
        showTyping();
        setStatus(ServerInvite.words("used"), Look.AMBER);
    }

    private void submitMade() {
        if (userField == null || passField == null) return;
        EditText last = emailField != null ? emailField : passField; // (the first run asks no email)
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(last.getWindowToken(), 0);
        made(userField.getText().toString().trim(), passField.getText().toString(), emailField == null ? "" : emailField.getText().toString().trim());
    }

    /** The same with the remote (Ui.showForm: the keyboard waits for OK on a field). */
    private void makeOnTv() {
        final EditText user = Ui.input(this, "Username", "");
        user.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        final EditText pass = Ui.input(this, "Password (6 characters or more)", "");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText mail = Ui.input(this, "Email (you can leave it empty)", "");
        mail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        LinearLayout box = Ui.dialogBox(this);
        box.addView(Ui.text(this, "Pick a username (letters, numbers, _ and -) and a password. " + goesTo(), 15, Look.MUTED));
        for (EditText e : new EditText[]{user, pass, mail}) {
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fl.topMargin = Look.px(this, e == user ? 14 : 10);
            box.addView(e, fl);
        }
        Ui.showForm(Ui.dialog(this, "Make your account on " + serverName()).setView(box)
                .setPositiveButton("Make my account", (d, w) -> made(user.getText().toString().trim(), pass.getText().toString(), mail.getText().toString().trim()))
                .setNegativeButton("Cancel", null));
        user.requestFocus();
    }

    private void made(final String user, final String pass, final String email) {
        if (mode == Mode.SIGNED_IN || making) return;
        String bad = ServerInvite.accountProblem(user, pass, email);
        if (bad != null) { setStatus(bad, Look.RED); Toasts.show(this, bad, Toasts.WARN, 3500); return; }
        final Store.Server s = here();
        if (s == null) { finish(); return; }
        making = true;
        setStatus("Making your account…", Look.MUTED);
        Work.NET.execute(() -> {
            final String r = PasswordSignIn.register(this, s, invite, user, pass, email, this::wanted);
            runOnUiThread(() -> {
                making = false;
                if (!alive() || mode == Mode.SIGNED_IN) return;
                if ("ok".equals(r)) { stopPhone(); signedIn(s, null); return; }
                if ("used".equals(r) || r.startsWith("made:")) { // nothing more to make: the sign-in, saying why
                    inviteState = "used";
                    if (Device.touch(this)) showTyping(); else typeOnTv();
                    setStatus(ServerInvite.words(r), Look.AMBER);
                    return;
                }
                String why = ServerInvite.words(r);
                setStatus(why, Look.RED);
                Toasts.show(this, why, Toasts.WARN, 3500);
            });
        });
    }

    /** A field of the typing screen, as tall as a finger. */
    private EditText field(String hint, int type, int action) {
        EditText e = Ui.input(this, hint, "");
        e.setInputType(type);
        e.setImeOptions(action | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(28));
        e.setMinHeight(t.px(Look.TAP_N));
        return e;
    }

    private void submitTyped() {
        if (userField == null || passField == null) return;
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(passField.getWindowToken(), 0); // the status line shows how it went
        typed(userField.getText().toString().trim(), passField.getText().toString());
    }

    /** Username and password with the remote (Ui.showForm: the keyboard waits for OK on a field). */
    private void typeOnTv() {
        final EditText user = Ui.input(this, "Username", "");
        user.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        final EditText pass = Ui.input(this, "Password", "");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout box = Ui.dialogBox(this);
        // (who makes an account is on the page behind this form; here it would be a fifth line over two fields)
        box.addView(Ui.text(this, "The user name and password of your account on " + serverName() + ". " + goesTo(), 15, Look.MUTED));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.topMargin = Look.px(this, 14);
        box.addView(user, fl);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pl.topMargin = Look.px(this, 10);
        box.addView(pass, pl);
        Ui.showForm(Ui.dialog(this, "Sign in to " + serverName()).setView(box)
                .setPositiveButton("Sign in", (d, w) -> typed(user.getText().toString().trim(), pass.getText().toString()))
                .setNegativeButton("Cancel", null));
        user.requestFocus();
    }

    private void typed(final String user, final String pass) {
        if (mode == Mode.SIGNED_IN) return;
        if (user.isEmpty() || pass.isEmpty()) {
            // (on the page's own form the note would sit on the Sign in button: the status line says it there)
            if (userField != null && status != null) setStatus("Type both your name and password", Look.AMBER);
            else Toasts.show(this, "Type both your name and password", Toasts.WARN);
            return;
        }
        final Store.Server s = here();
        if (s == null) { finish(); return; }
        setStatus("Signing in…", Look.MUTED);
        Work.NET.execute(() -> {
            final String r = PasswordSignIn.signIn(this, s, user, pass, this::wanted);
            runOnUiThread(() -> {
                if (!alive() || mode == Mode.SIGNED_IN) return;
                if ("ok".equals(r)) { stopPhone(); signedIn(s, null); return; }
                String why = "denied".equals(r) ? "Wrong username or password." : "Couldn't sign in (" + r.substring(r.indexOf(':') + 1) + ").";
                setStatus(why, Look.RED);
                Toasts.show(this, why, Toasts.WARN, 3500);
            });
        });
    }

    // ---- approve with a code ----------------------------------------------------------------------------

    private void showCode() {
        if (FirstRun.in(getIntent())) { otherWay(); return; } // the first run never shows the typed code: RomM's website instead
        if (!leave()) return;
        mode = Mode.CODE;
        boolean tv = Device.tv(this);
        LinearLayout left = columns(tv ? "Approve this TV from your phone" : "Approve " + Device.here(this) + " with a code",
                tv ? "Open RomM on a phone or computer where you're signed in" : "Open RomM on another phone or a computer where you're signed in",
                "Scan this code, or go to /pair/device",
                "Type the code and approve " + Device.here(this));
        left.addView(t.ui.eyebrow("Your code"), ToolsUi.top(t.px(40)));
        code = t.ui.text("····-····", Look.narrow(this) ? 72 : 96, Look.TEXT, 700); // upright: fits a phone's width
        code.setLetterSpacing(0.12f);
        code.setSingleLine(true);
        Look.lineHeight(code, 1f);
        left.addView(code, ToolsUi.top(t.px(8)));
        statusLine(left, "Getting a code…", 14);
        if (passwords) {
            buttons(left, "New code", (Runnable) () -> { announce = true; newCode(); },
                    tv ? "Use your phone" : "Use another phone", (Runnable) this::usePhone,
                    tv ? "Type it on the TV" : "Type it here", (Runnable) this::typeHere);
        } else {
            buttons(left, "New code", (Runnable) () -> { announce = true; newCode(); },
                    oidc ? "Sign in on RomM's website" : "Sign in another way", (Runnable) this::otherWay);
        }
        newCode();
    }

    /** A code (again) for the code screen: its timers and the old code go first. */
    private void newCode() {
        if (mode != Mode.CODE) return;
        main.removeCallbacksAndMessages(null);
        deviceCode = null;
        if (code == null) return;
        code.setText("····-····");
        setStatus("Getting a code…", Look.MUTED);
        final Store.Server s = store.active();
        Work.NET.execute(() -> {
            String b = s == null ? null : Library.base(s);
            RommApi.Reply r = null;
            if (b != null) {
                try { r = RommApi.call("POST", b + "/api/auth/device/init", PasswordSignIn.deviceRequest(this).toString()); }
                catch (Exception ignored) { }
            }
            final RommApi.Reply got = r;
            final String base = b;
            runOnUiThread(() -> {
                if (!alive() || mode != Mode.CODE || code == null) return;
                boolean say = announce;
                announce = false;
                if (got == null || !got.ok()) {
                    setStatus(codeRefusedWords(base != null, got == null ? 0 : got.code), Look.RED);
                    return;
                }
                JSONObject j = got.json();
                deviceCode = j.optString("device_code");
                String uc = j.optString("user_code");
                String shown = uc.length() == 8 ? uc.substring(0, 4) + "-" + uc.substring(4) : uc;
                code.setText(shown);
                if (say) Toasts.show(SignInActivity.this, "New code: " + shown);
                expiresAt = System.currentTimeMillis() + j.optInt("expires_in", 600) * 1000L;
                intervalMs = Math.max(3, j.optInt("interval", 5)) * 1000;
                // the phone is best sent to the https (away) address: it works at home and away
                String phoneBase = Library.forPhone(s, base); // (never one unchecked: X7)
                String path = j.optString("verification_path_complete", "/pair/device?user_code=" + uc);
                qr.setImageBitmap(Ui.qr(phoneBase + path, t.px(336)));
                String host = Romm.shortForm(phoneBase);
                if (step2 != null) step2.setText("Scan this code, or go to " + host + j.optString("verification_path", "/pair/device"));
                note.setText("Opens " + host + path);
                tick();
                main.postDelayed(this::poll, intervalMs);
            });
        });
    }

    private final Runnable ticker = this::tick;

    private void tick() {
        if (mode != Mode.CODE || deviceCode == null) return;
        long left = Math.max(0, expiresAt - System.currentTimeMillis()) / 1000;
        setStatus(String.format(java.util.Locale.US, "Good for %d:%02d more. Yosemite Arcade signs in by itself once you approve.",
                left / 60, left % 60), Look.MUTED);
        main.removeCallbacks(ticker);
        main.postDelayed(ticker, 1000);
    }

    private void poll() {
        if (mode != Mode.CODE || deviceCode == null || !alive()) return;
        if (System.currentTimeMillis() > expiresAt) { newCode(); return; }
        final String dc = deviceCode;
        final Store.Server s = store.active();
        Work.NET.execute(() -> {
            String b = Library.base(s);
            RommApi.Reply r = b == null ? null
                    : RommApi.call("POST", b + "/api/auth/device/token", "{\"device_code\":\"" + dc + "\"}");
            runOnUiThread(() -> {
                if (!alive() || mode != Mode.CODE || !dc.equals(deviceCode)) return;
                if (r != null && r.ok() && !r.json().optString("access_token").isEmpty()) {
                    signedIn(s, r.json().optString("access_token"));
                    return;
                }
                String why = r == null ? "" : r.body;
                if (why.contains("expired")) { newCode(); return; }
                if (why.contains("denied")) {
                    main.removeCallbacks(ticker);
                    setStatus("Not approved on the phone. Press New code to try again.", Look.RED);
                    return;
                }
                if (why.contains("slow_down")) intervalMs += 2000;
                main.postDelayed(this::poll, intervalMs);
            });
        });
    }

    // ---- signed in --------------------------------------------------------------------------------------


    /**
     * Why there is no sign-in code, in the player's words (review L4: every failure blamed the RomM version, also no
     * answer and a server error). Only a 404 or 405 means RomM has no code sign-in: older than 5.4.
     */
    static String codeRefusedWords(boolean reached, int code) {
        if (!reached || code == 0) return "Can't reach your server right now. Press New code to try again.";
        if (code == 404 || code == 405) return "Your server has no code sign-in: it needs RomM 5.4 or newer. Sign in with your password instead.";
        if (code >= 500) return "Your server had a problem making a code (" + code + "). Press New code to try again.";
        return "Your server didn't give a code (" + code + "). Press New code to try again, or sign in with your password.";
    }
    /** What comes after "Signed in": the library, or in the first run the check of this device (step 3). */
    private String next() { return first ? "checking " + Device.here(this) : "opening your library"; }

    /** token: from the code; null after a password sign-in (PasswordSignIn already kept what RomM gave). */
    private void signedIn(Store.Server s, String token) {
        if (s == null || mode == Mode.SIGNED_IN) return;
        mode = Mode.SIGNED_IN; // (the phone page, if any, stays until the screen goes: it tells its phone it worked)
        main.removeCallbacksAndMessages(null);
        // said now, not after the wait below: Back during "Signed in" still answers signed in (else the screen that
        // asked would go back to the last person, with this one's sign-in already in place)
        if (setup) setResult(RESULT_OK);
        if (token != null) {
            Auth.replace(this, s, Auth.SignIn.token(token)); // (SI-D13)
            DebugLog.add(this, DebugLog.EVENT, "Signed in with a code (device pairing)");
        }
        setStatus("Signed in · " + next(), Look.GREEN);
        Work.NET.execute(() -> {
            String b = Library.base(s);
            if (b != null && token != null && Auth.webSignedIn(s)) {
                // A website sign-in from before is still on this TV, and RomM goes by it first. When the code is
                // another person's, it has to go, or the TV stays the last person with this code filed under them.
                JSONObject web = Library.json(b + "/api/users/me");
                String byWeb = web == null ? null : web.optString("username", null), byCode = RommApi.userOf(b, token);
                // only when both are known and differ: "RomM didn't say" is not another person (SI-D3)
                if (byCode != null && byWeb != null && !byCode.equalsIgnoreCase(byWeb)) {
                    Auth.replace(this, s, Auth.SignIn.withoutWeb(token));
                    DebugLog.add(this, DebugLog.EVENT, "Sign-in: the code is someone else's than the website sign-in on this TV; that one was removed");
                }
            }
            // filed as this device's person now, not at the next library load: a Sign out or a look at Who's playing
            // before that would act on the person from before (their profile removed, or this sign-in filed under them)
            Profiles.sync(this, s, b);
            JSONObject me = b == null ? null : Library.json(b + "/api/users/me");
            String who = me == null ? null : me.optString("username", null);
            runOnUiThread(() -> {
                if (!Ui.alive(this)) return; // Back meanwhile: no jump to the library from a closed screen
                if (who != null) setStatus("Signed in as " + who + " · " + next(), Look.GREEN);
                Toasts.show(this, who != null ? "Signed in as " + who : "Signed in", Toasts.OK);
                // a password sign-in brings RomM's web sign-in: messages and parties can start now
                Who.person(false); // the hangout carries a name (and a password sign-in can open one now)
                if (token == null) PlayingWatch.now();
                main.postDelayed(() -> {
                    if (setup) { setResult(RESULT_OK); finish(); return; }
                    // opened from a screen (Settings, Play together): back to it
                    if (getIntent().getStringExtra(EXTRA_BACK) != null) { finish(); return; }
                    startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    finish();
                }, 1500);
            });
        });
    }
}
