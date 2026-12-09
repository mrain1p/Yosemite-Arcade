package com.yosemite.arcade;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * "Sign in from your phone": a short-lived web page on the home network.
 *
 * Runs only while a sign-in screen shows it (SignInActivity, or RomM's login page
 * in the website view). The address carries a random one-time secret (shown to
 * the user as a QR code on the TV). The phone posts the username and password,
 * the Handler signs in with them (both screens: PasswordSignIn, the one password
 * sign-in), and the phone page shows the outcome. Credentials are never stored
 * or logged; the server stops after a successful sign-in, after 10 minutes, or
 * after a handful of attempts.
 */
final class PhoneLogin {

    interface Handler {
        /** Called on a server thread; must sign in and return "ok", "denied" or "error:...". */
        String signIn(String user, String pass);
        /** Called once the sign-in succeeded and the server stopped. */
        void onSignedIn();
        /** The link stopped by itself, so the QR code is dead: timedOut (10 minutes) or too many attempts. */
        void onExpired(boolean timedOut);
    }

    private static final int MAX_ATTEMPTS = 5;
    private static final long LIFETIME_MS = 10 * 60 * 1000;
    private static final int MAX_CLIENTS = 8;

    private final android.content.Context context;
    private final Handler handler;
    private final String secret;
    private final Object signInLock = new Object();
    private final java.util.concurrent.atomic.AtomicInteger clients = new java.util.concurrent.atomic.AtomicInteger();
    private ServerSocket server;
    private Thread thread;
    private volatile boolean running;
    private int attempts;
    private long startedAt;
    private volatile String serverName;

    PhoneLogin(android.content.Context context, Handler handler) {
        this.context = context.getApplicationContext();
        this.handler = handler;
        secret = Lan.secret(16);
    }

    /** The device signing in, as the phone's page names it: "TV", "tablet" or "phone" ("the TV"). */
    private String kind() { return Device.kind(context); }

    /** The server's name for the page's heading ("Sign in to Yosemite"). */
    void setServerName(String name) { serverName = name; }

    /** Starts the server; returns the phone URL, or null when there is no home-network address. */
    String start() {
        String ip = Lan.address(context);
        if (ip == null) return null;
        try {
            server = Lan.listen();
            server.setSoTimeout(1000); // wake up every second to check the lifetime
        } catch (Exception e) {
            return null;
        }
        running = true;
        startedAt = System.currentTimeMillis();
        thread = new Thread(this::loop, "arcade-phone-login");
        thread.setDaemon(true);
        thread.start();
        return "http://" + ip + ":" + server.getLocalPort() + "/" + secret;
    }

    void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
    }

    boolean isRunning() {
        return running;
    }

    /** Stops by itself and tells the TV, so it doesn't keep showing a dead QR code. */
    private void expire(boolean timedOut) {
        if (!running) return;
        stop();
        handler.onExpired(timedOut);
    }

    // ---- server -------------------------------------------------------------

    private void loop() {
        while (running) {
            if (System.currentTimeMillis() - startedAt > LIFETIME_MS) { expire(true); break; }
            final Socket s;
            try {
                s = server.accept();
            } catch (java.net.SocketTimeoutException tick) {
                continue;
            } catch (Exception closed) {
                if (running) DebugLog.add(context, DebugLog.ERROR, "Phone sign-in page: stopped taking connections (" + closed + ")");
                break;
            }
            if (!Lan.home(s)) { try { s.close(); } catch (Exception ignored) { } continue; } // (not from the home network)
            // Each connection on its own thread: phone browsers open spare connections that
            // never send anything, and one of those must not hold up the real request.
            if (clients.incrementAndGet() > MAX_CLIENTS) {
                clients.decrementAndGet();
                try { s.close(); } catch (Exception ignored) { }
                continue;
            }
            Thread t = new Thread(() -> {
                try (Socket c = s) {
                    c.setSoTimeout(10000);
                    handle(c);
                } catch (java.io.IOException ignored) {
                    // a bad or idle client: the others carry on
                } catch (Exception e) {
                    // a request that could not be read (a malformed form): the kind only, the form holds a password
                    DebugLog.add(context, DebugLog.ERROR, "Phone sign-in page: a request could not be read (" + e.getClass().getSimpleName() + ")");
                } finally {
                    clients.decrementAndGet();
                }
            }, "arcade-phone-client");
            t.setDaemon(true);
            t.start();
        }
    }

    private void handle(Socket s) throws Exception {
        InputStream in = new BufferedInputStream(s.getInputStream());
        String head = Lan.readHead(in, 8192);
        if (head == null) return;
        String[] firstLine = head.split("\r\n", 2)[0].split(" ");
        if (firstLine.length < 2) return;
        String method = firstLine[0];
        String path = firstLine[1];
        OutputStream out = s.getOutputStream();

        if (!path.equals("/" + secret)) {
            respond(out, 404, page("Not found", "<p>This sign-in link has expired. Scan the code on the " + kind() + " again.</p>"));
            return;
        }
        if ("GET".equals(method)) {
            respond(out, 200, form(null));
            return;
        }
        if (!"POST".equals(method)) {
            respond(out, 405, page("Not allowed", ""));
            return;
        }
        int len = Lan.contentLength(head);
        if (len <= 0 || len > 4096) { respond(out, 400, form("Something went wrong. Try again.")); return; }
        byte[] body = new byte[len];
        int read = 0;
        while (read < len) {
            int n = in.read(body, read, len - read);
            if (n < 0) break;
            read += n;
        }
        String user = "", pass = "";
        for (String pair : new String(body, 0, read, StandardCharsets.UTF_8).split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            String k = pair.substring(0, eq);
            String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
            if (k.equals("u")) user = v.trim(); // a phone keyboard's autofill adds a space; the typed path trims too (SI-D10)
            else if (k.equals("p")) pass = v;
        }
        String result;
        boolean tooMany;
        synchronized (signInLock) { // one sign-in at a time
            if (!running) { respond(out, 404, page("Not found", "<p>This sign-in link has expired. Scan the code on the " + kind() + " again.</p>")); return; }
            attempts++;
            result = handler.signIn(user, pass);
            pass = null; // drop our reference as soon as RomM has it
            tooMany = !"ok".equals(result) && attempts >= MAX_ATTEMPTS;
        }
        if ("ok".equals(result)) {
            // (the sign-in is done whether or not the phone is still there to read the answer)
            try {
                respond(out, 200, page("Signed in", "<p class=ok>&#10003; Your " + kind() + " is signed in to RomM.</p><p>You can close this page.</p>"));
            } finally {
                stop();
                handler.onSignedIn();
            }
        } else if (tooMany) {
            respond(out, 200, page("Too many attempts", "<p>Too many attempts. Use the code on the " + kind() + " to start again.</p>"));
            expire(false);
        } else if ("denied".equals(result)) {
            respond(out, 200, form("Wrong username or password."));
        } else {
            respond(out, 200, form("The " + kind() + " couldn't reach RomM (" + esc(result) + "). Try again."));
        }
    }

    private static void respond(OutputStream out, int code, String html) throws Exception {
        Lan.respond(out, code, "text/html; charset=utf-8", html);
    }

    // ---- pages --------------------------------------------------------------

    private String form(String error) {
        return page(serverName == null ? "Sign in to Yosemite Arcade" : "Sign in to " + serverName,
                (error == null ? "" : "<p class=err>" + esc(error) + "</p>")
                        + "<form method=post action=\"/" + secret + "\" autocomplete=on>"
                        + "<label>Username<input name=u autocomplete=username autocapitalize=none required></label>"
                        + "<label>Password<input name=p type=password autocomplete=current-password required></label>"
                        + "<button type=submit>Sign in on the " + kind() + "</button></form>"
                        + "<p class=note>Your RomM username and password. They go straight from this page to your " + kind() + ", "
                        + "which signs in to RomM with them. They aren't saved anywhere.</p>");
    }

    private static String page(String title, String body) {
        return "<!doctype html><html lang=en><head><meta charset=utf-8>"
                + "<meta name=viewport content=\"width=device-width,initial-scale=1\">"
                + "<title>" + esc(title) + "</title><style>"
                + "body{margin:0;font:16px/1.5 system-ui,sans-serif;background:#120320;color:#f3ecff;"
                + "display:flex;min-height:100vh;align-items:center;justify-content:center}"
                + "main{width:min(92vw,380px);padding:28px;border-radius:16px;background:#1f0838}"
                + "h1{font-size:22px;margin:0 0 16px}label{display:block;margin:12px 0;font-size:14px;color:#cbb8ea}"
                + "input{display:block;width:100%;box-sizing:border-box;margin-top:6px;padding:12px;border-radius:10px;"
                + "border:1px solid #4b2a74;background:#12051f;color:#fff;font-size:16px}"
                + "button{width:100%;margin-top:14px;padding:13px;border:0;border-radius:10px;background:#9205f2;"
                + "color:#fff;font-size:16px;font-weight:600}.err{color:#ff8a9a}.ok{color:#7be3a8;font-size:18px}"
                + ".note{font-size:13px;color:#9d88bd}</style></head><body><main><h1>" + esc(title) + "</h1>"
                + body + "</main></body></html>";
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
