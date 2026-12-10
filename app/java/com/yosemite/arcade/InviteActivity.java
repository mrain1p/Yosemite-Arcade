package com.yosemite.arcade;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * "I have an invite" (design/invite-plan.md, release A1): a friend's server added from RomM's own invite link, or from
 * its address alone, then the password sign-in. One screen for every way in, so there is one rule: the first-run screen
 * (HomeActivity, for a result), Settings' Add a server (ServersActivity), a message shared to the app (LinkActivity) and
 * Join's Paste (JoinActivity). Phones and tablets only for now; a TV gets the one-scan page in A2.
 * <ol>
 * <li>The link: given (EXTRA_TEXT), else pasted (Paste reads the clipboard only when pressed) or typed.</li>
 * <li>The host shown large with "Only add servers from people you know": nothing is saved before Add.</li>
 * <li>Add: RomM is asked whether it is there (ServerForm.check), and saving decides as Add a server decides
 *     (ServerForm.decide): a server already saved under that address is used, not renamed; one that looks like a saved
 *     server only by RomM's answer (a home-only copy) is asked about (askSame: only "Add to it" gives it the away
 *     address); else a new server.</li>
 * <li>Switching to it (rule 12): never under a game (Notify.game), the party asked first (Party.askFirst). Signed in
 *     there already: the person stays and the invite is offered for someone new (Profiles' Add someone). Back from the
 *     sign-in goes back to the server that was in use.</li>
 * </ol>
 * The token is never logged, shown or kept: RomM's invite is used by RomM's own page ("Make my account"), and the app
 * keeps only the address. A2 makes the account in the app.
 */
public class InviteActivity extends TvActivity {

    /** Text that may hold the invite (a shared message, a paste). */
    static final String EXTRA_TEXT = "text";
    /** Started by the first-run screen: answers RESULT_OK when signed in (RESULT_WEB for RomM's website), and that
     *  screen goes on from there. */
    static final String EXTRA_SETUP = "setup";

    private static final int REQ_SIGNIN = 1, REQ_ADD = 2;

    private Store store;
    private LibraryUi ui;
    private LinearLayout col;
    private TextView status;
    private EditText field;
    private ServerInvite invite;
    /** The server in use before the switch: Back from the sign-in goes back to it. */
    private String before;
    private boolean busy;

    @Override
    public boolean turns() { return true; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        if (Device.tv(this)) Ui.immersive(this); else Device.edges(getWindow());
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        sv.setFillViewport(true);
        FrameLayout centre = new FrameLayout(this);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        centre.addView(col, new FrameLayout.LayoutParams(Math.min(ui.px(900), getResources().getDisplayMetrics().widthPixels),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        sv.addView(centre, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ui.mountHints(root, sv, "OK", "Choose", "Back", "Cancel");
        setContentView(root);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        ServerInvite given = ServerInvite.address(getIntent().getStringExtra(EXTRA_TEXT));
        if (given != null) confirm(given); else askForIt(null);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        ServerInvite given = ServerInvite.address(i.getStringExtra(EXTRA_TEXT));
        if (given != null && !busy) confirm(given);
    }

    // ---- 1: the link ----------------------------------------------------------------------------------------------

    private void askForIt(String said) {
        invite = null;
        col.removeAllViews();
        padCol();
        col.addView(ui.eyebrow("Got an invite?"));
        head("Add a friend's server", 56);
        body("Copy the invite link from the message they sent, then press Paste. A server's address works too, "
                + "like romm.example.com.", 22, Look.MUTED);
        TextView paste = ui.button(LibraryUi.SECONDARY, "Paste", null, LibraryUi.S_76, this::paste);
        full(paste, 40);
        TextView or = ui.eyebrow("Or type it here");
        LinearLayout.LayoutParams ol = LibraryUi.wrap();
        ol.topMargin = ui.px(36);
        col.addView(or, ol);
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
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(84) + 2 * in);
        fl.setMargins(-in, ui.px(16) - in, -in, 0);
        col.addView(field, fl);
        TextView next = ui.button(LibraryUi.PRIMARY, "Next", null, LibraryUi.S_76, () -> read(field.getText().toString(), true));
        full(next, 24);
        status = ui.text(said == null ? "" : said, 20, Look.AMBER, 400);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(18);
        col.addView(status, sl);
        paste.requestFocus();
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
        if (i != null) { confirm(i); return; }
        if (InviteLinks.find(text) != null) say("That's an invite to a game, not to a server. Open it with Join with a link.", Look.AMBER);
        else if (text != null && text.trim().toLowerCase(java.util.Locale.ROOT).startsWith("http://"))
            say("Only https addresses can be added this way, or a home-network one.", Look.AMBER);
        else say(typed ? "That isn't an invite link or a server's address." : "The copied text has no invite link in it.", Look.AMBER);
    }

    // ---- 2: the host, large -------------------------------------------------------------------------------------------

    private void confirm(ServerInvite i) {
        invite = i;
        DebugLog.add(this, DebugLog.EVENT, "Invite: " + (i.token != null ? "an invite" : "an address") + " for " + Romm.host(i.base));
        col.removeAllViews();
        padCol();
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
            body("This invite says it ran out. Ask for a new one, or sign in if you already have an account there.", 20, Look.AMBER);
        } else if (i.token != null) {
            body("New there? Make your account first: Make my account opens the invite in your browser. Then come back and "
                    + "press Add and sign in.", 20, Look.DIM);
        }
        TextView add = ui.button(LibraryUi.PRIMARY, "Add and sign in", null, LibraryUi.S_76, this::add);
        full(add, 36);
        if (i.token != null && !i.expired(now)) full(ui.button(LibraryUi.SECONDARY, "Make my account", null, LibraryUi.S_76, this::makeAccount), 16);
        full(ui.button(LibraryUi.TERTIARY, "Cancel", null, LibraryUi.S_76, this::finish), 16);
        status = ui.text("", 20, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(18);
        col.addView(status, sl);
        add.requestFocus();
    }

    /** RomM's own sign-up page for this invite, in the browser: it makes the account and uses the invite up. */
    private void makeAccount() {
        if (invite == null || invite.token == null) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(invite.base + "/register?token=" + Uri.encode(invite.token)))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
            say("Made your account? Come back and press Add and sign in.", Look.MUTED);
        } catch (Exception e) {
            say("No browser on " + Device.here(this) + " opened it.", Look.AMBER);
        }
    }

    // ---- 3: saving it, as Add a server decides -------------------------------------------------------------------------

    private void add() {
        if (busy || invite == null) return;
        busy = true;
        final ServerInvite i = invite;
        say("Checking " + i.host() + "…", Look.MUTED);
        new Thread(() -> {
            final ServerForm.Result r = ServerForm.check(i.base, null);
            runOnUiThread(() -> {
                busy = false;
                if (!alive()) return;
                boolean home = Romm.isLocalUrl(i.base);
                ServerForm.Decision d = ServerForm.decide(home ? r : null, home ? null : r, store.servers(), true);
                switch (d.kind) {
                    case ServerForm.CLASH:
                    case ServerForm.NONE:
                        say(i.host() + " didn't answer as a RomM server. " + (r != null && r.error != null ? r.error.trim() + " " : "")
                                + "Check the link, or try again later. Nothing was saved.", Look.AMBER);
                        return;
                    case ServerForm.KNOWN: // already saved under this address: used as it is, never renamed
                        use(ServerForm.merge(store, d.server, d, null));
                        return;
                    case ServerForm.SAME: // a saved copy that looks like it (say, by its home address only): asked
                        ServerForm.askSame(this, d, () -> use(ServerForm.merge(store, d.server, d, null)),
                                () -> use(ServerForm.create(store, d, i.host())));
                        return;
                    default:
                        use(ServerForm.create(store, d, i.host()));
                }
            });
        }, "arcade-invite-check").start();
    }

    // ---- 4: switching to it, then the sign-in -------------------------------------------------------------------------

    private void use(final Store.Server s) {
        say("", Look.MUTED); // (the check is over)
        Store.Server now = store.active();
        if (now != null && now.id.equals(s.id) && signedIn(s)) { // the person here stays: the invite is for someone new
            Profiles.Profile p = Profiles.active(this);
            String who = p != null && p.name != null ? p.name : "someone";
            Dlg.confirm(this, "You're on " + s.displayName() + " already",
                    "You're signed in there as " + who + ". Use this invite for someone else on " + Device.here(this) + "?",
                    "Cancel", "Add someone", false, () -> Party.askFirst(this, "Adding someone", "add someone", () -> {
                        Profiles.startAdding(this);
                        startActivityForResult(new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_SETUP, true)
                                .putExtra(SignInActivity.EXTRA_BACK, "Cancel"), REQ_ADD);
                    }));
            return;
        }
        if (now != null && now.id.equals(s.id)) { signIn(); return; }
        final String was = now == null ? null : now.id;
        Who.serverAsked(this, store, s, () -> { // (never under a game; a party asked first)
            before = was;
            DebugLog.add(this, DebugLog.EVENT, "Invite: switched servers to sign in");
            signIn();
        }, () -> say("You're still in a game. Leave it first, then press Add and sign in again.", Look.AMBER));
    }

    private boolean signedIn(Store.Server s) {
        return store.token(s.id) != null || Auth.webSignedIn(s);
    }

    private void signIn() {
        startActivityForResult(new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_SETUP, true)
                .putExtra(SignInActivity.EXTRA_BACK, "Cancel"), REQ_SIGNIN);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_ADD) {
            Profiles.addResult(this, result == RESULT_OK);
            if (result == RESULT_OK || result == SignInActivity.RESULT_WEB) done(result);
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
            say("Not signed in. Press Add and sign in to try again.", Look.MUTED);
        }
    }

    /** Signed in: to the library (or, from the first-run screen, back to it to go on). */
    private void done(int result) {
        if (getIntent().getBooleanExtra(EXTRA_SETUP, false)) { setResult(result); finish(); return; }
        if (result == SignInActivity.RESULT_WEB) startActivity(new Intent(this, MainActivity.class));
        else startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    // ---- small parts --------------------------------------------------------------------------------------------------

    private void padCol() {
        int e = ui.px(Device.touch(this) ? ui.edge() : 96);
        col.setPadding(e, ui.px(64), e, ui.px(64));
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

    /** A button across the column. */
    private void full(TextView b, int top) {
        int in = ui.inset();
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(76) + 2 * in);
        l.setMargins(-in, ui.px(top) - in, -in, 0);
        col.addView(b, l);
    }

    private void say(String s, int colour) {
        if (status == null) return;
        status.setTextColor(colour);
        status.setText(s);
    }
}
