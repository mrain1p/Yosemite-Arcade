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
 * face's sizes; where the presses go is the owner's ({@link Sink}). Used by StreamTouchPad (the controller in a game) and PadActivity (the controller screen).
 */
final class TouchFace {
    /** Upright: at most this many screen dp per design px of a face (faces are drawn for a 390 dp wide phone). */
    static final float MAX = 1.12f;
    /** The bar over an upright face (Menu; Chat, Mic, Camera, Touch; the seat and the time), in dp. */
    static final int BAR_DP = 48;
    /** The chat's sheet under the bar, in dp: who it goes to, the field, and the room for what was said (least, wanted). */
    static final int CHAT_TO_DP = 26, CHAT_FIELD_DP = 52, CHAT_LINES_MIN_DP = 84, CHAT_LINES_DP = 150;
    /** The chat's sheet never takes more of the screen's height than this (some of the picture always shows). */
    static final float CHAT_MOST = 0.82f;
    /**
     * Comfort (Store.padLift, padBuzz, padSee): the upright face this many dp higher; a press's buzz; over the game, how
     * much of each cap's glass shows (touchpad.html --see, pad_kit.css: outlines and labels never fade; Normal is the
     * part kit's .62, 2026-12-13).
     */
    static final int[] LIFT_DP = {0, 24, 48};
    static final String[] LIFT_NAMES = {"Low", "Middle", "High"}, BUZZ_NAMES = {"Off", "Light", "Strong"}, SEE_NAMES = {"Faint", "Normal", "Solid"};
    static final float[] SEE = {.3f, .62f, .8f};
    /** Brightness (Store.padDim): how bright the face is drawn, both ways up (pad_touch.js PadTouch.DIM, VALUES.dim). */
    static final String[] DIM_NAMES = {"Bright", "Dim", "Dimmer"};
    /**
     * Spread (Store.padSpread): each hand's buttons as drawn, a thumb's reach in from the edge, closer, or halfway
     * between as drawn and closer (pad_touch.js; Medium is number 3, so a choice kept before means what it meant).
     */
    static final String[] SPREAD_NAMES = {"Wide", "Auto", "Close", "Medium"};
    /** The order a tap goes through Spread's values: Auto, then Wide, Medium, Close (pad_touch.js PadTouch.ORDER). */
    static final int[] SPREAD_ORDER = {1, 0, 3, 2};
    /** Size (Store.padSize): the face drawn at this much of a phone's size (pad_touch.js PadTouch.SIZE, the same). */
    static final float[] SIZE = {0.88f, 1f, 1.12f};
    static final String[] SIZE_NAMES = {"Smaller", "Normal", "Bigger"};

    /** The value after now for a setting of n values: the next in order (SPREAD_ORDER), or 0, 1, 2 with none. */
    static int next(int[] order, int now, int n) {
        if (order == null) return (now + 1) % n;
        int i = 0;
        while (i < order.length && order[i] != now) i++;
        return order[i >= order.length ? 0 : (i + 1) % order.length];
    }

    /** The player's Size choice as a factor (SIZE). */
    static float size(int choice) {
        return SIZE[Math.max(0, Math.min(SIZE.length - 1, choice))];
    }

    /**
     * A setting changed in the controller's settings strip (pad_touch.js PadTouch.band, the same words as the phone
     * page's): kept on this device. key: size, lift, see, dim, buzz (0..2), spread (0..3), look (1: the default pad). False
     * for a key this app doesn't know.
     */
    static boolean setPref(Store s, String key, int v) {
        int i = Math.max(0, Math.min(2, v));
        switch (key == null ? "" : key) {
            case "size": s.setPadSize(i); return true;
            case "spread": s.setPadSpread(Math.max(0, Math.min(SPREAD_NAMES.length - 1, v))); return true;
            case "lift": s.setPadLift(i); return true;
            case "pic": s.setPicPlace(i); return true;
            case "see": s.setPadSee(i); return true;
            case "dim": s.setPadDim(i); return true;
            case "buzz": s.setPadBuzz(i); return true;
            case "look": s.setPadPlain(v == 1); return true;
            default: return false;
        }
    }

    /**
     * The settings the page shows in its strip, into a face's options: size, spread, lift, see, buzz, look (1: the
     * default pad), and the console's own look by name (console: "" when the console has none of its own).
     */
    static JSONObject prefs(Context c, Store s, String consoleFam, JSONObject o) throws org.json.JSONException {
        String name = "";
        if (!"Default".equals(consoleFam)) {
            try { name = new JSONObject(asset(c, "pad_" + consoleFam + ".json")).optString("name", consoleFam); } catch (Exception e) { name = consoleFam; }
        }
        return o.put("size", s.padSize()).put("spread", s.padSpread()).put("pLift", s.padLift()).put("pSee", s.padSee()).put("pDim", s.padDim())
                .put("buzz", s.padBuzz()).put("look", s.padPlain() ? 1 : 0).put("console", name);
    }

    /** The face to show for a console's family: the default pad when the player chose it (Store.padPlain). */
    static String shown(Store s, String consoleFam) {
        return s.padPlain() ? "Default" : consoleFam;
    }
    /** The keyboard's height in dp before this device showed its own (Store.padKeyboard keeps the real one). */
    static final int KEYBOARD_DP = 290;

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
        /** The bar's Touch (shown with the bar's touch): the console's touch screen by finger on the picture, on or off. */
        default void touch() { }
        /**
         * The bar's chat opened or closed (its Chat button, Back, Menu or Hide). Upright it is a sheet in the face's
         * place: the owner gives the page its room (chatSheet), or takes it back.
         */
        default void chatShown(boolean on) { }
        /** The page laid the bar out again and its right edge moved (barRight): what sits beside it moves too. */
        default void barMoved() { }
        /** The page laid the face out again and where a finger works it moved (keep): others' cameras are placed again. */
        default void keepMoved() { }
        /** A setting changed in the page's settings strip (setPref keeps it): the owner lays the face out again. */
        default void pref(String key, int v) { }
    }

    private final Activity a;
    private final Sink sink;
    private WebView web; // (made again when its page process dies)
    private boolean gone;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean pageReady;
    private String loaded = "", barSent = "";
    private int overSent;
    /**
     * The latest finger down not yet matched to a press: when Android read it, when our view got it (uptime ms,
     * seenAt 0 = none). The owner reads them to measure a press's delay and sets seenAt to 0 when it used the down.
     */
    volatile long downAt, seenAt;
    /** Until when (uptime ms) the owner's game rumble runs: the face's press buzzes wait, so they don't cut it short. */
    volatile long rumbleUntil;
    /** How strongly a press buzzes (Store.padBuzz: 0 off, 1 light, 2 strong); the owner sets it. */
    volatile int buzz = 1;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    TouchFace(Activity a, boolean debug, Sink sink) {
        this.a = a;
        this.sink = sink;
        if (debug) WebView.setWebContentsDebuggingEnabled(true); // DevTools on the page (Debug mode)
        // the chat's field never moves the window: its sheet is sized for the keyboard, which slides over the quick pad
        // (Android 11+, where the keyboard's height is still told; older ones keep their own way)
        if (Build.VERSION.SDK_INT >= 30) a.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        web = make();
    }

    /** The page's view, loading the page. */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private WebView make() {
        final WebView web = new WebView(a) {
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
        // the page's process died (memory, a web view update): without an answer Android closes the whole app, with the
        // game left on its console. The page is made again in its place; it starts from nothing (Bridge.ready).
        web.setWebViewClient(new android.webkit.WebViewClient() {
            // this view carries a native interface (presses, chat, mic and camera): it stays on its own page
            @SuppressWarnings("deprecation")
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return url == null || !url.startsWith("file:///android_asset/");
            }
            @Override public boolean onRenderProcessGone(final WebView view, android.webkit.RenderProcessGoneDetail d) {
                a.runOnUiThread(() -> again(view));
                return true;
            }
        });
        web.loadUrl("file:///android_asset/touchpad.html");
        return web;
    }

    private void again(WebView dead) {
        if (gone || dead != web) { try { dead.destroy(); } catch (Exception ignored) { } return; }
        DebugLog.add(a, DebugLog.CRASH, "Touch controller: its page stopped; made again");
        letGoHeld(); // (what its fingers held is let go in the game now, not when the new page is ready)
        android.view.ViewParent p = dead.getParent();
        WebView fresh = make();
        fresh.setVisibility(dead.getVisibility());
        if (p instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) p;
            int at = g.indexOfChild(dead);
            android.view.ViewGroup.LayoutParams lp = dead.getLayoutParams();
            g.removeView(dead);
            g.addView(fresh, at, lp);
        }
        web = fresh;
        try { dead.destroy(); } catch (Exception ignored) { }
    }

    WebView view() { return web; }

    boolean ready() { return pageReady; }

    /** Opens the controller's settings strip on the page (its controller button does the same). Main thread. */
    void settings() {
        if (pageReady) web.evaluateJavascript("TP.settings && TP.settings(true)", null);
    }

    /** The next load() puts the face in again even when it is the same. */
    void reload() { loaded = ""; }

    /**
     * Main thread: the face of a family ("pad_" + fam, "_tall" upright) with the page's options {tall, max, solid,
     * hide, lift, see}. Nothing happens before the page is ready, or when the same face with the same options is in.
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
     * The bar's player in the bar's state o (bar): seat (1-based) is a chip in its seat colour that says "Player N", and
     * "PN" when the bar is too tight for the words (the page decides; with no room even for that it leaves it out).
     * seat 0: no seat, the plain words none instead (nothing when empty). Returns o.
     */
    /**
     * How a console's touch screen is touched with Touch on (pad_touch.js PadTouch.touchKind, the same): "stylus" the DS
     * (melonDS's own pointer by the right stick and R2: any player, any TV), "mouse" the 3DS, Switch and Vita (the TV
     * moves its ring and touches with its own mouse: the TV that started the game), null none.
     */
    static String touchKind(String slug) {
        if (slug == null) return null;
        switch (slug) {
            case "nds": case "nintendo-ds-lite": case "nintendo-dsi": case "nintendo-dsi-xl": return "stylus";
            case "3ds": case "new-nintendo-3ds": case "switch": case "psvita": return "mouse";
            default: return null;
        }
    }

    static JSONObject player(JSONObject o, int seat, String none) throws org.json.JSONException {
        if (seat <= 0) return o.put("name", none == null ? "" : none);
        return o.put("name", "Player " + seat).put("short", "P" + seat)
                .put("seat", TogetherUi.hex(Look.SEATS[(seat - 1) % Look.SEATS.length]));
    }

    /**
     * What the bar shows now (touchpad.html, TP.bar): the player (player()), the time, whether there is anyone to talk
     * to, unread lines, Mic and Camera and whether they are on, Touch, and whether the game menu is open (only the bar
     * is left then). The face stays as it is. Sent only when something changed. Main thread.
     */
    void bar(JSONObject o) {
        String s = o.toString();
        if (!pageReady || s.equals(barSent)) return;
        barSent = s;
        web.evaluateJavascript("TP.bar(" + s + ")", null);
    }

    /** The time for the bar, as this device shows it ("9:41", "9:41 PM"). */
    static String clock(Context c) {
        return android.text.format.DateFormat.getTimeFormat(c).format(new java.util.Date());
    }

    /** The keyboard's height in dp: the chat's quick pad is as tall, so the keyboard covers that and nothing else. Main thread. */
    void keyboard(int dp) {
        if (pageReady && dp > 0) web.evaluateJavascript("TP.keyboard(" + dp + ")", null);
    }

    /**
     * Sideways, where the chat is a panel beside the game and not a sheet, and upright where it is brief (chatBrief):
     * the keyboard covers this many dp at the bottom (0: none), and the chat ends above it so its field stays in view.
     * Main thread.
     */
    void keyboardOver(int dp) {
        if (!pageReady || dp == overSent) return;
        overSent = dp;
        web.evaluateJavascript("TP.keyboardOver(" + dp + ")", null);
    }

    /** The page's chat is brief (chatBrief), as last told; null: not told since the page was (re)loaded. */
    private Boolean briefSent;

    /**
     * Upright over a game: the chat's sheet is brief (chatBrief: the whole sheet doesn't fit under the picture), or
     * whole. Told only when it changes. Main thread.
     */
    void chatBrief(boolean on) {
        if (!pageReady || Boolean.valueOf(on).equals(briefSent)) return;
        briefSent = on;
        web.evaluateJavascript("TP.chatBrief(" + on + ")", null);
    }

    /** The upright face's lift for a comfort choice (Store.padLift), in px. */
    static int liftPx(Context c, int choice) {
        return Math.round(LIFT_DP[Math.max(0, Math.min(LIFT_DP.length - 1, choice))] * c.getResources().getDisplayMetrics().density);
    }

    /**
     * What a finger did on the face, felt as strongly as the player chose (buzz: Off, Light, Strong): kind is one of
     * BUZZ_KINDS (pad_touch.js says which). Not while the game's own rumble runs (it would cut it short). Any thread.
     */
    void buzz(String kind) {
        int level = buzz;
        if (level <= 0 || android.os.SystemClock.uptimeMillis() < rumbleUntil) return;
        play(buzzFor(kind, level, Build.VERSION.SDK_INT));
    }

    /**
     * What a finger did, as pad_touch.js names it: a button down, a finger lifted off a button or the D-pad, the D-pad
     * onto a new direction, a thumb onto a stick (or onto the touch screen), the Touch pad held to draw.
     */
    static final String[] BUZZ_KINDS = {"press", "release", "dir", "stick", "hold"};
    /** VibrationEffect's predefined effects (API 29+), by number: the phone's own tuned click and tick. */
    static final int EFFECT_CLICK = 0, EFFECT_TICK = 2, EFFECT_HEAVY_CLICK = 5;

    /**
     * One vibration: effect, the phone's own predefined effect (API 29+; -1: none, a pulse instead), else a pulse of
     * ms at amp (1..255; below Android 8 only its length counts); ms 0 and no effect: nothing. onlyIfReal: play the
     * effect only where the phone says it has it for real (Android 11+), never its stand-in (a buzz, for a release).
     */
    static final class Buzz {
        final int effect, ms, amp;
        final boolean onlyIfReal;
        Buzz(int effect, int ms, int amp, boolean onlyIfReal) { this.effect = effect; this.ms = ms; this.amp = amp; this.onlyIfReal = onlyIfReal; }
    }

    /**
     * The vibration for what a finger did (kind: BUZZ_KINDS; anything else counts as a press) at the player's level
     * (1 Light, 2 Strong) on Android sdk. Android 10+: the phone's own click and tick (a press a click, Strong a heavy
     * one; a new direction and a thumb onto a stick a tick, Strong a click; the Touch pad held a heavy click; a release
     * a tick where the phone has a real one, else nothing). Older: a pulse as short as a key's click, never over 20 ms
     * (longer only buzzes), Strong a little longer and, where the motor can, stronger; a release nothing. The
     * phone page does the same with the browser's pulses (phone.html BUZZ_MS).
     */
    static Buzz buzzFor(String kind, int level, int sdk) {
        boolean strong = level >= 2;
        String k = kind == null ? "press" : kind;
        if (sdk >= 29) {
            switch (k) {
                case "release": return new Buzz(EFFECT_TICK, 0, 0, true);
                case "dir": case "stick": return new Buzz(strong ? EFFECT_CLICK : EFFECT_TICK, 0, 0, false);
                case "hold": return new Buzz(EFFECT_HEAVY_CLICK, 0, 0, false);
                default: return new Buzz(strong ? EFFECT_HEAVY_CLICK : EFFECT_CLICK, 0, 0, false);
            }
        }
        switch (k) {
            case "release": return new Buzz(-1, 0, 0, false);
            case "dir": return new Buzz(-1, strong ? 12 : 10, strong ? 220 : 120, false);
            case "stick": return new Buzz(-1, strong ? 10 : 8, strong ? 200 : 100, false);
            case "hold": return new Buzz(-1, 20, 255, false);
            default: return new Buzz(-1, strong ? 14 : 12, strong ? 255 : 160, false);
        }
    }

    private volatile android.os.Vibrator vibrator;

    /** Plays b on this phone's motor. Any thread. */
    @SuppressWarnings("deprecation")
    private void play(Buzz b) {
        try {
            android.os.Vibrator v = vibrator;
            if (v == null) vibrator = v = (android.os.Vibrator) a.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (b.effect >= 0 && Build.VERSION.SDK_INT >= 29) {
                if (b.onlyIfReal && (Build.VERSION.SDK_INT < 30 || v.areAllEffectsSupported(b.effect) != android.os.Vibrator.VIBRATION_EFFECT_SUPPORT_YES)) return;
                v.vibrate(android.os.VibrationEffect.createPredefined(b.effect));
            } else if (b.ms > 0) {
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(android.os.VibrationEffect.createOneShot(b.ms, v.hasAmplitudeControl() ? b.amp : android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                else v.vibrate(b.ms);
            }
        } catch (Exception ignored) { }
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
    float[][] keep(int left, int top) { return px(keep, left, top); }

    /**
     * A face loaded with shell (the console's body all over the screen): the owner's picture, behind this view, shows
     * through it at {left, top, width, height} px of this view; null: nowhere. Said again after the page loads a face.
     */
    void hole(int[] at) {
        float d = a.getResources().getDisplayMetrics().density;
        String s = at == null ? "0,0,0,0" : at[0] / d + "," + at[1] / d + "," + at[2] / d + "," + at[3] / d;
        if (!pageReady || s.equals(holeSaid)) return;
        holeSaid = s;
        web.evaluateJavascript("TP.hole && TP.hole(" + s + ")", null);
    }

    private String holeSaid;

    /**
     * What is drawn of the face and its bar, a little around each (the page's DRAWN_OFF), in px as keep's: smaller than
     * keep, whose touch areas reach well past a control. A touch screen shown beside the controls comes up to these
     * (PadScreen.between), and a finger on it that is on none of them is the screen's. Empty before the page says it.
     */
    float[][] drawn(int left, int top) { return px(drawn, left, top); }

    /** The same without the page's own bar, its line and its settings strip: the face's controls alone. */
    float[][] drawnFace(int left, int top) { return px(drawnFace, left, top); }

    private volatile float[][] drawn = new float[0][], drawnFace = new float[0][];

    private float[][] px(float[][] k, int left, int top) {
        float d = a.getResources().getDisplayMetrics().density;
        float[][] out = new float[k.length][];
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

    /**
     * What the page holds right now, as it last said it (the page says every change, in order: Bridge): buttons and
     * axes by index, keys by name, the mouse buttons. Read and written, and passed on to the owner, holding `said`,
     * so a lift on the page's thread and sayHeld on the main thread never cross.
     */
    private final float[] heldB = new float[32], heldA = new float[4];
    private final java.util.Set<String> heldK = new java.util.HashSet<>();
    private int heldM;
    private final Object said = new Object();

    /**
     * The owner hears again every button and stick held right now (a new connection to the game counts nothing as
     * pressed: StreamInput.externalConnect). A finger lifted meanwhile is not among them; a page that is gone or was
     * made again holds nothing (letGoHeld). Never Home: it is a press, not a hold. Any thread.
     */
    void sayHeld() {
        synchronized (said) {
            for (int i = 0; i < heldB.length; i++) if (heldB[i] != 0f && i != 16) sink.button(i, heldB[i]);
            for (int i = 0; i < heldA.length; i++) if (heldA[i] != 0f) sink.axis(i, heldA[i]);
        }
    }

    /**
     * The page is gone or starts again from nothing (its process died, it loaded again): what it held is let go at
     * the owner, since the page will never say the lift. Any thread.
     */
    private void letGoHeld() {
        synchronized (said) {
            for (int i = 0; i < heldB.length; i++) if (heldB[i] != 0f) { heldB[i] = 0f; if (i != 16) sink.button(i, 0f); }
            for (int i = 0; i < heldA.length; i++) if (heldA[i] != 0f) { heldA[i] = 0f; sink.axis(i, 0f); }
            for (String k : heldK) sink.key(k, false);
            heldK.clear();
            if (heldM != 0) { heldM = 0; sink.mouseButtons(0); }
        }
    }

    void destroy() {
        gone = true;
        pageReady = false;
        try { web.destroy(); } catch (Exception ignored) { }
    }

    // ---- sizes ------------------------------------------------------------------------------------------

    /** The upright face's height in design px (from its touch map; 272 when it says nothing). */
    static int faceHeight(Context c, String fam) { return faceHeight(c, fam, false); }

    /**
     * The same, and with noPad the face's touch pad and Touch key left out (the game's picture is on this phone: its
     * touch screen is touched on the picture, the bar's Touch; touchpad.html leaves them out of the drawing): the face
     * then ends where its last control does (withoutScreenPad).
     */
    static int faceHeight(Context c, String fam, boolean noPad) {
        int h = 272;
        try {
            JSONObject m = new JSONObject(asset(c, "pad_" + fam + "_tall.json"));
            h = m.optInt("h", h);
            if (!noPad) return h;
            org.json.JSONArray cs = m.optJSONArray("controls");
            java.util.List<double[]> pads = new java.util.ArrayList<>(); // {side, top, bottom} of each pad left out
            boolean any = false;
            for (int i = 0; cs != null && i < cs.length(); i++) {
                JSONObject k = cs.getJSONObject(i);
                if (!screenPad(k.optString("t"), k.optString("idx"))) continue;
                any = true;
                double y = k.optDouble("y"), ph = k.optDouble("h", 0);
                if ("trackpad".equals(k.optString("t"))) pads.add(new double[]{k.optString("side").hashCode(), y - ph / 2, y + ph / 2});
            }
            java.util.List<Integer> kept = new java.util.ArrayList<>();
            for (int i = 0; any && i < cs.length(); i++) {
                JSONObject k = cs.getJSONObject(i);
                if (screenPad(k.optString("t"), k.optString("idx"))) continue;
                double size = k.has("s") ? k.optDouble("s") : k.has("B") ? k.optDouble("B") : k.has("d") ? k.optDouble("d") : k.optDouble("h", 0);
                double y = k.optDouble("y"), up = 0;
                for (double[] g : pads) up += risesBy(k.optString("side").hashCode() == g[0], y - size / 2, g[1], g[2]);
                kept.add((int) Math.ceil(y - up + size / 2));
            }
            if (any) h = withoutScreenPad(h, kept);
        } catch (Exception ignored) { }
        return h;
    }

    /** A face's control that is there for touching a console's touch screen from a phone beside a TV: its pad, its Touch key. */
    static boolean screenPad(String type, String idx) {
        return ("trackpad".equals(type) && "pointer".equals(idx)) || ("key".equals(type) && idx != null && idx.startsWith("mouse:"));
    }

    /**
     * How far up a control moves when a touch pad (from padTop to padBottom, design px) is left out: by the pad's
     * height when it sits wholly below the pad on the pad's side (the 3DS's Select and Start under its pad), else not
     * at all. touchpad.html leaveOutScreenPad moves the drawing the same way.
     */
    static double risesBy(boolean sameSide, double top, double padTop, double padBottom) {
        return sameSide && top >= padBottom ? padBottom - padTop : 0;
    }

    /** Below the last control an upright face keeps 43 design px (the Switch face: 398 tall, controls ending at 355). */
    static final int BELOW_LAST = 43;

    /** An upright face h tall without its touch row: it ends BELOW_LAST under the lowest bottom left, never taller than it was. */
    static int withoutScreenPad(int h, java.util.List<Integer> bottoms) {
        int last = 0;
        for (int b : bottoms) last = Math.max(last, b);
        return last <= 0 ? h : Math.min(h, last + BELOW_LAST);
    }

    /** Upright on a screen w px wide: the bar and the face, in px. */
    static int uprightHeight(Context c, int w, int faceH, int size) {
        float d = c.getResources().getDisplayMetrics().density, s = Math.min(w / d / 390f, MAX) * size(size);
        return Math.round((BAR_DP + faceH * s) * d);
    }

    /**
     * Under the picture on an open Fold or a tablet a face is never drawn smaller than this (screen dp per design px):
     * the smallest button (44 design px) stays 35 dp. Below it the picture gives way instead (narrower than the screen).
     */
    static final float MIN = 0.8f;

    /**
     * A window narrower than this (dp) is a phone's (upright, or a phone's half of a split screen): its face shrinks
     * for a full-width picture only down to PHONE_GIVE of a phone's size, then the picture gives way (a 16:9 phone,
     * split screen). From this width (an open Fold, a tablet) the face may shrink down to MIN.
     */
    static final int PHONE_DP = 600;
    /** On a phone the face gives up at most this much of its size (0.88: a 44 button stays about 38 dp) before the picture narrows. */
    static final float PHONE_GIVE = 0.88f;

    /**
     * The face's scale (screen dp per design px) under the picture, on a window w x h px at density d whose top px
     * are kept clear (the camera cut-out), the picture of shape (its width over its height) at the top: as on a phone
     * of this width (drawn for 390 dp, at most MAX), smaller where that leaves the picture less than the full width
     * (the face fits the room under a full-width picture): on a phone never below PHONE_GIVE of that size, on a
     * wider window (PHONE_DP) never below MIN. A picture narrower than the screen is the last resort. Only the
     * window's numbers count, the same every time for the same window and game: no "is it a tablet" setting.
     */
    static float stackedScale(float d, int w, int h, int top, int faceH, float shape) {
        return stackedScale(d, w, h, top, faceH, shape, 1);
    }

    /**
     * stackedScale for the player's Size choice (SIZE): the Normal size this window gives, times the choice. Normal
     * keeps the picture its full width where it can (above); Bigger is always bigger and Smaller always smaller than
     * that, also where the room under a full-width picture is what sizes the face (an open Fold): there Bigger narrows
     * the picture a little and Smaller leaves room between them. (It used to cap only the phone's size, which the room
     * under the picture never reached on a Fold: all three sizes drew the same face.)
     */
    static float stackedScale(float d, int w, int h, int top, int faceH, float shape, int size) {
        float hi = Math.min(w / d / 390f, MAX);
        if (faceH <= 0 || shape <= 0) return hi * size(size);
        float fit = ((h - top - w / shape) / d - BAR_DP) / faceH; // what a full-width picture leaves
        float lo = w / d < PHONE_DP ? hi * PHONE_GIVE : Math.min(MIN, hi);
        return Math.max(lo, Math.min(hi, fit)) * size(size);
    }

    /** The bar and the face under the picture (stackedScale), in px (rounded down: a full-width picture still fits). */
    static int stackedHeight(float d, int w, int h, int top, int faceH, float shape) {
        return stackedHeight(d, w, h, top, faceH, shape, 1);
    }

    static int stackedHeight(float d, int w, int h, int top, int faceH, float shape, int size) {
        return (int) ((BAR_DP + faceH * stackedScale(d, w, h, top, faceH, shape, size)) * d);
    }

    /**
     * Stacked: the controller's whole room at the bottom in px (its view, from the bar to the screen's foot) for the
     * player's Size and Height (lift px, liftPx): the face is sized for the window less the lift, and the lift stays
     * under the face, inside the controller's own panel (touchpad.html draws the face's body down to the foot): the
     * controls sit that much higher with no dead strip under them.
     */
    static int stackedRoom(float d, int w, int h, int top, int faceH, float shape, int size, int lift) {
        return stackedHeight(d, w, h - lift, top, faceH, shape, size) + lift;
    }

    /** The bar alone, in px. */
    static int barPx(Context c) {
        return Math.round(BAR_DP * c.getResources().getDisplayMetrics().density);
    }

    /**
     * Upright with the chat open: the height in px of the bar and the chat's sheet on a screen h px high at density d.
     * The sheet holds who it goes to, what was said, the field, and the quick pad, which is as tall as the keyboard
     * (kb px) that slides over it: so nothing moves when typing starts. It stands in the controller's place (pad px,
     * never shorter than that) and takes the empty room above it, up to the picture's foot (free: px from there to the
     * screen's foot; 0 = not known, or nothing above to keep clear of): what was said gets CHAT_LINES_DP where that
     * fits, at least CHAT_LINES_MIN_DP. Where even the least doesn't fit, the sheet reaches over what is above it
     * (the controller screen's header), never over more than CHAT_MOST of the screen. Over a game's picture the
     * sheet is brief there instead (chatBrief, briefSheet; GameLayout.chatSheet), and the picture never moves for it.
     */
    static int chatSheet(float d, int h, int kb, int pad, int free) {
        int fixed = Math.round((BAR_DP + CHAT_TO_DP + CHAT_FIELD_DP) * d) + kb;
        int least = chatLeast(d, kb), want = fixed + Math.round(CHAT_LINES_DP * d);
        int sheet = Math.max(least, free > 0 ? Math.min(want, free) : want);
        return Math.min(Math.max(sheet, pad), Math.max(pad, Math.round(h * CHAT_MOST)));
    }

    /** The least the whole chat sheet takes in px (chatSheet): the bar, who it goes to, a few lines, the field, and the quick pad as tall as the keyboard (kb px). */
    static int chatLeast(float d, int kb) {
        return Math.round((BAR_DP + CHAT_TO_DP + CHAT_FIELD_DP) * d) + kb + Math.round(CHAT_LINES_MIN_DP * d);
    }

    /**
     * Over a game the whole sheet doesn't fit under the picture (free px from the picture's foot to the screen's foot
     * is less than its least, chatLeast: an open Fold, whose picture takes the full width, or a picture taller than
     * wide): the chat is brief there instead (touchpad.html #chat.brief: the reactions in one line above the field, no
     * phrase pad), in the room under the picture, and never over it while nobody types (briefSheet).
     */
    static boolean chatBrief(float d, int kb, int free) {
        return free > 0 && free < chatLeast(d, kb);
    }

    /**
     * The brief chat's height in px, the bar with it: all the room under the picture (free px; never less than the
     * controller's own, pad px). While the keyboard is up (up px over the screen's foot; 0: down), it ends above the
     * keyboard with the bar, a few lines and the field (who it goes to and the reactions step aside: TP.keyboardOver),
     * so only then does it reach over the picture's foot, as far as that needs.
     */
    static int briefSheet(float d, int pad, int free, int up) {
        int rest = Math.max(pad, free);
        return up > 0 ? Math.max(rest, Math.round((BAR_DP + CHAT_LINES_MIN_DP + CHAT_FIELD_DP) * d) + up) : rest;
    }

    /**
     * The keyboard is up while the chat's sheet is open: its height in px when it is not the one the quick pad was
     * sized for (known px; a few px apart is the same), else 0.
     */
    static int keyboardNow(View r, int known) {
        int k = Device.keyboardHeight(r);
        return k > 0 && Math.abs(k - known) > 6 ? k : 0;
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
        // (each change is kept as it is passed on: what the page holds now, sayHeld / letGoHeld)
        @JavascriptInterface public void b(int i, float v) {
            synchronized (said) { if (i >= 0 && i < heldB.length) heldB[i] = v; sink.button(i, v); }
        }
        @JavascriptInterface public void a(int i, float v) {
            synchronized (said) { if (i >= 0 && i < heldA.length) heldA[i] = v; sink.axis(i, v); }
        }
        @JavascriptInterface public void k(String key, int down) {
            if (key == null) return;
            synchronized (said) { if (down == 1) heldK.add(key); else heldK.remove(key); sink.key(key, down == 1); }
        }
        @JavascriptInterface public void m(int dx, int dy) { sink.mouse(dx, dy); }
        @JavascriptInterface public void mb(int mask) {
            synchronized (said) { heldM = mask; sink.mouseButtons(mask); }
        }
        @JavascriptInterface public void buzz(String kind) { TouchFace.this.buzz(kind); }
        @JavascriptInterface public void menu() { main.post(sink::menu); }
        @JavascriptInterface public void hide() { main.post(sink::hide); }
        @JavascriptInterface public void mic() { main.post(sink::mic); }
        @JavascriptInterface public void cam() { main.post(sink::cam); }
        @JavascriptInterface public void touch() { main.post(sink::touch); }
        @JavascriptInterface public void pref(String key, int v) { main.post(() -> sink.pref(key, v)); }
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
        /**
         * What is drawn of the face and the bar (drawn), as the page laid it out: [[l, t, r, b], ...] in css px; the
         * last own of them are the page's own (the bar, the line that brings it back, the settings strip).
         */
        @JavascriptInterface public void drawn(String json, int own) {
            main.post(() -> {
                float[][] k = json == null ? null : keepFrom(json);
                if (k == null) return;
                drawn = k;
                drawnFace = java.util.Arrays.copyOf(k, Math.max(0, k.length - Math.max(0, own)));
            });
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
            letGoHeld(); // (a page that loaded again holds nothing: here, on its own thread, before it says any press)
            main.post(() -> {
                pageReady = true;
                if (web != null) web.evaluateJavascript(Look.webAccent(), null); // (the accent the player picked; the page starts purple)
                boolean was = chatOpen;
                chatOpen = false;
                loaded = "";
                barSent = "";
                overSent = 0;
                briefSent = null;
                keepSaid = ""; // (no face in the page yet: it says where its face is once one is in)
                holeSaid = null;
                keep = new float[0][];
                if (was) sink.chatShown(false); // (the page loaded again: its chat is closed)
                sink.ready();
            });
        }
    }
}
