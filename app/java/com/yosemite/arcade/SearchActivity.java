package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Search the library (board "Search"): an on-screen keyboard for the remote or a controller (a real
 * keyboard types too), voice search, recent searches, console / played / favorite filters, and results as
 * you type (RomM's name search). OK on a result opens its game page, Y or a long OK plays it.
 */
public class SearchActivity extends TvActivity {

    private static final int REQ_VOICE = 7;

    private Store store;
    private LibraryUi ui;
    private View topBar;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final StringBuilder query = new StringBuilder();
    private TextView field, heading;
    private LinearLayout recent, chips;
    private GridView grid;
    private final List<Library.Game> results = new ArrayList<>();
    private ResultAdapter adapter;
    private String filter = ""; // extra query: platform_ids=.. / favorite=true / last_played=true
    private int filterIndex;
    private int gen;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        build();
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);

        // the library's own top bar, with Search as the open tab: Home / Consoles / Collections go back there
        Store.Server srv = store.active();
        String found = store.updateFound();
        ui.updateLabel = found.isEmpty() || Updates.compare(found, BuildInfo.VERSION) <= 0 ? null : "Update " + found;
        ui.updateClick = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "about"));
        LibraryActivity.Data lib = LibraryActivity.lastData();
        ui.togetherCount = lib == null ? 0 : lib.playing.size();
        TextView[] tabs = new TextView[LibraryActivity.TABS.length];
        View bar = ui.topBar(srv == null || srv.name == null || srv.name.trim().isEmpty() || srv.name.matches("[0-9.:]+") ? "RomM" : srv.name.trim(), false, LibraryActivity.TABS, tabs,
                i -> { LibraryActivity.wantTab = i; finish(); },
                () -> { },
                () -> startActivity(new Intent(this, SettingsActivity.class)));
        for (TextView t : tabs) ui.styleTab(t, false);
        View here = bar.findViewWithTag("search");
        if (here instanceof TextView) {
            ui.styleTab((TextView) here, true);
            ((TextView) here).setCompoundDrawables(null, null, null, null); // the open tab is plain text, like the others
            ((TextView) here).setPadding(ui.px(28), 0, ui.px(28), 0);
        }
        FrameLayout.LayoutParams barl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(64), Gravity.TOP);
        barl.setMargins(ui.px(96), ui.px(36), ui.px(96), 0);
        root.addView(bar, barl);
        topBar = bar;

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ui.px(600), ViewGroup.LayoutParams.MATCH_PARENT);
        ll.setMargins(ui.px(96), ui.px(132), 0, 0);
        root.addView(left, ll);
        TextView eye = ui.text("SEARCH YOUR LIBRARY", 17, LibraryUi.EYEBROW, true);
        eye.setLetterSpacing(0.16f);
        left.addView(eye);
        field = ui.text("", 36, LibraryUi.TEXT, true);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setSingleLine(true);
        android.graphics.drawable.Drawable mag = Icons.line(Icons.SEARCH, 0xFFE2CCFF, 2f);
        mag.setBounds(0, 0, ui.px(30), ui.px(30));
        field.setCompoundDrawables(mag, null, null, null);
        field.setCompoundDrawablePadding(ui.px(16));
        field.setPadding(ui.px(26), 0, ui.px(26), 0);
        field.setBackground(ui.round(LibraryUi.CARD, 24));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(84));
        fl.topMargin = ui.px(22);
        left.addView(field, fl);
        showQuery();

        // keyboard: a-z, 0-9 in six rows of six, then space / delete / clear / voice
        String keys = "abcdefghijklmnopqrstuvwxyz0123456789";
        LinearLayout row = null;
        View firstKey = null;
        for (int i = 0; i < keys.length(); i++) {
            if (i % 6 == 0) {
                row = new LinearLayout(this);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(64));
                rl.topMargin = ui.px(i == 0 ? 22 : 10);
                left.addView(row, rl);
            }
            final char c = keys.charAt(i);
            TextView k = key(String.valueOf(Character.toUpperCase(c)), () -> type(String.valueOf(c)));
            LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i % 6 > 0) kl.leftMargin = ui.px(10);
            row.addView(k, kl);
            if (firstKey == null) firstKey = k;
        }
        while (row != null && row.getChildCount() < 6) {
            LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            kl.leftMargin = ui.px(10);
            row.addView(new View(this), kl);
        }
        LinearLayout tools = new LinearLayout(this);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(64));
        tl.topMargin = ui.px(10);
        left.addView(tools, tl);
        tools.addView(key("Space", () -> type(" ")), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2));
        addTool(tools, key("⌫", this::backspace), 1);
        addTool(tools, key("Clear", this::clear), 1);
        boolean voice = !getPackageManager().queryIntentActivities(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isEmpty();
        if (voice) {
            TextView v = key("Voice", this::voice);
            v.setBackground(ui.pill(LibraryUi.ACCENT, LibraryUi.ACCENT, 16));
            addTool(tools, v, 1.3f);
        }

        TextView rh = ui.text("RECENT", 15, LibraryUi.DIM, true);
        rh.setLetterSpacing(0.13f);
        LinearLayout.LayoutParams rhl = LibraryUi.wrap();
        rhl.topMargin = ui.px(30);
        left.addView(rh, rhl);
        recent = new LinearLayout(this);
        LinearLayout.LayoutParams recl = LibraryUi.wrap();
        recl.topMargin = ui.px(12);
        left.addView(recent, recl);
        showRecent();

        // right: filters, heading, results
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams rpl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rpl.setMargins(ui.px(780), ui.px(132), ui.px(96), 0);
        root.addView(right, rpl);
        chips = new LinearLayout(this);
        right.addView(chips, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(50)));
        buildChips();
        heading = ui.text("Type a name: results show up as you type", 26, LibraryUi.TEXT, true);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(26);
        right.addView(heading, hl);
        grid = new GridView(this);
        grid.setNumColumns(5);
        grid.setColumnWidth(ui.px(180));
        grid.setStretchMode(GridView.STRETCH_SPACING);
        grid.setVerticalSpacing(ui.px(26));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setPadding(ui.px(10), ui.px(16), ui.px(10), ui.px(140));
        grid.setVerticalScrollBarEnabled(false);
        adapter = new ResultAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> open(results.get(pos)));
        grid.setOnItemLongClickListener((p, v, pos, id) -> { QuickActions.show(this, store, results.get(pos), null); return true; });
        grid.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            View last;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (last != null) adapter.mark(last, false);
                if (grid.hasFocus()) adapter.mark(v, true);
                last = v;
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        grid.setOnFocusChangeListener((v, has) -> { View s = grid.getSelectedView(); if (s != null) adapter.mark(s, has); });
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        gl.topMargin = ui.px(10);
        gl.leftMargin = -ui.px(10);
        right.addView(grid, gl);
        if (firstKey != null) firstKey.requestFocus();
    }

    private TextView key(String label, Runnable r) {
        TextView k = ui.text(label, label.length() == 1 ? 24 : 20, LibraryUi.TEXT, true);
        k.setGravity(Gravity.CENTER);
        k.setBackground(ui.pill(LibraryUi.CARD, LibraryUi.TEXT, 16));
        k.setOnFocusChangeListener((v, has) -> ((TextView) v).setTextColor(has ? LibraryUi.DARK_TEXT : LibraryUi.TEXT));
        k.setFocusable(true);
        k.setClickable(true);
        k.setOnClickListener(v -> r.run());
        return k;
    }

    private void addTool(LinearLayout tools, View v, float weight) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        l.leftMargin = ui.px(10);
        tools.addView(v, l);
    }

    private void buildChips() {
        chips.removeAllViews();
        List<String[]> opts = new ArrayList<>();
        opts.add(new String[]{"All consoles", ""});
        LibraryActivity.Data d = LibraryActivity.lastData();
        if (d != null) for (int i = 0; i < Math.min(3, d.consoles.size()); i++) {
            LibraryActivity.Console c = d.consoles.get(i);
            opts.add(new String[]{c.name, "platform_ids=" + c.id});
        }
        opts.add(new String[]{"Played", "last_played=true"});
        opts.add(new String[]{"Favorites", "favorite=true"});
        for (int i = 0; i < opts.size(); i++) {
            final int idx = i;
            final String f = opts.get(i)[1];
            TextView o = ui.option(opts.get(i)[0], i == filterIndex, () -> { filterIndex = idx; filter = f; buildChips(); search(); focusChip(idx); });
            o.setTag("chip" + i);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            if (i > 0) l.leftMargin = ui.px(10);
            chips.addView(o, l);
        }
    }

    private void focusChip(int i) {
        View v = chips.findViewWithTag("chip" + i);
        if (v != null) v.requestFocus();
    }

    private void showRecent() {
        recent.removeAllViews();
        for (final String q : store.recentSearches()) {
            TextView t = ui.chip(null, q, () -> { query.setLength(0); query.append(q); showQuery(); search(); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(46));
            if (recent.getChildCount() > 0) l.leftMargin = ui.px(10);
            recent.addView(t, l);
            if (recent.getChildCount() >= 4) break;
        }
    }

    // ---- typing ------------------------------------------------------------------------------------

    private void showQuery() {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(query);
        int st = sb.length();
        sb.append("|");
        sb.setSpan(new android.text.style.ForegroundColorSpan(LibraryUi.EYEBROW), st, sb.length(), 0);
        field.setText(sb);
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
            android.widget.Toast.makeText(this, "Voice search isn't available on this TV", android.widget.Toast.LENGTH_SHORT).show();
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

    // ---- results -----------------------------------------------------------------------------------

    private void search() {
        main.removeCallbacks(searchNow);
        final String q = query.toString().trim();
        final int my = ++gen;
        if (q.isEmpty()) {
            results.clear();
            adapter.notifyDataSetChanged();
            heading.setText("Type a name: results show up as you type");
            return;
        }
        heading.setText("Searching for “" + q + "”…");
        final String f = filter;
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            List<Library.Game> got = b == null ? new ArrayList<>() : Library.gamesOnce(b + "/api/roms?search_term=" + Library.enc(q)
                    + "&limit=60&" + Library.GROUPED + (f.isEmpty() ? "" : "&" + f)); // no order: RomM ranks a search by relevance
            if (got.isEmpty() && b != null && q.trim().contains(" ")) {
                // nothing: ask for the longest word and keep names holding every word, punctuation ignored
                String longest = "";
                for (String w : q.trim().split("\\s+")) if (w.length() > longest.length()) longest = w;
                List<Library.Game> wide = Library.gamesOnce(b + "/api/roms?search_term=" + Library.enc(longest)
                        + "&limit=120&" + Library.GROUPED + (f.isEmpty() ? "" : "&" + f));
                String[] words = plain(q).split(" ");
                for (Library.Game g : wide) {
                    String n = plain(g.name);
                    boolean all = true;
                    for (String w : words) if (!w.isEmpty() && !n.contains(w)) { all = false; break; }
                    if (all) got.add(g);
                }
            }
            rank(got, q);
            runOnUiThread(() -> {
                if (my != gen || isFinishing()) return;
                results.clear();
                results.addAll(got);
                adapter.notifyDataSetChanged();
                heading.setText(got.isEmpty() ? "Nothing matches “" + q + "”" + (f.isEmpty() ? "" : " with this filter")
                        : "Games matching “" + q + "”" + (got.size() >= 60 ? " · top 60" : " · " + got.size()));
            });
        });
    }

    /** Unmatched files named only by an ID (such as 3DS title IDs) go after real names. Keeps 60. */
    /** Lower case, letters and digits only, single spaces: "Link's Awakening" -> "links awakening". */
    private static String plain(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("['’`]", "").replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static void rank(List<Library.Game> games, String q) {
        final String ql = q.toLowerCase(java.util.Locale.ROOT);
        // RomM's own relevance order stays; only names that are just an ID go to the end (a stable sort)
        java.util.Collections.sort(games, (a, b) -> (a.name.matches("^[0-9A-Fa-f]{8,}.*") ? 1 : 0)
                - (b.name.matches("^[0-9A-Fa-f]{8,}.*") ? 1 : 0));
        while (games.size() > 60) games.remove(games.size() - 1);
    }


    private void open(Library.Game g) {
        String q = query.toString().trim();
        if (!q.isEmpty()) { store.addRecentSearch(q); showRecent(); }
        Library.openPage(this, g.id);
    }

    private final class ResultAdapter extends BaseAdapter {
        @Override public int getCount() { return results.size(); }
        @Override public Object getItem(int i) { return results.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View convert, ViewGroup parent) {
            if (convert == null) {
                LinearLayout col = new LinearLayout(SearchActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setClipChildren(false);
                FrameLayout box = new FrameLayout(SearchActivity.this);
                box.setBackground(ui.round(LibraryUi.CHIP, 14));
                ImageView art = new ImageView(SearchActivity.this);
                art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                art.setClipToOutline(true);
                art.setOutlineProvider(ui.outline(14));
                box.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                TextView noArt = ui.text("", 20, LibraryUi.MUTED, true);
                noArt.setGravity(Gravity.CENTER);
                noArt.setPadding(ui.px(12), 0, ui.px(12), 0);
                box.addView(noArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                FrameLayout marks = new FrameLayout(SearchActivity.this);
                box.addView(marks, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                View ring = new View(SearchActivity.this);
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
                g.setCornerRadius(ui.px(18));
                g.setStroke(ui.px(4), 0xFFFFFFFF);
                ring.setBackground(g);
                ring.setVisibility(View.INVISIBLE);
                box.addView(ring, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                col.addView(box, new LinearLayout.LayoutParams(ui.px(180), ui.px(252)));
                TextView name = ui.line("", 17, LibraryUi.TEXT, false);
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ui.px(180), ViewGroup.LayoutParams.WRAP_CONTENT);
                nl.topMargin = ui.px(9);
                col.addView(name, nl);
                TextView sub = ui.line("", 14, LibraryUi.DIM, false);
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ui.px(180), ViewGroup.LayoutParams.WRAP_CONTENT);
                sl.topMargin = ui.px(5);
                col.addView(sub, sl);
                col.setLayoutParams(new AbsListView.LayoutParams(ui.px(180), ViewGroup.LayoutParams.WRAP_CONTENT));
                col.setTag(new Object[]{box, art, noArt, ring, name, sub, marks});
                convert = col;
            }
            Object[] c = (Object[]) convert.getTag();
            Library.Game g = results.get(pos);
            ((TextView) c[4]).setText(g.name);
            ui.badges((FrameLayout) c[6], g);
            boolean streamed = Library.isStreamed(g.platform);
            boolean tv = Library.worksOnThisTv(g.platform);
            // how it plays first (a long console name used to push it off the end); the cover shows the console too
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            if (streamed || tv) {
                sb.append(streamed ? "Streamed" : "On this TV");
                sb.setSpan(new android.text.style.ForegroundColorSpan(streamed ? LibraryUi.EYEBROW : LibraryUi.GREEN), 0, sb.length(), 0);
                sb.append(" · ");
            }
            sb.append(g.platformName);
            ((TextView) c[5]).setText(sb);
            ((TextView) c[2]).setText(g.cover.isEmpty() ? g.name : "");
            Library.picture(SearchActivity.this, (ImageView) c[1], g.cover, ui.px(180), ui.px(252));
            mark(convert, grid.hasFocus() && grid.getSelectedItemPosition() == pos);
            return convert;
        }

        void mark(View v, boolean on) {
            if (v == null || !(v.getTag() instanceof Object[])) return;
            Object[] c = (Object[]) v.getTag();
            ((View) c[3]).setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            ((View) c[0]).animate().scaleX(on ? 1.06f : 1f).scaleY(on ? 1.06f : 1f).setDuration(110).start();
        }
    }

    // ---- keys ----------------------------------------------------------------------------------------

    private boolean inBar(View v) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) if (p == topBar) return true;
        return false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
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
            // Search is the last stop of the library's LB / RB bar: either one goes back to the tabs
            if (k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1) {
                // LB steps back to Collections, RB wraps round to Home
                LibraryActivity.wantTab = k == KeyEvent.KEYCODE_BUTTON_L1 ? LibraryActivity.TABS.length - 1 : 0;
                finish();
                return true;
            }
            if (k == KeyEvent.KEYCODE_BUTTON_X) {
                // on a result: its quick menu; anywhere else X deletes a letter
                if (getCurrentFocus() == grid && grid.getSelectedItemPosition() >= 0) QuickActions.show(this, store, results.get(grid.getSelectedItemPosition()), null);
                else backspace();
                return true;
            }
        }
        if (k == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getAction() == KeyEvent.ACTION_UP && getCurrentFocus() == grid && grid.getSelectedItemPosition() >= 0) {
                Library.play(this, store, results.get(grid.getSelectedItemPosition()));
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
