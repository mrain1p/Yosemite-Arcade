package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
    /** New code was pressed: say the new code in a toast once it's here. */
    private boolean announce;
    /** What the server allows: passwords (phone page, typing on the TV), its own single sign-on. */
    private boolean passwords = true, oidc;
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

    @Override
    public boolean turns() { return true; }

    /** The phone turned: the same views take the form's arrangement. A code on screen stays (no new code is asked for). */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm) arrange();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        setup = getIntent().getBooleanExtra(EXTRA_SETUP, false);
        invite = getIntent().getStringExtra(EXTRA_INVITE);
        t = new ToolsUi(this);
        String back = getIntent().getStringExtra(EXTRA_BACK);
        FrameLayout content = t.frame("OK", "Choose", "Back", setup ? (back != null ? back : "Pick another server") : back != null ? back : "Not now");
        sect = new LinearLayout(this);
        sect.setClipChildren(false);
        sect.setClipToPadding(false);
        sect.setPadding(t.px(96), t.px(96), t.px(96), 0);
        // as tall as the left column: the QR sits centred beside the steps, as on the board
        if (Device.touch(this)) {
            // a phone: the page scrolls (upright the code goes under the steps; typing, the keyboard takes room)
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            sv.setClipChildren(false);
            content.addView(sv, ToolsUi.fill());
            sv.addView(sect, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else content.addView(sect, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final Store.Server s = store.active();
        // what the server allows decides the first screen; the code is the fallback for everything
        Work.NET.execute(() -> {
            String base = s == null ? null : Library.base(s);
            Romm.Probe p = base == null ? null : Romm.probe(base, 4000);
            // the invite: run out by its own word, else RomM is asked (servers that check it first: no account is made)
            final String st = invite == null ? null : ServerInvite.ranOut(invite, System.currentTimeMillis() / 1000) ? "used"
                    : PasswordSignIn.inviteState(base, invite, p == null ? null : p.version);
            runOnUiThread(() -> {
                if (!alive()) return;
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
                    showCode(); // (no home network for the phone page: the remote, over the code)
                    if (dead) typeOnTv(); else makeOnTv();
                    return;
                }
                if (passwords && Device.touch(this)) { showTyping(); return; } // typing first on a phone
                if (passwords && showPhone()) return;
                showCode();
            });
        });
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        stopPhone();
        super.onDestroy();
    }

    private String serverName() {
        Store.Server s = store.active();
        return s == null ? "RomM" : s.displayName();
    }

    /** Left column (heading + steps) and right column (QR on white + a line under it); returns the left one. */
    private LinearLayout columns(String heading, String... steps) {
        sect.removeAllViews();
        btnRow = null;
        LibraryUi ui = t.ui;
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        sect.addView(left, new LinearLayout.LayoutParams(t.px(880), ViewGroup.LayoutParams.WRAP_CONTENT));
        left.addView(ui.eyebrow("Sign in to " + serverName()));
        TextView h = ui.text(heading, 56, Look.TEXT, 700);
        Look.lineHeight(h, 1.05f);
        left.addView(h, ToolsUi.top(t.px(10)));
        this.heading = h;
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        step2 = null;
        for (int i = 0; i < steps.length; i++) list.addView(step(i + 1, steps[i]), ToolsUi.top(i == 0 ? 0 : t.px(10)));
        left.addView(list, ToolsUi.top(t.px(28)));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER);
        qr = new ImageView(this);
        qr.setBackground(ui.round(Look.WHITE, 27));
        int qp = t.px(27);
        qr.setPadding(qp, qp, qp, qp);
        right.addView(qr, new LinearLayout.LayoutParams(t.px(390), t.px(390)));
        note = ui.text("", 19, Look.DIM, 400);
        note.setGravity(Gravity.CENTER);
        note.setMaxLines(2);
        note.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = t.px(40);
        right.addView(note, nl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        rl.leftMargin = t.px(56);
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
        if (left == null || !Device.touch(this)) return;
        boolean n = Look.narrow(this);
        int edge = t.px(Look.edge(this));
        sect.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        sect.setPadding(edge, t.px(n ? 48 : 96), edge, n ? t.px(60) : 0);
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
        heading.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(n ? 44 : 56));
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
        for (int i = 0; i + 1 < labelsAndActions.length; i += 2) {
            TextView b = ui.button(LibraryUi.SECONDARY, (String) labelsAndActions[i], null, (Runnable) labelsAndActions[i + 1]);
            if (first == null) { first = b; row.addView(b); continue; }
            LinearLayout.LayoutParams ol = (LinearLayout.LayoutParams) b.getLayoutParams();
            ol.leftMargin = t.px(16) - 2 * in;
            row.addView(b, ol);
        }
        LinearLayout.LayoutParams bl = ToolsUi.top(t.px(30) - in);
        bl.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        bl.leftMargin = -in;
        left.addView(row, bl);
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

    /** A numbered step (.step): number in a 30 px circle, text 22 SOFT, 48 high. */
    private LinearLayout step(int n, String s) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(t.px(48));
        TextView b = t.ui.text(String.valueOf(n), 16, Look.MUTED, 700);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Look.oval(Look.KEY));
        r.addView(b, new LinearLayout.LayoutParams(t.px(30), t.px(30)));
        TextView x = t.ui.text(s, 22, Look.SOFT, 400);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        xl.leftMargin = t.px(18);
        r.addView(x, xl);
        if (n == 2) step2 = x;
        return r;
    }

    private void setStatus(String s, int color) {
        if (status == null) return;
        status.setText(s);
        status.setTextColor(color);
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
                return PasswordSignIn.signIn(SignInActivity.this, store.active(), user, pass);
            }
            @Override public String register(String user, String pass, String email) {
                return PasswordSignIn.register(SignInActivity.this, store.active(), invite, user, pass, email);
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
        buttons(left, "Approve with a code", (Runnable) this::showCode,
                tv ? "Type it on the TV" : "Type it here", (Runnable) this::typeHere);
        qr.setImageBitmap(Ui.qr(link, t.px(336)));
        note.setText("Same Wi-Fi only · " + Romm.shortForm(link.substring(0, link.lastIndexOf('/'))));
        return true;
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
        statusLine(left, "They go to " + serverName() + " and aren't kept on " + Device.here(this) + ".", 16);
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
        statusLine(left, "Letters, numbers, _ and - in the username. They go to " + serverName() + " and aren't kept on "
                + Device.here(this) + ".", 16);
        buttons(left, "I have an account: sign in", (Runnable) this::showTyping, "Use another phone", (Runnable) this::usePhone);
        go.requestFocus();
    }

    /** The invite is used up or ran out: the sign-in, saying so (no form RomM would refuse). */
    private void deadInvite() {
        showTyping();
        setStatus(ServerInvite.words("used"), Look.AMBER);
    }

    private void submitMade() {
        if (userField == null || passField == null || emailField == null) return;
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(emailField.getWindowToken(), 0);
        made(userField.getText().toString().trim(), passField.getText().toString(), emailField.getText().toString().trim());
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
        box.addView(Ui.text(this, "Pick a username (letters, numbers, _ and -) and a password. They go to " + serverName()
                + " and aren't kept on " + Device.here(this) + ".", 15, Look.MUTED));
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
        final Store.Server s = store.active();
        making = true;
        setStatus("Making your account…", Look.MUTED);
        Work.NET.execute(() -> {
            final String r = PasswordSignIn.register(this, s, invite, user, pass, email);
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
        box.addView(Ui.text(this, "Your RomM username and password. They go to " + serverName()
                + (Device.tv(this) ? " and aren't kept on the TV." : " and aren't kept on " + Device.here(this) + "."), 15, Look.MUTED));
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
        if (user.isEmpty() || pass.isEmpty()) { Toasts.show(this, "Type both your username and password", Toasts.WARN); return; }
        final Store.Server s = store.active();
        setStatus("Signing in…", Look.MUTED);
        Work.NET.execute(() -> {
            final String r = PasswordSignIn.signIn(this, s, user, pass);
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
                    setStatus(base == null ? "Can't reach your server right now. Press New code to try again."
                            : "Your server didn't give a code (" + (got == null ? "no answer" : got.code)
                            + "). It needs RomM 5.4 or newer.", Look.RED);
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
                String phoneBase = s.remote != null ? Romm.origin(s.remote) : base;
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

    /** token: from the code; null after a password sign-in (PasswordSignIn already kept what RomM gave). */
    private void signedIn(Store.Server s, String token) {
        if (s == null || mode == Mode.SIGNED_IN) return;
        mode = Mode.SIGNED_IN; // (the phone page, if any, stays until the screen goes: it tells its phone it worked)
        main.removeCallbacksAndMessages(null);
        if (token != null) {
            Auth.replace(this, s, Auth.SignIn.token(token)); // (SI-D13)
            DebugLog.add(this, DebugLog.EVENT, "Signed in with a code (device pairing)");
        }
        setStatus("Signed in · opening your library", Look.GREEN);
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
            JSONObject me = b == null ? null : Library.json(b + "/api/users/me");
            String who = me == null ? null : me.optString("username", null);
            runOnUiThread(() -> {
                if (who != null) setStatus("Signed in as " + who + " · opening your library", Look.GREEN);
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
