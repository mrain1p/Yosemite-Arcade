package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * Join a friend's game (milestone 8): the friend streams on their own RomM server and sends an invite link
 * (their game menu › Players & invites › Links for friends elsewhere). The link gets to this TV from a phone:
 * scan the QR, paste the link on the small page this TV serves on its Wi-Fi, done. Typing it with the remote
 * works too. The game then plays in Arcade TV's own player as a guest (StreamActivity.EXTRA_INVITE): no
 * sign-in to the friend's server, nothing claimed or saved here, Leave ends only our seat.
 */
public class JoinActivity extends TvActivity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private Inbox inbox;
    private TextView status;
    private boolean started;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = Ui.page(this);
        col.addView(Ui.title(this, "Join a friend's game"));
        col.addView(Ui.text(this, "Your friend starts a game on their Arcade TV or RomM and sends you a player link "
                + "(game menu › Players & invites › Links for friends elsewhere). Get that link to this TV and you play "
                + "in their game with your own controllers. Nothing is saved here: it's their game.", 16, Ui.MUTED));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = Ui.dp(this, 24);
        col.addView(row, rl);

        inbox = new Inbox();
        String url = inbox.start();
        if (url != null) {
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView qr = new ImageView(this);
            qr.setImageBitmap(Ui.qr(url, 600));
            qr.setBackgroundColor(Color.WHITE);
            int pad = Ui.dp(this, 10);
            qr.setPadding(pad, pad, pad, pad);
            left.addView(qr, new LinearLayout.LayoutParams(Ui.dp(this, 200), Ui.dp(this, 200)));
            TextView cap = Ui.text(this, "Scan with your phone,\nthen paste the link", 15, Ui.TEXT);
            cap.setGravity(Gravity.CENTER);
            left.addView(cap);
            row.addView(left, new LinearLayout.LayoutParams(Ui.dp(this, 260), ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        rp.leftMargin = Ui.dp(this, 32);
        row.addView(right, rp);
        right.addView(Ui.text(this, "Or type the link here:", 15, Ui.MUTED));
        final EditText link = Ui.input(this, "https://…/streaming/?invite=…", "");
        right.addView(link);
        right.addView(Ui.button(this, "Join", v -> join(link.getText().toString())));
        status = Ui.text(this, "", 15, Ui.OK);
        right.addView(status);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN); // OK on the field opens it
        right.getChildAt(2).requestFocus();
    }

    @Override
    protected void onDestroy() {
        if (inbox != null) inbox.stop();
        super.onDestroy();
    }

    /** Checks the link and starts the game as a guest. Returns an error for the phone page, or null. */
    private String join(String raw) {
        String s = raw == null ? "" : raw.trim();
        int at = s.indexOf("http");
        if (at > 0) s = s.substring(at); // "Join me in Mario 64 as a player: https://..."
        int sp = s.indexOf(' ');
        if (sp > 0) s = s.substring(0, sp);
        Uri u = Uri.parse(s);
        String invite = u.isHierarchical() ? u.getQueryParameter("invite") : null; // "https:host?..." has no query to read
        if (u.getScheme() == null || !u.getScheme().startsWith("http") || u.getHost() == null || invite == null || invite.isEmpty()) {
            final String msg = "That doesn't look like an invite link (it has ?invite= in it).";
            main.post(() -> status.setText(msg));
            return msg;
        }
        if (started) return null;
        started = true;
        final String link = s;
        main.post(() -> {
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
            byte[] b = new byte[12];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            secret = sb.toString();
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
            StringBuilder head = new StringBuilder();
            int c, last4 = 0;
            while ((c = in.read()) >= 0) {
                head.append((char) c);
                last4 = (last4 << 8 | c);
                if (last4 == 0x0D0A0D0A || head.length() > 8192) break;
            }
            String first = head.toString().split("\r\n", 2)[0];
            String[] parts = first.split(" ");
            if (parts.length < 2 || !parts[1].startsWith("/" + secret + "/")) { reply(out, 404, "text/plain", "Not found"); return; }
            if (parts[0].equals("POST")) {
                int len = 0;
                for (String line : head.toString().split("\r\n")) {
                    if (line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                        try { len = Integer.parseInt(line.substring(15).trim()); } catch (Exception ignored) { }
                    }
                }
                len = Math.min(len, 4096);
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                while (body.size() < len && (c = in.read()) >= 0) body.write(c);
                String form = body.toString("UTF-8"), link = "";
                for (String kv : form.split("&")) if (kv.startsWith("link=")) link = java.net.URLDecoder.decode(kv.substring(5), "UTF-8");
                String err = join(link);
                reply(out, 200, "text/html; charset=utf-8", page(err == null ? "Sent to the TV. Have fun!" : err, err == null));
                return;
            }
            reply(out, 200, "text/html; charset=utf-8", page(null, false));
        }

        private String page(String msg, boolean done) {
            return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                    + "<title>Join a friend's game</title><style>body{margin:0;background:#0B0612;color:#F4EEFF;font-family:system-ui,sans-serif;padding:32px 22px}"
                    + "h1{font-size:26px;margin:8px 0}p{color:#B7A8D1;line-height:1.45}textarea{width:100%;box-sizing:border-box;height:120px;border-radius:14px;border:0;"
                    + "background:#160B26;color:#F4EEFF;padding:14px;font-size:16px}button{margin-top:14px;width:100%;height:56px;border:0;border-radius:16px;"
                    + "background:#9205F2;color:#fff;font-size:18px;font-weight:700}.m{margin-top:16px;padding:12px 14px;border-radius:12px;background:#24123D}</style></head><body>"
                    + "<div style='font-size:12px;letter-spacing:2px;color:#C08CFF;font-weight:700'>ARCADE TV</div><h1>Join a friend's game</h1>"
                    + (done ? "" : "<p>Paste the player link your friend sent you (from their message), then tap Join. The TV takes it from there.</p>"
                    + "<form method=post><textarea name=link placeholder='https://…/streaming/?invite=…' autofocus></textarea><button>Join on the TV</button></form>")
                    + (msg == null ? "" : "<div class=m>" + android.text.Html.escapeHtml(msg) + "</div>") + "</body></html>";
        }

        private void reply(OutputStream out, int code, String type, String body) throws Exception {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            out.write(("HTTP/1.1 " + code + (code == 200 ? " OK" : " Not Found") + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                    + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(b);
            out.flush();
        }
    }
}
