package com.yosemite.arcade;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Home's rows under the billboard: Jump back in, Your consoles, Playing now (people), Recommended, Added,
 * On this day, Your library. Each is a section of the page with a title and a sideways row. Main thread.
 */
final class HomeRows {

    private final LibraryActivity a;

    HomeRows(LibraryActivity a) { this.a = a; }

    /** Jump back in: the 7 latest games (OK opens the game page, Y makes it a favorite), then All N. */
    View jumpRow(LinearLayout col) {
        LinearLayout s = a.section(col, 4);
        a.homePage.jumpSection = s;
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView ic = a.ui.iconView(Icons.I.HISTORY, Look.LAVENDER, 24);
        head.addView(ic);
        TextView t = a.ui.text("Jump back in", 24, Look.TEXT, 700);
        LinearLayout.LayoutParams l1 = LibraryUi.wrap();
        l1.leftMargin = a.ui.px(14);
        head.addView(t, l1);
        TextView h = a.ui.text(Device.say(a, "OK opens · Y favorite · Up for more", "Hold a cover for more"), 19, Look.DIM, 400);
        LinearLayout.LayoutParams l2 = LibraryUi.wrap();
        l2.leftMargin = a.ui.px(14);
        head.addView(h, l2);
        a.title(s, head);
        LibraryTiles.Strip st = a.strip(s);
        View first = null;
        int n = Math.min(7, a.data.played.size());
        // upright on a phone the game on the billboard is not shown a second time right under it
        int from = a.homePage.heroNarrow && a.homePage.heroSection != null && a.homePage.heroIndex == 0 && n > 1 ? 1 : 0;
        for (int i = from; i < n; i++) {
            final Library.Game g = a.data.played.get(i);
            View c = a.tiles.cover(g, a.data.extras.get(g.id), null, false, () -> Library.openPage(a, g.id), () -> Library.play(a, a.store, g));
            a.tiles.add(st, c);
            View f = a.focus.key(c, "jump:" + g.id);
            if (first == null) first = f;
        }
        int total = Math.max(a.data.playedTotal, a.data.played.size());
        View all = a.tiles.all(LibraryActivity.num(total), 204, 272, 14,
                () -> a.startActivity(GamesActivity.all(a, "Recently played", LibraryUi.games(total), "last_played=true", "last_played")));
        a.tiles.add(st, all);
        a.focus.key(all, "jump:all");
        return first;
    }

    /** The server has no console at all (not one the Filter hides): Home has no consoles row. */
    private boolean noConsoles() { return a.data.consoles.isEmpty(); }

    /**
     * Your consoles: the first 6 of the consoles the Consoles tab shows (its Filter), most played first as its "Most
     * played", then All N, N the tab's own count (shownConsoles). Until the played numbers arrive, and for ties, the
     * console you played most recently comes first. Its line names the Filter (the row follows it), and when the
     * Filter leaves none the row stays, saying so, with All to the tab where the Filter is changed.
     */
    View consolesRow(LinearLayout col) {
        if (noConsoles()) return null;
        List<LibraryActivity.Console> list = a.consolePart.shownConsoles(UiPrefs.CSORT_PLAYED);
        int filter = UiPrefs.consoleFilter(a);
        String name = UiPrefs.cshowNames(a)[filter];
        String line = list.isEmpty() ? "none with the Consoles tab's Filter: " + name
                : filter == UiPrefs.CSHOW_ALL ? "All · playable first, then most played" : name + " · most played first";
        LinearLayout s = a.section(col, 20);
        a.title(s, a.tiles.head(Icons.I.PAD, Look.LAVENDER, "Your consoles", line));
        LibraryTiles.Strip st = a.strip(s);
        View first = null;
        for (int i = 0; i < Math.min(6, list.size()); i++) {
            final LibraryActivity.Console c = list.get(i);
            View t = a.tiles.consoleShort(c, () -> a.consolePart.openConsole(c));
            a.tiles.add(st, t);
            View f = a.focus.key(t, "con:" + c.slug);
            if (first == null) first = f;
        }
        View all = a.tiles.allWide(list.isEmpty() ? "" : LibraryActivity.num(list.size()), 204, Look.narrow(a) ? LibraryTiles.CONSOLE_N[1] : 104,
                () -> { a.showTab(1); a.enterTab(); });
        a.tiles.add(st, all);
        View f = a.focus.key(all, "con:all");
        return first != null ? first : f;
    }

    /** People are playing: a person card per game on the server, Join (open) / Ask to join (private). */
    View friendsRow(LinearLayout col) {
        if (a.data.playing.isEmpty()) return null;
        LinearLayout s = a.section(col, 28);
        LinearLayout band = a.tiles.band(Look.alpha(Look.GREEN, 0x1A), Look.alpha(Look.GREEN, 0x2E));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.leftMargin = a.ui.px(a.ui.edge() - 28); // its items start at the page's edge, as every row's do (68 on a TV)
        bl.rightMargin = a.ui.px(a.ui.edge() - 28);
        s.addView(band, bl);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.leftMargin = a.ui.px(28);
        band.addView(a.tiles.head(Icons.I.PEOPLE, Look.GREEN, "People are playing", "on your server right now"), hl);
        LibraryTiles.Strip st = a.tiles.strip(28, 24);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = a.ui.px(2);
        band.addView(st.scroll, sl);
        View first = null;
        for (final LibraryActivity.Playing p : a.data.playing) {
            TextView b;
            if (p.joinable) {
                b = a.ui.button(LibraryUi.JOIN, "Join", Icons.I.PLAY, LibraryUi.S_50, () -> PlayingWatch.join(a, p, a.data.base));
                Hands.guard(b, "Join on Home", p::key);
            } else if (PlayingWatch.canAsk(p)) b = a.ui.button(LibraryUi.ASK, "Ask to join", Icons.I.PEOPLE, LibraryUi.S_50, () -> PlayingWatch.ask(a, p));
            else b = a.ui.button(LibraryUi.SECONDARY, "Game page", null, LibraryUi.S_50, () -> Library.openPage(a, p.romId));
            b.setOnLongClickListener(v -> { personMenu(p); return true; });
            LibraryFeed.Detail d = LibraryFeed.cachedDetail(p.romId);
            // the cover once the game's read is in; "" when RomM couldn't give it (its stand-in); null while it's asked
            View card = a.tiles.friend(p, d != null ? d.game.cover : LibraryFeed.detailMissed(p.romId) || p.romId <= 0 ? "" : null, b);
            a.tiles.add(st, card);
            a.keys.put(b, "friend:" + p.host + "|" + p.romId);
            if (first == null) first = b;
        }
        return first;
    }

    /** Hold OK on a person: join or ask, their game's page, a message. */
    private void personMenu(final LibraryActivity.Playing p) {
        final List<String> labels = new ArrayList<>();
        final List<Icons.Icon> icons = new ArrayList<>();
        final List<Runnable> runs = new ArrayList<>();
        if (p.joinable) { labels.add("Join"); icons.add(Icons.I.PLAY); runs.add(() -> PlayingWatch.join(a, p, a.data.base)); }
        else if (PlayingWatch.canAsk(p)) { labels.add("Ask to join"); icons.add(Icons.I.PEOPLE); runs.add(() -> PlayingWatch.ask(a, p)); }
        labels.add("Game page"); icons.add(Icons.I.INFO); runs.add(() -> Library.openPage(a, p.romId));
        if (Hangout.online(p.host) || Presence.canSend(a.data.base)) {
            labels.add("Send a message"); icons.add(Icons.I.CHAT); runs.add(() -> Messages.message(a, a.data.base, p.host));
        }
        Ui.dialog(a, (p.host.isEmpty() ? "Someone" : p.host) + (p.game.isEmpty() ? "" : " · " + p.game))
                .setItems(labels.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> runs.get(w).run())
                .show();
    }

    /** Because you played X: RomM's recommendations with the reason under each card. */
    View recsRow(LinearLayout col) {
        if (a.data.side == null || a.data.side.recs.isEmpty()) return null;
        // the board's 4 cards. "Because you played X" when 4 come from X (the first game RomM names); a mix of
        // reasons is titled as one
        String seed = a.data.side.recs.get(0).seed;
        List<LibraryFeed.Rec> recs = new ArrayList<>();
        if (!seed.isEmpty()) for (LibraryFeed.Rec r : a.data.side.recs) if (seed.equals(r.seed) && recs.size() < 4) recs.add(r);
        if (recs.size() < Math.min(4, a.data.side.recs.size())) {
            recs.clear();
            for (LibraryFeed.Rec r : a.data.side.recs) if (recs.size() < 4) recs.add(r);
            for (LibraryFeed.Rec r : recs) if (!seed.equals(r.seed)) { seed = ""; break; }
        }
        LinearLayout s = a.section(col, 20);
        a.title(s, a.tiles.head(Icons.I.STAR, Look.AMBER, seed.isEmpty() ? "Recommended for you" : "Because you played " + seed, "recommended by RomM"));
        LibraryTiles.Strip st = a.strip(s);
        View first = null;
        for (int i = 0; i < recs.size(); i++) {
            final LibraryFeed.Rec r = recs.get(i);
            View c = a.tiles.rec(r, () -> Library.openPage(a, r.game.id), () -> Library.play(a, a.store, r.game));
            a.tiles.add(st, c);
            View f = a.focus.key(c, "rec:" + r.game.id);
            if (first == null) first = f;
        }
        // every game RomM recommends (up to 50) as a grid
        if (a.data.side.recs.size() > recs.size()) {
            final List<LibraryFeed.Rec> every = new ArrayList<>(a.data.side.recs);
            View all = a.tiles.all(LibraryActivity.num(every.size()), 204, 200, 16, () -> allRecs(every));
            a.tiles.add(st, all);
            a.focus.key(all, "rec:all");
        }
        return first;
    }

    private void allRecs(List<LibraryFeed.Rec> recs) {
        StringBuilder q = new StringBuilder();
        for (LibraryFeed.Rec r : recs) q.append(q.length() == 0 ? "" : "&").append("rom_ids=").append(r.game.id);
        a.startActivity(GamesActivity.all(a, "Recommended for you", LibraryUi.games(recs.size()), q.toString(), "name"));
    }

    String addedHint() {
        long week = System.currentTimeMillis() - 7L * 86_400_000L;
        boolean thisWeek = !a.data.added.isEmpty();
        for (int i = 0; i < Math.min(8, a.data.added.size()); i++) {
            LibraryFeed.Extra x = a.data.extras.get(a.data.added.get(i).id);
            if (x == null || x.added < week) { thisWeek = false; break; }
        }
        return thisWeek ? "to your library this week" : "newest first";
    }

    /** A row of covers with names (Recently added, Favorites): day tags on new games, All N at the end. */
    View gameRow(LinearLayout col, String key, Icons.Icon icon, int color, String title, String hint, List<Library.Game> games,
                         int total, Runnable all) {
        if (games.isEmpty()) return null;
        LinearLayout s = a.section(col, 20);
        a.title(s, a.tiles.head(icon, color, title, hint));
        LibraryTiles.Strip st = a.strip(s);
        View first = null;
        boolean tags = "new".equals(key);
        for (int i = 0; i < Math.min(7, games.size()); i++) { // the board's 7, then All
            final Library.Game g = games.get(i);
            LibraryFeed.Extra x = a.data.extras.get(g.id);
            String tag = tags && x != null ? LibraryFeed.dayTag(x.added) : null;
            View c = a.tiles.cover(g, x, tag, true, () -> Library.openPage(a, g.id), () -> Library.play(a, a.store, g));
            a.tiles.add(st, c);
            View f = a.focus.key(c, key + ":" + g.id);
            if (first == null) first = f;
        }
        View allTile = a.tiles.all(LibraryActivity.num(Math.max(total, games.size())), 204, 272, 14, all);
        a.tiles.add(st, allTile);
        a.focus.key(allTile, key + ":all");
        return first;
    }

    /** Random pick & anniversaries: one panel. The random card's Y rolls another game. */
    View anniversariesRow(LinearLayout col) {
        LibraryActivity.Side sd = a.data.side;
        if (sd == null || (sd.random == null && sd.anniversaries.isEmpty())) return null;
        LinearLayout s = a.section(col, 24);
        LinearLayout band = a.tiles.band(0xFF141119, Look.HBAR_LINE);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.leftMargin = a.ui.px(a.ui.edge() - 28); // its items start at the page's edge, as every row's do (68 on a TV)
        bl.rightMargin = a.ui.px(a.ui.edge() - 28);
        s.addView(band, bl);
        boolean ann = !sd.anniversaries.isEmpty();
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.leftMargin = a.ui.px(28);
        band.addView(a.tiles.head(ann ? Icons.I.CAKE : Icons.I.DICE, Look.PINK, ann ? "Anniversaries" : "Random pick",
                ann ? "released this week, years ago" : Device.say(a, "Y for another one", "one game, picked for you")), hl);
        LibraryTiles.Strip st = a.tiles.strip(28, 24);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = a.ui.px(2);
        band.addView(st.scroll, sl);
        View first = null;
        if (sd.random != null) {
            final Library.Game g = sd.random.game;
            View r = a.tiles.randomPick(g, () -> Library.openPage(a, g.id), this::reroll);
            a.tiles.add(st, r);
            first = a.focus.key(r, "rand");
        }
        for (int i = 0; i < Math.min(6, sd.anniversaries.size()); i++) { // the board's 6 after the random pick
            final Library.Game g = sd.anniversaries.get(i);
            LibraryFeed.Extra x = a.data.extras.get(g.id);
            int years = x == null ? 0 : LibraryFeed.yearsAgo(x.released);
            View c = a.tiles.cover(g, x, years > 0 ? years + (years == 1 ? " year" : " years") : null, true,
                    () -> Library.openPage(a, g.id), () -> Library.play(a, a.store, g));
            a.tiles.add(st, c);
            View f = a.focus.key(c, "ann:" + g.id);
            if (first == null) first = f;
        }
        return first;
    }

    private boolean rolling;

    /** Y on the random pick: another one. */
    private void reroll() {
        if (a.data == null || rolling) return;
        rolling = true;
        final LibraryActivity.Data d = a.data;
        Work.SOON.execute(() -> {
            LibraryFeed.Detail r = LibraryFeed.random(d.base, null);
            a.runOnUiThread(() -> {
                rolling = false;
                if (!Ui.alive(a) || r == null || d.side == null) return;
                d.side.random = r;
                d.extras.put(r.game.id, r.extra);
                if (a.data == d && a.tab == 0) a.renderLater();
            });
        });
    }

    /** Your library: RomM's numbers (not focusable). */
    void libraryRow(LinearLayout col) {
        LinearLayout s = a.section(col, 24);
        a.title(s, a.tiles.head(Icons.I.BOOKMARKS, Look.LAVENDER, "Your library", "from RomM", 24));
        int games = a.data.side != null && a.data.side.stats[0] >= 0 ? a.data.side.stats[0] : 0;
        if (games <= 0) for (LibraryActivity.Console c : a.data.byCount) games += c.count;
        int streamed = 0;
        for (LibraryActivity.Console c : a.data.byCount) if (c.streamed) streamed++;
        int colls = a.data.mine.size();
        for (Integer n : a.data.totals.values()) colls += n == null ? 0 : n;
        boolean narrow = Look.narrow(a); // upright: two to a line
        LinearLayout line = new LinearLayout(a);
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        String[][] stats = {{LibraryActivity.num(games), games == 1 ? "game" : "games"}, {LibraryActivity.num(a.data.byCount.size()), a.data.byCount.size() == 1 ? "console" : "consoles"},
                {LibraryActivity.num(streamed), (streamed == 1 ? "console streams" : "consoles stream") + (Look.narrow(a) ? "" : " from your server")}, {LibraryActivity.num(colls), colls == 1 ? "collection" : "collections"}};
        Icons.Icon[] icons = {Icons.I.BOOKMARKS, Icons.I.PAD, Icons.I.STREAM, Icons.I.STAR};
        for (int i = 0; i < stats.length; i++) {
            if (narrow && i > 0 && i % 2 == 0) {
                lines.addView(line);
                line = new LinearLayout(a);
            }
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, a.ui.px(112), 1);
            if (narrow ? i % 2 > 0 : i > 0) l.leftMargin = a.ui.px(24);
            if (narrow && i >= 2) l.topMargin = a.ui.px(24);
            line.addView(a.tiles.stat(icons[i], stats[i][0], stats[i][1]), l);
        }
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.leftMargin = a.ui.px(a.ui.edge());
        ll.rightMargin = a.ui.px(a.ui.edge());
        ll.topMargin = a.ui.px(12);
        if (narrow) {
            lines.addView(line);
            s.addView(lines, ll);
        } else s.addView(line, ll);
    }
}
