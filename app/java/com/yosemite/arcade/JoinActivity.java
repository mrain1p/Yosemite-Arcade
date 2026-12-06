package com.yosemite.arcade;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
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

    private final Handler main = new Handler(Looper.getMainLooper());
    private Inbox inbox;
    private TextView status;
    private boolean started;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final LibraryUi ui = new LibraryUi(this);
        Ui.immersive(this);
        int in = ui.inset();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        FrameLayout page = new FrameLayout(this);
        page.setClipChildren(false);

        // ---- left: what this is
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(ui.eyebrow("Play together"));
        TextView h1 = ui.text("Join with a link", 56, Look.TEXT, 700);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(10);
        left.addView(h1, hl);
        final boolean hand = Device.touch(this); // a phone or tablet: the link is shared to it or pasted, no code to scan
        TextView body = ui.text(hand ? "Your friend sends an invite link from their game menu. Share it to Yosemite Arcade from the "
                + "chat app, or copy it and press Paste link." : "Your friend sends an invite link from their game menu. Scan the code with your phone and paste "
                + "the link there, or type it here.", 22, Look.MUTED, 400);
        Look.lineHeight(body, 1.45f);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(18);
        left.addView(body, bl);
        TextView small = ui.text("Works anywhere: the game streams from your friend’s server. Nothing is saved here. "
                + "(To use a phone as a controller instead: Settings › Players & controllers › Use a phone.)", 19, Look.DIM, 400);
        Look.lineHeight(small, 1.4f);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(18);
        left.addView(small, sl);
        TogetherUi.put(ui, page, left, 96, 96, 560, 0, false);

        // ---- right: the phone's way in (QR), then the field
        float y = 96;
        final EditText[] field = new EditText[1];
        TextView[] joinButton = new TextView[1];
        if (hand) { // Paste reads the clipboard only when pressed (Android 12+ shows its own "pasted" note)
            TextView paste = ui.button(LibraryUi.SECONDARY, "Paste link", null, LibraryUi.S_76, () -> paste(field[0], joinButton[0]));
            TogetherUi.put(ui, page, paste, 712, y, 0, 76, true);
            y += 76 + 28 + 12;
        }
        inbox = hand ? null : new Inbox();
        String url = hand ? null : inbox.start();
        if (url != null) {
            ImageView qr = new ImageView(this);
            qr.setImageBitmap(Ui.qr(url, 600));
            qr.setBackground(ui.round(Look.WHITE, 16));
            int pad = ui.px(16);
            qr.setPadding(pad, pad, pad, pad);
            qr.setClipToOutline(true);
            qr.setOutlineProvider(ui.outline(16));
            TogetherUi.put(ui, page, qr, 712, y, 260, 260, false);
            LinearLayout cap = new LinearLayout(this);
            cap.setOrientation(LinearLayout.VERTICAL);
            cap.addView(ui.text("Scan to paste from your phone", 22, Look.TEXT, 700));
            TextView how = ui.text("The phone page has one field. Paste the link, press Join.", 22, Look.MUTED, 400);
            Look.lineHeight(how, 1.45f);
            LinearLayout.LayoutParams wl = LibraryUi.wrap();
            wl.topMargin = ui.px(6);
            cap.addView(how, wl);
            TogetherUi.put(ui, page, cap, 1012, y + 84, 520, 0, false);
            y += 260 + 28 + 12; // (the board's 28 gap, and 12 above the eyebrow)
        }
        TextView or = ui.eyebrow(url != null || hand ? "Or type the link here" : "Type the link here");
        TogetherUi.put(ui, page, or, 712, y, 0, 0, false);
        y += 20 + 28;

        // the board's field: a card (r24) with a 3 px purple line along its bottom, 24 px words
        String given = hand ? getIntent().getStringExtra(EXTRA_LINK) : null;
        final EditText link = Ui.input(this, "https://arcade.example/streaming/?invite=…", given == null ? "" : given);
        field[0] = link;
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
        TogetherUi.put(ui, page, link, 712, y, 1112, 84, true);
        y += 84 + 28;

        TextView join = ui.button(LibraryUi.PRIMARY, "Join", null, LibraryUi.S_76, () -> join(link.getText().toString()));
        TogetherUi.put(ui, page, join, 712, y, 0, 76, true);
        joinButton[0] = join;
        status = ui.text("", 20, Look.MUTED, 400);
        TogetherUi.put(ui, page, status, 712, y + 76 + 22, 1112, 0, false);

        ui.mountHints(root, page, "OK", "Join", "Back", "Play together");
        setContentView(root);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN); // OK on the field opens it
        join.requestFocus();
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
        String found = InviteLinks.find(text);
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

    /** Checks the link and starts the game as a guest. Returns an error for the phone page, or null. */
    private String join(String raw) {
        String s = raw == null ? "" : raw.trim();
        int at = s.indexOf("http");
        if (at > 0) s = s.substring(at); // "Join me in Mario 64 as a player: https://..."
        int sp = s.indexOf(' ');
        if (sp > 0) s = s.substring(0, sp);
        if (Device.touch(this)) { String found = InviteLinks.find(raw); s = found == null ? "" : found; } // (any sentence, the phone page's form)
        Uri u = Uri.parse(s);
        String invite = u.isHierarchical() ? u.getQueryParameter("invite") : null; // "https:host?..." has no query to read
        if (u.getScheme() == null || !u.getScheme().startsWith("http") || u.getHost() == null || invite == null || invite.isEmpty()) {
            final String msg = "That doesn't look like an invite link (it has ?invite= in it).";
            main.post(() -> { status.setTextColor(Look.AMBER); status.setText(msg); });
            return msg;
        }
        if (started) return null;
        started = true;
        final String link = s;
        main.post(() -> {
            status.setTextColor(Look.GREEN);
            status.setText("Joining…");
            DebugLog.add(this, DebugLog.EVENT, "Join a friend's game: invite from " + Uri.parse(link).getHost());
            startActivity(new Intent(this, StreamActivity.class).putExtra(StreamActivity.EXTRA_INVITE, link));
            finish();
        });
        return null;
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
            try { server = new ServerSocket(0); } catch (Exception e) { return null; }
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

        private final java.util.concurrent.atomic.AtomicInteger open = new java.util.concurrent.atomic.AtomicInteger();

        private void loop() {
            while (running) {
                try {
                    final Socket s = server.accept();
                    if (open.get() >= 8) { try { s.close(); } catch (Exception ignored) { } continue; } // one phone needs two or three
                    open.incrementAndGet();
                    // a thread each: phone browsers open spare connections that say nothing for a while,
                    // and one at a time made the real request wait behind them
                    new Thread(() -> {
                        try (Socket c = s) { c.setSoTimeout(10000); handle(c); } catch (Exception ignored) { }
                        finally { open.decrementAndGet(); }
                    }, "arcade-join-page").start();
                } catch (Exception closed) {
                    if (!running) break;
                }
            }
        }

        private void handle(Socket s) throws Exception {
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String head = Lan.readHead(in, 8192);
            if (head == null) { reply(out, 404, "text/plain", "Not found"); return; }
            int c;
            String first = head.toString().split("\r\n", 2)[0];
            String[] parts = first.split(" ");
            if (parts.length < 2 || !parts[1].startsWith("/" + secret + "/")) { reply(out, 404, "text/plain", "Not found"); return; }
            if (parts[0].equals("POST")) {
                int len = Math.min(Math.max(0, Lan.contentLength(head)), 4096);
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                while (body.size() < len && (c = in.read()) >= 0) body.write(c);
                String form = body.toString("UTF-8"), link = "";
                for (String kv : form.split("&")) if (kv.startsWith("link=")) link = java.net.URLDecoder.decode(kv.substring(5), "UTF-8");
                String err = join(link);
                reply(out, 200, "text/html; charset=utf-8", page(err == null ? "Sent to the " + Device.kind(JoinActivity.this) + ". Have fun!" : err, err == null));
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
                    + "Settings › Players &amp; controllers › Use a phone (or a game's menu › Players &amp; invites).</p>"
                    + "<form method=post><textarea name=link placeholder='https://…/streaming/?invite=…' autofocus></textarea><button>Join on the " + kind + "</button></form>")
                    + (msg == null ? "" : "<div class=m>" + android.text.Html.escapeHtml(msg) + "</div>") + "</body></html>";
        }

        private void reply(OutputStream out, int code, String type, String body) throws Exception {
            Lan.respond(out, code, type, body);
        }
    }
}
