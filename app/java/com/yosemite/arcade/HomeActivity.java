package com.yosemite.arcade;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Arcade TV's home screen: what opens first, and where you land when you leave RomM.
 * A console-style dashboard (design: "Arcade TV redesign" canvas, Home A):
 *   top bar     brand + version, who's signed in, players, connection, clock
 *   centre      the server: name, what plays where, Open, how to come back; covers from
 *               the library that rotate between recently played, favorites and recently added
 *   bottom      the settings sections as a row of round buttons
 * Sizes are in the design's 1920×1080 pixels, scaled to the screen.
 *
 * RomM itself runs in MainActivity, which stays alive in the background so going back in is instant.
 */
public class HomeActivity extends TvActivity {

    private static final int REQ_SETUP = 1;
    private static final long SHELF_EVERY_MS = 5000;

    private static final int CARD = 0xFF160B26;
    private static final int CHIP = 0xFF24123D;
    private static final int CIRCLE = 0xFF1F1033;
    private static final int SOFT = 0xFFE2CCFF;
    private static final int DIM = 0xFF8F7EAD;
    private static final int GREEN = 0xFF3DDC97;
    private static final int GREY = 0xFF6E5C8C;
    private static final int WHITE = 0xFFFFFFFF;

    private Store store;
    private float k = 1f; // design px -> screen px
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextView open, statusText, userChip, padsChip, netChip, streamsLine, onTvLine;
    private View statusDot;
    private LinearLayout padDots, systems;
    private FrameLayout fan;
    private final List<TextView> tabs = new ArrayList<>();
    private HomeData data;
    private int shelf;
    private boolean loading;

    private final Runnable nextShelf = new Runnable() {
        @Override public void run() {
            if (data != null && data.shelves.size() > 1) showShelf((shelf + 1) % data.shelves.size());
            main.postDelayed(this, SHELF_EVERY_MS);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        if (store.active() == null) {
            startActivityForResult(new Intent(this, ServersActivity.class), REQ_SETUP);
        } else if (b == null && Intent.ACTION_MAIN.equals(getIntent().getAction())) {
            // launched from the TV's home screen: straight into the library or RomM (this screen stays as settings)
            if (store.startScreen() == 0) startActivity(new Intent(this, LibraryActivity.class));
            else if (store.startScreen() == 1) openRomm();
        }
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_SETUP && store.active() == null) finish(); // left setup without a server
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (store.active() == null) return;
        render();
        main.removeCallbacks(nextShelf);
        main.postDelayed(nextShelf, SHELF_EVERY_MS);
    }

    private boolean userMoved;

    /** A fresh start: Android hands focus to the first item it finds (top bar); start on Open instead. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && !userMoved && open != null) open.requestFocus();
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) userMoved = true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onPause() {
        userMoved = false;
        main.removeCallbacks(nextShelf);
        super.onPause();
    }

    // ---- layout ---------------------------------------------------------------------------

    private void render() {
        Store.Server s = store.active();
        k = getResources().getDisplayMetrics().widthPixels / 1920f;
        tabs.clear();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setPadding(px(96), px(52), px(96), px(52));
        setContentView(root);

        root.addView(header());
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        hl.topMargin = px(44);
        hl.bottomMargin = px(44);
        root.addView(hero(s), hl);
        root.addView(settingsRow(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        refreshPads();
        HomeData cached = HomeData.cached(s);
        if (cached != null) apply(cached);
        load(s);
        open.requestFocus();
        main.post(() -> { View f = getCurrentFocus(); if (f == null || !f.isAttachedToWindow()) open.requestFocus(); });
    }

    private View header() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView logo = new TextView(this);
        logo.setBackground(round(Ui.ACCENT, 14));
        Drawable pad = Icons.line(Icons.GAMEPAD, WHITE, 2f);
        pad.setBounds(0, 0, px(28), px(28));
        logo.setCompoundDrawables(pad, null, null, null);
        logo.setGravity(Gravity.CENTER);
        logo.setPadding(px(10), 0, 0, 0);
        row.addView(logo, new LinearLayout.LayoutParams(px(48), px(48)));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        LinearLayout name = new LinearLayout(this);
        name.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text("Arcade TV", 30, Ui.TEXT, true);
        name.addView(t);
        TextView v = text("v" + BuildInfo.VERSION, 15, Ui.MUTED, true);
        v.setBackground(round(CHIP, 13));
        v.setPadding(px(10), px(1), px(10), px(1));
        LinearLayout.LayoutParams vl = wrap();
        vl.leftMargin = px(12);
        name.addView(v, vl);
        brand.addView(name);
        brand.addView(text("Unofficial community player for RomM", 15, DIM, false));
        LinearLayout.LayoutParams bl = wrap();
        bl.leftMargin = px(16);
        row.addView(brand, bl);

        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));

        int errors = DebugLog.errorCount(this);
        if (errors > 0) {
            TextView warn = chip(Icons.WARN, errors + " recent error" + (errors == 1 ? "" : "s"), Ui.BAD,
                    () -> startActivity(new Intent(this, DebugActivity.class)));
            row.addView(warn, chipLp());
        }
        userChip = chip(Icons.USER, "Signed in", 0, () -> section("server"));
        row.addView(userChip, chipLp());

        LinearLayout pads = new LinearLayout(this);
        pads.setGravity(Gravity.CENTER_VERTICAL);
        pads.setPadding(px(18), 0, px(18), 0);
        pads.setBackground(focusable(CARD, CARD, 24, true));
        pads.setFocusable(true);
        pads.setClickable(true);
        pads.setOnClickListener(x -> startActivity(new Intent(this, PlayersActivity.class)));
        ImageView pi = new ImageView(this);
        pi.setImageDrawable(Icons.line(Icons.GAMEPAD, SOFT, 2f));
        pads.addView(pi, new LinearLayout.LayoutParams(px(22), px(22)));
        padDots = new LinearLayout(this);
        LinearLayout.LayoutParams dl = wrap();
        dl.leftMargin = px(12);
        pads.addView(padDots, dl);
        padsChip = text("", 18, 0xFFE9DFFF, false);
        LinearLayout.LayoutParams pl = wrap();
        pl.leftMargin = px(12);
        pads.addView(padsChip, pl);
        row.addView(pads, chipLp());

        netChip = chip(Icons.ETHERNET, network(), 0, () -> startActivity(new Intent(this, ConnectionTestActivity.class)));
        row.addView(netChip, chipLp());

        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextColor(Ui.TEXT);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(30));
        clock.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams cl = wrap();
        cl.leftMargin = px(28);
        row.addView(clock, cl);
        return row;
    }

    private View hero(Store.Server s) {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(round(CARD, 36));
        card.setPadding(px(64), px(36), px(48), px(36));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        card.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        statusDot.setBackground(round(GREY, 7));
        status.addView(statusDot, new LinearLayout.LayoutParams(px(14), px(14)));
        statusText = text("Checking " + s.name + "…", 24, Ui.MUTED, false);
        LinearLayout.LayoutParams sl = wrap();
        sl.leftMargin = px(12);
        status.addView(statusText, sl);
        left.addView(status);

        TextView name = text(s.name, 150, Ui.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setLetterSpacing(-0.025f);
        name.setIncludeFontPadding(false);
        LinearLayout.LayoutParams nl = wrap();
        nl.topMargin = px(18);
        left.addView(name, nl);

        systems = new LinearLayout(this);
        systems.setOrientation(LinearLayout.VERTICAL);
        streamsLine = systemRow(systems, Icons.STREAM, "Streams");
        onTvLine = systemRow(systems, Icons.DISPLAY, "On this TV");
        systems.setVisibility(View.GONE);
        LinearLayout.LayoutParams yl = wrap();
        yl.topMargin = px(26);
        left.addView(systems, yl);

        String label = s.name == null || s.name.trim().isEmpty() ? "RomM" : s.name.trim();
        open = new TextView(this);
        open.setText("Open your library");
        open.setTextColor(WHITE);
        open.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(32));
        open.setTypeface(Typeface.DEFAULT_BOLD);
        open.setGravity(Gravity.CENTER_VERTICAL);
        Drawable play = Icons.filled(Icons.PLAY, WHITE);
        play.setBounds(0, 0, px(28), px(28));
        open.setCompoundDrawables(play, null, null, null);
        open.setCompoundDrawablePadding(px(16));
        open.setPadding(px(44), 0, px(50), 0);
        open.setFocusable(true);
        open.setFocusableInTouchMode(true); // a fresh start can be in touch mode: still start on Open
        open.setClickable(true);
        open.setBackground(focusable(Ui.ACCENT, Ui.ACCENT, 40, false));
        open.setOnClickListener(v -> startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
        LinearLayout openRow = new LinearLayout(this);
        openRow.setGravity(Gravity.CENTER_VERTICAL);
        openRow.setClipChildren(false);
        openRow.addView(open, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(96)));
        // the RomM website only here (everything else is Arcade TV's own screens)
        TextView web = new TextView(this);
        web.setText("Open the " + label + " website");
        web.setTextColor(WHITE);
        web.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(24));
        web.setGravity(Gravity.CENTER_VERTICAL);
        web.setPadding(px(34), 0, px(34), 0);
        web.setFocusable(true);
        web.setClickable(true);
        web.setBackground(focusable(0xFF2A1846, 0xFF2A1846, 40, false));
        web.setOnClickListener(v -> openRomm());
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(72));
        wl.leftMargin = px(20);
        openRow.addView(web, wl);
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ol.topMargin = px(40);
        ol.leftMargin = -px(6); // the focus ring sits outside the button: keep the button itself aligned
        left.addView(openRow, ol);

        LinearLayout back = new LinearLayout(this);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.addView(text("Come back here from RomM:", 21, Ui.MUTED, false));
        back.addView(key(DeviceCheckActivity.isFireTv(this) ? "Menu ☰" : "Hold Back"), keyLp());
        back.addView(text("  on the remote, or", 21, Ui.MUTED, false));
        back.addView(key("Hold Select"), keyLp());
        back.addView(text("  on a controller", 21, Ui.MUTED, false));
        LinearLayout.LayoutParams kl = wrap();
        kl.topMargin = px(30);
        left.addView(back, kl);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        fan = new FrameLayout(this);
        fan.setClipChildren(false);
        right.addView(fan, new LinearLayout.LayoutParams(px(660), px(420)));
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setGravity(Gravity.CENTER);
        tabRow.setTag("tabs");
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = px(30);
        right.addView(tabRow, tl);
        card.setClipChildren(false);
        card.addView(right, new LinearLayout.LayoutParams(px(660), ViewGroup.LayoutParams.WRAP_CONTENT));
        emptyFan();
        return card;
    }

    private TextView systemRow(LinearLayout into, String icon, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = text(label.toUpperCase(java.util.Locale.US), 17, 0xFFC08CFF, true);
        l.setLetterSpacing(0.13f);
        Drawable d = Icons.line(icon, 0xFFC08CFF, 2f);
        d.setBounds(0, 0, px(20), px(20));
        l.setCompoundDrawables(d, null, null, null);
        l.setCompoundDrawablePadding(px(8));
        row.addView(l, new LinearLayout.LayoutParams(px(196), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = text("", 23, 0xFFE9DFFF, false);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.bottomMargin = px(14);
        into.addView(row, rl);
        return v;
    }

    private View settingsRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        circle(row, Icons.SERVER, "Servers", () -> startActivity(new Intent(this, ServersActivity.class)));
        circle(row, Icons.DISPLAY, "Display", () -> section("display"));
        circle(row, Icons.GAMEPAD, "Controllers", () -> section("controller"));
        circle(row, Icons.STREAM, "Streaming", () -> section("streaming"));
        circle(row, Icons.WIFI, "Connection", () -> startActivity(new Intent(this, ConnectionTestActivity.class)));
        circle(row, Icons.SOUND, "Sound", () -> section("sound"));
        circle(row, Icons.USER, "Account", () -> section("server"));
        circle(row, Icons.UPDATE, "Updates", () -> section("about"));
        return row;
    }

    private void circle(LinearLayout row, String icon, String label, Runnable r) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        final ImageView c = new ImageView(this);
        c.setImageDrawable(Icons.line(icon, SOFT, 1.8f));
        c.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        c.setPadding(px(24), px(24), px(24), px(24));
        c.setBackground(focusableOval());
        c.setFocusable(true);
        c.setClickable(true);
        c.setContentDescription(label);
        c.setOnClickListener(v -> r.run());
        col.addView(c, new LinearLayout.LayoutParams(px(88), px(88)));
        final TextView t = text(label, 16, Ui.MUTED, false);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = wrap();
        ll.topMargin = px(8);
        col.addView(t, ll);
        c.setOnFocusChangeListener((v, has) -> t.setTextColor(has ? Ui.TEXT : Ui.MUTED));
        row.addView(col, new LinearLayout.LayoutParams(px(120), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams sp = (LinearLayout.LayoutParams) col.getLayoutParams();
        sp.leftMargin = px(10);
        sp.rightMargin = px(10);
    }

    // ---- covers -----------------------------------------------------------------------------

    private void emptyFan() {
        fan.removeAllViews();
        ImageView emblem = new ImageView(this);
        emblem.setImageDrawable(Icons.line(Icons.SERVER_BIG, 0xFF24123D, 1.1f));
        fan.addView(emblem, new FrameLayout.LayoutParams(px(420), px(420), Gravity.CENTER));
    }

    private void showShelf(int i) {
        if (data == null || data.shelves.isEmpty()) { emptyFan(); return; }
        shelf = Math.max(0, Math.min(i, data.shelves.size() - 1));
        HomeData.Shelf sh = data.shelves.get(shelf);
        fan.removeAllViews();
        int n = sh.covers.size();
        float mid = (n - 1) / 2f;
        float step = n > 2 ? 85 : 100, tilt = n > 2 ? 7 : 6;
        // back to front: the outer covers first
        Integer[] order = new Integer[n];
        for (int j = 0; j < n; j++) order[j] = j;
        java.util.Arrays.sort(order, (a, b) -> Float.compare(Math.abs(b - mid), Math.abs(a - mid)));
        for (int j : order) {
            float d = j - mid, far = Math.abs(d);
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(sh.covers.get(j));
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(18));
                }
            });
            iv.setElevation(px(12 - far * 2));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(232), px(320), Gravity.CENTER);
            fan.addView(iv, lp);
            iv.setTranslationX(px(d * step));
            iv.setTranslationY(px(far * far * 7 + far * 3));
            iv.setRotation(d * tilt);
            iv.setAlpha(0f);
            iv.animate().alpha(1f).setDuration(250).start();
        }
        for (int t = 0; t < tabs.size(); t++) styleTab(tabs.get(t), t == shelf);
    }

    private void buildTabs() {
        LinearLayout row = getWindow().getDecorView().findViewWithTag("tabs");
        if (row == null) return;
        row.removeAllViews();
        tabs.clear();
        if (data == null || data.shelves.size() < 2) return;
        for (int i = 0; i < data.shelves.size(); i++) {
            final int idx = i;
            TextView t = text(data.shelves.get(i).label, 17, Ui.MUTED, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(22), 0, px(22), 0);
            t.setFocusable(true);
            t.setClickable(true);
            t.setOnClickListener(v -> {
                showShelf(idx);
                main.removeCallbacks(nextShelf);
                main.postDelayed(nextShelf, SHELF_EVERY_MS * 2);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(48));
            lp.leftMargin = px(6);
            lp.rightMargin = px(6);
            row.addView(t, lp);
            tabs.add(t);
        }
    }

    private void styleTab(TextView t, boolean on) {
        t.setBackground(focusable(on ? Ui.TEXT : CHIP, on ? Ui.TEXT : CHIP, 24, true));
        t.setTextColor(on ? 0xFF140A22 : Ui.MUTED);
    }

    // ---- data --------------------------------------------------------------------------------

    private void load(final Store.Server s) {
        if (loading) return;
        loading = true;
        final int w = px(232), h = px(320);
        final Context app = getApplicationContext();
        new Thread(() -> {
            HomeData d = HomeData.load(app, s, w, h);
            if (!d.reachable) { // busy moment (RomM loading, Wi-Fi waking): one more try before saying so
                try { Thread.sleep(2500); } catch (InterruptedException ignored) { }
                d = HomeData.load(app, s, w, h);
            }
            final HomeData got = d;
            runOnUiThread(() -> {
                loading = false;
                if (isFinishing() || store.active() == null || !store.active().id.equals(s.id)) return;
                if (!got.reachable && data != null && data.reachable) return; // keep the last good answer
                apply(got);
            });
        }, "arcade-home-data").start();
    }

    private void apply(HomeData d) {
        data = d;
        if (!d.reachable) {
            statusDot.setBackground(round(Ui.BAD, 7));
            statusText.setText("Can't reach the server right now · Open will retry");
        } else {
            statusDot.setBackground(round(GREEN, 7));
            statusText.setText("Connected · " + (d.home ? "home network" : "away address"));
        }
        userChip.setText((d.user == null ? "Not signed in" : d.user)
                + (d.version.isEmpty() ? "" : "  ·  RomM " + d.version));
        String net = network();
        netChip.setText(d.delayMs >= 0 ? net + "  ·  " + d.delayMs + " ms" : net);
        boolean any = !d.streams.isEmpty() || !d.onTv.isEmpty();
        systems.setVisibility(any ? View.VISIBLE : View.GONE);
        ((View) streamsLine.getParent()).setVisibility(d.streams.isEmpty() ? View.GONE : View.VISIBLE);
        streamsLine.setText(android.text.TextUtils.join("  ·  ", d.streams));
        ((View) onTvLine.getParent()).setVisibility(d.onTv.isEmpty() ? View.GONE : View.VISIBLE);
        onTvLine.setText(android.text.TextUtils.join("  ·  ", d.onTv) + (d.onTvMore > 0 ? "  + " + d.onTvMore + " more" : ""));
        boolean tabsHadFocus = false;
        for (TextView t : tabs) if (t.hasFocus()) tabsHadFocus = true;
        buildTabs();
        showShelf(Math.min(shelf, Math.max(0, d.shelves.size() - 1)));
        if (tabsHadFocus && !tabs.isEmpty()) tabs.get(shelf).requestFocus();
        View f = getCurrentFocus();
        if (!tabsHadFocus && (f == null || !f.isAttachedToWindow())) open.requestFocus();
    }

    private void refreshPads() {
        padDots.removeAllViews();
        boolean[] slots = new boolean[4];
        String first = null;
        int firstBattery = -1;
        org.json.JSONObject players = store.players();
        int count = 0;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (!PadBridge.isController(d)) continue;
            count++;
            org.json.JSONObject p = players.optJSONObject(d.getDescriptor());
            int slot = p != null ? p.optInt("slot") : -1;
            if (slot < 0 || slot > 3) for (int i = 0; i < 4; i++) if (!slots[i]) { slot = i; break; }
            if (slot >= 0 && slot < 4) slots[slot] = true;
            if (slot == 0 || first == null) {
                first = "P" + (slot + 1);
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    try {
                        android.hardware.BatteryState b = d.getBatteryState();
                        if (b.isPresent()) firstBattery = Math.round(b.getCapacity() * 100);
                    } catch (Exception ignored) { }
                }
            }
        }
        for (int i = 0; i < 4; i++) {
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            if (slots[i]) g.setColor(GREEN); else g.setStroke(px(2), 0xFF4A3868);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(10), px(10));
            if (i > 0) lp.leftMargin = px(6);
            padDots.addView(dot, lp);
        }
        padsChip.setText(count == 0 ? "No controllers" : first + (firstBattery >= 0 ? " · " + firstBattery + "%" : "")
                + (count > 1 ? "  +" + (count - 1) : ""));
    }

    private String network() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc == null) return "Offline";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
            return "Online";
        } catch (Exception e) {
            return "Online";
        }
    }

    // ---- navigation --------------------------------------------------------------------------

    private void section(String name) {
        startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, name));
    }

    /** Into RomM (MainActivity stays alive in the background, so this is instant after the first time). */
    private void openRomm() {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    @Override
    public void onBackPressed() {
        if (!isTaskRoot()) { finish(); return; } // opened from the library: back to it
        Ui.dialog(this, "Exit Arcade TV?")
                .setMessage("You'll stay signed in to RomM.")
                .setPositiveButton("Exit", (d, w) -> finishAffinity())
                .setNegativeButton("Stay", null)
                .show();
    }

    // ---- building blocks ---------------------------------------------------------------------

    private int px(float designPx) {
        return Math.round(designPx * k);
    }

    private TextView text(String s, float designPx, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(designPx));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView chip(String icon, String label, int color, Runnable r) {
        TextView t = text(label, 18, color == 0 ? 0xFFE9DFFF : color, false);
        Drawable d = Icons.line(icon, color == 0 ? SOFT : color, 2f);
        d.setBounds(0, 0, px(22), px(22));
        t.setCompoundDrawables(d, null, null, null);
        t.setCompoundDrawablePadding(px(10));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(px(18), 0, px(18), 0);
        t.setFocusable(true);
        t.setClickable(true);
        t.setBackground(focusable(CARD, CARD, 24, true));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52));
        lp.leftMargin = px(14);
        return lp;
    }

    private TextView key(String label) {
        TextView t = text(label, 18, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(14), 0, px(14), 0);
        t.setBackground(round(0xFF2A1846, 17));
        return t;
    }

    private LinearLayout.LayoutParams keyLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(38));
        lp.leftMargin = px(12);
        return lp;
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private GradientDrawable round(int fill, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(px(radius));
        return g;
    }

    /**
     * Normal look, and when selected a white ring just outside it (the remote's position, readable
     * from the couch). small: a thinner ring for chips and tabs.
     */
    private StateListDrawable focusable(int normal, int focusedFill, float radius, boolean small) {
        int ring = px(small ? 3 : 4), gap = px(small ? 3 : 5);
        GradientDrawable outer = new GradientDrawable();
        outer.setColor(0);
        outer.setCornerRadius(px(radius) + gap + ring);
        outer.setStroke(ring, WHITE);
        GradientDrawable inner = round(focusedFill == normal && small ? 0xFF2A1846 : focusedFill, radius);
        LayerDrawable sel = new LayerDrawable(new Drawable[]{outer, inner});
        sel.setLayerInset(1, gap + ring, gap + ring, gap + ring, gap + ring);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, sel);
        LayerDrawable plain = new LayerDrawable(new Drawable[]{round(normal, radius)});
        plain.setLayerInset(0, gap + ring, gap + ring, gap + ring, gap + ring);
        s.addState(new int[]{}, plain);
        return s;
    }

    private StateListDrawable focusableOval() {
        int ring = px(4), gap = px(4);
        GradientDrawable outer = new GradientDrawable();
        outer.setShape(GradientDrawable.OVAL);
        outer.setStroke(ring, WHITE);
        GradientDrawable on = new GradientDrawable();
        on.setShape(GradientDrawable.OVAL);
        on.setColor(Ui.ACCENT);
        LayerDrawable sel = new LayerDrawable(new Drawable[]{outer, on});
        sel.setLayerInset(1, gap + ring, gap + ring, gap + ring, gap + ring);
        GradientDrawable off = new GradientDrawable();
        off.setShape(GradientDrawable.OVAL);
        off.setColor(CIRCLE);
        LayerDrawable plain = new LayerDrawable(new Drawable[]{off});
        plain.setLayerInset(0, gap + ring, gap + ring, gap + ring, gap + ring);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, sel);
        s.addState(new int[]{}, plain);
        return s;
    }
}
