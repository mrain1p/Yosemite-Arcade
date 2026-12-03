package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * Building blocks of the native library screens (design canvas row "Native client: home and consoles"):
 * cover cards, console and collection tiles, View all tiles, titled rows and the top bar with the
 * Home / Consoles / Collections tabs. Sizes are the boards' 1920x1080 design pixels scaled to the screen.
 */
final class LibraryUi {

    static final int BG = 0xFF0B0612, CARD = 0xFF160B26, CHIP = 0xFF24123D, KEY = 0xFF2A1846, TEXT = 0xFFF4EEFF,
            SOFT = 0xFFE9DFFF, MUTED = 0xFFB7A8D1, DIM = 0xFF8F7EAD, EYEBROW = 0xFFC08CFF, GREEN = 0xFF3DDC97,
            ACCENT = 0xFF9205F2, DARK_TEXT = 0xFF140A22;

    final Activity a;
    final float k;

    LibraryUi(Activity a) {
        this.a = a;
        k = a.getResources().getDisplayMetrics().widthPixels / 1920f;
    }

    int px(float v) { return Math.round(v * k); }

    TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    TextView line(String s, float size, int color, boolean bold) {
        TextView t = text(s, size, color, bold);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(radius));
        return g;
    }

    /** White ring outside the view when it has focus (drawn as its foreground). */
    Drawable ring(float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0);
        g.setCornerRadius(px(radius + 4));
        g.setStroke(px(4), 0xFFFFFFFF);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, g);
        s.addState(new int[]{}, new GradientDrawable());
        return s;
    }

    /** A pill: filled when selected, white ring on focus. */
    Drawable pill(int fill, int focusedFill, float radius) {
        int r = px(3), gap = px(3);
        GradientDrawable outer = new GradientDrawable();
        outer.setColor(0);
        outer.setCornerRadius(px(radius) + gap + r);
        outer.setStroke(r, 0xFFFFFFFF);
        LayerDrawable on = new LayerDrawable(new Drawable[]{outer, round(focusedFill, radius)});
        on.setLayerInset(1, gap + r, gap + r, gap + r, gap + r);
        LayerDrawable off = new LayerDrawable(new Drawable[]{round(fill, radius)});
        off.setLayerInset(0, gap + r, gap + r, gap + r, gap + r);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{}, off);
        return s;
    }

    /** Grows a little while focused (cards and tiles). */
    void lift(View v, float scale) {
        v.setOnFocusChangeListener((x, has) -> x.animate().scaleX(has ? scale : 1f).scaleY(has ? scale : 1f)
                .setDuration(120).start());
    }

    void clickable(View v, Runnable click) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnClickListener(x -> click.run());
    }

    static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    // ---- cover card: box art, name, a line under it ---------------------------------------------

    static final float COVER_W = 180, COVER_H = 252;

    /** Lists that mix consoles (search, collections, the home rows) show each game's console on its cover. */
    boolean showConsole = true;

    /**
     * RomM-style marks on a cover: how many versions the tile stands for (top left), its console (top right,
     * in mixed lists), and region flags / languages (bottom left). `over` sits on top of the cover and is
     * refilled when a grid reuses the cell.
     */
    void badges(FrameLayout over, Library.Game g) {
        over.removeAllViews();
        if (g == null) { over.setBackgroundColor(0); return; }
        if (g.versions > 1) over.addView(badge(g.versions + (g.disks ? " disks" : " versions")), badgeAt(Gravity.TOP | Gravity.START));
        if (!g.marks.isEmpty()) over.addView(badge(g.marks), badgeAt(Gravity.BOTTOM | Gravity.START));
        if (!Library.isStreamed(g.platform) && !Library.worksOnThisTv(g.platform) && Library.streamsKnown()) {
            // nothing here can run it (no stream, no in-browser emulator): still listed, but out of the way
            over.setBackgroundColor(0xB30B0612);
            FrameLayout.LayoutParams cl = badgeAt(Gravity.CENTER);
            over.addView(badge("Can't play here yet"), cl);
        } else {
            over.setBackgroundColor(0);
        }
        if (showConsole && !g.platform.isEmpty()) {
            ImageView icon = new ImageView(a);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setBackground(round(0xD9140A22, 10));
            icon.setPadding(px(5), px(5), px(5), px(5));
            Library.picture(a, icon, Library.consoleArt(g.platform), px(64), px(64));
            FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(px(44), px(44), Gravity.TOP | Gravity.END);
            il.setMargins(px(8), px(8), px(8), px(8));
            over.addView(icon, il);
        }
    }

    private TextView badge(String s) {
        TextView t = text(s, 15, TEXT, true);
        t.setSingleLine(true);
        t.setMaxWidth(px(COVER_W - 70)); // never across the console icon or off the cover
        t.setBackground(round(0xD9140A22, 8));
        t.setPadding(px(8), px(3), px(8), px(4));
        return t;
    }

    private FrameLayout.LayoutParams badgeAt(int gravity) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity);
        l.setMargins(px(8), px(8), px(8), px(8));
        return l;
    }

    View cover(Library.Game g, String sub, Runnable open, Runnable quickPlay) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout box = new FrameLayout(a);
        box.setBackground(round(CHIP, 14));
        box.setForeground(ring(14));
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(outline(14));
        box.addView(iv, new FrameLayout.LayoutParams(px(COVER_W), px(COVER_H)));
        if (g.cover.isEmpty()) {
            TextView t = text(g.name, 22, MUTED, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(14), 0, px(14), 0);
            box.addView(t, new FrameLayout.LayoutParams(px(COVER_W), px(COVER_H), Gravity.CENTER));
        } else {
            Library.picture(a, iv, g.cover, px(COVER_W), px(COVER_H));
        }
        FrameLayout marks = new FrameLayout(a);
        box.addView(marks, new FrameLayout.LayoutParams(px(COVER_W), px(COVER_H)));
        badges(marks, g);
        clickable(box, open);
        // hold OK (or X on a controller): the quick menu. Y still starts the game straight away.
        box.setOnLongClickListener(x -> { QuickActions.show(a, new Store(a), g, null); return true; });
        box.setTag(quickPlay); // Y on a controller: quick play (LibraryActivity reads it)
        lift(box, 1.06f);
        col.addView(box, new LinearLayout.LayoutParams(px(COVER_W), px(COVER_H)));
        TextView n = line(g.name, 17, TEXT, false);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(px(COVER_W), ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = px(12);
        col.addView(n, nl);
        if (sub != null && !sub.isEmpty()) {
            TextView s = line(sub, 14, DIM, false);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(px(COVER_W), ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = px(6);
            col.addView(s, sl);
        }
        return col;
    }

    android.view.ViewOutlineProvider outline(final float radius) {
        return new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(radius));
            }
        };
    }

    // ---- console tile: RomM's console art, name, games, streamed / on this TV ---------------------

    View console(String slug, String name, int count, boolean streamed, float w, Runnable open) {
        FrameLayout t = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF24123D, 0xFF140A22});
        bg.setCornerRadius(px(24));
        t.setBackground(bg);
        t.setForeground(ring(24));
        ImageView art = new ImageView(a);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        art.setElevation(px(6));
        Library.picture(a, art, Library.consoleArt(slug), px(172), px(150));
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(px(172), px(150), Gravity.CENTER_HORIZONTAL);
        al.topMargin = px(18);
        t.addView(art, al);
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView n = line(name, 20, TEXT, true);
        n.setGravity(Gravity.CENTER);
        lines.addView(n, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(games(count) + " · ");
        int st = sb.length();
        sb.append(streamed ? "Streamed" : "On this TV");
        sb.setSpan(new android.text.style.ForegroundColorSpan(streamed ? EYEBROW : GREEN), st, sb.length(), 0);
        TextView c = text("", 15, MUTED, false);
        c.setText(sb);
        LinearLayout.LayoutParams cl = wrap();
        cl.topMargin = px(6);
        lines.addView(c, cl);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        ll.leftMargin = px(16);
        ll.rightMargin = px(16);
        ll.bottomMargin = px(18);
        t.addView(lines, ll);
        clickable(t, open);
        lift(t, 1.04f);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(px(w), px(250)));
        return t;
    }

    /** Home's console row: short, wide shortcuts (picture left, name and count right), so the row reads apart from the game covers. */
    View consoleCompact(String slug, String name, int count, boolean streamed, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF24123D, 0xFF140A22});
        bg.setCornerRadius(px(20));
        t.setBackground(bg);
        t.setForeground(ring(20));
        t.setPadding(px(14), px(10), px(18), px(10));
        ImageView art = new ImageView(a);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Library.picture(a, art, Library.consoleArt(slug), px(84), px(72));
        t.addView(art, new LinearLayout.LayoutParams(px(84), px(72)));
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        TextView n = line(name, 18, TEXT, true);
        lines.addView(n, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(games(count) + " · ");
        int st = sb.length();
        sb.append(streamed ? "Streamed" : "On this TV");
        sb.setSpan(new android.text.style.ForegroundColorSpan(streamed ? EYEBROW : GREEN), st, sb.length(), 0);
        TextView c = text("", 14, MUTED, false);
        c.setText(sb);
        c.setSingleLine(true);
        LinearLayout.LayoutParams cl = wrap();
        cl.topMargin = px(4);
        lines.addView(c, cl);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ll.leftMargin = px(12);
        t.addView(lines, ll);
        clickable(t, open);
        lift(t, 1.04f);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(px(300), px(104)));
        return t;
    }

    static String games(int n) {
        return String.format(java.util.Locale.US, "%,d game%s", n, n == 1 ? "" : "s");
    }

    // ---- collection tile: a fan of three covers, name, games ------------------------------------

    View collection(String name, int count, java.util.List<String> covers, Runnable open) {
        FrameLayout t = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF24123D, 0xFF140A22});
        bg.setCornerRadius(px(24));
        t.setBackground(bg);
        t.setForeground(ring(24));
        t.setClipChildren(true);
        t.setClipToOutline(true);
        t.setOutlineProvider(outline(24));
        int n = Math.min(3, covers.size());
        float[][] pos = n == 3 ? new float[][]{{-58, -8}, {58, 8}, {0, 0}} : n == 2 ? new float[][]{{-36, -6}, {36, 6}} : new float[][]{{0, 0}};
        int[] order = n == 3 ? new int[]{0, 1, 2} : n == 2 ? new int[]{0, 1} : new int[]{0};
        for (int i = 0; i < n; i++) {
            int j = order[i];
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(outline(10));
            iv.setElevation(px(i == n - 1 ? 8 : 4));
            Library.picture(a, iv, covers.get(j), px(116), px(160));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(116), px(160), Gravity.CENTER_HORIZONTAL);
            lp.topMargin = px(16);
            t.addView(iv, lp);
            iv.setTranslationX(px(pos[i][0]));
            iv.setRotation(pos[i][1]);
        }
        View shade = new View(a);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x000B0612, 0xF20B0612}));
        shade.setElevation(px(9));
        t.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(110), Gravity.BOTTOM));
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setElevation(px(10));
        lines.addView(line(name, 21, TEXT, true));
        TextView c = text(games(count), 15, MUTED, false);
        LinearLayout.LayoutParams cl = wrap();
        cl.topMargin = px(6);
        lines.addView(c, cl);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        ll.leftMargin = px(22);
        ll.rightMargin = px(18);
        ll.bottomMargin = px(18);
        t.addView(lines, ll);
        clickable(t, open);
        lift(t, 1.04f);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(px(300), px(250)));
        return t;
    }

    // ---- View all tile ---------------------------------------------------------------------------

    View viewAll(String label, String sub, float w, float h, float radius, Runnable open) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = round(0xFF120920, radius);
        bg.setStroke(px(2), KEY);
        t.setBackground(bg);
        t.setForeground(ring(radius));
        ImageView arrow = new ImageView(a);
        arrow.setImageDrawable(Icons.line("M5 12h14M13 6l6 6-6 6", TEXT, 2.4f));
        arrow.setBackground(round(KEY, 28));
        arrow.setPadding(px(15), px(15), px(15), px(15));
        t.addView(arrow, new LinearLayout.LayoutParams(px(56), px(56)));
        TextView l = text(label, 19, SOFT, true);
        l.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = wrap();
        ll.topMargin = px(12);
        t.addView(l, ll);
        if (sub != null) {
            TextView s = text(sub, 15, DIM, false);
            s.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sl = wrap();
            sl.topMargin = px(6);
            t.addView(s, sl);
        }
        clickable(t, open);
        lift(t, 1.04f);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(px(w), px(h)));
        return t;
    }

    // ---- a titled row that scrolls sideways -----------------------------------------------------

    static final class Row {
        LinearLayout section, items;
        TextView title, hint;
    }

    Row row(String title, String hint, float gap) {
        Row r = new Row();
        r.section = new LinearLayout(a);
        r.section.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.BOTTOM);
        r.title = text(title, 26, TEXT, true);
        head.addView(r.title);
        r.hint = text(hint == null ? "" : hint, 18, DIM, false);
        LinearLayout.LayoutParams hl = wrap();
        hl.leftMargin = px(14);
        head.addView(r.hint, hl);
        r.section.addView(head);
        HorizontalScrollView sc = new HorizontalScrollView(a);
        sc.setHorizontalScrollBarEnabled(false);
        sc.setClipChildren(false);
        sc.setClipToPadding(false);
        sc.setFadingEdgeLength(0);
        sc.setPadding(px(12), px(16), px(12), px(16)); // room for the focus ring and the lift
        r.items = new LinearLayout(a);
        r.items.setClipChildren(false);
        r.items.setTag(gap);
        sc.addView(r.items);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = px(4);
        sl.leftMargin = -px(12);
        sl.rightMargin = -px(12);
        r.section.addView(sc, sl);
        return r;
    }

    void add(Row r, View v) {
        float gap = (Float) r.items.getTag();
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams lp = p != null ? new LinearLayout.LayoutParams(p.width, p.height) : wrap();
        if (r.items.getChildCount() > 0) lp.leftMargin = px(gap);
        r.items.addView(v, lp);
    }

    // ---- top bar ---------------------------------------------------------------------------------

    interface TabPick { void pick(int i); }

    /** Set before topBar(): "Update 0.16.0" shows a chip that opens Settings > Updates (null: none). */
    String updateLabel;
    Runnable updateClick;
    /** Set before topBar(): how many other people are playing on the server right now (shown on the chip). */
    int togetherCount;
    TextView togetherChip;

    /** Logo, server, the tabs (LB / RB), Search, clock. Returns the bar; tabs land in into[]. */
    View topBar(String server, boolean connected, String[] names, TextView[] into, TabPick pick, Runnable search, Runnable settings) {
        FrameLayout bar = new FrameLayout(a);
        LinearLayout left = new LinearLayout(a);
        left.setGravity(Gravity.CENTER_VERTICAL);
        TextView logo = new TextView(a);
        logo.setBackground(round(ACCENT, 14));
        Drawable pad = Icons.line(Icons.GAMEPAD, 0xFFFFFFFF, 2f);
        pad.setBounds(0, 0, px(28), px(28));
        logo.setCompoundDrawables(pad, null, null, null);
        logo.setPadding(px(10), 0, 0, 0);
        logo.setGravity(Gravity.CENTER);
        left.addView(logo, new LinearLayout.LayoutParams(px(48), px(48)));
        TextView brand = text("Arcade TV", 30, TEXT, true);
        LinearLayout.LayoutParams bl = wrap();
        bl.leftMargin = px(16);
        left.addView(brand, bl);
        TextView srv = text(server, 17, SOFT, false);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(connected ? GREEN : 0xFF6E5C8C);
        dot.setSize(px(12), px(12));
        srv.setCompoundDrawablesWithIntrinsicBounds(dot, null, null, null);
        srv.setCompoundDrawablePadding(px(10));
        srv.setGravity(Gravity.CENTER_VERTICAL);
        srv.setPadding(px(16), 0, px(16), 0);
        srv.setBackground(round(CARD, 20));
        srv.setTag("server");
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(40));
        sl.leftMargin = px(16);
        left.addView(srv, sl);
        bar.addView(left, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(64), Gravity.START | Gravity.CENTER_VERTICAL));

        LinearLayout tabs = new LinearLayout(a);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setPadding(px(6), px(6), px(6), px(6));
        tabs.setBackground(round(CARD, 34));
        tabs.addView(bumper("LB"));
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = text(names[i], 22, MUTED, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(28), 0, px(28), 0);
            clickable(t, () -> pick.pick(idx));
            // A tab opens with OK or Down (and LB / RB), not by passing over it on the way to Search or Settings.
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52));
            tl.leftMargin = px(6);
            tabs.addView(t, tl);
            into[i] = t;
        }
        if (search != null) {
            // Search sits with the tabs: Right from the last tab (or RB past it) reaches it
            TextView s = text("Search", 22, MUTED, true);
            Drawable glass = Icons.line(Icons.SEARCH, 0xFFB7A8D1, 2f);
            glass.setBounds(0, 0, px(22), px(22));
            s.setCompoundDrawables(glass, null, null, null);
            s.setCompoundDrawablePadding(px(10));
            s.setGravity(Gravity.CENTER);
            s.setPadding(px(24), 0, px(28), 0);
            s.setBackground(pill(0x00000000, KEY, 26));
            s.setTag("search");
            clickable(s, search);
            LinearLayout.LayoutParams sl2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52));
            sl2.leftMargin = px(6);
            tabs.addView(s, sl2);
        }
        TextView rb = bumper("RB");
        LinearLayout.LayoutParams rl = wrap();
        rl.leftMargin = px(10);
        tabs.addView(rb, rl);
        bar.addView(tabs, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        LinearLayout right = new LinearLayout(a);
        right.setGravity(Gravity.CENTER_VERTICAL);
        if (updateLabel != null) {
            TextView up = chip(Icons.UPDATE, updateLabel, updateClick);
            up.setTextColor(GREEN);
            LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52));
            ul.rightMargin = px(10);
            right.addView(up, ul);
        }
        // everything about playing with other people: who's playing now, joining, what others see of yours
        // (in a party: the chip says so and takes you back to it)
        togetherChip = chip(Icons.GAMEPAD, togetherLabel(togetherCount),
                () -> a.startActivity(Party.in() ? Party.screen(a) : new android.content.Intent(a, TogetherActivity.class)));
        if (togetherCount > 0 || Party.in()) togetherChip.setTextColor(GREEN);
        LinearLayout.LayoutParams tgl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52));
        tgl.rightMargin = px(10);
        right.addView(togetherChip, tgl);
        TextView gear = chip(Icons.SETTINGS, "Settings", settings);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52));
        right.addView(gear, gl);
        TextClock clock = new TextClock(a);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextColor(TEXT);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(30));
        clock.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams cl = wrap();
        cl.leftMargin = px(24);
        right.addView(clock, cl);
        bar.addView(right, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(64), Gravity.END | Gravity.CENTER_VERTICAL));
        return bar;
    }

    static String togetherLabel(int playing) {
        if (Party.in()) {
            int n = Party.members.size();
            return (Party.hosting ? "Your party" : "Party") + "  \u00b7  " + (Party.game != null ? "playing" : n == 1 ? "just you" : n + " in it");
        }
        return "Play together" + (playing > 0 ? "  \u00b7  " + playing + " playing" : "");
    }

    /** The count on the top bar's Play together chip, when the list changed while the bar is up. */
    void setTogether(int playing) {
        togetherCount = playing;
        if (togetherChip == null) return;
        togetherChip.setText(togetherLabel(playing));
        togetherChip.setTextColor(playing > 0 || Party.in() ? GREEN : SOFT);
    }

    void styleTab(TextView t, boolean on) {
        t.setBackground(pill(on ? TEXT : 0x00000000, on ? TEXT : KEY, 26));
        t.setTextColor(on ? DARK_TEXT : MUTED);
    }

    private TextView bumper(String k) {
        TextView t = text(k, 16, SOFT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(12), px(8), px(12), px(8));
        t.setBackground(round(KEY, 10));
        return t;
    }

    TextView chip(String icon, String label, Runnable click) {
        TextView t = text(label, 18, SOFT, false);
        t.setSingleLine(true); // a chip is one line: a long label is cut with an ellipsis, never wrapped out of its pill
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (icon != null) {
            Drawable d = Icons.line(icon, 0xFFE2CCFF, 2f);
            d.setBounds(0, 0, px(22), px(22));
            t.setCompoundDrawables(d, null, null, null);
            t.setCompoundDrawablePadding(px(10));
        }
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(px(20), 0, px(20), 0);
        t.setBackground(pill(CARD, KEY, 24));
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(52)));
        clickable(t, click);
        return t;
    }

    /** Sort / filter chip: white when chosen. */
    TextView option(String label, boolean on, Runnable click) {
        TextView t = text(label, 18, on ? DARK_TEXT : MUTED, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(20), 0, px(20), 0);
        t.setBackground(pill(on ? TEXT : CHIP, on ? TEXT : KEY, 22));
        clickable(t, click);
        return t;
    }
}
