package com.yosemite.arcade;

import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Reads physical game controllers, gives each a player slot (1-4), and keeps
 * their state in the W3C "standard gamepad" layout so web pages see normal
 * controllers.
 *
 * Players: a controller keeps its slot across sessions (Slots, keyed by the
 * device's stable descriptor). A controller that drops out leaves its slot
 * open; when it comes back it gets the same slot again.
 *
 * Standard mapping:
 *   buttons 0 A, 1 B, 2 X, 3 Y, 4 LB, 5 RB, 6 LT, 7 RT, 8 Select, 9 Start,
 *           10 L3, 11 R3, 12 Up, 13 Down, 14 Left, 15 Right, 16 Home
 *   axes    0 left X, 1 left Y, 2 right X, 3 right Y
 */
final class PadBridge {

    /** App shortcuts recognised on the controller. */
    enum Chord {
        SETTINGS,   // Select + LB + RB
        BOTH_STICKS,// L3 + R3 pressed together
        LEFT_STICK, // L3 tapped on its own
        RIGHT_STICK,// R3 tapped on its own
        SELECT_HOLD // Select held for a moment: every controller has one (L3 is missing on many)
    }

    interface Listener {
        /** Pad state changed; json is the full snapshot for all slots. */
        void onPadState(String json);
        /** A shortcut was pressed. */
        void onChord(Chord chord);
        /** A controller took a slot (rejoined = it had this slot before). */
        default void onPlayerJoined(int slot, String name, boolean rejoined) { }
        /** A controller left; its slot stays reserved for it. */
        default void onPlayerLeft(int slot, String name) { }
    }

    /**
     * Native streams: told about every change straight away (sticks too, not once per frame), and
     * reads the state with present/name/button/axis instead of the JSON snapshot.
     */
    interface Direct {
        void onPadsChanged(PadBridge pads);
    }

    /** Where a controller's slot comes from (persistent assignments). */
    interface Slots {
        /** Remembered slot for this controller, or -1. */
        int remembered(String descriptor);
        /** True if some other controller is remembered in this slot. */
        boolean reservedForOther(int slot, String descriptor);
        void remember(String descriptor, int slot, String name);
        /** Store.OPT_* bits for this controller. */
        int options(String descriptor);
    }

    static final int SLOTS = 4;
    private static final int BUTTONS = 17;
    private static final float DEADZONE = 0.12f;
    private static final long TAP_MS = 400;
    private static final long SELECT_HOLD_MS = 800;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    private static final class Pad {
        int deviceId;
        String descriptor;
        String name;
        int opts; // Store.OPT_*: swap A/B and X/Y, invert left / right Y
        final float[] b = new float[BUTTONS];
        final float[] a = new float[4];
        final boolean[] dpadKeys = new boolean[4];
        final boolean[] dpadHat = new boolean[4];
        long l3DownAt, r3DownAt;
        boolean l3Spoiled, r3Spoiled; // another button joined in: not a tap
        // Select is held back until we know it's a tap (sent to the page) or a hold (the menu)
        boolean selectPending, selectHoldFired;
        Runnable selectHold;
        /** Just took its seat; swallowKey: the key whose press did that while a menu was open (kept from the menu). */
        boolean fresh;
        int swallowKey = -1;
    }

    private final Pad[] pads = new Pad[SLOTS];
    private final Listener listener;
    private final Slots slots;
    private boolean settingsChordFired, sticksChordFired;
    private String lastSent = "";
    private boolean frameQueued;
    private boolean suspended; // an app menu is open: the pages get nothing
    private final Choreographer.FrameCallback frameSend = t -> { frameQueued = false; publishNow(); };

    private Direct direct;

    PadBridge(Listener listener, Slots slots) {
        this.listener = listener;
        this.slots = slots;
    }

    void setDirect(Direct d) { direct = d; }

    /** Re-reads each controller's options (after the Players screen changed them). */
    void reloadOptions() {
        if (slots == null) return;
        for (Pad p : pads) if (p != null) p.opts = slots.options(p.descriptor);
    }

    boolean present(int slot) { return pads[slot] != null; }
    String name(int slot) { return pads[slot] == null ? null : pads[slot].name; }
    float button(int slot, int i) { return pads[slot] == null ? 0f : pads[slot].b[i]; }
    float axis(int slot, int i) { return pads[slot] == null ? 0f : pads[slot].a[i]; }

    /**
     * Debug mode: controller buttons sent from a computer (`adb shell input gamepad keyevent`) count as a controller's.
     * Android marks them as coming from its virtual keyboard, which isController() turns away, so without this the
     * controller paths (A on Players & controllers, Dlg, game pages) could only be tried with a pad in the hand.
     * Set by Store from the debug setting.
     */
    static volatile boolean fakePads;

    /** True when the event comes from a game controller (not the TV remote). */
    static boolean isFromController(InputDevice dev, int source) {
        return ((source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)
                && (isController(dev) || fakePads && dev != null && dev.isVirtual());
    }

    /** How many controllers are connected (one pad can show up as several input devices: counted once). */
    static int connectedControllers() {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (isController(d)) seen.add(d.getDescriptor());
        }
        return seen.size();
    }

    /**
     * A real game controller. Declaring the "gamepad" source isn't enough: TVs have
     * built-in devices that do (e.g. "virtual-search"), and so do some remotes. A pad
     * has sticks or a hat (joystick source), or is an external device with face buttons.
     */
    static boolean isController(InputDevice dev) {
        if (dev == null || dev.isVirtual()) return false;
        // Google TV's own "virtual-remote" (the phone app's remote) says it is external and has A B X Y: it made
        // every party think its host had a controller (the host was promised player 1, then watched)
        String named = dev.getName();
        if (named != null && named.startsWith("virtual-")) return false;
        int s = dev.getSources();
        if ((s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) return true;
        if ((s & InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD) return false;
        if (android.os.Build.VERSION.SDK_INT >= 29 && !dev.isExternal()) return false;
        boolean[] k = dev.hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
                KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y);
        return k[0] && k[1] && k[2] && k[3];
    }

    /**
     * While suspended (an app menu is open) nothing reaches the pages, and the
     * pages see every button released, so nothing stays held in the game.
     */
    void setSuspended(boolean on) {
        if (suspended == on) return;
        if (on) { releaseAll(); suspended = true; }
        else { suspended = false; publishNow(); }
    }


    /** Handles a controller key. Returns true when consumed (always, unless suspended). */
    boolean onKey(KeyEvent e) {
        int idx = buttonIndex(e.getKeyCode());
        if (idx < 0) return false;
        Pad p = padFor(e.getDevice());
        if (p == null) return false;
        int act = e.getAction();
        // a controller joining while a menu is open ("press a button on it"): that press only takes the seat,
        // it must not also choose whatever the menu has focused
        if (p.fresh) {
            p.fresh = false;
            if (suspended && act == KeyEvent.ACTION_DOWN) { p.swallowKey = e.getKeyCode(); return true; }
        }
        if (p.swallowKey == e.getKeyCode()) {
            if (act == KeyEvent.ACTION_UP) p.swallowKey = -1;
            return true;
        }
        if ((p.opts & Store.OPT_SWAP_FACE) != 0 && idx <= 3) idx ^= 1; // Nintendo-style labels: A<->B, X<->Y
        if (act != KeyEvent.ACTION_DOWN && act != KeyEvent.ACTION_UP) return !suspended;
        boolean down = act == KeyEvent.ACTION_DOWN;
        if (down && e.getRepeatCount() > 0) return !suspended;
        if (idx == 8) {
            if (handleSelect(p, down)) return !suspended;
        } else if (down && p.selectPending) {
            flushSelect(p); // Select + another button (Select+Start, Select+LB+RB): an ordinary press
        }
        if (idx >= 12 && idx <= 15) {
            p.dpadKeys[idx - 12] = down;
            mergeDpad(p);
        } else {
            p.b[idx] = down ? 1f : 0f;
        }
        trackChords(p, idx, down);
        if (suspended) return false; // let the app's menu handle it natively
        publishNow(); // buttons and D-pad: send immediately
        return true;
    }

    /** Handles stick/trigger/hat motion. Returns true when consumed. */
    boolean onMotion(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_MOVE) return false;
        Pad p = padFor(e.getDevice());
        if (p == null) return false;
        InputDevice dev = e.getDevice();
        p.a[0] = axis(e, dev, MotionEvent.AXIS_X);
        p.a[1] = axis(e, dev, MotionEvent.AXIS_Y);
        p.a[2] = axis(e, dev, MotionEvent.AXIS_Z);
        p.a[3] = axis(e, dev, MotionEvent.AXIS_RZ);
        if ((p.opts & Store.OPT_INVERT_LEFT_Y) != 0) p.a[1] = -p.a[1];
        if ((p.opts & Store.OPT_INVERT_RIGHT_Y) != 0) p.a[3] = -p.a[3];
        float lt = Math.max(axis(e, dev, MotionEvent.AXIS_LTRIGGER), axis(e, dev, MotionEvent.AXIS_BRAKE));
        float rt = Math.max(axis(e, dev, MotionEvent.AXIS_RTRIGGER), axis(e, dev, MotionEvent.AXIS_GAS));
        if (lt > 0 || hasAxis(dev, MotionEvent.AXIS_LTRIGGER) || hasAxis(dev, MotionEvent.AXIS_BRAKE)) p.b[6] = lt;
        if (rt > 0 || hasAxis(dev, MotionEvent.AXIS_RTRIGGER) || hasAxis(dev, MotionEvent.AXIS_GAS)) p.b[7] = rt;
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X);
        float hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        p.dpadHat[0] = hy < -0.5f;
        p.dpadHat[1] = hy > 0.5f;
        p.dpadHat[2] = hx < -0.5f;
        p.dpadHat[3] = hx > 0.5f;
        mergeDpad(p);
        if (suspended) return false; // the app's menu: Android turns sticks into focus moves
        if (direct != null) publishNow(); else publishOnNextFrame();
        return true;
    }

    /** A controller went away: free its slot (it stays remembered for when it returns). */
    void onDeviceRemoved(int deviceId) {
        for (int i = 0; i < SLOTS; i++) {
            if (pads[i] != null && pads[i].deviceId == deviceId) {
                String name = pads[i].name;
                pads[i] = null;
                listener.onPlayerLeft(i, name);
            }
        }
        publishNow();
    }

    /** Forget who is where (e.g. after the Players screen changed assignments). */
    void resetSlots() {
        // (phones keep their seat: a phone is seated once per game and its page goes on saying "Player 2")
        for (int i = 0; i < SLOTS; i++) if (pads[i] == null || pads[i].deviceId > PHONE_ID) pads[i] = null;
        publishNow();
    }

    void releaseAll() {
        for (Pad p : pads) {
            if (p == null) continue;
            java.util.Arrays.fill(p.b, 0f);
            java.util.Arrays.fill(p.a, 0f);
            java.util.Arrays.fill(p.dpadKeys, false);
            java.util.Arrays.fill(p.dpadHat, false);
        }
        publishNow();
    }

    /** Rumble from a page (Gamepad API vibrationActuator). */
    // Rumble goes to a controller's motor through RumbleGate: a game may send it many times a frame.
    private final RumbleGate[] rumbleGate = new RumbleGate[SLOTS];
    private final int[] rumbleDevice = new int[SLOTS];      // the controller each gate has counted for
    private final int[][] rumbleWaits = new int[SLOTS][];   // {strength, ms}: the newest rumble told to wait, or null
    private final Runnable[] rumbleDue = new Runnable[SLOTS];

    /**
     * The game's rumble for a player's controller: strength 0 stops it. Every rumble comes through here (a stream,
     * an in-browser game, the controller test), so RumbleGate's limit holds for all of them. Any thread.
     */
    void rumble(int slot, int durationMs, float strong, float weak, float intensity) {
        if (slot < 0 || slot >= SLOTS || intensity <= 0) return;
        Pad p = pads[slot];
        if (p == null) return;
        int ms = Math.max(10, Math.min(durationMs, 5000));
        float level = Math.max(strong, weak) * intensity;
        int amp = level <= 0.01f ? 0 : Math.max(1, Math.min(255, Math.round(level * 255)));
        synchronized (rumbleGate) {
            if (rumbleGate[slot] == null || rumbleDevice[slot] != p.deviceId) { // another controller sits here now
                rumbleGate[slot] = new RumbleGate();
                rumbleDevice[slot] = p.deviceId;
                rumbleWaits[slot] = null;
            }
            if (amp == 0) rumbleWaits[slot] = null; // a stop is the game's last word: nothing that waited comes after it
            long now = android.os.SystemClock.uptimeMillis();
            long wait = rumbleGate[slot].ask(amp, ms, now);
            if (wait == RumbleGate.DROP) return;
            if (wait != RumbleGate.NOW) {
                boolean posted = rumbleWaits[slot] != null;
                rumbleWaits[slot] = new int[]{amp, ms};
                if (!posted) main.postDelayed(rumbleDue(slot), wait);
                return;
            }
            rumbleGate[slot].sent(amp, ms, now);
        }
        vibrate(p.deviceId, amp, ms);
    }

    /** Sends the newest rumble that waited for its turn. */
    private Runnable rumbleDue(final int slot) {
        if (rumbleDue[slot] == null) rumbleDue[slot] = () -> {
            int[] w;
            int device;
            synchronized (rumbleGate) {
                w = rumbleWaits[slot];
                rumbleWaits[slot] = null;
                if (w == null || rumbleGate[slot] == null) return;
                device = rumbleDevice[slot];
                rumbleGate[slot].sent(w[0], w[1], android.os.SystemClock.uptimeMillis());
            }
            vibrate(device, w[0], w[1]);
        };
        return rumbleDue[slot];
    }

    private static void vibrate(int deviceId, int amp, int ms) {
        InputDevice dev = InputDevice.getDevice(deviceId);
        if (dev == null) return;
        @SuppressWarnings("deprecation")
        Vibrator v = dev.getVibrator();
        if (v == null || !v.hasVibrator()) return;
        if (amp <= 0) { v.cancel(); return; }
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createOneShot(ms, v.hasAmplitudeControl() ? amp : VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            v.vibrate(ms);
        }
    }

    /** Connected players: slot -> name, for status displays. */
    String[] playerNames() {
        String[] out = new String[SLOTS];
        for (int i = 0; i < SLOTS; i++) out[i] = pads[i] == null ? null : pads[i].name;
        return out;
    }

    /** Battery 0-100 for a slot, or -1 when unknown (Android 12+ reports it). */
    int battery(int slot) {
        if (pads[slot] == null || Build.VERSION.SDK_INT < 31) return -1;
        InputDevice dev = InputDevice.getDevice(pads[slot].deviceId);
        if (dev == null) return -1;
        android.hardware.BatteryState bs = dev.getBatteryState();
        if (!bs.isPresent()) return -1;
        float c = bs.getCapacity();
        return Float.isNaN(c) ? -1 : Math.round(c * 100);
    }

    String snapshotJson() {
        try {
            JSONArray arr = new JSONArray();
            for (Pad p : pads) {
                if (p == null) { arr.put(JSONObject.NULL); continue; }
                JSONObject o = new JSONObject();
                o.put("id", p.name);
                JSONArray b = new JSONArray();
                for (float v : p.b) b.put((double) v);
                JSONArray a = new JSONArray();
                for (float v : p.a) a.put((double) v);
                o.put("b", b);
                o.put("a", a);
                arr.put(o);
            }
            return new JSONObject().put("pads", arr).toString();
        } catch (Exception ex) {
            return "{\"pads\":[]}";
        }
    }

    int connectedCount() {
        int n = 0;
        for (Pad p : pads) if (p != null) n++;
        return n;
    }

    // ---- internals --------------------------------------------------------

    private void publishNow() {
        if (frameQueued) {
            Choreographer.getInstance().removeFrameCallback(frameSend);
            frameQueued = false;
        }
        if (suspended) return;
        if (direct != null) { direct.onPadsChanged(this); return; }
        String json = snapshotJson();
        if (json.equals(lastSent)) return;
        lastSent = json;
        listener.onPadState(json);
    }

    private void publishOnNextFrame() {
        if (frameQueued) return;
        frameQueued = true;
        Choreographer.getInstance().postFrameCallback(frameSend);
    }

    // ---- phones as controllers (in-browser games) ------------------------------------------------
    // A phone on the TV's page is a controller like any other to the game: it takes a free player and its
    // touches fill that player's buttons and sticks. (Streams send phones straight to the stream instead.)

    private static final int PHONE_ID = -1000; // device ids of phones: below anything Android hands out

    /** A phone takes the first free player (0-based), or -1 when all four are in use. Main thread. */
    int addPhone(String name) { return addPhone(name, -1); }

    /**
     * The same: player 1 first while nobody has it (the TV remote is never a player), then `prefer` (the phone's number
     * from before), then the first free.
     */
    int addPhone(String name, int prefer) {
        int first = keptForController(0, null) ? -1 : 0;
        for (int k = -2; k < SLOTS; k++) {
            int i = k == -2 ? first : k < 0 ? prefer : k;
            if (i < 0 || i >= SLOTS) continue;
            if (pads[i] != null || takenElsewhere(i)) continue;
            Pad p = new Pad();
            p.deviceId = PHONE_ID - i;
            p.descriptor = "phone";
            p.name = "Phone: " + name;
            pads[i] = p;
            publishNow();
            return i;
        }
        return -1;
    }

    boolean isPhone(int slot) { return slot >= 0 && slot < SLOTS && pads[slot] != null && pads[slot].deviceId <= PHONE_ID; }

    /** A phone's button (0-16, W3C standard order) or stick axis (0-3). Main thread. */
    void phoneInput(int slot, boolean button, int index, float value) {
        if (!isPhone(slot) || index < 0 || Float.isNaN(value)) return;
        Pad p = pads[slot];
        if (button) { if (index < BUTTONS) p.b[index] = Math.max(0f, Math.min(1f, value)); }
        else if (index < 4) p.a[index] = Math.max(-1f, Math.min(1f, value));
        if (suspended) return;
        if (direct != null) publishNow(); else publishOnNextFrame();
    }

    void removePhone(int slot) {
        if (!isPhone(slot)) return;
        pads[slot] = null;
        publishNow();
    }

    /** Slots held by something other than a controller here (a phone, a guest in the stream room). */
    interface Taken { boolean taken(int slot); }
    private volatile Taken taken;
    void setTaken(Taken t) { taken = t; }
    private boolean takenElsewhere(int slot) { Taken t = taken; return t != null && t.taken(slot); }

    /**
     * A switched-on controller other than `desc` is remembered on `slot`: it is that controller's, which takes it back
     * with its first press (that may not have come yet). desc: null for a phone asking.
     */
    boolean keptForController(int slot, String desc) {
        if (slots == null) return false;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null || !(isController(d) || fakePads && d.isVirtual())) continue;
            String k = d.getDescriptor();
            if (k != null && !k.equals(desc) && slots.remembered(k) == slot) return true;
        }
        return false;
    }

    private Pad padFor(InputDevice dev) {
        if (dev == null) return null;
        int id = dev.getId();
        for (Pad p : pads) if (p != null && p.deviceId == id) return p;
        String desc = dev.getDescriptor();
        String name = dev.getName() == null ? "Controller" : dev.getName();
        int was = slots == null ? -1 : slots.remembered(desc);
        int slot;
        boolean rejoined;
        boolean playerOne = pads[0] == null && !takenElsewhere(0) && !keptForController(0, desc);
        if (playerOne) {
            // 0. player 1 while nobody has it (the TV remote is never a player): the first controller here drives it,
            // whatever number it had before (whoever was remembered there moves to this one's old number)
            slot = 0;
            rejoined = was == 0;
        } else {
            // 1. its remembered slot, if free
            slot = was;
            rejoined = slot >= 0 && slot < SLOTS && pads[slot] == null && !takenElsewhere(slot);
        }
        if (!playerOne && !rejoined) {
            slot = -1;
            // 2. a free slot nobody else is remembered in, 3. any free slot
            for (int pass = 0; pass < 2 && slot < 0; pass++) {
                for (int i = 0; i < SLOTS; i++) {
                    if (pads[i] != null || takenElsewhere(i)) continue;
                    if (pass == 0 && slots != null && slots.reservedForOther(i, desc)) continue;
                    slot = i;
                    break;
                }
            }
        }
        if (slot < 0) return null; // more than four controllers: ignore the extras
        Pad p = new Pad();
        p.deviceId = id;
        p.descriptor = desc;
        p.name = name;
        p.fresh = true;
        pads[slot] = p;
        // remembered: a first seat, its own seat again, or player 1 taken on purpose. Not a seat it only got because
        // a phone or a guest sat in its own for a moment: next time it is back where it belongs.
        if (slots != null && (was < 0 || rejoined || playerOne)) slots.remember(desc, slot, name);
        if (slots != null) p.opts = slots.options(desc);
        listener.onPlayerJoined(slot, name, rejoined);
        return p;
    }

    /**
     * Select: a tap reaches the page as a normal press (RomM's Back, a game's Select);
     * held for SELECT_HOLD_MS on its own it opens the menu instead and the page never sees it.
     * Returns true when the event was taken care of here.
     */
    private boolean handleSelect(final Pad p, boolean down) {
        if (down) {
            p.selectPending = true;
            p.selectHoldFired = false;
            p.selectHold = () -> {
                if (!p.selectPending) return;
                p.selectPending = false;
                p.selectHoldFired = true;
                listener.onChord(Chord.SELECT_HOLD);
            };
            main.postDelayed(p.selectHold, SELECT_HOLD_MS);
            return true;
        }
        main.removeCallbacks(p.selectHold);
        if (p.selectHoldFired) { p.selectHoldFired = false; return true; } // the hold was the menu
        if (p.selectPending) { // a tap: press now, release a moment later so the page sees both
            p.selectPending = false;
            p.b[8] = 1f;
            publishNow();
            main.postDelayed(() -> { p.b[8] = 0f; publishNow(); }, 90);
            return true;
        }
        return false; // already passed through (combined with another button): release normally
    }

    private void flushSelect(Pad p) {
        main.removeCallbacks(p.selectHold);
        p.selectPending = false;
        p.b[8] = 1f;
    }

    private static void mergeDpad(Pad p) {
        for (int i = 0; i < 4; i++) p.b[12 + i] = (p.dpadKeys[i] || p.dpadHat[i]) ? 1f : 0f;
    }

    private void trackChords(Pad p, int idx, boolean down) {
        long now = System.currentTimeMillis();
        // Select + LB + RB
        boolean settings = p.b[8] > 0.5f && p.b[4] > 0.5f && p.b[5] > 0.5f;
        if (settings && !settingsChordFired) { settingsChordFired = true; listener.onChord(Chord.SETTINGS); }
        else if (!settings) settingsChordFired = false;
        // L3 + R3 together
        boolean sticks = p.b[10] > 0.5f && p.b[11] > 0.5f;
        if (sticks && !sticksChordFired) {
            sticksChordFired = true;
            p.l3Spoiled = p.r3Spoiled = true;
            listener.onChord(Chord.BOTH_STICKS);
        } else if (!sticks && p.b[10] < 0.5f && p.b[11] < 0.5f) sticksChordFired = false;
        // L3 / R3 tapped alone
        if (idx == 10) {
            if (down) { p.l3DownAt = now; p.l3Spoiled = false; }
            else if (!p.l3Spoiled && now - p.l3DownAt < TAP_MS) listener.onChord(Chord.LEFT_STICK);
        } else if (idx == 11) {
            if (down) { p.r3DownAt = now; p.r3Spoiled = false; }
            else if (!p.r3Spoiled && now - p.r3DownAt < TAP_MS) listener.onChord(Chord.RIGHT_STICK);
        } else if (down) {
            p.l3Spoiled = p.r3Spoiled = true;
        }
    }

    private static boolean hasAxis(InputDevice dev, int axis) {
        return dev != null && dev.getMotionRange(axis) != null;
    }

    private static float axis(MotionEvent e, InputDevice dev, int axis) {
        if (!hasAxis(dev, axis)) return 0f;
        float v = e.getAxisValue(axis);
        InputDevice.MotionRange r = dev.getMotionRange(axis, e.getSource());
        float flat = r != null ? Math.max(r.getFlat(), DEADZONE) : DEADZONE;
        return Math.abs(v) < flat ? 0f : v;
    }

    static int buttonIndex(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A: return 0;
            case KeyEvent.KEYCODE_BUTTON_B: return 1;
            case KeyEvent.KEYCODE_BUTTON_X: return 2;
            case KeyEvent.KEYCODE_BUTTON_Y: return 3;
            case KeyEvent.KEYCODE_BUTTON_L1: return 4;
            case KeyEvent.KEYCODE_BUTTON_R1: return 5;
            case KeyEvent.KEYCODE_BUTTON_L2: return 6;
            case KeyEvent.KEYCODE_BUTTON_R2: return 7;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return 8;
            case KeyEvent.KEYCODE_BUTTON_START: return 9;
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return 10;
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return 11;
            case KeyEvent.KEYCODE_DPAD_UP: return 12;
            case KeyEvent.KEYCODE_DPAD_DOWN: return 13;
            case KeyEvent.KEYCODE_DPAD_LEFT: return 14;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 15;
            case KeyEvent.KEYCODE_BUTTON_MODE: return 16;
            default: return -1;
        }
    }
}
