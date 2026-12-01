package com.yosemite.arcade;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared look for the app's own TV screens: big, D-pad friendly, clear focus. */
final class Ui {

    // One palette for the whole app: the library's (LibraryUi). These names stay for the settings screens.
    static final int BG = LibraryUi.BG;
    static final int PANEL = LibraryUi.CARD;
    static final int ACCENT = LibraryUi.ACCENT;
    static final int TEXT = LibraryUi.TEXT;
    static final int MUTED = LibraryUi.MUTED;
    static final int OK = 0xFF7BE3A8;
    static final int BAD = 0xFFFF8A9A;

    private Ui() { }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    /** Scrollable page: returns the column to add content to. */
    static LinearLayout page(Activity a) {
        ScrollView sv = new ScrollView(a);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipToPadding(false);
        // the library's margins (96 design px), and rows no wider than is comfortable to read
        col.setPadding(dp(a, 48), dp(a, 36), dp(a, 48), dp(a, 48));
        sv.addView(col, new ScrollView.LayoutParams(dp(a, 760), ViewGroup.LayoutParams.WRAP_CONTENT));
        a.setContentView(sv);
        return col;
    }

    static TextView title(Context c, String s) {
        TextView t = text(c, s, 26, TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(-0.01f);
        return t;
    }

    static TextView heading(Context c, String s) {
        TextView t = text(c, s, 9.5f, LibraryUi.EYEBROW);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setAllCaps(true);
        t.setLetterSpacing(0.16f);
        t.setPadding(0, dp(c, 22), 0, dp(c, 8));
        return t;
    }

    /** The explanation under a setting: small, quiet, with room before the next row. */
    static TextView note(Context c, String s) {
        TextView t = text(c, s, 11.5f, MUTED);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(dp(c, 10), dp(c, 2), dp(c, 10), dp(c, 14));
        return t;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    /** A full-width, focusable row that highlights when selected. */
    static TextView button(Context c, String label, View.OnClickListener click) {
        TextView b = text(c, label, 14, TEXT);
        b.setFocusable(true);
        b.setFocusableInTouchMode(false);
        b.setClickable(true);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(c, 18), dp(c, 13), dp(c, 18), dp(c, 13));
        b.setBackground(states(c));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 8);
        b.setLayoutParams(lp);
        return b;
    }

    /** A row showing "Label: value" that cycles through choices when pressed. */
    static TextView choice(Context c, String label, String[] names, int current, ChoiceListener l) {
        final int[] idx = {Math.max(0, Math.min(current, names.length - 1))};
        final TextView b = button(c, "", null);
        b.setText(label + ":  " + names[idx[0]]);
        b.setOnClickListener(v -> {
            idx[0] = (idx[0] + 1) % names.length;
            b.setText(label + ":  " + names[idx[0]]);
            l.onChoice(idx[0]);
        });
        return b;
    }

    interface ChoiceListener { void onChoice(int index); }

    static TextView toggle(Context c, String label, boolean on, ToggleListener l) {
        final boolean[] state = {on};
        final TextView b = button(c, "", null);
        b.setText(label + ":  " + (on ? "On" : "Off"));
        b.setOnClickListener(v -> {
            state[0] = !state[0];
            b.setText(label + ":  " + (state[0] ? "On" : "Off"));
            l.onToggle(state[0]);
        });
        return b;
    }

    interface ToggleListener { void onToggle(boolean on); }

    static EditText input(Context c, String hint, String value) {
        EditText e = new EditText(c);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        e.setTextColor(TEXT);
        e.setHintTextColor(0xFF7E6A9E);
        e.setBackgroundTintList(ColorStateList.valueOf(ACCENT));
        return e;
    }

    /**
     * Show a form with filled-in fields without the on-screen keyboard: on a TV it pops up
     * over the other fields and the Save button. OK on a field opens it when you want to type.
     */
    static AlertDialog showForm(AlertDialog.Builder b) {
        AlertDialog d = b.create();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        d.show();
        return d;
    }

    static AlertDialog.Builder dialog(Context c, String title) {
        return new AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert) {
            // the app's own card instead of Android's grey box: same colour and corners as the library's cards
            @Override public AlertDialog create() {
                AlertDialog d = super.create();
                if (d.getWindow() != null) {
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(LibraryUi.CARD);
                    bg.setCornerRadius(dp(c, 14));
                    bg.setStroke(dp(c, 1), LibraryUi.KEY);
                    d.getWindow().setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(bg, dp(c, 16)));
                    d.getWindow().setDimAmount(0.6f);
                }
                return d;
            }
        }.setTitle(title)
                // a controller works in dialogs like the remote: A presses (or types in a field), B cancels
                .setOnKeyListener((d, k, e) -> {
                    if (!PadBridge.isFromController(e.getDevice(), e.getSource())) return false;
                    if (k != KeyEvent.KEYCODE_BUTTON_A && k != KeyEvent.KEYCODE_BUTTON_B) return false;
                    if (e.getAction() == KeyEvent.ACTION_UP) {
                        if (k == KeyEvent.KEYCODE_BUTTON_B) d.cancel();
                        else press(((android.app.Dialog) d).getCurrentFocus());
                    }
                    return true;
                });
    }

    /**
     * A controller's A on a focused item: a text field opens the on-screen keyboard
     * (a plain click doesn't on a TV), anything else is clicked.
     */
    static void press(View f) {
        if (f == null) return;
        if (f instanceof EditText) {
            f.requestFocus();
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                    f.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(f, android.view.inputmethod.InputMethodManager.SHOW_FORCED);
            return;
        }
        f.performClick();
    }

    static LinearLayout dialogBox(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(c, 24), dp(c, 8), dp(c, 24), 0);
        return box;
    }

    /**
     * On a 4K TV, ask for 1080p at the same refresh rate while this window is on screen.
     * Web pages and in-browser games then draw a quarter of the pixels, which entry-level TV
     * graphics chips need for smooth menus. Applies to this window only: Android returns to the
     * TV's own mode when you leave the app. The TV may blank for a moment when it switches.
     */
    static void applyDisplayMode(Activity a) {
        android.view.Window w = a.getWindow();
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        int want = 0;
        if (new Store(a).hd1080()) {
            android.view.Display d = a.getWindowManager().getDefaultDisplay();
            android.view.Display.Mode cur = d.getMode();
            int widest = 0;
            for (android.view.Display.Mode m : d.getSupportedModes()) widest = Math.max(widest, m.getPhysicalWidth());
            if (widest > 1920) { // a 4K TV (also when it's already showing our 1080p mode)
                android.view.Display.Mode best = null;
                for (android.view.Display.Mode m : d.getSupportedModes()) {
                    if (m.getPhysicalWidth() != 1920 || m.getPhysicalHeight() != 1080) continue;
                    if (best == null || Math.abs(m.getRefreshRate() - cur.getRefreshRate())
                            < Math.abs(best.getRefreshRate() - cur.getRefreshRate())) best = m;
                }
                if (best != null && Math.abs(best.getRefreshRate() - cur.getRefreshRate()) < 1f) want = best.getModeId();
            }
        }
        if (lp.preferredDisplayModeId != want) {
            lp.preferredDisplayModeId = want;
            w.setAttributes(lp);
        }
    }

    /** Full screen, no system bars (the game screens). */
    @SuppressWarnings("deprecation")
    static void immersive(Activity a) {
        a.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /**
     * Wi-Fi low-latency mode while a game streams (the radio stops napping between packets). Pass the lock
     * you hold (or null) and whether you want it; returns the lock to keep (null when released).
     */
    @SuppressWarnings("deprecation")
    static android.net.wifi.WifiManager.WifiLock wifiLowLatency(Context c, android.net.wifi.WifiManager.WifiLock held, boolean want) {
        try {
            if (want && held == null) {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm == null) return null;
                int mode = android.os.Build.VERSION.SDK_INT >= 29 ? android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                        : android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                android.net.wifi.WifiManager.WifiLock l = wm.createWifiLock(mode, "arcade-tv-stream");
                l.setReferenceCounted(false);
                l.acquire();
                return l;
            }
            if (!want && held != null) { held.release(); return null; }
        } catch (Exception ignored) { }
        return held;
    }

    /** QR code bitmap for a link (phone sign-in, update downloads). */
    static android.graphics.Bitmap qr(String text, int size) {
        try {
            java.util.Map<com.google.zxing.EncodeHintType, Object> hints =
                    new java.util.EnumMap<>(com.google.zxing.EncodeHintType.class);
            hints.put(com.google.zxing.EncodeHintType.MARGIN, 2);
            com.google.zxing.common.BitMatrix m = new com.google.zxing.qrcode.QRCodeWriter()
                    .encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, hints);
            int w = m.getWidth(), h = m.getHeight();
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++)
                    px[y * w + x] = m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
            return android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888);
        } catch (Exception e) {
            return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
        }
    }

    private static StateListDrawable states(Context c) {
        StateListDrawable s = new StateListDrawable();
        // the library's focus: a white ring on a lifted card (not a block of purple)
        s.addState(new int[]{android.R.attr.state_focused}, rounded(c, LibraryUi.KEY, 0xFFFFFFFF));
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(c, LibraryUi.KEY, 0));
        s.addState(new int[]{}, rounded(c, PANEL, 0));
        return s;
    }

    private static GradientDrawable rounded(Context c, int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, 11));
        if (stroke != 0) g.setStroke(dp(c, 2), stroke);
        return g;
    }
}
