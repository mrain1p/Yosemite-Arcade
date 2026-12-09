package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import androidx.webkit.WebViewRenderProcess;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Yosemite Arcade: a TV window onto a RomM server.
 *
 * Everything runs inside RomM. The app adds what a TV needs:
 *  - setup and saved servers (ServersActivity); each server may have a home and
 *    an away address, and the home one is used whenever it answers,
 *  - a fullscreen WebView on RomM's web UI, with RomM's page layer (tv.js):
 *    TV layout, performance mode, focus highlight, game-card actions,
 *  - a controller bridge (PadBridge + padshim.js) into every frame,
 *  - remote handling: Back goes through RomM's own Escape/back (on a stream that
 *    is RomM's save-and-exit prompt), long-press OK opens a game's actions,
 *    Menu opens settings,
 *  - stream hygiene: a stream left in the background is saved and released by
 *    RomM's own pagehide handler after the configured grace period,
 *  - phone sign-in on RomM's login screen (PhoneLogin),
 *  - a connection banner when the server can't be reached, and update checks.
 */
public class MainActivity extends Activity implements PadBridge.Listener, PlayingWatch.Corner {

    private static final long LONG_PRESS_MS = 450;
    private static final Pattern STREAM_PATH = Pattern.compile("^/(rom/\\d+/stream|stream/|streaming/).*");
    private static final Pattern PLAYER_PATH = Pattern.compile("^/rom/(\\d+)/(ejs|jsdos)/?$");
    private static final Pattern GAME_STREAM_PATH = Pattern.compile("^/rom/(\\d+)/stream/?$");
    /** StreamActivity hands a game back to RomM's web player (it couldn't play it natively). */
    /** A RomM page to open (a route such as /rom/12 or /search), asked for by Yosemite Arcade's library. */
    static final String EXTRA_ROUTE = "route";
    private String pendingRoute;
    private String routeAsked; // the route onNewIntent just opened; onResume (which follows) forgets it
    private String libraryPage; // the RomM page the library opened: Back there returns to the library
    /**
     * The in-browser game Yosemite Arcade's own screens started (its rom id, 0: none). When it ends, however RomM
     * leaves its player, the app goes back to its own game page and this web screen closes: it must never sit
     * in the back stack, where Back from the game page (or after a stream) would uncover RomM's website.
     */
    private int libraryGame;
    private boolean inFront;
    private final Runnable leaveStack = this::leaveStackNow;
    private void leaveStackNow() { if (!inFront && !isFinishing() && !isGameUrl(currentUrl)) finish(); }

    private static int ejsRom(String route) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^/rom/(\\d+)/ejs").matcher(route == null ? "" : route);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<JavaScriptReplyProxy> frames = new ArrayList<>();

    private Store store;
    private FrameLayout root;
    private WebView web;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private PadBridge pads;
    private boolean bridgeActive;

    // current server + the address in use
    private Store.Server server;
    private String base;
    private Romm.Probe probe;
    private int builtRevision = -1;
    private boolean connecting;

    // RomM page layer
    private String tvJsTemplate;
    private String tvJs;
    private boolean tvJsAtStart;

    private String currentUrl = "";
    private boolean mainFrameFailed;
    private View banner;
    private View status;

    private PhoneLogin phoneLogin;
    private View loginPanel;
    private final Runnable endBackgroundStream = this::endStream;

    // TV menus, players, stats, extras
    private Overlays.Panel panel;
    private boolean pendingRebuild;     // a setting changed in Quick Settings: rebuild when safe
    private boolean recycleDue;         // an in-browser game ended: restart the page process when safe
    private Bundle recycleState;        // set while the page process is being restarted on purpose
    private final Runnable recycle = this::recyclePageProcess;
    private TextView badge;
    private TextView statsView;
    private boolean backLongPressed;
    /** RomM's focused element is a text field (tv.js tells us): a controller's A opens the keyboard. */
    private volatile boolean pageEditing;
    /** A stream at home was moved to the https away address; return home when it ends. */
    private boolean streamOnAway;
    private String lastPlayers = "";
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    private Sounds sounds;
    private ImageCache pictures;
    private CoreCache cores;
    private final BackgroundMusic music = new BackgroundMusic(() -> isGameUrl(currentUrl));
    private final Runnable hideBadge = () -> { if (badge != null && !menuOpen()) badge.setVisibility(View.GONE); };
    private FrameLayout menuHint;
    private View menuHintBar;
    private boolean hintDue = true;
    private final Runnable hideMenuHint = () -> { if (menuHint != null) menuHint.setVisibility(View.GONE); };

    private KeyEvent heldOk;
    private boolean okLongFired;
    private boolean okSentToPage;
    private final Runnable okLongPress = this::onOkLongPress;

    private final InputManager.InputDeviceListener deviceListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int deviceId) {
            String n = PadNotice.connected(deviceId);
            if (n != null && root != null) Overlays.notice(MainActivity.this, root, n + " connected  ·  press a button on it to play");
        }
        @Override public void onInputDeviceChanged(int deviceId) { }
        @Override public void onInputDeviceRemoved(int deviceId) { pads.onDeviceRemoved(deviceId); Phones.seatFreed(); } // a phone waiting without a seat may take it
    };

    // ---- lifecycle --------------------------------------------------------------

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Device.enter(this);
        store = new Store(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        pads = new PadBridge(this, store.slots());
        sounds = new Sounds(this);
        pictures = ImageCache.shared(this);
        cores = CoreCache.shared(this);
        tvJsTemplate = readAsset("tv.js");
        ((InputManager) getSystemService(Context.INPUT_SERVICE)).registerInputDeviceListener(deviceListener, main);
        if (store.active() == null) { goHome(); finish(); return; } // setup lives on the Yosemite Arcade home screen
        pendingRoute = getIntent().getStringExtra(EXTRA_ROUTE);
        if (pendingRoute != null) libraryPage = pendingRoute.replaceAll("\\?.*$", "").replaceAll("/(ejs|stream)/?$", "").replaceAll("/+$", "");
        libraryGame = ejsRom(pendingRoute);
        connect();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String route = intent.getStringExtra(EXTRA_ROUTE);
        if (route != null) { openRoute(route); return; }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Device.turn(this); // the Fold opened or closed while another screen was in front (a TV stays sideways)
        Toasts.reattach(this); // a toast from the screen before stays up here
        inFront = true;
        Phones.onNewCode = newCode;
        nativeRom = -1; // back from a stream: pressing Stream again right away is a new press, not a repeat
        pageAudio.resume();
        main.removeCallbacks(leaveStack);
        if (pads != null) pads.reloadOptions();
        main.removeCallbacks(parkPage);
        if (web == null && parkedUrl != null) unparkPage();
        hideSystemUi();
        Ui.applyDisplayMode(this);
        if (web != null) web.onResume();
        hintDue = true;
        if (web != null && !currentUrl.isEmpty()) main.postDelayed(() -> { if (hintDue) showMenuHint(); }, 600);
        pictures = ImageCache.shared(this); // picks up a changed size limit
        cores = CoreCache.shared(this);
        if (isStreamUrl(currentUrl)) updateWifiLock(true); else if (base != null && !isGameUrl(currentUrl)) startMusic(false);
        String players = store.players().toString();
        if (!players.equals(lastPlayers)) { lastPlayers = players; pads.resetSlots(); } // Players screen changed who's who
        // Settings or servers changed while we were away: rebuild with them.
        if (store.active() != null && !connecting && builtRevision != store.revision()) {
            Store.Server s = store.active();
            boolean sameServer = server != null && s.id.equals(server.id)
                    && eq(s.local, server.local) && eq(s.remote, server.remote);
            // a page the library just asked for (Play on this TV): rebuild straight onto it, not onto the old page
            if (sameServer && web != null && routeAsked != null && base != null) rebuildWith(null, Romm.origin(base) + routeAsked);
            else if (sameServer && isGameUrl(currentUrl)) pendingRebuild = true; // never cut a game short
            else if (sameServer && web != null) rebuildKeepingPage();
            else connect();
        }
        routeAsked = null;
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush(); // keep the RomM sign-in even if Android closes the app
        if (base != null) shareSignIn(base, otherAddress(base));
        updateWifiLock(false);
        pauseMusic();
        pads.releaseAll(); // never leave a button "held" in the game
        inFront = false;
        if (Phones.onNewCode == newCode) Phones.onNewCode = null;
        pageAudio.pause(); // the page pauses; its sound output opens again with the first chunk after resume
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onStart() {
        super.onStart();
        main.removeCallbacks(endBackgroundStream); // back within the grace period: keep playing
    }

    @Override
    protected void onStop() {
        int grace = store.graceMinutes();
        if (grace > 0 && isStreamUrl(currentUrl) && !isFinishing()) {
            main.postDelayed(endBackgroundStream, grace * 60_000L);
        }
        super.onStop();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        Pairing.onPermission(this, code, results); // "Pair a new controller" in an in-browser game's menu
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null); // nothing queued (leave, recycle, park, hints) runs on a dead screen
        pageAudio.pause();
        if (isStreamUrl(currentUrl) && web != null) {
            web.evaluateJavascript("window.__arcadeEndStream&&__arcadeEndStream()", null);
        }
        stopPhoneLogin();
        stopPhoneHub();
        stopMusic();
        updateWifiLock(false);
        sounds.release();
        ((InputManager) getSystemService(Context.INPUT_SERVICE)).unregisterInputDeviceListener(deviceListener);
        destroyWebView();
        super.onDestroy();
    }

    /** A folding phone opened or closed mid-game: the game keeps running; what opens next is sized for the new window. */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        Device.resized(this);
        Device.turn(this); // a Fold closed while upright: sideways again (open, near square, it turns freely)
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    /** Settings live on the Yosemite Arcade home screen. */
    private void openSettings() {
        goHome();
    }

    /** Back to the Yosemite Arcade home screen; RomM stays alive here so coming back is instant. */
    /** Yosemite Arcade's library (its home). */
    private void goHome() {
        startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    /** Yosemite Arcade's settings home screen. */
    private void goSettings() {
        startActivity(new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    /** Opens a RomM page asked for by the library (router push when RomM is up, else a load). */
    private void openRoute(String route) {
        routeAsked = route;
        main.removeCallbacks(leaveStack);
        libraryGame = ejsRom(route);
        libraryPage = route.replaceAll("\\?.*$", "").replaceAll("/(ejs|stream)/?$", "").replaceAll("/+$", "");
        if (web == null && parkedUrl != null) { // unloaded for a native stream: rebuild straight onto the page
            String url = Romm.origin(parkedUrl) + route;
            parkedUrl = null;
            parkedState = null;
            rebuildWith(null, url);
            return;
        }
        if (web == null || base == null || connecting) { pendingRoute = route; return; }
        if (currentUrl.isEmpty()) { web.loadUrl(Romm.origin(base) + route); return; }
        String r = org.json.JSONObject.quote(route);
        web.evaluateJavascript("(function(){try{document.querySelector('#app').__vue_app__.config.globalProperties.$router.push("
                // (the page's script doesn't run again on a route change: "Play on this TV" is told to press Play)
                + r + ").then(function(){window.__arcadeAutoPlay&&__arcadeAutoPlay();});}catch(e){location.href=" + r + ";}})()", null);
    }

    // ---- connecting: home address when it answers, else away ----------------------

    private void connect() {
        connect(null);
    }

    /** @param forced use this address instead of choosing (banner "use the other address"). */
    private void connect(final String forced) {
        server = store.active();
        if (server == null) { goHome(); return; }
        connecting = true;
        hideBanner();
        showStatus("Connecting to " + server.name + "…");
        final Store.Server s = server;
        new Thread(() -> {
            String pick = forced;
            Romm.Probe p = null;
            if (pick == null) { // home or away: decided in one place, shared with the library
                Library.Pick k = Library.choose(s);
                pick = k.address;
                p = k.probe;
            }
            if (pick == null) pick = s.remote != null ? s.remote : s.local;
            if (p == null || !pick.equals(p.base)) p = Romm.probe(pick, 6000);
            final String chosen = pick;
            final Romm.Probe result = p;
            runOnUiThread(() -> {
                connecting = false;
                if (isFinishing()) return;
                base = chosen;
                probe = result;
                builtRevision = store.revision();
                // signed in only on the other address (say, last time was away): bring that sign-in along
                shareSignIn(otherAddress(base), base);
                destroyWebView();
                buildWebView();
                hideStatus();
                web.loadUrl(pendingRoute != null ? Romm.origin(base) + pendingRoute : base);
                pendingRoute = null;
                maybeCheckForUpdates();
            });
        }, "arcade-connect").start();
    }

    /**
     * Which pages the app's browser may open: this server's addresses (home and away), and
     * during a single sign-on (OIDC) sign-in, the sign-in provider's pages until it sends you back.
     */
    private boolean allowedPage(Uri u) {
        String scheme = u.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) return false; // intent:, market:, mailto:...
        if (u.getHost() == null || server == null) return false;
        if (sameHost(u, server.local) || sameHost(u, server.remote)) return true;
        if (probe == null || !probe.oidc) return false;
        Uri cur = Uri.parse(currentUrl == null ? "" : currentUrl);
        boolean onServer = cur.getHost() != null && (sameHost(cur, server.local) || sameHost(cur, server.remote));
        String path = cur.getPath() == null ? "" : cur.getPath();
        String host = u.getHost().toLowerCase(java.util.Locale.ROOT);
        long now = android.os.SystemClock.elapsedRealtime();
        if (onServer) {
            // leaving RomM's sign-in for the provider: the trip starts here
            if (!isSignedOutPage(path) && !path.startsWith("/api/")) return false;
            awayAt = now;
            awayHosts.clear();
            awayHosts.add(host);
            return true;
        }
        // already on the provider's pages: it may send you on (another host of its own, a second factor), but
        // not anywhere for any length of time. A sign-in is a few pages on a few hosts within minutes.
        if (!awayAllowed(now - awayAt, awayHosts.size(), awayHosts.contains(host))) {
            DebugLog.add(this, DebugLog.EVENT, "Single sign-on: not opened, outside the sign-in's few pages: " + host);
            return false;
        }
        awayHosts.add(host);
        return true;
    }

    private long awayAt;
    private final java.util.Set<String> awayHosts = new java.util.HashSet<>();
    static final long AWAY_MS = 15 * 60_000L;
    static final int AWAY_HOSTS = 6;

    /** Whether a page off the server may open during a single sign-on: within its time, on a host already visited or one of its few. */
    static boolean awayAllowed(long sinceMs, int hosts, boolean knownHost) {
        return sinceMs >= 0 && sinceMs < AWAY_MS && (knownHost || hosts < AWAY_HOSTS);
    }

    /**
     * The page must fill the screen at the chosen layout width (1600 CSS px = the full width). A
     * restored history (after the page process restarts following a game) brought back the game
     * page's zoom, leaving RomM zoomed in and cut off. Put it right after every load.
     */
    @SuppressWarnings("deprecation")
    private void fixZoom() {
        final int layout = store.layoutWidth();
        if (web == null || layout <= 0) return;
        final WebView w = web;
        w.postDelayed(() -> {
            if (w != web || w.getWidth() == 0) return;
            float want = w.getWidth() / (float) layout, now = w.getScale();
            if (now > 0 && Math.abs(now / want - 1f) > 0.03f) {
                DebugLog.add(this, DebugLog.EVENT, "Page zoom corrected (" + now + " -> " + want + ")");
                w.zoomBy(want / now);
            }
        }, 400);
    }

    // ---- one sign-in for home and away -----------------------------------------------


    /**
     * RomM keeps its sign-in in cookies, and a browser keeps cookies per address: signed in at
     * home (192.168…) the away address (https://…) looked signed out, and the other way round.
     * Copy RomM's sign-in to the server's other address so either one opens signed in
     * (RomM's session is held on the server, not tied to the address).
     */
    private void shareSignIn(String from, String to) {
        if (Auth.share(from, to) && store.debug()) DebugLog.add(this, DebugLog.EVENT, "Sign-in shared with " + Romm.shortForm(Romm.origin(to)));
    }

    /** The server's other address (home ↔ away), or null. */
    private String otherAddress(String addr) {
        if (server == null || addr == null) return null;
        String o = Romm.origin(addr);
        if (server.local != null && o != null && o.equals(Romm.origin(server.local))) return server.remote;
        if (server.remote != null && o != null && o.equals(Romm.origin(server.remote))) return server.local;
        return null;
    }

    // ---- WebView ----------------------------------------------------------------

    private void buildWebView() {
        // Debug mode: lets desktop Chrome inspect this TV's pages (chrome://inspect over adb).
        WebView.setWebContentsDebuggingEnabled(store.debug());
        web = new WebView(this);
        web.setBackgroundColor(Ui.BG);
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        // pages are web content: no route to the TV's files or other apps' data (as in Wave TV)
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMediaPlaybackRequiresUserGesture(false); // stream video must autoplay
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(s.getUserAgentString() + " YosemiteArcade/" + BuildInfo.VERSION);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true); // stream iframe is another origin

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                synchronized (frames) { frames.clear(); } // frames re-register on load
                mainFrameFailed = false;
                pageEditing = false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (!tvJsAtStart) view.evaluateJavascript(tvJs, null);
                if (!mainFrameFailed) hideBanner();
                onUrlChanged(url);
                if (hintDue && !mainFrameFailed) showMenuHint();
                fixZoom();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                // Fires for RomM's in-app (pushState) navigation too.
                if (!tvJsAtStart) view.evaluateJavascript(tvJs, null);
                onUrlChanged(url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (!req.isForMainFrame()) return;
                mainFrameFailed = true;
                DebugLog.add(MainActivity.this, DebugLog.NETWORK, "Can't load " + req.getUrl() + ": " + err.getDescription());
                showBanner("Can't reach " + server.name, String.valueOf(err.getDescription()));
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest req, WebResourceResponse res) {
                if (!req.isForMainFrame() || res.getStatusCode() < 500) return;
                mainFrameFailed = true;
                DebugLog.add(MainActivity.this, DebugLog.NETWORK, "Server error " + res.getStatusCode() + " for " + req.getUrl());
                showBanner(server.name + " isn't responding",
                        "The server answered with an error (" + res.getStatusCode() + "). RomM may be restarting.");
            }

            /** RomM library pictures come from Yosemite Arcade's picture cache (shared by home and away), and an
             *  in-browser game's emulator core from the app's copy (CoreCache), while a page of this server asks. */
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                Store.Server s = server;
                if (s == null || u.getHost() == null) return null;
                boolean toServer = sameHost(u, s.local) || sameHost(u, s.remote);
                if (CoreCache.handles(req.getMethod(), u.getHost(), u.getPath(), toServer)) return core(req, toServer);
                if (!ImageCache.handles(req.getMethod(), u.getPath())) return null;
                if (!toServer) return null;
                ImageCache.Hit hit = pictures.get(u.toString(), u.getPath(), u.getEncodedQuery());
                if (hit == null) return null;
                return new WebResourceResponse(hit.mime, null, 200, "OK", ImageCache.headers(hit), hit.body);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (allowedPage(u)) return false;
                // a link out of RomM (IGDB, a game's website...): on a TV there's no way back from a
                // random site, and it's not the app's business to browse there
                DebugLog.add(MainActivity.this, DebugLog.EVENT, "Blocked a link out of RomM: " + u.getHost());
                Overlays.notice(MainActivity.this, root, "Yosemite Arcade only opens your RomM server (" + u.getHost() + " is elsewhere).");
                return true;
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (view != web) return true; // a view we already replaced
                if (parking) { // we ended it ourselves: a native stream is playing (parkPage)
                    parking = false;
                    destroyWebView();
                    DebugLog.add(MainActivity.this, DebugLog.EVENT, "RomM page unloaded while the stream plays");
                    return true;
                }
                if (recycleState != null) { // we ended it ourselves (after a game): carry on where we were
                    Bundle st = recycleState;
                    recycleState = null;
                    DebugLog.add(MainActivity.this, DebugLog.EVENT, "Page process restarted after a game");
                    rebuildWith(st.isEmpty() ? null : st, currentUrl.isEmpty() ? base : currentUrl);
                    return true;
                }
                // The page's renderer crashed (often memory on small TVs): rebuild and reload.
                DebugLog.add(MainActivity.this, DebugLog.CRASH, "The page crashed" + (detail.didCrash() ? "" : " (closed for memory)")
                        + " on " + currentUrl + "; reloaded");
                destroyWebView();
                buildWebView();
                web.loadUrl(base);
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) { callback.onCustomViewHidden(); return; }
                customView = view;
                customViewCallback = callback;
                root.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                web.setVisibility(View.GONE);
                hideSystemUi();
                nobodyNote(); // over the full-screen game
            }

            @Override
            public void onHideCustomView() {
                leaveFullscreen();
            }

            /** Page errors (and, in debug mode, Yosemite Arcade's own event lines) go to the on-TV log. */
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                String msg = m.message();
                // RomM logs a 401 on every signed-out page load: expected, not a problem
                boolean expected = msg != null && (msg.contains("status code 401")
                        // RomM's page animation, cancelled because the native player is in front: harmless
                        || msg.contains("Transition was aborted because of invalid state"));
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR && !expected) {
                    // the file and line only: no host, and no query (a stream page's address carries its room token)
                    String src = m.sourceId() == null ? "" : m.sourceId().replaceFirst("^https?://[^/]+", "").replaceFirst("[?#].*", "");
                    DebugLog.add(MainActivity.this, DebugLog.ERROR, msg + (src.isEmpty() ? "" : "   [" + src + ":" + m.lineNumber() + "]"));
                } else if (msg != null && msg.startsWith("[arcade] ")) {
                    DebugLog.add(MainActivity.this, DebugLog.EVENT, msg.substring(9));
                }
                return false;
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                List<String> ok = new ArrayList<>();
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)) ok.add(r);
                }
                if (ok.isEmpty()) request.deny();
                else request.grant(ok.toArray(new String[0]));
            }
        });

        installBridge();
        installTvLayer();
        installIsolation();
        root.addView(web, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.requestFocus();
    }

    /** An emulator core from the app's copy, when the page asking is on this server (null: the web view loads it). */
    private WebResourceResponse core(WebResourceRequest req, boolean toServer) {
        Store.Server s = server;
        Uri page = Uri.parse(currentUrl);
        if (s == null || cores == null || page.getHost() == null || !(sameHost(page, s.local) || sameHost(page, s.remote))) return null;
        CoreCache.Hit h = cores.get(req.getUrl().toString(), toServer);
        if (h == null) return null;
        Map<String, String> rh = req.getRequestHeaders();
        String origin = rh == null ? null : rh.get("Origin") != null ? rh.get("Origin") : rh.get("origin");
        String file = req.getUrl().getLastPathSegment();
        DebugLog.add(this, DebugLog.EVENT, "Emulator core " + file + (h.fromCopy ? ": the kept copy" : ": fetched, kept once whole"));
        return new WebResourceResponse(h.mime, null, 200, "OK", CoreCache.headers(h, origin), h.body);
    }

    /** Controller shim in every frame + the message channel it listens on. */
    private void installBridge() {
        bridgeActive = false;
        if (!store.bridge()) return;
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            Toasts.show(this, Device.hereCap(this) + "'s WebView is too old for the controller bridge;"
                    + " using its built-in controller support.", Toasts.WARN, 3500);
            return;
        }
        Set<String> anyOrigin = Collections.singleton("*");
        WebViewCompat.addWebMessageListener(web, "ArcadeTV", anyOrigin,
                new WebViewCompat.WebMessageListener() {
                    @Override
                    public void onPostMessage(WebView view, WebMessageCompat message, Uri sourceOrigin,
                                              boolean isMainFrame, JavaScriptReplyProxy reply) {
                        if (message.getType() == WebMessageCompat.TYPE_ARRAY_BUFFER) {
                            // an in-browser game's sound, for Yosemite Arcade's own output (see PageAudio)
                            if (isMainFrame && !pageAudio.write(message.getArrayBuffer()) && web != null) {
                                web.evaluateJavascript("window.__arcadeNativeAudio&&__arcadeNativeAudio(false)", null);
                            }
                            return;
                        }
                        String m = message.getData();
                        if (m == null) return;
                        // a frame on this server (RomM's pages, its EmulatorJS player, its stream player); not a frame
                        // from elsewhere or a sign-on provider's page. Only "hello" is open to every frame: padshim
                        // needs it there for controllers, and it only gets pad snapshots back.
                        Store.Server sv = server;
                        boolean ours = sv != null && sourceOrigin != null && sourceOrigin.getHost() != null
                                && (sameHost(sourceOrigin, sv.local) || sameHost(sourceOrigin, sv.remote) || sameHost(sourceOrigin, base));
                        if (m.equals("hello")) {
                            synchronized (frames) {
                                if (!frames.contains(reply)) frames.add(reply);
                            }
                            reply.postMessage(pads.snapshotJson());
                            if (store.stats() && isStreamUrl(currentUrl)) reply.postMessage("{\"stats\":true}");
                        } else if (m.startsWith("rumble:")) {
                            if (!ours || !store.rumble()) return;
                            String[] f = m.split(":");
                            try {
                                pads.rumble(Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                                        Float.parseFloat(f[3]), Float.parseFloat(f[4]), 1f);
                            } catch (Exception ignored) { }
                        } else if (m.startsWith("stats:")) {
                            if (ours) showStats(m.substring(6));
                        } else if (m.startsWith("toobig:")) {
                            String[] f = m.split(":", 3);
                            if (isMainFrame && f.length == 3) offerStreamInstead(f[1], f[2]);
                        } else if (m.startsWith("streamui:")) {
                            if (ours) onStreamUi(m.substring(9));
                        } else if (m.startsWith("streamlink:")) {
                            String rest = m.substring(11);
                            int c = rest.indexOf(':');
                            if (c > 0 && ours) showInvite(rest.substring(0, c), rest.substring(c + 1));
                        } else if (m.startsWith("edit:")) {
                            if (isMainFrame) pageEditing = m.endsWith("1");
                        } else if (m.startsWith("sound:")) {
                            if (ours && store.sounds()) sounds.play(m.endsWith("select"));
                        }
                    }
                });
        WebViewCompat.addDocumentStartJavaScript(web, readAsset("padshim.js"), anyOrigin);
        bridgeActive = true;
    }

    /**
     * RomM's page layer (assets/tv.js), at document start on this server's
     * origins only (home and away), so it applies before RomM's first paint and
     * never touches the stream player or any other site.
     */
    private void installTvLayer() {
        tvJs = "window.__arcadeCfg={wasm32:" + (android.os.Build.SUPPORTED_64_BIT_ABIS.length == 0)
                + ",width:" + store.layoutWidth() + ",perf:" + store.perf()
                + ",sounds:" + store.sounds() + ",debug:" + store.debug()
                + ",nativeAudio:" + (store.nativeGameSound() && PageAudio.supported())
                + ",shareActivity:" + store.shareActivity()
                + (Device.touch(this) ? ",touch:true" : "") // a phone or tablet: EmulatorJS's own touch pad stays (tv.js)
                + "};\n" + tvJsTemplate;
        tvJsAtStart = false;
        Set<String> origins = new HashSet<>();
        for (String a : new String[]{server.local, server.remote, base}) {
            String o = a == null ? null : Romm.origin(a);
            if (o != null) origins.add(o);
        }
        if (!origins.isEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, tvJs, origins);
            tvJsAtStart = true;
        }
    }

    /**
     * Let this server's HTTPS addresses use multi-threading (SharedArrayBuffer),
     * which RomM's EmulatorJS needs for its threaded cores (DOSBox Pure, PPSSPP,
     * Azahar). Android WebView can't do full cross-origin isolation; since
     * WebView 156 an app may allowlist trusted origins instead, and the page
     * must still opt in with a Document-Isolation-Policy header (set on the
     * server for RomM's player pages only). Plain-http addresses can't get it:
     * browsers only allow it in secure contexts.
     */
    private void installIsolation() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                || !WebViewFeature.isFeatureSupported(WebViewFeature.CROSS_ORIGIN_ISOLATED_ALLOWLIST)) return;
        Set<String> origins = new HashSet<>();
        for (String a : new String[]{server.local, server.remote}) {
            String o = a == null ? null : Romm.origin(a);
            if (o != null && o.startsWith("https://")) origins.add(o);
        }
        try {
            androidx.webkit.Profile profile = WebViewCompat.getProfile(web);
            profile.setCrossOriginIsolatedAllowlist(origins);
        } catch (Exception ignored) { /* older WebView: threaded cores stay unavailable */ }
    }

    private void destroyWebView() {
        if (web == null) return;
        synchronized (frames) { frames.clear(); }
        stopPhoneLogin();
        root.removeView(web);
        web.stopLoading();
        web.destroy();
        web = null;
    }

    private void leaveFullscreen() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customViewCallback != null) customViewCallback.onCustomViewHidden();
        customViewCallback = null;
        web.setVisibility(View.VISIBLE);
        web.requestFocus();
        hideSystemUi();
        nobodyNote();
    }

    // ---- status + connection banner ------------------------------------------------

    private void showStatus(String text) {
        hideStatus();
        TextView t = Ui.text(this, text, 20, Ui.MUTED);
        t.setGravity(Gravity.CENTER);
        status = t;
        root.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
    }

    private void hideStatus() {
        if (status != null) root.removeView(status);
        status = null;
    }

    private void showBanner(String title, String detail) {
        hideBanner();
        LinearLayout card = card();
        card.addView(Ui.title(this, title));
        String where = base == null ? "" : Romm.shortForm(base);
        card.addView(Ui.text(this, where + (detail == null || detail.isEmpty() ? "" : "\n" + detail), 15, Ui.MUTED));
        View spacer = new View(this);
        card.addView(spacer, new LinearLayout.LayoutParams(1, Ui.dp(this, 16)));
        TextView retry = Ui.button(this, "Try again", v -> connect());
        card.addView(retry);
        final String other = base != null && base.equals(server.local) ? server.remote
                : (base != null && base.equals(server.remote) ? server.local : null);
        if (other != null) {
            String label = other.equals(server.local) ? "Use the home address" : "Use the away address";
            card.addView(Ui.button(this, label + "  (" + Romm.shortForm(other) + ")", v -> connect(other)));
        }
        card.addView(Ui.button(this, "Servers", v -> startActivity(new Intent(this, ServersActivity.class))));
        card.addView(Ui.button(this, "Yosemite Arcade home", v -> goHome()));
        banner = card;
        root.addView(card, new FrameLayout.LayoutParams(Ui.dp(this, 560), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        retry.requestFocus();
        nobodyNote();
    }

    private void hideBanner() {
        if (banner != null) root.removeView(banner);
        banner = null;
        if (web != null && customView == null) web.requestFocus();
        nobodyNote();
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(Ui.dp(this, 28), Ui.dp(this, 24), Ui.dp(this, 28), Ui.dp(this, 20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Look.CARD_96);
        bg.setCornerRadius(Ui.dp(this, 18));
        bg.setStroke(Math.max(1, Look.px(this, 1)), Look.KEY);
        c.setBackground(bg);
        return c;
    }

    // ---- updates ------------------------------------------------------------------

    private void maybeCheckForUpdates() { Updates.autoCheck(this); } // the library shows what it finds

    private final PageAudio pageAudio = new PageAudio();

    // ---- phones as controllers for in-browser games: PagePhones ----------------------------------

    private PagePhones phones;

    private PagePhones phones() {
        if (phones == null) phones = new PagePhones(this, pads, new PagePhones.Host() {
            @Override public String gameUrl() { return isPlayerUrl(currentUrl) ? currentUrl : ""; }
            @Override public void notice(String text) { Overlays.notice(MainActivity.this, root, text); }
            @Override public void playersChanged() { refreshMenuPeople(); }
        });
        return phones;
    }

    private void stopPhoneHub() { if (phones != null) phones.stop(); }

    // ---- controller bridge -----------------------------------------------------------

    @Override
    public void onPadState(String json) {
        synchronized (frames) {
            for (JavaScriptReplyProxy f : frames) {
                try { f.postMessage(json); } catch (Exception ignored) { /* frame went away */ }
            }
        }
    }

    @Override
    public void onChord(PadBridge.Chord chord) {
        main.post(() -> {
            boolean inGame = isGameUrl(currentUrl);
            switch (chord) {
                case SETTINGS:
                    if (menuOpen()) closeAll();
                    else if (inGame) openGameMenu();
                    else openSettings();
                    break;
                case SELECT_HOLD:
                case BOTH_STICKS:
                    if (menuOpen()) closeAll();
                    else if (inGame) openGameMenu();
                    else openQuickMenu();
                    break;
                case LEFT_STICK:
                    if (inGame) break; // L3 belongs to the game
                    if (menuOpen()) closePanel(); else openQuickMenu();
                    break;
                case RIGHT_STICK:
                    if (inGame) break;
                    if (menuOpen()) closePanel(); else openQuickSettings();
                    break;
            }
        });
    }

    @Override
    public void onPlayerJoined(int slot, String name, boolean rejoined) {
        main.post(() -> {
            Overlays.notice(this, root, "Player " + (slot + 1) + (rejoined ? " is back" : " joined") + "  ·  " + name);
            showBadge(4000);
            // waiting in "Add player" for a controller: it's in, back to the game
            PlayMenu.Panel top = gameMenu == null ? null : gameMenu.top();
            if (top != null && top.title != null && top.title.startsWith("Add ")) closeAll();
            else refreshMenuPeople();
        });
    }

    @Override
    public void onPlayerLeft(int slot, String name) {
        main.post(() -> {
            Overlays.notice(this, root, "Player " + (slot + 1) + " disconnected  ·  their spot is kept");
            showBadge(4000);
            refreshMenuPeople();
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // An in-browser game in full screen: the full-screen view would take Back to leave full
        // screen. On a TV the game stays full screen and Back opens its game menu.
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && customView != null && !menuOpen()
                && isPlayerUrl(currentUrl)) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) openGameMenu();
            return true;
        }
        boolean fromPad = PadBridge.isFromController(e.getDevice(), e.getSource());
        if (menuOpen()) UiSounds.key(this, getWindow(), e); // Yosemite Arcade's menus over the website / an in-browser game
        if (fromPad && pageEditing && e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_A && !menuOpen() && banner == null
                && web != null && customView == null) {
            // A on a text field in RomM (sign-in...): press it like the remote's OK, which
            // opens the TV keyboard (RomM's own A is a click(), which doesn't)
            if (e.getRepeatCount() == 0) {
                web.requestFocus();
                web.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(),
                        KeyEvent.KEYCODE_DPAD_CENTER, 0));
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                            getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(web, 0);
                }
            }
            return true;
        }
        if (fromPad && bridgeActive && banner == null) {
            pads.setSuspended(menuOpen());
            if (pads.onKey(e)) return true; // controller input goes to the pages through the bridge only
        }
        if (fromPad && (menuOpen() || banner != null || !bridgeActive) && padDrivesMenu(e)) return true;
        if (!menuOpen() && banner == null && isRemoteOk(e) && handleRemoteOk(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    /** In the app's own menus, A presses and B goes back; the D-pad and sticks move focus natively. */
    private boolean padDrivesMenu(KeyEvent e) {
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_BUTTON_A && k != KeyEvent.KEYCODE_BUTTON_B) return false;
        if (!menuOpen() && banner == null) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) {
            if (k == KeyEvent.KEYCODE_BUTTON_A) {
                Ui.press(getCurrentFocus());
            } else if (menuOpen()) {
                closePanel();
            }
        }
        return true;
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (bridgeActive && banner == null && PadBridge.isFromController(e.getDevice(), e.getSource())) {
            pads.setSuspended(menuOpen());
            if (pads.onMotion(e)) return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    // ---- TV menus ---------------------------------------------------------------------

    private Overlays.Panel newPanel(String title, String subtitle, int gravity) {
        closeAll();
        Overlays.Panel p = new Overlays.Panel(this, root, title, subtitle, gravity);
        p.onClose = () -> { if (panel == p) panel = null; menuClosed(); };
        panel = p;
        menuOpening();
        return p;
    }

    /** A menu (a panel or the game menu) opens over the page. */
    private void menuOpening() {
        // A page can hold on to focus (the stream viewer keeps its own keyboard field focused), and
        // then the remote never reached the menu. While a menu is open the page can't have focus.
        if (web != null) { web.clearFocus(); web.setFocusable(false); }
        if (menuHint != null) menuHint.setVisibility(View.GONE);
        pads.setSuspended(true);
        // the game menu shows who plays in its own header: the badge there only for controllers (battery), never
        // a bare "No controllers connected" over the game (not on the board)
        boolean anyPad = false;
        for (String n : pads.playerNames()) if (n != null) anyPad = true;
        if (gameMenu == null || anyPad) showBadge(0);
        nobodyNote();
    }

    /** The menu closed: the page gets focus back, a paused game runs on, and waiting rebuilds happen. */
    private void menuClosed() {
        if (web != null) { web.setFocusable(true); web.setFocusableInTouchMode(true); }
        pads.setSuspended(false);
        main.removeCallbacks(hideBadge);
        main.postDelayed(hideBadge, 300);
        if (isPlayerUrl(currentUrl) && web != null) web.evaluateJavascript("window.__arcadeGamePause&&__arcadeGamePause(false)", null);
        if (recycleDue && !isGameUrl(currentUrl)) main.post(recycle);
        else if (pendingRebuild && !isGameUrl(currentUrl)) rebuildKeepingPage();
        else if (web != null && customView == null) web.requestFocus();
        if (isStreamUrl(currentUrl) && web != null) {
            web.evaluateJavascript("(function(){var f=document.querySelector('.r-v2-stage__frame');if(f)f.focus();})()", null);
        }
        nobodyNote();
    }

    /** Back / B: the game menu's panel on top closes first; anything else closes. */
    private void closePanel() {
        if (gameMenu != null) { if (!gameMenu.back()) gameMenu.close(); return; }
        if (panel != null) panel.close();
    }

    /** Closes every menu at once. */
    private void closeAll() {
        if (gameMenu != null) gameMenu.close();
        if (panel != null) panel.close();
    }

    /**
     * L3 or hold Back: only what RomM itself can't do. Searching, random picks and
     * lists are RomM's own (Search tab, home page), so they aren't repeated here.
     */
    private void openQuickMenu() {
        if (web == null) return;
        Overlays.Panel p = newPanel("Yosemite Arcade", "B or Back closes", Gravity.START);
        p.button("⌂  Yosemite Arcade library", () -> { closePanel(); goHome(); });
        p.button("Yosemite Arcade settings", () -> { closePanel(); goSettings(); });
        p.button("Quick settings  ›", this::openQuickSettings);
        p.button("Players & controllers", () -> { closePanel(); startActivity(new Intent(this, PlayersActivity.class)); });
        p.show();
    }

    /** R3: the few settings you change while browsing. Everything else is on the Yosemite Arcade home screen. */
    private void openQuickSettings() {
        Overlays.Panel p = newPanel("Quick settings", "B or Back closes", Gravity.END);
        p.choice("Layout", Store.layoutNames(this), Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2), i -> {
            store.setLayoutWidth(Store.LAYOUTS[i]);
            pendingRebuild = true;
        });
        p.toggle("Performance mode", store.perf(), on -> { store.setPerf(on); pendingRebuild = true; });
        p.note("Layout and performance apply when this closes" + (isGameUrl(currentUrl) ? " and the game ends." : "."));
        p.button("All settings", () -> { closePanel(); goSettings(); });
        p.show();
    }

    /**
     * L3 + R3 or hold Back during a game (and plain Back in an in-browser game): the game menu (board TvGameMenu),
     * a sidebar over the game with panels beside it (MenuPhones, Picture & sound). In-browser games: EmulatorJS's
     * own controls (RomM's Save and quit), the game paused while this is open. RomM's stream player: its toolbar.
     */
    private void openGameMenu() {
        if (web == null) return;
        if (ejsMenuOpen && isPlayerUrl(currentUrl)) { // EmulatorJS's own menu is up: Back (or the chord) closes it first
            ejsMenuOpen = false;
            web.evaluateJavascript("(function(){var b=" + EMU_MENU_JS + ";if(!b)return 'none';b.click();return 'done';})()", r -> {
                if (r != null && r.contains("none")) openGameMenu(); // gone already: the game menu as usual
            });
            return;
        }
        ejsMenuOpen = false;
        if (isPlayerUrl(currentUrl)) web.evaluateJavascript("window.__arcadeGamePause&&__arcadeGamePause(true)", null);
        web.evaluateJavascript(MENU_CONTROLS_JS, raw -> {
            JSONObject c;
            try { c = new JSONObject(new org.json.JSONTokener(raw).nextValue().toString()); }
            catch (Exception ex) { c = new JSONObject(); }
            buildGameMenu(c);
        });
    }

    /**
     * EmulatorJS's own settings button in its menu bar (shown ones only), or null. By textContent: while its menu
     * is open the button's label is hidden, so innerText is "" and Back couldn't find the button to close it.
     */
    private static final String EMU_MENU_JS = "(function(){var l=document.querySelectorAll('.ejs_menu_bar .ejs_menu_button, .ejs_menu_bar button');"
            + "for(var i=0;i<l.length;i++){var b=l[i];var t=(b.getAttribute('aria-label')||b.title||(b.textContent||'').trim()).toLowerCase();"
            + "if(t==='settings'&&b.style.display!=='none'&&getComputedStyle(b).display!=='none')return b;}return null;})()";
    /** What the game menu can offer: tv.js's controls, plus whether EmulatorJS's own menu is there. */
    private static final String MENU_CONTROLS_JS = "(function(){var c={};try{c=JSON.parse(window.__arcadeStreamControls?__arcadeStreamControls():'{}')||{};}catch(e){}"
            + "if(" + EMU_MENU_JS + ")c.emuMenu=true;return JSON.stringify(c);})()";

    private PlayMenu gameMenu;       // the game menu (sidebar + panels), or null
    private int menuRom;             // the game the header below belongs to
    private String menuName, menuPlatform, menuSlug;
    private android.graphics.Bitmap menuCover;
    private long menuGameAt, menuSavedAt; // when this game started, when the menu last saved a state (0 = not yet)

    /** A callback with a value (java.util.function needs Android 7; the app runs from 6). */
    private interface Got<T> { void got(T value); }

    private boolean menuOpen() { return panel != null || gameMenu != null; }

    private static int romIdOf(String url) {
        String path = url == null || url.isEmpty() ? null : Uri.parse(url).getPath();
        if (path == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^/rom/(\\d+)/").matcher(path + "/");
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private void buildGameMenu(JSONObject c) {
        closeAll();
        if (web == null) return;
        final boolean player = isPlayerUrl(currentUrl);
        if (player) web.evaluateJavascript("window.__arcadeGamePause&&__arcadeGamePause(true)", null);
        final PlayMenu m = new PlayMenu(this);
        gameMenu = m;
        final int rom = romIdOf(currentUrl);
        menuHeader(m, player, rom);
        if (rom > 0 && rom != menuRom) { // the game's name, console and box art, from RomM
            final String origin = Romm.origin(currentUrl);
            new Thread(() -> {
                JSONObject o = origin == null ? null : RommApi.json(origin + "/api/roms/" + rom);
                if (o == null) return;
                String name = RommApi.str(o, "name");
                final String slug = RommApi.str(o, "platform_slug");
                String platform = RommApi.str(o, "platform_custom_name");
                if (platform.isEmpty()) platform = RommApi.str(o, "platform_display_name");
                android.graphics.Bitmap art = HomeData.image(this, origin, RommApi.str(o, "path_cover_large"), 400, 600);
                final String n = name, pl = platform;
                main.post(() -> {
                    menuRom = rom; menuName = n; menuPlatform = pl; menuSlug = slug; menuCover = art;
                    if (gameMenu == m) menuHeader(m, player, rom);
                });
            }, "arcade-menu-game").start();
        }
        menuFaces(m);
        java.util.Map<Integer, String> onPhones = phones == null ? new java.util.TreeMap<>() : phones.players();

        m.resume(this::closeAll);
        boolean emu = c.optBoolean("emuMenu");
        boolean game = c.optBoolean("save") || c.optBoolean("load") || c.optBoolean("disc") || emu;
        if (game) m.head("Game");
        if (c.optBoolean("save")) m.row(Icons.I.SAVE, "Save state", "RomM keeps it", false, LibraryUi.ROW_PLAIN,
                () -> { menuSavedAt = System.currentTimeMillis(); streamDo("save", "Saving…"); });
        if (c.optBoolean("load")) m.row(Icons.I.LOAD, "Load state", menuSavedAt > 0 ? StreamScreens.clock(menuSavedAt) : "your latest",
                false, LibraryUi.ROW_PLAIN, () -> streamDo("load", "Loading your state…"));
        if (c.optBoolean("disc")) m.row(Icons.I.DISC, "Swap disc", null, false, LibraryUi.ROW_PLAIN, () -> streamDo("disc", null));
        if (emu) m.row(Icons.I.MENU, "Emulator menu", "RomM's own", false, LibraryUi.ROW_PLAIN, this::emulatorMenu);
        boolean three = c.optBoolean("saveExit") && c.optBoolean("stop") && c.optBoolean("leave");
        if (three) m.row(Icons.I.LEAVE, "Leave this game", null, false, LibraryUi.ROW_PLAIN, () -> streamDo("leave", null));

        m.head("People");
        menuPhonesRow = !player ? null : m.row(Icons.I.PEOPLE, "Players & invites", phonesWord(onPhones.size()), true,
                LibraryUi.ROW_PLAIN, this::showPhonePlayers);
        m.row(Icons.I.PAD, "Players & controllers", null, true, LibraryUi.ROW_PLAIN,
                () -> { closeAll(); startActivity(new Intent(this, PlayersActivity.class)); });

        final JSONObject controls = c;
        boolean sound = c.optBoolean("mute") || c.optBoolean("unmute") || c.has("volume") || isStreamUrl(currentUrl);
        if (sound) {
            m.head("Picture & sound");
            m.row(Icons.I.SLIDERS, "Picture & sound", soundSummary(c), true, LibraryUi.ROW_PLAIN, () -> showGameSound(controls));
        }
        if (c.length() == 0 || (c.length() == 1 && emu)) m.note("The game's controls aren't ready yet. Try again in a moment.");

        if (c.optBoolean("saveExit")) m.whiteButton("Save and quit", () -> streamDo("saveExit", "Saving and quitting…"));
        else if (c.optBoolean("leave")) m.whiteButton("Leave this game", () -> streamDo("leave", null));
        if (c.optBoolean("stop")) m.quietDanger("Quit without saving", () -> streamDo("stop", null));
        else if (c.optBoolean("leave") && c.optBoolean("saveExit")) m.quietDanger("Leave this game", () -> streamDo("leave", null));
        m.hints("OK", "Choose", "Back", "Resume", "Hold Select", "Opens this menu in a game");
        m.onClose = () -> { if (gameMenu == m) { gameMenu = null; menuPhonesRow = null; } menuClosed(); };
        menuOpening();
        m.show(root);
    }

    /**
     * who's playing: "You" (the first controller; on a phone or tablet its touch controls), other controllers, phones
     * ("You · Sam's phone"). The TV remote is never a player: with nobody here at all a TV shows only your face, in a
     * plain colour, never player 1's.
     */
    private void menuFaces(PlayMenu m) {
        java.util.List<String> names = new java.util.ArrayList<>(), words = new java.util.ArrayList<>();
        java.util.List<Integer> colors = new java.util.ArrayList<>();
        java.util.Map<Integer, String> onPhones = phones == null ? new java.util.TreeMap<>() : phones.players();
        String me = Hangout.me() == null || Hangout.me().isEmpty() ? "You" : Hangout.me();
        boolean tv = Device.tv(this);
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            String phone = onPhones.get(s);
            boolean pad = pads.present(s), finger = !tv && s == 0 && !pad && phone == null; // EmulatorJS's touch pad
            if (!pad && phone == null && !finger) continue;
            boolean you = names.isEmpty() && phone == null;
            names.add(you ? me : phone != null ? phone : pads.name(s));
            words.add(you ? "You" : phone != null ? phone + "'s phone" : pads.name(s));
            colors.add(Look.SEATS[s % Look.SEATS.length]);
        }
        if (names.isEmpty()) { names.add(me); words.add("You"); colors.add(Look.face(me)); } // only the remote here
        m.people(names, colors, android.text.TextUtils.join(" · ", words));
    }

    private static String phonesWord(int n) { return n > 0 ? n + (n == 1 ? " phone" : " phones") : "phones"; }

    private PlayMenu.Row menuPhonesRow; // the game menu's "Players & invites" row (in-browser games on this device)

    /**
     * A phone or controller came or went while the game menu is open: its faces, the phones count, and an open
     * Players & invites panel show who is here now (they were read once, when the menu opened). Main thread.
     */
    private void refreshMenuPeople() {
        nobodyNote(); // (a controller or phone came or went, menu open or not)
        PlayMenu m = gameMenu;
        if (m == null) return;
        menuFaces(m);
        int n = phones == null ? 0 : phones.players().size();
        if (menuPhonesRow != null && menuPhonesRow.value != null) menuPhonesRow.value.setText(phonesWord(n));
        PlayMenu.Panel top = m.top();
        if (top != null && "Players & invites".equals(top.title)) { m.back(); showPhonePlayers(); }
    }

    private void menuHeader(PlayMenu m, boolean player, int rom) {
        boolean known = rom > 0 && rom == menuRom;
        String platform = known ? menuPlatform : null;
        long now = System.currentTimeMillis();
        String played = menuGameAt > 0 ? StreamScreens.joinWords(StreamScreens.duration(now - menuGameAt) + StreamScreens.partOfDay(now),
                menuSavedAt > 0 ? "saved " + StreamScreens.clock(menuSavedAt) : null) : null;
        m.header(player ? "Game on " + Device.here(this) : "Streamed in RomM's player",
                known && menuName != null && !menuName.isEmpty() ? menuName : "Game menu",
                StreamScreens.joinWords(BrowseUi.plainConsoleName(platform), player ? "EmulatorJS" : "RomM's own stream player"),
                // as drawn: "1 h 12 min tonight · saved 8:40 PM" (games on this TV also say they're paused)
                played == null ? (player ? "Paused while this menu is open" : "The game keeps running")
                        : played + (player ? " · paused" : ""));
        if (known) m.setCover(menuCover, menuName, menuSlug, menuPlatform);
    }

    private String soundSummary(JSONObject c) {
        String sound = c.optBoolean("unmute") ? "Muted" : c.has("volume") ? c.optInt("volume") + "%" : "Sound on";
        return isStreamUrl(currentUrl) ? sound + " · stats " + (store.stats() ? "on" : "off") : sound;
    }

    /** EmulatorJS's own menu (its settings: controls, shaders, core options), over the game. */
    private void emulatorMenu() {
        closeAll();
        if (web == null) return;
        web.evaluateJavascript("(function(){var b=" + EMU_MENU_JS + ";if(!b)return 'none';b.click();return 'done';})()", r -> {
            if (r != null && r.contains("none")) Overlays.notice(this, root, "The emulator's menu isn't showing right now.");
            else { ejsMenuOpen = true; Overlays.notice(this, root, "Back closes the emulator's menu"); }
        });
    }

    private boolean ejsMenuOpen; // EmulatorJS's own menu was opened from the game menu: Back closes it first

    /** Picture & sound for this game: sound on / off, volume (RomM's stream player), stream stats and its own settings. */
    private void showGameSound(JSONObject c) {
        final PlayMenu m = gameMenu;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Picture & sound", isPlayerUrl(currentUrl) ? "For this game." : "RomM's stream player.");
        if (c.has("volume")) {
            p.hints("OK", "Change", "Left Right", "Volume", "Back", "Game menu");
            final PlayMenu.Row[] vol = new PlayMenu.Row[1];
            vol[0] = p.slider(Icons.I.MUTE, "Volume", c.optInt("volume"), by -> pageVolume(by > 0 ? "volUp" : "volDown", vol[0]), null);
        }
        if (c.optBoolean("mute") || c.optBoolean("unmute")) {
            final boolean[] on = { c.optBoolean("mute") }; // a Mute button means the sound is on now
            final PlayMenu.Row[] r = new PlayMenu.Row[1];
            r[0] = p.switchRow(Icons.I.MUTE, "Sound", "On", "Off", on[0], () -> pageDo(on[0] ? "mute" : "unmute", ok -> {
                if (!ok) return;
                on[0] = !on[0];
                if (r[0].sw != null) r[0].sw.show(on[0], true);
            }));
        }
        if (isStreamUrl(currentUrl)) {
            p.head("Picture");
            final PlayMenu.Row[] st = new PlayMenu.Row[1];
            st[0] = p.switchRow(Icons.I.INFO, "Stats on screen", "On", "Off", store.stats(), () -> {
                store.setStats(!store.stats());
                applyStats();
                if (st[0].sw != null) st[0].sw.show(store.stats(), true);
            });
            p.row(Icons.I.SLIDERS, "Stream player settings", "Gaming Mode, reload, invites", true, LibraryUi.ROW_PLAIN, this::openStreamSettings);
            p.note("Yosemite Arcade's own stream player has more: Settings > Streaming.");
        }
        m.push(p);
    }

    /** Presses one of the game's controls and keeps the menu open; done(true) when it was there. */
    private void pageDo(String action, Got<Boolean> done) {
        if (web == null) return;
        web.evaluateJavascript("window.__arcadeStreamDo?__arcadeStreamDo('" + action + "'):'none'", r -> {
            boolean ok = r != null && !r.contains("none");
            if (!ok) Overlays.notice(this, root, "That isn't available in this game right now.");
            done.got(ok);
        });
    }

    private void pageVolume(String dir, PlayMenu.Row row) {
        if (web == null) return;
        web.evaluateJavascript("window.__arcadeStreamDo?__arcadeStreamDo('" + dir + "'):'none'", r -> {
            String v = r == null ? "" : r.replace("\"", "");
            if (v.equals("none")) { Overlays.notice(this, root, "Volume isn't available."); return; }
            try { PlayMenu.setLevel(row, Integer.parseInt(v.trim())); } catch (Exception ignored) { }
        });
    }

    /** Phones as controllers (board MenuPhones): the QR phones scan, who's here, done, remove a phone player. */
    private void showPhonePlayers() {
        final PlayMenu m = gameMenu;
        if (m == null) return;
        final String url = phones().start();
        PlayMenu.Panel p = m.panel("Players & invites",
                Device.tv(this) ? "Phones on the same Wi-Fi as the TV join here. People elsewhere can't join a game on this TV."
                        : "Phones on the same Wi-Fi as " + Device.here(this) + " join here. People elsewhere can't join a game in the browser.");
        if (url == null) p.note(Device.hereCap(this) + " isn't on a network phones can reach right now.");
        else p.add(m.qrCentred(Ui.qr(url, 520), (Device.tv(this) ? "Same Wi-Fi as the TV." : "Same Wi-Fi as " + Device.here(this) + ".")
                        + " Each phone gets a touch pad for this console and the next free seat.",
                () -> PlayMenu.bigQr(this, "Scan to join on a phone", url)));
        p.head("Who's here");
        java.util.Map<Integer, String> onPhones = phones().players();
        String pad = phones().padName();
        boolean youShown = false;
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            String phone = onPhones.get(s);
            int seat = Look.SEATS[s % Look.SEATS.length];
            if (phone != null) p.person(phone, seat, "player " + (s + 1) + " · phone" + (pad != null ? " · " + pad : ""));
            else if (pads.present(s)) { p.person(youShown ? Device.hereCap(this) : "You", seat, "player " + (s + 1) + " · " + pads.name(s)); youShown = true; }
            else if (s == 0 && !Device.tv(this)) { p.person("You", seat, "player 1 · touch controls"); youShown = true; } // EmulatorJS's touch pad on a phone
        }
        // the TV remote is never a player: with nobody here at all, no controller yet (and player 1 is free to add)
        if (!youShown && onPhones.isEmpty()) p.person("You", Look.face(Hangout.me() == null ? "You" : Hangout.me()), "no controller yet");
        PlayMenu.Row firstSeat = null;
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (onPhones.get(s) != null || pads.present(s) || s == 0 && !Device.tv(this)) continue;
            final int seat = s + 1;
            PlayMenu.Row r = p.row(Icons.I.PLUS, "Add player " + seat, "controller or phone", true, LibraryUi.ROW_PLAIN,
                    () -> addPlayer(seat, url));
            if (firstSeat == null) firstSeat = r;
        }
        PlayMenu.Row done = p.row(Icons.I.PLAY, "Done, back to the game", null, false, LibraryUi.ROW_PLAIN, this::closeAll);
        if (!onPhones.isEmpty()) {
            p.row(Icons.I.PHONE, "Remove a phone player", "new code", false, LibraryUi.ROW_DANGER, () ->
                    Dlg.confirm(this, "Remove a phone player?",
                            "Every phone is dropped and gets a new code to scan. Controllers keep their seats.",
                            "Cancel", "Remove and make a new code", true, () -> {
                                phones().restart(); // (its playersChanged() draws this panel again with the new code)
                                Overlays.notice(this, root, "Phones removed · scan the new code to come back");
                                DebugLog.add(this, DebugLog.EVENT, "Phone players removed (in-browser game)");
                            }));
        }
        p.row(Icons.I.PAD, "Players & controllers", null, true, LibraryUi.ROW_PLAIN,
                () -> { closeAll(); startActivity(new Intent(this, PlayersActivity.class)); });
        p.first = firstSeat != null ? firstSeat.view : done.view; // the first empty seat, else Done
        m.push(p);
    }

    /** An empty seat in an in-browser game: a controller here or a phone on the same Wi-Fi (nobody elsewhere: no stream). */
    private void addPlayer(int seat, final String url) {
        final PlayMenu m = gameMenu;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Add player " + seat, "Turn a controller on and press any button: it takes the first "
                + "free seat and this menu closes. Or scan with a phone on " + (Device.tv(this) ? "the TV's Wi-Fi." : "the same Wi-Fi."));
        p.hints("Back", "Players & invites");
        if (url != null) p.add(m.qrCentred(Ui.qr(url, 520), "A phone on the same Wi-Fi gets a touch pad for this console.",
                () -> PlayMenu.bigQr(this, "Scan to join on a phone", url)));
        final boolean here = Pairing.here(this);
        p.note(here ? "A controller " + Device.here(this) + " hasn't met yet needs pairing first. You stay in the game."
                : "A controller " + Device.here(this) + " hasn't met yet needs pairing first, in "
                + (Device.tv(this) ? "the TV's" : "its") + " Bluetooth settings.");
        // (as in a stream's menu, StreamParty.waitForController; an in-browser game is not closed by leaving the screen)
        p.row(Icons.I.PAD, "Pair a new controller", here ? null : "opens settings", false, LibraryUi.ROW_PLAIN, () ->
                Pairing.start(this, () -> {
                    if (!Pairing.systemScreen(this)) Overlays.notice(this, root, Device.hereCap(this) + " has no Bluetooth settings screen");
                }));
        // the first focus, not Pair: a new controller's first press must not start a search
        p.first = p.row(Icons.I.PLAY, "Back to the game", null, false, LibraryUi.ROW_PLAIN, this::closeAll).view;
        m.push(p);
    }

    /**
     * An in-browser game this TV can't run (32-bit web view, core too big): say so straight away
     * instead of a frozen loading screen, and offer the server's stream of the same game.
     */
    private void offerStreamInstead(String system, String playerPath) {
        java.util.regex.Matcher m = PLAYER_PATH.matcher(playerPath);
        if (!m.matches() || web == null) return;
        final String game = "/rom/" + m.group(1);
        DebugLog.add(this, DebugLog.EVENT, system + " can't run in this TV's browser (32-bit): offered streaming");
        // within RomM (its router): a full page load from the player page brings up "Leave this page?"
        final Got<String> go = path -> { if (web != null) web.evaluateJavascript(
                "(function(){var r=document.querySelector('#app').__vue_app__.config.globalProperties.$router;"
                + "r.replace('" + path + "');})()", null); };
        Ui.dialog(this, system + " games stream on " + Device.here(this))
                .setMessage(Device.hereCap(this) + " runs 32-bit apps, and " + system + " needs more memory than its web browser can give a "
                        + "game, so it can't play in the browser here. Your server can stream it instead: the game runs "
                        + "on the server and plays smoothly " + (Device.tv(this) ? "on the TV." : "here."))
                .setPositiveButton("Stream it", (d, w) -> go.got(game + "/stream"))
                .setNegativeButton("Back to the game", (d, w) -> go.got(game))
                .setOnCancelListener(d -> go.got(game))
                .show();
    }

    // ---- the stream player's own settings (volume, mute, Gaming Mode, invites...) --------------
    // Its settings bar is made for a mouse; padshim.js in the player's frame reads and presses it.

    private Overlays.Panel streamPanel;
    private TextView streamStatus, streamMute;
    private boolean streamUiWaiting;

    private void openStreamSettings() {
        streamUiWaiting = true;
        broadcast("{\"streamUi\":\"get\"}");
        main.postDelayed(() -> {
            if (!streamUiWaiting) return;
            streamUiWaiting = false;
            Overlays.Panel p = newPanel("Stream settings", "B or Back resumes", Gravity.CENTER);
            p.note("The stream player isn't showing its settings yet. Try again in a moment.");
            p.button("Back to the game menu", this::openGameMenu);
            p.show();
        }, 1500);
    }

    private void onStreamUi(String json) {
        JSONObject s;
        try { s = new JSONObject(json); } catch (Exception e) { return; }
        String status = "Volume " + s.optInt("volume") + "%" + (s.optBoolean("muted") ? "   ·   muted" : "");
        if (streamUiWaiting) {
            streamUiWaiting = false;
            buildStreamSettings(s, status);
        } else if (panel != null && panel == streamPanel) {
            if (streamStatus != null) streamStatus.setText(status);
            if (streamMute != null) streamMute.setText(s.optBoolean("muted") ? "Unmute" : "Mute");
        }
    }

    private void buildStreamSettings(JSONObject s, String status) {
        Overlays.Panel p = newPanel("Stream settings", "The stream player's own settings · B resumes", Gravity.CENTER);
        p.note(status);
        streamStatus = (TextView) p.list.getChildAt(p.list.getChildCount() - 1);
        streamStatus.setTextSize(17);
        streamStatus.setTextColor(Ui.TEXT);
        p.button("Volume up", () -> broadcast("{\"streamUi\":\"volUp\"}"));
        p.button("Volume down", () -> broadcast("{\"streamUi\":\"volDown\"}"));
        p.button(s.optBoolean("muted") ? "Unmute" : "Mute", () -> broadcast("{\"streamUi\":\"mute\"}"));
        streamMute = (TextView) p.list.getChildAt(p.list.getChildCount() - 1);
        if (s.optBoolean("gaming")) p.button("Gaming Mode on / off", () -> broadcast("{\"streamUi\":\"gaming\"}"));
        if (s.optBoolean("emulator")) p.button("Emulator menu  (closes this)", () -> {
            closePanel();
            broadcast("{\"streamUi\":\"emulator\"}");
        });
        if (s.optBoolean("reload")) p.button("Reload the stream", () -> {
            closePanel();
            broadcast("{\"streamUi\":\"reload\"}");
        });
        if (s.optBoolean("invite")) {
            p.button("Invite a player  (QR code)", () -> broadcast("{\"streamUi\":\"invitePlayer\"}"));
            p.button("Invite someone to watch  (QR code)", () -> broadcast("{\"streamUi\":\"inviteViewer\"}"));
        }
        p.button("Back to the game menu", this::openGameMenu);
        streamPanel = p;
        p.show();
    }

    /** An invite link from the stream player, as a QR code to scan with a phone. */
    private void showInvite(String permission, String link) {
        boolean player = "participant".equals(permission);
        Overlays.Panel p = newPanel(player ? "Invite a player" : "Invite someone to watch",
                "Scan with a phone · B resumes", Gravity.CENTER);
        android.widget.ImageView qr = new android.widget.ImageView(this);
        qr.setImageBitmap(Ui.qr(link, 600));
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(Ui.dp(this, 220), Ui.dp(this, 220));
        ql.gravity = Gravity.CENTER_HORIZONTAL;
        ql.bottomMargin = Ui.dp(this, 10);
        p.list.addView(qr, ql);
        p.note((player ? "They join this game with their own controls (on a phone or computer)."
                : "They can watch this game live but can't play.") + "\n" + link.replaceFirst("^https?://", ""));
        p.button("Back to stream settings", this::openStreamSettings);
        p.button("Resume the game", this::closePanel);
        p.show();
    }

    private void streamDo(String action, String message) {
        closeAll();
        if (web == null) return;
        web.evaluateJavascript("window.__arcadeStreamDo?__arcadeStreamDo('" + action + "'):'none'", r -> {
            if (r != null && r.contains("none")) Overlays.notice(this, root, "That isn't available in this game right now.");
            else if (message != null) Overlays.notice(this, root, message);
        });
    }

    /**
     * In-browser games (EmulatorJS) run in the page's process, and on 32-bit TVs its WebAssembly
     * memory runs out after a dozen or so games ("Out of memory"; a fresh start plays fine). So
     * after each game, restart that process: the history is kept (Back works as before), RomM
     * reloads on the game's page, and the next game starts with all the memory there is.
     */
    private long gameLeftAt; // when the last in-browser game ended

    private void recyclePageProcess() {
        // RomM sends your play time with a keepalive request as you leave the game: never cut it off
        long wait = gameLeftAt + 4000 - android.os.SystemClock.uptimeMillis();
        if (wait > 0) { main.removeCallbacks(recycle); main.postDelayed(recycle, wait); return; }
        main.removeCallbacks(recycle);
        if (!recycleDue || web == null || menuOpen() || isGameUrl(currentUrl)) return; // retried when it's safe
        recycleDue = false;
        // only after a game really ran (not after a look at RomM's launch screen)
        web.evaluateJavascript("window.__arcadeTakeGameRan?__arcadeTakeGameRan():true", r -> {
            if ("true".equals(r) && web != null && !menuOpen() && !isGameUrl(currentUrl)) restartPageProcess();
            else if (pendingRebuild && web != null && !menuOpen() && !isGameUrl(currentUrl)) rebuildKeepingPage();
        });
    }

    private void restartPageProcess() {
        Bundle st = new Bundle();
        if (web.saveState(st) == null) st.clear();
        if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_WEB_VIEW_RENDERER)
                && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_TERMINATE)) {
            WebViewRenderProcess rp = WebViewCompat.getWebViewRenderProcess(web);
            recycleState = st;
            if (rp != null && rp.terminate()) return; // onRenderProcessGone builds the new view
            recycleState = null;
        }
        // Older WebView: a new view still lets the old page's memory go
        rebuildWith(st.isEmpty() ? null : st, currentUrl);
    }

    /** A fresh WebView with the current settings, restoring a saved history (or loading url). */
    private void rebuildWith(Bundle state, String url) {
        pendingRebuild = false;
        destroyWebView();
        buildWebView();
        builtRevision = store.revision();
        if (state == null || web.restoreState(state) == null) web.loadUrl(url);
    }

    /** Apply settings that need a fresh WebView, keeping the current page. */
    private void rebuildKeepingPage() {
        pendingRebuild = false;
        String url = currentUrl.isEmpty() ? base : currentUrl;
        // RomM's player page can't be reloaded on its own (it loses the chosen core): use the game's page
        java.util.regex.Matcher m = PLAYER_PATH.matcher(Uri.parse(url).getPath() == null ? "" : Uri.parse(url).getPath());
        if (m.matches()) url = Romm.origin(url) + "/rom/" + m.group(1);
        destroyWebView();
        buildWebView();
        builtRevision = store.revision();
        web.loadUrl(url);
        Overlays.notice(this, root, "Settings applied");
    }

    // ---- in-browser games need WebGL ------------------------------------------------------

    private boolean webglChecked;

    /**
     * RomM only shows Play for in-browser games when the browser has WebGL. Some TVs' WebView
     * has it switched off (GPU blocklist); then the button is simply missing. Say why, once.
     */
    private void checkWebGL() {
        webglChecked = true;
        if (web == null) return;
        web.evaluateJavascript("window.__arcadeWebGL?__arcadeWebGL():true", r -> {
            if (!"false".equals(r)) return;
            DebugLog.add(this, DebugLog.ERROR, "This TV's web view has no WebGL: RomM hides Play for in-browser games");
            Ui.dialog(this, "In-browser games aren't available on " + Device.here(this))
                    .setMessage((Device.tv(this) ? "RomM's Play button needs 3D graphics (WebGL) in the TV's web view, and this TV's "
                            : "RomM's Play button needs 3D graphics (WebGL) in the web view, and " + Device.here(this) + "'s ")
                            + "web view doesn't offer it. " + (DeviceCheckActivity.isFireTv(this)
                            ? "On Fire TV it updates with the system: Settings › My Fire TV › About › Check for updates. "
                            : "Updating \"Android System WebView\" in the Play Store can fix it. ")
                            + "Streaming isn't affected. Settings › Updates & about › " + Device.hereCap(this) + " shows more.")
                    .setPositiveButton("OK", null).show();
        });
    }

    // ---- "hold Back" hint ----------------------------------------------------------------

    private TextView hintKey(LibraryUi ui, String label) {
        TextView k = ui.key(label);
        ((LinearLayout.LayoutParams) k.getLayoutParams()).rightMargin = Look.px(this, 10 + 4);
        return k;
    }

    /** Top-right reminder of how to reach the Yosemite Arcade menu: when RomM opens and when you come back. */
    private void showMenuHint() {
        hintDue = false;
        if (isGameUrl(currentUrl) || menuOpen() || banner != null) return;
        if (menuHint != null) root.removeView(menuHint); // rebuilt: the controller part comes and goes
        // a phone or tablet: Back is a gesture there and can't be held, so only a controller's Hold Select is told
        // (and nothing when no controller is connected)
        final boolean finger = Device.touch(this);
        if (finger && !hasController()) { menuHint = null; return; }
        // [Hold Back] Yosemite Arcade menu · [Hold Select] on a controller, with a bar that runs out with the 7 s
        LibraryUi ui = new LibraryUi(this);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Look.px(this, 10), 0, Look.px(this, 20), 0);
        // (the board: keys 38 high with 10 after them, 4 between all the parts, 19 px text)
        if (!finger) {
            row.addView(hintKey(ui, DeviceCheckActivity.isFireTv(this) ? "Menu ☰ / Hold Back" : "Hold Back"));
            row.addView(ui.text("Yosemite Arcade menu", 19, Look.TEXT, 400));
        }
        if (hasController()) {
            if (!finger) {
                TextView dot = ui.text("·", 19, Look.FAINT, 400);
                dot.setPadding(Look.px(this, 12 + 4), 0, Look.px(this, 12 + 4), 0);
                row.addView(dot);
            }
            row.addView(hintKey(ui, "Hold Select"));
            row.addView(ui.text(finger ? "on a controller: Yosemite Arcade menu" : "on a controller", 19, Look.TEXT, 400));
        }
        menuHint = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Look.CARD_92);
        bg.setCornerRadius(Look.px(this, 16));
        bg.setStroke(Math.max(1, Look.px(this, 1)), Look.KEY);
        menuHint.setBackground(bg);
        menuHint.setClipToOutline(true);
        menuHint.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Look.px(this, 56)));
        menuHintBar = new View(this);
        menuHintBar.setBackgroundColor(Look.LAVENDER);
        menuHintBar.setPivotX(0);
        menuHint.addView(menuHintBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Look.px(this, 3), Gravity.BOTTOM));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.setMargins(0, Look.px(this, 24), Look.px(this, 48), 0);
        root.addView(menuHint, lp);
        menuHintBar.setScaleX(1f);
        menuHintBar.animate().scaleX(0f).setDuration(7000).setInterpolator(new android.view.animation.LinearInterpolator()).start();
        menuHint.setVisibility(View.VISIBLE);
        menuHint.bringToFront();
        main.removeCallbacks(hideMenuHint);
        main.postDelayed(hideMenuHint, 7000);
    }

    private boolean hasController() {
        for (String n : pads.playerNames()) if (n != null) return true;
        return false;
    }

    private LinearLayout nobodyNote;

    /**
     * A TV in an in-browser game with nobody playing (no controller, no phone; the remote is no player) shows the
     * phone code in the bottom right, as a streamed game does (StreamActivity.nobodyNote): quiet, never focused, gone behind a
     * menu, the error card or a corner card (a message, an invite: the same corner) and as soon as anyone plays. Main thread.
     */
    private void nobodyNote() {
        boolean show = Device.tv(this) && root != null && isPlayerUrl(currentUrl) && !menuOpen() && banner == null
                && !hasController() // (a phone in an in-browser game is a pad here too: PadBridge.addPhone)
                && !PlayingWatch.cardsOn(this);
        if (!show) { if (nobodyNote != null) nobodyNote.setVisibility(View.GONE); return; }
        // the menu's own phone code (Players & invites), seating phones in this game as that does
        nobodyNote = Overlays.nobodyCard(this, root, root.getChildCount(), nobodyNote, phones().start());
        nobodyNote.setVisibility(View.VISIBLE);
        nobodyNote.bringToFront(); // over the full-screen game (customView)
    }

    @Override public void cornerChanged() { if (!isFinishing()) nobodyNote(); }

    /** The phone page has a new code (its 3-hour change while nobody plays): the card shows the new one. */
    private final Runnable newCode = () -> { if (!isFinishing()) nobodyNote(); };

    // ---- controller status badge ----------------------------------------------------

    /** Show who's connected; durationMs 0 = until the menu closes. */
    private void showBadge(long durationMs) {
        String[] names = pads.playerNames();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.length; i++) {
            if (names[i] == null) continue;
            if (sb.length() > 0) sb.append("     ");
            sb.append("P").append(i + 1).append("  ").append(shortName(names[i]));
            int bat = pads.battery(i);
            if (bat >= 0) sb.append("  ").append(bat).append("%");
        }
        if (sb.length() == 0) sb.append("No controllers connected");
        badge = Overlays.badge(this, root, badge, sb.toString());
        main.removeCallbacks(hideBadge);
        if (durationMs > 0) main.postDelayed(hideBadge, durationMs);
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private static String shortName(String n) {
        String s = n.replace("Wireless Controller", "").replace("Controller", "").trim();
        if (s.isEmpty()) s = n;
        return s.length() > 18 ? s.substring(0, 18) + "…" : s;
    }

    // ---- stream stats, Wi-Fi lock, background music --------------------------------------

    /** Tell every frame whether to collect stats (only matters on a stream page). */
    private void applyStats() {
        boolean on = store.stats() && isStreamUrl(currentUrl);
        broadcast("{\"stats\":" + on + "}");
        if (!on && statsView != null) { root.removeView(statsView); statsView = null; }
    }

    private void broadcast(String json) {
        synchronized (frames) {
            for (JavaScriptReplyProxy f : frames) {
                try { f.postMessage(json); } catch (Exception ignored) { }
            }
        }
    }

    private void showStats(String json) {
        if (!store.stats() || !isStreamUrl(currentUrl)) return;
        try {
            JSONObject o = new JSONObject(json);
            StringBuilder sb = new StringBuilder();
            sb.append(o.optInt("fps", 0)).append(" fps");
            if (o.has("rttMs")) sb.append("   ·   ").append(o.optInt("rttMs")).append(" ms delay");
            if (o.has("mbps")) sb.append("   ·   ").append(o.optDouble("mbps")).append(" Mbps");
            if (o.has("jitterMs")) sb.append("   ·   jitter ").append(o.optInt("jitterMs")).append(" ms");
            if (o.has("dropped")) sb.append("   ·   ").append(o.optInt("dropped")).append(" dropped");
            String res = o.optString("res", "");
            String codec = o.optString("codec", "");
            if (!codec.isEmpty() || !res.isEmpty()) sb.append("\n").append(codec.toUpperCase()).append(codec.isEmpty() ? "" : "  ").append(res);
            if (statsView == null) {
                statsView = Ui.text(this, "", 13, 0xFFE8FFE8);
                statsView.setTypeface(android.graphics.Typeface.MONOSPACE);
                statsView.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
                statsView.setBackgroundColor(0x99000000);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
                lp.setMargins(Ui.dp(this, 16), Ui.dp(this, 16), 0, 0);
                root.addView(statsView, lp);
            }
            statsView.setText(sb);
            statsView.bringToFront();
        } catch (Exception ignored) { }
    }

    /** Keep Wi-Fi in its low-latency mode while a game streams (as Steam Link does). */
    @SuppressWarnings("deprecation")
    private void updateWifiLock(boolean want) { wifiLock = Ui.wifiLowLatency(this, wifiLock, want); }

    /** Background music while browsing the website; never during a game or when the app is hidden. */
    private void startMusic(boolean userAsked) {
        music.start(store.musicUrl(), userAsked ? () -> Overlays.notice(this, root, "Background music couldn't play that address.") : null);
    }

    private void pauseMusic() { music.pause(); }

    private void stopMusic() { music.stop(); }

    // ---- remote OK: short press = RomM's normal Enter, long press = card actions -----

    private boolean isRemoteOk(KeyEvent e) {
        int k = e.getKeyCode();
        return (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)
                && web != null && customView == null && web.hasFocus()
                && !PadBridge.isFromController(e.getDevice(), e.getSource());
    }

    private boolean handleRemoteOk(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) {
                heldOk = KeyEvent.changeTimeRepeat(e, e.getEventTime(), 0);
                okLongFired = false;
                okSentToPage = false;
                main.postDelayed(okLongPress, LONG_PRESS_MS);
            }
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_UP && heldOk != null) {
            main.removeCallbacks(okLongPress);
            KeyEvent down = heldOk;
            heldOk = null;
            if (!okLongFired) {
                web.dispatchKeyEvent(down);
                web.dispatchKeyEvent(e);
            } else if (okSentToPage) {
                web.dispatchKeyEvent(e);
            }
            return true;
        }
        return false;
    }

    private void onOkLongPress() {
        if (heldOk == null || web == null) return;
        okLongFired = true;
        final KeyEvent down = heldOk;
        web.evaluateJavascript("window.__arcadeCardActions?__arcadeCardActions():'none'", r -> {
            if (r != null && r.contains("opened")) return;
            okSentToPage = true;
            if (web == null) return;
            web.dispatchKeyEvent(down);
            if (heldOk == null) web.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP));
        });
    }

    // ---- remote --------------------------------------------------------------------

    /**
     * Remote: Menu, or holding Back (Google TV remotes have no Menu button),
     * opens the in-game menu during a game and the Yosemite Arcade menu elsewhere.
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (menuOpen()) closePanel(); else openContextMenu();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_SETTINGS) { openSettings(); return true; }
        if (keyCode == KeyEvent.KEYCODE_BACK && !PadBridge.isFromController(e.getDevice(), e.getSource())) {
            if (e.getRepeatCount() == 0) { backLongPressed = false; e.startTracking(); }
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    @Override
    public boolean onKeyLongPress(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            backLongPressed = true;
            if (menuOpen()) closePanel(); else openContextMenu();
            return true;
        }
        return super.onKeyLongPress(keyCode, e);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_BACK && e.isTracking() && !e.isCanceled()
                && !PadBridge.isFromController(e.getDevice(), e.getSource())) {
            if (!backLongPressed) onBackPressed();
            backLongPressed = false;
            return true;
        }
        return super.onKeyUp(keyCode, e);
    }

    private void openContextMenu() {
        if (isGameUrl(currentUrl)) openGameMenu(); else openQuickMenu();
    }

    /**
     * Back goes through RomM, exactly like a controller's B button: Escape first
     * (closes menus and dialogs), then back. Leaving a stream page this way
     * brings up RomM's own "save and exit" prompt. Only on the home screen does
     * Back (twice) leave the app.
     */
    @Override
    public void onBackPressed() {
        if (menuOpen()) { closePanel(); return; }
        if (customView != null) {
            // an in-browser game stays full screen: Back is its game menu (Quit leaves both)
            if (isPlayerUrl(currentUrl)) openGameMenu(); else leaveFullscreen();
            return;
        }
        if (banner != null) { goHome(); return; }
        if (loginPanel != null && loginPanel.getVisibility() == View.VISIBLE) {
            loginPanel.setVisibility(View.GONE);
            return;
        }
        if (web == null) { goHome(); return; }
        // 1. Let RomM close whatever is open (menus, dialogs) with Escape, like a controller's B.
        //    In an in-browser game the emulator keeps every Escape, so Back opens the game menu
        //    (save, quit...) instead of doing nothing.
        // A page that hangs never answers: after 2 s Back offers the way out itself (once per press).
        final boolean[] answered = {false};
        if (!backWaiting) {
            backWaiting = true;
            main.postDelayed(() -> {
                backWaiting = false;
                if (!answered[0] && !isFinishing() && inFront) pageHung();
            }, 2000);
        }
        web.evaluateJavascript("window.__arcadeEscape?__arcadeEscape():'open'", result -> {
            answered[0] = true;
            if (result != null && result.contains("closed")) return;
            if (result != null && result.contains("game")) { openGameMenu(); return; }
            stepBack();
        });
    }

    /**
     * 2. Step back through RomM's pages, but never into a sign-in page (going
     *    back there looked like being signed out). 3. At RomM's home, offer to
     *    go to the Yosemite Arcade home screen.
     */
    private void stepBack() {
        if (web == null) return;
        if (elsewhere(currentUrl)) { // a single sign-on provider's page: back to RomM (its sign-in page)
            if (web.canGoBack()) web.goBack(); else if (base != null) web.loadUrl(base);
            return;
        }
        String path = Uri.parse(currentUrl).getPath();
        // a page the library opened (or its game page after an in-browser game): Back goes back to the library
        if (libraryPage != null && path != null && path.replaceAll("/+$", "").equals(libraryPage)) {
            libraryPage = null;
            goHome();
            return;
        }
        if (path == null) path = "/";
        if (isSignedOutPage(path)) { confirmLeaveRomm(false); return; }
        android.webkit.WebBackForwardList list = web.copyBackForwardList();
        int i = list.getCurrentIndex();
        // never back into a sign-in page or a game (that would start the game again)
        int steps = 1;
        while (i - steps >= 0 && isGameUrl(list.getItemAtIndex(i - steps).getUrl())) steps++;
        String prev = i - steps >= 0 ? Uri.parse(list.getItemAtIndex(i - steps).getUrl()).getPath() : null;
        if (prev != null && !isSignedOutPage(prev) && !path.equals("/")) { web.goBackOrForward(-steps); return; }
        if (!path.equals("/")) {
            // nothing safe to go back to: RomM's home
            web.evaluateJavascript("window.__arcadeGo?__arcadeGo('home'):'none'", null);
            return;
        }
        confirmLeaveRomm(true);
    }

    /** True on a page that isn't on the server's own addresses (a single sign-on provider's). */
    private boolean elsewhere(String url) {
        if (url == null || url.isEmpty() || !url.startsWith("http")) return false;
        String h = Uri.parse(url).getHost();
        if (h == null) return false;
        for (String mine : new String[]{base, server == null ? null : server.local, server == null ? null : server.remote}) {
            if (mine == null || mine.isEmpty()) continue;
            if (h.equalsIgnoreCase(Uri.parse(mine.contains("://") ? mine : "http://" + mine).getHost())) return false;
        }
        return base != null;
    }

    private boolean backWaiting;

    /** Back got no answer from the page for 2 s: it hangs (seen with in-browser games). The way out is ours. */
    private void pageHung() {
        final boolean game = isGameUrl(currentUrl);
        DebugLog.add(this, DebugLog.ERROR, "Website view: the page didn't answer Back for 2 s (" + (game ? "a game" : "a page") + ")");
        Ui.dialog(this, game ? "The game isn't answering" : "This page isn't answering")
                .setMessage(game ? "Closing it ends the game. Progress since your last save in the game may be lost."
                        : "Closing it takes you back to your library.")
                .setPositiveButton(game ? "Close the game" : "Your library", (d, w) -> {
                    libraryPage = null;
                    if (base != null) rebuildWith(null, base); // a fresh page: the hung one is gone
                    goHome();
                })
                .setNegativeButton("Keep waiting", null)
                .show();
    }

    private static boolean isSignedOutPage(String path) {
        return path.startsWith("/login") || path.startsWith("/setup") || path.startsWith("/register")
                || path.startsWith("/reset-password");
    }

    /** signedIn: false on RomM's sign-in pages (nothing is signed in there to stay so). */
    private void confirmLeaveRomm(boolean signedIn) {
        Ui.dialog(this, "Back to your library?")
                .setMessage(signedIn ? "The RomM website stays open and signed in." : "The RomM website stays open.")
                .setPositiveButton("Your library", (d, w) -> goHome())
                .setNegativeButton("Stay in RomM", null)
                .show();
    }

    // ---- stream sessions ---------------------------------------------------------------

    private static boolean isStreamUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        String path = Uri.parse(url).getPath();
        return path != null && STREAM_PATH.matcher(path).matches();
    }

    /** RomM's in-browser player (EmulatorJS / js-dos): the game runs on the TV. */
    private static boolean isPlayerUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        String path = Uri.parse(url).getPath();
        return path != null && PLAYER_PATH.matcher(path).matches();
    }

    /** Any game: streamed from the server or played in the browser. */
    private static boolean isGameUrl(String url) {
        return isStreamUrl(url) || isPlayerUrl(url);
    }

    /**
     * A stream in Yosemite Arcade's own player. RomM's stream page hasn't claimed anything yet (it waits
     * for its "Stream on ..." button), so the page goes back to the game and StreamActivity runs the
     * session through RomM's API. At home the player reaches the https name straight on the NAS.
     */
    private int nativeRom = -1;
    private long nativeAt;

    private void startNativeStream(int rom) {
        // the WebView reports one page change more than once (history update + load events): start once
        long now = android.os.SystemClock.uptimeMillis();
        boolean again = rom == nativeRom && now - nativeAt < 5000;
        nativeRom = rom;
        if (!again) nativeAt = now; // (a repeat doesn't start the 5 s anew)
        if (web != null) web.evaluateJavascript("(function(){var r=document.querySelector('#app').__vue_app__"
                + ".config.globalProperties.$router;r.replace('/rom/" + rom + "');})()", null);
        if (again) return;
        Intent stream = Library.streamIntent(this, server, rom, Romm.origin(currentUrl));
        DebugLog.add(this, DebugLog.EVENT, "Stream in Yosemite Arcade's player: game " + rom
                + (stream.getStringExtra(StreamActivity.EXTRA_DIRECT) != null ? " (home route)" : ""));
        startActivity(stream);
        main.removeCallbacks(parkPage);
        main.postDelayed(parkPage, 1500); // once RomM is back on the game page
    }

    // ---- the RomM page steps aside while a native stream plays ------------------------------
    // Its web view runs in a separate process that keeps ~90-160 MB while hidden; on a 4 GB TV that's
    // memory the stream and the TV's own apps want. Its history is saved, the view destroyed (which
    // ends the process), and rebuilt from the saved history when you come back.

    private Bundle parkedState;
    private String parkedUrl;
    private boolean parking;
    private final Runnable parkPage = this::parkPage;

    private void parkPage() {
        if (web == null || hasWindowFocus() || currentUrl.isEmpty()) return;
        if (isGameUrl(currentUrl)) { main.postDelayed(parkPage, 1000); return; } // RomM still leaving the stream route
        Bundle st = new Bundle();
        if (web.saveState(st) == null) st.clear();
        parkedState = st.isEmpty() ? null : st;
        parkedUrl = currentUrl;
        CookieManager.getInstance().flush();
        // The page process outlives its last web view: end it (onRenderProcessGone then drops the view)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_WEB_VIEW_RENDERER)
                && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_TERMINATE)) {
            WebViewRenderProcess rp = WebViewCompat.getWebViewRenderProcess(web);
            parking = true;
            if (rp != null && rp.terminate()) return;
            parking = false;
        }
        destroyWebView();
        DebugLog.add(this, DebugLog.EVENT, "RomM page unloaded while the stream plays (view only)");
    }

    private void unparkPage() {
        Bundle st = parkedState;
        String url = parkedUrl;
        parkedState = null;
        parkedUrl = null;
        rebuildWith(st, url);
    }

    /** Ask RomM's stream page to save and release the session, then go home. */
    private void endStream() {
        if (web == null || !isStreamUrl(currentUrl)) return;
        web.onResume();
        web.evaluateJavascript("window.__arcadeEndStream?__arcadeEndStream():'none'", r -> {
            if (web == null) return;
            web.loadUrl(base);
            web.onPause();
        });
    }

    // ---- URL tracking + phone sign-in ------------------------------------------------------

    private void onUrlChanged(String reported) {
        // The WebView's own current address, not the one the callback carries: onPageFinished
        // can arrive late with the address the page *started* on (e.g. the sign-in page after
        // you already signed in), which brought the phone sign-in panel back on later pages.
        String url = web != null && web.getUrl() != null ? web.getUrl() : reported;
        String previous = currentUrl;
        boolean wasStream = isStreamUrl(currentUrl), wasGame = isGameUrl(currentUrl);
        if (store.debug() && url != null && !url.equals(currentUrl)) {
            DebugLog.add(this, DebugLog.PAGE, url.replaceFirst("^https?://[^/]+", ""));
        }
        currentUrl = url == null ? "" : url;
        nobodyNote(); // a player page opened or closed
        boolean inStream = isStreamUrl(currentUrl), inGame = isGameUrl(currentUrl);
        if (inGame && !wasGame) { menuGameAt = System.currentTimeMillis(); menuSavedAt = 0; } // the game menu's "12 min tonight"
        // phones already waiting on the app's phone page take their seats as the game starts
        if (inGame && !wasGame && Phones.running()) main.postDelayed(() -> { if (isPlayerUrl(currentUrl)) phones().start(); }, 1500);
        if (inStream != wasStream) {
            applyStats();
            updateWifiLock(inStream);
        }
        boolean backToApp = false;
        // RomM's player sent us to its sign-in page (a TV signed in with a code has no website sign-in yet): the game
        // never ran, so it hasn't ended. Stay for the sign-in; RomM goes on to the game after it (?next=).
        String nowPath = Uri.parse(currentUrl).getPath();
        boolean toSignIn = isPlayerUrl(previous) && !inGame && nowPath != null && isSignedOutPage(nowPath);
        if (toSignIn) {
            DebugLog.add(this, DebugLog.EVENT, "In-browser game: RomM's website asks to sign in first");
            Overlays.notice(this, root, "Games that run on " + Device.here(this) + " use RomM's website: sign in to it once");
        }
        if (isPlayerUrl(previous) && !inGame && !toSignIn && libraryGame > 0) {
            // The game Yosemite Arcade started ended (wherever RomM went next): Yosemite Arcade's own game page again, and
            // this web screen leaves the back stack a few seconds later (RomM first sends its play time).
            int rom = libraryGame;
            libraryGame = 0;
            libraryPage = null;
            backToApp = true;
            startActivity(new Intent(this, GameActivity.class).putExtra(GameActivity.EXTRA_ROM, rom)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            main.removeCallbacks(leaveStack);
            main.postDelayed(leaveStack, 5000);
        }
        if (isPlayerUrl(previous) && !inGame && !toSignIn) { // an in-browser game ended
            stopPhoneHub();
            String sound = pageAudio.summary();
            if (sound != null) DebugLog.add(this, DebugLog.EVENT, "In-browser game: " + sound);
            pageAudio.close();
            gameLeftAt = android.os.SystemClock.uptimeMillis();
            if (!backToApp) { // staying on RomM's pages: give the page process back its memory (closing does that too)
                recycleDue = true;
                main.removeCallbacks(recycle);
                main.postDelayed(recycle, 4000); // let RomM finish its own calls on the way out (play time)
            }
        }
        if (inGame != wasGame) {
            if (inGame) pauseMusic(); else startMusic(false);
            if (!inGame && recycleDue) return; // the restart applies pending settings too
            if (!inGame && pendingRebuild && !menuOpen()) { main.post(this::rebuildKeepingPage); return; }
        }
        Uri u = Uri.parse(currentUrl);
        boolean ours = u.getHost() != null && (sameHost(u, server.local) || sameHost(u, server.remote));
        String path = u.getPath() == null ? "/" : u.getPath();
        String prevPath = previous.isEmpty() ? null : Uri.parse(previous).getPath();
        java.util.regex.Matcher gs = GAME_STREAM_PATH.matcher(path);
        if (ours && gs.matches()) { // a streamed game is always played by the app's own player (StreamActivity)
            startNativeStream(Integer.parseInt(gs.group(1)));
            return;
        }
        if (ours && prevPath != null && isSignedOutPage(prevPath) && !isSignedOutPage(path)) {
            // just signed in: the sign-in page must not stay in the history (Back, or a controller's
            // B, stepped back into it and looked like being signed out); share the sign-in with the
            // other address
            main.postDelayed(() -> { if (web != null) web.clearHistory(); }, 800);
            shareSignIn(currentUrl, otherAddress(currentUrl));
        }
        if (ours && !isSignedOutPage(path)) shareSignIn(currentUrl, otherAddress(currentUrl));
        if (ours && !webglChecked && path.matches("^/rom/\\d+/?$")) checkWebGL();
        // Streams at home: RomM's stream viewer (/streaming/…) is only served on the away address,
        // and it only runs on an https page. On a plain-http home address it showed "page not
        // found". So a stream opens RomM's stream page on the away address (signed in: shared
        // above), before the stream starts; when it ends, back to the home address.
        String awayOrigin = server.remote == null ? null : Romm.origin(server.remote);
        String homeOrigin = server.local == null ? null : Romm.origin(server.local);
        boolean httpHome = homeOrigin != null && homeOrigin.startsWith("http://")
                && awayOrigin != null && awayOrigin.startsWith("https://");
        if (httpHome && ours && sameHost(u, server.local) && STREAM_PATH.matcher(path).matches()) {
            String q = u.getEncodedQuery();
            streamOnAway = true;
            DebugLog.add(this, DebugLog.EVENT, "Stream opened on the away address (it needs https)");
            web.loadUrl(awayOrigin + u.getEncodedPath() + (q == null ? "" : "?" + q));
            return;
        }
        if (streamOnAway && !inGame && ours && sameHost(u, server.remote) && homeOrigin != null && base != null
                && Romm.origin(base).equals(homeOrigin)) {
            streamOnAway = false;
            String q = u.getEncodedQuery();
            web.loadUrl(homeOrigin + u.getEncodedPath() + (q == null ? "" : "?" + q));
            // the away pages (and the stream) mustn't be reachable with Back: it would start the stream again
            main.postDelayed(() -> { if (web != null) web.clearHistory(); }, 1500);
            return;
        }
        boolean onLogin = ours && u.getPath() != null && u.getPath().startsWith("/login")
                && (probe == null || probe.passwordLogin);
        if (onLogin) showPhoneLogin();
        else stopPhoneLogin();
    }

    private static boolean sameHost(Uri u, String addr) {
        return addr != null && u.getHost().equalsIgnoreCase(Uri.parse(addr).getHost());
    }

    private void showPhoneLogin() {
        if (phoneLogin != null && phoneLogin.isRunning()) {
            if (loginPanel != null) loginPanel.setVisibility(View.VISIBLE);
            return;
        }
        stopPhoneLogin();
        final PhoneLogin[] self = new PhoneLogin[1];
        phoneLogin = self[0] = new PhoneLogin(this, new PhoneLogin.Handler() {
            @Override public String signIn(String user, String pass) { return signInInPage(user, pass); }
            @Override public void onSignedIn() {
                main.post(() -> { if (phoneLogin == self[0]) stopPhoneLogin(); });
            }
            @Override public void onExpired(boolean timedOut) {
                main.post(() -> {
                    if (phoneLogin != self[0]) return; // an older link; a newer one is showing
                    stopPhoneLogin(); // never leave a dead QR code on screen
                    if (timedOut) onUrlChanged(currentUrl); // still on the sign-in page: a fresh code
                });
            }
        });
        String link = phoneLogin.start();
        if (link == null) { phoneLogin = null; return; }
        loginPanel = buildLoginPanel(link);
        root.addView(loginPanel);
    }

    private void stopPhoneLogin() {
        if (phoneLogin != null) phoneLogin.stop();
        phoneLogin = null;
        if (loginPanel != null) root.removeView(loginPanel);
        loginPanel = null;
    }

    /** Runs on PhoneLogin's thread: sign in inside the WebView and wait for RomM's answer. */
    private String signInInPage(String user, String pass) {
        final AtomicReference<String> result = new AtomicReference<>("error:timeout");
        final CountDownLatch done = new CountDownLatch(1);
        final String call = "window.__arcadeLogin?__arcadeLogin(" + JSONObject.quote(user) + ","
                + JSONObject.quote(pass) + "):'missing'";
        main.post(() -> {
            if (web == null) { done.countDown(); return; }
            web.evaluateJavascript(call, started -> {
                if (started == null || started.contains("missing")) { result.set("error:page"); done.countDown(); return; }
                pollLogin(result, done, 0);
            });
        });
        try { done.await(20, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return result.get();
    }

    private void pollLogin(AtomicReference<String> result, CountDownLatch done, int tries) {
        if (web == null || tries > 60) { done.countDown(); return; }
        web.evaluateJavascript("window.__arcadeLoginResult||''", v -> {
            String r = v == null ? "" : v.replace("\"", "");
            if (r.isEmpty() || r.equals("pending") || r.equals("null")) {
                main.postDelayed(() -> pollLogin(result, done, tries + 1), 250);
            } else {
                result.set(r);
                done.countDown();
            }
        });
    }

    private View buildLoginPanel(String link) {
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 18));
        TextView title = Ui.text(this, "Sign in from your phone", 20, Ui.TEXT);
        title.setGravity(Gravity.CENTER);
        c.addView(title);
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(Ui.qr(link, Ui.dp(this, 200)));
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(Ui.dp(this, 200), Ui.dp(this, 200));
        qrLp.topMargin = Ui.dp(this, 12);
        qrLp.bottomMargin = Ui.dp(this, 10);
        c.addView(qr, qrLp);
        TextView hint = Ui.text(this, Device.tv(this) ? "Scan with your phone's camera and enter your RomM login there.\n"
                + "Or sign in on screen with the remote. Back hides this." : "Scan with another phone's camera and enter your RomM login there.\n"
                + "Or sign in right here on the page. Back hides this.", 13, Ui.MUTED);
        hint.setGravity(Gravity.CENTER);
        c.addView(hint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(this, 300), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        lp.rightMargin = Ui.dp(this, 32);
        c.setLayoutParams(lp);
        c.setFocusable(false);
        return c;
    }

    // ---- helpers ------------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    private void hideSystemUi() { Ui.immersive(this); }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            throw new IllegalStateException("missing asset " + name, e);
        }
    }
}
