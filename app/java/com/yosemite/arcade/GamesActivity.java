package com.yosemite.arcade;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * A console's games, or a collection's (board "Console page"):
 *   rows       continue playing, favorites, recently added (each ends in View all), for a console
 *   all games  a grid of every game, sorted by name (with an A-Z jump strip), last played or newest
 * LB / RB switch between the two on a console. OK opens the game, Y or a long OK plays it.
 */
public class GamesActivity extends TvActivity {

    private static final String X_TITLE = "title", X_SUB = "sub", X_FILTER = "filter", X_SORT = "sort", X_SLUG = "slug",
            X_PLATFORM = "platform", X_COUNT = "count", X_STREAMED = "streamed", X_ROWS = "rows";
    private static final int PAGE = 60, COLS = 7;

    /** A console's page (starts on its rows). */
    static Intent console(Context c, int platformId, String slug, String name, int count, boolean streamed) {
        return new Intent(c, GamesActivity.class).putExtra(X_TITLE, name).putExtra(X_SLUG, slug)
                .putExtra(X_PLATFORM, platformId).putExtra(X_COUNT, count).putExtra(X_STREAMED, streamed)
                .putExtra(X_FILTER, "platform_ids=" + platformId).putExtra(X_SORT, "name").putExtra(X_ROWS, true);
    }

    /** All games matching a filter (null: everything), as a grid. sort: name, last_played or created_at. */
    static Intent all(Context c, String title, String sub, String filter, String sort) {
        return new Intent(c, GamesActivity.class).putExtra(X_TITLE, title).putExtra(X_SUB, sub)
                .putExtra(X_FILTER, filter).putExtra(X_SORT, sort);
    }

    private Store store;
    private LibraryUi ui;
    private FrameLayout body;
    private String title, slug, filter, sort, sub;
    private int platformId, count;
    private boolean streamed, isConsole, rowsView, favoritesOnly;
    private TextView countLine;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        Intent i = getIntent();
        title = i.getStringExtra(X_TITLE);
        sub = i.getStringExtra(X_SUB);
        slug = i.getStringExtra(X_SLUG);
        filter = i.getStringExtra(X_FILTER);
        sort = i.getStringExtra(X_SORT);
        if (sort == null) sort = "name";
        platformId = i.getIntExtra(X_PLATFORM, 0);
        ui.showConsole = platformId == 0; // one console's page doesn't repeat its icon on every cover
        count = i.getIntExtra(X_COUNT, 0);
        streamed = i.getBooleanExtra(X_STREAMED, false);
        isConsole = slug != null;
        rowsView = i.getBooleanExtra(X_ROWS, false);
        if (filter != null && filter.contains("favorite=true")) favoritesOnly = true;
        build();
    }

    // ---- frame ----------------------------------------------------------------------------------

    private LinearLayout actions;

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        if (isConsole) {
            ImageView art = new ImageView(this);
            art.setScaleType(ImageView.ScaleType.FIT_CENTER);
            art.setElevation(ui.px(6));
            Library.picture(this, art, Library.consoleArt(slug), ui.px(160), ui.px(140));
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ui.px(160), ui.px(140));
            al.rightMargin = ui.px(28);
            head.addView(art, al);
        }
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        TextView eye = ui.text(isConsole ? "CONSOLE" : "GAMES", 17, LibraryUi.EYEBROW, true);
        eye.setLetterSpacing(0.16f);
        names.addView(eye);
        TextView t = ui.line(title, 60, LibraryUi.TEXT, true);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(10);
        names.addView(t, tl);
        countLine = ui.line(headLine(), 19, LibraryUi.MUTED, false);
        LinearLayout.LayoutParams cl = LibraryUi.wrap();
        cl.topMargin = ui.px(10);
        names.addView(countLine, cl);
        head.addView(names, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(actions);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(150), Gravity.TOP);
        hl.setMargins(ui.px(96), ui.px(40), ui.px(96), 0);
        root.addView(head, hl);

        body = new FrameLayout(this);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        bl.topMargin = ui.px(200);
        root.addView(body, bl);
        show();
    }

    private String headLine() {
        if (sub != null) return sub;
        if (!isConsole) return count > 0 ? LibraryUi.games(count) : "";
        String srv = store.active() == null || store.active().name == null || store.active().name.matches("[0-9.:]+")
                ? "your server" : store.active().name;
        return LibraryUi.games(count) + (streamed ? " · streamed from " + srv
                : Library.playsOnTv(slug) ? " · plays on this TV" : "");
    }

    private void show() {
        actions.removeAllViews();
        if (isConsole) {
            actionChip(null, rowsView ? "All games A–Z" : "Rows", () -> { rowsView = !rowsView; if (!rowsView) { sort = "name"; favoritesOnly = false; } show(); });
        }
        actionChip(Icons.SHUFFLE, "Random game", this::randomGame);
        body.removeAllViews();
        if (rowsView) rows(); else grid();
    }

    private void actionChip(String icon, String label, Runnable r) {
        TextView c = ui.chip(icon, label, r);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(52));
        l.leftMargin = ui.px(12);
        actions.addView(c, l);
    }

    private String query() {
        StringBuilder q = new StringBuilder();
        if (filter != null && !filter.isEmpty()) q.append(filter.replace("favorite=true", "")).append('&');
        if (favoritesOnly) q.append("favorite=true&");
        q.append(Library.GROUPED); // one tile per game: its discs, regions and revisions are on its page
        return q.toString().replace("&&", "&").replaceFirst("^&", "");
    }

    // ---- rows ------------------------------------------------------------------------------------

    private void rows() {
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipChildren(false);
        sc.setClipToPadding(false);
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(ui.px(96), ui.px(10), ui.px(96), ui.px(120));
        sc.addView(col);
        body.addView(sc);
        TextView wait = ui.text("Loading…", 22, LibraryUi.MUTED, false);
        col.addView(wait);
        final String base = baseOrNull();
        Library.WORK.execute(() -> {
            String b = base != null ? base : Library.base(store.active());
            if (b == null) { runOnUiThread(() -> wait.setText("Can't reach your server right now")); return; }
            String r = b + "/api/roms?" + query();
            List<Library.Game> played = Library.games(r + "&order_by=last_played&order_dir=desc&limit=20");
            for (Iterator<Library.Game> it = played.iterator(); it.hasNext(); ) if (it.next().lastPlayed == 0) it.remove();
            List<Library.Game> favs = Library.games(r + "&favorite=true&order_by=name&order_dir=asc&limit=20");
            List<Library.Game> added = Library.games(r + "&order_by=created_at&order_dir=desc&limit=20");
            runOnUiThread(() -> {
                if (isFinishing() || !rowsView) return;
                col.removeAllViews();
                View first = null;
                first = gameRow(col, "Continue playing", title + " games you played", played, true, "last_played", first);
                first = gameRow(col, "Favorites", favs.size() + (favs.size() == 1 ? " game" : " games"), favs, false, "favorites", first);
                if (favs.isEmpty()) {
                    LibraryUi.Row r0 = ui.row("Favorites", null, 28);
                    TextView note = ui.text("No favorites here yet. Open a game and pick the heart next to Play.", 19, LibraryUi.MUTED, false);
                    r0.items.addView(note);
                    col.addView(r0.section);
                    gap(col);
                }
                first = gameRow(col, "Recently added", "new " + title + " games", added, false, "created_at", first);
                LibraryUi.Row allRow = ui.row("All games", LibraryUi.games(count) + " · A–Z with a letter jump", 24);
                ui.add(allRow, ui.viewAll("All games A–Z", LibraryUi.games(count), 300, 160, 24, () -> { rowsView = false; sort = "name"; show(); }));
                col.addView(allRow.section);
                if (first == null) first = allRow.items.getChildAt(0);
                first.requestFocus();
            });
        });
    }

    private void gap(LinearLayout col) {
        col.addView(new View(this), new LinearLayout.LayoutParams(1, ui.px(30)));
    }

    private View gameRow(LinearLayout col, String title, String hint, List<Library.Game> games, boolean whenPlayed,
                         String allSort, View first) {
        if (games.isEmpty()) return first;
        LibraryUi.Row r = ui.row(title, hint, 28);
        for (Library.Game g : games) {
            String s = whenPlayed ? StreamScreens.when(g.lastPlayed) : isConsole ? null : g.platformName;
            ui.add(r, ui.cover(g, s, () -> Library.openPage(this, g.id), () -> Library.play(this, store, g)));
        }
        ui.add(r, ui.viewAll("View all", "favorites".equals(allSort) ? "your favorites" : "last_played".equals(allSort)
                ? "by last played" : "newest first", LibraryUi.COVER_W, LibraryUi.COVER_H, 14, () -> {
            rowsView = false;
            favoritesOnly = "favorites".equals(allSort);
            sort = favoritesOnly ? "name" : allSort;
            show();
        }));
        col.addView(r.section);
        gap(col);
        return first != null ? first : r.items.getChildAt(0);
    }

    // ---- all games grid ---------------------------------------------------------------------------

    private GridView gridView;
    private GameAdapter adapter;
    private LinearLayout letters;

    private void grid() {
        LinearLayout opts = new LinearLayout(this);
        opts.setGravity(Gravity.CENTER_VERTICAL);
        opt(opts, "Name A–Z", "name".equals(sort) && !favoritesOnly, () -> { sort = "name"; favoritesOnly = false; show(); }, 0);
        opt(opts, "Last played", "last_played".equals(sort), () -> { sort = "last_played"; favoritesOnly = false; show(); }, 10);
        opt(opts, "Newest", "created_at".equals(sort), () -> { sort = "created_at"; favoritesOnly = false; show(); }, 10);
        if (filter == null || !filter.contains("collection_id")) {
            opt(opts, "Favorites", favoritesOnly, () -> { favoritesOnly = !favoritesOnly; sort = "name"; show(); }, 36);
        }
        FrameLayout.LayoutParams ol = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(56), Gravity.TOP);
        ol.setMargins(ui.px(96), 0, ui.px(96), 0);
        body.addView(opts, ol);

        gridView = new GridView(this);
        gridView.setNumColumns(COLS);
        gridView.setColumnWidth(ui.px(200));
        gridView.setStretchMode(GridView.STRETCH_SPACING);
        gridView.setVerticalSpacing(ui.px(26));
        gridView.setVerticalScrollBarEnabled(false);
        gridView.setClipToPadding(false);
        gridView.setClipChildren(false);
        gridView.setPadding(ui.px(10), ui.px(14), ui.px(10), ui.px(160));
        gridView.setSelector(new android.graphics.drawable.ColorDrawable(0));
        gridView.setDrawSelectorOnTop(false);
        gridView.setFocusable(true);
        adapter = new GameAdapter();
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener((p, v, pos, id) -> { Library.Game g = adapter.at(pos); if (g != null) Library.openPage(this, g.id); });
        gridView.setOnItemLongClickListener((p, v, pos, id) -> { Library.Game g = adapter.at(pos); if (g != null) QuickActions.show(this, store, g, null); return true; });
        gridView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            View lastSel;
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (lastSel != null) adapter.mark(lastSel, false);
                if (gridView.hasFocus()) adapter.mark(v, true);
                lastSel = v;
                markLetter(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        gridView.setOnFocusChangeListener((v, has) -> { View s = gridView.getSelectedView(); if (s != null) adapter.mark(s, has); });
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        gl.setMargins(ui.px(86), ui.px(76), ui.px(176), 0);
        body.addView(gridView, gl);

        letters = new LinearLayout(this);
        letters.setOrientation(LinearLayout.VERTICAL);
        letters.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ui.px(56), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.TOP);
        ll.setMargins(0, ui.px(76), ui.px(96), 0);
        body.addView(letters, ll);

        loadPage(0, true);
        gridView.requestFocus();
    }

    private void opt(LinearLayout row, String label, boolean on, Runnable r, float leftGap) {
        TextView o = ui.option(label, on, r);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(50));
        l.leftMargin = ui.px(leftGap);
        row.addView(o, l);
    }

    private String gridUrl(String base, int offset, boolean first) {
        String dir = "name".equals(sort) ? "asc" : "desc";
        return base + "/api/roms?" + query() + "&order_by=" + sort + "&order_dir=" + dir + "&limit=" + PAGE + "&offset=" + offset
                + (first ? "&with_char_index=" + "name".equals(sort) : "");
    }

    private final Set<Integer> pagesAsked = new HashSet<>();
    private int sortGen;

    private void loadPage(final int page, final boolean first) {
        if (!pagesAsked.add(page) && !first) return;
        if (first) { pagesAsked.clear(); pagesAsked.add(page); sortGen++; }
        final int gen = sortGen;
        final String base = baseOrNull();
        Library.WORK.execute(() -> {
            String b = base != null ? base : Library.base(store.active());
            if (b == null) return;
            JSONObject r = Library.json(gridUrl(b, page * PAGE, first));
            if (r == null) return;
            final List<Library.Game> got = new ArrayList<>();
            org.json.JSONArray items = r.optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o != null) got.add(Library.Game.from(o));
            }
            final int total = r.optInt("total", got.size());
            final JSONObject idx = r.optJSONObject("char_index");
            runOnUiThread(() -> {
                if (isFinishing() || gen != sortGen || adapter == null) return;
                if (first) {
                    adapter.total = total;
                    countLine.setText(sub != null && !favoritesOnly ? sub : LibraryUi.games(total)
                            + (favoritesOnly ? " · favorites" : "") + (isConsole && streamed ? " · streamed" : ""));
                    buildLetters(idx);
                }
                for (int i = 0; i < got.size(); i++) adapter.games.put(page * PAGE + i, got.get(i));
                adapter.notifyDataSetChanged();
                if (first && total > 0) { gridView.setSelection(0); gridView.requestFocus(); }
            });
        });
    }

    private final List<String> letterKeys = new ArrayList<>();
    private final List<Integer> letterAt = new ArrayList<>();

    private void buildLetters(JSONObject idx) {
        letters.removeAllViews();
        letterKeys.clear();
        letterAt.clear();
        if (idx == null || !"name".equals(sort)) return;
        String all = "0abcdefghijklmnopqrstuvwxyz";
        for (int i = 0; i < all.length(); i++) {
            String key = String.valueOf(all.charAt(i));
            final boolean has = idx.has(key);
            final int at = idx.optInt(key, -1);
            TextView l = ui.text(key.equals("0") ? "#" : key.toUpperCase(java.util.Locale.US), 16, has ? LibraryUi.MUTED : Look.FAINT, true);
            l.setGravity(Gravity.CENTER);
            if (has) {
                l.setBackground(ui.pill(0x00000000, LibraryUi.KEY, 14));
                ui.clickable(l, () -> jumpTo(at));
                ui.lift(l);
            }
            letters.addView(l, new LinearLayout.LayoutParams(ui.px(52), ui.px(29)));
            letterKeys.add(key);
            letterAt.add(has ? at : -1);
        }
    }

    private void jumpTo(int pos) {
        if (pos < 0 || gridView == null) return;
        loadPage(pos / PAGE, false);
        gridView.setSelection(pos);
        gridView.requestFocus();
    }

    /** The letter strip shows where you are (sorted by name). */
    private void markLetter(int pos) {
        int cur = -1;
        for (int i = 0; i < letterAt.size(); i++) if (letterAt.get(i) >= 0 && letterAt.get(i) <= pos) cur = i;
        for (int i = 0; i < letters.getChildCount(); i++) {
            TextView l = (TextView) letters.getChildAt(i);
            boolean has = letterAt.get(i) >= 0;
            boolean on = i == cur;
            l.setTextColor(on ? LibraryUi.DARK_TEXT : has ? LibraryUi.MUTED : Look.FAINT);
            if (has) l.setBackground(ui.pill(on ? LibraryUi.TEXT : 0x00000000, on ? LibraryUi.TEXT : LibraryUi.KEY, 14));
        }
    }

    private final class GameAdapter extends BaseAdapter {
        int total;
        final SparseArray<Library.Game> games = new SparseArray<>();

        Library.Game at(int pos) { return games.get(pos); }

        @Override public int getCount() { return total; }
        @Override public Object getItem(int pos) { return games.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override public View getView(int pos, View convert, ViewGroup parent) {
            Cell c;
            if (convert == null) {
                c = new Cell();
                LinearLayout col = new LinearLayout(GamesActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setClipChildren(false);
        col.setClipToPadding(false);
                c.box = new FrameLayout(GamesActivity.this);
                c.box.setBackground(ui.round(LibraryUi.CHIP, 14));
                c.art = new ImageView(GamesActivity.this);
                c.art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                c.art.setClipToOutline(true);
                c.art.setOutlineProvider(ui.outline(14));
                c.box.addView(c.art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                c.noArt = ui.text("", 20, LibraryUi.MUTED, true);
                c.noArt.setGravity(Gravity.CENTER);
                c.noArt.setPadding(ui.px(12), 0, ui.px(12), 0);
                c.box.addView(c.noArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                c.marks = new FrameLayout(GamesActivity.this);
                c.box.addView(c.marks, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                c.ring = new View(GamesActivity.this);
                c.ring.setBackground(ui.ringShape(14)); // white ring with a page-coloured gap, outside the cover
                c.ring.setVisibility(View.INVISIBLE);
                FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                rl.setMargins(-ui.inset(), -ui.inset(), -ui.inset(), -ui.inset());
                c.box.setClipChildren(false);
                c.box.addView(c.ring, rl);
                col.addView(c.box, new LinearLayout.LayoutParams(ui.px(200), ui.px(280)));
                c.name = ui.line("", 17, LibraryUi.TEXT, false);
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ui.px(200), ViewGroup.LayoutParams.WRAP_CONTENT);
                nl.topMargin = ui.px(10);
                col.addView(c.name, nl);
                col.setLayoutParams(new AbsListView.LayoutParams(ui.px(200), ViewGroup.LayoutParams.WRAP_CONTENT));
                col.setTag(c);
                convert = col;
            }
            c = (Cell) convert.getTag();
            Library.Game g = games.get(pos);
            if (g == null) {
                loadPage(pos / PAGE, false);
                c.name.setText("");
                c.noArt.setText("");
                c.art.setTag(null);
                c.art.setImageDrawable(null);
                ui.badges(c.marks, null);
            } else {
                ui.badges(c.marks, g);
                c.name.setText(g.name);
                c.noArt.setText(g.cover.isEmpty() ? g.name : "");
                Library.picture(GamesActivity.this, c.art, g.cover, ui.px(200), ui.px(280));
            }
            boolean sel = gridView != null && gridView.hasFocus() && gridView.getSelectedItemPosition() == pos;
            mark(convert, sel);
            return convert;
        }

        void mark(View v, boolean on) {
            if (v == null || !(v.getTag() instanceof Cell)) return;
            Cell c = (Cell) v.getTag();
            c.ring.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            float s = on ? Look.FOCUS_SCALE : 1f;
            c.box.animate().scaleX(s).scaleY(s).setDuration(Look.FOCUS_MS).setInterpolator(Look.EASE).start();
        }
    }

    private static final class Cell {
        FrameLayout box, marks;
        ImageView art;
        TextView noArt, name;
        View ring;
    }

    // ---- actions ----------------------------------------------------------------------------------

    private String baseOrNull() {
        return Library.known(store.active());
    }

    private void randomGame() {
        final String base = baseOrNull();
        Library.WORK.execute(() -> {
            String b = base != null ? base : Library.base(store.active());
            if (b == null) return;
            JSONObject first = Library.json(b + "/api/roms?" + query() + "&limit=1");
            int total = first == null ? 0 : first.optInt("total");
            if (total <= 0) return;
            int pick = new java.util.Random().nextInt(total);
            List<Library.Game> g = Library.games(b + "/api/roms?" + query() + "&order_by=name&order_dir=asc&limit=1&offset=" + pick);
            if (g.isEmpty()) return;
            runOnUiThread(() -> Library.openPage(this, g.get(0).id));
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (isConsole && (k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                rowsView = !rowsView;
                if (!rowsView) { sort = "name"; favoritesOnly = false; }
                show();
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_X) { // the quick menu: favorite, collections, play
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f == gridView && adapter != null) {
                    Library.Game g = adapter.at(gridView.getSelectedItemPosition());
                    if (g != null) QuickActions.show(this, store, g, null);
                } else if (f != null) {
                    f.performLongClick();
                }
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f == gridView && adapter != null) {
                    Library.Game g = adapter.at(gridView.getSelectedItemPosition());
                    if (g != null) Library.play(this, store, g);
                } else if (f != null && f.getTag() instanceof Runnable) {
                    ((Runnable) f.getTag()).run();
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
