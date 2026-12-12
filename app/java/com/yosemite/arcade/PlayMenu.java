package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The game menu over a running game (boards GameMenu, GameMenuGuest, TvGameMenu): a 640 px sidebar on the left
 * with the game's header (cover, whose game, title, two lines, who is here), rows in sections, and Save and quit
 * / Quit without saving at the bottom. Second-level panels (boards MenuSound, MenuPlayers, MenuLinks,
 * MenuPhones) open beside it, 620 px wide, with a "‹ Game menu" crumb; the sidebar dims behind them and Back
 * returns. The game keeps showing on the right. Used by the stream player and by games on this TV.
 * A phone held upright gets the same menu as a sheet across the bottom, in the controller's place ({@link #sheet}).
 */
final class PlayMenu extends FrameLayout {

    /** Row looks besides LibraryUi's ROW_PLAIN / ROW_ON / ROW_DANGER / ROW_DIM: green = joining people. */
    static final int ROW_GREEN = 4;
    private static final Object HEAD = new Object(), ROW = new Object(), PERSON = new Object(); // tags, for spacing
    // the sidebar's colour (rgba(11,6,18,.96)) and the panel's (rgba(20,10,34,.97)); rings use them as their gap
    static final int SIDE_GAP = 0xFF0B0612, PANEL_BG = 0xF7140A22, PANEL_GAP = 0xFF140A22, LINK_CARD = 0xFF160B26,
            SUB = 0xFFB7A8D1; // a panel's line under its title

    private final Activity a;
    final LibraryUi ui;
    private final LinearLayout side, list, bottom, faces, tabBar, peopleRow;
    private TextView[] tabViews = {};
    private String[] tabNames = {};
    private int tabOn;
    private final TextView bottomNote;
    private View safe; // the bottom's white button (Save and quit): where Down from the last row goes
    private final ImageView cover;
    private final TextView eyebrow, title, line1, line2, who;
    private final FrameLayout hintsHolder;
    /** The sidebar's width and the hints bar's height, px: 640 and 100; on a TV wider by what its rows move in (Look.SAFE_X), the bar Look.HINTS_H. */
    private final int sideW, foot;
    private final View shade;
    private int sheetH; // upright on a phone or tablet: the menu is a sheet this tall at the bottom (0: the sidebar)
    private String[] menuHints = {};
    private final List<Panel> stack = new ArrayList<>();
    private View firstRow;
    private boolean closed;
    Runnable onClose;
    /**
     * The sidebar is in front again (Back closed the last panel). What it shows may have changed under the panel (who
     * is here: a change is drawn only while no panel covers it), so its owner looks again. The focus is in place.
     */
    Runnable onSide;
    /** The sidebar's name, as a panel's crumb and its Back hint say it ("‹ Game menu"). */
    String home = "Game menu";

    PlayMenu(Activity a) {
        super(a);
        this.a = a;
        ui = new LibraryUi(a);
        setClickable(true); // nothing behind it gets touched
        // never the focus itself (clickable makes it focusable on Android 8+): a menu opened in touch mode, its row
        // not focused, would take the first arrow press, and arrows from it lead nowhere
        setFocusable(false);
        int h = Device.height(a);
        // a TV: the rows' faces start on its safe line (overscan), their focus rings (Look.inset) may lie over it, as on
        // every other TV page; the sidebar grows by what its rows move in
        int left = Device.tv(a) ? px(Look.SAFE_X) - Look.inset(a) : px(17);
        sideW = px(640 - 17) + left;
        foot = px(Device.tv(a) ? Look.HINTS_H : 100);

        shade = new View(a);
        shade.setBackground(new Shade(sideW));
        addView(shade, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h - foot, Gravity.TOP));

        side = new LinearLayout(a);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(left, px(Look.safeY(a, 40)), px(17), px(21));
        side.setClipToPadding(false);
        side.setClipChildren(false);
        addView(side, new LayoutParams(sideW, h - foot, Gravity.TOP | Gravity.START));

        // Game | Party (stream games): the top bar's look, one pill cut in two across the sidebar, LB / RB outside it.
        tabBar = new LinearLayout(a);
        tabBar.setGravity(Gravity.CENTER_VERTICAL);
        tabBar.setClipChildren(false);
        tabBar.setClipToPadding(false);
        tabBar.setPadding(px(25), 0, px(18), px(22) - Look.inset(a));
        tabBar.setVisibility(GONE);
        side.addView(tabBar);

        LinearLayout head = new LinearLayout(a);
        head.setPadding(px(25), 0, px(18), 0);
        cover = new ImageView(a);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(ui.round(Look.RAISED, 12));
        cover.setOutlineProvider(ui.outline(12));
        cover.setClipToOutline(true);
        head.addView(cover, new LinearLayout.LayoutParams(px(96), px(134)));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(18), px(14), 0, 0);
        eyebrow = ui.text("", 15, Look.LAVENDER, 700);
        Look.caps(eyebrow, .14f);
        words.addView(eyebrow);
        title = ui.text("", 30, Look.TEXT, 700);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, px(8), 0, 0);
        words.addView(title);
        line1 = ui.text("", 17, Look.MUTED, 400);
        line1.setSingleLine(false); // a long console name wraps once ("Nintendo Entertainment System · in Sam's game")
        line1.setMaxLines(2);
        line1.setEllipsize(TextUtils.TruncateAt.END);
        line1.setPadding(0, px(10), 0, 0);
        words.addView(line1);
        line2 = ui.text("", 17, Look.MUTED, 400);
        line2.setSingleLine(true);
        line2.setEllipsize(TextUtils.TruncateAt.END);
        line2.setPadding(0, px(6), 0, 0);
        words.addView(line2);
        head.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        side.addView(head);

        LinearLayout people = new LinearLayout(a);
        people.setGravity(Gravity.CENTER_VERTICAL);
        people.setPadding(px(25), 0, px(18), 0);
        faces = new LinearLayout(a);
        faces.setClipChildren(false);
        people.addView(faces);
        who = ui.text("", 18, Look.MUTED, 400);
        who.setSingleLine(true);
        who.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = px(16);
        people.addView(who, wl);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(48));
        pl.topMargin = px(10);
        side.addView(people, pl);
        peopleRow = people;

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        // clip to the list's own box: the sidebar doesn't clip its children (rings), so a scrolled list drew its
        // rows over the faces and the bottom buttons
        sv.setClipToPadding(true);
        sv.setFillViewport(true);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        sv.addView(list);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        sl.topMargin = px(6);
        side.addView(sv, sl);

        bottomNote = ui.text("", 17, Look.MUTED, 400);
        bottomNote.setPadding(px(25), px(8), px(25), 2 * Look.inset(a) + px(4));
        bottomNote.setVisibility(GONE);
        side.addView(bottomNote);
        bottom = new LinearLayout(a);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(px(18), 0, px(18), 0);
        bottom.setClipChildren(false);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // the list's last ring room and the buttons' own may overlap (both transparent unless focused): seven rows
        // and Resume fit without scrolling, as drawn
        bl.topMargin = -2 * Look.inset(a);
        side.addView(bottom, bl);
        // more rows than fit (a party's People rows): the list scrolls, so its edge is a real cut. Then the buttons
        // don't overlap it (a cut row showed through behind Quit without saving) and the cut fades out.
        sv.setFadingEdgeLength(px(48));
        // clipToPadding alone doesn't clip a view without padding, and the sidebar doesn't clip its children: rows past
        // the list's top or bottom were drawn over the faces and the buttons. Clip above and below; the sides keep
        // room for the lifted rows' rings.
        sv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRect(-px(40), 0, v.getWidth() + px(40), v.getHeight());
            }
        });
        sv.setClipToOutline(true);
        list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            boolean scrolls = list.getHeight() > sv.getHeight();
            int want = scrolls ? 0 : -2 * Look.inset(a);
            sv.setVerticalFadingEdgeEnabled(scrolls);
            if (bl.topMargin != want) {
                bl.topMargin = want;
                bottom.post(() -> bottom.setLayoutParams(bl));
            }
        });

        hintsHolder = new FrameLayout(a);
        hintsHolder.setFocusable(false);
        addView(hintsHolder, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, foot, Gravity.BOTTOM));
    }

    int px(float v) { return ui.px(v); } // the size the menu was built at, also if the window changes while it is open

    // ---- the sidebar's header ---------------------------------------------------------------------------

    /** eyebrow: YOUR GAME / SAM'S GAME / GAME ON THIS TV; line1: console · emulator · where; line2: time. */
    PlayMenu header(String eyebrowText, String titleText, String l1, String l2) {
        eyebrow.setText(eyebrowText);
        title.setText(titleText);
        line1.setText(l1 == null ? "" : l1);
        line1.setVisibility(l1 == null || l1.isEmpty() ? GONE : VISIBLE);
        line2.setText(l2 == null ? "" : l2);
        line2.setVisibility(l2 == null || l2.isEmpty() ? GONE : VISIBLE);
        return this;
    }

    // ---- tabs ----------------------------------------------------------------------------------------------

    /**
     * The sidebar's tabs. OK on one, or LB / RB (the caller's keys), opens it: the caller then empties the sidebar
     * with clear(), fills it again and calls ready() or focusTab(). dot: something new waits on the last tab.
     */
    void tabs(String[] names, int on, boolean dot, final Ui.ChoiceListener l) {
        tabBar.removeAllViews();
        tabBar.setVisibility(VISIBLE);
        tabNames = names;
        tabOn = on;
        int in = Look.inset(a);
        LinearLayout track = new LinearLayout(a);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setClipChildren(false);
        track.setClipToPadding(false);
        track.setBackground(ui.sectionTrack(Look.CARD, true));
        TextView lb = ui.key("LB", 36, 17);
        ui.quietKey(lb);
        if (Device.touch(a)) lb.setVisibility(View.GONE); // a finger taps the tabs: no shoulder buttons to tell
        tabBar.addView(lb);
        tabViews = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = ui.text(names[i], 20, Look.MUTED, 400);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            Look.noShadow(t);
            ui.clickable(t, () -> { if (idx != tabOn && l != null) l.onChoice(idx); });
            Look.lift(t, 1f);
            t.setContentDescription(names[i] + " tab");
            t.setLayoutParams(new LinearLayout.LayoutParams(0, px(52) + 2 * in));
            ui.sectionLook(t, i == 0, i == names.length - 1, i == on, Look.MUTED, 400, Look.PANEL_SOLID);
            tabViews[i] = t;
        }
        ui.sections(track, tabViews, true);
        // Left on the first tab and Right on the last stay on the row (Android's nearest view there was a QR card below)
        if (tabViews.length > 0) {
            TextView first = tabViews[0], last = tabViews[tabViews.length - 1];
            if (first.getId() == View.NO_ID) first.setId(View.generateViewId());
            if (last.getId() == View.NO_ID) last.setId(View.generateViewId());
            first.setNextFocusLeftId(first.getId());
            last.setNextFocusRightId(last.getId());
        }
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = tl.rightMargin = px(10) - in;
        tabBar.addView(track, tl);
        TextView rb = ui.key("RB", 36, 17);
        ui.quietKey(rb);
        if (Device.touch(a)) rb.setVisibility(View.GONE);
        tabBar.addView(rb);
        dot(dot);
    }

    /** A blue dot on the last tab: something came in there (a message) while another tab is open. */
    void dot(boolean on) {
        if (tabViews.length == 0) return;
        int last = tabViews.length - 1;
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(tabNames[last]);
        if (on && tabOn != last) {
            sb.append("  \u25CF");
            sb.setSpan(new android.text.style.ForegroundColorSpan(Look.BLUE), sb.length() - 1, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new android.text.style.RelativeSizeSpan(.6f), sb.length() - 1, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        tabViews[last].setText(sb);
    }

    private boolean compact;

    /** A short header: the title and its lines. No cover, no eyebrow, no row of faces (the stream game's menu). */
    void compact() {
        compact = true;
        cover.setVisibility(GONE);
        eyebrow.setVisibility(GONE);
        ((View) title.getParent()).setPadding(0, 0, 0, 0);
        title.setPadding(0, 0, 0, 0);
        ((View) title.getParent().getParent()).setPadding(px(25), 0, px(18), px(16));
        peopleRow.setVisibility(GONE);
    }

    /** A line over the bottom buttons that says what the first one does ("Back to the party: saves, and everyone comes with you"). */
    void bottomNote(String s) {
        bottomNote.setText(s == null ? "" : s);
        bottomNote.setVisibility(s == null ? GONE : VISIBLE);
    }

    /** Anything else in the sidebar's list (the phone code). */
    void add(View v) { list.addView(v); }

    /**
     * One of the four seats, seat first: "P2  Sam  on their TV". name null: a free seat (dashed circle with its number).
     * click null: just shown, not a stop for the focus.
     */
    Row seat(int number, int color, String name, String value, boolean chev, Runnable click) {
        Row r = row(list, SIDE_GAP, null, name == null ? "Free seat" : name, value, chev && click != null, LibraryUi.ROW_PLAIN, click);
        TextView chip = ui.text(name == null ? String.valueOf(number) : "P" + number, 17, name == null ? Look.MUTED : Look.WHITE, 700);
        chip.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        if (name == null) { g.setColor(0); g.setStroke(Math.max(1, px(2)), Look.FAINT, px(5), px(4)); } else g.setColor(color);
        chip.setBackground(g);
        r.view.addView(chip, 0, new LinearLayout.LayoutParams(px(40), px(40)));
        ((LinearLayout.LayoutParams) r.label.getLayoutParams()).leftMargin = px(14);
        if (name == null) r.label.setTextColor(Look.MUTED);
        if (click == null) { r.view.setFocusable(false); r.view.setClickable(false); }
        else if (firstRow == null) firstRow = r.view;
        return r;
    }

    /** A line of the chat: theirs at the left with the name over it, yours at the right. */
    void bubble(String who, String text, boolean mine) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(mine ? Gravity.END : Gravity.START);
        col.setPadding(px(25), px(2), px(25), px(6));
        if (!mine && who != null && !who.isEmpty()) {
            TextView n = ui.text(who, 17, Look.MUTED, 400);
            n.setPadding(px(4), 0, 0, px(2));
            col.addView(n);
        }
        TextView t = ui.text(text, 19, Look.TEXT, 400);
        t.setMaxLines(3);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(px(440));
        Look.lineHeight(t, 1.3f);
        t.setPadding(px(16), px(8), px(16), px(8));
        t.setBackground(ui.round(mine ? LibraryUi.onFill() : Look.RAISED, 18));
        col.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        list.addView(col);
    }

    /** Empties the sidebar under the tabs (rows, bottom buttons, faces) to fill it for another tab. */
    void clear() {
        list.removeAllViews();
        rowKeys.clear();
        bottom.removeAllViews();
        faces.removeAllViews();
        who.setText("");
        bottomNote(null);
        peopleRow.setVisibility(compact ? GONE : VISIBLE);
        firstRow = null;
        safe = null;
    }

    /** The Party tab lists everyone in its rows: no row of faces under the header. */
    void noFaces() { peopleRow.setVisibility(GONE); }

    /** The row to focus when the sidebar is shown, instead of its first one (Reply, after a message). */
    void startOn(Row r) { if (r != null) firstRow = r.view; }

    /** After filling: where Down from the last row goes, and the first row gets the focus. */
    void ready() {
        // Down from the last row goes to the safe button (Save and quit), never to the red Quit without saving
        // that Android's own search picked when it sat closer below
        View last = null;
        for (int i = list.getChildCount() - 1; i >= 0 && last == null; i--) {
            View v = list.getChildAt(i);
            if (v.isFocusable() && v.getVisibility() == VISIBLE) last = v;
        }
        if (safe != null && last != null && safe.isFocusable()) {
            if (safe.getId() == NO_ID) safe.setId(generateViewId());
            last.setNextFocusDownId(safe.getId());
        }
        if (firstRow != null) firstRow.requestFocus();
        else if (tabViews.length > 0) tabViews[tabOn].requestFocus();
    }

    /**
     * Where the focus is in the sidebar, to put it back after the same tab is filled again (a chat line came in,
     * someone joined): a list row by what it is (its label, and which of the rows with that label: "Free seat"), with
     * its place among the focus stops for one that is gone; a bottom button (1000 + n), a tab (2000 + n); -1 nowhere.
     * Rows come and go above it (a watcher's line at the top of Seats), so a place alone would put the focus, and the
     * next OK, on a neighbour (the mic instead of the camera).
     */
    static final class Spot {
        final int at;          // as described above
        final String key;      // the row's label, or null
        final int nth;         // which of the stops with that label (0: the first)
        Spot(int at, String key, int nth) { this.at = at; this.key = key; this.nth = nth; }
    }

    Spot focusSpot() {
        View f = findFocus();
        if (f == null) return new Spot(-1, null, 0);
        for (int i = 0; i < tabViews.length; i++) if (tabViews[i] == f) return new Spot(2000 + i, null, 0);
        List<View> stops = new ArrayList<>();
        stops(list, stops);
        int i = stops.indexOf(f);
        if (i >= 0) {
            List<String> keys = keysOf(stops);
            String k = keys.get(i);
            int nth = 0;
            for (int j = 0; j < i; j++) if (k != null && k.equals(keys.get(j))) nth++;
            return new Spot(i, k, nth);
        }
        for (int b = 0; b < bottom.getChildCount(); b++) if (bottom.getChildAt(b) == f) return new Spot(1000 + b, null, 0);
        return new Spot(-1, null, 0);
    }

    /** The list's focus stops in order, also those inside a plain line of the list (the reaction buttons, the phone code). */
    private static void stops(ViewGroup g, List<View> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != VISIBLE) continue;
            if (v.isFocusable()) out.add(v);
            else if (v instanceof ViewGroup) stops((ViewGroup) v, out);
        }
    }

    /** What each stop is: a row's label (row()), a button's own words, or null (a code, a picture). */
    private List<String> keysOf(List<View> stops) {
        List<String> keys = new ArrayList<>();
        for (View v : stops) {
            String k = rowKeys.get(v);
            if (k == null && v instanceof TextView) k = String.valueOf(((TextView) v).getText());
            keys.add(k);
        }
        return keys;
    }

    /** Each row's label, by its view (row()); emptied with the list (clear()). */
    private final Map<View, String> rowKeys = new WeakHashMap<>();

    /**
     * Which stop of the list filled again gets the focus back (plain logic): the nth one with that key, else the last
     * one with it (one of several "Free seat" rows was taken), else the same place, kept inside the list; -1: none.
     */
    static int placeAgain(List<String> keys, String key, int nth, int at) {
        if (keys.isEmpty() || at < 0) return -1;
        if (key != null) {
            int seen = 0, last = -1;
            for (int i = 0; i < keys.size(); i++) {
                if (!key.equals(keys.get(i))) continue;
                if (seen++ == nth) return i;
                last = i;
            }
            if (last >= 0) return last;
        }
        return Math.min(at, keys.size() - 1);
    }

    /** ready(), with the focus put back on a focusSpot() (the first row when that spot is gone). */
    void ready(Spot spot) {
        ready();
        int at = spot == null ? -1 : spot.at;
        View to = null;
        if (at >= 2000 && at - 2000 < tabViews.length) to = tabViews[at - 2000];
        else if (at >= 1000 && at - 1000 < bottom.getChildCount()) to = bottom.getChildAt(at - 1000);
        else if (at >= 0 && at < 1000) {
            List<View> stops = new ArrayList<>();
            stops(list, stops);
            int i = placeAgain(keysOf(stops), spot.key, spot.nth, at);
            if (i >= 0) to = stops.get(i);
        }
        if (to != null) to.requestFocus();
    }

    /** After a tab was opened with OK on it: the focus stays on that tab. */
    void focusTab() {
        ready();
        if (tabViews.length > 0) tabViews[tabOn].requestFocus();
    }

    void setCover(Bitmap b) { if (b != null) cover.setImageBitmap(Library.whole(b, px(96), px(134))); }

    /** The game's box art once it was asked for: null when it has none or couldn't be loaded (its stand-in). */
    void setCover(Bitmap b, String name, String slug, String platformName) {
        if (b != null) setCover(b);
        else cover.setImageDrawable(CoverStandIn.of(getContext(), name, slug, platformName));
    }

    /** Up to four overlapping faces (44 px, 3 px dark ring) and "You · Sam · Alex". */
    PlayMenu people(List<String> names, List<Integer> colors, String line) {
        faces.removeAllViews();
        for (int i = 0; i < names.size() && i < 4; i++) {
            TextView f = ui.avatar(names.get(i), colors.get(i), 44, 18, 3, SIDE_GAP);
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(px(44), px(44));
            if (i > 0) fl.leftMargin = -px(10);
            faces.addView(f, fl);
        }
        who.setText(line);
        return this;
    }

    // ---- rows -----------------------------------------------------------------------------------------------

    /** A row: its label and value can change in place (Volume 75%, Others can join: Open). */
    static final class Row {
        LinearLayout view;
        TextView label, value;
        LibraryUi.OnOff sw;
        Drawable slider;
    }

    /** The sidebar's first row: Resume, purple, focused when the menu opens. */
    Row resume(Runnable click) {
        Row r = row(list, SIDE_GAP, Icons.I.PLAY, "Resume", null, false, LibraryUi.ROW_ON, click);
        if (firstRow == null) firstRow = r.view;
        return r;
    }

    void head(String s) { list.addView(head(s, 18)); }

    Row row(Icons.Icon icon, String label, String value, boolean chev, int state, Runnable click) {
        Row r = row(list, SIDE_GAP, icon, label, value, chev, state, click);
        if (firstRow == null && r.view.isFocusable()) firstRow = r.view;
        return r;
    }

    Row switchRow(Icons.Icon icon, String label, String onLabel, String offLabel, boolean on, Runnable click) {
        Row r = switchRow(list, SIDE_GAP, icon, label, onLabel, offLabel, on, click);
        if (firstRow == null) firstRow = r.view;
        return r;
    }

    /** Someone in a seat: face in the seat's colour, name, "player 2 · phone" at the right (not focusable). */
    void person(String name, int color, String value) {
        LinearLayout r = personRow(name, value);
        String me = Hangout.me();
        String face = "You".equals(name) && me != null && !me.isEmpty() ? me : name;
        r.addView(ui.avatar(face, color, 40, 17, 0), 0, new LinearLayout.LayoutParams(px(40), px(40)));
        list.addView(r);
    }

    /** What someone said: up to two lines, the name in lavender. */
    void said(String name, String text) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        if (name != null && !name.isEmpty()) {
            sb.append(name, new android.text.style.ForegroundColorSpan(SUB), 0);
            sb.append("  ");
        }
        sb.append(text);
        TextView t = ui.text("", 18, Look.SOFT, 400);
        t.setText(sb);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        Look.lineHeight(t, 1.35f);
        t.setPadding(px(25), px(2), px(25), px(8));
        list.addView(t);
    }

    /** One press sends: a row of small buttons (reactions). */
    void quick(String[] labels, final Ui.ChoiceListener l) {
        LinearLayout r = new LinearLayout(a);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        int in = Look.inset(a);
        r.setPadding(px(18), 0, px(18), 0);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView b = ui.text(labels[i], labels[i].length() > 1 && labels[i].charAt(0) < 0x2000 ? 19 : 24, Look.TEXT, 700);
            b.setGravity(Gravity.CENTER);
            b.setBackground(Look.control(a, ui.round(Look.RAISED, 14), 14, SIDE_GAP, px(3), px(4)));
            Look.noShadow(b);
            ui.clickable(b, () -> l.onChoice(idx));
            Look.lift(b, 1f);
            b.setContentDescription("Send " + labels[i]);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, px(52) + 2 * in, 1);
            if (i > 0) bl.leftMargin = px(8) - 2 * in;
            r.addView(b, bl);
        }
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = -in;
        list.addView(r, rl);
    }

    /** A plain line under a section head (the guest's "Saving, discs and opening to others are Sam's."). */
    void note(String s) { list.addView(note(s, 17, Look.MUTED)); }

    /** Bottom of the sidebar: white "Save and quit" (or "Leave Sam's game"). */
    TextView whiteButton(String label, Runnable click) {
        TextView t = ui.text(label, 21, Look.TEXT, 700);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        int in = Look.inset(a);
        t.setPadding(px(30) + in, 0, px(30) + in, 0);
        // (the app's ordinary secondary button: a white pill was a look no other screen has)
        t.setBackground(Look.control(a, ui.round(Look.RAISED, 999), 999, SIDE_GAP, px(3), px(4)));
        Look.noShadow(t);
        ui.clickable(t, click);
        Look.lift(t, 1f);
        bottom.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(64) + 2 * in));
        safe = t;
        return t;
    }

    /** Bottom of the sidebar: quiet red "Quit without saving" (text only). */
    TextView quietDanger(String label, Runnable click) {
        TextView t = ui.text(label, 21, Look.RED, 700);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        int in = Look.inset(a);
        t.setPadding(px(24) + in, 0, px(24) + in, 0);
        t.setBackground(Look.control(a, Look.outline(a, Look.RED, 999, 2), 999, SIDE_GAP, px(3), px(4)));
        Look.noShadow(t);
        ui.clickable(t, click);
        Look.lift(t, 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(64) + 2 * in);
        if (bottom.getChildCount() > 0) lp.leftMargin = px(10) - 2 * in;
        bottom.addView(t, lp);
        return t;
    }

    void hints(String... pairs) {
        menuHints = pairs;
        if (stack.isEmpty()) showHints(pairs);
    }

    private void showHints(String[] pairs) {
        hintsHolder.removeAllViews();
        hintsHolder.addView(ui.hints(pairs), new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /**
     * Upright on a phone or tablet, before show(): the menu is a sheet heightPx tall across the bottom, where the
     * controller was, with the game's picture still above it. The sidebar fills the sheet; a panel opens over it, full
     * width, and its crumb steps back. A tap on the picture closes the menu (the game screen's own).
     */
    void sheet(int heightPx) {
        sheetH = Math.max(1, heightPx);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Look.PANEL_SOLID);
        bg.setCornerRadii(topCorners());
        shade.setBackground(bg);
        shade.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        side.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        side.setPadding(px(17), px(28), px(17), px(21));
        hintsHolder.setVisibility(GONE); // no legend of buttons by finger
    }

    /** The menu is the upright sheet. */
    boolean sheet() { return sheetH > 0; }

    /** The upright sheet's height in px (0: the sidebar). */
    int sheetHeight() { return sheetH; }

    private float[] topCorners() { float r = px(28); return new float[]{r, r, r, r, 0, 0, 0, 0}; }

    /** Over the game: full screen (upright on a phone, the sheet at the bottom), Resume focused. */
    void show(FrameLayout root) {
        if (sheet()) root.addView(this, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, sheetH, Gravity.BOTTOM));
        else root.addView(this, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ready();
    }

    boolean isOpen() { return !closed && getParent() != null; }

    /** Back: closes the top panel (true), else false (the caller closes the menu). */
    boolean back() {
        if (stack.isEmpty()) return false;
        Panel p = stack.remove(stack.size() - 1);
        removeView(p.view);
        if (stack.isEmpty()) {
            side.setAlpha(1f);
            if (sheet()) side.setVisibility(VISIBLE);
            side.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            showHints(menuHints);
        } else {
            Panel top = stack.get(stack.size() - 1);
            top.view.setVisibility(VISIBLE);
            showHints(top.hints);
        }
        View back = p.opener != null && p.opener.isShown() ? p.opener : firstRow;
        if (back != null) back.requestFocus();
        if (stack.isEmpty() && onSide != null) onSide.run();
        return true;
    }

    /**
     * With a panel open, a touch on the dimmed sidebar is the menu's own: a tap there steps back, like B. The upright
     * sheet has no sidebar beside its panels: their rows take every touch (the crumb steps back).
     */
    @Override
    public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
        if (sheet()) return false;
        return !stack.isEmpty() && e.getX() < sideW;
    }

    /**
     * A tap on the game beside the menu closes it; one on the dimmed sidebar steps back; the menu's own empty room does
     * nothing. There the whole touch is the menu's, its down too: the lift comes here, and nothing under the menu
     * (the controller on the screen) hears any of it.
     */
    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        if (sheet()) return super.onTouchEvent(e); // the sheet's own room: nothing behind it gets the touch
        boolean stepBack = !stack.isEmpty() && e.getX() < sideW;
        boolean closes = e.getX() > sideW + (stack.isEmpty() ? 0 : px(620));
        if (!stepBack && !closes) return super.onTouchEvent(e);
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
            if (stepBack) back();
            else close();
        }
        return true;
    }

    void close() {
        if (closed) return;
        closed = true;
        ViewGroup parent = (ViewGroup) getParent();
        if (parent != null) parent.removeView(this);
        if (onClose != null) onClose.run();
    }

    /** The panel on top, or null. */
    Panel top() { return stack.isEmpty() ? null : stack.get(stack.size() - 1); }

    /**
     * What a panel is, for whoever asks what is open (a player joining closes a menu that waits for one; a change
     * redraws an open Players panel): never by its title, which is wording. Review 2026-12-08, WL-C8.
     */
    enum Kind { OTHER, PLAYERS, ADD_PLAYER }

    /** The panel on top is one of these kinds. */
    boolean topIs(Kind... kinds) {
        Panel t = top();
        if (t == null) return false;
        for (Kind k : kinds) if (t.kind == k) return true;
        return false;
    }

    // ---- panels -------------------------------------------------------------------------------------------

    /** A second-level panel beside the sidebar. Build it, then push() it. */
    final class Panel {
        final LinearLayout view, list;
        final String title;
        Kind kind = Kind.OTHER;
        private final TextView crumb, sub;
        String[] hints = {"OK", "Choose", "Back", home};
        View opener, first;

        Panel(String titleText, String subText) {
            title = titleText;
            view = new LinearLayout(a);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setBackgroundColor(PANEL_BG);
            // the board's 32 each side, less the rows' ring room (as the sidebar: 24 less it): rows, heads and the
            // title line up with the board's
            int in = Look.inset(a);
            view.setPadding(px(32) - in, px(Look.safeY(a, 40)), px(32) - in, px(28));
            view.setClickable(true);
            view.setElevation(px(24));
            LinearLayout headBox = new LinearLayout(a);
            headBox.setOrientation(LinearLayout.VERTICAL);
            headBox.setPadding(px(14) + in, 0, px(10), 0);
            crumb = ui.text("", 15, Look.DIM, 400);
            crumb.setCompoundDrawables(mirrored(Icons.draw(Icons.I.CHEV, Look.DIM, px(16))), null, null, null);
            crumb.setCompoundDrawablePadding(px(12));
            crumb.setGravity(Gravity.CENTER_VERTICAL);
            headBox.addView(crumb);
            if (sheet()) {
                // upright: the panel covers the whole sheet, so the crumb is the way back by finger (as Back is)
                GradientDrawable pb = new GradientDrawable();
                pb.setColor(PANEL_BG);
                pb.setCornerRadii(topCorners());
                view.setBackground(pb);
                view.setPadding(px(32) - in, px(18), px(32) - in, px(28));
                crumb.setPadding(0, px(12), px(32), px(12));
                crumb.setOnClickListener(v -> back());
            }
            TextView t = ui.text(titleText, 30, Look.TEXT, 700);
            t.setPadding(0, px(15), 0, 0); // title 41 under the crumb, as drawn
            headBox.addView(t);
            sub = ui.text(subText == null ? "" : subText, 17, SUB, 400);
            Look.lineHeight(sub, 1.4f);
            sub.setPadding(0, px(12), 0, 0);
            sub.setVisibility(subText == null || subText.isEmpty() ? GONE : VISIBLE);
            headBox.addView(sub);
            view.addView(headBox);
            ScrollView sv = new ScrollView(a);
            sv.setVerticalScrollBarEnabled(false);
            sv.setClipToPadding(true); // a scrolled panel stays under its title
            // the gap under the title is the list's place, not its padding: as padding it scrolled away with the rows,
            // which were then cut right under the subtitle's words and read as drawn under them (a phone's Controller
            // panel, 2026-12-10). The cut lies that gap below the words and fades out, as the sidebar's does
            sv.setVerticalFadingEdgeEnabled(true);
            sv.setFadingEdgeLength(px(32));
            list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setClipChildren(false);
            sv.addView(list);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            sl.topMargin = px(14);
            view.addView(sv, sl);
        }

        Panel hints(String... pairs) { hints = pairs; return this; }

        Panel kind(Kind k) { kind = k; return this; }

        void head(String s) { list.addView(PlayMenu.this.head(s, 22)); }

        Row row(Icons.Icon icon, String label, String value, boolean chev, int state, Runnable click) {
            Row r = PlayMenu.this.row(list, PANEL_GAP, icon, label, value, chev, state, click);
            if (first == null && r.view.isFocusable()) first = r.view;
            return r;
        }

        Row switchRow(Icons.Icon icon, String label, String onLabel, String offLabel, boolean on, Runnable click) {
            Row r = PlayMenu.this.switchRow(list, PANEL_GAP, icon, label, onLabel, offLabel, on, click);
            if (first == null) first = r.view;
            return r;
        }

        /** Volume: a 160 x 8 bar and the percentage; Left / Right step it, OK runs click. */
        Row slider(Icons.Icon icon, String label, int pct, final Step step, Runnable click) {
            final Row r = PlayMenu.this.row(list, PANEL_GAP, icon, label, pct + "%", false, LibraryUi.ROW_PLAIN, click);
            GradientDrawable track = ui.round(Look.KEY, 4), fill = ui.round(Look.TEXT, 4);
            LayerDrawable bar = new LayerDrawable(new Drawable[]{track, new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)});
            View v = new View(a);
            v.setBackground(bar);
            r.slider = bar;
            setLevel(r, pct);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(px(160), px(8));
            vl.gravity = Gravity.CENTER_VERTICAL;
            vl.leftMargin = px(16);
            r.view.addView(v, r.view.indexOfChild(r.value), vl);
            r.view.setOnKeyListener((view, code, e) -> {
                if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN) step.step(code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                return true;
            });
            if (Device.touch(a)) r.view.setOnTouchListener(new SliderTouch(r, v, step));
            if (first == null) first = r.view;
            return r;
        }

        /** A person in WHO'S HERE: face in their seat colour, name, "player 2 · phone" at the right. */
        void person(String name, int color, String value) {
            LinearLayout r = personRow(name, value);
            // "You" shows your own initial (as the sidebar's faces do), not a Y
            String me = Hangout.me();
            String face = "You".equals(name) && me != null && !me.isEmpty() ? me : name;
            r.addView(ui.avatar(face, color, 40, 17, 0), 0, new LinearLayout.LayoutParams(px(40), px(40)));
            list.addView(r);
        }

        private LinearLayout personRow(String name, String value) { return PlayMenu.this.personRow(name, value); }

        void note(String s) {
            TextView t = PlayMenu.this.note(s, 16, Look.DIM);
            t.setPadding(px(25), px(4), px(25), px(10));
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nl.topMargin = px(6); // the panel's 6 px between items
            list.addView(t, nl);
        }

        /** A line of text (chat). */
        void line(CharSequence s) {
            TextView t = ui.text("", 18, Look.SOFT, 400);
            t.setText(s);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(px(25), px(4), px(25), px(4));
            list.addView(t);
        }

        void add(View v) { list.addView(v); if (first == null && v.isFocusable()) first = v; }

    }

    private LinearLayout personRow(String name, String value) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(25), 0, px(25), 0);
        r.setMinimumHeight(px(48));
        r.setTag(PERSON);
        TextView n = ui.text(name, 22, Look.TEXT, 500);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        nl.leftMargin = px(16);
        r.addView(n, nl);
        if (value != null) {
            TextView v = ui.text(value, 18, Look.MUTED, 400);
            v.setSingleLine(true);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vl.leftMargin = px(16);
            r.addView(v, vl);
        }
        return r;
    }

    interface Step { void step(int by); }

    /**
     * By finger, a slider row's bar is dragged: the level follows the finger in steps of ten, each step the same as a
     * Left / Right press (so whatever the row drives hears steps, as from the keys). A touch away from the bar is the
     * row's own (a tap runs it).
     */
    final class SliderTouch implements View.OnTouchListener {
        private final Row r;
        private final View bar;
        private final Step step;
        private boolean dragging;
        private int at; // the level in tens the steps sent so far add up to

        SliderTouch(Row r, View bar, Step step) {
            this.r = r;
            this.bar = bar;
            this.step = step;
        }

        @Override public boolean onTouch(View row, android.view.MotionEvent e) {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    float slack = px(28); // the bar is thin: a finger beside it counts
                    if (e.getX() < bar.getLeft() - slack || e.getX() > bar.getRight() + slack) return false;
                    dragging = true;
                    at = r.slider == null ? 0 : Math.round(r.slider.getLevel() / 1000f);
                    row.getParent().requestDisallowInterceptTouchEvent(true); // the panel doesn't scroll meanwhile
                    follow(e.getX());
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (dragging) follow(e.getX());
                    return dragging;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    boolean was = dragging;
                    dragging = false;
                    return was;
                default:
                    return dragging;
            }
        }

        private void follow(float x) {
            int want = Device.sliderTens(x - bar.getLeft(), bar.getWidth());
            while (at != want) {
                int by = want > at ? 1 : -1;
                step.step(by);
                at += by;
            }
        }
    }

    static void setLevel(Row r, int pct) {
        if (r.slider != null) r.slider.setLevel(Math.max(0, Math.min(100, pct)) * 100);
        if (r.value != null) r.value.setText(pct == 0 ? "Muted" : pct + "%");
    }

    Panel panel(String titleText, String subText) { return new Panel(titleText, subText); }

    /** Opens a panel beside the sidebar (or over the panel on top: Back returns to that one). */
    void push(Panel p) {
        View focus = a.getCurrentFocus();
        p.opener = focus;
        Panel below = top();
        p.crumb.setText(below == null ? home : below.title);
        if (below != null) below.view.setVisibility(GONE);
        side.setAlpha(.45f);
        if (sheet()) side.setVisibility(INVISIBLE); // the panel covers the whole sheet
        side.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        stack.add(p);
        addView(p.view, panelLp());
        showHints(p.hints);
        if (p.first != null) p.first.requestFocus(); else p.view.requestFocus();
    }

    /** Puts a rebuilt panel in place of the one on top (after a change: a phone removed). */
    void replaceTop(Panel p) {
        Panel old = top();
        if (old == null) { push(p); return; }
        stack.remove(stack.size() - 1);
        removeView(old.view);
        Panel below = top();
        p.crumb.setText(below == null ? home : below.title);
        p.opener = old.opener;
        stack.add(p);
        addView(p.view, panelLp());
        showHints(p.hints);
        if (p.first != null) p.first.requestFocus(); else p.view.requestFocus();
    }

    /** Where a panel goes: beside the sidebar, 620 wide; on the upright sheet, over all of it. */
    private LayoutParams panelLp() {
        if (sheet()) return new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        int h = Device.height(a);
        LayoutParams lp = new LayoutParams(px(620), h - foot, Gravity.TOP | Gravity.START);
        lp.leftMargin = sideW;
        return lp;
    }

    // ---- builders shared by the sidebar and panels -------------------------------------------------------

    private TextView head(String s, float top) {
        TextView t = ui.text(s, 17, Look.DIM, 700);
        t.setTag(HEAD);
        Look.caps(t, .14f);
        // the row above ends with its focus ring's room (inset): the head starts that much higher, as drawn
        t.setPadding(px(25), Math.max(0, px(top) - Look.inset(a)), px(25), px(16));
        return t;
    }

    private TextView note(String s, float size, int color) {
        TextView t = ui.text(s, size, color, 400);
        Look.lineHeight(t, 1.4f);
        t.setPadding(px(25), px(4), px(25), px(8));
        return t;
    }

    /** The .mrow: 62 high, icon 26, label 22/500, value 18 at the right, chevron 20. */
    Row row(LinearLayout into, int gapColor, Icons.Icon icon, String label, String value, boolean chev, int state, Runnable click) {
        int color = state == LibraryUi.ROW_ON ? Look.WHITE : state == LibraryUi.ROW_DANGER ? Look.RED : state == ROW_GREEN ? Look.GREEN : Look.TEXT;
        int iconColor = state == LibraryUi.ROW_ON ? Look.WHITE : state == LibraryUi.ROW_DANGER ? Look.RED : state == ROW_GREEN ? Look.GREEN : Look.DIM;
        int valueColor = state == LibraryUi.ROW_ON ? 0xD9FFFFFF : state == LibraryUi.ROW_DANGER ? Look.RED : state == ROW_GREEN ? Look.GREEN : Look.MUTED;
        Row out = new Row();
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int in = Look.inset(a);
        r.setPadding(px(18) + in, 0, px(18) + in, 0);
        Drawable face = state == LibraryUi.ROW_ON ? new Look.PrimaryDrawable(a, px(14)) : new GradientDrawable();
        r.setBackground(Look.control(a, face, 14, gapColor, px(3), px(4)));
        Look.noShadow(r);
        r.setMinimumHeight(px(62) + 2 * in);
        if (icon != null) r.addView(ui.iconView(icon, iconColor, 26), new LinearLayout.LayoutParams(px(26), px(26)));
        TextView l = ui.text(label, 22, color, 500);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ll.leftMargin = icon != null ? px(16) : 0;
        r.addView(l, ll);
        TextView v = ui.text(value == null ? "" : value, 18, valueColor, 400);
        v.setSingleLine(true);
        v.setVisibility(value == null ? GONE : VISIBLE);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vl.leftMargin = px(16);
        r.addView(v, vl);
        if (chev) {
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(20), px(20));
            cl.leftMargin = px(12);
            r.addView(ui.iconView(Icons.I.CHEV, valueColor, 20), cl);
        }
        if (state == LibraryUi.ROW_DIM) {
            r.setAlpha(Look.DIM_ROW);
            r.setFocusable(false);
        } else {
            ui.clickable(r, click);
            Look.lift(r, 1f);
        }
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // rows sit 62 apart on the board: the rings' room (7 px each side) overlaps the row above. Panels put 6 px
        // between their items (3 under a section head, whose own padding has the rest); after a note the row's
        // ring room must not cover the note's last line
        int n = into.getChildCount();
        View above = n == 0 ? null : into.getChildAt(n - 1);
        boolean afterRow = above != null && above.getTag() == ROW;
        // (under WHO'S HERE the board leaves a 14 px spacer before the next row: 26 with the gaps)
        int gap = gapColor != PANEL_GAP || above == null ? 0 : above.getTag() == HEAD ? px(3) : above.getTag() == PERSON ? px(26) : px(6);
        rl.topMargin = above == null ? 0 : (afterRow || above.getTag() == HEAD ? -2 * in : -in) + gap;
        into.addView(r, rl);
        r.setTag(ROW);
        rowKeys.put(r, label);
        out.view = r;
        out.label = l;
        out.value = v;
        return out;
    }

    /** A row whose value is a switch with its word ("Open" / "Closed"). */
    Row switchRow(LinearLayout into, int gapColor, Icons.Icon icon, String label, String onLabel, String offLabel, boolean on, Runnable click) {
        Row r = row(into, gapColor, icon, label, null, false, LibraryUi.ROW_PLAIN, click);
        LibraryUi.OnOff sw = (LibraryUi.OnOff) ui.onOff(onLabel, offLabel, on);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(34));
        sl.leftMargin = px(16);
        r.view.addView(sw, sl);
        r.sw = sw;
        return r;
    }

    /** A focusable card with a QR code, a title and a line (board MenuLinks); OK runs click. */
    View qrCard(Bitmap code, String titleText, String body, Runnable click) {
        LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        int in = Look.inset(a);
        c.setPadding(px(18) + in, px(18) + in, px(18) + in, px(18) + in);
        c.setBackground(Look.control(a, ui.round(LINK_CARD, 18), 18, PANEL_GAP, px(3), px(4)));
        Look.noShadow(c);
        ImageView q = new ImageView(a);
        q.setImageBitmap(code);
        q.setBackground(ui.round(Look.WHITE, 10));
        q.setPadding(px(8), px(8), px(8), px(8));
        c.addView(q, new LinearLayout.LayoutParams(px(130), px(130)));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.text(titleText, 22, Look.TEXT, 700));
        TextView b = ui.text(body, 16, SUB, 400);
        Look.lineHeight(b, 1.4f);
        b.setPadding(0, px(6), 0, 0);
        words.addView(b);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = px(18);
        c.addView(words, wl);
        ui.clickable(c, click);
        Look.lift(c, 1f);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = px(10);
        cl.leftMargin = cl.rightMargin = px(14); // as drawn: the cards sit 14 in from the rows
        c.setLayoutParams(cl);
        return c;
    }

    /** QR code with "ON THIS TV / Scan to join on a phone / ..." beside it (board MenuPlayers). */
    View qrBlock(Bitmap code, String eyebrowText, String titleText, String body) { return qrBlock(code, eyebrowText, titleText, body, null); }

    /** The same; with click the code itself takes focus (OK = show it bigger). */
    View qrBlock(Bitmap code, String eyebrowText, String titleText, String body, Runnable click) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        int in = click == null ? 0 : Look.inset(a);
        r.setPadding(px(21) - in, px(40) - in, px(25), px(44) - in); // the board leaves room above and below the code
        r.addView(qrView(code, 12, 10, click), new LinearLayout.LayoutParams(px(160) + 2 * in, px(160) + 2 * in));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView e = ui.text(eyebrowText, 15, Look.LAVENDER, 700);
        Look.caps(e, .14f);
        words.addView(e);
        TextView t = ui.text(titleText, 19, Look.TEXT, 700);
        t.setPadding(0, px(8), 0, 0);
        words.addView(t);
        TextView b = ui.text(body, 17, SUB, 400);
        Look.lineHeight(b, 1.4f);
        b.setPadding(0, px(4), 0, 0);
        words.addView(b);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = px(22) - in;
        r.addView(words, wl);
        return r;
    }

    /** A QR code on white; with click it is focusable with the white focus ring around it. */
    private ImageView qrView(Bitmap code, int radius, int pad, Runnable click) {
        ImageView q = new ImageView(a);
        q.setImageBitmap(code);
        q.setContentDescription(click == null ? "A code to scan with a phone" : "A code to scan with a phone · show it bigger");
        if (click == null) {
            q.setBackground(ui.round(Look.WHITE, radius));
            q.setPadding(px(pad), px(pad), px(pad), px(pad));
            return q;
        }
        int in = Look.inset(a);
        q.setBackground(Look.control(a, ui.round(Look.WHITE, radius), radius, PANEL_GAP, px(3), px(4)));
        Look.noShadow(q);
        q.setPadding(px(pad) + in, px(pad) + in, px(pad) + in, px(pad) + in);
        ui.clickable(q, click);
        Look.lift(q, 1f);
        return q;
    }

    /** The QR centred (board MenuPhones), 260 px, with a line under it. */
    View qrCentred(Bitmap code, String line) { return qrCentred(code, line, null); }

    /** The same; with click the code takes focus (OK = show it bigger). */
    View qrCentred(Bitmap code, String line, Runnable click) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        int in = click == null ? 0 : Look.inset(a);
        c.setPadding(px(25), px(16) - in, px(25), px(16));
        c.addView(qrView(code, 16, 16, click), new LinearLayout.LayoutParams(px(260) + 2 * in, px(260) + 2 * in));
        TextView t = ui.text(line, 17, SUB, 400);
        t.setGravity(Gravity.CENTER);
        Look.lineHeight(t, 1.4f);
        t.setPadding(0, px(18) - in, 0, 0);
        c.addView(t);
        return c;
    }

    /** The open bigQr dialog, if any (closeBigQr). */
    private static java.lang.ref.WeakReference<android.app.Dialog> bigQrOpen;

    /** Closes the bigger QR if one is open: the player it was for has joined (PlayersKit.seatTaken). Main thread. */
    static void closeBigQr() {
        android.app.Dialog d = bigQrOpen == null ? null : bigQrOpen.get();
        bigQrOpen = null;
        if (d != null && d.isShowing()) { try { d.dismiss(); } catch (RuntimeException ignored) { } } // (its window may be gone)
    }

    /** What a scan of a phone-controller code does, and what it needs. */
    static final String PHONE_THEN = "The phone becomes a controller for this game";

    static String sameWifi(Activity a) { return "The phone has to be on the same Wi-Fi as " + Device.here(a) + "."; }

    /** A code for a phone that plays here: the card says the phone becomes a controller, on the same Wi-Fi. */
    static void bigQr(Activity a, String title, String link) { bigQr(a, title, link, PHONE_THEN, sameWifi(a)); }

    /**
     * A code to scan, as one card (every bigger code in the app): the code beside what it is for (title), the two
     * steps a person who never did it needs (scan and tap, what happens then: then), and what it takes
     * (note, null for none). Upright on a phone the code sits above the words.
     */
    static android.app.Dialog bigQr(Activity a, String title, String link, String then, String note) {
        LibraryUi ui = new LibraryUi(a);
        boolean narrow = Look.narrow(a);
        ImageView q = new ImageView(a);
        q.setImageBitmap(Ui.qr(link, 700));
        q.setContentDescription("A code to scan with a phone");
        q.setBackground(Look.round(a, Look.WHITE, 18));
        int p = Look.px(a, 16);
        q.setPadding(p, p, p, p);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        box.setGravity(narrow ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
        box.setPadding(0, Look.px(a, 4), 0, Look.px(a, 4));
        int side = Look.px(a, 380);
        box.addView(q, new LinearLayout.LayoutParams(side, side));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.eyebrow("Scan with a phone"));
        TextView head = ui.text(title, 30, Look.TEXT, 700);
        Look.lineHeight(head, 1.15f);
        head.setPadding(0, Look.px(a, 8), 0, Look.px(a, 10));
        words.addView(head);
        String[] steps = {"Scan the code and tap the link", then};
        for (int i = 0; i < steps.length; i++) {
            if (steps[i] == null) continue;
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Look.px(a, 12), 0, 0);
            TextView n = ui.text(String.valueOf(i + 1), 17, i == steps.length - 1 ? Look.GREEN : Look.TEXT, 700);
            n.setGravity(Gravity.CENTER);
            n.setBackground(Look.oval(i == steps.length - 1 ? Look.GREEN_BG : Look.KEY));
            row.addView(n, new LinearLayout.LayoutParams(Look.px(a, 34), Look.px(a, 34)));
            TextView t = ui.text(steps[i], 21, Look.TEXT, 400);
            Look.lineHeight(t, 1.25f);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            tl.leftMargin = Look.px(a, 14);
            row.addView(t, tl);
            words.addView(row);
        }
        if (note != null) {
            TextView nt = ui.text(note, 17, Look.MUTED, 400);
            Look.lineHeight(nt, 1.35f);
            nt.setPadding(0, Look.px(a, 18), 0, 0);
            words.addView(nt);
        }
        LinearLayout.LayoutParams wl = narrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        if (narrow) wl.topMargin = Look.px(a, 24); else wl.leftMargin = Look.px(a, 36);
        box.addView(words, wl);
        android.app.Dialog d = Ui.dialog(a, null).setView(box).setPositiveButton("Done", null).show();
        bigQrOpen = new java.lang.ref.WeakReference<>(d);
        return d;
    }

    private Drawable mirrored(final Drawable d) {
        // the chevron icon points right: the crumb's points left
        return new Drawable() {
            @Override public void draw(Canvas c) {
                Rect b = getBounds();
                int s = c.save();
                c.scale(-1, 1, b.exactCenterX(), b.exactCenterY());
                d.setBounds(b);
                d.draw(c);
                c.restoreToCount(s);
            }
            @Override public void setAlpha(int alpha) { d.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter f) { d.setColorFilter(f); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return d.getBounds().width() > 0 ? d.getBounds().width() : px(16); }
            @Override public int getIntrinsicHeight() { return d.getBounds().height() > 0 ? d.getBounds().height() : px(16); }
            { setBounds(0, 0, px(16), px(16)); }
        };
    }

    /** The backdrop: Look.PANEL_SOLID to the sidebar's edge with a thin line there, then the game dimmed, .5 at the edge to .25 at the right. */
    private static final class Shade extends Drawable {
        private final Paint p = new Paint();
        private final int edge;

        Shade(int edge) { this.edge = edge; }

        @Override protected void onBoundsChange(Rect b) {
            float w = Math.max(1, b.width());
            // a solid panel with an edge (values at the rows' right end sat on the moving game), the game dimmed beside it
            float e = Math.min(1, edge / w);
            p.setShader(new LinearGradient(b.left, 0, b.right, 0, new int[]{Look.PANEL_SOLID, Look.PANEL_SOLID, 0x800B0612, 0x400B0612},
                    new float[]{0, e, e, 1}, Shader.TileMode.CLAMP));
            line.setColor(Look.KEY);
        }

        private final Paint line = new Paint();

        @Override public void draw(Canvas c) {
            c.drawRect(getBounds(), p);
            c.drawRect(getBounds().left + edge, getBounds().top, getBounds().left + edge + Math.max(1, edge / 640), getBounds().bottom, line);
        }
        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
