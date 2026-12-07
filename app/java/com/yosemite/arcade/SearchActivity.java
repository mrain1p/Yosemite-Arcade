package com.yosemite.arcade;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Search the library (board "Search"): a small on-screen keyboard for the remote or a controller (a real keyboard
 * types too), voice search from the mic in the field, recent searches, a Console control with a count per console
 * for the typed text, Filters (Playable here is on by default), and six columns of results that page in as you
 * scroll (RomM's own relevance order). OK on a result opens its game page, Y makes it a favorite, X or a long OK is its
 * quick menu.
 */
public class SearchActivity extends TvActivity {

    private static final int REQ_VOICE = 7;
    private static final int PAGE = 60; // results per request: ten rows of six
    private static final int COLS = 6;
    private static final float CW = 181, CH = 254; // a result's cover (board .sres)
    private int cw, ch; // a result's cover now, in px: the board's, or upright as wide as the grid's lines make it

    private Store store;
    private LibraryUi ui;
    private View topBar;
    private LibraryUi.TopBar bar; // the top bar, and on a phone its upright row and bottom tabs
    // by finger (a phone or tablet, either way up): the phone's own keyboard types into a real field
    private android.widget.EditText edit;
    private boolean settingText;  // the field is being set from here (not typed): no search follows
    private LinearLayout left, right, heading, recentBox;
    private View fieldView;
    private TextView consoleChip; // upright: the Console control as one chip that opens the list
    private final Handler main = new Handler(Looper.getMainLooper());
    private final StringBuilder query = new StringBuilder();
    private TextView fieldText, title, hint, body;
    private LinearLayout recent, controls;
    private TextView filtersCount;
    private View mic, firstKey;
    // the on-screen keyboard's 36 character keys: letters and digits, or punctuation and accented letters
    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final String SYMBOLS = "':-&.,!?/+()#$%*\";=_@~[]éèàüöñçôîßøå";
    private final TextView[] charKeys = new TextView[36];
    private boolean symbols;
    private GridView grid;
    private ResultAdapter adapter;

    private final SearchFilters filters = new SearchFilters();
    /** The console picked in the Console control (RomM id), 0 = All. */
    private int consoleId;
    /** Consoles holding matches for the typed text, biggest count first. */
    private final List<ConsoleCount> consoles = new ArrayList<>();
    private int allTotal = -1;

    private final List<Library.Game> results = new ArrayList<>();
    private final Set<Integer> covered = new HashSet<>(); // ids shown (and their other versions)
    private int total, fetched;
    private boolean loading, wholeList, unreachable;
    private String shownQuery = "";
    private volatile int textGen, resGen;
    /** The Console control as shown: its options' console ids (0 = All) and the control itself. */
    private final List<Integer> segIds = new ArrayList<>();
    private LinearLayout seg;
    /**
     * When the last search needed the word-by-word fallback (RomM found nothing for the whole text): every match,
     * all consoles. Picking a console then filters this list here; RomM would find nothing for the text again.
     */
    private List<Library.Game> fallbackAll;
    /** Counting per console: its own thread, so slow counts never hold up the next search or the library's rows. */
    private static final java.util.concurrent.ExecutorService COUNTS = java.util.concurrent.Executors.newSingleThreadExecutor();

    private static final class ConsoleCount {
        String slug, name;
        int id, count;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        ui.showConsole = UiPrefs.coverConsole(this);
        build();
        // RomM's genres / regions / player counts and the console ids, ready before they're needed
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String base = Library.base(s);
            SearchFilters.platforms(base);
            SearchFilters.loadValues(base);
            if (base != null) Library.streamed(base);
            runOnUiThread(() -> { if (!isFinishing() && query.length() == 0) showEmpty(); });
        });
    }

    /** On a phone Search turns: upright it is one column (the field, Console and Filters, the results) over the bottom tabs. */
    @Override
    public boolean turns() { return true; }

    @Override
    int tabsHeight() { return bar != null && bar.bottomH() > 0 ? LibraryUi.TABS_N : 0; }

    /**
     * The phone turned: the same field, results and choices are moved about for the new form (nothing is built again,
     * nothing asked of the server); what is typed stays in the field and the same result stays in view.
     */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (!newForm || bar == null || edit == null) return;
        final int pos = grid.getFirstVisiblePosition();
        arrange(form == Device.NARROW);
        grid.post(() -> { if (pos > 0 && pos < adapter.getCount()) grid.setSelection(pos); });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (recent != null) showRecent();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null); // no search after the screen has closed
        textGen++;
        resGen++;
        super.onDestroy();
    }

    // ---- layout ------------------------------------------------------------------------------------

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        root.setClipChildren(false);
        setContentView(root);
        FrameLayout content = new FrameLayout(this);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        int in = ui.inset();

        // the library's own top bar, with Search as the open tab: Home / Consoles / Collections go back there
        String found = store.updateFound();
        ui.updateLabel = found.isEmpty() || Updates.compare(found, BuildInfo.VERSION) <= 0 ? null : "Update " + found;
        ui.updateClick = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "about").putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(this)));
        LibraryActivity.Data lib = LibraryActivity.lastData();
        ui.togetherCount = lib == null ? 0 : lib.playing.size();
        TextView[] tabs = new TextView[LibraryActivity.TABS.length];
        LibraryUi.Bar bar = new LibraryUi.Bar();
        bar.tabs = LibraryActivity.TABS;
        bar.open = 3;
        bar.pick = i -> { LibraryActivity.wantTab = i; finish(); };
        boolean touch = Device.touch(this);
        bar.search = touch ? this::typeNow : () -> { }; // (by finger the open Search tab puts the keyboard up)
        bar.settings = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(this)));
        if (touch) { // a phone or tablet: the upright row along the top, the tabs along the bottom (shown upright)
            this.bar = ui.bar(bar, tabs);
            topBar = this.bar.wide;
        } else topBar = ui.topBar(bar, tabs);
        content.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(150), Gravity.TOP));
        if (touch) {
            content.addView(this.bar.compact, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(LibraryUi.TOP_N), Gravity.TOP));
            content.addView(this.bar.tabs, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(LibraryUi.TABS_N), Gravity.BOTTOM));
            // the keyboard comes up when the field is tapped, not as the screen opens (the results stay in sight)
            getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        }

        // ---- left: field with the mic, keyboard, recent searches (470 wide)
        LinearLayout left = new LinearLayout(this);
        this.left = left;
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ui.px(470), ViewGroup.LayoutParams.MATCH_PARENT);
        ll.setMargins(ui.px(96), ui.px(150), 0, 0);
        content.addView(left, ll);
        left.addView(ui.eyebrow("Search your library"));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(80));
        fl.topMargin = ui.px(14);
        fieldView = field();
        left.addView(fieldView, fl);

        // keyboard: A-Z, 0-9 in rows of six (or punctuation and accented letters: the "&?é" key switches), then
        // Space, the switch, delete, Clear (not by finger: the phone's own keyboard types)
        LinearLayout row = null;
        for (int i = 0; i < LETTERS.length() && !touch; i++) {
            if (i % COLS == 0) {
                row = keyRow(left, i == 0);
            }
            final int at = i;
            TextView k = key(String.valueOf(LETTERS.charAt(i)), 70, 24, () -> type(String.valueOf(
                    Character.toLowerCase((symbols ? SYMBOLS : LETTERS).charAt(at)))));
            charKeys[i] = k;
            addKey(row, k);
            if (i < COLS && mic != null) k.setNextFocusUpId(mic.getId());
            if (firstKey == null) firstKey = k;
        }
        if (!touch) {
            row = keyRow(left, false);
            addKey(row, key("Space", 150, 20, () -> type(" ")));
            final TextView sw = key("&?é", 70, 20, null);
            ui.clickable(sw, () -> {
                symbols = !symbols;
                String set = symbols ? SYMBOLS : LETTERS;
                for (int i = 0; i < charKeys.length; i++) charKeys[i].setText(String.valueOf(set.charAt(i)));
                sw.setText(symbols ? "ABC" : "&?é");
                sw.setContentDescription(symbols ? "Letters" : "Symbols and accents");
            });
            sw.setContentDescription("Symbols and accents");
            addKey(row, sw);
            addKey(row, key("⌫", 70, 24, this::backspace));
            addKey(row, key("Clear", 150, 20, this::clear));
        }

        TextView rh = ui.eyebrow("Recent");
        LinearLayout.LayoutParams rhl = LibraryUi.wrap();
        rhl.topMargin = ui.px(26) - in;
        recent = new LinearLayout(this);
        recent.setOrientation(LinearLayout.VERTICAL);
        recent.setClipChildren(false);
        recent.setClipToPadding(false);
        LinearLayout.LayoutParams recl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        recl.topMargin = ui.px(12) - in;
        recl.leftMargin = -in;
        if (touch) { // by finger the two go together: under the field sideways, over the results upright (arrange)
            recentBox = new LinearLayout(this);
            recentBox.setOrientation(LinearLayout.VERTICAL);
            recentBox.setClipChildren(false);
            recentBox.setClipToPadding(false);
            recentBox.addView(rh, rhl);
            recentBox.addView(recent, recl);
            left.addView(recentBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            left.addView(rh, rhl);
            left.addView(recent, recl);
        }
        showRecent();

        // ---- right: Console + Filters, the title line, results (gap 50 after the keyboard column)
        LinearLayout right = new LinearLayout(this);
        this.right = right;
        right.setOrientation(LinearLayout.VERTICAL);
        right.setClipChildren(false);
        right.setClipToPadding(false);
        FrameLayout.LayoutParams rpl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rpl.setMargins(ui.px(96 + 470 + 50), ui.px(150), ui.px(96), 0);
        content.addView(right, rpl);
        // by finger the bottom tabs stay over the results: the results column ends above them (arrange), but its covers
        // aren't clipped (focus rings), so one cut by the column's end would draw over the tab icons
        if (touch) this.bar.tabs.bringToFront();
        controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(64) + 2 * in);
        cl.topMargin = -in;
        right.addView(controls, cl);
        controls.addView(new View(this)); // the Console box goes here (buildConsoles)
        controls.addView(filtersButton());
        buildConsoles();

        LinearLayout heading = new LinearLayout(this);
        this.heading = heading;
        heading.setBaselineAligned(true);
        heading.setGravity(Gravity.BOTTOM);
        title = ui.line("", 30, LibraryUi.TEXT, false);
        title.setTypeface(Look.font(700));
        title.setMaxWidth(ui.px(860));
        heading.addView(title, LibraryUi.wrap());
        hint = ui.line("", 19, LibraryUi.DIM, false);
        hint.setTypeface(Look.font(400));
        LinearLayout.LayoutParams hil = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        hil.leftMargin = ui.px(18);
        heading.addView(hint, hil);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(46));
        hl.topMargin = ui.px(30) - in;
        right.addView(heading, hl);

        body = ui.text("", 22, LibraryUi.MUTED, 400);
        Look.lineHeight(body, 1.45f);
        body.setMaxWidth(ui.px(900));
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(14 + 16); // the title line's 14 below, then the text's own 16
        right.addView(body, bl);

        // by finger the grid counts its columns from its width (three upright; a turn re-counts them)
        cw = ui.px(CW);
        ch = ui.px(CH);
        grid = touch ? new BrowseUi.AutoGrid(this, ui.px(CW), ui.px(24)) : new GridView(this);
        grid.setId(gridId);
        grid.setNextFocusRightId(gridId); // Right at a row's end stays (else Android picks the console chips above)
        grid.setNumColumns(COLS);
        grid.setColumnWidth(ui.px(CW));
        grid.setStretchMode(touch ? GridView.STRETCH_SPACING : GridView.NO_STRETCH); // (by finger: spare room between the columns)
        grid.setHorizontalSpacing(ui.px(24));
        grid.setVerticalSpacing(ui.px(24));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setPadding(ui.px(10), ui.px(16), ui.px(10), ui.px(120));
        // by finger a fling leaves half rows above the grid: cut them at its top, not over the title and the pills
        if (Device.touch(this)) grid.setClipBounds(new android.graphics.Rect(-100_000, 0, 100_000, 100_000));
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        adapter = new ResultAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> { if (pos < results.size()) open(results.get(pos)); });
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            if (pos < results.size()) QuickActions.show(this, store, results.get(pos), null, hearts(v));
            return true;
        });
        grid.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            View last;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (last != null && last != v) adapter.mark(last, false);
                if (grid.hasFocus()) adapter.mark(v, true);
                last = v;
                if (pos >= results.size() - 2 * cols()) loadMore();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        grid.setOnFocusChangeListener((v, has) -> { View s = grid.getSelectedView(); if (s != null) adapter.mark(s, has); });
        // by finger nothing is selected: the next page loads as the list is scrolled near its end
        grid.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView v, int state) { }
            @Override public void onScroll(android.widget.AbsListView v, int first, int visible, int count) {
                if (v.isInTouchMode() && count > 0 && first + visible >= count - 2 * cols()) loadMore();
            }
        });
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ui.px(COLS * CW + (COLS - 1) * 24 + 20), 0, 1);
        gl.topMargin = ui.px(14 + 6 - 16);
        gl.leftMargin = -ui.px(10);
        right.addView(grid, gl);

        ui.mountHints(root, content, "OK", "Type / open", "X", "Delete", "Keyboard", "Types straight in", "LB RB", "Tabs", "Back", "Library");
        if (touch) arrange(Look.narrow(this));
        showQuery();
        showEmpty();
        if (firstKey != null) firstKey.requestFocus();
    }

    /** The grid's columns now (six on a TV; by finger as many as fit). */
    private int cols() { return Device.touch(this) ? Math.max(1, grid.getNumColumns()) : COLS; }

    /**
     * By finger, the page for the way the phone is held (built once; a turn only moves things): upright, one column
     * under the short top row (the field across the page, Console and Filters as two chips, the title over its hint,
     * the recent searches while nothing is typed, then the results) over the bottom tabs; sideways, the TV's two
     * columns with the field and the recent searches on the left (no on-screen keys).
     */
    private void arrange(boolean narrow) {
        int in = ui.inset(), e = ui.px(ui.edge());
        bar.setForm(narrow ? Device.NARROW : Device.WIDE);
        // the field: at the top of the one column, or in the left one under its eyebrow
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(narrow ? Look.TAP_N : 80));
        if (!narrow) fl.topMargin = ui.px(14);
        move(fieldView, narrow ? right : left, narrow ? 0 : 1, fl);
        left.setVisibility(narrow ? View.GONE : View.VISIBLE);
        FrameLayout.LayoutParams rpl = (FrameLayout.LayoutParams) right.getLayoutParams();
        if (narrow) rpl.setMargins(e, ui.px(LibraryUi.TOP_N + 8), e, ui.px(LibraryUi.TABS_N));
        else rpl.setMargins(ui.px(96 + 470 + 50), ui.px(150), ui.px(96), 0);
        right.setLayoutParams(rpl);
        LinearLayout.LayoutParams cl = (LinearLayout.LayoutParams) controls.getLayoutParams();
        cl.topMargin = narrow ? ui.px(16) - in : -in;
        cl.leftMargin = narrow ? -in : 0;
        controls.setLayoutParams(cl);
        // the title over its hint (both wrap), or side by side
        heading.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        heading.setGravity(narrow ? Gravity.START : Gravity.BOTTOM);
        LinearLayout.LayoutParams hl = (LinearLayout.LayoutParams) heading.getLayoutParams();
        hl.height = narrow ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(46);
        heading.setLayoutParams(hl);
        title.setSingleLine(!narrow);
        if (narrow) title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setMaxWidth(narrow ? Integer.MAX_VALUE : ui.px(860));
        LinearLayout.LayoutParams hil = (LinearLayout.LayoutParams) hint.getLayoutParams();
        hil.width = narrow ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
        hil.weight = narrow ? 0 : 1;
        hil.leftMargin = narrow ? 0 : ui.px(18);
        hil.topMargin = narrow ? ui.px(6) : 0;
        hint.setLayoutParams(hil);
        // the recent searches: over the results upright, under the field sideways
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (narrow) move(recentBox, right, right.indexOfChild(grid) >= 0 ? right.indexOfChild(grid) : right.getChildCount(), rl);
        else move(recentBox, left, left.getChildCount(), rl);
        // the results: across the page upright (the grid keeps its 10 px of room each side), the TV's six sideways
        LinearLayout.LayoutParams gl = (LinearLayout.LayoutParams) grid.getLayoutParams();
        gl.width = narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(COLS * CW + (COLS - 1) * 24 + 20);
        gl.rightMargin = narrow ? -ui.px(10) : 0;
        grid.setLayoutParams(gl);
        // upright the covers fill the lines, three on a phone (Device.COVER), as the games grids do; sideways the board's
        if (grid instanceof BrowseUi.AutoGrid) {
            BrowseUi.AutoGrid ag = (BrowseUi.AutoGrid) grid;
            if (narrow) ag.fill(Device.COVER, 0, w -> { cw = w; ch = Math.round(w * CH / CW); adapter.notifyDataSetChanged(); });
            else {
                ag.fill(null, 0, null);
                grid.setStretchMode(GridView.STRETCH_SPACING);
                cw = ui.px(CW);
                ch = ui.px(CH);
                adapter.notifyDataSetChanged();
            }
        }
        showRecent();
        showRecentSpot();
        // the Console control for this form (a box of choices, or one chip)
        segIds.clear();
        seg = null;
        buildConsoles();
    }

    /** Moves v (built once) into parent at index, with lp: nothing about it is built again (typed text stays). */
    private static void move(View v, ViewGroup parent, int index, ViewGroup.LayoutParams lp) {
        ViewGroup was = (ViewGroup) v.getParent();
        if (was == parent) { v.setLayoutParams(lp); return; }
        if (was != null) was.removeView(v);
        parent.addView(v, Math.min(index, parent.getChildCount()), lp);
    }

    /** Upright, the recent searches show over the (empty) results while nothing is typed. */
    private void showRecentSpot() {
        if (recentBox == null) return;
        boolean over = recentBox.getParent() == right;
        recentBox.setVisibility(!over || query.toString().trim().isEmpty() ? View.VISIBLE : View.GONE);
    }

    /**
     * Upright: the Console control as one chip, "Console  SNES 42 ▾", that opens every console with matches (with its
     * count) as a list. Drawn again in place as counts arrive.
     */
    private void narrowConsoles() {
        int in = ui.inset();
        if (consoleChip == null || controls.indexOfChild(consoleChip) != 0) {
            consoleChip = ui.chipI(Icons.I.PAD, "", LibraryUi.C_52, this::pickConsoleSheet);
            consoleChip.setEllipsize(TextUtils.TruncateAt.END);
            consoleChip.setMaxWidth(ui.px(Math.round(Look.dw(this)) - 2 * ui.edge() - 260) + 2 * in); // Filters beside it
            controls.addView(consoleChip, 0);
            controls.removeViewAt(1);
            seg = null;
            segIds.clear();
        }
        String name = "All";
        int n = shownQuery.isEmpty() ? -1 : allTotal;
        boolean found = false;
        for (ConsoleCount c : consoles) if (c.id == consoleId) { name = c.name; n = c.count; found = true; }
        if (!found) consoleId = 0; // (that console has no matches now: All, as the box of choices does)
        ui.chipLabel(consoleChip, "Console", name + (n >= 0 ? " " + String.format(java.util.Locale.getDefault(), "%,d", n) : "") + "  ▾");
    }

    /** The Console chip: All and every console with matches, each with its count; picking one narrows the results. */
    private void pickConsoleSheet() {
        final List<ConsoleCount> list = new ArrayList<>(consoles);
        CharSequence[] items = new CharSequence[list.size() + 1];
        CharSequence[] notes = new CharSequence[list.size() + 1];
        items[0] = "All";
        notes[0] = !shownQuery.isEmpty() && allTotal >= 0 ? String.format(java.util.Locale.getDefault(), "%,d", allTotal) : null;
        for (int i = 0; i < list.size(); i++) {
            items[i + 1] = list.get(i).name;
            int n = list.get(i).count;
            notes[i + 1] = n >= 0 ? String.format(java.util.Locale.getDefault(), "%,d", n) : null;
        }
        new Dlg.Builder(this, "Console")
                .setItems(items, (d, i) -> {
                    if (i < 0 || i > list.size()) return;
                    pickConsole(i == 0 ? 0 : list.get(i - 1).id);
                    narrowConsoles();
                })
                .setItemNotes(notes)
                .show();
    }

    /** The search field (.sfield): magnifier, what you typed (or "Game name"), the caret, the mic button. */
    private View field() {
        int in = ui.inset();
        LinearLayout f = new LinearLayout(this);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setClipChildren(false);
        f.setClipToPadding(false);
        f.setBackground(Look.fieldDrawable(this));
        f.setPadding(ui.px(24), 0, ui.px(8) - in, 0);
        f.addView(ui.iconView(Icons.I.SEARCH, LibraryUi.TEXT, 28), new LinearLayout.LayoutParams(ui.px(28), ui.px(28)));
        if (Device.touch(this)) typedField(f); else typedOnKeys(f);
        boolean voice = voiceIntent() != null;
        if (voice) {
            ImageView m = new ImageView(this);
            m.setId(View.generateViewId());
            m.setImageDrawable(Icons.draw(Icons.I.MIC, LibraryUi.TEXT, ui.px(26)));
            // the icon has no size of its own: padding keeps it at the board's 26 px inside the 62 px circle
            m.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = (ui.px(62) + 2 * in - ui.px(26)) / 2;
            m.setPadding(pad, pad, pad, pad);
            m.setBackground(Look.control(this, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
            Look.noShadow(m);
            ui.clickable(m, this::voice);
            ui.lift(m);
            m.setContentDescription("Voice search");
            f.addView(m, new LinearLayout.LayoutParams(ui.px(62) + 2 * in, ui.px(62) + 2 * in));
            mic = m;
        }
        return f;
    }

    /**
     * By finger: a real text field the phone's own keyboard types into (paste, its own voice key and all), styled as
     * the TV's. Each change searches after the same short wait the on-screen keys use; the keyboard's Search key at once.
     */
    private void typedField(LinearLayout f) {
        final android.widget.EditText e = new android.widget.EditText(this);
        e.setBackground(null);
        e.setPadding(0, 0, 0, 0);
        e.setSingleLine(true);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(30));
        e.setTypeface(Look.font(400));
        e.setIncludeFontPadding(false);
        e.setTextColor(LibraryUi.TEXT);
        e.setHint("Game name");
        e.setHintTextColor(LibraryUi.DIM);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        e.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) {
                if (settingText) return;
                query.setLength(0);
                query.append(s.toString());
                showRecentSpot();
                schedule();
            }
        });
        e.setOnEditorActionListener((v, action, ev) -> {
            boolean enter = ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN;
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH && !enter) return false;
            keyboard(false);
            search();
            return true;
        });
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        el.leftMargin = ui.px(12);
        el.rightMargin = ui.px(8);
        f.addView(e, el);
        edit = e;
    }

    /** By finger: the phone's keyboard up over the field (show), or away (the results then have the room). */
    private void keyboard(boolean show) {
        if (edit == null) return;
        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) return;
        if (show) {
            edit.requestFocus();
            edit.setSelection(edit.length());
            imm.showSoftInput(edit, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        } else imm.hideSoftInputFromWindow(edit.getWindowToken(), 0);
    }

    /** The open Search tab tapped again (by finger): type now. */
    private void typeNow() { keyboard(true); }

    /** On a TV: what you typed with the on-screen keys (or "Game name") and the caret, in the field. */
    private void typedOnKeys(LinearLayout f) {
        fieldText = ui.text("", 30, LibraryUi.TEXT, 400);
        fieldText.setSingleLine(true);
        fieldText.setEllipsize(TextUtils.TruncateAt.START);
        fieldText.setMaxWidth(ui.px(470 - 24 - 28 - 12 - 6 - 3 - 8 - 62 - 12));
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(12);
        f.addView(fieldText, tl);
        View caret = new View(this);
        caret.setBackground(ui.round(LibraryUi.ACCENT, 2));
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ui.px(3), ui.px(36));
        kl.leftMargin = ui.px(6);
        f.addView(caret, kl);
        f.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    }

    private LinearLayout keyRow(LinearLayout parent, boolean first) {
        int in = ui.inset();
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(62) + 2 * in);
        rl.topMargin = first ? ui.px(20) - in : ui.px(10) - 2 * in;
        rl.leftMargin = -in;
        parent.addView(row, rl);
        return row;
    }

    private void addKey(LinearLayout row, TextView k) {
        LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) k.getLayoutParams();
        if (row.getChildCount() > 0) l.leftMargin = ui.px(10) - 2 * ui.inset();
        row.addView(k, l);
    }

    /** A keyboard key (.kbd.sm .k): raised, 62 high, r13, 500 weight; the white ring on focus. */
    private TextView key(String label, float w, float size, Runnable r) {
        int in = ui.inset();
        TextView k = ui.text(label, size, LibraryUi.TEXT, 500);
        k.setGravity(Gravity.CENTER);
        k.setSingleLine(true);
        k.setBackground(Look.control(this, ui.round(Look.RAISED, 13), 13));
        Look.noShadow(k);
        if (r != null) ui.clickable(k, r);
        ui.lift(k);
        if ("⌫".equals(label)) k.setContentDescription("Delete a letter");
        k.setLayoutParams(new LinearLayout.LayoutParams(ui.px(w) + 2 * in, ui.px(62) + 2 * in));
        return k;
    }

    /** Filters (.fbtn): card pill with a hairline, filter icon, the number of filters on. */
    private View filtersButton() {
        int in = ui.inset();
        LinearLayout f = new LinearLayout(this);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setPadding(ui.px(24) + in, 0, ui.px(24) + in, 0);
        GradientDrawable face = ui.round(LibraryUi.CARD, LibraryUi.PILL);
        face.setStroke(Math.max(1, ui.px(1)), LibraryUi.KEY);
        f.setBackground(Look.control(this, face, LibraryUi.PILL));
        Look.noShadow(f);
        f.addView(ui.iconView(Icons.I.FILTER, LibraryUi.EYEBROW, 22), new LinearLayout.LayoutParams(ui.px(22), ui.px(22)));
        TextView t = ui.text("Filters", 19, LibraryUi.TEXT, 700);
        t.setSingleLine(true);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(10);
        f.addView(t, tl);
        filtersCount = ui.text("", 17, Look.WHITE, 700);
        filtersCount.setGravity(Gravity.CENTER);
        filtersCount.setMinWidth(ui.px(28));
        filtersCount.setPadding(ui.px(8), 0, ui.px(8), 0);
        filtersCount.setBackground(ui.round(LibraryUi.ACCENT, 14));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(28));
        cl.leftMargin = ui.px(10);
        f.addView(filtersCount, cl);
        showFilterCount();
        ui.clickable(f, () -> filters.show(this, 0, true, this::filtersChanged));
        ui.lift(f);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(64) + 2 * in);
        l.leftMargin = ui.px(16) - in;
        f.setLayoutParams(l);
        return f;
    }

    private void showFilterCount() {
        int n = filters.count();
        filtersCount.setText(String.valueOf(n));
        filtersCount.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
    }

    private void filtersChanged() {
        showFilterCount();
        if (query.toString().trim().isEmpty()) { showEmpty(); return; }
        schedule();
    }

    /** Short console names for the Console control (as on the board); others: the name without its maker. */
    private static final Map<String, String> SHORT = new HashMap<>();
    static {
        String[] s = {"n64", "N64", "ngc", "GameCube", "wii", "Wii", "wiiu", "Wii U", "nds", "DS", "3ds", "3DS", "n3ds", "New 3DS",
                "gba", "GBA", "gbc", "GBC", "gb", "Game Boy", "nes", "NES", "famicom", "Famicom", "snes", "SNES", "sfam", "Super Famicom",
                "psx", "PS1", "ps2", "PS2", "ps3", "PS3", "psp", "PSP", "psvita", "Vita", "switch", "Switch", "virtualboy", "Virtual Boy",
                "genesis", "Genesis", "genesis-slash-megadrive", "Genesis", "megadrive", "Mega Drive", "sms", "Master System",
                "gamegear", "Game Gear", "segacd", "Sega CD", "sega32", "32X", "saturn", "Saturn", "dc", "Dreamcast",
                "xbox", "Xbox", "xbox360", "Xbox 360", "arcade", "Arcade", "neogeoaes", "Neo Geo", "tg16", "TurboGrafx-16",
                "turbografx16--1", "TurboGrafx-16", "atari2600", "Atari 2600", "c64", "C64", "amiga", "Amiga", "dos", "DOS"};
        for (int i = 0; i + 1 < s.length; i += 2) SHORT.put(s[i], s[i + 1]);
    }

    private static String shortName(String slug, String name) {
        String s = SHORT.get(slug);
        if (s != null) return s;
        if (name == null || name.isEmpty()) return slug;
        for (String maker : new String[]{"Nintendo ", "Sega ", "Sony ", "Microsoft ", "SNK ", "NEC ", "Bandai "}) {
            if (name.startsWith(maker) && name.length() > maker.length() + 2 && Character.isLetter(name.charAt(maker.length()))) {
                return name.substring(maker.length());
            }
        }
        return name;
    }

    private final int gridId = View.generateViewId(); // the results' id, known before they are built

    /** The Console control's id for More (the consoles that don't fit beside Filters); 0 is All. */
    private static final int MORE_ID = -2;

    /**
     * The Console box (.ctl): All, then the consoles with matches, each with its count, as many as fit beside
     * Filters; the rest go under a last option, More with how many it holds, which lists them.
     */
    private void buildConsoles() { buildConsoles(false); }

    /** anew: drawn again even when the options are the same (More's list closed), the focus kept where it was. */
    private void buildConsoles(boolean anew) {
        if (recentBox != null && Look.narrow(this)) { narrowConsoles(); return; } // upright: one chip
        boolean hadFocus = controls.getChildAt(0).hasFocus();
        // the option that has focus now (by console id): it keeps the focus when the control is redrawn
        int focusedId = -1;
        if (hadFocus && seg != null) {
            for (int i = 0; i < seg.getChildCount() && i < segIds.size(); i++) if (seg.getChildAt(i).hasFocus()) focusedId = segIds.get(i);
        }
        boolean typed = !shownQuery.isEmpty();
        // what fits beside Filters: the box's own parts, then each option's text + padding
        Paint p = new Paint();
        p.setTypeface(Look.font(700));
        p.setTextSize(ui.px(19));
        float room = ui.px(1208 - 200 - 16) - ui.px(22 + 22 + 9 + 14 + 8 + 14) - p.measureText("Console");
        room -= p.measureText("All " + Math.max(0, allTotal)) + ui.px(48);
        int picked = -1;
        float[] widths = new float[consoles.size()];
        for (int i = 0; i < consoles.size(); i++) {
            ConsoleCount c = consoles.get(i);
            if (c.id == consoleId) picked = i;
            widths[i] = p.measureText(c.count >= 0 ? c.name + " " + c.count : c.name) + ui.px(48);
        }
        // More's own width, its count at its widest (every console but the picked one)
        float moreWidth = p.measureText("More " + consoles.size()) + ui.px(48);
        List<Integer> fit = fitConsoles(room, widths, picked, moreWidth);
        List<ConsoleCount> shown = new ArrayList<>();
        final List<ConsoleCount> hidden = new ArrayList<>();
        for (int i = 0; i < consoles.size(); i++) (fit.contains(i) ? shown : hidden).add(consoles.get(i));
        boolean more = !hidden.isEmpty();
        String[] names = new String[shown.size() + 1 + (more ? 1 : 0)];
        names[0] = "All";
        int on = 0;
        for (int i = 0; i < shown.size(); i++) {
            names[i + 1] = shown.get(i).name;
            if (shown.get(i).id == consoleId) on = i + 1;
        }
        if (more) names[names.length - 1] = "More";
        if (on == 0) consoleId = 0;
        List<Integer> ids = new ArrayList<>();
        ids.add(0);
        for (ConsoleCount c : shown) ids.add(c.id);
        if (more) ids.add(MORE_ID);
        if (!anew && seg != null && ids.equals(segIds) && seg.getChildCount() == names.length) {
            // the same options (counts arrived, say): new numbers in place, focus and choice untouched
            for (int i = 0; i < names.length; i++) {
                TextView t = (TextView) seg.getChildAt(i);
                t.setText(names[i]);
                int n = i == 0 ? (typed ? allTotal : -1) : i <= shown.size() ? shown.get(i - 1).count : hidden.size();
                if (n >= 0) ui.segCount(t, n);
            }
            moreOptions = hidden;
            return;
        }
        final List<ConsoleCount> opts = shown;
        moreOptions = hidden;
        LinearLayout next = ui.seg(names, on, LibraryUi.SEG_BOX, i -> {
            if (i <= opts.size()) pickConsole(i == 0 ? 0 : opts.get(i - 1).id);
            else showMoreConsoles();
        });
        if (typed && allTotal >= 0) ui.segCount((TextView) next.getChildAt(0), allTotal);
        for (int i = 0; i < shown.size(); i++) if (shown.get(i).count >= 0) ui.segCount((TextView) next.getChildAt(i + 1), shown.get(i).count);
        if (more) ui.segCount((TextView) next.getChildAt(names.length - 1), hidden.size());
        // Down from an option goes to the results (else the nearest thing below wins: the mic)
        for (int i = 0; i < next.getChildCount(); i++) next.getChildAt(i).setNextFocusDownId(gridId);
        View box = ui.labelBox(Icons.I.PAD, "Console", next);
        // the new control goes in first and takes the focus before the old one leaves (else Android hands the
        // focus to the top bar for a moment)
        controls.addView(box, 0, LibraryUi.wrap());
        if (hadFocus) {
            int at = ids.indexOf(focusedId);
            next.getChildAt(at >= 0 ? at : on).requestFocus();
        }
        controls.removeViewAt(1);
        seg = next;
        segIds.clear();
        segIds.addAll(ids);
    }

    /** The consoles under More in the Console control as shown (none when everything fits). */
    private List<ConsoleCount> moreOptions = new ArrayList<>();

    /**
     * Which consoles fit in room, by index, in their order: the picked one (picked, -1 = none) always, every other
     * while it fits (a wide one is skipped, a narrower one after it may still fit). When one is left out, More
     * (moreWidth) needs its room too, so the fit is done again without it.
     */
    static List<Integer> fitConsoles(float room, float[] widths, int picked, float moreWidth) {
        List<Integer> all = fitIn(room, widths, picked);
        return all.size() == widths.length ? all : fitIn(room - moreWidth, widths, picked);
    }

    private static List<Integer> fitIn(float room, float[] widths, int picked) {
        List<Integer> out = new ArrayList<>();
        if (picked >= 0 && picked < widths.length) room -= widths[picked];
        for (int i = 0; i < widths.length; i++) {
            if (i == picked) { out.add(i); continue; }
            if (widths[i] > room) continue;
            room -= widths[i];
            out.add(i);
        }
        return out;
    }

    /**
     * More in the Console control: the consoles that didn't fit, each with its count (none when not counted).
     * Picking one makes it the chosen console, shown in the control; the focus comes back to the control.
     */
    private void showMoreConsoles() {
        final List<ConsoleCount> list = new ArrayList<>(moreOptions);
        if (list.isEmpty()) return;
        final int before = consoleId;
        CharSequence[] items = new CharSequence[list.size()];
        CharSequence[] notes = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) {
            items[i] = list.get(i).name;
            int n = list.get(i).count;
            notes[i] = n >= 0 ? String.format(java.util.Locale.getDefault(), "%,d", n) : null;
        }
        new Dlg.Builder(this, "Console")
                .setItems(items, (d, i) -> { if (i >= 0 && i < list.size()) pickConsole(list.get(i).id); })
                .setItemNotes(notes)
                // drawn again either way: More was marked as the choice when pressed, and a picked console now
                // shows in the control and takes the focus; closed with nothing new picked, More keeps it
                .setOnDismissListener(d -> {
                    if (isFinishing()) return;
                    if (consoleId == before) { buildConsoles(true); return; }
                    segIds.clear();
                    buildConsoles();
                })
                .show();
    }

    private void pickConsole(int id) {
        if (id == consoleId) return;
        consoleId = id;
        String q = query.toString().trim();
        if (q.isEmpty()) return;
        // text typed since the last answer (a search waiting or on its way): search it with this console
        if (!q.equals(shownQuery)) { search(); return; }
        loadResults(shownQuery);
    }

    private void showRecent() {
        recent.removeAllViews();
        int in = ui.inset();
        // upright on a phone they sit over the results, across the page (up to four lines there)
        boolean narrow = recentBox != null && Look.narrow(this);
        int room = narrow ? ui.px(Math.round(Look.dw(this)) - 2 * ui.edge()) + 2 * in : ui.px(470) + 2 * in;
        LinearLayout row = null;
        int used = 0, rows = 0;
        for (final String q : store.recentSearches()) {
            TextView t = ui.chipI(null, q, LibraryUi.C_44, () -> { query.setLength(0); query.append(q); showQuery(); search(); });
            t.setMaxWidth(room);
            t.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int w = Math.min(room, t.getMeasuredWidth());
            int gap = ui.px(14) - 2 * in;
            if (row == null || used + gap + w > room) {
                if (rows == (narrow ? 4 : 2)) break; // two rows at most
                row = new LinearLayout(this);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (rows > 0) rl.topMargin = ui.px(14) - 2 * in;
                recent.addView(row, rl);
                rows++;
                used = 0;
            }
            LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) t.getLayoutParams();
            if (row.getChildCount() > 0) { l.leftMargin = gap; used += gap; }
            row.addView(t, l);
            used += w;
        }
        if (recent.getChildCount() == 0) {
            TextView none = ui.text("Your searches show up here", 18, LibraryUi.DIM, 400);
            LinearLayout.LayoutParams nl = LibraryUi.wrap();
            nl.leftMargin = in;
            nl.topMargin = in;
            recent.addView(none, nl);
        }
    }

    // ---- typing ------------------------------------------------------------------------------------

    private void showQuery() {
        if (edit != null) { // by finger: the field holds the text (set from here: a recent search, voice, a real keyboard)
            String q = query.toString();
            if (!q.equals(edit.getText().toString())) {
                settingText = true;
                try {
                    edit.setText(q);
                    edit.setSelection(edit.length());
                } finally { settingText = false; }
            }
            showRecentSpot();
            return;
        }
        if (query.length() == 0) {
            SpannableStringBuilder sb = new SpannableStringBuilder("Game name");
            sb.setSpan(new ForegroundColorSpan(LibraryUi.DIM), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            fieldText.setText(sb);
        } else {
            fieldText.setText(query.toString());
        }
    }

    private void type(String s) {
        if (query.length() >= 60) return;
        query.append(s);
        showQuery();
        schedule();
    }

    private void backspace() {
        if (query.length() == 0) return;
        query.setLength(query.length() - 1);
        showQuery();
        schedule();
    }

    private void clear() {
        query.setLength(0);
        showQuery();
        schedule();
    }

    private final Runnable searchNow = this::search;

    private void schedule() {
        main.removeCallbacks(searchNow);
        main.postDelayed(searchNow, 350);
    }

    private void voice() {
        Intent named = voiceIntent();
        try {
            startActivityForResult(named != null ? named : speechIntent(), REQ_VOICE);
        } catch (Exception e) {
            // the speech screen picked didn't open: once more as Android would pick it, then the toast
            boolean opened = false;
            if (named != null) {
                try {
                    startActivityForResult(speechIntent(), REQ_VOICE);
                    opened = true;
                } catch (Exception ignored) { }
            }
            if (!opened) Toasts.show(this, "Voice search isn't available on " + Device.here(this));
        }
    }

    private static Intent speechIntent() {
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a game's name");
    }

    /**
     * The speech screen to open, named, so Android never asks which app (a device with two speech apps and no
     * default showed its chooser): the default when one is set, else the TV's own (see pickRecognizer). null:
     * nothing here does speech (no mic, no voice hint).
     */
    private Intent voiceIntent() {
        Intent i = speechIntent();
        PackageManager pm = getPackageManager();
        List<ResolveInfo> all;
        try {
            all = pm.queryIntentActivities(i, 0);
        } catch (RuntimeException e) {
            return null;
        }
        List<ActivityInfo> can = new ArrayList<>();
        if (all != null) for (ResolveInfo r : all) {
            ActivityInfo a = r.activityInfo;
            if (a != null && (a.exported || getPackageName().equals(a.packageName))) can.add(a);
        }
        if (can.isEmpty()) return null;
        ActivityInfo pick = null;
        // a default set by the user: one of these (else what comes back is Android's chooser)
        ResolveInfo def = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
        if (def != null && def.activityInfo != null) {
            for (ActivityInfo a : can) if (a.packageName.equals(def.activityInfo.packageName) && a.name.equals(def.activityInfo.name)) pick = a;
        }
        if (pick == null) {
            String[] pkgs = new String[can.size()];
            boolean[] system = new boolean[can.size()];
            for (int k = 0; k < can.size(); k++) {
                pkgs[k] = can.get(k).packageName;
                ApplicationInfo app = can.get(k).applicationInfo;
                system[k] = app != null && (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            }
            pick = can.get(Math.max(0, pickRecognizer(pkgs, system)));
        }
        return i.setComponent(new ComponentName(pick.packageName, pick.name));
    }

    /** Speech apps known to be the device's own, best first: Android TV / Google TV, Google, Google's speech. */
    private static final String[] RECOGNIZERS = {"com.google.android.katniss", "com.google.android.googlequicksearchbox", "com.google.android.tts"};

    /**
     * Which of these speech apps (packages, and whether each came with the device) to open when none is the
     * default: a known one, then Amazon's (Fire TV), then any that came with the device, then the first. -1: none.
     */
    static int pickRecognizer(String[] packages, boolean[] system) {
        if (packages == null || packages.length == 0) return -1;
        for (String known : RECOGNIZERS) for (int i = 0; i < packages.length; i++) if (known.equals(packages[i])) return i;
        for (int i = 0; i < packages.length; i++) if (packages[i] != null && packages[i].startsWith("com.amazon.")) return i;
        for (int i = 0; i < packages.length; i++) if (system != null && i < system.length && system[i]) return i;
        return 0;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_VOICE || res != RESULT_OK || data == null) return;
        ArrayList<String> said = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (said == null || said.isEmpty()) return;
        query.setLength(0);
        query.append(said.get(0).toLowerCase(java.util.Locale.getDefault()));
        showQuery();
        search();
    }

    // ---- searching ---------------------------------------------------------------------------------

    /** A page of RomM's answer. */
    private static final class Page {
        final List<Library.Game> games = new ArrayList<>();
        int total, raw; // raw: items RomM sent (the next page's offset counts these)
        boolean failed;
    }

    /** One request: the typed text, a console (0 = every console, or the playable ones) and the filters. */
    private static Page fetch(String base, String q, SearchFilters f, int console, Map<String, Integer> ids, int limit, int offset) {
        Page p = new Page();
        JSONObject r = Library.json(base + "/api/roms?search_term=" + Library.enc(q) + "&limit=" + limit + "&offset=" + offset
                + "&" + Library.GROUPED + f.platformParam(console, ids) + f.params()); // no order: RomM ranks a search by relevance
        if (r == null) { p.failed = true; return p; }
        JSONArray items = r.optJSONArray("items");
        p.raw = items == null ? 0 : items.length();
        if (items != null) for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            Library.Game g = Library.Game.from(o);
            if (g.name.regionMatches(true, 0, "[BIOS]", 0, 6)) continue; // a console's system file, not a game
            p.games.add(g);
        }
        p.total = r.optInt("total", p.games.size());
        return p;
    }

    private SearchFilters snapshot() {
        SearchFilters s = new SearchFilters();
        s.playable = filters.playable;
        s.players = filters.players;
        s.yours = filters.yours;
        s.genre = filters.genre;
        s.region = filters.region;
        return s;
    }

    /** The text or the filters changed: results, and the count per console for this text. */
    private void search() {
        main.removeCallbacks(searchNow);
        final String q = query.toString().trim();
        final int tg = ++textGen;
        ++resGen; // a console page asked for earlier is for the old text: dropped
        if (q.isEmpty()) {
            boolean inGrid = grid.hasFocus();
            shownQuery = "";
            fallbackAll = null;
            resetResults(true);
            keepFocus(inGrid);
            consoles.clear();
            allTotal = -1;
            buildConsoles();
            showEmpty();
            return;
        }
        loading = true;
        // the last answer stays up until the new one is in (no blink per letter); the very first says it's busy
        if (shownQuery.isEmpty()) {
            setTitle("Searching for “" + q + "”…", hintLine());
            body.setVisibility(View.GONE);
        }
        final SearchFilters f = snapshot();
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            if (b == null) { runOnUiThread(() -> { if (tg == textGen) showUnreachable(q); }); return; }
            Library.streamed(b); // which consoles play here (Playable here)
            final Map<String, Integer> ids = SearchFilters.platforms(b);
            Page all = fetch(b, q, f, 0, ids, PAGE, 0);
            boolean whole = false, fallback = false;
            if (!all.failed && all.games.isEmpty() && q.contains(" ")) {
                all.games.addAll(wordByWord(b, q, f, ids));
                fallback = true;
                whole = true;
            }
            if (all.failed) { runOnUiThread(() -> { if (tg == textGen) showUnreachable(q); }); return; }
            rank(all.games);
            if (all.raw >= all.total) whole = true;
            if (whole) {
                // every match is here: count what's shown (other versions folded, system files left out)
                List<Library.Game> once = once(all.games);
                all.games.clear();
                all.games.addAll(once);
                all.total = once.size();
                all.raw = Math.max(all.raw, all.total);
            }
            // the consoles in these matches, most matches first (exact when the page holds every match)
            final List<ConsoleCount> found = countIn(all.games, ids);
            final boolean exact = whole;
            final boolean wholeFinal = whole;
            final List<Library.Game> fb = fallback ? new ArrayList<>(all.games) : null;
            final Page first = all;
            runOnUiThread(() -> {
                if (tg != textGen || isFinishing()) return;
                shownQuery = q;
                fallbackAll = fb;
                allTotal = first.total;
                consoles.clear();
                consoles.addAll(found);
                if (!exact) for (ConsoleCount c : consoles) c.count = -1; // counts follow
                // the console picked now (maybe while this search was on its way) stays when it has matches
                boolean keep = false;
                for (ConsoleCount c : consoles) if (c.id == consoleId) keep = true;
                if (!keep) consoleId = 0;
                buildConsoles();
                if (consoleId == 0) {
                    ++resGen; // anything asked for meanwhile is older than this
                    showResults(first, wholeFinal, true);
                } else {
                    loadResults(q);
                }
                if (!exact) countConsoles(tg, b, q, f, ids, found);
            });
        });
    }

    /**
     * RomM found nothing for the whole text: ask for its longest word and keep names holding every word,
     * punctuation ignored ("links awakening" finds "Link's Awakening"). Not on the main thread.
     */
    private static List<Library.Game> wordByWord(String b, String q, SearchFilters f, Map<String, Integer> ids) {
        List<Library.Game> out = new ArrayList<>();
        String longest = "";
        for (String w : q.split("\\s+")) if (w.length() > longest.length()) longest = w;
        Page wide = fetch(b, longest, f, 0, ids, 120, 0);
        String[] words = plain(q).split(" ");
        for (Library.Game g : wide.games) {
            String n = plain(g.name);
            boolean every = true;
            for (String w : words) if (!w.isEmpty() && !n.contains(w)) { every = false; break; }
            if (every) out.add(g);
        }
        return out;
    }

    /** These games without tiles that are only another version of one before them. */
    private static List<Library.Game> once(List<Library.Game> games) {
        List<Library.Game> out = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Library.Game g : games) {
            if (seen.contains(g.id)) continue;
            out.add(g);
            seen.add(g.id);
            for (int id : g.others) seen.add(id);
        }
        return out;
    }

    /**
     * More matches than one page: ask RomM how many each console holds (the biggest 8, plus the picked one). The
     * others stay with no count (-1), after the counted ones: still there to pick under More. On its own thread; a
     * newer search stops it between requests.
     */
    private void countConsoles(final int tg, final String b, final String q, final SearchFilters f,
                               final Map<String, Integer> ids, final List<ConsoleCount> found) {
        final int picked = consoleId;
        COUNTS.execute(() -> {
            final List<ConsoleCount> counted = new ArrayList<>();
            for (int i = 0; i < found.size(); i++) {
                if (tg != textGen) return;
                ConsoleCount c = found.get(i);
                ConsoleCount n = new ConsoleCount();
                n.slug = c.slug;
                n.name = c.name;
                n.id = c.id;
                n.count = -1;
                if (i < 8 || c.id == picked) {
                    Page one = fetch(b, q, f, c.id, ids, 1, 0);
                    if (!one.failed) n.count = one.total;
                }
                counted.add(n);
            }
            Collections.sort(counted, SearchActivity::countedFirst);
            runOnUiThread(() -> {
                if (tg != textGen || isFinishing()) return;
                // the console picked meanwhile stays in the control even when it wasn't counted
                for (ConsoleCount old : consoles) {
                    boolean in = false;
                    for (ConsoleCount n : counted) if (n.id == old.id) in = true;
                    if (!in && old.id == consoleId) counted.add(old);
                }
                consoles.clear();
                consoles.addAll(counted);
                buildConsoles();
            });
        });
    }

    /** The order of the Console control: most matches first, the consoles with no count (-1) last, as they came. */
    private static int countedFirst(ConsoleCount x, ConsoleCount y) {
        if (x.count < 0 || y.count < 0) return (x.count < 0 ? 1 : 0) - (y.count < 0 ? 1 : 0);
        return y.count - x.count;
    }

    /** Consoles among these games with how many each has, most first (consoles RomM has no id for are left out). */
    private static List<ConsoleCount> countIn(List<Library.Game> games, Map<String, Integer> ids) {
        Map<String, ConsoleCount> by = new LinkedHashMap<>();
        for (Library.Game g : games) {
            Integer id = ids.get(g.platform);
            if (id == null || id <= 0) continue;
            ConsoleCount c = by.get(g.platform);
            if (c == null) {
                c = new ConsoleCount();
                c.slug = g.platform;
                c.id = id;
                c.name = shortName(g.platform, g.platformName);
                by.put(g.platform, c);
            }
            c.count++;
        }
        List<ConsoleCount> out = new ArrayList<>(by.values());
        Collections.sort(out, (x, y) -> y.count - x.count);
        return out;
    }

    /** The console changed (text and filters the same): the results again, counts stay. */
    private void loadResults(final String q) {
        final int rg = ++resGen;
        final int console = consoleId;
        if (fallbackAll != null && q.equals(shownQuery)) {
            // the matches came word by word (RomM has none for the whole text): pick this console's out of them
            String slug = null;
            for (ConsoleCount c : consoles) if (c.id == console) slug = c.slug;
            Page p = new Page();
            for (Library.Game g : fallbackAll) if (console == 0 || g.platform.equals(slug)) p.games.add(g);
            p.total = p.raw = p.games.size();
            showResults(p, true, true);
            return;
        }
        final SearchFilters f = snapshot();
        final Store.Server s = store.active();
        loading = true;
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            if (b == null) { runOnUiThread(() -> { if (rg == resGen) showUnreachable(q); }); return; }
            Map<String, Integer> ids = SearchFilters.platforms(b);
            final Page p = fetch(b, q, f, console, ids, PAGE, 0);
            rank(p.games);
            runOnUiThread(() -> {
                if (rg != resGen || isFinishing()) return;
                if (p.failed) { showUnreachable(q); return; }
                showResults(p, p.raw >= p.total, true);
            });
        });
    }

    /** The next page, when focus nears the end of what's shown. */
    private void loadMore() {
        if (loading || wholeList || fetched >= total || shownQuery.isEmpty()) return;
        loading = true;
        final int rg = resGen;
        final int console = consoleId, offset = fetched;
        final String q = shownQuery;
        final SearchFilters f = snapshot();
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            Page p = b == null ? null : fetch(b, q, f, console, SearchFilters.platforms(b), PAGE, offset);
            if (p != null) rank(p.games);
            final Page got = p;
            runOnUiThread(() -> {
                if (rg != resGen || isFinishing()) return;
                loading = false;
                if (got == null || got.failed) return; // the next scroll asks again
                showResults(got, false, false);
            });
        });
    }

    /**
     * Forgets the results. notify: tell the grid now (it goes empty); a new page that follows at once passes
     * false and tells it once, so a grid with the focus never sits empty in between (it would lose the focus).
     */
    private void resetResults(boolean notify) {
        results.clear();
        covered.clear();
        total = fetched = 0;
        loading = false;
        wholeList = false;
        unreachable = false;
        if (notify) adapter.notifyDataSetChanged();
    }

    /** The grid had the focus and is now empty: back to the keyboard (not wherever Android put it). */
    private void keepFocus(boolean wasInGrid) {
        if (!results.isEmpty() || firstKey == null) return;
        if (wasInGrid || grid.hasFocus() || getCurrentFocus() == null) firstKey.requestFocus();
    }

    /** Shows a page: fresh (replaces) or the next one (appended, versions already shown left out). */
    private void showResults(Page p, boolean whole, boolean fresh) {
        boolean inGrid = grid.hasFocus();
        if (fresh) resetResults(false);
        loading = false;
        fetched += p.raw;
        total = p.total;
        wholeList = whole || (!fresh && p.raw == 0); // RomM sent nothing more: that was all
        for (Library.Game g : p.games) {
            if (covered.contains(g.id)) continue;
            results.add(g);
            covered.add(g.id);
            for (int id : g.others) covered.add(id);
        }
        if (fetched >= total) wholeList = true;
        if (wholeList) {
            total = results.size(); // the last page is in: count what's shown
            // and the Console control says the same number
            boolean changed = false;
            if (consoleId == 0) { changed = allTotal != total; allTotal = total; }
            else for (ConsoleCount c : consoles) if (c.id == consoleId && c.count != total) { c.count = total; changed = true; }
            if (changed && !shownQuery.isEmpty()) buildConsoles();
        }
        adapter.notifyDataSetChanged();
        keepFocus(inGrid);
        if (fresh && !results.isEmpty()) grid.setSelection(0);
        showTitle();
    }

    private String consoleName() {
        for (ConsoleCount c : consoles) if (c.id == consoleId) return c.name;
        return null;
    }

    private void showTitle() {
        String q = shownQuery;
        String on = consoleName();
        List<String> parts = filters.parts();
        if (results.isEmpty()) {
            setTitle("Nothing matches “" + q + "”" + (on != null ? " on " + on : ""), TextUtils.join(" · ", parts));
            body.setText(filters.playable
                    ? "Playable here is on, so games that can't play here are hidden. Filters can switch it off."
                    : filters.count() > 0 ? "Try fewer letters, or clear the filters." : "Try fewer letters or another spelling.");
            body.setVisibility(View.VISIBLE);
            return;
        }
        body.setVisibility(View.GONE);
        setTitle("Games matching “" + q + "” · " + String.format(java.util.Locale.getDefault(), "%,d", total)
                + (on != null ? " on " + on : ""), hintLine());
    }

    /** "best match first · playable here · …": the order, then what the filters do. */
    private String hintLine() {
        StringBuilder h = new StringBuilder("best match first");
        for (String s : filters.parts()) h.append(" · ").append(s);
        return h.toString();
    }

    private void setTitle(String t, String h) {
        title.setText(t);
        hint.setText(h);
    }

    /** Nothing typed: how big the library is, and how to search. */
    private void showEmpty() {
        if (!query.toString().trim().isEmpty() || title == null) return;
        int n = SearchFilters.libraryTotal();
        setTitle(n > 0 ? "Type to search " + String.format(java.util.Locale.getDefault(), "%,d", n) + " games" : "Type to search your library", hintLine());
        boolean voice = voiceIntent() != null;
        // Fire TV has no speech screen for apps (its voice button goes to Alexa): don't promise voice there
        body.setText(voice ? (Device.tv(this) ? "Results appear as you type. A real keyboard or the remote’s voice button works too."
                : "Results appear as you type. A real keyboard or voice search works too.")
                : "Results appear as you type. A real keyboard works too.");
        body.setVisibility(View.VISIBLE);
    }

    private void showUnreachable(String q) {
        boolean inGrid = grid.hasFocus();
        loading = false;
        resetResults(true);
        keepFocus(inGrid);
        unreachable = true;
        setTitle("Can't reach your server", "");
        body.setText("Searching for “" + q + "” needs your server. Check the connection, then type again.");
        body.setVisibility(View.VISIBLE);
    }

    /** Lower case, letters (accented too) and digits only, single spaces: "Link's Awakening" -> "links awakening". */
    private static String plain(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("['’`]", "").replaceAll("[^\\p{L}\\p{Nd}]+", " ").trim();
    }

    /** RomM's own relevance order stays; only names that are just an ID (or unmatched files) go after the rest. */
    private static void rank(List<Library.Game> games) {
        Collections.sort(games, (a, b) -> idLike(a) - idLike(b)); // a stable sort
    }

    private static int idLike(Library.Game g) {
        return g.name.matches("^[0-9A-Fa-f]{8,}.*") || g.name.startsWith("Unmatched file") ? 1 : 0;
    }

    private void open(Library.Game g) {
        String q = query.toString().trim();
        if (!q.isEmpty()) { store.addRecentSearch(q); showRecent(); }
        Library.openPage(this, g.id);
    }

    // ---- results grid ------------------------------------------------------------------------------

    /**
     * Region / language for the line under a cover, short as on the board: one flag, one language, "+N" for the
     * other languages ("🇺🇸 EN", "EN +1"). Settings picks flag + language, language only, or nothing.
     * Library.marks writes up to 3 regions, " · ", up to 3 languages (and " +K" past those).
     */
    private String marks(String m) {
        int mode = UiPrefs.coverLanguage(this);
        if (m == null || m.isEmpty() || mode == UiPrefs.LANG_OFF) return "";
        String regions = "", langs = "";
        int dot = m.indexOf(" · ");
        if (dot >= 0) { regions = m.substring(0, dot); langs = m.substring(dot + 3); }
        else if (looksLikeLanguages(m)) langs = m;
        else regions = m;
        String flag = regions.trim().isEmpty() ? "" : regions.trim().split(" ")[0];
        String lang = "";
        int more = 0;
        for (String t : langs.trim().split(" ")) {
            if (t.isEmpty()) continue;
            if (t.startsWith("+")) { try { more += Integer.parseInt(t.substring(1)); } catch (NumberFormatException ignored) { } continue; }
            if (lang.isEmpty()) lang = t.toUpperCase(java.util.Locale.ROOT);
            else more++;
        }
        if (more > 0 && !lang.isEmpty()) lang += " +" + more;
        if (mode != UiPrefs.LANG_FLAG) return lang;
        return (flag + " " + lang).trim();
    }

    /** No " · " in the marks: languages when every part is a two-letter code ("En Ja") or "+N". */
    private static boolean looksLikeLanguages(String m) {
        for (String t : m.trim().split(" ")) {
            if (t.isEmpty() || t.startsWith("+")) continue;
            if (t.length() != 2 || !Character.isLetter(t.charAt(0)) || !Character.isLetter(t.charAt(1))) return false;
        }
        return true;
    }

    /** The game without its region marks: on this board they sit under the cover, not on it. */
    private static Library.Game withoutMarks(Library.Game g) {
        Library.Game c = new Library.Game();
        c.id = g.id;
        c.name = g.name;
        c.platform = g.platform;
        c.platformName = g.platformName;
        c.cover = g.cover;
        c.lastPlayed = g.lastPlayed;
        c.favorite = g.favorite;
        c.versions = g.versions;
        c.others = g.others;
        c.disks = g.disks;
        c.marks = "";
        return c;
    }

    private final class ResultAdapter extends BaseAdapter {
        @Override public int getCount() { return results.size(); }
        @Override public Object getItem(int i) { return results.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View convert, ViewGroup parent) {
            boolean titles = UiPrefs.coverTitles(SearchActivity.this);
            // a cell of another size (the phone turned) is not used again
            if (convert != null && ((View) ((Object[]) convert.getTag())[0]).getLayoutParams().width != cw) convert = null;
            if (convert == null) {
                LinearLayout col = new LinearLayout(SearchActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setClipChildren(false);
                FrameLayout box = new FrameLayout(SearchActivity.this);
                box.setBackground(ui.round(Look.RAISED, 14));
                box.setClipChildren(false);
                ImageView art = new ImageView(SearchActivity.this);
                art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                art.setClipToOutline(true);
                art.setOutlineProvider(ui.outline(14));
                box.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                TextView noArt = ui.text("", 20, LibraryUi.MUTED, 700);
                noArt.setGravity(Gravity.CENTER);
                noArt.setPadding(ui.px(14), 0, ui.px(14), 0);
                box.addView(noArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                FrameLayout marks = new FrameLayout(SearchActivity.this);
                box.addView(marks, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                View ring = new View(SearchActivity.this);
                ring.setBackground(ui.ringShape(14)); // white ring with a page-coloured gap, outside the cover
                ring.setVisibility(View.INVISIBLE);
                FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                rl.setMargins(-ui.inset(), -ui.inset(), -ui.inset(), -ui.inset());
                box.addView(ring, rl);
                col.addView(box, new LinearLayout.LayoutParams(cw, ch));
                TextView name = ui.line("", 20, LibraryUi.TEXT, false);
                name.setTypeface(Look.font(500));
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(cw, ViewGroup.LayoutParams.WRAP_CONTENT);
                nl.topMargin = ui.px(10);
                col.addView(name, nl);
                TextView sub = ui.line("", 18, LibraryUi.MUTED, false);
                sub.setTypeface(Look.font(400));
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(cw, ViewGroup.LayoutParams.WRAP_CONTENT);
                sl.topMargin = ui.px(4);
                col.addView(sub, sl);
                col.setLayoutParams(new AbsListView.LayoutParams(cw, ViewGroup.LayoutParams.WRAP_CONTENT));
                col.setTag(new Object[]{box, art, noArt, ring, name, sub, marks});
                convert = col;
            }
            Object[] c = (Object[]) convert.getTag();
            Library.Game g = results.get(pos);
            TextView name = (TextView) c[4], sub = (TextView) c[5];
            name.setText(g.name);
            // titles off: the space stays (rows keep their height, as on the board)
            name.setVisibility(titles ? View.VISIBLE : View.INVISIBLE);
            sub.setVisibility(titles ? View.VISIBLE : View.INVISIBLE);
            ui.badges((FrameLayout) c[6], withoutMarks(g));
            Favorites.mark((FrameLayout) c[6], Favorites.is(g));
            boolean streamed = Library.isStreamed(g.platform);
            boolean tv = Library.worksOnThisTv(g.platform);
            // "🇺🇸 EN · Streamed": region and language (short), then how it plays; the console name (when the
            // cover doesn't show it) goes last so it's what gets cut on a narrow line, not how it plays
            List<String> line = new ArrayList<>();
            String m = marks(g.marks);
            if (!m.isEmpty()) line.add(m);
            if (streamed) line.add("Streamed");
            else if (tv) line.add("On " + Device.here(SearchActivity.this));
            else if (Library.streamsKnown()) line.add("Can't play here");
            if (!ui.showConsole && !g.platformName.isEmpty()) line.add(g.platformName);
            sub.setText(TextUtils.join(" · ", line));
            ((TextView) c[2]).setText(g.cover.isEmpty() ? g.name : "");
            Library.cover(SearchActivity.this, (ImageView) c[1], g.cover, cw, ch);
            mark(convert, grid.hasFocus() && grid.getSelectedItemPosition() == pos);
            return convert;
        }

        void mark(View v, boolean on) {
            if (v == null || !(v.getTag() instanceof Object[])) return;
            Object[] c = (Object[]) v.getTag();
            ((View) c[3]).setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            float s = on ? Look.FOCUS_SCALE : 1f;
            ((View) c[0]).animate().scaleX(s).scaleY(s).setDuration(Look.FOCUS_MS).setInterpolator(Look.EASE).start();
        }
    }

    // ---- keys ----------------------------------------------------------------------------------------

    private boolean inBar(View v) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            if (p == topBar || (bar != null && (p == bar.compact || p == bar.tabs))) return true;
        }
        return false;
    }

    private int selected() {
        int pos = getCurrentFocus() == grid ? grid.getSelectedItemPosition() : -1;
        return pos >= 0 && pos < results.size() ? pos : -1;
    }

    /** A result cell's frame for the game's heart, or null. */
    private static View hearts(View cell) {
        return cell != null && cell.getTag() instanceof Object[] ? (View) ((Object[]) cell.getTag())[6] : null;
    }

    @Override
    protected boolean keys(KeyEvent e) {
        int k = e.getKeyCode();
        if (edit != null && getCurrentFocus() == edit) {
            // by finger, typing in the field: letters, delete and Enter are the field's own (cursor, selection, paste)
            int ch = e.getUnicodeChar();
            if (k == KeyEvent.KEYCODE_DEL || k == KeyEvent.KEYCODE_FORWARD_DEL || k == KeyEvent.KEYCODE_ENTER
                    || (ch > 0 && !Character.isISOControl(ch))) return super.keys(e);
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            // a real keyboard (or a phone remote's keyboard) types straight in
            int ch = e.getUnicodeChar();
            if (ch > 0 && !e.isCtrlPressed() && !Character.isISOControl(ch)
                    && e.getDevice() != null && e.getDevice().getKeyboardType() == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC) {
                type(String.valueOf((char) ch).toLowerCase(java.util.Locale.getDefault()));
                return true;
            }
            if ((k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) && inBar(getCurrentFocus())) {
                // Left and Right stay in the top bar (past its ends they would drop into the keyboard)
                View next = getCurrentFocus().focusSearch(k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT);
                if (!inBar(next)) return true;
            }
            if (k == KeyEvent.KEYCODE_DEL) { backspace(); return true; }
            if (k == KeyEvent.KEYCODE_SEARCH && mic != null) { // the remote's voice / search button
                if (e.getRepeatCount() == 0) voice(); // (held: once)
                return true;
            }
            // Search is the last stop of the library's LB / RB bar: either one goes back to the tabs
            if (k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1) {
                // LB steps back to Collections, RB wraps round to Home
                LibraryActivity.wantTab = k == KeyEvent.KEYCODE_BUTTON_L1 ? LibraryActivity.TABS.length - 1 : 0;
                finish();
                return true;
            }
            if (k == KeyEvent.KEYCODE_BUTTON_X) {
                // on a result: its quick menu; anywhere else X deletes a letter
                int pos = selected();
                if (pos >= 0) QuickActions.show(this, store, results.get(pos), null, hearts(grid.getSelectedView()));
                else backspace();
                return true;
            }
        }
        if (k == KeyEvent.KEYCODE_BUTTON_Y) {
            int pos = selected();
            if (e.getAction() == KeyEvent.ACTION_UP && pos >= 0) {
                Favorites.toggle(this, store, results.get(pos), hearts(grid.getSelectedView()));
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_SEARCH && mic != null) return true; // (its key-up; without voice it passes on)
        return super.keys(e);
    }
}
