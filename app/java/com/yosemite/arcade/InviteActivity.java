package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * "I have an invite" (design/invite-plan.md, releases A1 and A2): a friend's server added from RomM's own invite link,
 * or from its address alone, then a new account made with the invite or the sign-in. One screen for every way in, so
 * there is one rule: the first-run screen (StartActivity, for a result), Settings' Add a server (ServersActivity), a
 * message shared to the app (LinkActivity) and Join's Paste (JoinActivity).
 * <ol>
 * <li>The link: given (EXTRA_TEXT), else pasted (Paste reads the clipboard only when pressed) or typed. On a TV a QR
 *     opens a page on the phone (PhoneLogin, stage PASTE) where the link is pasted; that page carries on to the end,
 *     so there is one code to scan. "Type it on the TV" is the way without a phone.</li>
 * <li>The host shown large with "Only add servers from people you know": nothing is saved before Add this server.</li>
 * <li>Add: RomM is asked whether it is there (ServerForm.check), and saving decides as Add a server decides
 *     (ServerForm.decide): a server already saved under that address is used, not renamed; one that looks like a saved
 *     server only by RomM's answer (a home-only copy) is a new server, as any other (an invite never gives a saved
 *     server an address).</li>
 * <li>Switching to it (rule 12, Who.serverAsked): never under a game, the party asked first. Signed in there already:
 *     the person stays and the invite is offered for someone new (Profiles' Add someone). Then the account: on a phone
 *     SignInActivity with EXTRA_INVITE ("Make your account"); on a TV from the phone page (stage MAKE, or SIGNIN for an
 *     invite used up). Back before signing in goes back to the server that was in use; the new one stays saved.</li>
 * </ol>
 * The token is never logged, shown or kept: it goes to RomM's register (PasswordSignIn.register) and is dropped with
 * the screen; the app keeps only the address.
 */
public class InviteActivity extends TvActivity {

    /** Text that may hold the invite (a shared message, a paste). */
    static final String EXTRA_TEXT = "text";
    /** Started by the first-run screen: answers RESULT_OK when signed in (RESULT_WEB for RomM's website), and that
     *  screen goes on from there. */
    static final String EXTRA_SETUP = "setup";
    /** EXTRA_TEXT was read from the clipboard (the first-run screen's "Got an invite?"): the phone's confirm says so. */
    static final String EXTRA_PASTED = "pasted";

    private static final int REQ_SIGNIN = 1, REQ_ADD = 2;

    private Store store;
    private LibraryUi ui;
    private LinearLayout col;
    private TextView status;
    private EditText field;
    /** The invite on screen (read by the phone page's thread when it makes the account). */
    private volatile ServerInvite invite;
    /** The server in use before the switch: Back from the sign-in goes back to it. */
    private String before;
    private boolean busy;
    /** When add() last ran (uptime ms): a double tap's second press is dropped. */
    private long lastAdd;
    /** In the hand: the column starts with the step header (stepHeader), at the header's place from the top. */
    private boolean handHeader;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** A TV: the phone page (PhoneLogin) from the QR to the end, or null. */
    private PhoneLogin phone;
    /** A TV: the invite came from the phone page, which carries on (else it was typed with the remote). */
    private boolean viaPhone;
    /** A TV: the server is added and switched to; the phone page makes the account or signs in. */
    private boolean accountStep;
    /** A TV: "Type it on the TV" was picked (the field instead of the QR). */
    private boolean typing;
    /** A TV: the server the phone page makes the account on (set for the account step only): what the page's thread
     *  signs in to, so a TV that stepped back meanwhile is never signed in somewhere else. */
    private volatile Store.Server stepServer;
    /** This screen is in front (not under the sign-in it started): only then does a dead page come back as a new QR. */
    private boolean front;
    private FrameLayout root, centre;
    /** The first run's step header (step 1) over the host shown large, while a step is owed (FirstRun). */
    private SetupSteps steps;
    /** A TV: that header, across the top of the page (null when not shown). */
    private View tvHeader;
    /** In the hand: the host's Next and "Not from someone I know", pinned at the foot (SetupSteps.pinned), or null. */
    private View pinnedBox;
    /** In the hand: the dot before the status line on the host's card (null elsewhere). */
    private View statusDot;
    /** The invite on screen came from the clipboard (EXTRA_PASTED), not shared or typed. */
    private boolean pasted;
    /**
     * In the hand: RomM asked about the invite's server as soon as the host shows (ServerForm.check), so its card says
     * whether it answered and Next uses that answer (a server that didn't answer is asked again on Next).
     */
    private ServerInvite checkedFor;
    private ServerForm.Result checked;
    private boolean checking, addWhenChecked;

    @Override
    public boolean turns() { return true; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        // a device with no server yet (a Share before the app was ever opened, the first-run screen's invite): a new
        // device, so Check, Make it yours and the Tour follow the sign-in
        if (store.servers().isEmpty()) FirstRun.owe(this);
        ui = new LibraryUi(this);
        if (Device.tv(this)) Ui.immersive(this); else Device.edges(getWindow());
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        sv.setFillViewport(true);
        centre = new FrameLayout(this);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        centre.addView(col, new FrameLayout.LayoutParams(Math.min(ui.px(Device.tv(this) ? 1300 : 900), Device.width(this)) /* (the width this screen lays out in: rule 13, review L23) */,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        sv.addView(centre, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ui.mountHints(root, sv, "OK", "Choose", "Back", "Cancel");
        setContentView(root);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        ServerInvite given = ServerInvite.address(getIntent().getStringExtra(EXTRA_TEXT));
        pasted = given != null && getIntent().getBooleanExtra(EXTRA_PASTED, false);
        if (given != null) confirm(given); else askForIt(null);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        ServerInvite given = ServerInvite.address(i.getStringExtra(EXTRA_TEXT));
        if (given != null && !busy && !accountStep) { viaPhone = false; pasted = i.getBooleanExtra(EXTRA_PASTED, false); confirm(given); }
    }

    /** In the hand, turned: the header and the pinned buttons take the form's places (rule 16: nothing built again). */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (col != null && col.getLayoutParams() != null) { // turned: the column is never wider than the screen it is on now
            int w = Math.min(ui.px(Device.tv(this) ? 1300 : 900), Device.width(this));
            ViewGroup.LayoutParams lp = col.getLayoutParams();
            if (lp.width != w) { lp.width = w; col.setLayoutParams(lp); }
        }
        if (steps != null) steps.arrange();
        if (handHeader) headerTop();
        if (pinnedBox != null) {
            SetupSteps.arrangePinned(this, ui, pinnedBox);
            placeFoot();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        front = true;
    }

    @Override
    protected void onPause() {
        front = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        stopPhone();
        super.onDestroy();
    }

    /** Back on a TV steps back one step of its own (the phone page goes back with it); otherwise it leaves. */
    @Override
    public void onBackPressed() {
        boolean tv = Device.tv(this);
        if (accountStep || viaPhone && phone != null || typing && tv && invite != null) { backOut(); return; }
        if (typing && tv) { typing = false; askForIt(null); return; } // the field: back to the QR
        super.onBackPressed();
    }

    // ---- 1: the link ----------------------------------------------------------------------------------------------

    private void askForIt(String said) {
        invite = null;
        viaPhone = false;
        accountStep = false;
        stepServer = null;
        busy = false; // (a check still running is dropped by its own invite != i)
        pasted = false;
        checkedFor = null; // (and the one asked when the host showed, by its checkedFor != i)
        checked = null;
        checking = addWhenChecked = false;
        if (Device.tv(this) && !typing && askOnTv(said)) return;
        stopPhone();
        col.removeAllViews();
        padCol();
        col.addView(ui.eyebrow("Got an invite?"));
        head("Add a friend's server", 56);
        boolean tv = Device.tv(this);
        body(tv ? "Type the invite link from the message they sent, or the server's address, like romm.example.com."
                : "Copy the invite link from the message they sent, then press Paste. A server's address works too, "
                + "like romm.example.com.", 22, Look.MUTED);
        TextView paste = null;
        if (!tv) { // (a TV has no messages to copy from)
            paste = ui.button(LibraryUi.SECONDARY, "Paste", null, LibraryUi.S_76, this::paste);
            full(paste, 40);
            TextView or = ui.eyebrow("Or type it here");
            LinearLayout.LayoutParams ol = LibraryUi.wrap();
            ol.topMargin = ui.px(36);
            col.addView(or, ol);
        }
        int in = ui.inset();
        field = Ui.input(this, "https://romm.example.com/register?token=…", "");
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(24));
        field.setTypeface(Look.font(400));
        android.graphics.drawable.LayerDrawable face = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                ui.round(Look.ACCENT, 24), ui.round(Look.CARD, 24)});
        face.setLayerInset(1, 0, 0, 0, ui.px(3));
        field.setBackgroundTintList(null);
        field.setBackground(Look.control(this, face, 24));
        field.setPadding(in + ui.px(26), 0, in + ui.px(26), 0);
        field.setGravity(Gravity.CENTER_VERTICAL);
        Look.noShadow(field);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(tv ? ui.px(900) + 2 * in : ViewGroup.LayoutParams.MATCH_PARENT, ui.px(84) + 2 * in);
        fl.setMargins(-in, ui.px(tv ? 36 : 16) - in, -in, 0);
        col.addView(field, fl);
        TextView next = ui.button(LibraryUi.PRIMARY, "Next", null, LibraryUi.S_76, () -> read(field.getText().toString(), true));
        full(next, 24);
        status = ui.text(said == null ? "" : said, 20, Look.AMBER, 400);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(18);
        col.addView(status, sl);
        if (paste != null) paste.requestFocus(); else field.requestFocus();
    }

    /**
     * A TV: the QR for the phone page, where the link is pasted (the page stays at hand for the account). The page is
     * started once and kept; false when this TV has no home-network address to serve it on (then the field).
     */
    private boolean askOnTv(String said) {
        if (phone == null || !phone.isRunning()) {
            stopPhone();
            final PhoneLogin[] self = new PhoneLogin[1];
            phone = self[0] = new PhoneLogin(this, null);
            phone.setHandler(pageHandler(self));
            phone.stage(PhoneLogin.PASTE, said);
            link = phone.start();
            if (link == null) { phone = null; return false; }
        } else {
            phone.setServerName(null);
            phone.renew();
            phone.stage(PhoneLogin.PASTE, said);
        }
        col.removeAllViews();
        padCol();
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        left.addView(ui.eyebrow("Got an invite?"));
        TextView h = ui.text("Add a friend's server", 56, Look.TEXT, 700);
        left.addView(h, ToolsUi.top(ui.px(10)));
        left.addView(step(1, "Scan this code with your phone's camera"), ToolsUi.top(ui.px(28)));
        left.addView(step(2, "Paste the invite link from your friend's message there"), ToolsUi.top(ui.px(10)));
        left.addView(step(3, "Check the server here, then make your account on the phone"), ToolsUi.top(ui.px(10)));
        TextView wifi = ui.text("Your phone needs to be on the same Wi-Fi as this TV. Nothing is typed on the TV.", 20, Look.MUTED, 400);
        Look.lineHeight(wifi, 1.4f);
        left.addView(wifi, ToolsUi.top(ui.px(32)));
        status = ui.text(said == null ? "" : said, 20, Look.AMBER, 400);
        Look.lineHeight(status, 1.4f);
        left.addView(status, ToolsUi.top(ui.px(10)));
        TextView type = ui.button(LibraryUi.SECONDARY, "Type it on the TV", null, LibraryUi.S_76, () -> { typing = true; askForIt(null); });
        LinearLayout.LayoutParams tl = (LinearLayout.LayoutParams) type.getLayoutParams(); // (its own height: a 76 button)
        tl.topMargin = ui.px(26) - ui.inset();
        tl.leftMargin = -ui.inset();
        left.addView(type, tl);
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView qr = new ImageView(this);
        qr.setBackground(ui.round(Look.WHITE, 27));
        int qp = ui.px(27);
        qr.setPadding(qp, qp, qp, qp);
        qr.setImageBitmap(Ui.qr(link, ui.px(336)));
        right.addView(qr, new LinearLayout.LayoutParams(ui.px(390), ui.px(390)));
        TextView note = ui.text("Same Wi-Fi only · " + Romm.shortForm(link.substring(0, link.lastIndexOf('/'))), 19, Look.DIM, 400);
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ui.px(390), ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = ui.px(24);
        right.addView(note, nl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.leftMargin = ui.px(56);
        row.addView(right, rl);
        col.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        type.requestFocus();
        return true;
    }

    /** The phone page's address (kept while the page runs: the QR stays the same). */
    private String link;

    /** What the phone page (self[0]) asks of this screen; every answer comes back on the main thread, and only while
     *  that page is still this screen's. */
    private PhoneLogin.Handler pageHandler(final PhoneLogin[] self) {
        return new PhoneLogin.Handler() {
            @Override public String invite(String text) {
                final ServerInvite i = ServerInvite.address(text);
                if (i == null) return why(text, false);
                main.post(() -> {
                    if (!alive() || phone != self[0]) return;
                    if (busy || accountStep) { phone.stage(PhoneLogin.PASTE, "The TV was busy. Paste it again."); return; }
                    viaPhone = true;
                    confirm(i);
                });
                return null;
            }
            @Override public String signIn(String user, String pass) {
                Store.Server s = stepServer; // (the account step's server, never whichever is in use by then)
                return s == null ? "error:the TV went back a step" : PasswordSignIn.signIn(InviteActivity.this, s, user, pass, InviteActivity.this::alive);
            }
            @Override public String register(String user, String pass, String email) {
                ServerInvite i = invite;
                Store.Server s = stepServer;
                if (s == null) return "error:the TV went back a step";
                return i == null || i.token == null ? "error:no invite" : PasswordSignIn.register(InviteActivity.this, s, i.token, user, pass, email, InviteActivity.this::alive);
            }
            @Override public void onSignedIn() { main.post(() -> { if (phone == self[0]) phoneSignedIn(); }); }
            @Override public void onExpired(boolean timedOut) {
                main.post(() -> {
                    if (!alive() || phone != self[0]) return;
                    phone = null;
                    String why = timedOut ? "The phone page timed out. Scan the new code." : "Too many tries. Scan the new code to start again.";
                    if (accountStep) { backOut(); say(why, Look.AMBER); return; }
                    if (!typing && front) askForIt(why); // (under the sign-in it started: nothing new behind it)
                });
            }
        };
    }

    private void stopPhone() {
        if (phone != null) phone.stop();
        phone = null;
    }

    /** Paste: the copied text, read only now (Android 12+ shows its own "pasted" note). */
    private void paste() {
        String text = null;
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            android.content.ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence t = clip.getItemAt(0).coerceToText(this);
                if (t != null) text = t.toString().trim();
            }
        } catch (Exception ignored) { }
        if (text == null || text.isEmpty()) { say("Nothing is copied yet. Copy the invite link from the message, then press Paste.", Look.AMBER); return; }
        read(text, false);
    }

    /** Text pasted or typed: an invite (or a server's address) goes on to the host; anything else is said why not. */
    private void read(String text, boolean typed) {
        ServerInvite i = ServerInvite.address(text);
        if (i != null) { pasted = false; confirm(i); return; }
        say(why(text, typed), Look.AMBER);
    }

    /** Why the text is no server invite, in words (here and on the phone page). */
    private static String why(String text, boolean typed) {
        if (text == null || text.trim().isEmpty()) return "Paste the invite link from the message first.";
        if (InviteLinks.find(text) != null) return "That's an invite to a game, not to a server. Open it with Join with a link.";
        if (text.trim().toLowerCase(java.util.Locale.ROOT).startsWith("http://"))
            return "Only https addresses can be added this way, or a home-network one.";
        return typed ? "That isn't an invite link or a server's address." : "That text has no invite link in it.";
    }

    // ---- 2: the host, large -------------------------------------------------------------------------------------------

    private void confirm(ServerInvite i) {
        invite = i;
        DebugLog.add(this, DebugLog.EVENT, "Invite: " + (i.token != null ? "an invite" : "an address") + " for " + Romm.host(i.base)
                + (viaPhone ? " (from the phone page)" : ""));
        col.removeAllViews();
        padCol();
        if (Device.touch(this)) { confirmInHand(i); return; }
        stepHeader();
        col.addView(ui.eyebrow(i.token != null ? "Invite to a server" : "A server's address"));
        body("Add this server?", 26, Look.TEXT);
        TextView host = ui.text(i.host(), 56, Look.TEXT, 700);
        host.setTextIsSelectable(false);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.topMargin = ui.px(8);
        col.addView(host, hl);
        StringBuilder w = new StringBuilder();
        if (!i.from.isEmpty()) w.append("The invite says it's from ").append(i.from).append(". ");
        w.append("Only add servers from people you know.");
        body(w.toString(), 22, Look.MUTED);
        long now = System.currentTimeMillis() / 1000;
        if (i.expired(now)) {
            body(RAN_OUT, 20, Look.AMBER);
        } else if (i.token != null) {
            body(viaPhone ? "Next, make your account on your phone, or sign in there if you have one."
                    : "Next, make your account there, or sign in if you have one.", 20, Look.DIM);
        }
        TextView add = ui.button(LibraryUi.PRIMARY, "Add this server", null, LibraryUi.S_76, this::add);
        full(add, 36);
        full(ui.button(LibraryUi.TERTIARY, "Cancel", null, LibraryUi.S_76, this::backOut), 16);
        status = ui.text("", 20, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(18);
        col.addView(status, sl);
        add.requestFocus();
    }

    private static final String RAN_OUT = "This invite says it ran out. Ask for a new one, or sign in if you already have an account there.";

    /**
     * In the hand (board PhoneWelcome): the step header in the first run, the app's badge, who invited you ("Sam invited
     * you to play"), where the invite came from, the host on a card with what RomM answered (asked now, on Work.SOON),
     * and Next with "Not from someone I know" (backOut: nothing saved) pinned at the foot.
     */
    private void confirmInHand(final ServerInvite i) {
        boolean header = stepHeader();
        FrameLayout badge = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{Look.PRIMARY_A, Look.PRIMARY_B, Look.PRIMARY_C});
        g.setCornerRadius(ui.px(32));
        badge.setBackground(g);
        badge.addView(ui.iconView(Icons.I.PAD, Look.WHITE, 64), new FrameLayout.LayoutParams(ui.px(64), ui.px(64), Gravity.CENTER));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ui.px(112), ui.px(112));
        bl.topMargin = ui.px(header ? 160 : 0);
        col.addView(badge, bl);
        // the sender is what the invite says (RomM's user name as stored), never checked: shown, not trusted
        String title = i.token == null ? "Add this server?"
                : i.from.isEmpty() ? "You're invited to play" : cap(i.from) + " invited you to play";
        TextView h = ui.text(title, 68, Look.TEXT, 700);
        Look.lineHeight(h, 1.1f);
        col.addView(h, ToolsUi.top(ui.px(36)));
        body(pasted ? "We pasted the invite from your message. Only add servers from people you know."
                : "Only add servers from people you know.", 30, Look.MUTED);
        // the server: its host, large, and what RomM answered
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ui.round(Look.CARD, 36));
        int cp = ui.px(36);
        card.setPadding(cp, cp, cp, cp);
        card.addView(ui.text("Server", 30, Look.MUTED, 400));
        TextView host = ui.text(i.host(), 48, Look.TEXT, 700); // (a long host breaks anywhere: it has no spaces)
        card.addView(host, ToolsUi.top(ui.px(8)));
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        line.addView(statusDot, new LinearLayout.LayoutParams(ui.px(20), ui.px(20)));
        status = ui.text("", 30, Look.MUTED, 400);
        Look.lineHeight(status, 1.3f);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        sl.leftMargin = ui.px(16);
        line.addView(status, sl);
        card.addView(line, ToolsUi.top(ui.px(20)));
        col.addView(card, ToolsUi.top(ui.px(44)));
        TextView next = ui.button(LibraryUi.PRIMARY, "Next", null, this::add);
        TextView out = ui.button(LibraryUi.TERTIARY, "Not from someone I know", null, this::backOut);
        pinnedBox = SetupSteps.pinned(this, ui, next, out);
        root.addView(pinnedBox);
        placeFoot();
        boolean ranOut = i.expired(System.currentTimeMillis() / 1000);
        line(ranOut ? RAN_OUT : "Checking…", ranOut ? Look.AMBER : Look.MUTED, ranOut ? Look.AMBER : Look.MUTED);
        precheck(i);
        next.requestFocus();
    }

    /** The column's foot keeps the pinned buttons' room, for the form the page is in. */
    private void placeFoot() {
        int in = ui.inset(), e = ui.px(ui.edge());
        int foot = ui.px(Look.narrow(this) ? 56 + 96 + Look.HAND_N + 40 : 40 + 76 + 40) + 2 * in;
        col.setPadding(e, col.getPaddingTop(), e, foot);
    }

    /** RomM asked about i's server now, on Work.SOON: the card's line says what it answered; Next uses it. */
    private void precheck(final ServerInvite i) {
        checkedFor = i;
        checked = null;
        checking = true;
        addWhenChecked = false;
        Work.SOON.execute(() -> {
            final ServerForm.Result r = ServerForm.check(i.base, null);
            runOnUiThread(() -> {
                if (!alive() || checkedFor != i) return;
                checking = false;
                checked = r;
                if (addWhenChecked) { // Next was pressed meanwhile: this answer is its
                    addWhenChecked = false;
                    busy = false;
                    if (invite == i) decide(i, r);
                    return;
                }
                if (invite == i && !busy) reached(i, r);
            });
        });
    }

    /** The card's line from RomM's answer: reached (consoles, until when the invite works), ran out, or no answer. */
    private void reached(ServerInvite i, ServerForm.Result r) {
        long now = System.currentTimeMillis() / 1000;
        if (r == null || !r.ok()) { line(noAnswer(i, r), Look.AMBER, Look.AMBER); return; }
        if (i.expired(now)) { line(RAN_OUT, Look.AMBER, Look.AMBER); return; }
        StringBuilder b = new StringBuilder("Reached");
        if (r.consoles >= 0) b.append(" · ").append(r.consoles).append(r.consoles == 1 ? " console" : " consoles");
        String until = i.token == null ? null : until(i.expires, now);
        if (until != null) b.append(" · invite works until ").append(until);
        line(b.toString(), Look.GREEN, Look.MUTED);
    }

    /** "Fri" within the coming week, else "12 Dec"; null when the invite says no end. */
    private static String until(long expires, long now) {
        if (expires <= 0) return null;
        java.util.Date d = new java.util.Date(expires * 1000);
        String f = expires - now < 6 * 86400L ? "EEE" : "d MMM";
        return new java.text.SimpleDateFormat(f, java.util.Locale.getDefault()).format(d);
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(java.util.Locale.getDefault()) + s.substring(1);
    }

    private static String noAnswer(ServerInvite i, ServerForm.Result r) {
        if (r != null && r.probe != null && r.probe.movedTo != null) { // (never followed: the host shown is the host used)
            return i.host() + " forwards to " + r.probe.movedTo + ", so it wasn't added. Ask for a link to " + r.probe.movedTo + ". Nothing was saved.";
        }
        // a friend at their own home with the owner's home-network link: no retry can work (review 2026-12-24, 21)
        if (Romm.isLocalUrl(i.base) && (r == null || r.probe == null || !r.probe.isRomm))
            return i.host() + " is a home-network address: it only answers on the Wi-Fi the server is on. "
                    + "If that isn't your Wi-Fi, ask for a link that starts with https://. Nothing was saved.";
        return i.host() + " didn't answer as a RomM server. " + (r != null && r.error != null ? r.error.trim() + " " : "")
                + "Check the link, or try again later. Nothing was saved.";
    }

    /** What the button that adds the server is called here: a TV's "Add this server", the hand's pinned "Next". */
    private String addWord() { return Device.tv(this) ? "Add this server" : "Next"; }

    // ---- 3: saving it, as Add a server decides -------------------------------------------------------------------------

    private void add() {
        if (busy || invite == null) return;
        // a second press in the same moment (a double tap) never saves the server twice or opens two sign-ins
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastAdd < 800) return;
        lastAdd = now;
        final ServerInvite i = invite;
        // in the hand RomM was asked when the host showed: its answer is this press's (unless it didn't answer)
        if (checkedFor == i && checked != null && checked.ok()) { decide(i, checked); return; }
        busy = true;
        say("Checking " + i.host() + "…", Look.MUTED);
        if (checkedFor == i && checking) { addWhenChecked = true; return; } // (that check answers this press)
        new Thread(() -> {
            final ServerForm.Result r = ServerForm.check(i.base, null);
            runOnUiThread(() -> {
                busy = false;
                if (!alive() || invite != i) return;
                if (checkedFor == i) checked = r;
                decide(i, r);
            });
        }, "arcade-invite-check").start();
    }

    /** RomM's answer about i's server: saved (or used) as Add a server decides, else said why not. */
    private void decide(final ServerInvite i, ServerForm.Result r) {
        boolean home = Romm.isLocalUrl(i.base);
        ServerForm.Decision d = ServerForm.decide(home ? r : null, home ? null : r, store.servers(), true);
        switch (d.kind) {
            case ServerForm.CLASH:
            case ServerForm.NONE:
                say(noAnswer(i, r), Look.AMBER);
                if (viaPhone && phone != null) phone.stage(PhoneLogin.PASTE, i.host() + " didn't answer as a RomM server. Check the link, or paste another.");
                return;
            case ServerForm.KNOWN: // already saved under this address: used as it is, never renamed
                use(ServerForm.merge(store, d.server, d, null), i);
                return;
            // (ServerForm.SAME, a saved copy that only looks like it by RomM's answer: a new server too. An invite never
            // becomes a saved server's away address in one press: that address gets its sign-in. A real second address is
            // added in Settings › Server & sign-in.)
            default:
                use(ServerForm.create(store, d, i.host()), i);
        }
    }

    // ---- 4: switching to it, then the account ------------------------------------------------------------------------

    /**
     * i: the invite s was decided for. It goes along to the account's step: another invite shared while a question
     * here stood open never has its token sent to this one's server.
     */
    private void use(final Store.Server s, final ServerInvite i) {
        say("", Look.MUTED); // (the check is over)
        Store.Server now = store.active();
        if (now != null && now.id.equals(s.id) && signedIn(s)) { // the person here stays: the invite is for someone new
            if (Who.stillInGame(this, "use the invite for someone else")) return; // adding someone signs this person out, under a game still running
            Profiles.Profile p = Profiles.active(this);
            String who = p != null && p.name != null ? p.name : "someone";
            Dlg.confirm(this, "You're on " + s.displayName() + " already",
                    "You're signed in there as " + who + ". Use this invite for someone else on " + Device.here(this) + "?",
                    "Cancel", "Add someone", false, () -> Party.askFirst(this, "Adding someone", "add someone", () -> {
                        if (invite != i) return; // another invite came in under the question: that one shows now, nothing was changed for this one
                        if (phone != null) { // the phone reads where to go on, then this page stops (the sign-in has its own)
                            final PhoneLogin was = phone;
                            phone.stage(PhoneLogin.DONE, "Carry on on the TV: it shows a new code for the account.");
                            main.postDelayed(() -> { if (phone == was && was.stage() == PhoneLogin.DONE) stopPhone(); }, 5000); // (Back in those seconds put the page to use again)
                        }
                        Profiles.startAdding(this);
                        startActivityForResult(signInIntent(i), REQ_ADD);
                    }));
            return;
        }
        if (now != null && now.id.equals(s.id)) { account(s, i); return; }
        final String was = now == null ? null : now.id;
        Who.serverAsked(this, store, s, () -> { // (never under a game; a party asked first)
            before = was;
            DebugLog.add(this, DebugLog.EVENT, "Invite: switched servers for the account");
            account(s, i);
        }, () -> {
            say("You're still in a game. Leave it first, then press " + addWord() + " again.", Look.AMBER);
            if (viaPhone && phone != null) phone.stage(PhoneLogin.WAIT, "The TV is still in a game. Look at the TV.");
        });
    }

    private boolean signedIn(Store.Server s) {
        return store.token(s.id) != null || Auth.webSignedIn(s);
    }

    /** The account on s, now the server in use: from the phone page that brought the invite, else the sign-in screen. */
    private void account(Store.Server s, ServerInvite i) {
        invite = i; // (the one s was decided for, also when another was shared under a question meanwhile)
        if (viaPhone && phone != null && phone.isRunning()) onPhone(s);
        else startActivityForResult(FirstRun.tag(this, signInIntent(i)), REQ_SIGNIN);
    }

    /**
     * The sign-in screen, with RomM's invite when there is one ("Make your account"). Add someone's too, so the first
     * run's mark (FirstRun.tag) goes on at the account's call only: a second person gets none of the first run.
     */
    private Intent signInIntent(ServerInvite v) {
        Intent i = new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_SETUP, true)
                .putExtra(SignInActivity.EXTRA_BACK, "Cancel");
        if (v != null && v.token != null) i.putExtra(SignInActivity.EXTRA_INVITE, v.token);
        return i;
    }

    /** A TV: the phone page makes the account (or signs in), as RomM says of the invite; this screen waits. */
    private void onPhone(final Store.Server s) {
        accountStep = true;
        stepServer = s;
        final ServerInvite i = invite;
        phone.setServerName(s.displayName());
        phone.stage(PhoneLogin.WAIT, "Checking the invite with " + s.displayName() + "…");
        col.removeAllViews();
        padCol();
        col.addView(ui.eyebrow(s.displayName()));
        head("Finish on your phone", 56);
        body(i != null && i.token != null ? "Make your account on the phone's page, or sign in there if you have one. "
                + "This TV signs in by itself." : "Sign in on the phone's page. This TV signs in by itself.", 22, Look.MUTED);
        final TextView what = (TextView) col.getChildAt(col.getChildCount() - 1);
        TextView cancel = ui.button(LibraryUi.SECONDARY, "Cancel", null, LibraryUi.S_76, this::backOut);
        full(cancel, 36);
        status = ui.text("Checking the invite…", 20, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(18);
        col.addView(status, sl);
        cancel.requestFocus();
        Work.NET.execute(() -> {
            String base = Library.base(s);
            String st = "unknown";
            if (i == null || i.token == null) st = "none";
            else if (i.expired(System.currentTimeMillis() / 1000)) st = "used";
            else if (base != null) {
                Romm.Probe p = Romm.probe(base, 4000);
                st = PasswordSignIn.inviteState(base, i.token, p == null ? null : p.version);
            }
            final String state = st;
            runOnUiThread(() -> {
                if (!alive() || !accountStep || phone == null || invite != i) return;
                DebugLog.add(this, DebugLog.EVENT, "Invite: RomM says it is " + state);
                boolean make = !"none".equals(state) && !"used".equals(state);
                phone.stage(make ? PhoneLogin.MAKE : PhoneLogin.SIGNIN, "used".equals(state) ? ServerInvite.words("used") : null);
                if (!make) what.setText("Sign in on the phone's page. This TV signs in by itself."); // (no account to make)
                say("used".equals(state) ? ServerInvite.words("used") : "Waiting for your phone…", "used".equals(state) ? Look.AMBER : Look.MUTED);
            });
        });
    }

    /** A TV: the phone page signed in (made the account or signed in). */
    private void phoneSignedIn() {
        if (!alive()) return;
        if (!accountStep) { // the phone finished after the TV stepped back: the TV stays where it went
            phone = null; // (it stopped itself)
            askForIt("The phone finished after the TV went back. The new server is saved and signed in: pick it in "
                    + "Settings › Server & sign-in.");
            return;
        }
        accountStep = false;
        stepServer = null;
        before = null;
        phone = null; // (it stopped itself)
        final Store.Server s = store.active();
        say("Signed in · opening your library", Look.GREEN);
        Who.person(false); // the hangout carries a name, and a password sign-in can open one now
        PlayingWatch.now();
        Work.NET.execute(() -> {
            String b = s == null ? null : Library.base(s);
            org.json.JSONObject me = b == null ? null : Library.json(b + "/api/users/me");
            String who = me == null ? null : me.optString("username", null);
            runOnUiThread(() -> {
                if (!alive()) return;
                Toasts.show(this, who != null ? "Signed in as " + who : "Signed in", Toasts.OK);
                main.postDelayed(() -> done(RESULT_OK), 1200);
            });
        });
    }

    /** Cancel or Back: one step back (a TV's phone page goes back with it); from the first step, out. */
    private void backOut() {
        if (accountStep) {
            accountStep = false;
            stepServer = null; // (the phone page signs in nowhere from here on)
            if (phone != null) phone.stage(PhoneLogin.PASTE, null);
            String said = "Not signed in.";
            if (before != null) {
                Who.server(this, store, before);
                Store.Server back = store.active();
                said = "Not signed in. Back on " + (back == null ? "your server" : back.displayName()) + "; the new server stays in Settings › Server & sign-in.";
                before = null;
            }
            askForIt(said);
            return;
        }
        if (viaPhone && phone != null && Device.tv(this)) { askForIt("Not added. Paste another link on the phone, or press Back."); return; }
        if (typing && Device.tv(this) && invite != null) { askForIt(null); return; }
        finish();
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_ADD) {
            if (result == SignInActivity.RESULT_WEB) {
                // this server signs in on its own website: whoever signs in there becomes the profile (as
                // ProfilesActivity does). addResult here put the last person back first, and the website then
                // opened signed in as them (review 2026-12-24, 19)
                Profiles.addOnWebsite();
                done(result);
                return;
            }
            Profiles.addResult(this, result == RESULT_OK);
            if (result == RESULT_OK || result == SignInActivity.RESULT_WEB) done(result);
            else if (viaPhone && Device.tv(this)) askForIt("Nobody was added. Whoever was signed in still is.");
            else say("Nobody was added. Whoever was signed in still is.", Look.MUTED);
            return;
        }
        if (req != REQ_SIGNIN) return;
        if (result == RESULT_OK || result == SignInActivity.RESULT_WEB) { done(result); return; }
        // Back from the sign-in: the server that was in use comes back (the new one stays saved)
        if (before != null) {
            Who.server(this, store, before);
            Store.Server back = store.active();
            say("Not signed in. Back on " + (back == null ? "your server" : back.displayName()) + "; the new server stays in Settings › Server & sign-in.", Look.MUTED);
            before = null;
        } else {
            say("Not signed in. Press " + addWord() + " to try again.", Look.MUTED);
        }
    }

    /** Signed in: to the library (or, from the first-run screen, back to it to go on). */
    private void done(int result) {
        stopPhone();
        if (getIntent().getBooleanExtra(EXTRA_SETUP, false)) { setResult(result); finish(); return; }
        // signed in during the first run: its steps after the sign-in, not the library (the website sign-in: the
        // library's safety net opens them)
        if (result == RESULT_OK && FirstRun.open(this, false)) { finish(); return; }
        if (result == SignInActivity.RESULT_WEB) startActivity(new Intent(this, MainActivity.class));
        else startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    // ---- small parts --------------------------------------------------------------------------------------------------

    private void padCol() {
        // what only the host's step put up goes with it: the header on a TV, the pinned buttons, the card's dot
        if (pinnedBox != null) { root.removeView(pinnedBox); pinnedBox = null; }
        if (tvHeader != null) { centre.removeView(tvHeader); tvHeader = null; }
        statusDot = null;
        handHeader = false;
        // a TV: the column sits well inside the safe area; its inset keeps the buttons' focus rings whole
        int e = Device.touch(this) ? ui.px(ui.edge()) : ui.inset();
        col.setPadding(e, ui.px(Device.tv(this) ? 96 : 64), e, ui.px(64));
    }

    /**
     * In the first run (a step owed, FirstRun): the step header, step 1. A TV: across the top at the safe area, the
     * column moved under it; in the hand: the column's first line. False when not in the first run.
     */
    private boolean stepHeader() {
        if (FirstRun.owed(this) == FirstRun.NONE) return false;
        if (steps == null) steps = new SetupSteps(this, ui);
        View bar = steps.bar(SetupSteps.SERVER, null, null);
        if (Device.tv(this)) {
            FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
            l.leftMargin = l.rightMargin = ui.px(Look.safeX(this, 96));
            l.topMargin = ui.px(Look.safeY(this, 54));
            centre.addView(bar, l);
            tvHeader = bar;
            col.setPadding(col.getPaddingLeft(), ui.px(150), col.getPaddingRight(), col.getPaddingBottom()); // (under it)
        } else {
            col.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            handHeader = true;
            headerTop();
        }
        return true;
    }

    /** In the hand: the header where the next steps have it (88 from the top upright, 54 sideways), so it doesn't jump. */
    private void headerTop() {
        col.setPadding(col.getPaddingLeft(), ui.px(Look.safeY(this, Look.narrow(this) ? 88 : 54)), col.getPaddingRight(), col.getPaddingBottom());
    }

    private void head(String s, int size) {
        TextView h = ui.text(s, size, Look.TEXT, 700);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(10);
        col.addView(h, l);
    }

    private void body(String s, int size, int colour) {
        TextView t = ui.text(s, size, colour, 400);
        Look.lineHeight(t, 1.45f);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(16);
        col.addView(t, l);
    }

    /** A numbered step (as the sign-in's): number in a 30 px circle, text 22 SOFT. */
    private LinearLayout step(int n, String s) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(ui.px(48));
        TextView b = ui.text(String.valueOf(n), 16, Look.MUTED, 700);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Look.oval(Look.KEY));
        r.addView(b, new LinearLayout.LayoutParams(ui.px(30), ui.px(30)));
        TextView x = ui.text(s, 22, Look.SOFT, 400);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        xl.leftMargin = ui.px(18);
        r.addView(x, xl);
        return r;
    }

    /** A button across the column (on a TV as wide as the field: a remote's buttons need no full width). */
    private void full(TextView b, int top) {
        int in = ui.inset();
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Device.tv(this) ? ui.px(900) + 2 * in : ViewGroup.LayoutParams.MATCH_PARENT,
                ui.px(76) + 2 * in);
        l.setMargins(-in, ui.px(top) - in, -in, 0);
        col.addView(b, l);
    }

    private void say(String s, int colour) {
        line(s, colour, colour);
    }

    /** The status line; in the hand on the host's card, with its dot in dot's colour (none while it says nothing). */
    private void line(String s, int dot, int colour) {
        if (status == null) return;
        status.setTextColor(colour);
        status.setText(s);
        if (statusDot != null) {
            statusDot.setBackground(Look.oval(dot));
            statusDot.setVisibility(s == null || s.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        }
    }
}
