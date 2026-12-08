package com.yosemite.arcade;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Every collection of one kind (RomM's automatic collections: play modes, franchises, genres, series,
 * developers, publishers, companies) as a grid of banners, biggest first or A-Z, with a letter slider
 * (board CollectionsAll). A banner opens its games.
 */
public class CollectionsActivity extends TvActivity {

    private static final String X_TYPE = "type", X_TITLE = "title";
    private static final int COLS = 4;
    private static final float HEAD_H = 300, BW = 414, BH = 210, ROW = 250;
    private static final String[] SORTS = {"Biggest first", "A–Z"};

    static Intent of(Context c, String type, String title) {
        return new Intent(c, CollectionsActivity.class).putExtra(X_TYPE, type).putExtra(X_TITLE, title);
    }

    private Store store;
    private LibraryUi ui;
    private BrowseUi bu;
    private String type, title, kind;
    private final List<JSONObject> all = new ArrayList<>(), shown = new ArrayList<>();
    private boolean az, loaded;
    private GridView grid;
    private Adapter adapter;
    private TextView titleV, empty;
    private LinearLayout sortSeg, head;
    private View controlsV;
    private BrowseUi.Slider slider;
    private int bw, bh; // a banner now, in px: the board's 414 x 210, or upright as wide as the grid's lines make it (2:1)

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        bu = new BrowseUi(this, ui);
        type = getIntent().getStringExtra(X_TYPE);
        title = getIntent().getStringExtra(X_TITLE);
        kind = kindName(type, title);
        int in = ui.inset();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        FrameLayout content = new FrameLayout(this);
        content.setClipChildren(false);

        // header: eyebrow, "All franchises · 1,143", Sort + the note (scrolls away with the first row)
        head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.BOTTOM);
        head.setBackgroundColor(LibraryUi.BG);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.setPadding(ui.px(96), 0, ui.px(96), ui.px(30) - in);
        eyebrowV = ui.eyebrow("Collections · " + kind);
        head.addView(eyebrowV);
        titleV = ui.line("", 56, LibraryUi.TEXT, true);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(10);
        head.addView(titleV, tl);
        LinearLayout controls = wideControls(in);
        controlsV = controls;
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = ui.px(24) - in;
        head.addView(controls, cl);
        content.addView(head, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(HEAD_H), Gravity.TOP));

        bw = ui.px(BW);
        bh = ui.px(BH);
        // by finger the grid counts its columns from its width (upright: two); the TV's is fixed
        grid = Device.touch(this) ? new BrowseUi.AutoGrid(this, ui.px(BW) + 2 * in, 0) : new GridView(this);
        grid.setId(View.generateViewId());
        grid.setNumColumns(COLS);
        grid.setColumnWidth(ui.px(BW) + 2 * in);
        grid.setStretchMode(GridView.STRETCH_SPACING);
        grid.setVerticalSpacing(ui.px(ROW - BH) - 2 * in);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setDrawSelectorOnTop(false);
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setPadding(0, ui.px(HEAD_H) - in, 0, ui.px(40)); // banners' top at 300 (cells carry the ring's room)
        adapter = new Adapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> open(shown.get(pos)));
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            View last;
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (last != null) adapter.mark(last, false);
                if (grid.hasFocus()) adapter.mark(v, true);
                last = v;
                markLetter(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        grid.setOnFocusChangeListener((v, has) -> { View s = grid.getSelectedView(); if (s != null) adapter.mark(s, has); });
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(ui.px(1728) + 2 * in, ViewGroup.LayoutParams.MATCH_PARENT);
        gl.leftMargin = ui.px(96) - in;
        content.addView(grid, gl);

        slider = bu.new Slider();
        FrameLayout.LayoutParams sl = slider.params();
        sl.topMargin = ui.px(HEAD_H) - in;
        slider.pick = this::jumpToLetter;
        slider.done = () -> grid.requestFocus();
        slider.setVisibility(View.GONE);
        content.addView(slider, sl);

        empty = ui.text("", 22, LibraryUi.MUTED, 400);
        empty.setVisibility(View.GONE);
        FrameLayout.LayoutParams el = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        el.leftMargin = ui.px(96);
        el.topMargin = ui.px(HEAD_H + 30);
        content.addView(empty, el);

        BrowseUi.follow(grid, head, slider, Device.touch(this) ? 0 : ui.px(HEAD_H), null); // (by finger: the header's own height)
        // Down from the header lands in the grid (it lies under the header, so Android's own search misses it)
        for (int i = 0; i < sortSeg.getChildCount(); i++) sortSeg.getChildAt(i).setNextFocusDownId(grid.getId());

        ui.mountHints(root, content, "OK", "Open", "Back", "Collections");
        showTitle();
        View start = sortSeg.getChildAt(0); // the board starts on the sort
        if (start != null) start.requestFocus();
        if (Device.touch(this)) { // the header's height decides where the grid starts (upright it wraps)
            head.addOnLayoutChangeListener((v, l, t, r, bo, ol, ot, or, ob) -> { if (bo - t != ob - ot) placeUnderHeader(bo - t); });
            if (Look.narrow(this)) arrange(true);
        }
        load();
    }

    /** On a phone the banners turn: upright, two to a line under a smaller header. */
    @Override
    public boolean turns() { return true; }

    @Override
    int underTab() { return 2; }

    /** The phone turned: the header and the grid re-arrange, the same banner kept in view; nothing is loaded again. */
    @Override
    protected void onResize(int form, boolean newForm) {
        final int pos = grid.getFirstVisiblePosition();
        if (newForm) arrange(form == Device.NARROW);
        grid.post(() -> { if (pos > 0 && pos < adapter.getCount()) grid.setSelection(pos); });
    }

    /** Sort with both orders showing, and the note about the letters (on a TV, and a phone held sideways). */
    private LinearLayout wideControls(int in) {
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        sortSeg = ui.seg(SORTS, az ? 1 : 0, LibraryUi.SEG_BOX, this::sortPicked);
        controls.addView(ui.labelBox(Icons.I.SORT, "Sort", sortSeg));
        TextView note = ui.text("The letters on the right jump; nothing is hidden.", 20, LibraryUi.MUTED, 400);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.leftMargin = ui.px(24) - in;
        controls.addView(note, nl);
        return controls;
    }

    /** Upright on a phone: Sort as a chip that opens its list (the letter slider explains itself by finger). */
    private View narrowControls(int in) {
        sortSeg = null;
        LibraryUi.FlowRow row = new LibraryUi.FlowRow(this, ui.px(12) - 2 * in, ui.px(12) - 2 * in);
        row.addView(ui.choice(Icons.I.SORT, "Sort", SORTS, az ? 1 : 0, LibraryUi.SEG_BOX, this::sortPicked));
        return row;
    }

    private void sortPicked(int i) {
        az = i == 1;
        sort();
    }

    /**
     * The header and grid for the way the phone is held (touch only): upright, a smaller title and the Sort chip,
     * the header as tall as it needs, banners two to a line as wide as the page allows, with room for the letter
     * slider. Sideways, the TV's header and grid.
     */
    private void arrange(boolean narrow) {
        int in = ui.inset(), e = ui.px(ui.edge());
        eyebrowV.setVisibility(narrow ? View.GONE : View.VISIBLE);
        titleV.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(narrow ? 26 : 56));
        titleV.setTextColor(narrow ? LibraryUi.MUTED : LibraryUi.TEXT);
        titleV.setTypeface(narrow ? Look.font(400) : android.graphics.Typeface.DEFAULT_BOLD);
        ((LinearLayout.LayoutParams) titleV.getLayoutParams()).topMargin = narrow ? 0 : ui.px(10);
        showTitle();
        int at = head.indexOfChild(controlsV);
        ViewGroup.LayoutParams cl = controlsV.getLayoutParams();
        head.removeView(controlsV);
        controlsV = narrow ? narrowControls(in) : wideControls(in);
        head.addView(controlsV, at, cl);
        head.setPadding(e, narrow ? ui.px(8) : 0, e, ui.px(30) - in);
        FrameLayout.LayoutParams hl = (FrameLayout.LayoutParams) head.getLayoutParams();
        hl.height = narrow ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(HEAD_H);
        head.setLayoutParams(hl);
        // upright the banners are cards (Device.CARD) that fill the line, two on a phone, half as tall as wide;
        // sideways they keep their size and the gaps grow
        grid.setStretchMode(narrow ? GridView.STRETCH_COLUMN_WIDTH : GridView.STRETCH_SPACING);
        grid.setVerticalSpacing(ui.px(narrow ? Device.CARD[1] : ROW - BH) - 2 * in);
        if (grid instanceof BrowseUi.AutoGrid) {
            BrowseUi.AutoGrid ag = (BrowseUi.AutoGrid) grid;
            if (narrow) ag.fill(Device.CARD, in, w -> { bw = w; bh = Math.round(w / 2f); adapter.notifyDataSetChanged(); });
            else {
                ag.fill(null, 0, null);
                bw = ui.px(BW);
                bh = ui.px(BH);
                adapter.notifyDataSetChanged();
            }
        }
        FrameLayout.LayoutParams gl = (FrameLayout.LayoutParams) grid.getLayoutParams();
        gl.width = narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(1728) + 2 * in;
        gl.leftMargin = e - in;
        gl.rightMargin = narrow ? ui.px(36 + 52 + 12) : 0; // upright: room for the letter slider at the right
        grid.setLayoutParams(gl);
        slider.hand(narrow);
        if (sortSeg != null) for (int i = 0; i < sortSeg.getChildCount(); i++) sortSeg.getChildAt(i).setNextFocusDownId(grid.getId());
    }

    /** By finger: the first row, the letter slider and the empty note start under the header, however tall it is. */
    private void placeUnderHeader(int headH) {
        int in = ui.inset();
        boolean moved = grid.getPaddingTop() != headH - in;
        grid.setPadding(0, headH - in, 0, ui.px(40));
        // a grid keeps its first row where it was drawn: at the top of the list it starts under the new header again
        // (a turn, a header that grew), or the header would sit shifted over it
        if (moved && grid.getFirstVisiblePosition() == 0 && grid.getChildCount() > 0) grid.post(() -> grid.setSelection(0));
        FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) slider.getLayoutParams();
        if (sl.topMargin != headH - in) { sl.topMargin = headH - in; slider.setLayoutParams(sl); }
        FrameLayout.LayoutParams el = (FrameLayout.LayoutParams) empty.getLayoutParams();
        if (el.topMargin != headH + ui.px(30)) { el.topMargin = headH + ui.px(30); el.leftMargin = ui.px(ui.edge()); empty.setLayoutParams(el); }
    }

    /** "franchises", "play modes", ... for the eyebrow and the title. */
    private static String kindName(String type, String title) {
        if (type != null) switch (type) {
            case "mode": return "game modes"; // gaps.md: "Play together" (play modes) is now "Game modes"
            case "franchise": return "franchises";
            case "genre": return "genres";
            case "collection": return "series";
            case "developer": return "developers";
            case "publisher": return "publishers";
            case "company": return "companies";
            default: break;
        }
        return title == null ? "collections" : title.toLowerCase(Locale.US);
    }

    private View eyebrowV;

    /** Upright on a phone the Back bar carries the list's name ("All series"); the header keeps the count. */
    @Override
    String backTitle() { return "All " + kind; }

    private void showTitle() {
        String n = loaded ? String.format(Locale.US, "%,d", all.size()) : null;
        if (Look.narrow(this)) {
            titleV.setText(n == null ? "" : n + " " + kind);
            titleV.setVisibility(View.VISIBLE); // the line keeps its room while loading, so the header never grows over the first row
            return;
        }
        titleV.setVisibility(View.VISIBLE);
        titleV.setText(bu.titleLine("All " + kind, n, null));
    }

    private void load() {
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            JSONArray a = b == null ? null : Library.array(b + "/api/collections/virtual?type=" + Library.enc(type) + "&limit=10000");
            List<JSONObject> got = new ArrayList<>();
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || o.optInt("rom_count") <= 0) continue;
                if ("mode".equals(type) && o.optString("name").toLowerCase(Locale.US).startsWith("single")) continue;
                got.add(o);
            }
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (a == null) {
                    empty.setText("Couldn't load these from your server");
                    empty.setVisibility(View.VISIBLE);
                    return;
                }
                all.clear();
                all.addAll(got);
                loaded = true;
                showTitle();
                empty.setText("Nothing here yet.");
                empty.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
                sort();
            });
        });
    }

    private void sort() {
        shown.clear();
        shown.addAll(all);
        if (az) Collections.sort(shown, (x, y) -> x.optString("name").compareToIgnoreCase(y.optString("name")));
        else Collections.sort(shown, (x, y) -> y.optInt("rom_count") - x.optInt("rom_count"));
        adapter.notifyDataSetChanged();
        if (!shown.isEmpty()) grid.setSelection(0);
        buildLetters();
    }

    private void open(JSONObject o) {
        int n = o.optInt("rom_count");
        startActivity(GamesActivity.all(this, o.optString("name"), LibraryUi.games(n),
                "virtual_collection_id=" + Library.enc(o.optString("id")), "name"));
    }

    // ---- letters: jump to the first collection of a letter in the order shown ----------------------------

    private final int[] letterAt = new int[BrowseUi.LETTERS.length()];

    private void buildLetters() {
        java.util.Arrays.fill(letterAt, -1);
        boolean[] have = new boolean[letterAt.length];
        boolean any = false;
        for (int i = 0; i < shown.size(); i++) {
            int l = BrowseUi.letterOf(shown.get(i).optString("name"));
            if (letterAt[l] < 0) { letterAt[l] = i; have[l] = true; any = true; }
        }
        slider.setHave(have);
        slider.setVisibility(any ? View.VISIBLE : View.GONE); // the board always shows it
        markLetter(Math.max(0, grid.getSelectedItemPosition()));
    }

    private void jumpToLetter(int letter) {
        int pos = letterAt[letter];
        if (pos >= 0) grid.setSelection(pos);
    }

    private void markLetter(int pos) {
        if (slider.getVisibility() != View.VISIBLE || pos < 0 || pos >= shown.size()) return;
        slider.show(BrowseUi.letterOf(shown.get(pos).optString("name")));
    }

    // ---- banners -------------------------------------------------------------------------------------

    /**
     * A collection's covers as RomM lists them (path_covers_large, else path_covers_small), each picture once, at
     * most `max`. RomM's list can name one picture several times (seen on developer banners and the Favorites
     * tile). Used by these banners and by the library's collection tiles.
     */
    static List<String> distinctCovers(JSONObject o, int max) {
        JSONArray a = o == null ? null : o.optJSONArray("path_covers_large");
        if (a == null || a.length() == 0) a = o == null ? null : o.optJSONArray("path_covers_small");
        List<String> paths = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) paths.add(a.isNull(i) ? null : a.optString(i, ""));
        return distinctCovers(paths, max);
    }

    /**
     * The same for a plain list: empty and "null" entries skipped, a path counted once whatever its "?..." part
     * (the same file with another ?ts= is the same picture), the first of each kept in order, at most `max`.
     */
    static List<String> distinctCovers(List<String> paths, int max) {
        List<String> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String p : paths) {
            if (out.size() >= max) break;
            if (p == null || p.isEmpty() || "null".equals(p)) continue;
            int q = p.indexOf('?');
            if (seen.add(q < 0 ? p : p.substring(0, q))) out.add(p);
        }
        return out;
    }

    /**
     * The library's collection mosaic for n distinct covers (2 to 4): its columns, left to right, each the cover
     * indexes from top to bottom. Four make 2x2, three one tall beside two stacked, two halves: each cover once.
     */
    static int[][] mosaic(int n) {
        if (n >= 4) return new int[][]{{0, 2}, {1, 3}};
        if (n == 3) return new int[][]{{0}, {1, 2}};
        return new int[][]{{0}, {1}};
    }

    /** Covers on a banner: {right, top, rotation} in design px (back to front). */
    private static final float[][] FAN = {{-14, 22, 10}, {62, 10, 3}, {136, 30, -6}};

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View convert, ViewGroup parent) {
            int in = ui.inset();
            // a cell of another size (the phone turned) is not used again
            if (convert != null && (convert.getLayoutParams().width != bw + 2 * in || convert.getLayoutParams().height != bh + 2 * in)) convert = null;
            if (convert == null) convert = newCell();
            Object[] c = (Object[]) convert.getTag();
            JSONObject o = shown.get(pos);
            String name = o.optString("name");
            int h = BrowseUi.nameHue(name);
            ((View) c[4]).setBackground(banner(h));
            ((TextView) c[1]).setText(name);
            ((TextView) c[2]).setText(LibraryUi.games(o.optInt("rom_count")));
            List<String> p = distinctCovers(o, 3);
            ImageView[] covers = (ImageView[]) c[0];
            int n = p.size();
            for (int i = 0; i < 3; i++) {
                // fewer than three: the front ones first
                int j = i - (3 - n);
                if (j < 0) { covers[i].setVisibility(View.INVISIBLE); covers[i].setImageDrawable(null); covers[i].setTag(null); continue; }
                covers[i].setVisibility(View.VISIBLE);
                covers[i].setBackground(BrowseUi.grad(h, ui.px(10)));
                Library.cover(CollectionsActivity.this, covers[i], p.get(j), ui.px(92 * fan()), ui.px(128 * fan()));
            }
            mark(convert, grid.hasFocus() && grid.getSelectedItemPosition() == pos);
            return convert;
        }

        private GradientDrawable banner(int h) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{BrowseUi.hsl(h, 55, 30), BrowseUi.hsl((h + 120) % 360, 60, 18)});
            g.setCornerRadius(ui.px(20));
            return g;
        }

        /** Upright: a banner of another size than the board's. */
        private boolean small() { return bw != ui.px(BW) || bh != ui.px(BH); }

        /** The covers' size and places on a banner, from its height: 1 for the board's banner. */
        private float fan() { return small() ? bh / (float) ui.px(BH) : 1f; }

        private View newCell() {
            int in = ui.inset();
            float f = fan();
            boolean small = small(); // upright: its name on up to two lines
            FrameLayout t = new FrameLayout(CollectionsActivity.this);
            t.setClipToOutline(true);
            t.setOutlineProvider(ui.outline(20));
            ImageView[] covers = new ImageView[3];
            for (int i = 0; i < 3; i++) {
                ImageView iv = new ImageView(CollectionsActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setClipToOutline(true);
                iv.setOutlineProvider(ui.outline(10));
                iv.setAlpha(.85f);
                iv.setElevation(ui.px(2 + 2 * i));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ui.px(92 * f), ui.px(128 * f), Gravity.TOP | Gravity.END);
                lp.rightMargin = ui.px(FAN[i][0] * f);
                lp.topMargin = ui.px(FAN[i][1] * f);
                iv.setRotation(FAN[i][2]);
                t.addView(iv, lp);
                covers[i] = iv;
            }
            View shade = new View(CollectionsActivity.this);
            // the board's shade over the whole banner: .92 at the left, .55 at 55%, .05 at the right
            shade.setBackground(BrowseUi.linear(90, new int[]{BrowseUi.shade(.92f), BrowseUi.shade(.55f), BrowseUi.shade(.05f)},
                    new float[]{0, .55f, 1}));
            shade.setElevation(ui.px(9));
            t.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout lines = new LinearLayout(CollectionsActivity.this);
            lines.setOrientation(LinearLayout.VERTICAL);
            lines.setElevation(ui.px(10));
            TextView name = ui.text("", small ? 26 : 32, LibraryUi.TEXT, 800);
            if (small) name.setMaxLines(2);
            else name.setSingleLine(true); // one line across the covers, as on the board
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setLetterSpacing(-.01f);
            name.setIncludeFontPadding(false);
            name.setMaxWidth(small ? bw - ui.px(48) : ui.px(BW - 48));
            lines.addView(name, LibraryUi.wrap());
            TextView n = ui.text("", 18, 0xFFCDC8D4, 400);
            LinearLayout.LayoutParams cnl = LibraryUi.wrap();
            cnl.topMargin = ui.px(6);
            lines.addView(n, cnl);
            FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            ll.setMargins(ui.px(small ? 18 : 24), 0, ui.px(small ? 18 : 24), ui.px(small ? 14 : 20));
            t.addView(lines, ll);
            // the ring sits outside the banner (as on the game grids): the banner clips to its rounded corners,
            // so both go in an unclipped cell with the ring's room around the banner
            FrameLayout cell = new FrameLayout(CollectionsActivity.this);
            cell.setClipChildren(false);
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            bl.setMargins(in, in, in, in);
            cell.addView(t, bl);
            View ring = new View(CollectionsActivity.this);
            ring.setBackground(ui.ringShape(20));
            ring.setElevation(ui.px(11));
            ring.setVisibility(View.INVISIBLE);
            cell.addView(ring, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            cell.setLayoutParams(new AbsListView.LayoutParams(bw + 2 * in, bh + 2 * in));
            cell.setTag(new Object[]{covers, name, n, ring, t});
            return cell;
        }

        void mark(View v, boolean on) {
            if (v == null || !(v.getTag() instanceof Object[])) return;
            Object[] c = (Object[]) v.getTag();
            ((View) c[3]).setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            float s = on ? Look.FOCUS_SCALE : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(Look.FOCUS_MS).setInterpolator(Look.EASE).start();
        }
    }
}
