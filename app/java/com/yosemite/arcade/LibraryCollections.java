package com.yosemite.arcade;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The library's Collections tab: your own collections, then RomM's virtual ones (franchises, genres, ...) a row
 * of each kind, with All; opening one, hold OK's menu, a new collection. Drawn from the library's Data. Main thread.
 */
final class LibraryCollections {

    private final LibraryActivity a;

    LibraryCollections(LibraryActivity a) { this.a = a; }

    // ---- Collections tab ------------------------------------------------------------------------

    View collectionsTab(LinearLayout col) {
        View first;
        // Your collections: tall tiles (their own picture, a mosaic of their games, or an icon), then New collection
        LinearLayout s = a.section(col, 8);
        int smart = 0;
        for (LibraryActivity.Coll c : a.data.mine) if (c.smart) smart++;
        String hint = a.data.mine.isEmpty() ? "make one here" : LibraryActivity.num(a.data.mine.size()) + (smart > 0 ? " · " + smart + " smart" : "");
        a.title(s, a.tiles.head(Icons.I.BOOKMARKS, Look.LAVENDER, "Your collections", hint));
        LibraryTiles.Strip st = a.strip(s);
        first = null;
        for (final LibraryActivity.Coll c : a.data.mine) {
            View t = a.tiles.collectionHero(c, () -> openColl(c), () -> collMenu(c));
            a.tiles.add(st, t);
            View f = a.focus.key(t, "ycol:" + c.query);
            if (first == null) first = f;
        }
        View add = a.tiles.newCollection(this::newCollection);
        a.tiles.add(st, add);
        View fa = a.focus.key(add, "ycol:new");
        if (first == null) first = fa;

        kindRow(col, "franchise", "Franchises", Icons.I.STAR, a.data.franchises, 4, 200);
        kindRow(col, "mode", "Game modes", Icons.I.PEOPLE, a.data.modes, 4, 128);
        kindRow(col, "genre", "Genres", Icons.I.SPARKLE, a.data.genres, 6, 128);

        // More ways to browse: four cards with how many there are and the biggest few
        LinearLayout m = a.section(col, 20);
        a.title(m, a.tiles.head(Icons.I.GRID, Look.LAVENDER, "More ways to browse", null));
        boolean narrow = Look.narrow(a); // upright: two to a line
        LinearLayout cards = a.tiles.line();
        cards.setClipChildren(false);
        cards.setClipToPadding(false);
        cards.setPadding(a.ui.px(a.ui.edge()), a.ui.px(14), a.ui.px(a.ui.edge()), a.ui.px(14));
        LinearLayout cardLines = new LinearLayout(a);
        cardLines.setOrientation(LinearLayout.VERTICAL);
        cardLines.setClipChildren(false);
        String[][] kinds = {{"collection", "Series"}, {"developer", "Developers"}, {"publisher", "Publishers"}, {"company", "Companies"}};
        Icons.Icon[] icons = {LibraryTiles.SERIES, LibraryTiles.DEV, LibraryTiles.PUB, LibraryTiles.COMPANY};
        for (int i = 0; i < kinds.length; i++) {
            final String[] k = kinds[i];
            LibraryFeed.Kind info = a.data.kinds.get(k[0]);
            View c = a.tiles.browse(icons[i], k[1], info == null ? -1 : info.count, info == null ? null : info.names,
                    () -> a.startActivity(CollectionsActivity.of(a, k[0], k[1])));
            if (narrow && i > 0 && i % 2 == 0) {
                cardLines.addView(cards, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                cards = a.tiles.line();
                cards.setClipChildren(false);
                cards.setClipToPadding(false);
                cards.setPadding(a.ui.px(a.ui.edge()), a.ui.px(10), a.ui.px(a.ui.edge()), a.ui.px(14));
            }
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, a.ui.px(128), 1);
            if (narrow ? i % 2 > 0 : i > 0) l.leftMargin = a.ui.px(24);
            cards.addView(c, l);
            a.keys.put(c, "br:" + k[0]);
        }
        if (narrow) {
            cardLines.addView(cards, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            m.addView(cardLines, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else m.addView(cards, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        askKinds(a.data);
        return first;
    }

    /** Franchises, Game modes or Genres: the biggest few, then All N (every one of that kind). */
    private void kindRow(LinearLayout col, final String type, final String name, Icons.Icon icon, List<LibraryActivity.Coll> items, int max, float allH) {
        if (items.isEmpty()) return;
        Integer total = a.data.totals.get(type);
        int all = total == null ? items.size() : total;
        LinearLayout s = a.section(col, 20);
        a.title(s, a.tiles.head(icon, Look.LAVENDER, name, LibraryActivity.num(all)));
        LibraryTiles.Strip st = a.strip(s);
        for (int i = 0; i < Math.min(max, items.size()); i++) {
            final LibraryActivity.Coll c = items.get(i);
            View t = "franchise".equals(type) ? a.tiles.franchise(c, () -> openColl(c), () -> collMenu(c))
                    : a.tiles.kindTile(c, "mode".equals(type), () -> openColl(c), () -> collMenu(c));
            a.tiles.add(st, t);
            a.focus.key(t, type + ":" + c.query);
        }
        // every row ends on the same edge with its All tile (the board shows it even when all of them fit)
        View allTile = a.tiles.allEnd(LibraryActivity.num(all), 204, allH, () -> a.startActivity(CollectionsActivity.of(a, type, name)));
        a.tiles.add(st, allTile);
        a.focus.key(allTile, type + ":all");
    }

    private void openColl(LibraryActivity.Coll c) {
        a.startActivity(GamesActivity.all(a, c.name, LibraryUi.games(c.count), c.query, "name"));
    }

    /** Hold OK on a collection: open it, or a random game from it. */
    private void collMenu(final LibraryActivity.Coll c) {
        Ui.dialog(a, c.name)
                .setItems(new String[]{"Open", "A random game from it"}, new Icons.Icon[]{Icons.I.BOOKMARKS, Icons.I.DICE}, (d, w) -> {
                    if (w == 0) { openColl(c); return; }
                    if (a.data != null) a.consolePart.pickRandom(a.data.base, c.query);
                })
                .show();
    }

    /** New collection from the TV: a name, then RomM makes it, empty (add games with Hold OK on any game). */
    private void newCollection() {
        QuickActions.newCollection(a, a.store.active(), 0, a::refreshSoon);
    }

    /** Counts and the biggest few for "More ways to browse" (big lists: asked once, when Collections first opens). */
    private void askKinds(final LibraryActivity.Data d) {
        if (d.kindsAsked) return;
        d.kindsAsked = true;
        final String base = d.base;
        Work.FEED.execute(() -> {
            final Map<String, LibraryFeed.Kind> got = new HashMap<>();
            for (String k : new String[]{"collection", "developer", "publisher", "company"}) got.put(k, LibraryFeed.kind(base, k));
            a.runOnUiThread(() -> {
                if (!Ui.alive(a)) return;
                d.kinds.putAll(got);
                if (a.data == d && a.tab == 2) a.renderLater();
            });
        });
    }
}
