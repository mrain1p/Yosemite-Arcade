package com.yosemite.arcade;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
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
import java.util.List;

/**
 * Every collection of one kind (RomM's automatic collections: play modes, franchises, genres, series,
 * developers, publishers, companies) as a grid of tiles, biggest first or A-Z. A tile opens its games.
 */
public class CollectionsActivity extends TvActivity {

    private static final String X_TYPE = "type", X_TITLE = "title";

    static Intent of(Context c, String type, String title) {
        return new Intent(c, CollectionsActivity.class).putExtra(X_TYPE, type).putExtra(X_TITLE, title);
    }

    private Store store;
    private LibraryUi ui;
    private String type, title;
    private final List<JSONObject> all = new ArrayList<>(), shown = new ArrayList<>();
    private boolean az;
    private GridView grid;
    private Adapter adapter;
    private TextView count;
    private LinearLayout chips;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        type = getIntent().getStringExtra(X_TYPE);
        title = getIntent().getStringExtra(X_TITLE);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        TextView eye = ui.text("COLLECTIONS", 17, LibraryUi.EYEBROW, true);
        eye.setLetterSpacing(0.16f);
        head.addView(eye);
        LinearLayout tl = new LinearLayout(this);
        tl.setGravity(Gravity.BOTTOM);
        tl.addView(ui.text(title, 60, LibraryUi.TEXT, true));
        count = ui.text("Loading…", 22, LibraryUi.MUTED, false);
        LinearLayout.LayoutParams cl = LibraryUi.wrap();
        cl.leftMargin = ui.px(20);
        cl.bottomMargin = ui.px(8);
        tl.addView(count, cl);
        LinearLayout.LayoutParams tll = LibraryUi.wrap();
        tll.topMargin = ui.px(10);
        head.addView(tl, tll);
        chips = new LinearLayout(this);
        LinearLayout.LayoutParams chl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(50));
        chl.topMargin = ui.px(24);
        head.addView(chips, chl);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        hl.setMargins(ui.px(96), ui.px(48), ui.px(96), 0);
        root.addView(head, hl);
        buildChips();

        grid = new GridView(this);
        grid.setNumColumns(5);
        grid.setColumnWidth(ui.px(300));
        grid.setStretchMode(GridView.STRETCH_SPACING);
        grid.setVerticalSpacing(ui.px(30));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setVerticalScrollBarEnabled(false);
        grid.setPadding(ui.px(12), ui.px(16), ui.px(12), ui.px(140));
        adapter = new Adapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> open(shown.get(pos)));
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
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        gl.setMargins(ui.px(84), ui.px(250), ui.px(84), 0);
        root.addView(grid, gl);
        load();
    }

    private void buildChips() {
        chips.removeAllViews();
        TextView big = ui.option("Biggest first", !az, () -> { az = false; sort(); buildChips(); chips.getChildAt(0).requestFocus(); });
        chips.addView(big, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView abc = ui.option("A–Z", az, () -> { az = true; sort(); buildChips(); chips.getChildAt(1).requestFocus(); });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        l.leftMargin = ui.px(10);
        chips.addView(abc, l);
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
                if ("mode".equals(type) && o.optString("name").toLowerCase(java.util.Locale.US).startsWith("single")) continue;
                got.add(o);
            }
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (a == null) { count.setText("Couldn't load these from your server"); return; }
                all.clear();
                all.addAll(got);
                count.setText(all.size() + (all.size() == 1 ? " collection" : " collections"));
                sort();
                if (!shown.isEmpty()) { grid.setSelection(0); grid.requestFocus(); }
            });
        });
    }

    private void sort() {
        shown.clear();
        shown.addAll(all);
        if (az) Collections.sort(shown, (x, y) -> x.optString("name").compareToIgnoreCase(y.optString("name")));
        else Collections.sort(shown, (x, y) -> y.optInt("rom_count") - x.optInt("rom_count"));
        adapter.notifyDataSetChanged();
    }

    private void open(JSONObject o) {
        int n = o.optInt("rom_count");
        startActivity(GamesActivity.all(this, o.optString("name"), LibraryUi.games(n),
                "virtual_collection_id=" + Library.enc(o.optString("id")), "name"));
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View convert, ViewGroup parent) {
            if (convert == null) {
                FrameLayout t = new FrameLayout(CollectionsActivity.this);
                t.setBackground(ui.round(Look.CARD, 24));
                t.setClipToOutline(true);
                t.setOutlineProvider(ui.outline(24));
                ImageView[] covers = new ImageView[3];
                float[][] at = {{-58, -8}, {58, 8}, {0, 0}};
                for (int i = 0; i < 3; i++) {
                    ImageView iv = new ImageView(CollectionsActivity.this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setClipToOutline(true);
                    iv.setOutlineProvider(ui.outline(10));
                    iv.setElevation(ui.px(i == 2 ? 8 : 4));
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ui.px(116), ui.px(160), Gravity.CENTER_HORIZONTAL);
                    lp.topMargin = ui.px(16);
                    t.addView(iv, lp);
                    iv.setTranslationX(ui.px(at[i][0]));
                    iv.setRotation(at[i][1]);
                    covers[i] = iv;
                }
                View shade = new View(CollectionsActivity.this);
                shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x000C0B0F, 0xF20C0B0F}));
                shade.setElevation(ui.px(9));
                t.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(110), Gravity.BOTTOM));
                LinearLayout lines = new LinearLayout(CollectionsActivity.this);
                lines.setOrientation(LinearLayout.VERTICAL);
                lines.setElevation(ui.px(10));
                TextView name = ui.line("", 21, LibraryUi.TEXT, true);
                lines.addView(name);
                TextView n = ui.text("", 15, LibraryUi.MUTED, false);
                LinearLayout.LayoutParams nl = LibraryUi.wrap();
                nl.topMargin = ui.px(6);
                lines.addView(n, nl);
                FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
                ll.setMargins(ui.px(22), 0, ui.px(18), ui.px(18));
                t.addView(lines, ll);
                // the ring sits outside the tile (as on the game grids): the tile clips to its rounded corners, so both
                // go in an unclipped cell
                FrameLayout cell = new FrameLayout(CollectionsActivity.this);
                cell.setClipChildren(false);
                cell.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                View ring = new View(CollectionsActivity.this);
                ring.setBackground(ui.ringShape(24)); // white ring with a page-coloured gap, outside the tile
                ring.setElevation(ui.px(11));
                ring.setVisibility(View.INVISIBLE);
                FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                rl.setMargins(-ui.inset(), -ui.inset(), -ui.inset(), -ui.inset());
                cell.addView(ring, rl);
                cell.setLayoutParams(new AbsListView.LayoutParams(ui.px(300), ui.px(250)));
                cell.setTag(new Object[]{covers, name, n, ring});
                convert = cell;
            }
            Object[] c = (Object[]) convert.getTag();
            JSONObject o = shown.get(pos);
            ((TextView) c[1]).setText(o.optString("name"));
            ((TextView) c[2]).setText(LibraryUi.games(o.optInt("rom_count")));
            JSONArray p = o.optJSONArray("path_covers_large");
            if (p == null || p.length() == 0) p = o.optJSONArray("path_covers_small");
            ImageView[] covers = (ImageView[]) c[0];
            // three covers fanned out: back left, back right, front middle
            int[] which = {0, 1, 2};
            int n = p == null ? 0 : Math.min(3, p.length());
            for (int i = 0; i < 3; i++) {
                int j = n == 3 ? which[i] : n == 2 ? (i == 2 ? -1 : i) : n == 1 ? (i == 2 ? 0 : -1) : -1;
                if (j < 0) { covers[i].setVisibility(View.INVISIBLE); covers[i].setTag(null); continue; }
                covers[i].setVisibility(View.VISIBLE);
                Library.picture(CollectionsActivity.this, covers[i], p.optString(j), ui.px(116), ui.px(160));
            }
            mark(convert, grid.hasFocus() && grid.getSelectedItemPosition() == pos);
            return convert;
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
