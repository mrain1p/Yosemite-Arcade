package com.yosemite.arcade;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Controller test (board "ControllerTest"): a drawn controller that lights up. Shoulders and trigger bars, D-pad,
 * Select / Start (/ Home), the four face buttons, both sticks with their dot and values; "Just pressed" and "This
 * controller" (labels, rumble) at the side; a chip per connected controller with its player number and battery.
 * Uses the same PadBridge as the games, so what lights up here is what games receive. Parts a controller doesn't
 * report stay hidden until they're pressed. Leave with the remote's Back, B held for a second, or Select + LB + RB.
 */
public class ControllerTestActivity extends TvActivity implements PadBridge.Listener, InputManager.InputDeviceListener {

    private static final int BUTTONS = 17;
    private static final long NEW_MS = 2000;

    private Store store;
    private PadBridge pads;
    private ToolsUi t;
    private LibraryUi ui;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final Key[] keys = new Key[BUTTONS];
    private Trigger lt, rt;
    private Stick left, right;
    private View sticksCard, middleCard;
    private LinearLayout chips, pressList;
    private TextView labelsLine, rumbleLine;
    private String chipsShown = "";

    /** The controller drawn: the one that changed last. */
    private int slot = -1;
    /** The device that sent the last controller event (used when a slot's own device can't be found). */
    private InputDevice lastDev;
    /** Each player's controller and its Swap A/B setting (labels and the rumble button follow that player's own). */
    private final InputDevice[] devs = new InputDevice[PadBridge.SLOTS];
    private final boolean[] swap = new boolean[PadBridge.SLOTS];
    private FrameLayout face;
    private final float[][] prevB = new float[PadBridge.SLOTS][BUTTONS];
    private final float[][] prevA = new float[PadBridge.SLOTS][4];
    private final boolean[] seen = new boolean[BUTTONS];
    private final List<Press> presses = new ArrayList<>();

    private static final class Press {
        String label, value;
        long at;
        Press(String l, String v) { label = l; value = v; at = SystemClock.uptimeMillis(); }
    }

    // ---- set-up --------------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        pads = new PadBridge(this, store.slots());
        t = new ToolsUi(this);
        ui = t.ui;
        FrameLayout content = t.frame("Any button", "Lights up here", "Hold B", "Leave");
        LinearLayout col = t.column(80);
        content.addView(col, ToolsUi.fill());

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.BOTTOM);
        top.addView(t.header("Players & controllers", "Controller test", "Press anything: it lights up here. Works with any "
                + "controller; parts it doesn't have stay hidden. Hold B for a second to leave.", 12),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams cl = LibraryUi.wrap();
        cl.leftMargin = t.px(30);
        top.addView(chips, cl);
        col.addView(top);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setClipChildren(false);
        col.addView(wrap, ToolsUi.top(t.px(26)));
        wrap.addView(padColumn(), new LinearLayout.LayoutParams(t.px(1000), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        sl.leftMargin = t.px(40);
        wrap.addView(sideColumn(), sl);

        // nothing on this screen takes focus: presses go to the drawing, the remote's Back leaves
        col.setFocusable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) col.setDefaultFocusHighlightEnabled(false);
        col.requestFocus();
        showChips();
        showCaps();
        showPresses();
    }

    @Override
    protected void onResume() {
        super.onResume();
        pads.reloadOptions(); // swap A/B or invert Y may have changed on the Players screen
        refreshDevices();
        showCaps();
        InputManager im = (InputManager) getSystemService(INPUT_SERVICE);
        if (im != null) im.registerInputDeviceListener(this, main);
        main.removeCallbacks(tick);
        main.post(tick);
    }

    @Override
    protected void onPause() {
        InputManager im = (InputManager) getSystemService(INPUT_SERVICE);
        if (im != null) im.unregisterInputDeviceListener(this);
        main.removeCallbacks(tick);
        main.removeCallbacks(leave);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** Every second: "now" turns into "4 s ago", battery levels refresh. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            showPresses();
            showChips();
            main.postDelayed(this, 1000);
        }
    };

    // ---- input ---------------------------------------------------------------------------------

    // A short press of B is a button being tested, not "back": holding it for a second leaves.
    private final Runnable leave = this::finish;

    // keys(), not dispatchKeyEvent(): TvActivity's own handling (the idle screen, the corner card) sees controller
    // presses first, as on every other screen; what reaches this screen goes to the drawing
    @Override
    protected boolean keys(KeyEvent e) {
        if (!PadBridge.isFromController(e.getDevice(), e.getSource())) return super.keys(e);
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_B) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) main.postDelayed(leave, 1000);
            else if (e.getAction() == KeyEvent.ACTION_UP) main.removeCallbacks(leave);
        }
        lastDev = e.getDevice();
        if (pads.onKey(e)) return true;
        return super.keys(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (PadBridge.isFromController(e.getDevice(), e.getSource())) {
            if (e.getAction() == MotionEvent.ACTION_MOVE) lastDev = e.getDevice();
            if (pads.onMotion(e)) return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    @Override public void onInputDeviceAdded(int id) { refreshDevices(); showChips(); }
    @Override public void onInputDeviceChanged(int id) { refreshDevices(); showChips(); }
    @Override public void onInputDeviceRemoved(int id) {
        pads.onDeviceRemoved(id);
        if (lastDev != null && lastDev.getId() == id) lastDev = null;
        refreshDevices();
        showChips();
    }

    // (main thread, inside the bridge's key handling: the labels of this very press already follow its player)
    @Override public void onPlayerJoined(int s, String name, boolean rejoined) { refreshDevices(); main.post(this::showChips); }
    @Override public void onPlayerLeft(int s, String name) { refreshDevices(); main.post(this::showChips); }

    /** Finds each player's controller (the bridge remembers controllers by descriptor) and its Swap A/B setting. */
    private void refreshDevices() {
        PadBridge.Slots remembered = store.slots();
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            InputDevice found = null;
            if (pads.present(s) && !pads.isPhone(s)) {
                String name = pads.name(s);
                for (int id : InputDevice.getDeviceIds()) {
                    InputDevice d = InputDevice.getDevice(id);
                    if (d == null || !PadBridge.isController(d) || remembered.remembered(d.getDescriptor()) != s) continue;
                    if (found == null || (name != null && name.equals(d.getName()))) found = d;
                }
                if (found == null && devs[s] != null && InputDevice.getDevice(devs[s].getId()) != null) found = devs[s];
            }
            devs[s] = found;
            swap[s] = found != null && (store.padOptions(found.getDescriptor()) & Store.OPT_SWAP_FACE) != 0;
        }
    }

    /** The drawn controller's device, or null before anything was pressed. */
    private InputDevice cur() {
        if (slot < 0) return null;
        return devs[slot] != null ? devs[slot] : lastDev;
    }

    @Override
    public void onChord(PadBridge.Chord chord) {
        if (chord == PadBridge.Chord.SETTINGS) finish();
        // Select held: the bridge keeps it for the menu and never sends it, so show it here
        else if (chord == PadBridge.Chord.SELECT_HOLD) add("Select", "held");
    }

    @Override
    public void onPadState(String json) {
        int changed = -1;
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (!pads.present(s)) {
                java.util.Arrays.fill(prevB[s], 0f);
                java.util.Arrays.fill(prevA[s], 0f);
                continue;
            }
            for (int i = 0; i < BUTTONS; i++) {
                float v = pads.button(s, i), was = prevB[s][i];
                if (v == was) continue;
                changed = s;
                if (devs[s] == null && lastDev != null) {
                    devs[s] = lastDev;
                    swap[s] = (store.padOptions(lastDev.getDescriptor()) & Store.OPT_SWAP_FACE) != 0;
                }
                if (i == 6 || i == 7) {
                    if (v > 0.05f) analog(s, i == 6 ? "LT" : "RT", Math.round(v * 100) + "%");
                } else if (v > 0.5f && was <= 0.5f) {
                    seen[i] = true;
                    add(s, label(s, i), "pressed");
                    if (i == rumbleButton()) rumble(s);
                }
                prevB[s][i] = v;
            }
            for (int st = 0; st < 2; st++) {
                float x = pads.axis(s, st * 2), y = pads.axis(s, st * 2 + 1);
                if (x == prevA[s][st * 2] && y == prevA[s][st * 2 + 1]) continue;
                changed = s;
                prevA[s][st * 2] = x;
                prevA[s][st * 2 + 1] = y;
                if (Math.hypot(x, y) > 0.25) analog(s, st == 0 ? "Left stick" : "Right stick", xy(x, y));
            }
        }
        if (changed >= 0 && changed != slot) { slot = changed; showCaps(); }
        if (slot >= 0 && !pads.present(slot)) slot = -1;
        draw();
        showPresses();
    }

    private static String xy(float x, float y) { return String.format(Locale.US, "%.2f, %.2f", x, y); }

    // ---- what the controller has ----------------------------------------------------------------

    private boolean swapped(int s) { return s >= 0 && s < PadBridge.SLOTS && swap[s]; }

    private static final String[] FACE = {"A", "B", "X", "Y"};

    /**
     * Where each face button sits (column, row in the 3 x 3 cross). The bridge already turns a Nintendo-style
     * controller's presses into A / B / X / Y as games get them (index 0 = A), so the labels stay and the places
     * move: Xbox A bottom, B right, X left, Y top; Nintendo A right, B bottom, X top, Y left.
     */
    private static int[][] facePlaces(boolean nintendo) {
        return nintendo ? new int[][]{{2, 1}, {1, 2}, {1, 0}, {0, 1}} : new int[][]{{1, 2}, {2, 1}, {0, 1}, {1, 0}};
    }

    private void placeFace(boolean nintendo) {
        if (face == null) return;
        int cell = t.px(64), gap = t.px(6);
        int[][] at = facePlaces(nintendo);
        for (int i = 0; i < 4; i++) {
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) keys[i].v.getLayoutParams();
            if (p.leftMargin == at[i][0] * (cell + gap) && p.topMargin == at[i][1] * (cell + gap)) continue;
            p.leftMargin = at[i][0] * (cell + gap);
            p.topMargin = at[i][1] * (cell + gap);
            keys[i].v.setLayoutParams(p);
        }
    }

    private String label(int s, int i) {
        if (i <= 3) return FACE[i];
        switch (i) {
            case 4: return "LB";
            case 5: return "RB";
            case 6: return "LT";
            case 7: return "RT";
            case 8: return "Select";
            case 9: return "Start";
            case 10: return "L3";
            case 11: return "R3";
            case 12: return "↑";
            case 13: return "↓";
            case 14: return "←";
            case 15: return "→";
            default: return "Home";
        }
    }

    /** The button labelled X: rumble test (the bridge sends X as index 2 on both kinds of controller). */
    private static int rumbleButton() { return 2; }

    private boolean hasVibrator() { return hasVibrator(cur()); }

    private static boolean hasVibrator(InputDevice device) {
        if (device == null) return false;
        try {
            @SuppressWarnings("deprecation") Vibrator v = device.getVibrator();
            return v != null && v.hasVibrator();
        } catch (Exception e) {
            return false;
        }
    }

    private void rumble(int s) {
        InputDevice d = devs[s] != null ? devs[s] : lastDev; // the controller that pressed X, not the one drawn
        if (store.rumble() && hasVibrator(d)) pads.rumble(s, 400, 1f, 1f, 1f);
    }

    private boolean hasAxis(int axis) {
        InputDevice device = cur();
        return device != null && device.getMotionRange(axis) != null;
    }

    private boolean hasKey(int code) {
        InputDevice device = cur();
        if (device == null) return true;
        try { return device.hasKeys(code)[0]; } catch (Exception e) { return true; }
    }

    /** Shows or hides the parts the drawn controller has, and the labels / rumble lines. */
    private void showCaps() {
        boolean any = cur() != null;
        boolean nintendo = slot >= 0 && swapped(slot);
        placeFace(nintendo);
        show(keys[4], !any || seen[4] || hasKey(KeyEvent.KEYCODE_BUTTON_L1));
        show(keys[5], !any || seen[5] || hasKey(KeyEvent.KEYCODE_BUTTON_R1));
        show(keys[8], !any || seen[8] || hasKey(KeyEvent.KEYCODE_BUTTON_SELECT));
        show(keys[9], !any || seen[9] || hasKey(KeyEvent.KEYCODE_BUTTON_START));
        show(keys[16], any && (seen[16] || hasKey(KeyEvent.KEYCODE_BUTTON_MODE)));
        boolean trigL = !any || seen[6] || hasAxis(MotionEvent.AXIS_LTRIGGER) || hasAxis(MotionEvent.AXIS_BRAKE)
                || hasKey(KeyEvent.KEYCODE_BUTTON_L2);
        boolean trigR = !any || seen[7] || hasAxis(MotionEvent.AXIS_RTRIGGER) || hasAxis(MotionEvent.AXIS_GAS)
                || hasKey(KeyEvent.KEYCODE_BUTTON_R2);
        lt.view.setVisibility(trigL ? View.VISIBLE : View.GONE);
        rt.view.setVisibility(trigR ? View.VISIBLE : View.GONE);
        boolean l = !any || seen[10] || (hasAxis(MotionEvent.AXIS_X) && hasAxis(MotionEvent.AXIS_Y));
        boolean r = !any || seen[11] || (hasAxis(MotionEvent.AXIS_Z) && hasAxis(MotionEvent.AXIS_RZ));
        left.view.setVisibility(l ? View.VISIBLE : View.GONE);
        right.view.setVisibility(r ? View.VISIBLE : View.GONE);
        sticksCard.setVisibility(l || r ? View.VISIBLE : View.GONE);
        middleCard.setVisibility(keys[8].v.getVisibility() == View.VISIBLE || keys[9].v.getVisibility() == View.VISIBLE
                || keys[16].v.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);

        labelsLine.setText(!any ? "Press a button on the controller you want to test."
                : nintendo ? "Labels follow your setting: Nintendo, so A is the right button."
                : "Labels follow your setting: Xbox, so A is the bottom button.");
        String x = FACE[rumbleButton()];
        if (!any) rumbleLine.setText("");
        else if (!hasVibrator()) rumbleLine.setText("Rumble: this controller doesn't report any");
        else if (!store.rumble()) rumbleLine.setText("Rumble: off in Settings › Players & controllers");
        else {
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder("Rumble: ");
            int st = sb.length();
            sb.append("press ").append(x).append(" to feel it");
            sb.setSpan(new android.text.style.ForegroundColorSpan(Look.TEXT), st, sb.length(), 0);
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), 0);
            rumbleLine.setText(sb);
        }
    }

    private static void show(Key k, boolean on) { k.v.setVisibility(on ? View.VISIBLE : View.GONE); }

    // ---- drawing ---------------------------------------------------------------------------------

    private void draw() {
        int s = slot;
        for (int i = 0; i < BUTTONS; i++) {
            if (i == 6 || i == 7 || i == 10 || i == 11 || keys[i] == null) continue;
            boolean on = s >= 0 && pads.button(s, i) > 0.5f;
            keys[i].set(on);
            if (on && keys[i].v.getVisibility() != View.VISIBLE) { seen[i] = true; showCaps(); }
        }
        lt.set(s >= 0 ? pads.button(s, 6) : 0f);
        rt.set(s >= 0 ? pads.button(s, 7) : 0f);
        left.set(s >= 0 ? pads.axis(s, 0) : 0f, s >= 0 ? pads.axis(s, 1) : 0f, s >= 0 && pads.button(s, 10) > 0.5f);
        right.set(s >= 0 ? pads.axis(s, 2) : 0f, s >= 0 ? pads.axis(s, 3) : 0f, s >= 0 && pads.button(s, 11) > 0.5f);
    }

    private LinearLayout padColumn() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);

        // shoulders & triggers
        LinearLayout sh = new LinearLayout(this);
        sh.setGravity(Gravity.CENTER_VERTICAL);
        sh.setClipChildren(false);
        keys[4] = key("LB", true);
        lt = new Trigger("LT");
        rt = new Trigger("RT");
        keys[5] = key("RB", true);
        View[] row = {keys[4].v, lt.view, rt.view, keys[5].v};
        for (int i = 0; i < row.length; i++) {
            LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) row[i].getLayoutParams();
            if (i > 0) l.leftMargin = t.px(16) - (row[i] instanceof TextView || row[i - 1] instanceof TextView ? glow() : 0);
            sh.addView(row[i], l);
        }
        c.addView(group("Shoulders & triggers", sh, false));

        // D-pad, middle, buttons
        LinearLayout mid = new LinearLayout(this);
        mid.setClipChildren(false);
        keys[12] = key("↑", false);
        keys[14] = key("←", false);
        keys[15] = key("→", false);
        keys[13] = key("↓", false);
        mid.addView(group("D-pad", cross(keys[12], keys[14], keys[15], keys[13]), false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        LinearLayout m = new LinearLayout(this);
        m.setOrientation(LinearLayout.VERTICAL);
        m.setGravity(Gravity.CENTER_HORIZONTAL);
        m.setClipChildren(false);
        keys[8] = key("Select", true);
        keys[9] = key("Start", true);
        keys[16] = key("Home", true);
        m.addView(keys[8].v);
        LinearLayout.LayoutParams ml = (LinearLayout.LayoutParams) keys[9].v.getLayoutParams();
        ml.topMargin = t.px(14) - 2 * glow();
        m.addView(keys[9].v, ml);
        LinearLayout.LayoutParams hl = (LinearLayout.LayoutParams) keys[16].v.getLayoutParams();
        hl.topMargin = t.px(14) - 2 * glow();
        m.addView(keys[16].v, hl);
        middleCard = group("Middle", m, false);
        LinearLayout.LayoutParams mcl = new LinearLayout.LayoutParams(t.px(200), ViewGroup.LayoutParams.MATCH_PARENT);
        mcl.leftMargin = t.px(16);
        mid.addView(middleCard, mcl);
        keys[0] = key("A", false);
        keys[1] = key("B", false);
        keys[2] = key("X", false);
        keys[3] = key("Y", false);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        bl.leftMargin = t.px(16);
        face = cross(keys[3], keys[2], keys[1], keys[0]); // Xbox places; placeFace() moves them for Nintendo labels
        mid.addView(group("Buttons", face, false), bl);
        c.addView(mid, ToolsUi.top(t.px(16)));

        // sticks
        LinearLayout st = new LinearLayout(this);
        st.setGravity(Gravity.CENTER_VERTICAL);
        st.setClipChildren(false);
        left = new Stick("Left");
        right = new Stick("Right");
        st.addView(left.view);
        LinearLayout.LayoutParams rl = LibraryUi.wrap();
        rl.leftMargin = t.px(40);
        st.addView(right.view, rl);
        TextView note = ui.text("Only shown when the controller has them. Triggers too.", 17, Look.DIM, 400);
        Look.lineHeight(note, 1.4f);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        nl.leftMargin = t.px(20);
        st.addView(note, nl);
        sticksCard = group("Sticks", st, true);
        c.addView(sticksCard, ToolsUi.top(t.px(16)));
        return c;
    }

    /** A group card (.ctg): CARD + hairline, small caps title, content centred under it (beside it when row). */
    private LinearLayout group(String title, View inner, boolean row) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        g.setGravity(row ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
        g.setClipChildren(false);
        g.setClipToPadding(false);
        g.setBackground(t.card(22, true));
        g.setPadding(t.px(22), t.px(18), t.px(22), t.px(22));
        TextView tt = t.cardTitle(title, Look.DIM);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.gravity = row ? Gravity.TOP : Gravity.START;
        g.addView(tt, tl);
        LinearLayout.LayoutParams il = LibraryUi.wrap();
        if (row) il.leftMargin = t.px(30);
        else { il.topMargin = t.px(14) - glow(); il.gravity = Gravity.CENTER_HORIZONTAL; }
        g.addView(inner, il);
        return g;
    }

    /** A plus-shaped 3 x 3 grid of 64 px keys, 6 apart: top, left, right, bottom. */
    private FrameLayout cross(Key top, Key l, Key r, Key bottom) {
        FrameLayout f = new FrameLayout(this);
        f.setClipChildren(false);
        int cell = t.px(64), gap = t.px(6), g = glow();
        Key[] ks = {top, l, r, bottom};
        int[][] at = {{1, 0}, {0, 1}, {2, 1}, {1, 2}};
        for (int i = 0; i < 4; i++) {
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(cell + 2 * g, cell + 2 * g);
            p.leftMargin = at[i][0] * (cell + gap);
            p.topMargin = at[i][1] * (cell + gap);
            f.addView(ks[i].v, p);
        }
        f.setMinimumWidth(3 * cell + 2 * gap + 2 * g);
        f.setMinimumHeight(3 * cell + 2 * gap + 2 * g);
        return f;
    }

    /** Room around a key for its green glow when lit (6 px). */
    private int glow() { return t.px(6); }

    // ---- the pieces ---------------------------------------------------------------------------------

    private final class Key {
        final TextView v;
        final float radius;
        boolean lit;
        final Drawable off, on;

        Key(TextView v, float radius) {
            this.v = v;
            this.radius = radius;
            off = face(false);
            on = face(true);
            v.setBackground(off);
        }

        private Drawable face(boolean lit) {
            GradientDrawable f = ui.round(lit ? Look.GREEN : Look.RAISED, radius);
            if (!lit) f.setStroke(t.px(2), Look.DEEP);
            int g = glow();
            LayerDrawable d = lit ? new LayerDrawable(new Drawable[]{ui.round(0x403DDC97, radius + 6), f})
                    : new LayerDrawable(new Drawable[]{new GradientDrawable(), f});
            d.setLayerInset(1, g, g, g, g);
            return d;
        }

        void set(boolean lit) {
            if (this.lit == lit) return;
            this.lit = lit;
            v.setBackground(lit ? on : off);
            v.setTextColor(lit ? Look.GREEN_TEXT : Look.TEXT);
        }
    }

    /** A key: round 64 (22/700) or a wide pill 120 x 48 (18/700). */
    private Key key(String label, boolean wide) {
        TextView v = ui.text(label, wide ? 18 : 22, Look.TEXT, 700);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setFocusable(false);
        int g = glow();
        v.setLayoutParams(new LinearLayout.LayoutParams(t.px(wide ? 120 : 64) + 2 * g, t.px(wide ? 48 : 64) + 2 * g));
        return new Key(v, wide ? 24 : 32);
    }

    private final class Trigger {
        final LinearLayout view;
        final TextView pct;
        final View fill;
        final FrameLayout bar;
        float value = -1;

        Trigger(String name) {
            view = new LinearLayout(ControllerTestActivity.this);
            view.setOrientation(LinearLayout.VERTICAL);
            LinearLayout hd = new LinearLayout(ControllerTestActivity.this);
            hd.addView(ui.text(name, 17, Look.MUTED, 700), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            pct = ui.text("0%", 17, Look.MUTED, 700);
            hd.addView(pct);
            view.addView(hd);
            bar = new FrameLayout(ControllerTestActivity.this);
            bar.setBackground(ui.round(Look.RAISED, 6));
            bar.setClipToOutline(true);
            fill = new View(ControllerTestActivity.this);
            fill.setBackground(ui.round(Look.ACCENT, 6));
            bar.addView(fill, new FrameLayout.LayoutParams(0, t.px(12)));
            view.addView(bar, ToolsUi.top(t.px(6)));
            view.setLayoutParams(new LinearLayout.LayoutParams(t.px(200), ViewGroup.LayoutParams.WRAP_CONTENT));
            set(0f);
        }

        void set(float v) {
            if (v == value) return;
            value = v;
            pct.setText(Math.round(v * 100) + "%");
            pct.setTextColor(v > 0.05f ? Look.TEXT : Look.MUTED);
            ViewGroup.LayoutParams p = fill.getLayoutParams();
            p.width = Math.round(t.px(200) * Math.max(0f, Math.min(1f, v)));
            fill.setLayoutParams(p);
        }
    }

    private final class Stick {
        final LinearLayout view;
        final FrameLayout base;
        final View knob;
        final TextView label;
        final String name;
        boolean lit;
        float x = 9, y = 9;

        Stick(String name) {
            this.name = name;
            view = new LinearLayout(ControllerTestActivity.this);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setGravity(Gravity.CENTER_HORIZONTAL);
            view.setClipChildren(false);
            base = new FrameLayout(ControllerTestActivity.this);
            base.setClipChildren(false);
            knob = new View(ControllerTestActivity.this);
            base.addView(knob, new FrameLayout.LayoutParams(t.px(62), t.px(62), Gravity.CENTER));
            view.addView(base, new LinearLayout.LayoutParams(t.px(116), t.px(116)));
            label = ui.text("", 17, Look.MUTED, 400);
            label.setSingleLine(true);
            LinearLayout.LayoutParams ll = LibraryUi.wrap();
            ll.topMargin = t.px(8);
            view.addView(label, ll);
            look(false);
            set(0, 0, false);
        }

        private void look(boolean on) {
            GradientDrawable b = Look.oval(Look.STICK_BASE);
            b.setStroke(t.px(2), on ? Look.ACCENT : Look.DEEP);
            base.setBackground(b);
            GradientDrawable k = Look.oval(on ? Look.ACCENT : Look.DEEP);
            k.setStroke(t.px(3), Look.PAGE);
            knob.setBackground(k);
        }

        void set(float nx, float ny, boolean pressed) {
            boolean on = pressed || Math.hypot(nx, ny) > 0.05;
            if (on != lit) { lit = on; look(on); }
            if (nx == x && ny == y) return;
            x = nx;
            y = ny;
            knob.setTranslationX(nx * t.px(30));
            knob.setTranslationY(ny * t.px(30));
            // a stick at rest reads "centred": tiny drift would only make the numbers flicker
            label.setText(Math.hypot(nx, ny) <= 0.05 ? name + " · centred" : name + " · " + xy(nx, ny));
        }
    }

    // ---- the side: just pressed, this controller ---------------------------------------------------

    private LinearLayout sideColumn() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        LinearLayout pressed = sideCard("Just pressed");
        pressList = new LinearLayout(this);
        pressList.setOrientation(LinearLayout.VERTICAL);
        pressed.addView(pressList, ToolsUi.top(t.px(12)));
        c.addView(pressed);
        LinearLayout me = sideCard("This controller");
        labelsLine = ui.text("", 19, Look.MUTED, 400);
        Look.lineHeight(labelsLine, 1.5f);
        me.addView(labelsLine, ToolsUi.top(t.px(10)));
        rumbleLine = ui.text("", 19, Look.MUTED, 400);
        Look.lineHeight(rumbleLine, 1.5f);
        me.addView(rumbleLine);
        c.addView(me, ToolsUi.top(t.px(16)));
        return c;
    }

    private LinearLayout sideCard(String title) {
        LinearLayout k = new LinearLayout(this);
        k.setOrientation(LinearLayout.VERTICAL);
        k.setBackground(t.card(24, false)); // the board's plain .card: radius 24, no hairline
        k.setPadding(t.px(24), t.px(22), t.px(24), t.px(22));
        TextView e = ui.eyebrow(title);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.px(17));
        k.addView(e);
        return k;
    }

    private void add(String label, String value) { add(-1, label, value); }

    private void add(int s, String label, String value) {
        if (s >= 0 && pads.connectedCount() > 1) value = "P" + (s + 1) + " · " + value;
        presses.add(0, new Press(label, value));
        while (presses.size() > 5) presses.remove(presses.size() - 1);
        showPresses();
    }

    /** Sticks and triggers: one line that follows the movement instead of a line per change. */
    private void analog(int s, String label, String value) {
        String v = s >= 0 && pads.connectedCount() > 1 ? "P" + (s + 1) + " · " + value : value;
        if (!presses.isEmpty()) {
            Press p = presses.get(0);
            if (p.label.equals(label) && SystemClock.uptimeMillis() - p.at < NEW_MS) {
                p.value = v;
                p.at = SystemClock.uptimeMillis();
                return;
            }
        }
        add(-1, label, v);
    }

    private void showPresses() {
        if (pressList == null) return;
        pressList.removeAllViews();
        long now = SystemClock.uptimeMillis();
        if (presses.isEmpty()) {
            TextView none = ui.text("Nothing yet. Press a button or move a stick.", 19, Look.DIM, 400);
            pressList.addView(none);
            return;
        }
        for (int i = 0; i < presses.size(); i++) {
            Press p = presses.get(i);
            boolean fresh = now - p.at < NEW_MS;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(t.px(40));
            TextView em = ui.text(p.label, 17, fresh ? Look.GREEN_TEXT : Look.TEXT, 700);
            em.setGravity(Gravity.CENTER);
            em.setSingleLine(true);
            em.setMinWidth(t.px(64));
            em.setPadding(t.px(10), 0, t.px(10), 0);
            em.setBackground(ui.round(fresh ? Look.GREEN : Look.RAISED, 10));
            r.addView(em, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, t.px(34)));
            TextView v = ui.text(p.value, 19, Look.TEXT, 400);
            v.setSingleLine(true);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            vl.leftMargin = t.px(14);
            r.addView(v, vl);
            long ago = (now - p.at) / 1000;
            r.addView(ui.text(ago < 2 ? "now" : ago < 60 ? ago + " s ago" : ago / 60 + " min ago", 17, Look.DIM, 400));
            pressList.addView(r, ToolsUi.top(i == 0 ? 0 : t.px(6)));
        }
    }

    /** A chip per connected controller: player number, name, battery when the TV reports it. */
    private void showChips() {
        StringBuilder key = new StringBuilder();
        List<String> lines = new ArrayList<>();
        List<Integer> seats = new ArrayList<>();
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (!pads.present(s)) continue;
            int bat = pads.battery(s);
            String line = pads.name(s) + (bat >= 0 ? " · battery " + bat + "%" : "");
            lines.add(line);
            seats.add(s);
            key.append(s).append(line).append('|');
        }
        if (lines.isEmpty()) {
            int n = PadBridge.connectedControllers();
            String line = n == 0 ? "No controller connected" : "Press a button to start";
            lines.add(line);
            seats.add(-1);
            key.append(line);
        }
        if (key.toString().equals(chipsShown)) return;
        chipsShown = key.toString();
        chips.removeAllViews();
        for (int i = 0; i < lines.size(); i++) {
            LinearLayout c = new LinearLayout(this);
            c.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable bg = ui.round(Look.CARD, 26);
            bg.setStroke(Math.max(1, t.px(1)), Look.KEY);
            c.setBackground(bg);
            int s = seats.get(i);
            c.setPadding(t.px(s >= 0 ? 8 : 20), 0, t.px(20), 0);
            if (s >= 0) {
                TextView pn = ui.text("P" + (s + 1), 17, Look.WHITE, 800);
                pn.setGravity(Gravity.CENTER);
                pn.setPadding(t.px(12), 0, t.px(12), 0);
                pn.setBackground(ui.round(Look.SEATS[s], 13));
                c.addView(pn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, t.px(38)));
            }
            TextView name = ui.text(lines.get(i), 20, s >= 0 ? Look.TEXT : Look.MUTED, 700);
            name.setSingleLine(true);
            LinearLayout.LayoutParams nl = LibraryUi.wrap();
            if (s >= 0) nl.leftMargin = t.px(12);
            c.addView(name, nl);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, t.px(52));
            if (i > 0) cl.leftMargin = t.px(12);
            chips.addView(c, cl);
        }
    }
}
