package com.yosemite.arcade;

import android.content.Intent;
import android.net.Uri;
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
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Join a friend's game (milestone 8): the friend streams on their own RomM server and sends an invite link
 * (their game menu › Players & invites › Links for friends elsewhere). The link gets to this TV from a phone:
 * scan the QR, paste the link on the small page this TV serves on its Wi-Fi, done. Typing it with the remote
 * works too. The game then plays in Yosemite Arcade's own player as a guest (StreamActivity.EXTRA_INVITE): no
 * sign-in to the friend's server, nothing claimed or saved here, Leave ends only our seat.
 * Laid out like the board "JoinLink": the words on the left, the QR and the field on the right.
 */
public class JoinActivity extends TvActivity {

    /** A link to put in the field (a phone: shared to Yosemite Arcade from another app, LinkActivity). */
    static final String EXTRA_LINK = "link";
    /** With EXTRA_LINK from a screen of ours (a friend's invite): the link is filled in on a TV too. */
    static final String EXTRA_OURS = "ours";

    /** Join with a link, the link filled in: a friend on another server invited to their game with it. */
    static void open(android.app.Activity a, String link) {
        if (a == null || InviteLinks.find(link) == null) return;
        a.startActivity(new Intent(a, JoinActivity.class).putExtra(EXTRA_LINK, link).putExtra(EXTRA_OURS, true));
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Inbox inbox;
    private TextView status;
    private final java.util.concurrent.atomic.AtomicBoolean started = new java.util.concurrent.atomic.AtomicBoolean(); // read by the inbox's threads too

    // the page's parts: placed side by side (wide), or one under another upright on a phone (arrange)
    private LibraryUi ui;
    private FrameLayout page;
    private android.widget.ScrollView narrowPage;
    private LinearLayout narrowCol;
    private LinearLayout left, cap;
    private ImageView qr;
    private TextView paste, or, join; // (paste: a phone or tablet only)
    private EditText link;
    private String url;

    /** On a phone the page turns: upright it is one column, the field and Join first. */
    @Override
    public boolean turns() { return true; }

    /** The phone turned: the same parts are placed for the new form (what is typed stays in the field). */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm && link != null) arrange();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new LibraryUi(this);
        if (Device.tv(this)) Ui.immersive(this); else Device.edges(getWindow()); // (in the hand the navigation bar stays)
        int in = ui.inset();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        page = new FrameLayout(this);
        page.setClipChildren(false);

        // ---- left: what this is
        left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(ui.eyebrow("Play together"));
        TextView h1 = ui.text("Join with a link", 56, Look.TEXT, 700);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(10);
        left.addView(h1, hl);
        final boolean hand = Device.touch(this); // a phone or tablet: the link is shared to it or pasted, no code to scan
        TextView body = ui.text(Device.say(this, "Your friend sends an invite link from their game menu. Scan the code with your phone and paste "
                + "the link there, or type it here.", "Your friend sends an invite link from their game menu. Share it to Yosemite Arcade from the "
                + "chat app, or copy it and press Paste link."), 22, Look.MUTED, 400);
        Look.lineHeight(body, 1.45f);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(18);
        left.addView(body, bl);
        TextView small = ui.text("Works anywhere: the game streams from your friend’s server. Nothing is saved here. "
                + (Device.tv(this) ? "(To use a phone as a controller instead: scan the code in Settings › Players & controllers.)"
                : "(A game's controller code pasted here makes " + Device.here(this) + " a controller in that game, with no picture.)"), 19, Look.DIM, 400);
        Look.lineHeight(small, 1.4f);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(18);
        left.addView(small, sl);

        // ---- right: the phone's way in (QR), then the field
        if (hand) // Paste reads the clipboard only when pressed (Android 12+ shows its own "pasted" note)
            paste = ui.button(LibraryUi.SECONDARY, "Paste link", null, LibraryUi.S_76, () -> paste(link, join));
        inbox = hand ? null : new Inbox();
        url = hand ? null : inbox.start();
        if (url != null) {
            qr = new ImageView(this);
            qr.setImageBitmap(Ui.qr(url, 600));
            qr.setBackground(ui.round(Look.WHITE, 16));
            int pad = ui.px(16);
            qr.setPadding(pad, pad, pad, pad);
            qr.setClipToOutline(true);
            qr.setOutlineProvider(ui.outline(16));
            cap = new LinearLayout(this);
            cap.setOrientation(LinearLayout.VERTICAL);
            cap.addView(ui.text(Device.say(this, "Scan to paste from your phone", "Scan to paste from another phone"), 22, Look.TEXT, 700));
            TextView how = ui.text("The phone page has one field. Paste the link, press Join.", 22, Look.MUTED, 400);
            Look.lineHeight(how, 1.45f);
            LinearLayout.LayoutParams wl = LibraryUi.wrap();
            wl.topMargin = ui.px(6);
            cap.addView(how, wl);
        }
        or = ui.eyebrow("");

        // the board's field: a card (r24) with a 3 px purple line along its bottom, 24 px words
        String given = hand || getIntent().getBooleanExtra(EXTRA_OURS, false) ? getIntent().getStringExtra(EXTRA_LINK) : null;
        link = Ui.input(this, "https://arcade.example/streaming/?invite=…", given == null ? "" : given);
        link.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(24));
        link.setTypeface(Look.font(400));
        android.graphics.drawable.LayerDrawable face = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                ui.round(Look.ACCENT, 24), ui.round(Look.CARD, 24)});
        face.setLayerInset(1, 0, 0, 0, ui.px(3));
        link.setBackgroundTintList(null); // (Ui.input tints its underline purple: that would paint the whole card)
        link.setBackground(Look.control(this, face, 24));
        link.setPadding(in + ui.px(26), 0, in + ui.px(26), 0);
        link.setGravity(Gravity.CENTER_VERTICAL);
        Look.noShadow(link);

        join = ui.button(LibraryUi.PRIMARY, "Join", null, LibraryUi.S_76, () -> join(link.getText().toString(), false));
        status = ui.text("", 20, Look.MUTED, 400);

        ui.mountHints(root, page, "OK", "Join", "Back", "Play together");
        if (Device.touch(this)) { // upright on a phone: the same parts in one column that scrolls
            narrowPage = new android.widget.ScrollView(this);
            narrowPage.setVerticalScrollBarEnabled(false);
            narrowPage.setClipToPadding(false);
            narrowCol = new LinearLayout(this);
            narrowCol.setOrientation(LinearLayout.VERTICAL);
            narrowCol.setClipChildren(false);
            narrowCol.setClipToPadding(false);
            narrowPage.addView(narrowCol);
            root.addView(narrowPage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        arrange();
        setContentView(root);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN); // OK on the field opens it
        join.requestFocus();
    }

    /**
     * Places the page's parts for its form: wide, the board's places (the words on the left; the QR, the field and
     * Join on the right); upright on a phone, one column at the narrow edge: the words, the field and Join across the
     * width, then the QR for pasting from another phone. The parts are moved, never made again: a turn keeps what
     * is typed.
     */
    private void arrange() {
        boolean narrow = Look.narrow(this);
        boolean typing = link.hasFocus();
        View[] parts = {left, qr, cap, paste, or, link, join, status};
        for (View v : parts) if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        if (narrowPage != null) {
            narrowCol.removeAllViews();
            narrowPage.setVisibility(narrow ? View.VISIBLE : View.GONE);
        }
        page.setVisibility(narrow ? View.GONE : View.VISIBLE);
        int in = ui.inset();
        if (!narrow) {
            TogetherUi.put(ui, page, left, 96, 96, 560, 0, false);
            float y = 96;
            if (paste != null) {
                TogetherUi.put(ui, page, paste, 712, y, 0, 76, true);
                y += 76 + 28 + 12;
            }
            if (url != null) {
                TogetherUi.put(ui, page, qr, 712, y, 260, 260, false);
                TogetherUi.put(ui, page, cap, 1012, y + 84, 520, 0, false);
                y += 260 + 28 + 12; // (the board's 28 gap, and 12 above the eyebrow)
            }
            or.setText(url != null || paste != null ? "Or type the link here" : "Type the link here");
            TogetherUi.put(ui, page, or, 712, y, 0, 0, false);
            y += 20 + 28;
            TogetherUi.put(ui, page, link, 712, y, 1112, 84, true);
            y += 84 + 28;
            TogetherUi.put(ui, page, join, 712, y, 0, 76, true);
            TogetherUi.put(ui, page, status, 712, y + 76 + 22, 1112, 0, false);
        } else {
            int e = ui.px(ui.edge());
            narrowCol.setPadding(e, ui.px(64), e, ui.px(64));
            narrowCol.addView(left, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (paste != null) { // the copied link in one tap, across the width
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(76) + 2 * in);
                pl.setMargins(-in, ui.px(40) - in, -in, 0);
                paste.setGravity(Gravity.CENTER);
                narrowCol.addView(paste, pl);
            }
            or.setText(paste != null ? "Or type the link here" : "Paste the link here");
            LinearLayout.LayoutParams ol = LibraryUi.wrap();
            ol.topMargin = ui.px(40);
            narrowCol.addView(or, ol);
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(84) + 2 * in);
            fl.setMargins(-in, ui.px(20) - in, -in, 0);
            narrowCol.addView(link, fl);
            LinearLayout.LayoutParams jl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(76) + 2 * in);
            jl.setMargins(-in, ui.px(24) - 2 * in, -in, 0);
            join.setGravity(Gravity.CENTER);
            narrowCol.addView(join, jl);
            LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stl.topMargin = ui.px(18);
            narrowCol.addView(status, stl);
            if (url != null) { // pasting from another phone: the code beside what it is for
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.addView(qr, new LinearLayout.LayoutParams(ui.px(220), ui.px(220)));
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                cl.leftMargin = ui.px(28);
                row.addView(cap, cl);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rl.topMargin = ui.px(48);
                narrowCol.addView(row, rl);
            }
        }
        if (typing) link.requestFocus();
    }

    @Override
    protected void onDestroy() {
        if (inbox != null) inbox.stop();
        super.onDestroy();
    }

    /** A phone's Paste link: the copied text's invite link goes in the field, and Join is next. */
    private void paste(EditText field, TextView join) {
        String text = null;
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            android.content.ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence t = clip.getItemAt(0).coerceToText(this);
                if (t != null) text = t.toString().trim();
            }
        } catch (Exception ignored) { }
        if (serverInvite(text)) return;
        String found = InviteLinks.find(text);
        if (found == null && controller(text) != null) found = text; // a TV's controller code: Join opens the controller screen
        status.setTextColor(found == null ? Look.AMBER : Look.MUTED);
        if (found == null) {
            status.setText(text == null || text.isEmpty() ? "Nothing is copied yet. Copy the link, then press Paste link."
                    : "The copied text isn't an invite link (it has ?invite= in it).");
            return;
        }
        if (field != null) field.setText(found);
        status.setText("Pasted. Press Join.");
        if (join != null) join.requestFocus();
    }

    /**
     * On a phone or tablet: a TV's own controller code (its https code with the TV's number, or its Wi-Fi page) read
     * from the text, else null. Such a code makes this phone a controller in that TV's game (PadActivity), with no
     * picture. A friend's player link, or the phone page's form of it without a TV's number, still joins with the
     * picture (InviteLinks).
     */
    private PadLink controller(String raw) {
        return Device.touch(this) ? PadLink.controllerCode(raw) : null;
    }

    /** An invite to a server, not a game (a phone or tablet): offered to set it up on the invite screen. */
    private boolean serverInvite(final String text) {
        if (!Device.touch(this) || ServerInvite.find(text) == null) return false;
        Dlg.confirm(this, "An invite to a server", "That's an invite to someone's server, not to a game. Set it up?",
                "Cancel", "Set it up", false, () -> {
                    startActivity(new Intent(this, InviteActivity.class).putExtra(InviteActivity.EXTRA_TEXT, text));
                    finish();
                });
        return true;
    }

    /** Checks the link and starts the game as a guest. Returns an error for the phone page, or null. */
    /**
     * fromPhone: the link came in through the page a phone opened from this screen's code. Whoever holds that code
     * could send any server's link, so the host is shown here with Join / Cancel before any game opens from it
     * (review 2026-12-24, 9). A link typed or pasted on this device was read by its own user: no question.
     * Returns an error for the phone page, null when it is on its way, ASKED when this screen asks first.
     */
    private static final String ASKED = "";
    private volatile boolean asking;

    private String join(String raw, final boolean fromPhone) {
        if (Device.touch(this) && ServerInvite.find(raw) != null) { main.post(() -> serverInvite(raw)); return null; }
        final PadLink pad = controller(raw);
        if (pad != null) {
            if (!started.compareAndSet(false, true)) return asking ? ASKED : null;
            final String code = raw.trim();
            final Runnable go = () -> {
                if (!alive()) return; // (the TV left "Join with a link" meanwhile: review L12)
                DebugLog.add(this, DebugLog.EVENT, "Join with a link: a TV's controller code, to the controller screen");
                startActivity(new Intent(this, PadActivity.class).putExtra(PadActivity.EXTRA_LINK, code));
                finish();
            };
            // the controller screen gives the address in the code this person's name: like a game's link, a code that
            // came in through the phone page is shown with its address first (review 2026-12-26, 15)
            if (!asksFirst(fromPhone)) { main.post(go); return null; }
            main.post(() -> askFirst("Be a controller at " + Uri.parse(pad.origin).getHost() + "?", go));
            return ASKED;
        }
        // on every device: any sentence ("Join me in Mario 64 as a player: https://..."), and the phone page's form
        // (#i=..&s=..) that "Join as a player" gives on a server with Yosemite Arcade's page, as the plain player link
        String found = InviteLinks.find(raw);
        String s = found == null ? "" : found;
        Uri u = Uri.parse(s);
        String invite = u.isHierarchical() ? u.getQueryParameter("invite") : null; // "https:host?..." has no query to read
        if (u.getScheme() == null || !u.getScheme().startsWith("http") || u.getHost() == null || invite == null || invite.isEmpty()) {
            final String msg = "That doesn't look like an invite link (it has ?invite= in it).";
            main.post(() -> { status.setTextColor(Look.AMBER); status.setText(msg); });
            return msg;
        }
        // (two phones' links at once start one game, TG-D11; a second one while the question is up is told the same)
        if (!started.compareAndSet(false, true)) return asking ? ASKED : null;
        final String link = s;
        final Runnable go = () -> {
            if (!alive()) return; // (the TV left "Join with a link" meanwhile: no game screen opens over what is there now, L12)
            status.setTextColor(Look.GREEN);
            status.setText("Joining…");
            DebugLog.add(this, DebugLog.EVENT, "Join a friend's game: invite from " + Uri.parse(link).getHost());
            startActivity(new Intent(this, StreamActivity.class).putExtra(StreamActivity.EXTRA_INVITE, link));
            finish();
        };
        if (!asksFirst(fromPhone)) { main.post(go); return null; }
        main.post(() -> askFirst("Join a game at " + Uri.parse(link).getHost() + "?", go));
        return ASKED;
    }

    /** Whether the address is shown with Join / Cancel first: for anything that came in through the phone page. */
    static boolean asksFirst(boolean fromPhone) { return fromPhone; }

    /** The question for a link or code from the phone page: where it leads, then Join or Cancel. Main thread. */
    private void askFirst(String title, final Runnable go) {
        if (!alive()) return;
        DebugLog.add(this, DebugLog.EVENT, "Join with a link: a link from the phone page, asked before joining");
        asking = true;
        final Runnable no = () -> { asking = false; started.set(false); }; // (another link may come)
        Ui.dialog(this, title)
                .setMessage("Sent from a phone on your Wi-Fi.")
                .setPositiveButton("Join", (d, w) -> { asking = false; go.run(); })
                .setNegativeButton("Cancel", (d, w) -> no.run())
                .setOnCancelListener(d -> no.run())
                .show();
    }

    /** The tiny page on this TV's Wi-Fi where a phone pastes the link (random secret in the path, like PhoneHub). */
    private final class Inbox {
        private ServerSocket server;
        private volatile boolean running;
        private String secret;

        String start() {
            String ip = Lan.address(JoinActivity.this);
            if (ip == null) return null;
            secret = Lan.secret(12);
            try { server = Lan.listen(); } catch (Exception e) { return null; }
            running = true;
            Thread t = new Thread(this::loop, "arcade-join-inbox");
            t.setDaemon(true);
            t.start();
            return "http://" + ip + ":" + server.getLocalPort() + "/" + secret + "/";
        }

        void stop() {
            running = false;
            try { if (server != null) server.close(); } catch (Exception ignored) { }
        }

        /** One phone needs two or three connections; no one address gets them all. */
        private final Lan.Doors doors = new Lan.Doors(4, 12);

        private void loop() {
            while (running) {
                try {
                    final Socket s = server.accept();
                    if (!Lan.home(s)) { try { s.close(); } catch (Exception ignored) { } continue; } // (not from the home network)
                    final Lan.Doors.Pass pass = doors.in(s);
                    if (pass == null) { try { s.close(); } catch (Exception ignored) { } continue; }
                    // a thread each: phone browsers open spare connections that say nothing for a while,
                    // and one at a time made the real request wait behind them
                    new Thread(() -> {
                        try (Socket c = s) { c.setSoTimeout(10000); handle(c); } catch (Exception ignored) { }
                        finally { pass.out(); }
                    }, "arcade-join-page").start();
                } catch (Exception closed) {
                    if (!running) break;
                    DebugLog.add(JoinActivity.this, DebugLog.ERROR, "Join page: a connection failed (" + closed + ")");
                }
            }
        }

        private void handle(Socket s) throws Exception {
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String head = Lan.readHead(s, in, 8192); // (silent for 3 s: dropped)
            if (head == null) { reply(out, 404, "text/plain", "Not found"); return; }
            String first = head.split("\r\n", 2)[0];
            String[] parts = first.split(" ");
            if (parts.length < 2 || !parts[1].startsWith("/" + secret + "/")) { reply(out, 404, "text/plain", "Not found"); return; }
            if (parts[0].equals("POST")) {
                int len = Math.min(Math.max(0, Lan.contentLength(head)), 4096);
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                int c;
                while (body.size() < len && (c = in.read()) >= 0) body.write(c);
                String form = body.toString("UTF-8"), link = "";
                for (String kv : form.split("&")) if (kv.startsWith("link=")) link = java.net.URLDecoder.decode(kv.substring(5), "UTF-8");
                String err = join(link, true);
                String kind = Device.kind(JoinActivity.this);
                boolean sent = err == null || err == ASKED;
                reply(out, 200, "text/html; charset=utf-8", page(err == null ? "Sent to the " + kind + ". Have fun!"
                        : err == ASKED ? "Sent to the " + kind + ". Pick Join there." : err, sent));
                return;
            }
            reply(out, 200, "text/html; charset=utf-8", page(null, false));
        }

        private String page(String msg, boolean done) {
            String kind = Device.kind(JoinActivity.this); // read on the joining phone: "the TV", "the phone"
            return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                    + "<title>Join with a link</title><style>body{margin:0;background:#0B0612;color:#F4EEFF;font-family:system-ui,sans-serif;padding:32px 22px}"
                    + "h1{font-size:26px;margin:8px 0}p{color:#B7A8D1;line-height:1.45}textarea{width:100%;box-sizing:border-box;height:120px;border-radius:14px;border:0;"
                    + "background:#160B26;color:#F4EEFF;padding:14px;font-size:16px}button{margin-top:14px;width:100%;height:56px;border:0;border-radius:16px;"
                    + "background:#9205F2;color:#fff;font-size:18px;font-weight:700}.m{margin-top:16px;padding:12px 14px;border-radius:12px;background:#24123D}</style></head><body>"
                    + "<div style='font-size:12px;letter-spacing:2px;color:#C08CFF;font-weight:700'>YOSEMITE ARCADE</div><h1>Join with a link</h1>"
                    + (done ? "" : "<p>This is for joining a <b>friend's game</b> that streams from their own server. "
                    + "They make the link in their game menu (Players &amp; invites › Friends elsewhere) and send it to you, "
                    + "by text or a chat app. Copy it from that message, paste it here and tap Join: the " + kind + " takes it from there.</p>"
                    + "<p style='font-size:14px'>Wanted this phone as a controller? That's another code: on the " + kind + ", open "
                    + "Settings › Players &amp; controllers (or a game's menu › Players &amp; invites).</p>"
                    + "<form method=post><textarea name=link placeholder='https://…/streaming/?invite=…' autofocus></textarea><button>Join on the " + kind + "</button></form>")
                    + (msg == null ? "" : "<div class=m>" + android.text.Html.escapeHtml(msg) + "</div>") + "</body></html>";
        }

        private void reply(OutputStream out, int code, String type, String body) throws Exception {
            Lan.respond(out, code, type, body);
        }
    }
}
