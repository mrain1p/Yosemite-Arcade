package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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

import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import androidx.webkit.WebViewRenderProcess;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The RomM website view: RomM's own web pages in a full-screen WebView, for in-browser games (EmulatorJS) and
 * the rest of the website. The app's own screens open it on a route (EXTRA_ROUTE); it is never where the app starts.
 *
 * What it owns itself: the view's life (connecting home or away, building the view, restarting its page process
 * after a game, parking it while a native stream plays: {@link PageLife}), the page change ({@link PageChange}), Back
 * through RomM and the menu chords. What it hands out:
 *  - the keys of its own: {@link PageKeys} (the remote's OK held for a game card's actions, Back held or pressed,
 *    Menu, a controller's A and B in its menus),
 *  - the small notes over the page: {@link PageNotes} (the hint, the badge, the nobody card),
 *  - which address is the server's: {@link PageSite}, {@link PageRoutes} (routes, sign-on's trip off the server),
 *  - the page's messages: {@link PageBridge} (one table, one trust rule per kind; padshim.js in every frame),
 *  - RomM's page layer, tv.js, on the server's own origins only,
 *  - the game menu over a game: {@link PageGameMenu}; its phones: PagePhones,
 *  - the phone sign-in beside RomM's login: {@link PagePhoneSignIn},
 *  - the "can't reach" card and the connecting line: {@link PageBanner}.
 */
public class MainActivity extends Activity implements PadBridge.Listener, PlayingWatch.Corner {

    /** A RomM page to open (a route such as /rom/12 or /search), asked for by Yosemite Arcade's library. */
    static final String EXTRA_ROUTE = "route";
    private String libraryPage; // the RomM page the library opened: Back there returns to the library
    /**
     * The in-browser game Yosemite Arcade's own screens started (its rom id, 0: none). When it ends, however RomM
     * leaves its player, the app goes back to its own game page and this web screen closes: it must never sit
     * in the back stack, where Back from the game page (or after a stream) would uncover RomM's website.
     */
    private int libraryGame;
    private boolean inFront;
    private final Runnable leaveStack = this::leaveStackNow;
    private void leaveStackNow() { if (!inFront && Ui.alive(this) && !PageRoutes.isGame(currentUrl)) finish(); }

    private final Handler main = new Handler(Looper.getMainLooper());

    private Store store;
    private FrameLayout root;
    private WebView web;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private PadBridge pads;
    private PageBridge bridge;
    private boolean bridgeActive;

    /** The server and the address in use, as one value (read by WebView's own threads too: requests, the bridge). */
    private volatile PageSite site;
    /** Where the page is in its life: connecting, live, restarting, parked; and what waits for a safe moment. */
    private final PageLife life = new PageLife();

    // RomM page layer
    private String tvJsTemplate;
    private String tvJs;
    private boolean tvJsAtStart;

    private volatile String currentUrl = "";
    private boolean mainFrameFailed;
    private PageBanner banner;
    private PagePhoneSignIn signIn;

    // TV menus, players, extras
    private PageQuickMenu quickMenu;
    private PageGameMenu gameMenu;
    private final Runnable recycle = this::recyclePageProcess;
    private PageNotes notes;
    private PageKeys keys;
    /** RomM's focused element is a text field (tv.js tells us): a controller's A opens the keyboard. */
    private volatile boolean pageEditing;
    private String lastPlayers = "";
    /** Set on the main thread, read by WebView's own threads (shouldInterceptRequest). */
    private volatile ImageCache pictures;
    private volatile CoreCache cores;
    private final BackgroundMusic music = new BackgroundMusic(() -> PageRoutes.isGame(currentUrl));
    /** The phone page has a new code (its 3-hour change while nobody plays): the nobody card shows the new one. */
    private final Runnable newCode = () -> notes.nobody();

    private final InputManager.InputDeviceListener deviceListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int deviceId) {
            String n = PadNotice.connected(deviceId);
            if (n != null && root != null) Overlays.notice(MainActivity.this, root, n + " connected  ·  press a button on it to play");
        }
        @Override public void onInputDeviceChanged(int deviceId) { }
        @Override public void onInputDeviceRemoved(int deviceId) { pads.onDeviceRemoved(deviceId); Phones.seatFreed(); } // a phone waiting without a seat may take it
    };

    /** The address in use (null: none yet). */
    private String base() {
        PageSite s = site;
        return s == null ? null : s.base;
    }

    /** Whether an address is on this screen's server (PageSite.ours). Any thread. */
    private boolean ours(String url) {
        PageSite s = site;
        return s != null && s.ours(url);
    }

    // ---- lifecycle --------------------------------------------------------------

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Who.pageUp(this);
        Device.enter(this);
        store = new Store(this);
        // (the screen is kept on only while a game runs, gameToggled: an idle RomM page lets the TV dim and sleep)
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        setContentView(root);
        pads = new PadBridge(this, store.slots());
        notes = new PageNotes(this, root, pads, main, new PageNotes.Host() {
            @Override public String url() { return currentUrl; }
            @Override public boolean menuOpen() { return MainActivity.this.menuOpen(); }
            @Override public boolean cardUp() { return banner.up(); }
            @Override public String phoneLink() { return phones().start(); }
        });
        keys = new PageKeys(this, main, new PageKeys.Host() {
            @Override public WebView web() { return web; }
            @Override public String url() { return currentUrl; }
            @Override public boolean fullScreen() { return customView != null; }
            @Override public boolean menuOpen() { return MainActivity.this.menuOpen(); }
            @Override public boolean cardUp() { return banner.up(); }
            @Override public void menuBack() { closePanel(); }
            @Override public void openMenu() { openContextMenu(); }
            @Override public void settings() { goSettings(); }
            @Override public void back() { onBackPressed(); }
        });
        bridge = bridgeTable();
        UiSounds.warm(this); // the website's own focus and press sounds (tv.js) play through these too
        pictures = ImageCache.shared(this);
        keepCores();
        tvJsTemplate = readAsset("tv.js");
        banner = new PageBanner(this, root, new PageBanner.Host() {
            @Override public void connect(String address) { MainActivity.this.connect(address); }
            @Override public void home() { goHome(); }
            @Override public void changed(boolean up) {
                if (!up && web != null && customView == null) web.requestFocus();
                notes.nobody();
            }
        });
        signIn = new PagePhoneSignIn(this, root, new PagePhoneSignIn.Host() {
            @Override public WebView web() { return web; }
            @Override public PageSite site() { return site; }
            @Override public void again() { onUrlChanged(currentUrl); }
        });
        gameMenu = new PageGameMenu(this, root, pads, new PageGameMenu.Host() {
            @Override public WebView web() { return web; }
            @Override public String url() { return currentUrl; }
            @Override public void ask(String js, android.webkit.ValueCallback<String> then) { askPage(js, then); }
            @Override public PagePhones phones() { return MainActivity.this.phones(); }
            @Override public PagePhones phonesIfAny() { return phones; }
            @Override public void opening() { menuOpening(); }
            @Override public void closed() { menuClosed(); }
            @Override public void closeAll() { MainActivity.this.closeAll(); }
            @Override public void notice(String text) { Overlays.notice(MainActivity.this, root, text); }
        });
        quickMenu = new PageQuickMenu(this, root, store, new PageQuickMenu.Host() {
            @Override public void opening() { menuOpening(); }
            @Override public void closed() { menuClosed(); }
            @Override public void closeAll() { MainActivity.this.closeAll(); }
            @Override public void library() { closeAll(); goHome(); }
            @Override public void settings() { closeAll(); goSettings(); }
            @Override public void players() { closeAll(); startActivity(SettingsActivity.players(MainActivity.this)); }
            @Override public void settingChanged() { life.settingChanged(); }
            @Override public boolean inGame() { return PageRoutes.isGame(currentUrl); }
        });
        ((InputManager) getSystemService(Context.INPUT_SERVICE)).registerInputDeviceListener(deviceListener, main);
        if (store.active() == null) { goHome(); finish(); return; } // setup lives on the Yosemite Arcade home screen
        String route = getIntent().getStringExtra(EXTRA_ROUTE);
        life.routeLater(route);
        libraryPage = PageRoutes.libraryPage(route);
        libraryGame = PageRoutes.playerRom(route);
        connect(null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String route = intent.getStringExtra(EXTRA_ROUTE);
        if (route != null) openRoute(route);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Device.turn(this); // the Fold opened or closed while another screen was in front (a TV stays sideways)
        Toasts.reattach(this); // a toast from the screen before stays up here
        inFront = true;
        Hangout.holdWhileUp(this, store); // in-browser games and the website: still on Yosemite Arcade for the others
        Phones.onNewCode.add(newCode);
        nativeRom = -1; // back from a stream: pressing Stream again right away is a new press, not a repeat
        pageAudio.resume();
        main.removeCallbacks(leaveStack);
        if (pads != null) pads.reloadOptions();
        main.removeCallbacks(parkPage);
        if (web == null && life.isParked()) {
            if (sameServer(store.active())) unparkPage();
            else { // another server came into use while the page was parked: never bring the old one's page back
                life.dropParked();
                life.forget(); // (the check below connects to the server in use now)
            }
        }
        hideSystemUi();
        Ui.applyDisplayMode(this);
        if (web != null) web.onResume();
        notes.hintAgain(web != null && !currentUrl.isEmpty());
        pictures = ImageCache.shared(this); // picks up a changed size limit
        keepCores();
        String asked = life.takeAsked(); // (forgotten here either way)
        if (base() != null && !PageRoutes.isGame(currentUrl) && !PageRoutes.isGame(asked == null ? "" : asked)) startMusic(); // (none before a game the library just asked for)
        String players = store.players().toString();
        if (!players.equals(lastPlayers)) { lastPlayers = players; pads.resetSlots(); } // Players screen changed who's who
        // Settings or servers changed while we were away: rebuild with them.
        if (store.active() != null && life.stale(store.revision())) {
            boolean sameServer = sameServer(store.active());
            String b = base();
            // a page the library just asked for (Play on this TV): rebuild straight onto it, not onto the old page
            if (sameServer && web != null && asked != null && b != null) rebuildWith(null, Romm.origin(b) + asked);
            else if (web != null && PageRoutes.isGame(currentUrl) && sameServerId(store.active())) life.settingChanged(); // never cut a game short (nor when only an address of this server was learned or changed)
            else if (sameServer && web != null) rebuildKeepingPage();
            else connect(null);
        }
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush(); // keep the RomM sign-in even if Android closes the app
        PageSite s = site;
        if (s != null && s.base != null) shareSignIn(s, s.base, s.other(s.base));
        music.pause();
        pads.releaseAll(); // never leave a button "held" in the game
        inFront = false;
        Hangout.release(this);
        Phones.onNewCode.remove(newCode);
        pageAudio.pause(); // the page pauses; its sound output opens again with the first chunk after resume
        if (web != null) web.onPause();
        super.onPause();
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
        if (signIn != null) signIn.stop();
        if (phones != null) phones.stop();
        music.stop();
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

    /** Yosemite Arcade's library (its home); RomM's page stays alive here so coming back is instant. */
    private void goHome() {
        startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    /** Yosemite Arcade's settings home screen. */
    private void goSettings() {
        startActivity(new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    /** Opens a RomM page asked for by the library (router push when RomM is up, else a load). */
    private void openRoute(String route) {
        life.asked(route);
        main.removeCallbacks(leaveStack);
        libraryGame = PageRoutes.playerRom(route);
        libraryPage = PageRoutes.libraryPage(route);
        if (web == null && life.isParked()) { // unloaded for a native stream: rebuild straight onto the page
            String url = Romm.origin(life.parkedUrl()) + route;
            life.dropParked();
            if (sameServer(store.active())) rebuildWith(null, url);
            else { life.routeLater(route); connect(null); } // another server came into use meanwhile: the route on that one
            return;
        }
        String b = base();
        if (web == null || b == null || life.isConnecting()) { life.routeLater(route); return; }
        if (currentUrl.isEmpty()) { web.loadUrl(Romm.origin(b) + route); return; }
        // (the page's script doesn't run again on a route change: "Play on this TV" is told to press Play, tv.js)
        goTo(route, false);
    }

    /**
     * Moves RomM's page to a path through its own router (no page load), as tv.js does it (__arcadeRoute: a page
     * without the router says so in the event log and goes by address instead). replace: in place of this page.
     */
    private void goTo(String path, boolean replace) {
        if (web == null) return;
        String p = org.json.JSONObject.quote(path);
        web.evaluateJavascript("(function(){var p=" + p + ";if(window.__arcadeRoute)__arcadeRoute(p," + replace + ");"
                + "else location." + (replace ? "replace" : "assign") + "(p);})()", null);
    }

    // ---- connecting: home address when it answers, else away ----------------------

    /** @param forced use this address instead of choosing (banner "use the other address"); null: choose. */
    private void connect(final String forced) {
        final Store.Server s = store.active();
        if (s == null) { goHome(); return; }
        // (the page up meanwhile keeps the site it was built for, whole, until the new view replaces it)
        life.connecting();
        banner.hide();
        banner.showStatus("Connecting to " + s.name + "…");
        new Thread(() -> {
            String pick = forced;
            Romm.Probe p = null;
            if (pick == null) { // home or away: decided in one place, shared with the library
                Library.Pick k = Library.choose(s);
                pick = k.address;
                p = k.probe;
            }
            if (pick == null) pick = Library.fallback(s);
            if (p == null || !pick.equals(p.base)) p = Romm.probe(pick, 6000);
            // Only an address that answers as this server gets the page (and so the phone sign-in beside it): rule 2.
            // Nobody answered as it (it is down, or another RomM is there): the card that says so, not that address.
            final boolean answers = s.answersAs(pick, p);
            if (answers) Auth.answeredAt(s, pick, p); // (an unsure one that answered with this server's mark: its own now)
            final String chosen = pick;
            final Romm.Probe result = p;
            runOnUiThread(() -> {
                if (!Ui.alive(this)) return; // (Android may destroy a screen without finishing it)
                if (!answers) {
                    DebugLog.add(this, DebugLog.NETWORK, "Website: " + Romm.shortForm(chosen) + (result != null && result.isRomm
                            ? " answers as another RomM, not opened" : " doesn't answer, not opened"));
                    banner.hideStatus();
                    banner.show(new PageSite(s, chosen, result), "Can't reach " + s.name, result != null && result.isRomm
                            ? "A different RomM answers at this address." : result != null && result.error != null ? result.error : "");
                    return;
                }
                PageSite now = new PageSite(s, chosen, result);
                site = now;
                // signed in only on the other address (say, last time was away): bring that sign-in along
                shareSignIn(now, now.other(chosen), chosen);
                destroyWebView();
                buildWebView();
                life.built(store.revision());
                banner.hideStatus();
                String route = life.route(); // (kept until its page has loaded: Try again opens the same game)
                String first = route != null ? Romm.origin(chosen) + route : chosen;
                web.loadUrl(first);
                // the website's background music: onResume came before there was a page (a game's page starts none)
                if (inFront && !PageRoutes.isGame(first)) startMusic();
                Updates.autoCheck(this); // the library shows what it finds
            });
        }, "arcade-connect").start();
    }

    /** s is the server this screen was built for, at the same addresses. */
    private boolean sameServerId(Store.Server s) {
        PageSite mine = site;
        return mine != null && s != null && mine.server != null && s.id.equals(mine.server.id);
    }

    private boolean sameServer(Store.Server s) {
        PageSite mine = site;
        return mine != null && mine.same(s);
    }

    /**
     * Which pages the app's browser may open: this server's addresses (home and away), and
     * during a single sign-on (OIDC) sign-in, the sign-in provider's pages until it sends you back.
     */
    private boolean allowedPage(Uri u) {
        String scheme = u.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) return false; // intent:, market:, mailto:...
        PageSite s = site;
        if (u.getHost() == null || s == null) return false;
        if (s.ours(u.toString())) return true;
        if (s.probe == null || !s.probe.oidc) return false;
        String path = PageRoutes.path(currentUrl);
        String host = u.getHost().toLowerCase(java.util.Locale.ROOT);
        long now = android.os.SystemClock.elapsedRealtime();
        if (s.ours(currentUrl)) {
            // leaving RomM's sign-in for the provider: the trip starts here
            if (!PageRoutes.isSignedOutPage(path) && !path.startsWith("/api/")) return false;
            awayAt = now;
            awayHosts.clear();
            awayHosts.add(host);
            return true;
        }
        // already on the provider's pages: it may send you on (another host of its own, a second factor), but
        // not anywhere for any length of time. A sign-in is a few pages on a few hosts within minutes.
        if (!PageRoutes.awayAllowed(now - awayAt, awayHosts.size(), awayHosts.contains(host))) {
            DebugLog.add(this, DebugLog.EVENT, "Single sign-on: not opened, outside the sign-in's few pages: " + host);
            return false;
        }
        awayHosts.add(host);
        return true;
    }

    private long awayAt;
    private final Set<String> awayHosts = new HashSet<>();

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

    /**
     * RomM keeps its sign-in in cookies, and a browser keeps cookies per address: signed in at
     * home (192.168…) the away address (https://…) looked signed out, and the other way round.
     * Copy RomM's sign-in to the server's other address so either one opens signed in
     * (RomM's session is held on the server, not tied to the address).
     */
    private void shareSignIn(PageSite site, String from, String to) {
        if (site != null && Auth.share(site.server, from, to) && store.debug()) DebugLog.add(this, DebugLog.EVENT, "Sign-in shared with " + Romm.shortForm(Romm.origin(to)));
    }

    // ---- WebView ----------------------------------------------------------------

    private void buildWebView() {
        // Debug mode: lets desktop Chrome inspect this TV's pages (chrome://inspect over adb).
        WebView.setWebContentsDebuggingEnabled(store.debug());
        web = new WebView(this);
        web.setBackgroundColor(Look.PAGE);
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
        // An https server's pages take nothing over plain http: a picture or sound fetched that way can be watched or
        // swapped on the way. Nothing of the app's own comes so (tv.js and padshim.js are put in, kept cores and
        // covers answer the page's own requests). A plain-http server keeps the mode it had.
        PageSite built = site;
        s.setMixedContentMode(built != null && built.https() ? WebSettings.MIXED_CONTENT_NEVER_ALLOW
                : WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(s.getUserAgentString() + " YosemiteArcade/" + BuildInfo.VERSION);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        // none for a frame from another origin: RomM's pages embed none that needs one (its web stream player was the
        // one, and the app never loads it); a single sign-on provider's pages open as the page itself (first party)
        cookies.setAcceptThirdPartyCookies(web, false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                bridge.forgetFrames(); // frames re-register on load
                mainFrameFailed = false;
                pageEditing = false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                tvLayerLate(view);
                if (!mainFrameFailed) { banner.hide(); life.takeRoute(); }
                onUrlChanged(url);
                if (!mainFrameFailed) notes.hintIfDue();
                fixZoom();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                // Fires for RomM's in-app (pushState) navigation too.
                tvLayerLate(view);
                onUrlChanged(url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (!req.isForMainFrame()) return;
                mainFrameFailed = true;
                DebugLog.add(MainActivity.this, DebugLog.NETWORK, "Can't load " + req.getUrl() + ": " + err.getDescription());
                PageSite at = site;
                banner.show(at, "Can't reach " + at.server.name, String.valueOf(err.getDescription()));
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest req, WebResourceResponse res) {
                if (!req.isForMainFrame() || res.getStatusCode() < 500) return;
                mainFrameFailed = true;
                DebugLog.add(MainActivity.this, DebugLog.NETWORK, "Server error " + res.getStatusCode() + " for " + req.getUrl());
                PageSite at = site;
                banner.show(at, at.server.name + " isn't responding",
                        "The server answered with an error (" + res.getStatusCode() + "). RomM may be restarting.");
            }

            /** RomM library pictures come from Yosemite Arcade's picture cache (shared by home and away), and an
             *  in-browser game's emulator core from the app's copy (CoreCache), while a page of this server asks. */
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                PageSite at = site;
                if (at == null || u.getHost() == null) return null;
                boolean toServer = at.ours(u.toString());
                if (CoreCache.handles(req.getMethod(), u.getHost(), u.getPath(), toServer)) return core(req, toServer, at);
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
                switch (life.processGone()) {
                    case PARKED: // we ended it ourselves: a native stream is playing (parkPage)
                        destroyWebView();
                        DebugLog.add(MainActivity.this, DebugLog.EVENT, "RomM page unloaded behind the other screens");
                        // back in front already (the stream closed in the moment between): onResume found a view and
                        // nothing parked yet, so the page is brought back here, as it does
                        if (inFront && Ui.alive(MainActivity.this)) {
                            if (sameServer(store.active())) unparkPage();
                            else {
                                life.dropParked();
                                life.forget();
                                connect(null);
                            }
                        }
                        return true;
                    case RECYCLED: // we ended it ourselves (after a game): carry on where we were
                        DebugLog.add(MainActivity.this, DebugLog.EVENT, "Page process restarted after a game");
                        rebuildWith(life.takeKept(), currentUrl.isEmpty() ? base() : currentUrl);
                        return true;
                    default: // The page's renderer crashed (often memory on small TVs): rebuild and reload.
                        boolean wasGame = PageRoutes.isGame(currentUrl);
                        DebugLog.add(MainActivity.this, DebugLog.CRASH, "The page crashed" + (detail.didCrash() ? "" : " (closed for memory)")
                                + " on " + currentUrl + (inFront ? "; reloaded" : "; behind another app: loaded again on return"));
                        destroyWebView();
                        if (!inFront) { // never rebuilt behind another app (a game's page came to the front by itself)
                            currentUrl = "";
                            life.forget();
                            if (libraryGame > 0) { libraryGame = 0; finish(); } // (a game opened from the library: back there, as when it ends)
                            return true;
                        }
                        buildWebView();
                        web.loadUrl(base());
                        if (wasGame) Toasts.show(MainActivity.this, "The game's page stopped working, and the game with it. Start it again from its page.", Toasts.WARN, 6000);
                        return true;
                }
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
                notes.nobody(); // over the full-screen game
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
                        || msg.contains("Transition was aborted because of invalid state")
                        // RomM's page sends its play time as the game's page closes, and the close cuts that call
                        // short: PlaySessions looks afterwards and sends the time itself when it didn't arrive
                        || msg.contains("Failed to submit play session"));
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR && !expected) {
                    // the file and line only: no host, and no query (a stream page's address carries its room token)
                    String src = m.sourceId() == null ? "" : m.sourceId().replaceFirst("^https?://[^/]+", "").replaceFirst("[?#].*", "");
                    DebugLog.add(MainActivity.this, DebugLog.ERROR, msg + (src.isEmpty() ? "" : "   [" + src + ":" + m.lineNumber() + "]"));
                } else if (msg != null && msg.startsWith("[arcade] ")) {
                    DebugLog.add(MainActivity.this, DebugLog.EVENT, msg.substring(9));
                }
                return false;
            }

            /** Nothing: no mic or camera, and no protected-media id (RomM's pages play no protected video). */
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                request.deny();
            }
        });

        installBridge();
        installTvLayer();
        installIsolation();
        root.addView(web, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.requestFocus();
    }

    /**
     * The app's copy of the emulator cores, with the size the settings give it now. Off the main thread: it reads the
     * settings and may list and delete files. Until it is there a core is loaded by the web view itself.
     */
    private void keepCores() {
        Context app = getApplicationContext();
        Work.DISK.execute(() -> cores = CoreCache.shared(app));
    }

    /** An emulator core from the app's copy, when the page asking is on this server (null: the web view loads it). */
    private WebResourceResponse core(WebResourceRequest req, boolean toServer, PageSite at) {
        if (cores == null || !at.ours(currentUrl)) return null;
        CoreCache.Hit h = cores.get(req.getUrl().toString(), toServer ? (at.server == null ? "" : at.server.id) : null);
        if (h == null) return null;
        Map<String, String> rh = req.getRequestHeaders();
        String origin = rh == null ? null : rh.get("Origin") != null ? rh.get("Origin") : rh.get("origin");
        String file = req.getUrl().getLastPathSegment();
        DebugLog.add(this, DebugLog.EVENT, "Emulator core " + file + (h.fromCopy ? ": the kept copy" : ": fetched, kept once whole"));
        return new WebResourceResponse(h.mime, null, 200, "OK", CoreCache.headers(h, origin), h.body);
    }

    // ---- the page's messages: PageBridge -------------------------------------------------------

    /**
     * Every message the pages may send, who may send it, and what it does (PageBridge: only hello from a frame off
     * the server; what tv.js sends, from the server's main frame only).
     */
    private PageBridge bridgeTable() {
        return new PageBridge(pads::snapshotJson)
                // an in-browser game's sound, for Yosemite Arcade's own output (see PageAudio)
                .on(PageBridge.PCM, PageBridge.From.SERVER_MAIN_FRAME, m -> {
                    if (!pageAudio.write(m.data) && web != null) web.evaluateJavascript("window.__arcadeNativeAudio&&__arcadeNativeAudio(false)", null);
                })
                // a game's rumble (padshim.js, in the frame the game runs in)
                .on("rumble", PageBridge.From.SERVER, m -> {
                    if (!store.rumble()) return;
                    float[] r = PageBridge.rumble(m.text);
                    if (r == null) { if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Bridge: a rumble that isn't one: " + m.text); return; }
                    pads.rumble((int) r[0], (int) r[1], r[2], r[3], 1f);
                })
                // how fast the in-browser game really runs (tv.js, after each minute of play): kept for when it ends
                .on("speed", PageBridge.From.SERVER_MAIN_FRAME, m -> {
                    int[] s = PageBridge.speed(m.text);
                    if (s != null) { gameFps10 = s[0]; gameSpeedSteps = s[1]; }
                })
                // a core this device can't run in the browser: the stream offered instead
                .on("toobig", PageBridge.From.SERVER_MAIN_FRAME, m -> {
                    String[] f = m.text.split(":", 2);
                    if (f.length == 2) offerStreamInstead(f[0], f[1]);
                })
                // RomM refused an in-browser game's save or state (tv.js, once nothing was stored after it): said here,
                // since RomM's own note is on a page Save and quit is leaving
                .on("savefail", PageBridge.From.SERVER_MAIN_FRAME, m -> {
                    String code = m.text.matches("\\d{3}") ? m.text : "?";
                    DebugLog.add(this, DebugLog.EVENT, "In-browser game: RomM refused the save (" + code + ")");
                    Toasts.show(this, "RomM couldn't save the game (" + code + "). Your latest progress may not be stored.", Toasts.WARN, 5000);
                })
                // RomM's focus is on a text field: a controller's A opens the keyboard
                .on("edit", PageBridge.From.SERVER_MAIN_FRAME, m -> pageEditing = m.text.endsWith("1"))
                // navigation sound cues
                .on("sound", PageBridge.From.SERVER_MAIN_FRAME, m -> { if (m.text.endsWith("select")) UiSounds.select(this); else UiSounds.move(this); });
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
        Set<String> anyOrigin = Collections.singleton("*"); // (who may send what is the bridge's table, not this)
        WebViewCompat.addWebMessageListener(web, "ArcadeTV", anyOrigin, (view, message, sourceOrigin, isMainFrame, reply) -> {
            boolean binary = message.getType() == WebMessageCompat.TYPE_ARRAY_BUFFER;
            String text = binary ? null : message.getData();
            if (!binary && text == null) return;
            boolean onServer = sourceOrigin != null && ours(sourceOrigin.toString());
            if (!bridge.deliver(text, binary ? message.getArrayBuffer() : null, onServer, isMainFrame, reply) && store.debug()) {
                DebugLog.add(this, DebugLog.EVENT, "Bridge: dropped " + (binary ? PageBridge.PCM : PageBridge.kindOf(text))
                        + " from " + (onServer ? "" : "off the server, ") + (isMainFrame ? "the page" : "a frame"));
            }
        });
        WebViewCompat.addDocumentStartJavaScript(web, readAsset("padshim.js"), anyOrigin);
        bridgeActive = true;
    }

    /**
     * RomM's page layer (assets/tv.js), at document start on this server's
     * origins only (home and away), so it applies before RomM's first paint and
     * never touches any other site.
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
        PageSite at = site;
        Set<String> origins = new HashSet<>(at == null ? Collections.<String>emptyList() : at.origins());
        if (!origins.isEmpty() && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, tvJs, origins);
            tvJsAtStart = true;
        }
    }

    /**
     * A WebView without document-start scripts gets the page layer once a page has loaded, and only a page on the
     * server: never a single sign-on provider's (it wraps fetch, the socket and storage, and adds the sign-in call).
     */
    private void tvLayerLate(WebView view) {
        if (!tvJsAtStart && ours(view.getUrl())) view.evaluateJavascript(tvJs, null);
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
        PageSite at = site;
        Set<String> origins = new HashSet<>(at == null ? Collections.<String>emptyList() : at.httpsOrigins());
        try {
            androidx.webkit.Profile profile = WebViewCompat.getProfile(web);
            profile.setCrossOriginIsolatedAllowlist(origins);
        } catch (Exception ignored) { /* older WebView: threaded cores stay unavailable */ }
    }

    private void destroyWebView() {
        if (web == null) return;
        bridge.forgetFrames();
        // a full-screen view (EmulatorJS's own button, a video) belongs to this web view and goes with it: left on
        // top, it covered the new page and kept OK from it (WL-D6)
        if (customView != null) {
            root.removeView(customView);
            customView = null;
            WebChromeClient.CustomViewCallback cb = customViewCallback;
            customViewCallback = null;
            if (cb != null) try { cb.onCustomViewHidden(); } catch (Exception ignored) { /* its page is gone */ }
        }
        signIn.stop();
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
        if (web != null) { web.setVisibility(View.VISIBLE); web.requestFocus(); }
        hideSystemUi();
        notes.nobody();
    }

    private final PageAudio pageAudio = new PageAudio();

    // ---- phones as controllers for in-browser games: PagePhones ----------------------------------

    private PagePhones phones;

    private PagePhones phones() {
        if (phones == null) phones = new PagePhones(this, pads, new PagePhones.Host() {
            @Override public String gameUrl() { return PageRoutes.isPlayer(currentUrl) ? currentUrl : ""; }
            @Override public void notice(String text) { Overlays.notice(MainActivity.this, root, text); }
            @Override public void playersChanged() { refreshMenuPeople(); }
        });
        return phones;
    }

    /** A phone or controller came or went: the nobody card, and an open game menu's people. Main thread. */
    private void refreshMenuPeople() {
        notes.nobody(); // (a controller or phone came or went, menu open or not)
        gameMenu.peopleChanged();
    }

    /** A corner card came or went (PlayingWatch.Corner): the nobody card shares its corner. */
    @Override public void cornerChanged() { notes.nobody(); }

    // ---- controller bridge -----------------------------------------------------------

    @Override
    public void onPadState(String json) {
        bridge.send(json);
    }

    @Override
    public void onChord(PadBridge.Chord chord) {
        main.post(() -> {
            boolean inGame = PageRoutes.isGame(currentUrl);
            switch (chord) {
                case SETTINGS:
                    if (menuOpen()) closeAll();
                    else if (inGame) gameMenu.open();
                    else goSettings(); // (the Settings chord: Select + LB + RB)
                    break;
                case SELECT_HOLD:
                case BOTH_STICKS:
                    if (menuOpen()) closeAll();
                    else if (inGame) gameMenu.open();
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
            notes.badge(4000);
            // said over the game; waiting in "Add player" for a controller: it's in, back to the game
            if (!gameMenu.joined(slot + 1, name, rejoined)) refreshMenuPeople();
        });
    }

    @Override
    public void onPlayerLeft(int slot, String name) {
        main.post(() -> {
            gameMenu.left(slot + 1);
            notes.badge(4000);
            refreshMenuPeople();
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // An in-browser game in full screen: the full-screen view would take Back to leave full
        // screen. On a TV the game stays full screen and Back opens its game menu.
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && customView != null && !menuOpen()
                && PageRoutes.isPlayer(currentUrl)) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) gameMenu.open();
            return true;
        }
        boolean fromPad = PadBridge.isFromController(e.getDevice(), e.getSource());
        boolean cardUp = banner.up();
        if (menuOpen()) UiSounds.key(this, getWindow(), e); // Yosemite Arcade's menus over the website / an in-browser game
        if (fromPad && pageEditing && e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_A && !menuOpen() && !cardUp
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
        if (fromPad && bridgeActive && !cardUp) {
            pads.setSuspended(menuOpen());
            if (pads.onKey(e)) return true; // controller input goes to the pages through the bridge only
        }
        if (fromPad && (menuOpen() || cardUp || !bridgeActive) && keys.padInMenu(e)) return true;
        if (!menuOpen() && !cardUp && keys.remoteOk(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (bridgeActive && !banner.up() && PadBridge.isFromController(e.getDevice(), e.getSource())) {
            pads.setSuspended(menuOpen());
            if (pads.onMotion(e)) return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    // ---- TV menus ---------------------------------------------------------------------

    /** A menu (the Yosemite Arcade menu or the game menu) opens over the page. */
    private void menuOpening() {
        // A page can hold on to focus (the stream viewer keeps its own keyboard field focused), and
        // then the remote never reached the menu. While a menu is open the page can't have focus.
        if (web != null) { web.clearFocus(); web.setFocusable(false); }
        notes.hideHint();
        pads.setSuspended(true);
        // the game menu shows who plays in its own header: the badge there only for controllers (battery), never
        // a bare "No controllers connected" over the game (not on the board)
        if (!gameMenu.isOpen() || notes.hasController()) notes.badge(0);
        notes.nobody();
    }

    /** The menu closed: the page gets focus back, a paused game runs on, and what waited for a safe moment happens. */
    private void menuClosed() {
        if (web != null) { web.setFocusable(true); web.setFocusableInTouchMode(true); }
        pads.setSuspended(false);
        notes.badgeAfterMenu();
        if (PageRoutes.isPlayer(currentUrl) && web != null) web.evaluateJavascript("window.__arcadeGamePause&&__arcadeGamePause(false)", null);
        switch (life.settle(!PageRoutes.isGame(currentUrl))) { // (no menu now)
            case RECYCLE: main.post(recycle); break;
            case REBUILD: rebuildKeepingPage(); break;
            default: if (web != null && customView == null) web.requestFocus();
        }
        notes.nobody();
    }

    private boolean menuOpen() { return quickMenu.isOpen() || gameMenu.isOpen(); }

    /** Back / B: the open menu's panel on top closes first, then the menu. */
    private void closePanel() {
        if (gameMenu.isOpen()) gameMenu.back();
        else quickMenu.back();
    }

    /** Closes every menu at once. */
    private void closeAll() {
        gameMenu.close();
        quickMenu.close();
    }

    /** L3, hold Back or hold Select: the Yosemite Arcade menu (PageQuickMenu). */
    private void openQuickMenu() { if (web != null) quickMenu.open(false); }

    /** R3: straight into its Quick settings. */
    private void openQuickSettings() { if (web != null) quickMenu.open(true); }

    /**
     * An in-browser game this TV can't run (32-bit web view, core too big): say so straight away
     * instead of a frozen loading screen, and offer the server's stream of the same game.
     */
    private void offerStreamInstead(String system, String playerPath) {
        final String game = PageRoutes.gamePageOfPlayer(playerPath);
        if (game == null || web == null) return;
        DebugLog.add(this, DebugLog.EVENT, system + " can't run in this TV's browser (32-bit): offered streaming");
        // within RomM (its router): a full page load from the player page brings up "Leave this page?"
        Ui.dialog(this, system + " games stream on " + Device.here(this))
                .setMessage(Device.hereCap(this) + " runs 32-bit apps, and " + system + " needs more memory than its web browser can give a "
                        + "game, so it can't play in the browser here. Your server can stream it instead: the game runs "
                        + "on the server and plays smoothly " + (Device.tv(this) ? "on the TV." : "here."))
                .setPositiveButton("Stream it", (d, w) -> goTo(game + "/stream", true))
                .setNegativeButton("Back to the game", (d, w) -> goTo(game, true))
                .setOnCancelListener(d -> goTo(game, true))
                .show();
    }

    // ---- the page process: restarted after an in-browser game ----------------------------------

    /**
     * In-browser games (EmulatorJS) run in the page's process, and on 32-bit TVs its WebAssembly
     * memory runs out after a dozen or so games ("Out of memory"; a fresh start plays fine). So
     * after each game, restart that process: the history is kept (Back works as before), RomM
     * reloads on the game's page, and the next game starts with all the memory there is.
     */
    private long gameLeftAt; // when the last in-browser game ended
    private int gameFps10, gameSpeedSteps; // how fast the in-browser game runs (tv.js "speed"); 0 until a minute was played

    private void recyclePageProcess() {
        // RomM sends your play time with a keepalive request as you leave the game: never cut it off
        long wait = gameLeftAt + 4000 - android.os.SystemClock.uptimeMillis();
        if (wait > 0) { main.removeCallbacks(recycle); main.postDelayed(recycle, wait); return; }
        main.removeCallbacks(recycle);
        if (!life.recycleDue() || web == null || menuOpen() || PageRoutes.isGame(currentUrl)) return; // retried when it's safe
        life.takeRecycle();
        // only after a game really ran (not after a look at RomM's launch screen)
        web.evaluateJavascript("window.__arcadeTakeGameRan?__arcadeTakeGameRan():true", r -> {
            boolean safe = web != null && !menuOpen() && !PageRoutes.isGame(currentUrl);
            if ("true".equals(r) && safe) restartPageProcess();
            else if (life.rebuildDue() && safe) rebuildKeepingPage();
        });
    }

    private void restartPageProcess() {
        Bundle st = new Bundle();
        if (web.saveState(st) == null) st.clear();
        life.recycling(st);
        if (mayEndPageProcess()) {
            WebViewRenderProcess rp = WebViewCompat.getWebViewRenderProcess(web);
            if (rp != null && rp.terminate()) return; // onRenderProcessGone builds the new view
        }
        // Older WebView, or another web view shares the process: a new view still lets the old page's memory go
        life.processGone();
        rebuildWith(life.takeKept(), currentUrl);
    }

    /**
     * Whether the page process may be ended on purpose. Every web view of the app shares one (Android 8+), and a web
     * view whose process ends under it without its own answer to that closes the app (WL-D1). So only while ours is
     * the only one: no party (its call's page), no trailer up, and not on a phone or tablet (a game's on-screen
     * controller is a page). Otherwise the view alone goes.
     */
    private boolean mayEndPageProcess() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.GET_WEB_VIEW_RENDERER)
                && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_TERMINATE)
                && Device.tv(this) && !Party.in() && !TrailerPlayer.anyUp();
    }

    /**
     * A new page in place of one that hangs. Its process goes with it where that is allowed: every web view of the app
     * shares one, so a new view on the old process waits behind the hung page for ever (seen 2026-12-24 on the
     * Streamer: Close the game, then RomM's page opened blank and still didn't answer). The new view is then built
     * when the process has ended (onRenderProcessGone, as after a game), at RomM's first page.
     */
    private void replaceHung(String url) {
        if (web != null && mayEndPageProcess()) {
            WebViewRenderProcess rp = WebViewCompat.getWebViewRenderProcess(web);
            currentUrl = ""; // the new view opens RomM's first page, not the page that hung
            life.recycling(null);
            if (rp != null && rp.terminate()) return;
            life.processGone();
        }
        rebuildWith(null, url);
    }

    /** A fresh WebView with the current settings, restoring a saved history (or loading url). */
    private void rebuildWith(Bundle state, String url) {
        destroyWebView();
        buildWebView();
        life.built(store.revision());
        if (state == null || web.restoreState(state) == null) web.loadUrl(url);
    }

    /** Apply settings that need a fresh WebView, keeping the current page. */
    private void rebuildKeepingPage() {
        // RomM's player page can't be reloaded on its own (it loses the chosen core): use the game's page
        String url = PageRoutes.reloadable(currentUrl.isEmpty() ? base() : currentUrl);
        destroyWebView();
        buildWebView();
        life.built(store.revision());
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

    // ---- background music --------------------------------------

    /**
     * Background music while browsing the website; never during a game or when the app is hidden. An address that
     * can't be played says so once (BackgroundMusic tells only its first failure) and isn't tried on every return.
     */
    private void startMusic() {
        music.start(store.musicUrl(), () -> {
            DebugLog.add(this, DebugLog.EVENT, "Background music: its address couldn't be played");
            if (inFront && Ui.alive(this)) Overlays.notice(this, root, "Background music couldn't play its address (Settings › RomM website).");
        });
    }

    // ---- the remote and a controller's keys: PageKeys ------------------------------------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) { return keys.down(keyCode, e) || super.onKeyDown(keyCode, e); }

    @Override
    public boolean onKeyLongPress(int keyCode, KeyEvent e) { return keys.longPress(keyCode) || super.onKeyLongPress(keyCode, e); }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent e) { return keys.up(keyCode, e) || super.onKeyUp(keyCode, e); }

    private void openContextMenu() {
        if (PageRoutes.isGame(currentUrl)) gameMenu.open(); else openQuickMenu();
    }

    /**
     * Back goes through RomM, exactly like a controller's B button: Escape first
     * (closes menus and dialogs), then back. Only on RomM's home screen does
     * Back offer to go back to the library.
     */
    @Override
    public void onBackPressed() {
        if (menuOpen()) { closePanel(); return; }
        if (customView != null) {
            // an in-browser game stays full screen: Back is its game menu (Quit leaves both)
            if (PageRoutes.isPlayer(currentUrl)) gameMenu.open(); else leaveFullscreen();
            return;
        }
        if (banner.up()) { goHome(); return; }
        if (signIn.showing()) { signIn.hide(); return; }
        if (web == null) { goHome(); return; }
        // 1. Let RomM close whatever is open (menus, dialogs) with Escape, like a controller's B.
        //    In an in-browser game the emulator keeps every Escape, so Back opens the game menu
        //    (save, quit...) instead of doing nothing.
        askPage("window.__arcadeEscape?__arcadeEscape():'open'", result -> {
            if (result != null && result.contains("closed")) return;
            if (result != null && result.contains("game")) { gameMenu.open(); return; }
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
        PageSite s = site;
        if (s != null && s.elsewhere(currentUrl)) { // a single sign-on provider's page: back to RomM (its sign-in page)
            if (web.canGoBack()) web.goBack(); else if (s.base != null) web.loadUrl(s.base);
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
        if (PageRoutes.isSignedOutPage(path)) { confirmLeaveRomm(false); return; }
        android.webkit.WebBackForwardList list = web.copyBackForwardList();
        int i = list.getCurrentIndex();
        // never back into a sign-in page or a game (that would start the game again)
        int steps = 1;
        while (i - steps >= 0 && PageRoutes.isGame(list.getItemAtIndex(i - steps).getUrl())) steps++;
        String prev = i - steps >= 0 ? Uri.parse(list.getItemAtIndex(i - steps).getUrl()).getPath() : null;
        if (prev != null && !PageRoutes.isSignedOutPage(prev) && !path.equals("/")) { web.goBackOrForward(-steps); return; }
        if (!path.equals("/")) {
            // nothing safe to go back to: RomM's home
            web.evaluateJavascript("window.__arcadeGo?__arcadeGo('home'):'none'", null);
            return;
        }
        confirmLeaveRomm(true);
    }

    static final long HUNG_MS = 2000;

    /**
     * Asks the page and hands its answer on. A page that hangs (seen with in-browser games) never answers: after
     * HUNG_MS the way out is offered (pageHung). Every key that waits on the page goes through here: Back, Menu, hold
     * Back, the menu chords, and Back in full screen (WL-D5).
     */
    private void askPage(String js, android.webkit.ValueCallback<String> then) {
        final WebView asked = web;
        if (asked == null) return;
        final boolean[] answered = {false};
        main.postDelayed(() -> {
            if (!answered[0] && asked == web && Ui.alive(this) && inFront) pageHung();
        }, HUNG_MS);
        asked.evaluateJavascript(js, r -> {
            answered[0] = true;
            if (asked == web) then.onReceiveValue(r);
        });
    }

    private Dlg hungAsk; // "isn't answering", while it is up (one at a time, however many presses waited)

    /** The page didn't answer for HUNG_MS: it hangs. The way out is ours. */
    private void pageHung() {
        if (hungAsk != null && hungAsk.isShowing()) return;
        final boolean game = PageRoutes.isGame(currentUrl);
        DebugLog.add(this, DebugLog.ERROR, "Website view: the page didn't answer for 2 s (" + (game ? "a game" : "a page") + ")");
        hungAsk = Ui.dialog(this, game ? "The game isn't answering" : "This page isn't answering")
                .setMessage(game ? "Closing it ends the game. Progress since your last save in the game may be lost."
                        : "Closing it takes you back to your library.")
                .setPositiveButton(game ? "Close the game" : "Your library", (d, w) -> {
                    // one destination: a game the app's own game page started goes back there, as any of its ends
                    // does; anything else to the library (WL-D8: the rebuilt page also took the game page on top)
                    int rom = libraryGame;
                    libraryGame = 0;
                    libraryPage = null;
                    String b = base();
                    if (b != null) replaceHung(b); // a fresh page: the hung one is gone
                    if (rom > 0) backToGamePage(rom, false); else goHome();
                })
                .setNegativeButton("Keep waiting", null)
                .show();
    }

    /**
     * An in-browser game the app's own game page started has ended: that game page again, and this web screen leaves
     * the back stack a few seconds later (RomM first sends its play time).
     */
    private void backToGamePage(int rom, boolean ranSlow) {
        startActivity(new Intent(this, GameActivity.class).putExtra(GameActivity.EXTRA_ROM, rom).putExtra(GameActivity.EXTRA_RAN_SLOW, ranSlow)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        main.removeCallbacks(leaveStack);
        main.postDelayed(leaveStack, 5000);
    }

    /** signedIn: false on RomM's sign-in pages (nothing is signed in there to stay so). */
    private void confirmLeaveRomm(boolean signedIn) {
        Ui.dialog(this, "Back to your library?")
                .setMessage(signedIn ? "The RomM website stays open and signed in." : "The RomM website stays open.")
                .setPositiveButton("Your library", (d, w) -> goHome())
                .setNegativeButton("Stay in RomM", null)
                .show();
    }

    // ---- streams: always the app's own player ----------------------------------------------------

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
        goTo("/rom/" + rom, true);
        if (again) return;
        PageSite s = site;
        Intent stream = Library.streamIntent(this, s.server, rom, Romm.origin(currentUrl));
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

    private final Runnable parkPage = this::parkPage;

    private void parkPage() {
        if (web == null || hasWindowFocus() || currentUrl.isEmpty()) return;
        if (PageRoutes.isGame(currentUrl)) { main.postDelayed(parkPage, 1000); return; } // RomM still leaving the stream route
        Bundle st = new Bundle();
        if (web.saveState(st) == null) st.clear();
        life.parking(st, currentUrl);
        CookieManager.getInstance().flush();
        // The page process outlives its last web view: end it (onRenderProcessGone then drops the view), when no
        // other web view shares it (a game's on-screen controller on a phone, the party's call)
        if (mayEndPageProcess()) {
            WebViewRenderProcess rp = WebViewCompat.getWebViewRenderProcess(web);
            if (rp != null && rp.terminate()) return;
        }
        life.processGone(); // (parked: the view alone goes)
        destroyWebView();
        DebugLog.add(this, DebugLog.EVENT, "RomM page unloaded while the stream plays (view only)");
    }

    /**
     * Android says memory is short while RomM's page sits behind other screens (review S12: 90-160 MB kept behind
     * the library's own screens, or a stream started from a native game page): parked as for a native stream, and
     * rebuilt where it was when it comes back. Not while it is in front.
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (inFront || web == null || life.isParked()) return; // (told more than once: parked already)
        if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) {
            DebugLog.add(this, DebugLog.EVENT, "RomM page: memory is short (" + level + "), unloading it behind the other screens");
            parkPage();
        }
    }

    private void unparkPage() {
        Bundle st = life.takeKept();
        rebuildWith(st, life.unpark());
    }

    // ---- the page moved: one change, each part handled in turn -------------------------------------

    private void onUrlChanged(String reported) {
        // The WebView's own current address, not the one the callback carries: onPageFinished
        // can arrive late with the address the page *started* on (e.g. the sign-in page after
        // you already signed in), which brought the phone sign-in panel back on later pages.
        String url = web != null && web.getUrl() != null ? web.getUrl() : reported;
        String previous = currentUrl;
        if (store.debug() && url != null && !url.equals(currentUrl)) {
            DebugLog.add(this, DebugLog.PAGE, url.replaceFirst("^https?://[^/]+", ""));
        }
        currentUrl = url == null ? "" : url;
        PageSite s = site;
        PageChange c = new PageChange(previous, currentUrl, s != null && s.ours(currentUrl), libraryGame > 0,
                s == null || s.probe == null || s.probe.passwordLogin);
        notes.nobody(); // a player page opened or closed
        if (c.gameStarted()) gameStarted();
        if (c.toSignIn) {
            DebugLog.add(this, DebugLog.EVENT, "In-browser game: RomM's website asks to sign in first");
            Overlays.notice(this, root, "Games that run on " + Device.here(this) + " use RomM's website: sign in to it once");
        }
        if (c.gameEnded) gameEnded(c.backToApp);
        // (the page is about to be restarted or rebuilt: nothing below matters for this one)
        if (c.gameToggled() && gameToggled(c.inGame)) return;
        if (c.streamRom > 0) { startNativeStream(c.streamRom); return; } // the page goes back to the game's page
        if (c.signedIn) {
            // just signed in: the sign-in page must not stay in the history (Back, or a controller's
            // B, stepped back into it and looked like being signed out)
            main.postDelayed(() -> { if (web != null) web.clearHistory(); }, 800);
        }
        if (c.shareSignIn) shareSignIn(s, currentUrl, s.other(currentUrl)); // (also right after a sign-in)
        if (c.gamePage && !webglChecked) checkWebGL();
        firstRunGoesOn(s);
        signIn.onLoginPage(c.passwordLogin);
    }

    private boolean askedToSignIn; // RomM's sign-in page was up in this screen

    /**
     * A new device that signed in on RomM's website (single sign-on has no other way): on to the library, which opens
     * the first run's steps, as after the code or the password. It stayed on the website until the app was opened
     * again. Looked at a moment later: RomM's front page shows for an instant before it sends someone not signed in
     * to its sign-in page.
     */
    private void firstRunGoesOn(PageSite s) {
        if (s != null && s.ours(currentUrl) && PageRoutes.isSignedOutPage(PageRoutes.path(currentUrl))) askedToSignIn = true;
        if (!askedToSignIn || store.firstRunOwed() == 0 || !signedInOn(s)) return; // (the website opened by choice stays)
        main.postDelayed(() -> { if (Ui.alive(this) && !isFinishing() && site == s && signedInOn(s)) goHome(); }, 2000);
    }

    /** The page now is one of this server's that only someone signed in stays on. */
    private boolean signedInOn(PageSite s) {
        return s != null && s.ours(currentUrl) && !PageRoutes.isSignedOutPage(PageRoutes.path(currentUrl)) && Auth.webSignedIn(s.server);
    }

    /** A game started on the page: the game menu's clock, and phones already waiting take their seats. */
    private void gameStarted() {
        gameMenu.gameStarted(); // the game menu's "12 min tonight"
        // phones already waiting on the app's phone page take their seats as the game starts
        if (Phones.running()) main.postDelayed(() -> { if (PageRoutes.isPlayer(currentUrl)) phones().start(); }, 1500);
    }

    /**
     * An in-browser game ended. The one Yosemite Arcade's game page started: back there (this web screen leaves the
     * back stack a few seconds later; RomM first sends its play time). Staying on RomM's pages: the page process gets
     * its memory back once it is safe.
     */
    private void gameEnded(boolean backToApp) {
        boolean slow = PageBridge.belowFullSpeed(gameFps10, gameSpeedSteps);
        if (gameSpeedSteps > 0) DebugLog.add(this, DebugLog.EVENT, "In-browser game: ran at " + (gameFps10 + 5) / 10
                + " frames a second (the middle of " + gameSpeedSteps + " two-second steps)" + (slow ? ", below full speed" : ""));
        gameFps10 = gameSpeedSteps = 0;
        if (backToApp) {
            int rom = libraryGame;
            libraryGame = 0;
            libraryPage = null;
            backToGamePage(rom, slow);
        }
        if (phones != null) phones.stop();
        String sound = pageAudio.summary();
        if (sound != null) DebugLog.add(this, DebugLog.EVENT, "In-browser game: " + sound);
        pageAudio.close();
        gameLeftAt = android.os.SystemClock.uptimeMillis();
        if (!backToApp) { // staying on RomM's pages: give the page process back its memory (closing does that too)
            life.gameEnded();
            main.removeCallbacks(recycle);
            main.postDelayed(recycle, 4000); // let RomM finish its own calls on the way out (play time)
        }
    }

    /**
     * A game started or stopped: the music follows it. True when the page is about to be restarted (the restart
     * applies waiting settings too) or rebuilt for settings that waited for the game.
     */
    /** The page is a game's player right now (Who.gameHere). */
    boolean inGameNow() { return web != null && PageRoutes.isGame(currentUrl); }

    private boolean gameToggled(boolean inGame) {
        if (inGame) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (inGame) { music.pause(); return false; }
        if (inFront) startMusic();
        if (life.recycleDue()) return true;
        if (life.settle(!menuOpen()) == PageLife.Next.REBUILD) { main.post(this::rebuildKeepingPage); return true; }
        return false;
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
