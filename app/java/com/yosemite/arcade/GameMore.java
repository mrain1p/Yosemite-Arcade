package com.yosemite.arcade;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The game page's last sections: its other versions (pick one, open one) and More like this (similar games, the
 * franchise, the maker, your collections, as tabs). Built from what the page read (GameData); a refresh fills them
 * again in place. Main thread.
 */
final class GameMore {

    private final GameActivity a;

    GameMore(GameActivity a) { this.a = a; }

    // ---- other versions -------------------------------------------------------------------------------

    /** The ··· menu's "Other versions": every copy of this game by region and size; picking one opens its page. */
    void pickVersion() {
        final List<JSONObject> all = new ArrayList<>();
        all.add(a.rom);
        if (a.versionDetails != null) all.addAll(a.versionDetails);
        else {
            JSONArray sib = a.rom.optJSONArray("sibling_roms");
            for (int i = 0; sib != null && i < sib.length(); i++) if (sib.optJSONObject(i) != null) all.add(sib.optJSONObject(i));
        }
        String[] labels = new String[all.size()], notes = new String[all.size()];
        Icons.Icon[] icons = new Icons.Icon[all.size()];
        for (int i = 0; i < all.size(); i++) {
            JSONObject o = all.get(i);
            List<String> regions = GameFacts.strings(o.optJSONArray("regions"));
            String file = RommApi.str(o, "fs_name_no_ext");
            labels[i] = regions.isEmpty() ? file.isEmpty() ? RommApi.str(o, "name") : file : TextUtils.join(", ", regions);
            String size = GameFacts.size(o.optLong("fs_size_bytes"));
            notes[i] = i == 0 ? "this one" : !regions.isEmpty() && !file.isEmpty() ? file : size.isEmpty() ? null : size;
            icons[i] = Icons.I.DISC;
        }
        Ui.dialog(a, "Other versions").setSubtitle("The same game in other regions and files. Each keeps its own saves.")
                .setItems(labels, icons, (d, w) -> {
                    int id = all.get(w).optInt("id");
                    if (w > 0 && id > 0) Library.openPage(a, id);
                })
                .setItemNotes(notes).show();
    }

    LinearLayout versionsItems;

    void versions() {
        versionsItems = null;
        JSONArray sib = a.rom.optJSONArray("sibling_roms");
        if (sib == null || sib.length() == 0) return;
        LinearLayout sec = a.section(Icons.I.DISC, Look.AMBER, "Other versions", "the same game, other regions and files", true);
        versionsItems = a.strip(sec);
        a.page.addView(sec);
        fillVersions();
    }

    void fillVersions() {
        if (versionsItems == null) return;
        versionsItems.removeAllViews();
        List<JSONObject> all = new ArrayList<>();
        all.add(a.rom);
        if (a.versionDetails != null) all.addAll(a.versionDetails);
        else {
            JSONArray sib = a.rom.optJSONArray("sibling_roms");
            for (int i = 0; sib != null && i < sib.length(); i++) if (sib.optJSONObject(i) != null) all.add(sib.optJSONObject(i));
        }
        for (JSONObject o : all) {
            final int id = o.optInt("id");
            Library.Game g = Library.Game.from(o);
            g.versions = 1; // the "N versions" mark would say what this row already shows
            if (g.cover.isEmpty() && id == a.romId) g.cover = a.rom.isNull("path_cover_large") ? "" : a.rom.optString("path_cover_large", "");
            List<String> regions = GameFacts.strings(o.optJSONArray("regions"));
            String size = GameFacts.size(o.optLong("fs_size_bytes"));
            String first = regions.isEmpty() ? RommApi.str(o, "fs_name_no_ext") : TextUtils.join(", ", regions);
            if (!size.isEmpty()) first = first + (first.isEmpty() ? "" : " · ") + size;
            String second = Marks.page(Library.marks(o.optJSONArray("regions"), o.optJSONArray("languages")), UiPrefs.coverLanguage(a));
            boolean now = id == a.romId;
            Runnable open = now ? () -> { if (a.firstFocus != null) a.firstFocus.requestFocus(); }
                    : () -> Library.openPage(a, id);
            // hold OK: this page's ··· on "Now", the quick menu of that version on the others
            View c = a.gameCover(g, first, second, now ? "Now" : null, open, !now, "ver");
            a.add(versionsItems, c, 24);
        }
    }

    // ---- more from --------------------------------------------------------------------------------------

    private LinearLayout moreItems;
    private TextView moreHint;
    private final List<String[]> moreTabs = new ArrayList<>(); // {label, filter (null: similar), what}
    private final List<TextView> tabViews = new ArrayList<>();

    void moreFrom() {
        moreTabs.clear();
        tabViews.clear();
        // {chip, filter (null: similar), hint, what the full grid is called}
        if (!a.similar.isEmpty()) moreTabs.add(new String[]{"Similar games", null, "RomM's similar games", "Similar games"});
        List<String> fr = GameFacts.meta(a.rom, "franchises");
        if (!fr.isEmpty()) moreTabs.add(new String[]{fr.get(0), "franchises=" + Library.enc(fr.get(0)), "the franchise", "Franchise"});
        List<String> devs = GameFacts.meta(a.rom, "developers");
        if (!devs.isEmpty()) moreTabs.add(new String[]{devs.get(0), "developers=" + Library.enc(devs.get(0)), "made by", "Made by"});
        else {
            List<String> cos = GameFacts.meta(a.rom, "companies");
            if (!cos.isEmpty()) moreTabs.add(new String[]{cos.get(0), "companies=" + Library.enc(cos.get(0)), "made by", "Made by"});
        }
        for (JSONObject c : a.myCollections) if (GameData.has(c.optJSONArray("rom_ids"), a.romId)) {
            moreTabs.add(new String[]{RommApi.str(c, "name"), "collection_id=" + c.optInt("id"), "your collection", "Your collection"});
            break;
        }
        if (moreTabs.isEmpty()) return;
        if (a.moreTab >= moreTabs.size()) a.moreTab = 0;

        LinearLayout sec = new LinearLayout(a);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setClipChildren(false);
        sec.setClipToPadding(false);
        sec.setTag("row");
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.setPadding(a.ui.px(a.ui.edge()), 0, a.ui.px(a.ui.edge()), 0);
        head.setMinimumHeight(a.ui.px(56));
        head.addView(a.iconTile(Icons.I.SPARKLE, Look.LAVENDER));
        TextView t = a.ui.text("More from", 30, LibraryUi.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = a.ui.px(18);
        head.addView(t, tl);
        boolean narrow = Look.narrow(a);
        if (Device.touch(a)) Look.mark(sec, "More from"); // a place a turn comes back to
        LinearLayout tabs = new LinearLayout(a);
        tabs.setClipChildren(false);
        tabs.setClipToPadding(false);
        tabs.setTag("tabs");
        for (int i = 0; i < moreTabs.size(); i++) {
            final int idx = i;
            TextView c = a.ui.chipI(null, moreTabs.get(i)[0], LibraryUi.C_46, () -> pickTab(idx));
            c.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, a.ui.px(19));
            c.setMaxWidth(a.ui.px(360));
            a.ui.chipOn(c, i == a.moreTab);
            a.holdForMore(c);
            a.name(c, "tab" + i);
            tabViews.add(c);
            if (i == 0) tabs.addView(c); else a.about.addChip(tabs, c);
        }
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.leftMargin = a.ui.px(22) - a.in;
        if (!narrow) head.addView(tabs, sl);
        moreHint = a.ui.text("", 20, LibraryUi.DIM, 400);
        moreHint.setSingleLine(true);
        moreHint.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        hl.leftMargin = a.ui.px(26) - a.in;
        head.addView(moreHint, hl);
        LinearLayout.LayoutParams sec0 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sec0.topMargin = a.sectionGap();
        sec.addView(head);
        if (narrow) { // upright: the tabs on their own line under the title, sliding sideways when they don't fit
            HorizontalScrollView th = new HorizontalScrollView(a);
            th.setHorizontalScrollBarEnabled(false);
            th.setClipChildren(false);
            th.setClipToPadding(false);
            th.setFadingEdgeLength(0);
            th.setPadding(a.ui.px(a.ui.edge()) - a.in, 0, a.ui.px(a.ui.edge()) - a.in, 0);
            th.addView(tabs);
            LinearLayout.LayoutParams thl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            thl.topMargin = a.ui.px(10) - a.in;
            sec.addView(th, thl);
        }
        moreItems = a.strip(sec);
        ((LinearLayout.LayoutParams) ((View) moreItems.getParent()).getLayoutParams()).topMargin = a.ui.px(14) - a.in;
        a.page.addView(sec, sec0);
        fillMore();
    }

    private boolean failedShown; // the row in view says "Your server didn't answer": picking it again asks again

    /**
     * Plain logic: whether picking row picked, with showing in view, fills the row. Another row always does; the same
     * row only when its last read failed, as its words promise ("Pick this row again to try once more"). Until 0.27.86
     * the same row did nothing at all, so the promise was never kept.
     */
    static boolean pickFills(int picked, int showing, boolean failedShown) { return picked != showing || failedShown; }

    private void pickTab(int i) {
        if (!pickFills(i, a.moreTab, failedShown)) return;
        a.moreTab = i;
        for (int j = 0; j < tabViews.size(); j++) a.ui.chipOn(tabViews.get(j), j == i);
        fillMore();
    }

    private void fillMore() {
        if (moreItems == null || a.moreTab >= moreTabs.size()) return;
        failedShown = false;
        // the row keeps its height while another tab loads: the page (at its end) would otherwise shrink and jump up,
        // leaving the new covers under the hints bar
        moreItems.setMinimumHeight(Math.max(moreItems.getMinimumHeight(), moreItems.getHeight()));
        moreItems.removeAllViews();
        final String[] tab = moreTabs.get(a.moreTab);
        if (tab[1] == null) {
            moreHint.setText(tab[2] + " · " + LibraryUi.games(a.similar.size()));
            for (Library.Game g : a.similar) a.add(moreItems, moreCover(g), 24);
            return;
        }
        GameData.Shelf s = a.shelves.get(tab[1]);
        if (s == null) {
            moreHint.setText("Asking your server…");
            final int want = a.moreTab, rid = a.romId;
            final String b = a.base;
            Work.NET.execute(() -> {
                final GameData.Shelf got = GameData.shelf(b, tab[1], rid);
                a.runOnUiThread(() -> {
                    if (!Ui.alive(a) || rid != a.romId) return; // another game's page by now
                    a.shelves.put(tab[1], got);
                    if (a.moreTab == want) a.keepFocus(this::fillMore);
                });
            });
            return;
        }
        if (s.failed) { // not kept: picking the row again asks again, and a failed read is never shown as "none"
            a.shelves.remove(tab[1]);
            failedShown = true;
            moreHint.setText(tab[2]);
            TextView none = a.ui.text("Your server didn't answer. Pick this row again to try once more.", 19, LibraryUi.MUTED, 400);
            none.setPadding(a.in, a.ui.px(20), 0, a.ui.px(20));
            moreItems.addView(none);
            return;
        }
        int total = s.total > 0 ? Math.max(0, s.total - 1) : s.games.size(); // not counting this game
        moreHint.setText(tab[2] + " · " + LibraryUi.games(total));
        if (s.games.isEmpty()) {
            TextView none = a.ui.text("No other games here on your server.", 19, LibraryUi.MUTED, 400);
            none.setPadding(a.in, a.ui.px(20), 0, a.ui.px(20));
            moreItems.addView(none);
            return;
        }
        for (int i = 0; i < Math.min(7, s.games.size()); i++) a.add(moreItems, moreCover(s.games.get(i)), 24);
        if (s.total < 0 || total > Math.min(7, s.games.size())) {
            View all = a.ui.viewAll("All", s.total > 0 ? String.format(Locale.US, "%,d", total) : null, 202, 272, 14,
                    () -> a.startActivity(GamesActivity.all(a, tab[0], tab[3], tab[1], "name")));
            a.name(all, "more:all:" + tab[1]);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(a.ui.px(202), a.ui.px(272));
            l.topMargin = a.in;
            l.leftMargin = a.ui.px(24) - a.in;
            moreItems.addView(all, l);
        }
    }

    private View moreCover(final Library.Game g) {
        String how = Library.how(g.platform).cover(Device.here(a));
        String marks = Marks.page(g.marks, UiPrefs.coverLanguage(a));
        String second = marks.isEmpty() ? how : how.isEmpty() ? marks : marks + " · " + how;
        return a.gameCover(g, UiPrefs.coverTitles(a) ? g.name : null, second, null, () -> Library.openPage(a, g.id),
                true, "more");
    }
}
