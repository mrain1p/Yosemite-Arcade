package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Building blocks of the Settings screens (boards Settings*, ServerEdit): cards, toggle and link rows, a column that
 * keeps the boards' gaps while focusable controls carry their 7 px ring room, a scroll view that leaves scrolling to
 * Look.scrollIntoView, and the small server check the server card and the streaming page show.
 */
final class SettingsKit {

    final Activity a;
    final LibraryUi ui;
    final int in; // the ring room around a focusable control

    SettingsKit(Activity a) {
        this.a = a;
        ui = new LibraryUi(a);
        in = ui.inset();
    }

    int px(float v) { return ui.px(v); }

    // ---- layout --------------------------------------------------------------------------------------------

    /** A vertical stack with a designed gap between its children's visible edges. */
    static final class Col {
        LinearLayout v;
        float gap;
        boolean lastRing;
    }

    Col column(float gap) {
        Col c = new Col();
        c.v = new LinearLayout(a);
        c.v.setOrientation(LinearLayout.VERTICAL);
        c.v.setClipChildren(false);
        c.v.setClipToPadding(false);
        c.gap = gap;
        return c;
    }

    /** ring: the child is (or is a row of) focusable controls laid out with ring room around their visible shape. */
    void add(Col c, View child, boolean ring) {
        add(c, child, ring, c.v.getChildCount() == 0 ? 0 : c.gap);
    }

    void add(Col c, View child, boolean ring, float gapBefore) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ViewGroup.LayoutParams had = child.getLayoutParams();
        if (had != null && had.height > 0) lp.height = had.height;
        int top = c.v.getChildCount() == 0 ? 0 : px(gapBefore);
        if (c.v.getChildCount() > 0 && c.lastRing) top -= in;
        if (ring) {
            top -= in; // its visible edge, not its ring room, sits at the gap
            lp.leftMargin = -in;
            lp.rightMargin = -in;
        }
        lp.topMargin = top;
        c.v.addView(child, lp);
        c.lastRing = ring;
    }

    /** A horizontal row of focusable controls with a designed gap between them (add the row to a Col with ring = true). */
    LinearLayout controls(float gap, View... views) {
        LinearLayout r = hrow();
        for (View v : views) {
            if (v == null) continue;
            ViewGroup.LayoutParams p = v.getLayoutParams();
            LinearLayout.LayoutParams lp = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r.getChildCount() > 0) lp.leftMargin = px(gap) - 2 * in;
            r.addView(v, lp);
        }
        return r;
    }

    /**
     * controls(), except upright on a phone: there the buttons wrap onto a second line when the row is too wide for
     * the page (a TV's row of four buttons is wider than a phone held upright).
     */
    ViewGroup buttons(float gap, View... views) {
        if (!Look.narrow(a)) return controls(gap, views);
        LibraryUi.FlowRow r = new LibraryUi.FlowRow(a, px(gap) - 2 * in, px(gap) - 2 * in);
        for (View v : views) {
            if (v == null) continue;
            ViewGroup.LayoutParams p = v.getLayoutParams();
            r.addView(v, p instanceof LinearLayout.LayoutParams ? p
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return r;
    }

    /**
     * Equal columns of focusable rows (the boards' grids of toggles). Upright on a phone: one column (a screen that
     * turns lays its page out again for its new form, so the grid follows).
     */
    LinearLayout grid(float gap, int columns, View... views) {
        return grid(gap, columns, 1, views);
    }

    /** grid(), with its own number of columns upright on a phone (the four seat cards: two by two). */
    LinearLayout grid(float gap, int columns, int narrowColumns, View... views) {
        if (Look.narrow(a)) columns = narrowColumns;
        LinearLayout out = new LinearLayout(a);
        out.setOrientation(LinearLayout.VERTICAL);
        out.setClipChildren(false);
        out.setClipToPadding(false);
        LinearLayout row = null;
        int n = 0;
        for (View v : views) {
            if (v == null) continue;
            if (n % columns == 0) {
                row = hrow();
                row.setGravity(Gravity.TOP);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (n > 0) rl.topMargin = px(gap) - 2 * in;
                out.addView(row, rl);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (n % columns > 0) lp.leftMargin = px(gap) - 2 * in;
            row.addView(v, lp);
            n++;
        }
        // an unfinished last row keeps the column widths
        while (row != null && n % columns != 0) {
            View pad = new View(a);
            // MATCH_PARENT like the cards: a fixed-height filler would set the row's height (1 px) and squash them
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.leftMargin = px(gap) - 2 * in;
            row.addView(pad, lp);
            n++;
        }
        return out;
    }

    LinearLayout hrow() {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        return r;
    }

    LinearLayout vcol() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        return c;
    }

    static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    // ---- surfaces ------------------------------------------------------------------------------------------

    /** A card (.card2): CARD, radius 24. click != null: focusable, with the ring around it (add with ring = true). */
    LinearLayout card(float padV, float padH, Runnable click) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        if (click != null) {
            c.setBackground(Look.control(a, ui.round(Look.CARD, 24), 24));
            Look.noShadow(c);
            c.setPadding(px(padH) + in, px(padV) + in, px(padH) + in, px(padV) + in);
            ui.clickable(c, click);
            ui.lift(c);
        } else {
            c.setBackground(ui.round(Look.CARD, 24));
            c.setPadding(px(padH), px(padV), px(padH), px(padV));
        }
        return c;
    }

    /** A card with a coloured stripe down its left edge (update ready, "when you press Save"). */
    Drawable striped(int stripe, float stripeW, float radius) {
        GradientDrawable edge = ui.round(stripe, radius);
        GradientDrawable body = ui.round(Look.CARD, radius);
        LayerDrawable l = new LayerDrawable(new Drawable[]{edge, body});
        l.setLayerInset(1, px(stripeW), 0, 0, 0);
        return l;
    }

    /** The 96 px rounded tile with a big lavender icon (server, stream player, website cards). */
    View iconTile(Icons.Icon icon, float size, float iconSize) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(ui.round(Look.RAISED, 24));
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(Icons.draw(icon, Look.LAVENDER));
        f.addView(iv, new FrameLayout.LayoutParams(px(iconSize), px(iconSize), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        return f;
    }

    TextView title(String s, float size) {
        return ui.text(s, size, Look.TEXT, 700);
    }

    TextView sub(String s, float size) {
        TextView t = ui.text(s, size, Look.MUTED, 400);
        Look.lineHeight(t, 1.4f);
        return t;
    }

    /** Title + sub-line block (sub may be null). */
    LinearLayout titled(String t, float tSize, String s, float sSize, float subTop) {
        LinearLayout c = vcol();
        c.addView(title(t, tSize));
        if (s != null && !s.isEmpty()) {
            TextView st = sub(s, sSize);
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.topMargin = px(subTop);
            c.addView(st, l);
        }
        return c;
    }

    /**
     * A plain card: title and sub-line on the left, a control (seg, button) at the right. Upright on a phone there is
     * no room beside the text: the control goes under it (stackCard), and slides sideways when it is wider than the page.
     */
    LinearLayout sideCard(String t, String s, View control) {
        if (Look.narrow(a)) return stackCard(t, s, control, true);
        LinearLayout card = card(28, 30, null);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(titled(t, 24, s, 18, 4), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (control != null) {
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.leftMargin = px(24);
            card.addView(control, l);
        }
        return card;
    }

    /** A plain card: title and sub-line, the control under them (Home & library's cards). */
    LinearLayout stackCard(String t, String s, View control) { return stackCard(t, s, control, false); }

    private LinearLayout stackCard(String t, String s, View control, boolean slide) {
        LinearLayout card = card(22, 26, null);
        card.addView(titled(t, 22, s, 17, 4));
        if (control != null) {
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.topMargin = px(14) - in;
            l.leftMargin = -in;
            if (Look.narrow(a)) {
                // upright: a choice pill as wide as the card when its options fit (easy to hit), else it slides sideways
                if (ui.fill(control, px(Look.dw(a) - 2 * Look.edge(a) - 2 * 26) + 2 * in)) {
                    l.width = ViewGroup.LayoutParams.MATCH_PARENT;
                    l.rightMargin = -in;
                } else if (slide) control = sliding(control);
            }
            card.addView(control, l);
        }
        return card;
    }

    /** A control in a strip that slides sideways when it is wider than the card (a seg of long options, upright). */
    private View sliding(View control) {
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.setClipChildren(false);
        hs.addView(control, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hs;
    }

    // ---- rows ----------------------------------------------------------------------------------------------

    private LinearLayout rowBase(float h, float padL, float padR, float radius, int fill) {
        LinearLayout r = hrow();
        r.setBackground(Look.control(a, ui.round(fill, radius), radius));
        Look.noShadow(r);
        r.setPadding(px(padL) + in, 0, px(padR) + in, 0);
        r.setMinimumHeight(px(h) + 2 * in);
        return r;
    }

    private LinearLayout labels(String label, float size, int weight, String sub, float subSize) {
        LinearLayout c = vcol();
        TextView l = ui.text(label, size, Look.TEXT, weight);
        c.addView(l);
        if (sub != null && !sub.isEmpty()) {
            TextView s = ui.text(sub, subSize, Look.MUTED, 400);
            LinearLayout.LayoutParams sl = LibraryUi.wrap();
            sl.topMargin = px(3);
            c.addView(s, sl);
        }
        return c;
    }

    /** A toggle row (.tog): label (+ sub-line), the switch with On / Off at the right; OK flips it, then tells l. */
    LinearLayout tog(String label, String sub, boolean on, float h, final Ui.ToggleListener l) {
        LinearLayout r = rowBase(h, 20, 20, 16, Look.CARD);
        r.addView(labels(label, 21, 500, sub, 17), weight());
        final LibraryUi.OnOff sw = (LibraryUi.OnOff) ui.onOff("On", "Off", on);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(34));
        sl.leftMargin = px(16);
        r.addView(sw, sl);
        ui.clickable(r, () -> {
            boolean now = !sw.isOn();
            sw.show(now, true);
            if (l != null) l.onToggle(now);
        });
        ui.lift(r);
        return r;
    }

    /** A row that opens something: label (+ sub-line), a value and a chevron at the right. */
    LinearLayout link(String label, String sub, CharSequence value, float h, Runnable click) {
        LinearLayout r = rowBase(h, 20, 20, 16, Look.CARD);
        r.addView(labels(label, 21, 500, sub, 17), weight());
        if (value != null) {
            TextView v = ui.text("", 19, Look.MUTED, 700); // the board's value: 19 / 700
            v.setText(value);
            v.setSingleLine(true);
            LinearLayout.LayoutParams vl = LibraryUi.wrap();
            vl.leftMargin = px(16);
            r.addView(v, vl);
        }
        ImageView chev = ui.iconView(Icons.I.CHEV, Look.MUTED, 22);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(22), px(22));
        cl.leftMargin = px(10);
        r.addView(chev, cl);
        ui.clickable(r, click);
        ui.lift(r);
        return r;
    }

    /** An option row inside a card (.orow): darker, label 21/700 (+ sub 16), a control at the right. */
    LinearLayout orow(String label, String sub, View control) {
        LinearLayout r = hrow();
        r.setBackground(ui.round(Look.OROW, 18));
        r.setPadding(px(22), 0, px(12), 0);
        r.setMinimumHeight(px(76));
        r.addView(labels(label, 21, 700, sub, 16), weight());
        if (control != null) {
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.leftMargin = px(16);
            r.addView(control, l);
        }
        return r;
    }

    /** "label  value  meta" (the server card's details): key 14 caps lavender, value 19, meta 17 dim. */
    LinearLayout detail(String key, String value, String meta, int valueColor) {
        if (Look.narrow(a)) return detailStacked(key, value, meta, valueColor);
        LinearLayout r = hrow();
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView k = ui.text(key, 14, Look.LAVENDER, 700);
        Look.caps(k, .14f);
        r.addView(k, new LinearLayout.LayoutParams(px(96), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = ui.text(value, 19, valueColor, 400);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vl = LibraryUi.wrap();
        vl.leftMargin = px(16);
        r.addView(v, vl);
        if (meta != null && !meta.isEmpty()) {
            TextView m = ui.text(meta, 17, Look.DIM, 400);
            m.setSingleLine(true);
            m.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ml = LibraryUi.wrap();
            ml.leftMargin = px(16);
            r.addView(m, ml);
        }
        return r;
    }

    /** detail() upright on a phone: the label over the value, the meta under it in full (no room for one line). */
    private LinearLayout detailStacked(String key, String value, String meta, int valueColor) {
        LinearLayout r = vcol();
        TextView k = ui.text(key, 14, Look.LAVENDER, 700);
        Look.caps(k, .14f);
        r.addView(k);
        TextView v = ui.text(value, 19, valueColor, 400);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.MIDDLE); // an address: both its ends matter
        LinearLayout.LayoutParams vl = LibraryUi.wrap();
        vl.topMargin = px(2);
        r.addView(v, vl);
        if (meta != null && !meta.isEmpty()) {
            TextView m = ui.text(meta, 17, Look.DIM, 400);
            Look.lineHeight(m, 1.3f);
            r.addView(m, LibraryUi.wrap());
        }
        return r;
    }

    /** A small round dot. */
    View dot(int color, float size) {
        View d = new View(a);
        d.setBackground(Look.oval(color));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(size), px(size));
        l.gravity = Gravity.CENTER_VERTICAL;
        d.setLayoutParams(l);
        return d;
    }

    /** A bar (picture cache, battery): track + fill at `part` (0..1). */
    View bar(float w, float h, int track, int fill, float part) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(ui.round(track, h / 2));
        f.setClipToOutline(true);
        f.setOutlineProvider(ui.outline(h / 2));
        View b = new View(a);
        b.setBackground(ui.round(fill, 0));
        f.addView(b, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        f.setTag(b);
        f.setLayoutParams(new LinearLayout.LayoutParams(w <= 0 ? ViewGroup.LayoutParams.MATCH_PARENT : px(w), px(h)));
        setBar(f, part);
        return f;
    }

    static void setBar(final View bar, final float part) {
        if (!(bar.getTag() instanceof View)) return;
        final View b = (View) bar.getTag();
        bar.post(() -> {
            ViewGroup.LayoutParams p = b.getLayoutParams();
            p.width = Math.round(bar.getWidth() * Math.max(0, Math.min(1, part)));
            b.setLayoutParams(p);
        });
    }

    // ---- scrolling -----------------------------------------------------------------------------------------

    /**
     * A scroll view that doesn't jump to a newly focused view by itself: the screen animates it into the band the
     * boards keep focus in (Look.scrollIntoView), so the two never fight.
     */
    static final class Scroll extends ScrollView {
        Scroll(Context c) {
            super(c);
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setFadingEdgeLength(0);
            setClipToPadding(false);
            setClipChildren(false);
        }

        @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) { return 0; }
    }

    /** Keeps the focused view of `sv` in view, the boards' way. */
    static void follow(final Activity a, final View sv) {
        sv.getViewTreeObserver().addOnGlobalFocusChangeListener((old, now) -> {
            if (now == null) return;
            for (View p = now; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
                if (p == sv) { Look.scrollIntoView(sv, now); return; }
            }
        });
    }

    static boolean inside(View v, View parent) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) if (p == parent) return true;
        return false;
    }

    // ---- what the server card says -------------------------------------------------------------------------

    /** The last check of the active server: how quickly each address answers, who is signed in, what's there. */
    static final class ServerStatus {
        String serverId;
        long checkedAt;
        int homeMs = -1, awayMs = -1;   // -1: didn't answer (or not set)
        String version = "";
        String user, role;              // null: not signed in (or unknown)
        boolean meKnown;
        int consoles = -1, games = -1;
        boolean running;
    }

    private static volatile ServerStatus last;

    /** A server was edited or removed: the next look asks again. */
    static void forget() {
        last = null;
    }

    static ServerStatus status(Store.Server s) {
        ServerStatus st = last;
        return st != null && s != null && s.id.equals(st.serverId) ? st : null;
    }

    // who hears when a check ends: always the screen that asked last (a check started by a screen that has since
    // closed still reaches the one showing now)
    private static volatile java.lang.ref.WeakReference<Activity> doneAt;
    private static volatile Runnable doneRun;

    /** Checks the server again in the background (at most every 20 s); done runs on the main thread. */
    static void refresh(final Activity a, final Store.Server s, final Runnable done) {
        if (s == null) return;
        doneAt = new java.lang.ref.WeakReference<>(a);
        doneRun = done;
        ServerStatus had = status(s);
        if (had != null && (had.running || System.currentTimeMillis() - had.checkedAt < 20_000)) return;
        final ServerStatus st = new ServerStatus();
        st.serverId = s.id;
        st.running = true;
        if (had != null) { // keep showing the last numbers while asking again
            st.homeMs = had.homeMs; st.awayMs = had.awayMs; st.version = had.version; st.user = had.user; st.role = had.role;
            st.meKnown = had.meKnown; st.consoles = had.consoles; st.games = had.games; st.checkedAt = had.checkedAt;
        }
        last = st;
        BG.execute(() -> {
            try {
                String[] version = {""};
                int home = s.local == null ? -1 : timed(s.local, version);
                int away = s.remote == null ? -1 : timed(s.remote, version);
                st.homeMs = home;
                st.awayMs = away;
                if (!version[0].isEmpty()) st.version = version[0];
                String base = home >= 0 || away >= 0 ? Library.base(s) : null;
                if (base != null) {
                    RommApi.Reply me = RommApi.get(base + "/api/users/me");
                    st.meKnown = me.code > 0;
                    JSONObject o = me.code == 200 ? me.json() : null;
                    st.user = o == null ? null : o.optString("username", null);
                    st.role = o == null ? null : o.optString("role", null);
                    JSONObject stats = Library.json(base + "/api/stats");
                    if (stats != null) {
                        st.consoles = stats.optInt("PLATFORMS", -1);
                        st.games = stats.optInt("ROMS", -1);
                    }
                }
            } catch (Exception ignored) {
                // what was learned stays; the card shows the rest as unknown
            } finally {
                st.checkedAt = System.currentTimeMillis();
                st.running = false; // never stuck "running": the next look can ask again
            }
            java.lang.ref.WeakReference<Activity> ref = doneAt;
            final Activity to = ref == null ? null : ref.get();
            final Runnable run = doneRun;
            if (to != null && run != null) to.runOnUiThread(() -> { if (!to.isFinishing()) run.run(); });
        });
    }

    /**
     * The Settings screens' own background thread pool: their checks must not wait behind the library's slow RomM
     * queries on Library.WORK (those can take minutes).
     */
    static final java.util.concurrent.ExecutorService BG = java.util.concurrent.Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "arcade-settings");
        t.setDaemon(true);
        return t;
    });

    /** How long the address takes to answer RomM's heartbeat (after a first call that opens the connection), or -1. */
    static int timed(String base, String[] version) {
        Romm.Probe p = Romm.probe(base, 3000);
        if (!p.isRomm) return -1;
        if (version != null && version[0].isEmpty()) version[0] = p.version;
        long t = android.os.SystemClock.elapsedRealtime();
        Romm.Probe q = Romm.probe(base, 3000);
        int ms = (int) (android.os.SystemClock.elapsedRealtime() - t);
        return q.isRomm ? Math.max(1, ms) : -1;
    }

    static String time(Context c, long when) {
        return android.text.format.DateFormat.getTimeFormat(c).format(new java.util.Date(when));
    }

    static String count(int n) {
        return String.format(java.util.Locale.US, "%,d", n);
    }

    /** One word for this TV's network: wired, or the Wi-Fi signal. */
    @SuppressWarnings("deprecation")
    static String networkWord(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.Network n = cm == null ? null : cm.getActiveNetwork();
            android.net.NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            if (caps == null) return "offline";
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) return "wired";
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                android.net.wifi.WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
                if (wi == null) return "on";
                int rssi = wi.getRssi();
                return rssi >= -55 ? "excellent" : rssi >= -67 ? "good" : rssi >= -75 ? "fair" : "weak";
            }
            if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) return "mobile data"; // (ST-D8)
            return "on";
        } catch (Exception e) {
            return "?";
        }
    }

    /** On mobile data now (a phone or tablet): its streams use the mobile data picture size. */
    static boolean cellular(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.Network n = cm == null ? null : cm.getActiveNetwork();
            android.net.NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            return caps != null && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean wired(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.Network n = cm == null ? null : cm.getActiveNetwork();
            android.net.NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            return caps != null && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET);
        } catch (Exception e) {
            return false;
        }
    }
}
