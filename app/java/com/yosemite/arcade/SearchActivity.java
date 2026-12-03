package com.yosemite.arcade;

import android.content.Intent;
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
 * scroll (RomM's own relevance order). OK on a result opens its game page, Y plays it, X or a long OK is its
 * quick menu.
 */
public class SearchActivity extends TvActivity {

    private static final int REQ_VOICE = 7;
    private static final int PAGE = 60; // results per request: ten rows of six
    private static final int COLS = 6;
    private static final float CW = 181, CH = 254; // a result's cover (board .sres)

    private Store store;
    private LibraryUi ui;
    private View topBar;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final StringBuilder query = new StringBuilder();
    private TextView fieldText, title, hint, body;
    private LinearLayout recent, controls;
    private TextView filtersCount;
    private View mic, firstKey;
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
    private int textGen, resGen;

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

    @Override
    protected void onResume() {
        super.onResume();
        if (recent != null) showRecent();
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
        ui.updateClick = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "about"));
        LibraryActivity.Data lib = LibraryActivity.lastData();
        ui.togetherCount = lib == null ? 0 : lib.playing.size();
        TextView[] tabs = new TextView[LibraryActivity.TABS.length];
        LibraryUi.Bar bar = new LibraryUi.Bar();
        bar.tabs = LibraryActivity.TABS;
        bar.open = 3;
        bar.pick = i -> { LibraryActivity.wantTab = i; finish(); };
        bar.search = () -> { };
        bar.settings = () -> startActivity(new Intent(this, SettingsActivity.class));
        topBar = ui.topBar(bar, tabs);
        content.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(150), Gravity.TOP));

        // ---- left: field with the mic, keyboard, recent searches (470 wide)
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ui.px(470), ViewGroup.LayoutParams.MATCH_PARENT);
        ll.setMargins(ui.px(96), ui.px(150), 0, 0);
        content.addView(left, ll);
        left.addView(ui.eyebrow("Search your library"));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(80));
        fl.topMargin = ui.px(14);
        left.addView(field(), fl);

        // keyboard: A-Z, 0-9 in rows of six, then Space (3 wide), delete, Clear (2 wide)
        String keys = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        LinearLayout row = null;
        for (int i = 0; i < keys.length(); i++) {
            if (i % COLS == 0) {
                row = keyRow(left, i == 0);
            }
            final String c = String.valueOf(Character.toLowerCase(keys.charAt(i)));
            TextView k = key(String.valueOf(keys.charAt(i)), 70, 24, () -> type(c));
            addKey(row, k);
            if (i < COLS && mic != null) k.setNextFocusUpId(mic.getId());
            if (firstKey == null) firstKey = k;
        }
        row = keyRow(left, false);
        addKey(row, key("Space", 230, 20, () -> type(" ")));
        addKey(row, key("⌫", 70, 24, this::backspace));
        addKey(row, key("Clear", 150, 20, this::clear));

        TextView rh = ui.eyebrow("Recent");
        LinearLayout.LayoutParams rhl = LibraryUi.wrap();
        rhl.topMargin = ui.px(26) - in;
        left.addView(rh, rhl);
        recent = new LinearLayout(this);
        recent.setOrientation(LinearLayout.VERTICAL);
        recent.setClipChildren(false);
        recent.setClipToPadding(false);
        LinearLayout.LayoutParams recl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        recl.topMargin = ui.px(12) - in;
        recl.leftMargin = -in;
        left.addView(recent, recl);
        showRecent();

        // ---- right: Console + Filters, the title line, results (gap 50 after the keyboard column)
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setClipChildren(false);
        right.setClipToPadding(false);
        FrameLayout.LayoutParams rpl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rpl.setMargins(ui.px(96 + 470 + 50), ui.px(150), ui.px(96), 0);
        content.addView(right, rpl);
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
        bl.topMargin = ui.px(16);
        right.addView(body, bl);

        grid = new GridView(this);
        grid.setNumColumns(COLS);
        grid.setColumnWidth(ui.px(CW));
        grid.setStretchMode(GridView.NO_STRETCH);
        grid.setHorizontalSpacing(ui.px(24));
        grid.setVerticalSpacing(ui.px(24));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setPadding(ui.px(10), ui.px(16), ui.px(10), ui.px(120));
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        adapter = new ResultAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> { if (pos < results.size()) open(results.get(pos)); });
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            if (pos < results.size()) QuickActions.show(this, store, results.get(pos), null);
            return true;
        });
        grid.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            View last;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (last != null && last != v) adapter.mark(last, false);
                if (grid.hasFocus()) adapter.mark(v, true);
                last = v;
                if (pos >= results.size() - 2 * COLS) loadMore();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        grid.setOnFocusChangeListener((v, has) -> { View s = grid.getSelectedView(); if (s != null) adapter.mark(s, has); });
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ui.px(COLS * CW + (COLS - 1) * 24 + 20), 0, 1);
        gl.topMargin = ui.px(14 + 6 - 16);
        gl.leftMargin = -ui.px(10);
        right.addView(grid, gl);

        ui.mountHints(root, content, "OK", "Type / open", "X", "Delete", "Keyboard", "Types straight in", "LB RB", "Tabs", "Back", "Home");
        showQuery();
        showEmpty();
        if (firstKey != null) firstKey.requestFocus();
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
        boolean voice = !getPackageManager().queryIntentActivities(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isEmpty();
        if (voice) {
            ImageView m = new ImageView(this);
            m.setId(View.generateViewId());
            m.setImageDrawable(Icons.draw(Icons.I.MIC, LibraryUi.TEXT, ui.px(26)));
            m.setScaleType(ImageView.ScaleType.CENTER);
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
        ui.clickable(k, r);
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
        filtersCount = ui.text("", 16, Look.WHITE, 700);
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

    /** The Console box (.ctl): All, then the consoles with matches, each with its count; as many as fit. */
    private void buildConsoles() {
        boolean hadFocus = controls.getChildAt(0).hasFocus();
        boolean typed = !shownQuery.isEmpty();
        List<ConsoleCount> shown = new ArrayList<>();
        // what fits beside Filters: the box's own parts, then each option's text + padding
        Paint p = new Paint();
        p.setTypeface(Look.font(700));
        p.setTextSize(ui.px(19));
        float room = ui.px(1208 - 200 - 16) - ui.px(22 + 22 + 9 + 14 + 8 + 14) - p.measureText("Console");
        room -= p.measureText("All " + Math.max(0, allTotal)) + ui.px(48);
        ConsoleCount picked = null;
        for (ConsoleCount c : consoles) if (c.id == consoleId) picked = c;
        if (picked != null) room -= p.measureText(picked.name + " " + picked.count) + ui.px(48);
        for (ConsoleCount c : consoles) {
            if (c == picked) { shown.add(c); continue; }
            float w = p.measureText(c.name + " " + c.count) + ui.px(48);
            if (w > room) continue;
            room -= w;
            shown.add(c);
        }
        String[] names = new String[shown.size() + 1];
        names[0] = "All";
        int on = 0;
        for (int i = 0; i < shown.size(); i++) {
            names[i + 1] = shown.get(i).name;
            if (shown.get(i).id == consoleId) on = i + 1;
        }
        if (on == 0) consoleId = 0;
        final List<ConsoleCount> opts = shown;
        LinearLayout seg = ui.seg(names, on, LibraryUi.SEG_BOX, i -> pickConsole(i == 0 ? 0 : opts.get(i - 1).id));
        if (typed && allTotal >= 0) ui.segCount((TextView) seg.getChildAt(0), allTotal);
        for (int i = 0; i < shown.size(); i++) if (shown.get(i).count >= 0) ui.segCount((TextView) seg.getChildAt(i + 1), shown.get(i).count);
        View box = ui.labelBox(Icons.I.PAD, "Console", seg);
        controls.removeViewAt(0);
        controls.addView(box, 0, LibraryUi.wrap());
        if (hadFocus) seg.getChildAt(on).requestFocus();
    }

    private void pickConsole(int id) {
        if (id == consoleId) return;
        consoleId = id;
        if (shownQuery.isEmpty()) return;
        loadResults(shownQuery);
    }

    private void showRecent() {
        recent.removeAllViews();
        int in = ui.inset();
        int room = ui.px(470) + 2 * in;
        LinearLayout row = null;
        int used = 0, rows = 0;
        for (final String q : store.recentSearches()) {
            TextView t = ui.chipI(null, q, LibraryUi.C_44, () -> { query.setLength(0); query.append(q); showQuery(); search(); });
            t.setMaxWidth(room);
            t.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int w = Math.min(room, t.getMeasuredWidth());
            int gap = ui.px(14) - 2 * in;
            if (row == null || used + gap + w > room) {
                if (rows == 2) break; // two rows at most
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
        try {
            startActivityForResult(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a game's name"), REQ_VOICE);
        } catch (Exception e) {
            Toasts.show(this, "Voice search isn't available on this TV");
        }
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
        final int tg = ++textGen, rg = ++resGen;
        if (q.isEmpty()) {
            shownQuery = "";
            resetResults();
            keepFocus();
            consoles.clear();
            allTotal = -1;
            buildConsoles();
            showEmpty();
            return;
        }
        loading = true;
        setTitle("Searching for “" + q + "”…", "");
        body.setVisibility(View.GONE);
        final SearchFilters f = snapshot();
        final int wantConsole = consoleId;
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            if (b == null) { runOnUiThread(() -> { if (tg == textGen) showUnreachable(q); }); return; }
            Library.streamed(b); // which consoles play here (Playable here)
            Map<String, Integer> ids = SearchFilters.platforms(b);
            Page all = fetch(b, q, f, 0, ids, PAGE, 0);
            boolean whole = false;
            if (!all.failed && all.games.isEmpty() && q.contains(" ")) {
                // nothing: ask for the longest word and keep names holding every word, punctuation ignored
                String longest = "";
                for (String w : q.split("\\s+")) if (w.length() > longest.length()) longest = w;
                Page wide = fetch(b, longest, f, 0, ids, 120, 0);
                String[] words = plain(q).split(" ");
                for (Library.Game g : wide.games) {
                    String n = plain(g.name);
                    boolean every = true;
                    for (String w : words) if (!w.isEmpty() && !n.contains(w)) { every = false; break; }
                    if (every) all.games.add(g);
                }
                all.total = all.games.size();
                whole = true;
            }
            if (all.failed) { runOnUiThread(() -> { if (tg == textGen) showUnreachable(q); }); return; }
            rank(all.games);
            if (all.raw >= all.total) whole = true;
            // the consoles in these matches, most matches first (exact when the page holds every match)
            final List<ConsoleCount> found = countIn(all.games, ids);
            final boolean exact = whole;
            final boolean wholeFinal = whole;
            final Page first = all;
            runOnUiThread(() -> {
                if (tg != textGen || isFinishing()) return;
                shownQuery = q;
                allTotal = first.total;
                consoles.clear();
                consoles.addAll(found);
                if (!exact) for (ConsoleCount c : consoles) c.count = -1; // counts follow
                boolean keep = false;
                for (ConsoleCount c : consoles) if (c.id == wantConsole) keep = true;
                if (!keep) consoleId = 0;
                buildConsoles();
                if (consoleId == 0) {
                    showResults(first, wholeFinal, true);
                } else {
                    loadResults(q);
                }
            });
            if (exact) return;
            // more matches than one page: ask RomM how many each console holds (the biggest few)
            final List<ConsoleCount> counted = new ArrayList<>();
            for (int i = 0; i < found.size(); i++) {
                if (tg != textGen) return;
                ConsoleCount c = found.get(i);
                if (i >= 8 && c.id != wantConsole) continue;
                Page one = fetch(b, q, f, c.id, ids, 1, 0);
                if (one.failed) continue;
                ConsoleCount n = new ConsoleCount();
                n.slug = c.slug;
                n.name = c.name;
                n.id = c.id;
                n.count = one.total;
                counted.add(n);
            }
            Collections.sort(counted, (x, y) -> y.count - x.count);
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
        final SearchFilters f = snapshot();
        final Store.Server s = store.active();
        loading = true;
        setTitle("Searching for “" + q + "”…", "");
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

    private void resetResults() {
        results.clear();
        covered.clear();
        total = fetched = 0;
        loading = false;
        wholeList = false;
        unreachable = false;
        adapter.notifyDataSetChanged();
    }

    /** The grid emptied under the focus: back to the keyboard. */
    private void keepFocus() {
        if (results.isEmpty() && firstKey != null && (grid.hasFocus() || getCurrentFocus() == null)) firstKey.requestFocus();
    }

    /** Shows a page: fresh (replaces) or the next one (appended, versions already shown left out). */
    private void showResults(Page p, boolean whole, boolean fresh) {
        if (fresh) resetResults(); // (keepFocus below, once the new page is in)
        loading = false;
        fetched += p.raw;
        total = p.total;
        wholeList = whole;
        for (Library.Game g : p.games) {
            if (covered.contains(g.id)) continue;
            results.add(g);
            covered.add(g.id);
            for (int id : g.others) covered.add(id);
        }
        if (wholeList) total = results.size();
        adapter.notifyDataSetChanged();
        keepFocus();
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
        StringBuilder h = new StringBuilder("best match first");
        for (String s : parts) h.append(" · ").append(s);
        setTitle("Games matching “" + q + "” · " + String.format(java.util.Locale.getDefault(), "%,d", total)
                + (on != null ? " on " + on : ""), h.toString());
    }

    private void setTitle(String t, String h) {
        title.setText(t);
        hint.setText(h);
    }

    /** Nothing typed: how big the library is, and how to search. */
    private void showEmpty() {
        if (!query.toString().trim().isEmpty() || title == null) return;
        int n = SearchFilters.libraryTotal();
        setTitle(n > 0 ? "Type to search " + String.format(java.util.Locale.getDefault(), "%,d", n) + " games" : "Type to search your library", "");
        body.setText("Results appear as you type. A real keyboard or the remote’s voice button works too.");
        body.setVisibility(View.VISIBLE);
    }

    private void showUnreachable(String q) {
        loading = false;
        resetResults();
        keepFocus();
        unreachable = true;
        setTitle("Can't reach your server", "");
        body.setText("Searching for “" + q + "” needs your server. Check the connection, then type again.");
        body.setVisibility(View.VISIBLE);
    }

    /** Lower case, letters and digits only, single spaces: "Link's Awakening" -> "links awakening". */
    private static String plain(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("['’`]", "").replaceAll("[^a-z0-9]+", " ").trim();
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

    /** Region / language marks for the line under a cover, as Settings asks (flag + language, language, off). */
    private String marks(String m) {
        int mode = UiPrefs.coverLanguage(this);
        if (m == null || m.isEmpty() || mode == UiPrefs.LANG_OFF) return "";
        if (mode == UiPrefs.LANG_FLAG) return m;
        int dot = m.indexOf(" · ");
        if (dot >= 0) return m.substring(dot + 3);
        return !m.isEmpty() && m.codePointAt(0) >= 0x1F000 ? "" : m; // only flags: nothing left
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
                col.addView(box, new LinearLayout.LayoutParams(ui.px(CW), ui.px(CH)));
                TextView name = ui.line("", 20, LibraryUi.TEXT, false);
                name.setTypeface(Look.font(500));
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ui.px(CW), ViewGroup.LayoutParams.WRAP_CONTENT);
                nl.topMargin = ui.px(10);
                col.addView(name, nl);
                TextView sub = ui.line("", 18, LibraryUi.MUTED, false);
                sub.setTypeface(Look.font(400));
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ui.px(CW), ViewGroup.LayoutParams.WRAP_CONTENT);
                sl.topMargin = ui.px(4);
                col.addView(sub, sl);
                col.setLayoutParams(new AbsListView.LayoutParams(ui.px(CW), ViewGroup.LayoutParams.WRAP_CONTENT));
                col.setTag(new Object[]{box, art, noArt, ring, name, sub, marks});
                convert = col;
            }
            Object[] c = (Object[]) convert.getTag();
            Library.Game g = results.get(pos);
            TextView name = (TextView) c[4], sub = (TextView) c[5];
            name.setText(g.name);
            name.setVisibility(titles ? View.VISIBLE : View.GONE);
            sub.setVisibility(titles ? View.VISIBLE : View.GONE);
            ui.badges((FrameLayout) c[6], withoutMarks(g));
            boolean streamed = Library.isStreamed(g.platform);
            boolean tv = Library.worksOnThisTv(g.platform);
            // "🇺🇸 En · Streamed": region and language, then how it plays (the cover shows the console)
            List<String> line = new ArrayList<>();
            String m = marks(g.marks);
            if (!m.isEmpty()) line.add(m);
            if (!ui.showConsole && !g.platformName.isEmpty()) line.add(g.platformName);
            if (streamed) line.add("Streamed");
            else if (tv) line.add("On this TV");
            else if (Library.streamsKnown()) line.add("Can't play here");
            sub.setText(TextUtils.join(" · ", line));
            ((TextView) c[2]).setText(g.cover.isEmpty() ? g.name : "");
            Library.picture(SearchActivity.this, (ImageView) c[1], g.cover, ui.px(CW), ui.px(CH));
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
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) if (p == topBar) return true;
        return false;
    }

    private int selected() {
        int pos = getCurrentFocus() == grid ? grid.getSelectedItemPosition() : -1;
        return pos >= 0 && pos < results.size() ? pos : -1;
    }

    @Override
    public void onBackPressed() {
        LibraryActivity.wantTab = 0; // Back: Home (hints bar)
        super.onBackPressed();
    }

    @Override
    protected boolean keys(KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            // a real keyboard (or a phone remote's keyboard) types straight in
            int ch = e.getUnicodeChar();
            if (ch > 0 && !e.isCtrlPressed() && (Character.isLetterOrDigit(ch) || ch == ' ' || ch == '-' || ch == '\'' || ch == ':')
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
            if (k == KeyEvent.KEYCODE_SEARCH && mic != null) { voice(); return true; } // the remote's voice / search button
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
                if (pos >= 0) QuickActions.show(this, store, results.get(pos), null);
                else backspace();
                return true;
            }
        }
        if (k == KeyEvent.KEYCODE_BUTTON_Y) {
            int pos = selected();
            if (e.getAction() == KeyEvent.ACTION_UP && pos >= 0) Library.play(this, store, results.get(pos));
            return true;
        }
        if (k == KeyEvent.KEYCODE_SEARCH) return true;
        return super.keys(e);
    }
}
