package com.yosemite.arcade;

import java.io.BufferedInputStream;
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
 *
 * With a friend's server invite (design/invite-plan.md, A2) the same page goes through steps the device sets (stage):
 * PASTE (the phone pastes the invite; the device shows the server and asks), WAIT (the page looks again every two
 * seconds), MAKE (a new account from the invite, or "Already have an account? Sign in"), SIGNIN, DONE. One page and one
 * address for all of it: nothing to scan twice. The invite, like the password, is never stored or logged here.
 */
final class PhoneLogin {

    interface Handler {
        /** Called on a server thread; must sign in and return "ok", "denied" or "error:...". */
        String signIn(String user, String pass);
        /** Called once the sign-in succeeded and the server stopped. */
        void onSignedIn();
        /** The link stopped by itself, so the QR code is dead: timedOut (10 minutes) or too many attempts. */
        void onExpired(boolean timedOut);
        /** Stage MAKE, on a server thread: make the account from the invite and sign in (PasswordSignIn.register's answer). */
        default String register(String user, String pass, String email) { return "error:no invite here"; }
        /** Stage PASTE, on a server thread: text pasted on the phone. null when the device took it (it shows the server and
         *  asks there, then sets the next stage), else why not, in words for the page. */
        default String invite(String text) { return "This page doesn't take invites."; }
    }

    /** The page's steps (stage()): paste an invite, wait for the device, make an account, sign in, done. */
    static final int PASTE = 0, WAIT = 1, SIGNIN = 2, MAKE = 3, DONE = 4;
    /** More pasted texts than this and the page stops (a phone pasting in a loop, not a person). */
    private static final int MAX_PASTES = 20;

    private static final int MAX_ATTEMPTS = 5;
    private static final long LIFETIME_MS = 10 * 60 * 1000;
    /** Connections at a time: one phone needs two or three; no one address gets them all (Lan.Doors). */
    private static final int MAX_EACH = 4, MAX_CLIENTS = 12;

    private final android.content.Context context;
    private volatile Handler handler;
    private final String secret;
    private final Object signInLock = new Object();
    private final Lan.Doors doors = new Lan.Doors(MAX_EACH, MAX_CLIENTS);
    private ServerSocket server;
    private Thread thread;
    private volatile boolean running;
    private int attempts, pastes; // (their own lock, countLock: never the sign-in's, which is held across RomM's answer)
    private final Object countLock = new Object();

    /** One more try; the number of tries so far. */
    private int tried() { synchronized (countLock) { return ++attempts; } }
    private volatile long startedAt;
    private volatile String serverName;
    private volatile int stage = SIGNIN;
    /** A line for the next page: what to do on the device (WAIT), why the page is back at a step (PASTE, SIGNIN, MAKE), what
     *  happened (DONE). */
    private volatile String note;

    /** Stage PASTE's own words, for a page that takes something other than a server invite (a friend link):
     *  {heading, what to paste, the field's example, what the page says while the device asks}. */
    private volatile String[] pasteWords;

    void setPasteWords(String heading, String lead, String example, String waitLine) {
        pasteWords = new String[]{heading, lead, example, waitLine};
    }

    PhoneLogin(android.content.Context context, Handler handler) {
        this.context = context.getApplicationContext();
        this.handler = handler;
        secret = Lan.secret(16);
    }

    /** The device signing in, as the phone's page names it: "TV", "tablet" or "phone" ("the TV"). */
    private String kind() { return Device.kind(context); }

    /** This page comes over the home Wi-Fi as plain http (a TV can't hold a certificate for it): the forms say so. */
    private static final String UNENCRYPTED = "<p class=note>This page isn't encrypted: someone else on this Wi-Fi could read "
            + "what you type. Use it on a Wi-Fi you trust.</p>";

    /** The server's name for the page's heading ("Sign in to Yosemite"). */
    void setServerName(String name) { serverName = name; }

    /** The step the page shows from its next request on, with a line for it (may be null). Each step gets the page's
     *  full lifetime again: a person is at it. */
    void stage(int st, String line) {
        note = line;
        stage = st;
        startedAt = System.currentTimeMillis();
    }

    /** The page starts over (the device shows its code again): a fresh lifetime and fresh tries. */
    void renew() {
        synchronized (countLock) { attempts = 0; pastes = 0; } // (review S21: not signInLock, which a sign-in holds for seconds)
        startedAt = System.currentTimeMillis();
    }

    int stage() { return stage; }

    /** Another screen carries on with this page (the phone keeps it open: nothing to scan again). */
    void setHandler(Handler h) { handler = h; }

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
            final Lan.Doors.Pass pass = doors.in(s);
            if (pass == null) { try { s.close(); } catch (Exception ignored) { } continue; }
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
                    pass.out();
                }
            }, "arcade-phone-client");
            t.setDaemon(true);
            t.start();
        }
    }

    private void handle(Socket s) throws Exception {
        InputStream in = new BufferedInputStream(s.getInputStream());
        String head = Lan.readHead(s, in, 8192); // (silent for 3 s: dropped)
        if (head == null) return;
        String[] firstLine = head.split("\r\n", 2)[0].split(" ");
        if (firstLine.length < 2) return;
        String method = firstLine[0];
        String path = firstLine[1], query = "";
        int qi = path.indexOf('?');
        if (qi >= 0) { query = path.substring(qi + 1); path = path.substring(0, qi); }
        OutputStream out = s.getOutputStream();

        if (!path.equals("/" + secret)) {
            respond(out, 404, page("Not found", "<p>This sign-in link has expired. Scan the code on the " + kind() + " again.</p>"));
            return;
        }
        if ("GET".equals(method)) {
            respond(out, 200, current("signin".equals(query)));
            return;
        }
        if (!"POST".equals(method)) {
            respond(out, 405, page("Not allowed", ""));
            return;
        }
        int len = Lan.contentLength(head);
        if (len <= 0 || len > 8192) { respond(out, 400, current(false)); return; }
        byte[] body = new byte[len];
        int read = 0;
        while (read < len) {
            int n = in.read(body, read, len - read);
            if (n < 0) break;
            read += n;
        }
        String user = "", pass = "", email = "", act = "", text = "";
        for (String pair : new String(body, 0, read, StandardCharsets.UTF_8).split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            String k = pair.substring(0, eq);
            String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
            if (k.equals("u")) user = v.trim(); // a phone keyboard's autofill adds a space; the typed path trims too (SI-D10)
            else if (k.equals("p")) pass = v;
            else if (k.equals("e")) email = v.trim();
            else if (k.equals("a")) act = v;
            else if (k.equals("t")) text = v;
        }
        if ("invite".equals(act)) { pasted(out, text); return; }
        if ("make".equals(act)) { make(out, user, pass, email); return; }
        if (stage != SIGNIN && stage != MAKE) { respond(out, 200, current(false)); return; } // (a sign-in sent to another step)
        String result;
        boolean tooMany;
        synchronized (signInLock) { // one sign-in at a time
            if (!running) { respond(out, 404, page("Not found", "<p>This sign-in link has expired. Scan the code on the " + kind() + " again.</p>")); return; }
            if (stage != SIGNIN && stage != MAKE) { respond(out, 200, current(false)); return; } // (moved while waiting)
            int tries = tried();
            result = handler.signIn(user, pass);
            pass = null; // drop our reference as soon as RomM has it
            tooMany = !"ok".equals(result) && tries >= MAX_ATTEMPTS;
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
            respond(out, 200, page("Too many tries", "<p>Too many tries. Use the code on the " + kind() + " to start again.</p>"));
            expire(false);
        } else if ("denied".equals(result)) {
            respond(out, 200, form("Wrong username or password."));
        } else {
            respond(out, 200, form("The " + kind() + " couldn't reach RomM (" + esc(result) + "). Try again."));
        }
    }

    /** Stage PASTE: the invite the phone pasted goes to the device, which shows the server and asks there. */
    private void pasted(OutputStream out, String text) throws Exception {
        String why;
        synchronized (signInLock) {
            if (!running) { respond(out, 404, page("Not found", "<p>This link has expired. Scan the code on the " + kind() + " again.</p>")); return; }
            if (stage != PASTE) { respond(out, 200, current(false)); return; }
            int pasteCount;
            synchronized (countLock) { pasteCount = ++pastes; }
            if (pasteCount > MAX_PASTES) {
                respond(out, 200, page("Too many tries", "<p>Too many tries. Use the code on the " + kind() + " to start again.</p>"));
                expire(false);
                return;
            }
            // waiting first: the device may answer (on its own thread) before handler.invite returns
            String[] words = pasteWords;
            stage(WAIT, words != null ? words[3] : "Look at the " + kind() + ": check the server's address there, then add it.");
            why = handler.invite(text == null ? "" : text.trim());
            if (why != null) stage(PASTE, null);
        }
        respond(out, 200, why == null ? current(false) : pasteForm(why));
    }

    /** Stage MAKE: a new account from the invite, then the sign-in as it (the same tries as a password). */
    private void make(OutputStream out, String user, String pass, String email) throws Exception {
        String result;
        boolean tooMany;
        synchronized (signInLock) {
            if (!running) { respond(out, 404, page("Not found", "<p>This link has expired. Scan the code on the " + kind() + " again.</p>")); return; }
            if (stage != MAKE) { respond(out, 200, current(false)); return; }
            int tries = tried();
            result = handler.register(user, pass, email);
            pass = null;
            tooMany = !"ok".equals(result) && tries >= MAX_ATTEMPTS;
            // (only if the device didn't move the page meanwhile: a TV that stepped back keeps its step)
            if (("used".equals(result) || result.startsWith("made:")) && stage == MAKE) stage(SIGNIN, ServerInvite.words(result));
        }
        if ("ok".equals(result)) {
            try {
                respond(out, 200, page("Done", "<p class=ok>&#10003; Your account is made and your " + kind()
                        + " is signed in to RomM.</p><p>Look at the " + kind() + ". You can close this page.</p>"));
            } finally {
                stop();
                handler.onSignedIn();
            }
        } else if (tooMany) {
            respond(out, 200, page("Too many tries", "<p>Too many tries. Use the code on the " + kind() + " to start again.</p>"));
            expire(false);
        } else if (stage == SIGNIN) {
            respond(out, 200, current(false));
        } else {
            respond(out, 200, makeForm(ServerInvite.words(result), user, email));
        }
    }

    private static void respond(OutputStream out, int code, String html) throws Exception {
        Lan.respond(out, code, "text/html; charset=utf-8", html);
    }

    // ---- pages --------------------------------------------------------------

    /** The page for the step the device set (signin: the sign-in asked for from the account step). */
    private String current(boolean signin) {
        String n = note;
        switch (stage) {
            case PASTE: return pasteForm(n);
            case WAIT: return page("Look at the " + kind(), "<p>" + esc(n == null ? "Look at the " + kind() + "." : n) + "</p>"
                    + "<p class=note>This page moves on by itself.</p>", true);
            case MAKE: return signin ? form(null) : makeForm(n, "", "");
            case DONE: return page("Done", "<p>" + esc(n == null ? "Look at the " + kind() + "." : n) + "</p>");
            default: return form(null);
        }
    }

    private String pasteForm(String error) {
        String[] words = pasteWords;
        return page(words != null ? words[0] : "Got an invite?", (error == null ? "" : "<p class=err>" + esc(error) + "</p>")
                + "<p>" + esc(words != null ? words[1] : "Paste the invite link your friend sent you.") + "</p>"
                + "<form method=post action=\"/" + secret + "\" autocomplete=off><input type=hidden name=a value=invite>"
                + "<textarea name=t rows=4 required autocapitalize=none spellcheck=false "
                + "placeholder=\"" + esc(words != null ? words[2] : "https://romm.example.com/register?token=...") + "\"></textarea>"
                + "<button type=submit>Next</button></form>"
                + "<p class=note>Your phone must be on the same Wi-Fi as the " + kind() + "."
                + (words != null ? "" : " A server's address works too.") + "</p>");
    }

    private String makeForm(String error, String user, String email) {
        return page(serverName == null ? "Make your account" : "Make your account on " + serverName,
                (error == null ? "" : "<p class=err>" + esc(error) + "</p>")
                        + "<form method=post action=\"/" + secret + "\" autocomplete=on><input type=hidden name=a value=make>"
                        + "<label>Username<input name=u autocomplete=username autocapitalize=none required minlength=3 "
                        + "pattern=\"[A-Za-z0-9_\\-]+\" value=\"" + esc(user) + "\"></label>"
                        + "<label>Password<input name=p type=password autocomplete=new-password required minlength=6></label>"
                        + "<label>Email (you can leave it empty)<input name=e type=email autocomplete=email value=\"" + esc(email) + "\"></label>"
                        + "<button type=submit>Make my account</button></form>"
                        + "<p class=note>Letters, numbers, _ and - in the username; 6 characters or more in the password. They go "
                        + "from this page to your " + kind() + ", which makes your account on RomM. Nothing is saved on the " + kind() + ".</p>"
                        + UNENCRYPTED
                        + "<p><a href=\"/" + secret + "?signin\">Already have an account there? Sign in</a></p>");
    }

    private String form(String error) {
        String n = stage == SIGNIN ? note : null; // why the page is at the sign-in (an invite used up)
        return page(serverName == null ? "Sign in to Yosemite Arcade" : "Sign in to " + serverName,
                (error == null ? "" : "<p class=err>" + esc(error) + "</p>")
                        + (n == null ? "" : "<p>" + esc(n) + "</p>")
                        + "<form method=post action=\"/" + secret + "\" autocomplete=on>"
                        + "<label>Username<input name=u autocomplete=username autocapitalize=none required></label>"
                        + "<label>Password<input name=p type=password autocomplete=current-password required></label>"
                        + "<button type=submit>Sign in on the " + kind() + "</button></form>"
                        + "<p class=note>Your RomM username and password. They go straight from this page to your " + kind() + ", "
                        + "which signs in to RomM with them. They aren't saved anywhere.</p>"
                        + UNENCRYPTED);
    }

    private static String page(String title, String body) { return page(title, body, false); }

    /** again: the phone's browser asks for the page again every two seconds (it waits on the device). */
    private static String page(String title, String body, boolean again) {
        return "<!doctype html><html lang=en><head><meta charset=utf-8>"
                + (again ? "<meta http-equiv=refresh content=2>" : "")
                + "<meta name=viewport content=\"width=device-width,initial-scale=1\">"
                + "<title>" + esc(title) + "</title><style>"
                + "body{margin:0;font:16px/1.5 system-ui,sans-serif;background:#120320;color:#f3ecff;"
                + "display:flex;min-height:100vh;align-items:center;justify-content:center}"
                + "main{width:min(92vw,380px);padding:28px;border-radius:16px;background:#1f0838}"
                + "h1{font-size:22px;margin:0 0 16px}label{display:block;margin:12px 0;font-size:14px;color:#cbb8ea}"
                + "input,textarea{display:block;width:100%;box-sizing:border-box;margin-top:6px;padding:12px;border-radius:10px;"
                + "border:1px solid #4b2a74;background:#12051f;color:#fff;font-size:16px}"
                + "button{width:100%;margin-top:14px;padding:13px;border:0;border-radius:10px;background:#9205f2;"
                + "color:#fff;font-size:16px;font-weight:600}.err{color:#ff8a9a}.ok{color:#7be3a8;font-size:18px}"
                + ".note{font-size:13px;color:#9d88bd}a{color:#d9b8ff}textarea{font:15px/1.4 monospace;word-break:break-all}</style></head><body><main><h1>" + esc(title) + "</h1>"
                + body + "</main></body></html>";
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
