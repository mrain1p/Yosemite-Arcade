package com.yosemite.arcade;

import android.util.Base64;
import android.view.KeyEvent;

import java.nio.charset.StandardCharsets;

/**
 * Controllers → the stream, without the web page: Selkies gamepad messages sent the moment a button
 * or stick changes (js,c connect, js,b button, js,a axis, js,h keep-alive, js,d disconnect).
 * Player slot N (1-4) is the stream's gamepad index N-1, so players keep their places.
 *
 * Without a controller in player 1's place, the TV remote's D-pad and OK act as player 1's D-pad and A
 * (enough for menus and many games).
 */
final class StreamInput implements PadBridge.Direct {
    private static final int BUTTONS = 17, AXES = 4;

    private final SelkiesSocket socket;
    private final boolean[] announced = new boolean[PadBridge.SLOTS];
    private final float[][] sentB = new float[PadBridge.SLOTS][BUTTONS];
    private final float[][] sentA = new float[PadBridge.SLOTS][AXES];
    private final float[] remote = new float[BUTTONS];
    private final long[] remoteDownAt = new long[BUTTONS];
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final long MIN_PRESS_MS = 80; // shorter than a game frame and the game never sees it
    private boolean remoteAnnounced;
    private final boolean[] external = new boolean[PadBridge.SLOTS]; // slots held by phones (PhoneHub)
    private final long[][] extDownAt = new long[PadBridge.SLOTS][BUTTONS];
    volatile long messages, lastSendNanos;
    /** The stream's gamepad indexes the server lets this connection drive (its seats); null = all. */
    private int[] allowed;
    /** Stream index per local slot (-1 = no seat for it). Identity when every index is ours. */
    private int[] map = identity();
    private final String[] extName = new String[PadBridge.SLOTS];
    private PadBridge lastPads;

    StreamInput(SelkiesSocket socket) { this.socket = socket; }

    private static int[] identity() {
        int[] m = new int[PadBridge.SLOTS];
        for (int i = 0; i < m.length; i++) m[i] = i;
        return m;
    }

    private boolean active(int s) { return external[s] || (lastPads != null && lastPads.present(s)); }

    /**
     * Under a seat list the controllers and phones here fill our seats in order, whatever player number they
     * are remembered as: a lone controller kept as player 2 still drives the one seat the server gave us. The
     * remote uses the first seat when nothing else is here.
     */
    private int[] seatMap() {
        int[] a = allowed;
        if (a == null) return identity();
        int[] m = new int[PadBridge.SLOTS];
        java.util.Arrays.fill(m, -1);
        int n = 0;
        for (int s = 0; s < PadBridge.SLOTS; s++) if (active(s) && n < a.length) m[s] = a[n++];
        if (n == 0 && a.length > 0) m[0] = a[0];
        return m;
    }

    /** Seats moved between our pads: the old ones leave the server, everything is announced again. */
    private boolean remap() {
        int[] m = seatMap();
        if (java.util.Arrays.equals(m, map)) return false;
        for (int s = 0; s < PadBridge.SLOTS; s++) if (announced[s] || (s == 0 && remoteAnnounced)) send("js,d," + s);
        map = m;
        java.util.Arrays.fill(announced, false);
        remoteAnnounced = false;
        for (float[] r : sentB) java.util.Arrays.fill(r, 0f);
        for (float[] r : sentA) java.util.Arrays.fill(r, 0f);
        for (int s = 0; s < PadBridge.SLOTS; s++) if (external[s]) announce(s, "Phone: " + (extName[s] == null ? "phone" : extName[s]));
        return true;
    }

    @Override
    public synchronized void onPadsChanged(PadBridge p) {
        lastPads = p;
        remap();
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (external[s]) continue; // a phone plays this slot
            boolean here = p.present(s);
            if (!here) {
                if (announced[s]) { send("js,d," + s); announced[s] = false; }
                continue;
            }
            if (!announced[s]) {
                if (s == 0 && remoteAnnounced) { send("js,d,0"); remoteAnnounced = false; }
                announce(s, p.name(s));
                java.util.Arrays.fill(sentB[s], 0f);
                java.util.Arrays.fill(sentA[s], 0f);
            }
            for (int i = 0; i < BUTTONS; i++) {
                float v = p.button(s, i);
                if (v != sentB[s][i]) { sentB[s][i] = v; send("js,b," + s + "," + i + "," + num(v)); }
            }
            for (int i = 0; i < AXES; i++) {
                float v = p.axis(s, i);
                if (v != sentA[s][i]) { sentA[s][i] = v; send("js,a," + s + "," + i + "," + num(v)); }
            }
        }
    }

    /** Remote D-pad / OK as player 1, when no controller is player 1. Returns true when used. */
    boolean onRemoteKey(KeyEvent e, PadBridge pads) {
        if (pads.present(0) || external[0] || guestP1) return false;
        if (allowed != null) { for (int s = 0; s < PadBridge.SLOTS; s++) if (active(s)) return false; } // a controller here holds our seat
        int i;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP: i = 12; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: i = 13; break;
            case KeyEvent.KEYCODE_DPAD_LEFT: i = 14; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: i = 15; break;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: i = 0; break;
            default: return false;
        }
        if (e.getRepeatCount() > 0) return true;
        float v = e.getAction() == KeyEvent.ACTION_DOWN ? 1f : 0f;
        if (!remoteAnnounced) { announce(0, "TV remote"); announced[0] = false; remoteAnnounced = true; }
        if (remote[i] == v) return true;
        remote[i] = v;
        final int b = i;
        long now = android.os.SystemClock.uptimeMillis();
        if (v > 0) { remoteDownAt[b] = now; send("js,b,0," + b + ",1"); }
        else {
            long wait = MIN_PRESS_MS - (now - remoteDownAt[b]);
            if (wait <= 0) send("js,b,0," + b + ",0");
            else main.postDelayed(() -> { if (remote[b] == 0f) send("js,b,0," + b + ",0"); }, wait);
        }
        return true;
    }

    /** Let go of everything the remote holds (menu opened, app paused): its key-ups go elsewhere then. */
    void releaseRemote() {
        for (int i = 0; i < remote.length; i++) {
            if (remote[i] != 0f) { remote[i] = 0f; send("js,b,0," + i + ",0"); }
        }
    }

    private volatile boolean guestP1;

    /** A guest in the stream server's room (a phone on Arcade TV's https page) holds player 1: the remote steps aside. */
    synchronized void setGuestP1(boolean held) {
        if (held == guestP1) return;
        guestP1 = held;
        if (held && remoteAnnounced) { send("js,d,0"); remoteAnnounced = false; }
    }

    // ---- phones as controllers (PhoneHub) --------------------------------------------------------

    boolean isExternal(int s) { return s >= 0 && s < external.length && external[s]; }

    synchronized void externalConnect(int s, String name) {
        extName[s] = name;
        if (s == 0 && remoteAnnounced) { send("js,d,0"); remoteAnnounced = false; } // a phone takes player 1 over from the TV remote
        external[s] = true;
        if (remap()) { if (lastPads != null) onPadsChanged(lastPads); return; }
        java.util.Arrays.fill(sentB[s], 0f);
        java.util.Arrays.fill(sentA[s], 0f);
        announce(s, "Phone: " + name);
    }

    synchronized void externalInput(int s, boolean button, int i, float v) {
        if (!external[s]) return;
        if (button) {
            if (i < 0 || i >= BUTTONS || sentB[s][i] == v) return;
            sentB[s][i] = v;
            long now = android.os.SystemClock.uptimeMillis();
            if (v > 0) { extDownAt[s][i] = now; send("js,b," + s + "," + i + "," + num(v)); return; }
            // a quick tap is held long enough for the game to see it (like the remote)
            long wait = MIN_PRESS_MS - (now - extDownAt[s][i]);
            final int slot = s, b = i;
            if (wait <= 0) send("js,b," + s + "," + i + ",0");
            else main.postDelayed(() -> { synchronized (this) { if (external[slot] && sentB[slot][b] == 0f) send("js,b," + slot + "," + b + ",0"); } }, wait);
        } else {
            if (i < 0 || i >= AXES || sentA[s][i] == v) return;
            sentA[s][i] = v;
            send("js,a," + s + "," + i + "," + num(v));
        }
    }

    // ---- keys and pointer from phone pads (keypads, home-computer keys, point-and-click) ----

    private int mouseMask;

    /** X11 keysym for a phone pad key name, or 0. */
    static int keysym(String name) {
        switch (name) {
            case "space": return 0x20;
            case "return": return 0xff0d;
            case "esc": case "runstop": return 0xff1b;   // VICE maps RUN/STOP to Esc
            case "f1": return 0xffbe;
            case "f2": return 0xffbf;
            case "f3": return 0xffc0;
            case "f4": return 0xffc1;
            case "f5": return 0xffc2;
            case "f9": return 0xffc6;
            case "f10": return 0xffc7;
            case "left": return 0xff51;
            case "up": return 0xff52;
            case "right": return 0xff53;
            case "down": return 0xff54;
            case "backspace": return 0xff08;
            case "end": return 0xff57;
            case "rctrl": return 0xffe4;
            case "*": return 0x2a;
            case "#": return 0x23;
            case "-": return 0x2d;
            case "=": return 0x3d;
        }
        if (name.length() == 1) {
            char c = name.charAt(0);
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')) return c;
        }
        return 0;
    }

    private final java.util.Set<Integer> keysDown = new java.util.HashSet<>();

    synchronized void key(String name, boolean down) {
        int k = keysym(name);
        if (k == 0) return;
        if (down) keysDown.add(k); else keysDown.remove(k);
        send((down ? "kd," : "ku,") + k);
    }

    /** Nothing stays pressed after a phone drops (lost Wi-Fi, asleep, removed): keys up, mouse buttons up. */
    private void releaseKeysAndMouse() {
        for (int k : keysDown) send("ku," + k);
        keysDown.clear();
        if (mouseMask != 0) { mouseMask = 0; send("m2,0,0,0,0"); }
    }

    synchronized void mouse(int dx, int dy) {
        send("m2," + dx + "," + dy + "," + mouseMask + ",0");
    }

    synchronized void mouseButtons(int mask) {
        mouseMask = mask & 31;   // 1 left, 2 middle, 4 right, 8 wheel up, 16 wheel down
        send("m2,0,0," + mouseMask + "," + ((mouseMask & 24) != 0 ? 1 : 0));
    }

    synchronized void externalGone(int s) {
        if (!external[s]) return;
        releaseKeysAndMouse();
        send("js,d," + s);
        external[s] = false;
        announced[s] = false;
        if (remap() && lastPads != null) onPadsChanged(lastPads);
    }

    /** Every couple of seconds: tells the server the pads are still there. */
    void keepAlive() {
        for (int s = 0; s < PadBridge.SLOTS; s++) if (announced[s]) send("js,h," + s);
        if (remoteAnnounced) send("js,h,0");
    }

    /** Server asks for rumble: "rumble,<pad>,<strong>,<weak>,<ms>". */
    static void rumble(String msg, PadBridge pads) {
        String[] f = msg.split(",");
        if (f.length < 5) return;
        try {
            pads.rumble(Integer.parseInt(f[1].trim()), Math.round(Float.parseFloat(f[4])),
                    Float.parseFloat(f[2]), Float.parseFloat(f[3]), 1f);
        } catch (Exception ignored) { }
    }

    private void announce(int s, String name) {
        String id = Base64.encodeToString((name == null ? "Gamepad" : name).replaceAll("[^\\x00-\\xFF]", "?")
                .getBytes(StandardCharsets.ISO_8859_1), Base64.NO_WRAP);
        send("js,c," + s + "," + id + "," + AXES + "," + BUTTONS);
        announced[s] = true;
    }

    /**
     * The stream server's seat for us changed (AUTH_SUCCESS / ROLE_UPDATE): null = we're the controller (every
     * index), else the 0-based indexes of the slots we hold (none = watching). Re-announce afterwards.
     */
    synchronized void setAllowed(int[] slots) {
        if (java.util.Arrays.equals(allowed, slots)) return;
        for (int s = 0; s < PadBridge.SLOTS; s++) if (announced[s] || (s == 0 && remoteAnnounced)) send("js,d," + s);
        allowed = slots;
        map = seatMap();
        java.util.Arrays.fill(announced, false);
        remoteAnnounced = false;
        for (float[] r : sentB) java.util.Arrays.fill(r, 0f);
        for (float[] r : sentA) java.util.Arrays.fill(r, 0f);
        for (int s = 0; s < PadBridge.SLOTS; s++) if (external[s]) announce(s, "Phone: " + (extName[s] == null ? "phone" : extName[s]));
    }

    /** How many players this TV can put into the game: every slot as the host, our seats as a guest. */
    synchronized int seats() { return allowed == null ? PadBridge.SLOTS : Math.min(allowed.length, PadBridge.SLOTS); }

    /** Our local pad for a stream gamepad index (rumble), or -1. */
    synchronized int localFor(int streamIndex) {
        int[] m = map;
        for (int i = 0; i < m.length; i++) if (m[i] == streamIndex) return i;
        return -1;
    }

    private void send(String m) {
        int[] mp = map;
        if (allowed != null && m.startsWith("js,")) {
            String[] f = m.split(",", 4);
            int local;
            try { local = Integer.parseInt(f[2]); } catch (Exception e) { return; }
            if (local < 0 || local >= mp.length || mp[local] < 0) return; // no seat for this pad: the server would refuse it anyway
            m = "js," + f[1] + "," + mp[local] + (f.length > 3 ? "," + f[3] : "");
        }
        socket.sendText(m);
        messages++;
        lastSendNanos = System.nanoTime();
    }

    private static String num(float v) {
        if (v == 0f) return "0";
        if (v == 1f) return "1";
        if (v == -1f) return "-1";
        return String.format(java.util.Locale.ROOT, "%.4f", v);
    }
}
