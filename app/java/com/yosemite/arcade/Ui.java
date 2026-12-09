package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared look for the app's own TV screens: big, D-pad friendly, clear focus. */
final class Ui {

    // One palette for the whole app (Look). These names stay for the settings screens.
    static final int BG = Look.PAGE;
    static final int PANEL = Look.CARD;
    static int ACCENT = Look.ACCENT; // follows the accent colour setting (Look.applyAccent)
    static final int TEXT = Look.TEXT;
    static final int MUTED = Look.MUTED;

    private Ui() { }

    /**
     * Whether a screen is still alive: there, not finishing and not destroyed. The one check for "is this screen still
     * there" before work that comes back late touches it (isFinishing alone misses a screen Android destroyed without
     * finishing it). A screen deciding about itself in its own lifecycle (finishing or only stopping, in onStop or
     * onDestroy) asks isFinishing, which is a different question.
     */
    static boolean alive(android.app.Activity a) { return a != null && !a.isFinishing() && !a.isDestroyed(); }

    /** How long a thread waits for the main thread's answer before it answers without it (callAndWait). */
    static final long CALL_WAIT_MS = 2000;

    /**
     * Runs `work` on the main thread and waits for its answer, from any other thread (a phone asking for a seat: the
     * seating runs where the game's state lives). The wait and the work agree on who wins: work that hasn't started
     * within CALL_WAIT_MS never runs (the asker has its `fallback` already: the phone hears "full" or "slot,0"); work
     * already under way is waited for and its answer taken.
     */
    static int callAndWait(android.os.Handler main, java.util.function.IntSupplier work, int fallback) {
        final int[] got = {fallback};
        final java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean(true);
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        main.post(() -> {
            if (!open.compareAndSet(true, false)) return; // too late: the asker already answered without it
            try { got[0] = work.getAsInt(); } finally { done.countDown(); }
        });
        try {
            if (!done.await(CALL_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS) && !open.compareAndSet(true, false)) done.await();
        } catch (InterruptedException ignored) { }
        return got[0];
    }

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

    /** A full-width, focusable row: the white focus ring around it when selected. */
    static TextView button(Context c, String label, View.OnClickListener click) {
        return button(c, label, click, Look.PAGE);
    }

    /** gapColor: what the ring's gap shows (Look.CARD inside dialogs, the panel's colour in a panel). */
    static TextView button(Context c, String label, View.OnClickListener click, int gapColor) {
        return style(c, text(c, label, 14, TEXT), click, gapColor);
    }

    private static TextView style(Context c, TextView b, View.OnClickListener click, int gapColor) {
        b.setFocusable(true);
        b.setFocusableInTouchMode(false);
        b.setClickable(true);
        b.setGravity(Gravity.CENTER_VERTICAL);
        int gap = Look.px(c, 3), ring = Look.px(c, gapColor == Look.PAGE ? 4 : 3), in = gap + ring;
        b.setPadding(dp(c, 18) + in, dp(c, 13) + in, dp(c, 18) + in, dp(c, 13) + in);
        GradientDrawable face = new GradientDrawable();
        face.setColor(PANEL);
        face.setCornerRadius(dp(c, 11));
        b.setBackground(Look.control(c, face, dp(c, 11) / Look.k(c), gapColor, gap, ring));
        b.setOutlineProvider(null);
        Look.lift(b, gapColor == Look.CARD ? 1f : Look.FOCUS_SCALE); // (no growing inside a dialog, as its own buttons)
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 8) - 2 * in; // the ring's room on both rows is part of the gap
        b.setLayoutParams(lp);
        return b;
    }

    /**
     * A row with something drawn at its right end (a value, a switch). Keeps that drawing the row's size when a
     * caller changes the text size afterwards (the overlay panels do).
     */
    static final class SideText extends TextView {
        Look.TextDrawable value;
        Look.SwitchDrawable sw;

        SideText(Context c) { super(c); }

        @Override public void setTextSize(float sp) {
            super.setTextSize(sp);
            refresh();
        }

        void refresh() {
            android.graphics.drawable.Drawable d = sw;
            if (value != null) { value.setTextSize(getTextSize() * 18f / 22f); d = value; }
            if (d == null) return;
            d.setBounds(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
            setCompoundDrawablesRelative(null, null, d, null);
            setCompoundDrawablePadding(dp(getContext(), 12));
        }
    }

    private static SideText side(Context c, String label, int gapColor) {
        SideText t = new SideText(c);
        t.setText(label);
        t.setTextSize(14);
        t.setTextColor(TEXT);
        style(c, t, null, gapColor);
        return t;
    }

    /** Label left, its value right (MUTED); OK cycles through the choices. */
    static TextView choice(Context c, String label, String[] names, int current, ChoiceListener l) {
        return choice(c, label, names, current, l, Look.PAGE);
    }

    /** gapColor: what the ring's gap shows (the panel's colour in a panel). */
    static TextView choice(Context c, String label, String[] names, int current, ChoiceListener l, int gapColor) {
        final int[] idx = {Math.max(0, Math.min(current, names.length - 1))};
        final SideText b = side(c, label, gapColor);
        b.value = new Look.TextDrawable(names[idx[0]], MUTED, b.getTextSize() * 18f / 22f, Look.font(400));
        b.refresh();
        b.setOnClickListener(v -> {
            idx[0] = (idx[0] + 1) % names.length;
            b.value.setText(names[idx[0]]);
            b.refresh();
            l.onChoice(idx[0]);
        });
        return b;
    }

    interface ChoiceListener { void onChoice(int index); }

    /** Label left, a switch right; OK flips it, then tells l. */
    static TextView toggle(Context c, String label, boolean on, ToggleListener l) {
        return toggle(c, label, on, l, Look.PAGE);
    }

    static TextView toggle(Context c, String label, boolean on, ToggleListener l, int gapColor) {
        final SideText b = side(c, label, gapColor);
        b.sw = Look.switchDrawable(c, on);
        b.refresh();
        b.setOnClickListener(v -> {
            b.sw.setOn(!b.sw.isOn(), true);
            l.onToggle(b.sw.isOn());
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
        if (Device.touch(c)) e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI); // sideways phone: type in our field, not in a full-screen box
        e.setTextColor(TEXT);
        e.setHintTextColor(Look.DIM);
        e.setBackgroundTintList(ColorStateList.valueOf(ACCENT));
        return e;
    }

    /**
     * Show a form with filled-in fields without the on-screen keyboard: on a TV it pops up
     * over the other fields and the Save button. OK on a field opens it when you want to type.
     */
    static Dlg showForm(Dlg.Builder b) {
        Dlg d = b.create();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        d.show();
        return d;
    }

    /**
     * A phone or tablet: Android's share sheet with this text (a chat app, Messages, mail). False when nothing on the
     * device takes plain text. Leaving for the chat app puts a game in the background: the game keeper holds it for
     * 5 minutes (StreamActivity.goAway).
     */
    static boolean share(Activity a, String text, String title) {
        if (a == null || text == null || Device.tv(a)) return false;
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        try {
            a.startActivity(Intent.createChooser(send, title));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** The app's dialog (Dlg): same builder calls as Android's AlertDialog, the redesign's look. */
    static Dlg.Builder dialog(Context c, String title) {
        return new Dlg.Builder(c, title);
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
        box.setPadding(0, Look.px(c, 8), 0, 0); // the dialog has its own padding
        return box;
    }

    /**
     * On a 4K TV, ask for 1080p at the same refresh rate while this window is on screen.
     * Web pages and in-browser games then draw a quarter of the pixels, which entry-level TV
     * graphics chips need for smooth menus. Applies to this window only: Android returns to the
     * TV's own mode when you leave the app. The TV may blank for a moment when it switches.
     */
    private static int ownW, ownH, ownMode;

    static void applyDisplayMode(Activity a) {
        Look.applyAccent(a); // the accent colour setting, on every screen (games and the website view too)
        android.view.Window w = a.getWindow();
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        int want = 0;
        android.view.Display d = a.getWindowManager().getDefaultDisplay();
        android.view.Display.Mode cur = d.getMode();
        // The TV's own picture size, as it was before any of our windows asked for one. "Now" may be the 1080p we
        // asked for ourselves: taking it as the TV's size kept 1080p on after "1080p picture" was switched off.
        if (ownW == 0 && lp.preferredDisplayModeId == 0) { ownW = cur.getPhysicalWidth(); ownH = cur.getPhysicalHeight(); ownMode = cur.getModeId(); }
        int w0 = ownW > 0 ? ownW : cur.getPhysicalWidth(), h0 = ownW > 0 ? ownH : cur.getPhysicalHeight();
        android.view.Display.Mode[] modes = d.getSupportedModes(); // (asked once: it goes to the display service)
        if (Device.tv(a) && new Store(a).hd1080()) { // the 1080p picture setting is a TV's (Settings hides it in the hand)
            int widest = 0;
            for (android.view.Display.Mode m : modes) widest = Math.max(widest, m.getPhysicalWidth());
            if (widest > 1920) { w0 = 1920; h0 = 1080; } // a 4K TV (also when it's already showing our 1080p mode)
        }
        // Same refresh family as now, but 60.000 rather than 59.94 when the TV has both (Fire TV runs 59.94): games
        // stream at 60, and at 59.94 one frame in a thousand has to be shown twice.
        float goal = Math.abs(cur.getRefreshRate() - 60f) < 0.1f ? 60f : cur.getRefreshRate();
        android.view.Display.Mode best = null;
        for (android.view.Display.Mode m : modes) {
            if (m.getPhysicalWidth() != w0 || m.getPhysicalHeight() != h0) continue;
            if (Math.abs(m.getRefreshRate() - cur.getRefreshRate()) >= 1f) continue;
            if (best == null || Math.abs(m.getRefreshRate() - goal) < Math.abs(best.getRefreshRate() - goal)) best = m;
        }
        // asked for on every screen: "now" may only be the mode the screen before ours asked for, and a window that
        // asks for nothing gets the TV's own mode back (seen: a stream at 4K 59.94 after a game page at 1080p 60)
        // the TV's own mode is what a window that asks for nothing gets: a new screen then needs no new window
        // attributes (each set is a relayout), only when it wants another mode (1080p on a 4K TV, 60 over 59.94)
        if (best != null && best.getModeId() != ownMode) want = best.getModeId();
        if (lp.preferredDisplayModeId != want) {
            lp.preferredDisplayModeId = want;
            w.setAttributes(lp);
        }
    }

    /** Full screen, no system bars (the game screens). */
    @SuppressWarnings("deprecation")
    static void immersive(Activity a) { immersive(a.getWindow()); }

    @SuppressWarnings("deprecation")
    static void immersive(android.view.Window w) {
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /**
     * In the hand, a screen for browsing (Device.keepsBack): the whole display at the top as immersive() gives it, but
     * Android's navigation bar stays, in the page's colour, so Back and Home are always there. The window's content
     * ends above that bar (Device.measure counts it out).
     */
    @SuppressWarnings("deprecation")
    static void browsing(android.view.Window w) {
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setNavigationBarColor(Look.PAGE);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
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
                android.net.wifi.WifiManager.WifiLock l = wm.createWifiLock(mode, "yosemite-arcade-stream");
                l.setReferenceCounted(false);
                l.acquire();
                return l;
            }
            if (!want && held != null) { held.release(); return null; }
        } catch (Exception ignored) { }
        return held;
    }

    /**
     * A QR code as close to about pixels across as whole-pixel squares allow, with no white beyond its own 2-square
     * edge: qr() pads the rest of its size with white (a long link at 3.6 px a square loses a sixth of the space),
     * so a card that hugs the code uses this one (Overlays.nobodyCard). Never smaller than 1 px a square.
     */
    static android.graphics.Bitmap qrFit(String text, int about) {
        try {
            java.util.Map<com.google.zxing.EncodeHintType, Object> hints =
                    new java.util.EnumMap<>(com.google.zxing.EncodeHintType.class);
            hints.put(com.google.zxing.EncodeHintType.MARGIN, 2);
            com.google.zxing.common.BitMatrix m = new com.google.zxing.qrcode.QRCodeWriter()
                    .encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, hints); // one pixel a square
            int n = m.getWidth(), k = QrSize.scale(n, about), w = n * k;
            int[] px = new int[w * w];
            for (int y = 0; y < w; y++)
                for (int x = 0; x < w; x++)
                    px[y * w + x] = m.get(x / k, y / k) ? 0xFF000000 : 0xFFFFFFFF;
            return android.graphics.Bitmap.createBitmap(px, w, w, android.graphics.Bitmap.Config.ARGB_8888);
        } catch (Exception e) {
            return qr(text, about);
        }
    }

    /** Plain Java (no Android: tests load it without Ui). */
    static final class QrSize {
        /** Pixels a square for a code n squares across shown about px wide: the nearest whole number, at least 1. */
        static int scale(int n, int about) { return n <= 0 ? 1 : Math.max(1, Math.round(about / (float) n)); }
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
}
