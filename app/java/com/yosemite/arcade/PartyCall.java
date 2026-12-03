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
 * netplay setting (EJS_NETPLAY_ICE_SERVERS: STUN; a TURN relay there would help phones on mobile data).
 * In a game the call steps aside: the game's room carries voices and cameras (LocalMedia / RoomMedia).
 */
final class PartyCall {

    private PartyCall() { }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String PAGE = "https://appassets.androidplatform.net/assets/call.html";
    private static WebView web;
    private static MutableContextWrapper wrap;
    private static Activity on;               // our screen showing the tiles
    private static boolean pageReady, active; // active: this device is in the party's call now
    private static int tiles;
    private static JSONArray ice;
    private static final Map<String, String> inCall = new HashMap<>(); // player key -> name: others with the call on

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

    /** That screen went away; the call stops shortly unless another of our screens takes it. */
    static void detach(Activity a) {
        if (on != a) return;
        on = null;
        if (web != null && web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
        MAIN.removeCallbacks(off);
        MAIN.postDelayed(off, 3000); // (moving between our screens keeps the call)
    }

    private static final Runnable off = PartyCall::refresh;

    /** Party.in / inGame or our media settings changed. */
    static void refresh() {
        boolean want = Party.in() && !Party.inGame && on != null;
        if (want != active) {
            active = want;
            announced = want ? Hangout.myKey() : "";
            Party.callState(want);
            if (!want) { inCall.clear(); js("window.callEnd && callEnd()"); }
        }
        if (!Party.in()) { end(); return; }
        if (active) { media(); peers(); }
    }

    /** The party is over: hang up and let the page go. */
    static void end() {
        active = false;
        inCall.clear();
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

    /** Someone in the party switched their call on or off (party-call); ask: they just came, say we're here. */
    static void heard(String key, String name, boolean isOn) {
        if (key.isEmpty()) return;
        if (isOn) inCall.put(key, name); else inCall.remove(key);
        if (active) peers();
    }

    static boolean active() { return active; }

    // ---- the page ----------------------------------------------------------------------------------

    private static final Hangout.Signals SIGNALS = (key, name, data) -> {
        if (!active || !pageReady) return;
        js("window.callSignal(" + JSONObject.quote(key) + "," + JSONObject.quote(name) + "," + data + ")");
    };

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private static final Runnable PEOPLE = () -> { if (active) peers(); }; // someone came or went in the hangout

    private static void ensure(Activity a) {
        Hangout.signals = SIGNALS;
        Hangout.watch(PEOPLE);
        if (web != null) { wrap.setBaseContext(a); return; }
        wrap = new MutableContextWrapper(a);
        final WebView w = new WebView(wrap);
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
        final WebViewAssetLoader assets = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(a.getApplicationContext())).build();
        w.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return assets.shouldInterceptRequest(r.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; } // stays on its page
            @Override public void onPageFinished(WebView v, String url) {
                if (web != w) return;
                pageReady = true;
                config();
                refresh();
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) {
                // only our own page, and only what Android already lets Arcade TV use
                if (!r.getOrigin().toString().startsWith("https://appassets.androidplatform.net")) { r.deny(); return; }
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
        // RomM's own ICE servers for its netplay (STUN, maybe TURN): fetched once
        Store.Server sv = new Store(a).active();
        final String base = sv == null ? null : Library.known(sv);
        if (base != null && ice == null) Library.WORK.execute(() -> {
            JSONObject c = RommApi.json(base + "/api/config");
            JSONArray servers = c == null ? null : c.optJSONArray("EJS_NETPLAY_ICE_SERVERS");
            MAIN.post(() -> { ice = servers != null ? servers : new JSONArray(); config(); });
        });
    }

    private static void place(Activity a) {
        WebView w = web;
        if (w == null) return;
        FrameLayout root = a.findViewById(android.R.id.content);
        if (root == null) return;
        if (w.getParent() == root) return;
        if (w.getParent() instanceof ViewGroup) ((ViewGroup) w.getParent()).removeView(w);
        float k = StreamScreens.scale(a);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(1130 * k), Math.round(210 * k), Gravity.TOP | Gravity.END);
        lp.topMargin = Math.round(112 * k);
        lp.rightMargin = Math.round(56 * k);
        root.addView(w, lp);
        w.setInitialScale(Math.round(100 * k)); // tiles in design px
        w.setVisibility(tiles > 0 ? View.VISIBLE : View.GONE);
    }

    private static void config() {
        if (!pageReady) return;
        try {
            js("window.callConfig(" + new JSONObject().put("me", Hangout.myKey()).put("ice", ice == null ? new JSONArray() : ice) + ")");
        } catch (Exception ignored) { }
    }

    private static void media() {
        Activity a = on;
        if (a == null) return;
        Store st = new Store(a);
        boolean mic = st.sendMic() && LocalMedia.allowed(a, Manifest.permission.RECORD_AUDIO);
        boolean cam = st.sendCam() && LocalMedia.allowed(a, Manifest.permission.CAMERA);
        js("window.callMedia(" + mic + "," + cam + ")");
    }

    private static String announced = "";

    private static void peers() {
        JSONArray list = new JSONArray();
        String me = Hangout.myKey();
        if (me.isEmpty()) return; // not in the hangout right now: the call waits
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
            try { Hangout.signal(key, new JSONObject(json)); } catch (Exception ignored) { }
        }
        @JavascriptInterface public void tiles(final int n) {
            MAIN.post(() -> {
                tiles = n;
                WebView w = web;
                if (w != null) w.setVisibility(n > 0 && w.getParent() != null ? View.VISIBLE : View.GONE);
            });
        }
        @JavascriptInterface public void state(String s) {
            MAIN.post(() -> {
                Activity a = on;
                if (a == null) return;
                boolean mic = "mic-failed".equals(s);
                if (!mic && !"cam-failed".equals(s)) return;
                // the switch goes back to Off, so it never claims the party hears / sees you when it doesn't
                if (mic) new Store(a).setSendMic(false); else new Store(a).setSendCam(false);
                android.widget.Toast.makeText(a, mic ? "Your mic didn't start" : "Your camera didn't start", android.widget.Toast.LENGTH_SHORT).show();
                media();
                if (a instanceof PartyActivity) ((PartyActivity) a).mediaChanged();
            });
        }
        @JavascriptInterface public void log(String s) { // (connection changes and problems only)
            Activity a = on;
            if (a != null) DebugLog.add(a, DebugLog.EVENT, "Party call: " + s);
        }
    }
}
