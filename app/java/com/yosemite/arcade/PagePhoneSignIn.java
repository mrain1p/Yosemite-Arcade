package com.yosemite.arcade;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The phone sign-in beside RomM's login page in the website view: a code a phone scans (PhoneLogin serves the page),
 * and the password typed there signs in through the app's one password sign-in (PasswordSignIn) at the address the
 * login page is on, never a page off the server. Then the page goes on where RomM's own sign-in would have sent it.
 * Main thread, except {@link #signIn}. Review 2026-12-08, WL-C2 seam 5.
 */
final class PagePhoneSignIn {

    /** What it needs from the website view. */
    interface Host {
        /** The page's view now (null: none). */
        WebView web();
        /** The site the view is on (the typed password goes only there). */
        PageSite site();
        /** A code ran out while the page still shows the login: the page change is looked at again (a fresh code). */
        void again();
    }

    private final Activity a;
    private final FrameLayout root;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private PhoneLogin login;
    private View panel;

    PagePhoneSignIn(Activity a, FrameLayout root, Host host) {
        this.a = a;
        this.root = root;
        this.host = host;
    }

    /** The panel is up (Back hides it first). */
    boolean showing() { return panel != null && panel.getVisibility() == View.VISIBLE; }

    /** Back: the panel goes, the code keeps working. */
    void hide() { if (panel != null) panel.setVisibility(View.GONE); }

    /** The page is RomM's login (or not): the panel and its code come or go. */
    void onLoginPage(boolean onLogin) {
        if (onLogin) show(); else stop();
    }

    private void show() {
        if (login != null && login.isRunning()) {
            if (panel != null) panel.setVisibility(View.VISIBLE);
            return;
        }
        stop();
        final PhoneLogin[] self = new PhoneLogin[1];
        login = self[0] = new PhoneLogin(a, new PhoneLogin.Handler() {
            @Override public String signIn(String user, String pass) { return PagePhoneSignIn.this.signIn(user, pass); }
            @Override public void onSignedIn() {
                main.post(() -> { if (login == self[0]) stop(); });
            }
            @Override public void onExpired(boolean timedOut) {
                main.post(() -> {
                    if (login != self[0]) return; // an older link; a newer one is showing
                    stop(); // never leave a dead QR code on screen
                    if (timedOut) host.again(); // still on the sign-in page: a fresh code
                });
            }
        });
        String link = login.start();
        if (link == null) { login = null; return; }
        panel = panel(link);
        root.addView(panel);
    }

    /** No code, no panel (the page left the login, the view went, the screen closes). */
    void stop() {
        if (login != null) login.stop();
        login = null;
        if (panel != null) root.removeView(panel);
        panel = null;
    }

    /**
     * Runs on PhoneLogin's thread: the one password sign-in (PasswordSignIn, as on the sign-in screen) at the address
     * the login page is on, then the page goes on where RomM's own sign-in would have sent it.
     */
    private String signIn(String user, String pass) {
        final AtomicReference<String> page = new AtomicReference<>();
        final AtomicReference<Store.Server> of = new AtomicReference<>();
        final CountDownLatch read = new CountDownLatch(1);
        main.post(() -> {
            // the typed password goes only to this server (never a sign-on provider's page in its place)
            WebView web = host.web();
            PageSite site = host.site();
            String u = web == null ? null : web.getUrl();
            if (u != null && site != null && site.ours(u)) { page.set(u); of.set(site.server); }
            read.countDown();
        });
        try { if (!read.await(5, TimeUnit.SECONDS)) return "error:page"; } catch (InterruptedException e) { return "error:page"; }
        final String url = page.get();
        if (url == null || of.get() == null) return "error:page";
        String r = PasswordSignIn.signIn(a, of.get(), Romm.origin(url), user, pass);
        if ("ok".equals(r)) main.post(() -> {
            // still on that login page (not left meanwhile, nor signed in there by hand): on to its "next"
            WebView web = host.web();
            if (web != null && url.equals(web.getUrl())) web.loadUrl(Romm.origin(url) + PageRoutes.nextAfterLogin(url));
        });
        return r;
    }

    private View panel(String link) {
        LinearLayout c = PageBanner.card(a);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(Look.dp(a, 20), Look.dp(a, 18), Look.dp(a, 20), Look.dp(a, 18));
        TextView title = Ui.text(a, "Sign in from your phone", 20, Look.TEXT);
        title.setGravity(Gravity.CENTER);
        c.addView(title);
        ImageView qr = new ImageView(a);
        qr.setImageBitmap(Ui.qr(link, Look.dp(a, 200)));
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(Look.dp(a, 200), Look.dp(a, 200));
        qrLp.topMargin = Look.dp(a, 12);
        qrLp.bottomMargin = Look.dp(a, 10);
        c.addView(qr, qrLp);
        TextView hint = Ui.text(a, Device.tv(a) ? "Scan with your phone's camera and enter your RomM login there.\n"
                + "Or sign in on screen with the remote. Back hides this." : "Scan with another phone's camera and enter your RomM login there.\n"
                + "Or sign in right here on the page. Back hides this.", 13, Look.MUTED);
        hint.setGravity(Gravity.CENTER);
        c.addView(hint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Look.dp(a, 300), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        lp.rightMargin = Look.dp(a, 32);
        c.setLayoutParams(lp);
        c.setFocusable(false);
        return c;
    }
}
