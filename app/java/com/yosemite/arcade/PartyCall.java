package com.yosemite.arcade;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.MutableContextWrapper;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/**
 * The party's voice and cameras before (and between) games. A stream room only exists while a game runs, so the
 * party calls directly: WebRTC between the party's devices, set up through the hangout (RomM relays "webrtc-signal"
 * between two players of a netplay room). The calling runs in a small web view of our own (assets/call.html) loaded
 * from an https app address, which counts as a secure page: the microphone and camera work without any server. It
 * shows only the camera tiles, top right, on whichever of our screens is in front. ICE servers are RomM's own
 * netplay setting (EJS_NETPLAY_ICE_SERVERS); RomM's default is none, and then the call uses public STUN servers (PUBLIC_ICE)
 * so devices in different homes find each other with nothing set up on the server. Two devices that still can't reach
 * each other (a phone on mobile data, a strict router: no TURN relay in that setting) send their voices through the
 * hangout instead, as small packets on the same private line the call is set up over (call.html, call_relay.js;
 * measured 2026-12-25: 50 a second with none lost, about 10 ms). Voice only: cameras need the direct call.
 * In a game the call steps aside: the game's room carries voices and cameras (LocalMedia / RoomMedia).
 */
final class PartyCall {

    private PartyCall() { }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String PAGE = "https://appassets.androidplatform.net/assets/call.html";
    private static WebView web;
    private static MutableContextWrapper wrap;
    private static volatile Activity on;      // our screen showing the tiles (read on the page's thread too: Bridge)
    private static boolean pageReady, active; // active: this device is in the party's call now
    private static int tiles;
    // RomM's netplay ICE servers (askIce): the list for the server iceFor (null: not known yet), and the server asked now
    private static JSONArray ice;
    private static String iceFor, iceAsking;
    private static final Map<String, String> inCall = new HashMap<>(); // player key -> name: others with the call on

    // ---- the party screen: camera pictures inside the member cards ---------------------------------------

    /** Who is heard / seen / talking in the call, by lower-case name ("@me": this device). Main thread. */
    static final class Person {
        boolean mic, cam, talk;
        /** The call to them was started several times and never connected (call.html, stuck). */
        boolean stuck;
        /** No direct call to them: their voice comes through the hangout, and no camera picture goes either way. */
        boolean relay;
        /** Their name as they write it (the map's key is lower case). */
        String name;
    }

    /**
     * The words on your own tile while your camera is on and somebody's call goes through the hangout (voice only
     * there): who can't see you. null when everyone can.
     */
    static String unseenBy(java.util.Map<String, Person> all) {
        String one = null;
        int n = 0;
        for (java.util.Map.Entry<String, Person> e : all.entrySet()) {
            if ("@me".equals(e.getKey()) || e.getValue() == null || !e.getValue().relay) continue;
            n++;
            one = e.getValue().name != null ? e.getValue().name : e.getKey();
        }
        return n == 0 ? null : n == 1 ? one + " can't see it" : n + " people can't see it";
    }
    /** Between the parts of a tile's line under the name. */
    static final String TILE_DOT = "  \u00B7  ";

    /**
     * A tile's line under the name, from its parts ("Member", "Voice only"), on up to maxLines lines. All on one
     * line when that fits; else the line breaks between two parts and never inside one ("Voice / only" beside a
     * "Not ready" chip on a phone, seen 2026-12-25), and the dot at the break is left out. What is over after
     * the last line stays on it, for the view to cut.
     */
    static String tileLines(java.util.List<String> bits, int maxLines, java.util.function.Predicate<String> fits) {
        StringBuilder out = new StringBuilder();
        String line = "";
        int lines = 1;
        for (String b : bits) {
            String more = line.isEmpty() ? b : line + TILE_DOT + b;
            if (line.isEmpty() || lines >= maxLines || fits.test(more)) { line = more; continue; }
            out.append(line).append('\n');
            line = b;
            lines++;
        }
        return out.append(line).toString();
    }
    /** The one note about a call that can't connect was shown for this call (once: the tile keeps saying it). */
    private static boolean stuckTold;
    static final String STUCK_NOTE = "Voice couldn't connect between your networks. It works once the game starts.";
    static final Map<String, Person> people = new HashMap<>();
    /** The party screen, told when people changed (main thread). */
    static final Listeners<Runnable> peopleChanged = new Listeners<>();
    private static JSONObject cards;  // name -> {x, y, w, h, c, i, m} in design px of the screen; null: tiles float top right
    private static Activity cardsFor;
    /** The floating strip's tiles drawn smaller to fit an upright phone (1: design size). Done in the page. */
    private static float shrink = 1f;
    /**
     * One design px in the page's CSS px (the screen's scale over the display's density). The page sizes itself by it
     * (callZoom); the web view itself is never zoomed and can't be. Zooming the web view to design px
     * (setInitialScale) left Chrome room to zoom the page again whenever the view changed size or came back: the
     * party screen's pictures came out too big and shifted over their cards (half again in 0.27.41; still about 5%
     * after leaving and coming back in 0.27.49).
     */
    private static float pageZoom = 1f;

    /**
     * The party screen lays camera pictures into its member cards (layout: lower-case name, "@me" for this device ->
     * {x, y, w, h, c: avatar colour, i: initial, m: mic on}); null: back to the floating tiles of the other screens.
     */
    static void cards(Activity a, JSONObject layout) {
        boolean was = cardMode();
        if (layout == null) {
            if (cardsFor != a) return;
            cards = null;
            cardsFor = null;
        } else {
            cards = layout;
            cardsFor = a;
        }
        WebView w = web;
        // only a switch between floating and in-the-cards moves the live call view (re-attaching it can flicker)
        if (w != null && on == a && w.getParent() != null && was != cardMode()) {
            ((ViewGroup) w.getParent()).removeView(w);
            place(a);
        }
        layoutCards();
    }

    private static boolean cardMode() { return cards != null && cardsFor != null && cardsFor == on; }

    private static void layoutCards() {
        if (!pageReady) return;
        js("window.callZoom(" + pageZoom + ")");
        js("window.callShrink(" + shrink + ")");
        js("window.callCards(" + (cardMode() ? cards.toString() : "null") + ")");
        js("window.callMuted(" + new JSONArray(muted) + ")");
    }

    /** People you muted for yourself in this party (lower-case names): their voice stays off on this device. */
    static final java.util.Set<String> muted = new java.util.HashSet<>();

    static boolean isMuted(String name) { return name != null && muted.contains(name.toLowerCase(java.util.Locale.ROOT)); }

    static void mute(String name, boolean m) {
        if (name == null) return;
        if (m) muted.add(name.toLowerCase(java.util.Locale.ROOT)); else muted.remove(name.toLowerCase(java.util.Locale.ROOT));
        js("window.callMuted(" + new JSONArray(muted) + ")");
    }

    // ---- from the screens and the party ------------------------------------------------------------

    /** One of our screens came to the front (not a game): the call follows it. */
    static void attach(Activity a) {
        if (!Party.in()) return;
        on = a;
        MAIN.removeCallbacks(off);
        ensure(a);
        place(a);
        refresh();
    }

    /**
     * That screen went away; the call stops shortly unless another of our screens takes it (moving between our
     * screens keeps it: OFF_MS). On a phone or tablet, the app gone to the back (Home, another app) ends it at once,
     * as stepping away from a game does: mic and camera don't send for a moment more.
     */
    static void detach(Activity a) {
        if (on != a) return;
        on = null;
        LiveMark.hide(a);
        if (web != null && web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
        // the page no longer holds on to the screen that went (through a whole game no screen takes it); ensure()
        // gives it the next screen
        if (wrap != null) wrap.setBaseContext(a.getApplicationContext());
        detachedAt = android.os.SystemClock.uptimeMillis();
        handHeld = Device.touch(a);
        MAIN.removeCallbacks(off);
        MAIN.postDelayed(off, OFF_CHECK_MS);
    }

    /** How long the call waits for another of our screens; how often it looks whether the app went to the back. */
    private static final long OFF_MS = 3000, OFF_CHECK_MS = 200;
    private static long detachedAt;
    private static boolean handHeld; // the screen that went was on a phone or tablet (Notify.visible counts our screens there)

    private static final Runnable off = new Runnable() {
        @Override public void run() {
            // (a screen of ours started meanwhile: its attach took the call and this was removed)
            boolean back = handHeld && !Notify.visible();
            if (on == null && !back && android.os.SystemClock.uptimeMillis() - detachedAt < OFF_MS) { MAIN.postDelayed(this, OFF_CHECK_MS); return; }
            refresh();
        }
    };

    /** Party.in / inGame or our media settings changed. */
    static void refresh() {
        boolean want = Party.in() && !Party.inGame && on != null;
        if (want != active) {
            active = want;
            announced = want ? Hangout.myKey() : "";
            Party.callState(want);
            if (!want) { inCall.clear(); people.clear(); camSent = false; js("window.callEnd && callEnd()"); }
            visible();
        }
        if (!Party.in()) { end(); return; }
        if (active) { media(); peers(); }
    }

    /** The party is over: hang up and let the page go. */
    static void end() {
        active = false;
        inCall.clear();
        early.clear();
        people.clear();
        mark();
        muted.clear();
        stuckTold = false;
        // the next party asks RomM again: maybe on another server (a server switch ends the party first), or this
        // one answers now where it didn't
        ice = null;
        iceFor = iceAsking = null;
        camSent = false;
        camWaitSince = 0;
        MAIN.removeCallbacks(mediaAgain);
        WebView w = web;
        web = null;
        pageReady = false;
        tiles = 0;
        if (w != null) {
            if (w.getParent() instanceof ViewGroup) ((ViewGroup) w.getParent()).removeView(w);
            w.evaluateJavascript("window.callEnd && callEnd()", null);
            MAIN.postDelayed(w::destroy, 500);
        }
        if (Hangout.signals == SIGNALS) Hangout.signals = null;
        Hangout.unwatch(PEOPLE);
    }

    /**
     * The call's page went with its process (onRenderProcessGone): the dead view is let go, the others hear the call
     * is off here, and the screen the call follows gets a new page, which starts the call again as a first one does.
     * With no screen (a game is on) the next attach makes it. Main thread.
     */
    private static void pageGone(WebView dead) {
        android.content.Context c = dead.getContext().getApplicationContext();
        if (dead.getParent() instanceof ViewGroup) ((ViewGroup) dead.getParent()).removeView(dead);
        try { dead.destroy(); } catch (Exception ignored) { }
        if (web != dead) return; // (one the party's end already let go)
        web = null;
        pageReady = false;
        tiles = 0;
        camSent = false;
        camWaitSince = 0;
        MAIN.removeCallbacks(mediaAgain);
        if (active) {
            active = false;
            announced = "";
            Party.callState(false);
            inCall.clear();
            people.clear();
            Listeners.run(peopleChanged);
        }
        Activity a = on;
        boolean again = Ui.alive(a) && Party.in();
        DebugLog.add(c, DebugLog.CRASH, "Party call: its page stopped" + (again ? "; made again" : "; made again at the next screen"));
        if (again) attach(a);
    }

    /** Someone in the party switched their call on or off (party-call); ask: they just came, say we're here. */
    static void heard(String key, String name, boolean isOn) {
        if (key.isEmpty()) return;
        if (isOn) inCall.put(key, name); else inCall.remove(key);
        java.util.List<JSONObject> waited = early.remove(key);
        if (active) peers();
        if (isOn && active && pageReady && waited != null) {
            for (JSONObject d : waited) js("window.callSignal(" + JSONObject.quote(key) + "," + JSONObject.quote(name) + "," + d + ")");
        }
    }

    static boolean active() { return active; }

    private static final java.util.Set<String> strangers = new java.util.HashSet<>(); // (logged once each)
    private static final Map<String, java.util.List<JSONObject>> early = new HashMap<>(); // signals ahead of their "call on"

    // ---- the page ----------------------------------------------------------------------------------

    private static final Hangout.Signals SIGNALS = (key, name, data) -> {
        if (!active || !pageReady) return;
        // only the people in our party whose call is on (they said so privately): anyone else in the hangout who
        // sends a call offer gets no answer, so nobody outside the party hears or sees it
        if (Party.in() && Party.has(name) && !inCall.containsKey(key)) { // their "my call is on" may be right behind this
            java.util.List<JSONObject> l = early.get(key);
            if (l == null) { if (early.size() >= 8) return; early.put(key, l = new java.util.ArrayList<>()); }
            if (l.size() < 40) l.add(data);
            return;
        }
        if (!Party.in() || !name.equalsIgnoreCase(inCall.get(key)) || !Party.has(name)) {
            if (strangers.add(key) && web != null) DebugLog.add(web.getContext().getApplicationContext(), DebugLog.EVENT, "Party call: ignored a call from outside the call (" + name + ")");
            return;
        }
        js("window.callSignal(" + JSONObject.quote(key) + "," + JSONObject.quote(name) + "," + data + ")");
    };

    private static final Runnable PEOPLE = () -> { if (active) peers(); }; // someone came or went in the hangout

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private static void ensure(Activity a) {
        Hangout.signals = SIGNALS;
        Hangout.watch(PEOPLE);
        askIce(a);
        if (web != null) { wrap.setBaseContext(a); return; }
        wrap = new MutableContextWrapper(a);
        final WebView w = new WebView(wrap) {
            // only pictures: touches go to the screen under them (on the party screen it covers everything)
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) { return false; }
        };
        web = w;
        w.setBackgroundColor(Color.TRANSPARENT);
        w.setFocusable(false);
        w.setFocusableInTouchMode(false);
        w.setClickable(false);
        w.setVerticalScrollBarEnabled(false);
        w.setHorizontalScrollBarEnabled(false);
        w.setVisibility(View.GONE); // until a camera tile shows
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);        // the page is never zoomed: it sizes itself (pageZoom)
        s.setUseWideViewPort(false);    // (its CSS px are the display's own dp, the view's width)
        s.setLoadWithOverviewMode(false);
        final WebViewAssetLoader assets = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(a.getApplicationContext())).build();
        w.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return assets.shouldInterceptRequest(r.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; } // stays on its page
            // the page's process ended under it (memory on a small TV, a web view update). Every web view of the app
            // shares that process, and one that doesn't answer this closes the whole app: this page lives as long as
            // the party, through its games too, so that was the app gone in the middle of a game.
            @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                MAIN.post(() -> pageGone(w));
                return true;
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (web != w) return;
                pageReady = true;
                w.evaluateJavascript(Look.webAccent(), null); // (the accent the player picked; the page starts purple)
                config();
                refresh();
                layoutCards();
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) {
                // only our own page, and only what Android already lets Yosemite Arcade use
                if (!PartyCall.ownPage(String.valueOf(r.getOrigin()))) { r.deny(); return; } // (Phase 5 X17: the exact origin, not a prefix)
                java.util.List<String> ok = new java.util.ArrayList<>();
                for (String res : r.getResources()) {
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res) && LocalMedia.allowed(w.getContext(), Manifest.permission.RECORD_AUDIO)) ok.add(res);
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res) && LocalMedia.allowed(w.getContext(), Manifest.permission.CAMERA)) ok.add(res);
                }
                if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
            }
        });
        w.addJavascriptInterface(new Bridge(), "ArcadeCall");
        w.loadUrl(PAGE);
    }

    /** How long after a failed ask RomM is asked for its ICE servers again, while the call is on. */
    private static final long ICE_AGAIN_MS = 10_000;

    /**
     * RomM's own ICE servers for its netplay (STUN, maybe TURN) for the server in use, asked once it is known: once
     * a party (end forgets them), and again for another server. An ask that got no answer leaves them unknown and is
     * made again (each screen the call follows, and every ICE_AGAIN_MS while the call is on): calls between two
     * networks need them, and an empty list for the rest of the run never connected them. The page uses the list
     * for each call it makes from then on (its own retries included). Main thread.
     */
    /**
     * Free public STUN servers, for a server whose RomM sets no call helpers (RomM's default). STUN only tells a device
     * its own internet address so two devices in different homes can reach each other; no voice or picture passes
     * through it. Without any, the call connects only on one network. Mobile data behind a strict carrier still needs
     * a TURN relay, which only a server owner can add.
     */
    static final String[] PUBLIC_ICE = {"stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"};

    private static JSONArray publicIce() {
        JSONArray urls = new JSONArray();
        for (String u : PUBLIC_ICE) urls.put(u);
        JSONArray list = new JSONArray();
        try {
            list.put(new JSONObject().put("urls", urls));
        } catch (org.json.JSONException e) {
            // (put with a String key and a JSONArray value never throws)
        }
        return list;
    }

    /** How long a call's first connections wait for the server's own call helpers before they start with the public ones. */
    private static final long ICE_WAIT_MS = 2000;
    private static long iceAskedAt;

    /** The call helpers for RomM's EJS_NETPLAY_ICE_SERVERS: its own when it sets any, else the public STUN ones. */
    static JSONArray iceFrom(JSONArray servers) {
        return servers == null || servers.length() == 0 ? publicIce() : servers;
    }

    private static void askIce(android.content.Context c) {
        Store.Server sv = new Store(c).active();
        final String base = sv == null ? null : Library.known(sv);
        if (base == null || base.equals(iceAsking)) return;
        if (!base.equals(iceFor)) { ice = null; iceFor = base; } // (another server's list is no use here)
        if (ice != null) return;
        iceAsking = base;
        iceAskedAt = android.os.SystemClock.uptimeMillis();
        MAIN.postDelayed(() -> { if (active) peers(); }, ICE_WAIT_MS + 100); // (no answer in time: the call starts all the same)
        final android.content.Context app = c.getApplicationContext();
        Work.NET.execute(() -> {
            JSONObject cfg = RommApi.json(base + "/api/config");
            JSONArray servers = cfg == null ? null : cfg.optJSONArray("EJS_NETPLAY_ICE_SERVERS");
            MAIN.post(() -> {
                if (!base.equals(iceAsking)) return; // forgotten meanwhile (the party ended), or another server's ask
                iceAsking = null;
                if (cfg == null) { // no answer: still unknown, asked again
                    MAIN.postDelayed(() -> { if (active && web != null) askIce(app); }, ICE_AGAIN_MS);
                    return;
                }
                boolean none = servers == null || servers.length() == 0; // (RomM's default: an empty list)
                ice = iceFrom(servers);
                DebugLog.add(app, DebugLog.EVENT, none ? "Party call: the server sets no call helpers; using public STUN"
                        : "Party call: using the server's " + servers.length() + " call helpers");
                config();
                if (active) peers(); // (they waited for this)
            });
        });
    }

    private static void place(Activity a) {
        WebView w = web;
        if (w == null) return;
        FrameLayout root = a.findViewById(android.R.id.content);
        if (root == null) return;
        if (w.getParent() == root) return;
        if (w.getParent() instanceof ViewGroup) ((ViewGroup) w.getParent()).removeView(w);
        float k = StreamScreens.scale(a), zoom = k;
        FrameLayout.LayoutParams lp;
        if (cardMode()) { // the party screen: over the whole screen, each picture inside its member card
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP | Gravity.START);
        } else if (Look.narrow(a)) {
            // upright on a phone: the strip across the screen under the short top row, its tiles made smaller to fit
            float wide = Look.dw(a) - 2 * Look.edge(a);
            zoom = k * Math.min(1f, wide / 1130f);
            lp = new FrameLayout.LayoutParams(Math.round(wide * k), Math.round(210 * zoom), Gravity.TOP | Gravity.END);
            lp.topMargin = Math.round((LibraryUi.TOP_N + 8) * k);
            lp.rightMargin = Math.round(Look.edge(a) * k);
        } else {
            lp = new FrameLayout.LayoutParams(Math.round(1130 * k), Math.round(210 * k), Gravity.TOP | Gravity.END);
            lp.topMargin = Math.round(112 * k);
            lp.rightMargin = Math.round(Look.safeX(a, 56) * k);
        }
        root.addView(w, lp);
        pageZoom = k / a.getResources().getDisplayMetrics().density; // design px in the page's own px (see pageZoom)
        shrink = zoom / k;
        visible();
        layoutCards();
    }

    /** The screen the call is on set its page again (TvActivity.setContentView), which took the call's view off: back on. */
    static void replaced(Activity a) {
        WebView w = web;
        if (a == on) MAIN.post(PartyCall::mark); // (the new page took the mark off with the old one)
        if (w == null || a != on || w.getParent() != null) return;
        place(a);
    }

    /** A screen of ours that turns was turned (TvActivity.onResize): the floating strip is placed again for its form. */
    static void resized(Activity a) {
        WebView w = web;
        if (w == null || a != on || cardMode() || w.getParent() != a.findViewById(android.R.id.content)) return;
        ((ViewGroup) w.getParent()).removeView(w);
        place(a);
    }

    /**
     * Floating: shown while a camera tile is up, never over a game's trailer (nothing of ours is drawn over YouTube's
     * player; the call itself goes on). On the party screen it also reports who talks: kept running.
     */
    private static void visible() {
        WebView w = web;
        boolean under = !cardMode() && TrailerPlayer.isUp(on);
        if (w != null) w.setVisibility(w.getParent() != null && !under && (tiles > 0 || (cardMode() && active)) ? View.VISIBLE : View.GONE);
        mark();
    }

    /**
     * The standing mark that this device's mic or camera is live in the call (LiveMark), on the screen the call
     * follows: top right, under the camera strip while tiles are up. From what the page's own tracks say ("@me"),
     * never from the switch. Not on the party screen (your own tile says it there) nor over a trailer.
     */
    /** Upright: the room the top row's Search, Settings and profile buttons take at its right end, in design px. */
    private static final int TOP_ROW_END = 288;

    private static void mark() {
        Activity a = on;
        if (a == null) return;
        Person me = active ? people.get("@me") : null;
        boolean under = TrailerPlayer.isUp(a);
        if (me == null || cardMode() || under || !(me.mic || me.cam)) { LiveMark.hide(a); return; }
        boolean narrow = Look.narrow(a);
        float top = 112, right = Look.safeX(a, 56);
        if (narrow) {
            // upright the mark sits in the screen's top bar, over nothing of the page: at the Back bar's free end, or
            // left of the top row's three buttons (TOP_ROW_END: their width and gaps)
            int spot = a instanceof TvActivity ? ((TvActivity) a).markSpot() : TvActivity.MARK_UNDER;
            // (a Back bar stands in the room above the page, so a place in it, or just under it, counts from the page's top)
            float bar = a instanceof TvActivity ? ((TvActivity) a).backRoom() / Look.k(a) : 0;
            top = spot == TvActivity.MARK_UNDER ? (bar > 0 ? 8 : LibraryUi.TOP_N + 8)
                    : (LibraryUi.TOP_N - LiveMark.H) / 2f - (spot == TvActivity.MARK_BAR_END ? bar : 0);
            right = Look.edge(a) + (spot == TvActivity.MARK_TOP_ROW ? TOP_ROW_END : 0);
        }
        if (tiles > 0 && !(narrow && top < LibraryUi.TOP_N)) { top += 210 * shrink + 8; right += 6 * shrink; } // (under the tiles, in line with them)
        LiveMark.show(a, me.mic, me.cam, top, right, !narrow || me.mic != me.cam);
    }

    /** A trailer came up or went on the screen the call follows (TrailerPlayer): the floating strip hides or comes back. */
    static void trailer() { visible(); }

    private static void config() {
        if (!pageReady) return;
        try {
            js("window.callConfig(" + new JSONObject().put("me", Hangout.myKey()).put("ice", ice == null ? publicIce() : ice) + ")");
        } catch (Exception ignored) { }
    }

    private static void media() {
        Activity a = on;
        if (a == null) return;
        Store st = new Store(a);
        boolean mic = LocalMedia.micOn(a);
        boolean cam = st.sendCam() && LocalMedia.allowed(a, Manifest.permission.CAMERA);
        if (cam && !camSent && camWaits(a)) cam = false; // (the mic goes on meanwhile)
        else camWaitSince = 0;
        camSent = cam;
        js("window.callMedia(" + mic + "," + cam + ")");
    }

    // The call's camera as last told to the page (camSent), and since when it waits for a game's camera (0: it doesn't).
    private static boolean camSent;
    private static long camWaitSince;
    private static final Runnable mediaAgain = () -> { if (active) media(); };

    /**
     * The call's camera waits while a game's camera is still open or closing (LocalMedia.cameraBusy): back from a
     * party's game the call starts at once, while that game's camera closes on its own thread (6-13 s on an
     * emulator), and a camera opened during that close never sent a picture; a camera that failed so was saved as
     * off on a TV. The same gate as between two games' cameras, the same cap (CameraState.GATE_CAP_MS), then it opens
     * all the same. True: it waits (media() is called again shortly). Main thread.
     */
    private static boolean camWaits(Activity a) {
        if (!LocalMedia.cameraBusy()) return false;
        long now = android.os.SystemClock.uptimeMillis();
        if (camWaitSince == 0) camWaitSince = now;
        if (CameraState.gate(true, now - camWaitSince) != CameraState.WAIT) {
            DebugLog.add(a, DebugLog.EVENT, "Party call: the game's camera still isn't closed after "
                    + CameraState.GATE_CAP_MS / 1000 + " s; opening anyway");
            return false;
        }
        MAIN.removeCallbacks(mediaAgain);
        MAIN.postDelayed(mediaAgain, 250);
        return true;
    }

    private static String announced = "";

    private static void peers() {
        JSONArray list = new JSONArray();
        String me = Hangout.myKey();
        if (me.isEmpty()) return; // not in the hangout right now: the call waits
        // the server's own helpers are being asked for: a connection made now would use the public ones for good
        if (ice == null && iceAsking != null && android.os.SystemClock.uptimeMillis() - iceAskedAt < ICE_WAIT_MS) return;
        if (!me.equals(announced)) { // the hangout reconnected (a new key): say again that our call is on
            announced = me;
            config();
            Party.callState(true);
        }
        for (Map.Entry<String, String> e : inCall.entrySet()) {
            if (e.getKey().equals(me) || !Hangout.present(e.getKey()) || !Party.has(e.getValue())) continue;
            try { list.put(new JSONObject().put("key", e.getKey()).put("name", e.getValue())); } catch (Exception ignored) { }
        }
        js("window.callPeers(" + list + ")");
    }

    private static void js(String code) {
        WebView w = web;
        if (w != null && pageReady) w.evaluateJavascript(code, null);
    }

    private static final class Bridge {
        @JavascriptInterface public void send(String key, String json) {
            try { Hangout.signal(key, new JSONObject(json)); } catch (Exception e) {
                Activity a = on;
                if (a != null) DebugLog.add(a, DebugLog.EVENT, "Party call: a signal wasn't sent (" + e.getClass().getSimpleName() + ")"); // (not its text: a whole offer)
            }
        }
        @JavascriptInterface public void tiles(final int n) {
            MAIN.post(() -> {
                tiles = n;
                visible();
            });
        }
        @JavascriptInterface public void people(final String json) {
            MAIN.post(() -> {
                people.clear();
                try {
                    JSONArray a = new JSONArray(json);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o == null) continue;
                        Person p = new Person();
                        p.mic = o.optBoolean("mic");
                        p.cam = o.optBoolean("cam");
                        p.talk = o.optBoolean("talk");
                        p.stuck = o.optBoolean("stuck");
                        p.relay = o.optBoolean("relay");
                        p.name = o.optString("n");
                        if (p.stuck && !stuckTold && on != null) {
                            stuckTold = true;
                            DebugLog.add(on, DebugLog.EVENT, "Party call: no connection to " + o.optString("n") + " after several tries (no relay on the server?)");
                            Toasts.show(on, STUCK_NOTE, Toasts.WARN, 8000);
                        }
                        people.put(o.optString("n").toLowerCase(java.util.Locale.ROOT), p);
                    }
                } catch (Exception ignored) { }
                mark();
                Listeners.run(peopleChanged);
            });
        }
        @JavascriptInterface public void state(String s) {
            MAIN.post(() -> {
                Activity a = on;
                if (a == null) return;
                boolean mic = "mic-failed".equals(s);
                if (!mic && !"cam-failed".equals(s)) return;
                // the switch goes back to Off, so it never claims the party hears / sees you when it doesn't (on a
                // phone for this run only: a failure is not the person's choice)
                new Store(a).mediaFailed(!mic);
                Toasts.show(a, mic ? "Your mic didn't start" : "Your camera didn't start", Toasts.WARN);
                media();
                if (a instanceof PartyActivity) ((PartyActivity) a).mediaChanged();
            });
        }
        @JavascriptInterface public void log(String s) { // (connection changes and problems only)
            Activity a = on;
            if (a != null) DebugLog.add(a, DebugLog.EVENT, "Party call: " + s);
        }
    }

    /** The call page's own origin, exactly (the app's assets host over https, default port). */
    static boolean ownPage(String origin) {
        return "https://appassets.androidplatform.net".equals(Romm.origin(origin));
    }
}
