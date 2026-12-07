package com.yosemite.arcade;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * A console's controller face on a phone or tablet's own screen (never on a TV): the phone pads (app/assets/pad_*),
 * played by finger with the phone page's touch rules (pad_touch.js, in touchpad.html). The page, its bridge and the
 * face's sizes; where the presses go is the owner's ({@link Sink}). Used by StreamTouchPad (the controller in a game).
 */
final class TouchFace {
    /** Upright: at most this many screen dp per design px of a face (faces are drawn for a 390 dp wide phone). */
    static final float MAX = 1.12f;
    /** The bar over an upright face (Menu, Chat, Mic, Camera, Hide), in dp. */
    static final int BAR_DP = 44;

    /**
     * Where the face's presses and its bar go. Presses (button, axis, key, mouse, mouseButtons) come on the page's own
     * thread, as they happen; everything else on the main thread.
     */
    interface Sink {
        void button(int i, float v);
        void axis(int i, float v);
        void key(String key, boolean down);
        void mouse(int dx, int dy);
        void mouseButtons(int mask);
        void menu();
        void hide();
        void mic();
        void cam();
        /** The chat panel: {to, lines} as JSON text. */
        String chat();
        void say(String text);
        /** The page is ready for a face (and again after it reloaded). */
        void ready();
        /** The bar's Touch (shown with the option touch): the console's touch screen by finger on the picture, on or off. */
        default void touch() { }
        /** The bar's chat opened or closed (its Chat button, Back, Menu or Hide). */
        default void chatShown(boolean on) { }
        /** The page laid the bar out again and its right edge moved (barRight): what sits beside it moves too. */
        default void barMoved() { }
        /** The page laid the face out again and where a finger works it moved (keep): others' cameras are placed again. */
        default void keepMoved() { }
    }

    private final Activity a;
    private final Sink sink;
    private final WebView web;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean pageReady;
    private String loaded = "";
    /**
     * The latest finger down not yet matched to a press: when Android read it, when our view got it (uptime ms,
     * seenAt 0 = none). The owner reads them to measure a press's delay and sets seenAt to 0 when it used the down.
     */
    volatile long downAt, seenAt;
    /** Until when (uptime ms) the owner's game rumble runs: the face's press buzzes wait, so they don't cut it short. */
    volatile long rumbleUntil;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    TouchFace(Activity a, boolean debug, Sink sink) {
        this.a = a;
        this.sink = sink;
        if (debug) WebView.setWebContentsDebuggingEnabled(true); // DevTools on the page (Debug mode)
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
        // (focusable: the chat's field takes the keyboard. Controllers and Back are the screen's before any view)
        web.setHapticFeedbackEnabled(false);
        web.addJavascriptInterface(new Bridge(), "ArcadePad");
        web.setVisibility(View.GONE);
        web.loadUrl("file:///android_asset/touchpad.html");
    }

    WebView view() { return web; }

    boolean ready() { return pageReady; }

    /** The next load() puts the face in again even when it is the same. */
    void reload() { loaded = ""; }

    /**
     * Main thread: the face of a family ("pad_" + fam, "_tall" upright) with the page's options {tall, max, name, mic,
     * cam, solid, hide, touch, touchOn}. Nothing happens before the page is ready, or when the same face with the same options is in.
     * True when the face was put in now.
     */
    boolean load(String fam, boolean tall, JSONObject opts) {
        String f = "pad_" + fam + (tall ? "_tall" : "");
        String key = f + "|" + opts;
        if (!pageReady || key.equals(loaded)) return false;
        loaded = key;
        try {
            String html = asset(a, f + ".html"), map = asset(a, f + ".json");
            web.evaluateJavascript("TP.load(" + JSONObject.quote(html) + "," + map + "," + opts + ")", null);
            return true;
        } catch (Exception e) {
            DebugLog.add(a, DebugLog.ERROR, "Touch controller: couldn't load " + fam + " (" + e + ")");
            return false;
        }
    }

    /**
     * The bar's player in the page's options o: seat (1-based) is a chip in its seat colour that says "Player N", and
     * "PN" when the bar is too tight for the words (the page decides; with no room even for that it leaves it out, and
     * Hide keeps its place). seat 0: no seat, the plain words none instead (nothing when empty). Returns o.
     */
    static JSONObject player(JSONObject o, int seat, String none) throws org.json.JSONException {
        if (seat <= 0) return o.put("name", none == null ? "" : none);
        return o.put("name", "Player " + seat).put("short", "P" + seat)
                .put("seat", TogetherUi.hex(Look.SEATS[(seat - 1) % Look.SEATS.length]));
    }

    /** Mic and camera on or off in the bar. Main thread. */
    void media(boolean mic, boolean cam) {
        if (pageReady) web.evaluateJavascript("TP.media(" + mic + "," + cam + ")", null);
    }

    /** The bar's chat is open (the page says so as it opens and closes). Main thread. */
    private boolean chatOpen;

    /** The chat is open over the controller: Back closes it before anything else. Main thread. */
    boolean chatOpen() { return chatOpen && pageReady; }

    /** Closes the chat (Back while it is open). Main thread. */
    void closeChat() {
        chatOpen = false;
        if (pageReady) web.evaluateJavascript("TP.chat(false)", null);
    }

    /** Opens the chat (a tap on a message's strip). Main thread. */
    void openChat() {
        if (pageReady) web.evaluateJavascript("TP.chat(true)", null);
    }

    /** Lines not yet read, as a count on the bar's Chat button (0: none). Main thread. */
    private int unread;

    void unread(int n) {
        unread = Math.max(0, n);
        if (pageReady) web.evaluateJavascript("TP.unread(" + unread + ")", null);
    }

    /** Where the bar ends on the right (px from the view's left), as the page last laid it out; 0 before that. */
    private volatile int barRight;

    int barRight() { return barRight; }

    /**
     * Where a finger works the face, as the page last laid it out: {left, top, right, bottom} in the page's px (css px),
     * every control's touch area (pad_touch.js's own rules), its drawings and labels, and the bar. Empty before that.
     */
    private volatile float[][] keep = new float[0][];
    private String keepSaid = "";

    /**
     * Where a finger works the face now, in px of the owner's screen with the view's top left at left, top: what
     * others' camera tiles keep clear of (CameraPlace.clearOf). Whether the face shows is the owner's to say.
     */
    float[][] keep(int left, int top) {
        float d = a.getResources().getDisplayMetrics().density;
        float[][] k = keep, out = new float[k.length][];
        for (int i = 0; i < k.length; i++) out[i] = new float[]{left + k[i][0] * d, top + k[i][1] * d, left + k[i][2] * d, top + k[i][3] * d};
        return out;
    }

    /** The page's keep, [[l, t, r, b], ...] in css px; null for what can't be read. */
    static float[][] keepFrom(String json) {
        try {
            org.json.JSONArray a = new org.json.JSONArray(json);
            float[][] out = new float[a.length()][];
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONArray r = a.getJSONArray(i);
                out[i] = new float[]{(float) r.getDouble(0), (float) r.getDouble(1), (float) r.getDouble(2), (float) r.getDouble(3)};
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** Everything held is let go (the game gets the releases). Main thread. */
    void releaseAll() {
        if (pageReady) web.evaluateJavascript("TP.releaseAll()", null);
    }

    void destroy() {
        pageReady = false;
        try { web.destroy(); } catch (Exception ignored) { }
    }

    // ---- sizes ------------------------------------------------------------------------------------------

    /** The upright face's height in design px (from its touch map; 272 when it says nothing). */
    static int faceHeight(Context c, String fam) {
        int h = 272;
        try { h = new JSONObject(asset(c, "pad_" + fam + "_tall.json")).optInt("h", h); } catch (Exception ignored) { }
        return h;
    }

    /** Upright on a screen w px wide: the bar and the face, in px. */
    static int uprightHeight(Context c, int w, int faceH) {
        float d = c.getResources().getDisplayMetrics().density, s = Math.min(w / d / 390f, MAX);
        return Math.round((BAR_DP + faceH * s) * d);
    }

    /**
     * Under the picture on an open Fold or a tablet a face is never drawn smaller than this (screen dp per design px):
     * the smallest button (44 design px) stays 35 dp. Below it the picture gives way instead (narrower than the screen).
     */
    static final float MIN = 0.8f;

    /**
     * A window narrower than this (dp) is a phone's (upright, or a phone's half of a split screen): its face keeps a
     * phone's size and the picture gives way where the screen is short (a 16:9 phone, split screen). Only from this
     * width (an open Fold, a tablet) does the face shrink for a full-width picture.
     */
    static final int PHONE_DP = 600;

    /**
     * The face's scale (screen dp per design px) under the picture, on a window w x h px at density d whose top px
     * are kept clear (the camera cut-out), the picture of shape (its width over its height) at the top: as on a phone
     * of this width (drawn for 390 dp, at most MAX). A window PHONE_DP wide or more (an open Fold, a tablet) has it
     * smaller where that leaves the picture less than the full width (the face fits the room under a full-width
     * picture), never below MIN. Only the window's numbers count, the same every time for the same window and game:
     * no "is it a tablet" setting, no share of the height. On a phone it is uprightHeight's size, as it always was.
     */
    static float stackedScale(float d, int w, int h, int top, int faceH, float shape) {
        float hi = Math.min(w / d / 390f, MAX);
        if (faceH <= 0 || shape <= 0 || w / d < PHONE_DP) return hi;
        float fit = ((h - top - w / shape) / d - BAR_DP) / faceH; // what a full-width picture leaves
        return Math.max(Math.min(MIN, hi), Math.min(hi, fit));
    }

    /** The bar and the face under the picture (stackedScale), in px (rounded down: a full-width picture still fits). */
    static int stackedHeight(float d, int w, int h, int top, int faceH, float shape) {
        return (int) ((BAR_DP + faceH * stackedScale(d, w, h, top, faceH, shape)) * d);
    }

    /**
     * Upright, while the keyboard is up (the chat's field): how many px it covers at the bottom of root, so the face
     * can sit on it; 0 when there is none (or on: false, or sideways).
     */
    static int keyboard(View r, boolean on) {
        return on && r.getHeight() > r.getWidth() ? Device.keyboardHeight(r) : 0;
    }

    // ---- assets ------------------------------------------------------------------------------------------

    /** The console's pad family; "Default" when there is none, or it has no upright face. */
    static String family(Context c, String slug) {
        try {
            String f = new JSONObject(asset(c, "pad_index.json")).optString(slug == null ? "" : slug, "Default");
            c.getAssets().open("pad_" + f + "_tall.json").close(); // (a family without an upright face: the default one)
            return f;
        } catch (Exception e) {
            return "Default";
        }
    }

    /** True when the family's face has keyboard keys or a mouse pad (as StreamParty.padHasKeys reads it). */
    static boolean hasKeys(Context c, String fam) {
        try {
            String pad = asset(c, "pad_" + fam + ".json");
            return pad.contains("\"key:") || pad.contains("\"mouse:") || pad.contains("\"pointer\"");
        } catch (Exception e) {
            return false;
        }
    }

    static String asset(Context c, String name) throws java.io.IOException {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    @SuppressWarnings("deprecation")
    static void vibrate(Context c, int ms) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(android.os.VibrationEffect.createOneShot(ms, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(ms);
        } catch (Exception ignored) { }
    }

    // ---- from the page (a binder thread) -----------------------------------------------------------------

    private final class Bridge {
        @JavascriptInterface public void b(int i, float v) { sink.button(i, v); }
        @JavascriptInterface public void a(int i, float v) { sink.axis(i, v); }
        @JavascriptInterface public void k(String key, int down) { if (key != null) sink.key(key, down == 1); }
        @JavascriptInterface public void m(int dx, int dy) { sink.mouse(dx, dy); }
        @JavascriptInterface public void mb(int mask) { sink.mouseButtons(mask); }
        @JavascriptInterface public void buzz(int ms) {
            if (android.os.SystemClock.uptimeMillis() < rumbleUntil) return; // the game's rumble is on: a press buzz would cut it short
            vibrate(a, Math.max(1, Math.min(60, ms)));
        }
        @JavascriptInterface public void menu() { main.post(sink::menu); }
        @JavascriptInterface public void hide() { main.post(sink::hide); }
        @JavascriptInterface public void mic() { main.post(sink::mic); }
        @JavascriptInterface public void cam() { main.post(sink::cam); }
        @JavascriptInterface public void touch() { main.post(sink::touch); }
        /** The chat panel: {to, lines} now. Waits for the main thread (the lists live there), briefly. */
        @JavascriptInterface public String chat() {
            final String[] r = {"{}"};
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            main.post(() -> {
                try { String s = sink.chat(); if (s != null) r[0] = s; } catch (Exception ignored) { }
                done.countDown();
            });
            try { done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) { }
            return r[0];
        }
        @JavascriptInterface public void say(String text) { main.post(() -> sink.say(text)); }
        @JavascriptInterface public void chatShown(boolean on) { main.post(() -> { chatOpen = on; sink.chatShown(on); }); }
        /** The bar's right edge in the page's px (css px: dp). */
        @JavascriptInterface public void bar(float right) {
            int px = Math.round(right * a.getResources().getDisplayMetrics().density);
            if (px == barRight) return;
            barRight = px;
            main.post(sink::barMoved); // (the phone turned: the message strip is placed beside the new bar)
        }
        /** Where a finger works the face (keep), as the page laid it out: [[l, t, r, b], ...] in css px. */
        @JavascriptInterface public void keep(String json) {
            main.post(() -> {
                if (json == null || json.equals(keepSaid)) return;
                float[][] k = keepFrom(json);
                if (k == null) return;
                keepSaid = json;
                keep = k;
                sink.keepMoved();
            });
        }
        @JavascriptInterface public void ready() {
            main.post(() -> {
                pageReady = true;
                boolean was = chatOpen;
                chatOpen = false;
                loaded = "";
                keepSaid = ""; // (no face in the page yet: it says where its face is once one is in)
                keep = new float[0][];
                if (was) sink.chatShown(false); // (the page loaded again: its chat is closed)
                if (unread > 0) web.evaluateJavascript("TP.unread(" + unread + ")", null);
                sink.ready();
            });
        }
    }
}
