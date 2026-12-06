package com.yosemite.arcade;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * The controller on the game screen of a phone or a tablet (never on a TV): the console's face from the phone pads
 * (app/assets/pad_*), played by finger with the phone page's own touch rules (pad_touch.js, in touchpad.html).
 *
 * To the game it is one more phone player: it takes a free seat in StreamInput, as a phone on the TV's Wi-Fi does,
 * so seats, extra seats, the party and "who is here" need nothing new. Held upright, the face sits at the bottom with
 * a small bar (Menu, Hide controller) and the picture above it, cut to the game's own shape (shape()). Sideways, the
 * sideways face lies see-through over the picture. A real controller pressed hides it and gives its seat back; a tap
 * on the picture brings it back.
 */
final class StreamTouchPad {
    /** Upright: at most this many screen dp per design px of a face (faces are drawn for a 390 dp wide phone). */
    private static final float MAX = 1.12f;
    private static final int BAR_DP = 44;

    private final StreamActivity a;
    private final WebView web;
    private final String fam;
    private final int faceH; // the upright face's height in design px
    private volatile int slot = -1;
    private boolean pageReady, shown, started;
    private String loaded = "";
    private String name = "Phone";
    /** Upright, while the keyboard is up (the chat's field): the pad sits this many px higher, on the keyboard. */
    private int lift;
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener keys = this::keyboard;
    /** The latest finger down not yet matched to a press: when Android read it, when our view got it (uptime ms, 0 = none). */
    private volatile long downAt, seenAt;
    /** A press counts for the delay only when it comes this soon after its finger down (a slide onto a button doesn't). */
    private static final long MATCH_MS = 250;
    private final TouchDelay delay = new TouchDelay();

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    StreamTouchPad(StreamActivity a, String slug) {
        this.a = a;
        fam = family(a, slug);
        int h = 272;
        try { h = new JSONObject(asset(a, "pad_" + fam + "_tall.json")).optInt("h", h); } catch (Exception ignored) { }
        faceH = h;
        if (a.store.debug()) WebView.setWebContentsDebuggingEnabled(true); // DevTools on the page (Debug mode)
        web = new WebView(a) {
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
                int act = e.getActionMasked();
                if (act == android.view.MotionEvent.ACTION_DOWN || act == android.view.MotionEvent.ACTION_POINTER_DOWN) {
                    downAt = e.getEventTime(); // when Android read the touch
                    seenAt = android.os.SystemClock.uptimeMillis(); // when our view got it
                }
                return super.dispatchTouchEvent(e);
            }
        };
        web.setBackgroundColor(Color.TRANSPARENT);
        web.getSettings().setJavaScriptEnabled(true);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // (focusable: the chat's field takes the keyboard. Controllers and Back are the game screen's before any view)
        web.setHapticFeedbackEnabled(false);
        web.addJavascriptInterface(new Bridge(), "ArcadePad");
        web.setVisibility(View.GONE);
        web.loadUrl("file:///android_asset/touchpad.html");
    }

    /** The pad's layer, to sit over the picture and under everything else on the game screen. */
    View view() { return web; }

    /** The game runs: the controller comes up, unless a real controller is already there. */
    void start() {
        if (started) return;
        started = true;
        // the game screen is full screen, so the keyboard lies over the chat's field: the pad moves up instead
        if (a.root != null) a.root.getViewTreeObserver().addOnGlobalLayoutListener(keys);
        boolean pad = false;
        for (int s = 0; s < PadBridge.SLOTS && a.pads != null; s++) pad |= a.pads.present(s);
        if (pad) refresh(); else show();
    }

    boolean shown() { return shown; }

    /** The seat the finger controller holds (0-based), or -1: for WHO'S HERE. */
    int slot() { return slot; }

    /** A tap on the picture, or the game menu's "Show controller": the controller back, on a seat of its own. */
    void show() {
        if (shown || !started) return;
        if (!claim()) {
            Overlays.notice(a, a.root, "Every player seat is in use");
            return;
        }
        shown = true;
        refresh();
    }

    /** Hide controller, or a real controller was pressed: gone, and its seat is free again. */
    void hide() {
        if (!shown) return;
        shown = false;
        if (pageReady) web.evaluateJavascript("TP.releaseAll()", null);
        release();
        refresh();
    }

    /**
     * Home on the face: everything held is let go first (as the bar's Menu button does), then the game menu opens
     * (upright, in the controller's place). Main thread.
     */
    private void home() {
        if (pageReady) web.evaluateJavascript("TP.releaseAll()", null);
        a.homePressed();
    }

    /** Nothing stays held (the app left the screen, the player stepped away); the seat is kept. Main thread. */
    void releaseAll() {
        if (pageReady) web.evaluateJavascript("TP.releaseAll()", null);
    }

    /** A real controller was used: it plays, the finger controller steps aside. */
    void controllerUsed() {
        if (shown) hide();
    }

    /** The stream connected again (a new StreamInput): our seat comes along, as the phones' do. */
    void reconnected(StreamInput in) {
        int s = slot;
        if (s >= 0 && in != null) in.externalConnect(s, name);
    }

    /** The game screen ends: the seat goes, the page goes. */
    void stop() {
        release();
        shown = false;
        if (a.root != null) a.root.getViewTreeObserver().removeOnGlobalLayoutListener(keys);
        try { web.destroy(); } catch (Exception ignored) { }
    }

    /** Upright, shown: the room the bar and the face take at the bottom, in px (0 when nothing is under the picture). */
    int height(int w, int h) {
        if (!visible() || h <= w) return 0;
        float d = a.getResources().getDisplayMetrics().density, s = Math.min(w / d / 390f, MAX);
        return Math.round((BAR_DP + faceH * s) * d);
    }

    /** Upright: the room the bar and the face take at the bottom when shown, in px, shown or not (the upright game menu's height). */
    int room(int w, int h) {
        float d = a.getResources().getDisplayMetrics().density, s = Math.min(Math.min(w, h) / d / 390f, MAX);
        return Math.round((BAR_DP + faceH * s) * d);
    }

    /** The keyboard came or went: upright, the pad rides on top of it (the picture behind may be covered meanwhile). */
    private void keyboard() {
        View r = a.root;
        if (r == null) return;
        int k = 0, h = r.getHeight();
        if (shown && h > r.getWidth()) {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsets in = r.getRootWindowInsets();
                if (in != null) k = in.getInsets(android.view.WindowInsets.Type.ime()).bottom;
            } else {
                android.graphics.Rect f = new android.graphics.Rect();
                r.getWindowVisibleDisplayFrame(f);
                int[] at = new int[2];
                r.getLocationOnScreen(at);
                k = at[1] + h - f.bottom;
            }
            if (k < h / 6) k = 0; // a navigation bar or a gap, not a keyboard
        }
        if (k == lift) return;
        lift = k;
        refresh();
    }

    private boolean visible() {
        return shown && a.playing && !a.ending && a.panel == null && (a.launch == null || a.launch.getVisibility() != View.VISIBLE);
    }

    /** Main thread: the face that fits the way the phone is held, shown or not, and where. */
    void refresh() {
        int w = a.root.getWidth(), h = a.root.getHeight();
        boolean on = visible() && w > 0 && h > 0;
        if (on) {
            boolean tall = h > w;
            ViewGroup.LayoutParams old = web.getLayoutParams();
            int ph = tall ? height(w, h) : ViewGroup.LayoutParams.MATCH_PARENT, up = tall ? lift : 0;
            if (!(old instanceof FrameLayout.LayoutParams) || old.height != ph || ((FrameLayout.LayoutParams) old).bottomMargin != up) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ph, Gravity.BOTTOM);
                lp.bottomMargin = up;
                web.setLayoutParams(lp);
            }
            load(tall);
        } else if (pageReady) web.evaluateJavascript("TP.releaseAll()", null);
        int v = on ? View.VISIBLE : View.GONE;
        if (web.getVisibility() != v) web.setVisibility(v);
    }

    private void load(boolean tall) {
        String key = fam + (tall ? "_tall" : "") + "|" + name;
        if (!pageReady || key.equals(loaded)) return;
        loaded = key;
        try {
            String f = "pad_" + fam + (tall ? "_tall" : "");
            String html = asset(a, f + ".html"), map = asset(a, f + ".json");
            JSONObject o = new JSONObject().put("tall", tall).put("max", MAX).put("name", label())
                    .put("mic", LocalMedia.hasMic(a)).put("cam", LocalMedia.hasCamera(a));
            web.evaluateJavascript("TP.load(" + JSONObject.quote(html) + "," + map + "," + o + ")", null);
            media();
        } catch (Exception e) {
            DebugLog.add(a, DebugLog.ERROR, "Touch controller: couldn't load " + fam + " (" + e + ")");
        }
    }

    /** Mic or camera went on or off (here or from the game menu): the bar shows it. Main thread. */
    void media() {
        if (!pageReady) return;
        web.evaluateJavascript("TP.media(" + a.mineOn(false) + "," + a.mineOn(true) + ")", null);
    }

    private String label() {
        int s = slot;
        return s < 0 ? "" : "Player " + a.seatOf(s);
    }

    /** A seat of our own: player 1 when no controller has it, else the first free one (as a phone gets). */
    private boolean claim() {
        StreamInput in = a.input;
        if (in == null) return false;
        if (slot >= 0) return true;
        String me = Hangout.me();
        name = me == null || me.isEmpty() ? "Phone" : me;
        int seats = in.roomForOne() ? in.seats() : 0;
        for (int s = 0; s < seats; s++) {
            if ((a.pads == null || !a.pads.present(s)) && !in.isExternal(s) && !a.party.guestHeld.contains(s + 1)) {
                slot = s;
                in.externalConnect(s, name);
                DebugLog.add(a, DebugLog.EVENT, "Touch controller: player " + a.seatOf(s) + " (" + fam + ")");
                loaded = ""; // the bar says the player number
                return true;
            }
        }
        return false;
    }

    private void release() {
        int s = slot;
        slot = -1;
        StreamInput in = a.input;
        if (s >= 0 && in != null) in.externalGone(s);
    }

    // ---- the picture's shape ------------------------------------------------------------------------------

    /**
     * The game's own picture inside the stream: {its width over its height, top and bottom of the part shown (0..1)}.
     * The stream is a 16:9 desktop with the game in the middle and black bars beside it; upright, only the game is
     * shown, full width. DS and 3DS upright show their top screen only (Michael's call); sideways both screens.
     * Consoles not listed are taken as 4:3; the wide ones as 16:9 (nothing cut).
     */
    static float[] shape(String slug, boolean upright) {
        if (slug == null) slug = "";
        switch (slug) {
            case "nds": case "nintendo-ds-lite": case "nintendo-dsi": case "nintendo-dsi-xl":
                return new float[]{256 / 384f, 0f, upright ? 0.5f : 1f};
            case "3ds": case "new-nintendo-3ds":
                return new float[]{400 / 480f, 0f, upright ? 0.5f : 1f};
            case "gb": case "gbc": case "game-boy-pocket": case "game-boy-light": case "gamegear":
                return new float[]{10 / 9f, 0f, 1f};
            case "gba": case "game-boy-adavance-sp": case "game-boy-micro": case "pokemon-mini":
                return new float[]{3 / 2f, 0f, 1f};
            case "lynx": case "atari-lynx-mkii": return new float[]{160 / 102f, 0f, 1f};
            case "wonderswan": case "wonderswan-color": case "swancrystal":
            case "pocket-challenge-v2": case "benesse-pocket-challenge-v2": return new float[]{224 / 144f, 0f, 1f};
            case "neo-geo-pocket": case "neo-geo-pocket-color": return new float[]{160 / 152f, 0f, 1f};
            case "virtualboy": return new float[]{384 / 224f, 0f, 1f};
            case "supervision": return new float[]{1f, 0f, 1f};
            case "vectrex": return new float[]{5 / 6f, 0f, 1f};
            // wider than 4:3 as the seats draw them (measured on the stream's picture, 2026-12-05)
            case "atari-st": return new float[]{16 / 10f, 0f, 1f};
            case "fairchild-channel-f": return new float[]{51 / 32f, 0f, 1f};
            case "intellivision": return new float[]{11 / 7f, 0f, 1f};
            case "sega-pico": return new float[]{10 / 7f, 0f, 1f};
            // with the seat's top/bottom border on (2026-12-06) the game is drawn 1316 of the 1920 wide
            case "sg1000": return new float[]{1316 / 1080f, 0f, 1f};
            case "ps3": case "ps4": case "switch": case "wii": case "wiiu": case "xbox360": case "psp":
            case "": return new float[]{16 / 9f, 0f, 1f};
            default: return new float[]{4 / 3f, 0f, 1f};
        }
    }

    // ---- assets ------------------------------------------------------------------------------------------

    private static String family(android.content.Context c, String slug) {
        try {
            String f = new JSONObject(asset(c, "pad_index.json")).optString(slug == null ? "" : slug, "Default");
            c.getAssets().open("pad_" + f + "_tall.json").close(); // (a family without an upright face: the default one)
            return f;
        } catch (Exception e) {
            return "Default";
        }
    }

    private static String asset(android.content.Context c, String name) throws java.io.IOException {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ---- from the page (a binder thread) -----------------------------------------------------------------

    /**
     * The first press value after a finger down (within MATCH_MS): measured to the moment its message goes out
     * (TouchDelay), and the down is used up. Null otherwise (nothing is measured).
     */
    private SelkiesSocket.Sent measure(float v) {
        long seen = seenAt, down = downAt;
        if (v == 0f || seen == 0 || android.os.SystemClock.uptimeMillis() - seen > MATCH_MS) return null;
        seenAt = 0;
        return at -> {
            if (delay.add(seen - down, at - seen) && a.store.debug()) {
                String line = delay.batchLine();
                a.main.post(() -> DebugLog.add(a, DebugLog.EVENT, line));
            }
        };
    }

    /** For the session's summary line: "" when nothing was pressed. */
    String delaySummary() { return delay.summary(); }

    private final class Bridge {
        @JavascriptInterface public void b(int i, float v) {
            if (i == 16) { if (v > 0 && slot >= 0) a.main.post(StreamTouchPad.this::home); return; } // Home: the app's, never the game's
            StreamInput in = a.input; int s = slot; if (in != null && s >= 0) in.externalInput(s, true, i, v, measure(v));
        }
        @JavascriptInterface public void a(int i, float v) { StreamInput in = a.input; int s = slot; if (in != null && s >= 0) in.externalInput(s, false, i, v, measure(v)); }
        @JavascriptInterface public void k(String key, int down) { StreamInput in = a.input; if (in != null && slot >= 0 && key != null) in.key(key, down == 1); }
        @JavascriptInterface public void m(int dx, int dy) {
            StreamInput in = a.input;
            if (in != null && slot >= 0) in.mouse(Math.max(-200, Math.min(200, dx)), Math.max(-200, Math.min(200, dy)));
        }
        @JavascriptInterface public void mb(int mask) { StreamInput in = a.input; if (in != null && slot >= 0) in.mouseButtons(mask & 7); }
        @JavascriptInterface public void buzz(int ms) {
            if (android.os.SystemClock.uptimeMillis() < rumbleUntil) return; // the game's rumble is on: a press buzz would cut it short
            vibrate(Math.max(1, Math.min(60, ms)));
        }
        @JavascriptInterface public void menu() { a.main.post(a::openMenu); }
        @JavascriptInterface public void hide() { a.main.post(StreamTouchPad.this::hide); }
        @JavascriptInterface public void mic() { a.main.post(() -> a.toggleMine(false, null)); }
        @JavascriptInterface public void cam() { a.main.post(() -> a.toggleMine(true, null)); }
        /** The chat panel: {to, lines} now. Waits for the main thread (the lists live there), briefly. */
        @JavascriptInterface public String chat() {
            final String[] r = {"{}"};
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            a.main.post(() -> {
                try { r[0] = new JSONObject().put("to", a.chatTo() == null ? JSONObject.NULL : a.chatTo()).put("lines", new org.json.JSONArray(a.chatLines())).toString(); }
                catch (Exception ignored) { }
                done.countDown();
            });
            try { done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) { }
            return r[0];
        }
        @JavascriptInterface public void say(String text) { a.main.post(() -> a.chatSay(text)); }
        @JavascriptInterface public void ready() { a.main.post(() -> { pageReady = true; loaded = ""; refresh(); }); }
    }

    /** Until when (uptime ms) the game's rumble runs: press buzzes wait. */
    private volatile long rumbleUntil;

    /**
     * The game's rumble ("rumble," on the stream, for this controller's seat): strong and weak motors 0..1 for ms.
     * Both 0 stops it. At most 400 ms at a time, as on the phone page. Main thread.
     */
    @SuppressWarnings("deprecation")
    void rumble(float strong, float weak, int ms) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) a.getSystemService(android.content.Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (strong <= 0f && weak <= 0f || ms <= 0) {
                rumbleUntil = 0;
                v.cancel();
                return;
            }
            ms = Math.min(400, ms);
            rumbleUntil = android.os.SystemClock.uptimeMillis() + ms;
            if (Build.VERSION.SDK_INT >= 26) {
                int amp = v.hasAmplitudeControl() ? rumbleAmplitude(strong, weak) : android.os.VibrationEffect.DEFAULT_AMPLITUDE;
                v.vibrate(android.os.VibrationEffect.createOneShot(ms, amp));
            } else v.vibrate(ms);
        } catch (Exception ignored) { }
    }

    /** One motor here: the strong motor counts fully, the weak one a little over half. 1..255. */
    static int rumbleAmplitude(float strong, float weak) {
        float s = Math.max(strong, weak * 0.6f);
        return Math.max(1, Math.min(255, Math.round(255 * s)));
    }

    @SuppressWarnings("deprecation")
    private void vibrate(int ms) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) a.getSystemService(android.content.Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(android.os.VibrationEffect.createOneShot(ms, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(ms);
        } catch (Exception ignored) { }
    }
}
