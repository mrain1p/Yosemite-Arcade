package com.yosemite.arcade;

import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * "Profile picture": a person makes the picture RomM keeps for their account, from Settings > Your profile. They
 * choose their initial, one of the app's drawings or an emoji, from groups under a line of tabs (LB / RB), a
 * colour, and whether the picture is in colour or plain (FaceArt); Save sends it to RomM as a
 * small image (PUT /api/users/{id}, field "avatar": anyone may change their own). From then on it is their face in
 * this app for everyone on the server (Faces) and on RomM's website.
 *
 * RomM can replace a picture but not take one away: going back to the letter is saving the letter. RomM keeps the
 * image, not what it was made of: this device remembers the choice last saved here (a person's own setting,
 * "faceChoice") and opens on it, and on the letter where none was.
 */
public class FaceActivity extends TvActivity {
    private LibraryUi ui;
    private FrameLayout root;
    private Store.Server server;
    private Profiles.Profile me;

    private String pick = FaceArt.INITIAL;
    private int colour;
    /** The style: one white on the flat colour, instead of in colour. */
    private boolean plain;
    private String initial = "?";
    private boolean saving;

    private final List<View> tiles = new ArrayList<>(), swatches = new ArrayList<>(), previews = new ArrayList<>();
    /** What each of those draws: a control has two (its face without and with the focus ring, Look.control). */
    private final java.util.Map<View, FaceArt.Pic[]> pics = new java.util.HashMap<>();
    private TextView save;
    private final Random dice = new Random();

    /** The choices in groups (FaceArt.groups, asked once), the one shown, and where its tiles go. */
    private List<FaceArt.Group> groups;
    private int group;
    private LinearLayout gridHost;
    private ScrollView gridScroll;
    private final List<TextView> tabs = new ArrayList<>(), styles = new ArrayList<>();
    private float tileSize;
    private int tileCols;
    private static final String CHOICE = "faceChoice";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new LibraryUi(this);
        server = new Store(this).active();
        me = server == null ? null : Profiles.active(this);
        if (me == null) { finish(); return; }
        initial = FaceArt.initial(me.name);
        groups = FaceArt.groups();
        int[] all = FaceArt.colours();
        colour = all[0];
        int mine = Profiles.colour(this, me);
        for (int c : all) if (c == mine) colour = c;
        // the one last saved on this device: "<colour>|<choice>" and "|plain" for that style, taken only while both are still offered
        String kept = Prefs.file(this, Prefs.MAIN).getString(CHOICE, "");
        int bar = kept.indexOf('|');
        if (bar > 0) {
            String p = kept.substring(bar + 1);
            boolean keptPlain = p.endsWith("|plain");
            if (keptPlain) p = p.substring(0, p.length() - "|plain".length());
            if (groupOf(p) >= 0) {
                for (int c : all) if (String.valueOf(c).equals(kept.substring(0, bar))) { colour = c; pick = p; plain = keptPlain; }
            }
        }
        if (b != null) {
            pick = b.getString("pick", pick);
            colour = b.getInt("colour", colour);
            plain = b.getBoolean("plain", plain);
        }
        group = Math.max(0, groupOf(pick));
        if (b != null) group = Math.max(0, Math.min(groups.size() - 1, b.getInt("group", group)));
        root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        build(null);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("pick", pick);
        b.putInt("colour", colour);
        b.putBoolean("plain", plain);
        b.putInt("group", group);
    }

    /** Turns with the phone: upright, the picture is on top and the pictures six to a line. */
    @Override
    public boolean turns() { return true; }

    @Override
    protected void onResize(int form, boolean newForm) {
        if (root != null) build(focused());
    }

    /** What has the focus, as build() takes it: a tile's or a swatch's tag, or null. */
    private Object focused() {
        View f = getCurrentFocus();
        return f == null ? null : f.getTag();
    }

    // ---- the page ------------------------------------------------------------------------------------------

    /** focus: the tag of what gets the focus (a choice, a colour); null: the choice made. */
    private void build(Object focus) {
        root.removeAllViews();
        tiles.clear();
        swatches.clear();
        previews.clear();
        pics.clear();
        tabs.clear();
        styles.clear();
        boolean narrow = Look.narrow(this), tv = Device.tv(this);
        int edge = ui.px(Look.edge(this));
        float page = Look.dw(this) - 2 * Look.edge(this); // design px

        LinearLayout head = col();
        head.addView(ui.eyebrow("Your profile"), LibraryUi.wrap());
        head.addView(ui.line("Profile picture", narrow ? 44 : 52, LibraryUi.TEXT, true), top(LibraryUi.wrap(), 10));
        TextView sub = ui.text("Shown to everyone on " + server.displayName() + ", in this app and on its website.", 22, LibraryUi.MUTED, 400);
        head.addView(sub, top(LibraryUi.wrap(), 10));

        save = ui.button(LibraryUi.PRIMARY, saving ? "Saving" : "Save", null, LibraryUi.S_64, this::save);
        TextView lucky = ui.button(LibraryUi.SECONDARY, "Surprise me", null, LibraryUi.S_64, this::surprise);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        int in = ui.inset();
        buttons.addView(lucky, new LinearLayout.LayoutParams(0, lucky.getLayoutParams().height, 1));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, save.getLayoutParams().height, 1);
        sl.leftMargin = ui.px(20) - 2 * in;
        buttons.addView(save, sl);

        View content;
        if (narrow) {
            // upright: one page that scrolls (the picture, the choices, the colours), Save where the thumb is
            float tile = (page - 5 * 22) / 6f;
            LinearLayout body = col();
            body.setPadding(edge, ui.px(56), edge, ui.px(24));
            body.addView(head);
            body.addView(preview(200, page, false), top(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 28));
            body.addView(styleRow(), top(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 28));
            body.addView(colours(52, (page - 6 * 52) / 5f), top(LibraryUi.wrap(), 12, -in));
            // the groups' tabs run to the page's edges and scroll sideways there
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.topMargin = ui.px(28) - room();
            tl.leftMargin = tl.rightMargin = -edge;
            body.addView(tabRow(edge), tl);
            tileSize = tile;
            tileCols = 6;
            gridHost = col();
            body.addView(gridHost, top(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 14));
            ScrollView sv = scroll(body, false);
            gridScroll = null; // upright the whole page scrolls: a new group leaves it where it is
            LinearLayout all = col();
            all.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.leftMargin = bl.rightMargin = edge - in;
            bl.topMargin = ui.px(12);
            bl.bottomMargin = ui.px(28);
            all.addView(buttons, bl);
            content = all;
        } else {
            // sideways and on a TV: the choices on the left (they scroll), the picture, colours and Save on the right
            float right = Math.min(764, page * .42f), gap = 68;
            float left = page - right - gap;
            int cols = Math.max(4, Math.min(9, (int) ((left + 22) / (76 + 22))));
            tileSize = 76;
            tileCols = cols;
            gridHost = col();
            gridHost.setPadding(0, 0, 0, ui.px(48));

            boolean low = !tv; // a phone or tablet held sideways has less height: a smaller picture, and the side scrolls
            LinearLayout side = col();
            side.addView(preview(low ? 140 : 200, right, !low), new LinearLayout.LayoutParams(ui.px(right), ViewGroup.LayoutParams.WRAP_CONTENT));
            side.addView(styleRow(), top(new LinearLayout.LayoutParams(ui.px(right), ViewGroup.LayoutParams.WRAP_CONTENT), low ? 20 : 28));
            float sw = Math.min(64, (right - 5 * 24) / 6f);
            side.addView(colours(sw, (right - 6 * sw) / 5f), top(LibraryUi.wrap(), 12, -in));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ui.px(right) + 2 * in, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.topMargin = ui.px(low ? 20 : 34) - in;
            bl.leftMargin = -in;
            side.addView(buttons, bl);

            LinearLayout row = new LinearLayout(this);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            int room = room();
            // the left side: the groups' tabs, and under them the tiles of the one shown
            LinearLayout leftCol = col();
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.leftMargin = tl.topMargin = -room;
            leftCol.addView(tabRow(room), tl);
            gridScroll = scroll(gridHost, true);
            LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            gl.leftMargin = -room;
            gl.topMargin = ui.px(10) - room;
            leftCol.addView(gridScroll, gl);
            row.addView(leftCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            LinearLayout.LayoutParams sdl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            sdl.leftMargin = ui.px(gap) - room - (low ? room : 0);
            if (low) sdl.topMargin = sdl.rightMargin = -room;
            row.addView(low ? scroll(side, true) : side, sdl);

            LinearLayout all = col();
            all.setPadding(edge, ui.px(tv ? Math.max(72, Look.SAFE_Y + 24) : 40), edge, 0);
            all.addView(head);
            all.addView(row, top(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1), tv ? 36 : 24));
            content = all;
        }
        ui.mountHints(root, content, "OK", "Choose", "LB RB", "Groups", "Y", "Surprise me", "Back", "Keep the old one");
        if (styles.size() == 2 && swatches.size() >= 6) {
            // the styles sit over the right end of the colours: up from any colour of the first line reaches them
            for (View v : styles) v.setId(View.generateViewId());
            for (int i = 0; i < 6; i++) {
                swatches.get(i).setId(View.generateViewId());
                swatches.get(i).setNextFocusUpId(styles.get(i < 5 ? 0 : 1).getId());
            }
            styles.get(0).setNextFocusDownId(swatches.get(4).getId());
            styles.get(1).setNextFocusDownId(swatches.get(5).getId());
        }
        fill();
        styled();
        mark();
        View first = null;
        Object want = focus == null ? pick : focus;
        for (View v : tiles) if (want.equals(v.getTag())) first = v;
        for (View v : swatches) if (want.equals(v.getTag())) first = v;
        for (View v : tabs) if (want.equals(v.getTag())) first = v;
        for (View v : styles) if (want.equals(v.getTag())) first = v;
        if (first == null && !tiles.isEmpty()) first = tiles.get(0);
        if (first != null) { final View f = first; f.post(f::requestFocus); }
    }

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    /**
     * A column that scrolls. room: the column gets ROOM px of padding at its left, top and right, where a focused
     * tile's ring and growth are drawn (a scroller cuts at its own edge): whoever places the scroller moves it that
     * much up and to the left, so the column's content stays where it was.
     */
    private ScrollView scroll(LinearLayout inside, boolean room) {
        final int air = ui.px(44);
        ScrollView sv = new ScrollView(this) {
            // the focused tile keeps some of the list above and below it, so there is always a line to move to in view
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) {
                return super.computeScrollDeltaToGetChildRectOnScreen(new android.graphics.Rect(r.left, r.top - air, r.right, r.bottom + air));
            }
            // cut at its own edge whatever is around it (the rows around it don't cut: their rings need the room)
            @Override protected void dispatchDraw(android.graphics.Canvas c) {
                c.save();
                c.clipRect(getScrollX(), getScrollY(), getScrollX() + getWidth(), getScrollY() + getHeight());
                super.dispatchDraw(c);
                c.restore();
            }
        };
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        if (room) inside.setPadding(room(), room(), room(), inside.getPaddingBottom());
        sv.addView(inside, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /** The room a scrolling column keeps around its content: the ring, and a tile grown to 1.08. */
    private int room() { return ui.inset() + ui.px(5); }

    private static LinearLayout.LayoutParams top(LinearLayout.LayoutParams p, float designPx, int extraLeftPx, LibraryUi ui) {
        p.topMargin = ui.px(designPx);
        p.leftMargin += extraLeftPx;
        return p;
    }

    private LinearLayout.LayoutParams top(LinearLayout.LayoutParams p, float designPx) { return top(p, designPx, 0, ui); }

    /** With left: px added to the left margin (a grid's ring room is taken back, so its tiles line up with the labels). */
    private LinearLayout.LayoutParams top(LinearLayout.LayoutParams p, float designPx, int left) {
        top(p, designPx, left, ui);
        p.topMargin -= ui.inset();
        return p;
    }

    /** A grid under its label: it keeps the width grid() gave it; its ring room is taken back at the left and top. */
    private View placed(View grid, float designPx) {
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) grid.getLayoutParams();
        p.topMargin = ui.px(designPx) - ui.inset();
        p.leftMargin = -ui.inset();
        return grid;
    }

    private TextView label(String s) { return ui.text(s, 21, LibraryUi.TEXT, 700); }

    /** "Background" over the colours and, at its right, the two styles (the one chosen is lavender, as a tab is). */
    private View styleRow() {
        LinearLayout line = new LinearLayout(this);
        line.setClipChildren(false);
        line.setClipToPadding(false);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(label("Background"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        int in = ui.inset();
        String[] names = {"In colour", "Plain"};
        for (int i = 0; i < names.length; i++) {
            final boolean to = i == 1;
            TextView t = ui.text(names[i], 18, LibraryUi.TEXT, 700);
            t.setSingleLine(true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.px(18) + in, 0, ui.px(18) + in, 0);
            Look.noShadow(t);
            ui.clickable(t, () -> style(to));
            t.setTag("style" + i);
            styles.add(t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(ui.hand(40)) + 2 * in);
            lp.leftMargin = i == 0 ? 0 : ui.px(8) - 2 * in;
            if (to) lp.rightMargin = -in;
            line.addView(t, lp);
        }
        return line;
    }

    /** The two styles' buttons as the choice stands. */
    private void styled() {
        for (int i = 0; i < styles.size(); i++) {
            TextView t = styles.get(i);
            boolean on = (i == 1) == plain;
            t.setTextColor(on ? Look.PAGE : LibraryUi.TEXT);
            t.setBackground(Look.control(this, ui.round(on ? Look.LAVENDER : Look.RAISED, 20), 20));
            t.jumpDrawablesToCurrentState();
        }
    }

    /** The first group a choice is in (All holds every one, so 0); -1: not offered on this device. */
    private int groupOf(String choice) {
        for (int i = 0; i < groups.size(); i++) if (groups.get(i).choices.contains(choice)) return i;
        return -1;
    }

    /**
     * The groups' tabs on one line that scrolls sideways. side: the px of room it keeps at its ends (its first tab
     * starts there), and above and below (room(): a focused tab's ring).
     */
    private View tabRow(int side) {
        LinearLayout line = new LinearLayout(this);
        line.setClipChildren(false);
        line.setClipToPadding(false);
        int in = ui.inset();
        line.setPadding(side - in, room() - in, side - in, room() - in);
        for (int i = 0; i < groups.size(); i++) {
            final int g = i;
            TextView t = ui.text(groups.get(i).name, 20, LibraryUi.TEXT, 700);
            t.setSingleLine(true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(ui.px(22) + in, 0, ui.px(22) + in, 0);
            Look.noShadow(t);
            ui.clickable(t, () -> show(g, false));
            t.setTag("tab" + g);
            tabs.add(t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(ui.hand(48)) + 2 * in);
            if (i > 0) lp.leftMargin = ui.px(10) - 2 * in;
            line.addView(t, lp);
        }
        android.widget.HorizontalScrollView sv = new android.widget.HorizontalScrollView(this) {
            // cut at its own edge (as the tiles' scroller): the tabs that don't fit never run under the picture beside them
            @Override protected void dispatchDraw(android.graphics.Canvas c) {
                c.save();
                c.clipRect(getScrollX(), getScrollY(), getScrollX() + getWidth(), getScrollY() + getHeight());
                super.dispatchDraw(c);
                c.restore();
            }
        };
        sv.setHorizontalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(line, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /** The shown group's tiles into their place, and its tab marked (chosen: lavender, rule 13). */
    private void fill() {
        for (View v : tiles) pics.remove(v);
        tiles.clear();
        gridHost.removeAllViews();
        gridHost.addView(placed(grid(groups.get(group).choices, tileSize, tileCols), 0));
        if (!Look.narrow(this) && !swatches.isEmpty()) {
            // right from the end of a line of tiles, or of the tabs, is the colours beside them (not whatever is nearest)
            int to = swatches.get(0).getId();
            for (int i = 0; i < tiles.size(); i++) {
                if (i % tileCols == tileCols - 1 || i == tiles.size() - 1) tiles.get(i).setNextFocusRightId(to);
            }
            if (!tabs.isEmpty()) tabs.get(tabs.size() - 1).setNextFocusRightId(to);
        }
        for (int i = 0; i < tabs.size(); i++) {
            TextView t = tabs.get(i);
            boolean on = i == group;
            t.setTextColor(on ? Look.PAGE : LibraryUi.TEXT);
            t.setBackground(Look.control(this, ui.round(on ? Look.LAVENDER : Look.RAISED, 24), 24));
            t.jumpDrawablesToCurrentState(); // (a face set on a view already on screen would else wait, unseen, for a fade that never starts)
        }
    }

    /** Another group. focus: the focus goes to its chosen tile, or its first (LB / RB, Surprise me); else it stays on the tab. */
    private void show(int g, boolean focus) {
        g = (g + groups.size()) % groups.size();
        boolean same = g == group;
        group = g;
        if (!same) {
            fill();
            mark();
            if (gridScroll != null) gridScroll.scrollTo(0, 0);
        }
        final TextView tab = tabs.get(g);
        tab.post(() -> tab.getParent().requestChildFocus(tab, tab)); // (brings the tab into view on its line)
        if (!focus || tiles.isEmpty()) return;
        View to = tiles.get(0);
        for (View v : tiles) if (pick.equals(v.getTag())) to = v;
        final View f = to;
        f.post(f::requestFocus);
    }

    /** Choices, cols to a line; size: a tile's circle in design px (22 between them). */
    private View grid(List<String> choices, float size, int cols) {
        int in = ui.inset(), gap = ui.px(22) - 2 * in, box = ui.px(size) + 2 * in;
        FlowRow g = new FlowRow(this, gap, gap);
        for (final String c : choices) {
            View t = round(c, colour, size, () -> choose(c));
            t.setTag(c);
            t.setContentDescription(FaceArt.INITIAL.equals(c) ? "Your letter" : c);
            tiles.add(t);
            g.addView(t, new ViewGroup.LayoutParams(box, box));
        }
        g.setLayoutParams(new LinearLayout.LayoutParams(cols * box + (cols - 1) * gap, ViewGroup.LayoutParams.WRAP_CONTENT));
        return g;
    }

    /** The colours on one line; size and gap in design px. */
    private View colours(float size, float gap) {
        int in = ui.inset(), box = ui.px(size) + 2 * in;
        LinearLayout rows = col();
        rows.setClipChildren(false);
        LinearLayout row = null;
        int[] all = FaceArt.colours();
        for (int i = 0; i < all.length; i++) {
            if (i % 6 == 0) { // six to a line: the bright ones, then the dark ones under them
                row = new LinearLayout(this);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rl = LibraryUi.wrap();
                if (i > 0) rl.topMargin = ui.px(14) - 2 * in;
                rows.addView(row, rl);
            }
            final int c = all[i];
            View t = round(null, c, size, () -> colour(c));
            t.setTag(c);
            t.setContentDescription("Colour " + (i + 1));
            swatches.add(t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(box, box);
            if (i % 6 > 0) lp.leftMargin = Math.round(gap * Look.k(this)) - 2 * in;
            row.addView(t, lp);
        }
        return rows;
    }

    /** A round control showing a choice on a colour: the white ring while focused, growing a little. */
    private View round(String choice, int on, float size, Runnable click) {
        View v = new View(this);
        FaceArt.Pic[] two = {new FaceArt.Pic(choice, on, initial), new FaceArt.Pic(choice, on, initial)};
        v.setBackground(Look.control(this, two[0], two[1], size / 2f, Look.PAGE, ui.px(3), ui.px(4)));
        pics.put(v, two);
        Look.noShadow(v);
        ui.clickable(v, click);
        ui.lift(v, 1.08f);
        return v;
    }

    /** The picture big, the name, and how it looks small next to it (chip: on a TV and wide pages). */
    private View preview(float circle, float width, boolean chip) {
        LinearLayout card = col();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(ui.round(Look.CARD, 32));
        card.setPadding(ui.px(24), ui.px(chip ? 36 : 24), ui.px(24), ui.px(chip ? 36 : 24));
        card.addView(shown(circle), new LinearLayout.LayoutParams(ui.px(circle), ui.px(circle)));
        TextView n = ui.line(me.name, 32, LibraryUi.TEXT, true);
        card.addView(n, top(LibraryUi.wrap(), 16));
        if (chip) {
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(ui.text("How others see you", 18, LibraryUi.MUTED, 400), LibraryUi.wrap());
            LinearLayout pill = new LinearLayout(this);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setBackground(ui.round(Look.RAISED, 26));
            pill.setPadding(ui.px(8), ui.px(8), ui.px(18), ui.px(8));
            pill.addView(shown(36), new LinearLayout.LayoutParams(ui.px(36), ui.px(36)));
            LinearLayout.LayoutParams nl = LibraryUi.wrap();
            nl.leftMargin = ui.px(10);
            pill.addView(ui.line(me.name, 18, LibraryUi.TEXT, false), nl);
            LinearLayout.LayoutParams pl = LibraryUi.wrap();
            pl.leftMargin = ui.px(16);
            line.addView(pill, pl);
            card.addView(line, top(LibraryUi.wrap(), 22));
        }
        return card;
    }

    /** The choice as it stands, at one size (not a control). */
    private View shown(float size) {
        View v = new View(this);
        FaceArt.Pic p = new FaceArt.Pic(pick, colour, initial);
        v.setBackground(p);
        pics.put(v, new FaceArt.Pic[]{p});
        previews.add(v);
        return v;
    }

    // ---- choosing ------------------------------------------------------------------------------------------

    private void choose(String c) { pick = c; mark(); }

    private void colour(int c) { colour = c; mark(); }

    private void style(boolean toPlain) { plain = toPlain; styled(); mark(); }

    /** Any picture on any colour (never the letter: that is no surprise); the focus on it, in the open group when it is there (All: always), else in its own. */
    private void surprise() {
        List<String> all = new ArrayList<>();
        all.addAll(groups.get(0).choices);
        all.removeAll(java.util.Collections.singleton(FaceArt.INITIAL));
        all.remove(pick);
        pick = all.get(dice.nextInt(all.size()));
        int[] cs = FaceArt.colours();
        int was = colour;
        while (colour == was) colour = cs[dice.nextInt(cs.length)];
        int g = groups.get(group).choices.contains(pick) ? group : groupOf(pick);
        if (g == group) { mark(); for (View v : tiles) if (pick.equals(v.getTag())) v.requestFocus(); }
        else show(g, true);
    }

    /** Every tile, swatch and preview as the choice stands now. */
    private void mark() {
        for (View v : tiles) {
            for (FaceArt.Pic p : pics.get(v)) { p.colour = colour; p.plain = plain; p.chosen = pick.equals(p.pick); }
            v.invalidate();
        }
        for (View v : swatches) {
            for (FaceArt.Pic p : pics.get(v)) p.chosen = p.colour == colour;
            v.invalidate();
        }
        for (View v : previews) {
            for (FaceArt.Pic p : pics.get(v)) { p.pick = pick; p.colour = colour; p.plain = plain; }
            v.invalidate();
        }
    }

    @Override
    protected boolean keys(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getAction() == KeyEvent.ACTION_UP && !saving) surprise();
            return true;
        }
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1) {
            if (e.getAction() == KeyEvent.ACTION_UP) show(group + (k == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1), true);
            return true;
        }
        return super.keys(e);
    }

    // ---- saving --------------------------------------------------------------------------------------------

    private void save() {
        if (saving) return;
        saving = true;
        save.setText("Saving");
        final String base = Library.base(server), name = me.name, choice = colour + "|" + pick + (plain ? "|plain" : "");
        final byte[] png = FaceArt.png(pick, colour, initial, plain);
        final android.content.Context app = getApplicationContext();
        Work.NET.execute(() -> {
            Presence.me(base);
            final int id = Presence.myId();
            final RommApi.Reply r = id <= 0 ? null
                    : RommApi.putBytes(base + "/api/users/" + id, "avatar", "avatar.png", "image/png", png, 30_000);
            DebugLog.add(app, DebugLog.EVENT, "profile picture: " + (r == null ? "not sent (who you are isn't known)" : r.ok() ? "saved" : "not saved (" + r.code + ")"));
            if (r != null && r.ok()) {
                Prefs.file(app, Prefs.MAIN).edit().putString(CHOICE, choice).apply();
                Faces.learn(base, name, id, true, System.currentTimeMillis());
                Hangout.pictureChanged();
            }
            runOnUiThread(() -> {
                saving = false;
                if (r != null && r.ok()) {
                    Toasts.show(app, "Picture saved  ·  It shows on RomM too", Toasts.OK);
                    if (Ui.alive(this)) finish();
                    return;
                }
                if (!Ui.alive(this)) return;
                save.setText("Save");
                Toasts.show(this, said(r), Toasts.WARN);
            });
        });
    }

    /** Why the picture was not saved, and that the old one stays. */
    static String said(RommApi.Reply r) {
        String why = r == null || r.code == 0 ? "RomM didn't answer"
                : r.signedOut() ? "RomM wants you to sign in again"
                : r.forbidden() ? "This sign-in may not change your account"
                : "RomM didn't take the picture (" + r.code + ")";
        return why + "  ·  Your picture stays as it was";
    }
}
