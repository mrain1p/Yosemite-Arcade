package com.yosemite.arcade;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The library's Consoles tab: Sort and Filter, every console as a tile (games, how it plays, what you played
 * there), wide and upright; a console's page, Y to play the last game there or a random one. Main thread.
 */
final class LibraryConsoles {

    private final LibraryActivity a;

    LibraryConsoles(LibraryActivity a) { this.a = a; }

    // ---- Consoles tab ---------------------------------------------------------------------------

    private TextView consoleCount;

    View consolesTab(LinearLayout col) {
        if (Look.narrow(a)) return consolesTabNarrow(col);
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        bar.setPadding(a.ui.px(96), 0, a.ui.px(96) - a.ui.inset(), 0);
        LinearLayout sort = a.ui.seg(UiPrefs.CSORT_NAMES, UiPrefs.consoleSort(a), LibraryUi.SEG_BOX, i -> { UiPrefs.setConsoleSort(a, i); fillConsoles(); });
        for (int i = 0; i < sort.getChildCount(); i++) a.keys.put(sort.getChildAt(i), "csort:" + i);
        bar.addView(a.ui.labelBox(Icons.I.SORT, "Sort", sort));
        LinearLayout show = a.ui.seg(UiPrefs.cshowNames(a), UiPrefs.consoleFilter(a), LibraryUi.SEG_BOX, i -> { UiPrefs.setConsoleFilter(a, i); fillConsoles(); });
        for (int i = 0; i < show.getChildCount(); i++) a.keys.put(show.getChildAt(i), "cshow:" + i);
        LinearLayout.LayoutParams fl = LibraryUi.wrap();
        fl.leftMargin = a.ui.px(28);
        bar.addView(a.ui.labelBox(Icons.I.FILTER, "Filter", show), fl);
        bar.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        consoleCount = a.ui.text("", 21, Look.MUTED, 400);
        consoleCount.setSingleLine(true);
        bar.addView(consoleCount);
        TextView random = a.ui.chipI(Icons.I.DICE, "Random game", LibraryUi.C_56, () -> randomGame(null));
        a.ui.chipAccent(random);
        ((LinearLayout.LayoutParams) random.getLayoutParams()).leftMargin = a.ui.px(28) - a.ui.inset();
        bar.addView(random);
        a.keys.put(random, "crandom");
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.ui.px(110)); // the board's 110 block
        col.addView(bar, bl);
        // the grid's lines are the page's sections (Up / Down between them), so they go straight into the column
        return fillConsoles(col);
    }

    /**
     * The Consoles tab upright on a phone: Sort and Filter as two chips on one line (each opens its list), the count
     * and Random game on the next, then the consoles as many to a line as fit (two on most phones).
     */
    private View consolesTabNarrow(LinearLayout col) {
        int in = a.ui.inset(), e = a.ui.px(a.ui.edge());
        LinearLayout block = new LinearLayout(a);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setClipChildren(false);
        block.setClipToPadding(false);
        block.setPadding(e - in, a.ui.px(16), e - in, a.ui.px(24));
        FlowRow choices = new FlowRow(a, a.ui.px(12) - 2 * in, a.ui.px(12) - 2 * in);
        View sort = a.ui.choice(Icons.I.SORT, "Sort", UiPrefs.CSORT_NAMES, UiPrefs.consoleSort(a), LibraryUi.SEG_BOX, i -> { UiPrefs.setConsoleSort(a, i); fillConsoles(); });
        View show = a.ui.choice(Icons.I.FILTER, "Filter", UiPrefs.cshowNames(a), UiPrefs.consoleFilter(a), LibraryUi.SEG_BOX, i -> { UiPrefs.setConsoleFilter(a, i); fillConsoles(); });
        choices.addView(sort);
        choices.addView(show);
        a.keys.put(sort, "csort");
        a.keys.put(show, "cshow");
        block.addView(choices, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setClipChildren(false);
        line.setClipToPadding(false);
        consoleCount = a.ui.text("", 21, Look.MUTED, 400);
        consoleCount.setSingleLine(true);
        consoleCount.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ccl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ccl.leftMargin = in;
        line.addView(consoleCount, ccl);
        TextView random = a.ui.chipI(Icons.I.DICE, "Random game", LibraryUi.C_52, () -> randomGame(null));
        a.ui.chipAccent(random);
        line.addView(random);
        a.keys.put(random, "crandom");
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = a.ui.px(12) - 2 * in;
        block.addView(line, ll);
        col.addView(block, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return fillConsoles(col);
    }

    private void fillConsoles() {
        if (a.column == null || a.tab != 1) return;
        View focused = a.getCurrentFocus();
        // the lines after the control bar are the grid: drop and rebuild them, the bar (and its focus) stays
        while (a.column.getChildCount() > 1) a.column.removeViewAt(1);
        fillConsoles(a.column);
        if (focused == null || !focused.isAttachedToWindow()) { if (a.firstItem != null) a.firstItem.requestFocus(); }
    }

    private View fillConsoles(LinearLayout col) {
        List<LibraryActivity.Console> list = shownConsoles(UiPrefs.consoleSort(a));
        final HomeFeed.PlayedBy pb = a.data.side == null ? null : a.data.side.playedBy;
        int games = 0;
        for (LibraryActivity.Console c : list) games += c.count;
        if (consoleCount != null) consoleCount.setText(LibraryActivity.num(list.size()) + (list.size() == 1 ? " console · " : " consoles · ") + LibraryUi.games(games));
        View first = null;
        LinearLayout line = null;
        // upright on a phone: cards (Device.CARD), as many to a line as fit sharing its width (two on every phone)
        boolean narrow = Look.narrow(a);
        int per = narrow ? a.ui.perLine(Device.CARD) : 5, gap = narrow ? Device.CARD[1] : 32;
        for (int i = 0; i < list.size(); i++) {
            if (i % per == 0) {
                line = a.tiles.line(); // Left / Right stay on the line: Right on a short last line's last console went up a line
                line.setClipChildren(false);
                line.setClipToPadding(false);
                line.setPadding(a.ui.px(a.ui.edge()), 0, a.ui.px(a.ui.edge()), 0);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = a.ui.px(i == 0 ? 0 : narrow ? gap : 60); // the board's lines are 350 apart
                col.addView(line, ll);
            }
            final LibraryActivity.Console c = list.get(i);
            int n = pb == null || !pb.ok ? -1 : LibraryActivity.playedOn(pb.count, c.slug);
            Library.Game lastGame = pb == null ? null : pb.last.get(c.slug);
            View t = a.tiles.consoleTile(c, n, lastGame, () -> openConsole(c), () -> playOn(c));
            LinearLayout.LayoutParams tl = narrow ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1)
                    : new LinearLayout.LayoutParams(a.ui.px(320), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i % per > 0) tl.leftMargin = a.ui.px(gap);
            line.addView(t, tl);
            a.keys.put(t, "cg:" + c.slug);
            if (first == null) first = t;
        }
        // upright: the last line keeps the tiles' width (empty places after them)
        for (int i = list.size(); narrow && line != null && i % per != 0; i++) {
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, 1, 1);
            fl.leftMargin = a.ui.px(gap);
            line.addView(new View(a), fl);
        }
        if (list.isEmpty()) {
            TextView t = a.ui.text("No consoles match this filter.", 22, Look.MUTED, 400);
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.leftMargin = a.ui.px(a.ui.edge());
            l.topMargin = a.ui.px(40);
            col.addView(t, l);
        }
        a.firstItem = first;
        return first;
    }

    /**
     * The consoles the Consoles tab shows (its Filter) in an order (CSORT_*). Home's "Your consoles" row is the first
     * of the same list, most played first, and its All tile counts it, so the row, the tile and the tab agree.
     */
    List<LibraryActivity.Console> shownConsoles(int sort) {
        java.util.Set<String> here = new java.util.HashSet<>();
        for (LibraryActivity.Console c : a.data.consoles) if (Library.worksOnThisTv(c.slug)) here.add(c.slug);
        HomeFeed.PlayedBy pb = a.data.side == null ? null : a.data.side.playedBy;
        // until RomM's numbers come (Home's side rows, after the first picture) the last ones known stand in, so
        // the first picture is already in the order it settles to (it showed the library's order for 2-3 s first)
        return LibraryActivity.shown(a.data.consoles, UiPrefs.consoleFilter(a), sort, pb != null && pb.ok ? pb.count : a.data.playedKept, here);
    }

    /** Games played per console, kept per server and person for the next start's first picture (shownConsoles). */
    android.content.SharedPreferences playedPrefs() { return a.getSharedPreferences(Prefs.PLAYED, android.content.Context.MODE_PRIVATE); }

    /** Y on a console: the game you played there last, else a random game of it (its page). */
    private void playOn(LibraryActivity.Console c) {
        HomeFeed.PlayedBy pb = a.data == null || a.data.side == null ? null : a.data.side.playedBy;
        Library.Game g = pb == null ? null : pb.last.get(c.slug);
        if (g != null && HomePage.playable(g.platform)) { Library.play(a, a.store, g); return; }
        randomGame(c);
    }

    /** Random game: from one console, or (Consoles tab) from the consoles the filter shows. Opens its page. */
    private void randomGame(LibraryActivity.Console only) {
        if (a.data == null) return;
        final String base = a.data.base;
        String q = null;
        if (only != null) q = "platform_ids=" + only.id;
        else if (UiPrefs.consoleFilter(a) != UiPrefs.CSHOW_ALL) {
            // pick a console the way a random game would (bigger consoles more often), then a game of it
            List<LibraryActivity.Console> list = shownConsoles(UiPrefs.CSORT_AZ); // (the order doesn't matter here)
            long total = 0;
            for (LibraryActivity.Console c : list) total += c.count;
            if (total > 0) {
                long r = (long) (Math.random() * total);
                for (LibraryActivity.Console c : list) { r -= c.count; if (r < 0) { q = "platform_ids=" + c.id; break; } }
            }
        }
        pickRandom(base, q);
    }

    /** RomM picks a game matching {@code query} (null: any); its page opens if this screen is still in front. */
    void pickRandom(final String base, final String query) {
        HomeFeed.NOW.execute(() -> {
            HomeFeed.Detail d = HomeFeed.random(base, query);
            a.runOnUiThread(() -> {
                if (a.isFinishing() || PlayingWatch.front() != a) return; // (late: never over something started meanwhile)
                if (d == null) Toasts.show(a, "RomM didn't pick a game. Try again.", Toasts.WARN);
                else Library.openPage(a, d.game.id);
            });
        });
    }

    void openConsole(LibraryActivity.Console c) {
        a.startActivity(GamesActivity.console(a, c.id, c.slug, c.name, c.count, c.files, c.streamed, lastOn(c.slug),
                a.tab == 1 ? LibraryActivity.TABS[1] : LibraryActivity.TABS[0])); // Back comes back to the tab it was opened from
    }

    /** The game you played last on a console, as far as this screen knows (RomM's played list), or null. */
    private Library.Game lastOn(String slug) {
        if (a.data == null) return null;
        HomeFeed.PlayedBy pb = a.data.side == null ? null : a.data.side.playedBy;
        Library.Game g = pb != null && pb.ok ? pb.last.get(slug) : null;
        if (g != null) return g;
        for (Library.Game p : a.data.played) if (p.lastPlayed > 0 && slug.equals(p.platform)) return p;
        return null;
    }
}
