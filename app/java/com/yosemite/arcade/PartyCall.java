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
    // RomM's netplay ICE servers (askIce): the list for the server iceFor (null: not known yet), and the server asked now
    private static JSONArray ice;
    private static String iceFor, iceAsking;
    private static final Map<String, String> inCall = new HashMap<>(); // player key -> name: others with the call on

    // ---- the party screen: camera pictures inside the member cards ---------------------------------------

    /** Who is heard / seen / talking in the call, by lower-case name ("@me": this device). Main thread. */
    static final class Person { boolean mic, cam, talk; }
    static final Map<String, Person> people = new HashMap<>();
    /** The party screen, told when people changed (main thread). */
    static Runnable peopleChanged;
    private static JSONObject cards;  // name -> {x, y, w, h, c, i, m} in design px of the screen; null: tiles float top right
    private static Activity cardsFor;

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
        js(SCRIPT);
        js("window.__arcCards(" + (cardMode() ? cards.toString() : "null") + ")");
        js("window.__arcMuted=" + new JSONArray(muted));
    }

    /** People you muted for yourself in this party (lower-case names): their voice stays off on this device. */
    static final java.util.Set<String> muted = new java.util.HashSet<>();

    static boolean isMuted(String name) { return name != null && muted.contains(name.toLowerCase(java.util.Locale.ROOT)); }

    static void mute(String name, boolean m) {
        if (name == null) return;
        if (m) muted.add(name.toLowerCase(java.util.Locale.ROOT)); else muted.remove(name.toLowerCase(java.util.Locale.ROOT));
        js("window.__arcMuted=" + new JSONArray(muted));
    }

    /** Lays the call page's tiles into the cards, adds the camera pill, avatar and mic badge, and reports who is
     *  heard and talking (ArcadeCall.people) every 300 ms. */
    private static final String SCRIPT = "(function(){if(window.__arcCards)return;"
            + "var MIC='<svg width=\"20\" height=\"20\" viewBox=\"0 0 24 24\" fill=\"none\" stroke-width=\"2\" stroke-linecap=\"round\" stroke-linejoin=\"round\">"
            + "<path d=\"M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1 -6 0v-5a3 3 0 0 1 3 -3zM5 11a7 7 0 0 0 14 0M12 18v3\"/></svg>';"
            + "var st=document.createElement('style');st.textContent="
            + "'body.cards #tiles{left:0;top:0;right:auto;width:100%;height:100%;display:block;padding:0}"
            + "body.cards .t{position:absolute;box-shadow:none;border-radius:22px 22px 0 0;transition:none}"
            + "body.cards .t span{display:none}body.cards .t.talk{box-shadow:none}"
            + "body.cards .t.talk::after{content:\"\";position:absolute;left:0;top:0;right:0;bottom:0;border:4px solid #3DDC97;border-bottom:0;border-radius:22px 22px 0 0}"
            + ".cp,.ca,.cm{display:none}"
            + "body.cards .cp{display:flex;position:absolute;left:12px;top:12px;height:28px;padding:0 10px;border-radius:14px;background:rgba(12,10,16,.6);color:#F5F3F8;font:700 14px sans-serif;align-items:center}"
            + ".cp i{width:8px;height:8px;border-radius:4px;background:#FF5C7A;display:block;margin-right:6px}"
            + "body.cards .ca{display:flex;position:absolute;left:12px;bottom:12px;width:44px;height:44px;border-radius:50%;box-sizing:border-box;border:3px solid #18151D;color:#fff;font:700 20px sans-serif;align-items:center;justify-content:center}"
            + "body.cards .cm{display:flex;position:absolute;right:12px;top:12px;width:36px;height:36px;border-radius:50%;background:rgba(12,10,16,.6);align-items:center;justify-content:center}"
            + "body.cards .cm.on{background:#3DDC97}';"
            + "document.head.appendChild(st);var L=null;"
            + "function nm(t){var id=t.id.slice(2);if(id==='me')return '@me';var o=peers[id];return o&&o.name?String(o.name).toLowerCase():'';}"
            + "function apply(){document.body.classList.toggle('cards',!!L);document.querySelectorAll('.t').forEach(function(t){"
            + "if(!L){t.style.left=t.style.top=t.style.width=t.style.height=t.style.display='';return;}"
            + "var c=L[nm(t)];if(!c){t.style.display='none';return;}"
            + "t.style.display='';t.style.left=c.x+'px';t.style.top=c.y+'px';t.style.width=c.w+'px';t.style.height=c.h+'px';"
            + "var p=t.querySelector('.cp');if(!p){p=document.createElement('div');p.className='cp';p.innerHTML='<i></i>Camera';t.appendChild(p);}"
            + "var a=t.querySelector('.ca');if(!a){a=document.createElement('div');a.className='ca';t.appendChild(a);}a.textContent=c.i||'';a.style.background=c.c||'#463E55';"
            + "var m=t.querySelector('.cm');if(!m){m=document.createElement('div');m.className='cm';m.innerHTML=MIC;t.appendChild(m);}"
            + "m.classList.toggle('on',!!c.m);m.firstChild.setAttribute('stroke',c.m?'#06251A':'#ADA5BB');});}"
            + "window.__arcCards=function(x){L=x;apply();};"
            + "new MutationObserver(apply).observe(document.getElementById('tiles'),{childList:true});"
            + "var an={},last='';"
            + "function level(id,tr){if(!tr)return 0;try{var x=an[id];if(!x||x.tr!==tr){if(!actx)actx=new AudioContext();"
            + "var s=actx.createMediaStreamSource(new MediaStream([tr]));var y=actx.createAnalyser();y.fftSize=512;s.connect(y);"
            + "x=an[id]={tr:tr,an:y,buf:new Uint8Array(512)};}x.an.getByteTimeDomainData(x.buf);var pk=0;"
            + "for(var i=0;i<x.buf.length;i++)pk=Math.max(pk,Math.abs(x.buf[i]-128));return pk;}catch(e){return 0;}}"
            + "setInterval(function(){var out=[],mu=window.__arcMuted||[];Object.keys(peers).forEach(function(k){var o=peers[k];"
            + "if(o.audio)o.audio.muted=mu.indexOf(String(o.name||'').toLowerCase())>=0;"
            + "var tr=o.audio&&o.audio.srcObject?o.audio.srcObject.getAudioTracks()[0]:null;"
            + "var mic=!!(tr&&tr.readyState==='live'&&!tr.muted)&&o.mic!==false;var t=document.getElementById('t-'+k);"
            + "var talk=mic&&(t?t.classList.contains('talk'):level(k,tr)>10);"
            + "out.push({n:String(o.name||''),mic:mic,cam:!!t,talk:talk});});"
            + "var me=document.getElementById('t-me');var mt=!!audioTrack&&level('me',audioTrack)>10;if(me)me.classList.toggle('talk',mt);"
            + "out.push({n:'@me',mic:!!audioTrack,cam:!!me,talk:mt});"
            + "var s=JSON.stringify(out);if(s!==last){last=s;try{ArcadeCall.people(s);}catch(e){}}},300);})()";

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
        if (web != null && web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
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
        muted.clear();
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

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private static final Runnable PEOPLE = () -> { if (active) peers(); }; // someone came or went in the hangout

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
                layoutCards();
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) {
                // only our own page, and only what Android already lets Yosemite Arcade use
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
    private static void askIce(android.content.Context c) {
        Store.Server sv = new Store(c).active();
        final String base = sv == null ? null : Library.known(sv);
        if (base == null || base.equals(iceAsking)) return;
        if (!base.equals(iceFor)) { ice = null; iceFor = base; } // (another server's list is no use here)
        if (ice != null) return;
        iceAsking = base;
        final android.content.Context app = c.getApplicationContext();
        Library.WORK.execute(() -> {
            JSONObject cfg = RommApi.json(base + "/api/config");
            JSONArray servers = cfg == null ? null : cfg.optJSONArray("EJS_NETPLAY_ICE_SERVERS");
            MAIN.post(() -> {
                if (!base.equals(iceAsking)) return; // forgotten meanwhile (the party ended), or another server's ask
                iceAsking = null;
                if (cfg == null) { // no answer: still unknown, asked again
                    MAIN.postDelayed(() -> { if (active && web != null) askIce(app); }, ICE_AGAIN_MS);
                    return;
                }
                ice = servers != null ? servers : new JSONArray(); // (none set in RomM: an answer too)
                config();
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
            lp.rightMargin = Math.round(56 * k);
        }
        root.addView(w, lp);
        w.setInitialScale(Math.round(100 * zoom)); // tiles in design px
        visible();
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
    }

    /** A trailer came up or went on the screen the call follows (TrailerPlayer): the floating strip hides or comes back. */
    static void trailer() { visible(); }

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
     * off on a TV. The same gate as between two games' cameras, the same cap (CameraSteps.GATE_CAP_MS), then it opens
     * all the same. True: it waits (media() is called again shortly). Main thread.
     */
    private static boolean camWaits(Activity a) {
        if (!LocalMedia.cameraBusy()) return false;
        long now = android.os.SystemClock.uptimeMillis();
        if (camWaitSince == 0) camWaitSince = now;
        if (CameraSteps.gate(true, now - camWaitSince) != CameraSteps.WAIT) {
            DebugLog.add(a, DebugLog.EVENT, "Party call: the game's camera still isn't closed after "
                    + CameraSteps.GATE_CAP_MS / 1000 + " s; opening anyway");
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
                        people.put(o.optString("n").toLowerCase(java.util.Locale.ROOT), p);
                    }
                } catch (Exception ignored) { }
                Runnable r = peopleChanged;
                if (r != null) r.run();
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
}
