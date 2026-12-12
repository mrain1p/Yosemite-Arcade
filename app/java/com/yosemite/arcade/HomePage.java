package com.yosemite.arcade;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * Home's page: the billboard (hero) for the game you played last or the one focused in Jump back in (its
 * poster, facts, Resume / Play and the game page, wide or upright; its backdrop is HomeBackdrop), and the order of the
 * rows under it (HomeRows). Main thread.
 */
final class HomePage {

    private final LibraryActivity a;

    HomePage(LibraryActivity a) { this.a = a; }

    LinearLayout heroSection, heroInfo, jumpSection;
    private FrameLayout heroPoster;
    TextView heroPlay, heroPage;
    int heroIndex;
    boolean heroNarrow;            // the billboard was laid out upright (one column)
    private static final int HERO_N_W = 208, HERO_N_H = 300; // its poster then
    private Runnable heroFetch;

    View homeTab(LinearLayout col) {
        View first = null;
        heroSection = null;
        jumpSection = null;
        if (!a.data.played.isEmpty()) {
            heroIndex = Look.narrow(a) || UiPrefs.homeBackdrop(a) == UiPrefs.BACKDROP_STILL ? 0 : Math.max(0, Math.min(heroIndex, Math.min(7, a.data.played.size()) - 1));
            heroSection(col);
            first = a.homeRows.jumpRow(col);
        }
        for (String id : UiPrefs.homeRowsShown(a)) {
            View f = null;
            switch (id) {
                case UiPrefs.ROW_CONSOLES: f = a.homeRows.consolesRow(col); break;
                case UiPrefs.ROW_FRIENDS: f = a.homeRows.friendsRow(col); break;
                case UiPrefs.ROW_BECAUSE: f = a.homeRows.recsRow(col); break;
                case UiPrefs.ROW_NEW: f = a.homeRows.gameRow(col, "new", Icons.I.SPARKLE, Look.BLUE, "Recently added", a.homeRows.addedHint(), a.data.added, a.data.addedTotal,
                        () -> a.startActivity(GamesActivity.all(a, "Recently added", null, null, "created_at"))); break;
                case UiPrefs.ROW_RANDOM: f = a.homeRows.anniversariesRow(col); break;
                case UiPrefs.ROW_FAVORITES: f = a.homeRows.gameRow(col, "fav", Icons.I.HEART, Look.RED, "Favorites", null, a.data.favorites, a.data.favTotal,
                        () -> a.startActivity(GamesActivity.all(a, "Favorites", null, "favorite=true", "name"))); break;
                case UiPrefs.ROW_LIBRARY: a.homeRows.libraryRow(col); break;
                default: break;
            }
            if (first == null) first = f;
        }
        if (first == null) a.emptyNote(col, "Nothing here yet: your consoles and games show up once RomM has some.");
        if (heroSection != null) a.backdropPart.showBackdrop();
        return first;
    }

    /** The billboard: poster, what you played and when, facts, progress, Resume / Game page / ···. */
    private void heroSection(LinearLayout col) {
        // upright on a phone: short, so the rows under it start on the first screen: the poster small at the left, a
        // few words beside it, Resume as wide as its word with ··· beside it (a tap on the poster opens the page)
        final boolean narrow = Look.narrow(a);
        heroNarrow = narrow;
        LinearLayout hero = new LinearLayout(a);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        hero.setPadding(a.ui.px(a.ui.edge()), narrow ? a.ui.px(16) : 0, a.ui.px(a.ui.edge()), 0);
        heroPoster = new FrameLayout(a);
        heroPoster.setElevation(a.ui.px(16));
        hero.addView(heroPoster, narrow ? new LinearLayout.LayoutParams(a.ui.px(HERO_N_W), a.ui.px(HERO_N_H)) : new LinearLayout.LayoutParams(a.ui.px(220), a.ui.px(308)));
        if (narrow) a.ui.clickable(heroPoster, () -> { Library.Game g = heroGame(); if (g != null) Library.openPage(a, g.id); });
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setClipChildren(false);
        text.setClipToPadding(false);
        heroInfo = new LinearLayout(a);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        text.addView(heroInfo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setClipChildren(false);
        heroPlay = a.ui.button(LibraryUi.PRIMARY, "Resume", Icons.I.PLAY, LibraryUi.S_76, this::heroPlay);
        Hands.guard(heroPlay, "Resume on Home", () -> { Library.Game g = heroGame(); return g == null ? 0 : g.id; }); // by finger: no start from a tap aimed at what was there before
        buttons.addView(heroPlay);
        heroPage = a.ui.button(LibraryUi.SECONDARY, "Game page", null, LibraryUi.S_76, () -> { Library.Game g = heroGame(); if (g != null) Library.openPage(a, g.id); });
        ((LinearLayout.LayoutParams) heroPage.getLayoutParams()).leftMargin = a.ui.px(16) - 2 * a.ui.inset();
        buttons.addView(heroPage);
        TextView more = a.ui.moreButton("···", () -> { Library.Game g = heroGame(); if (g != null) QuickActions.show(a, a.store, g, a::refreshSoon); });
        ((LinearLayout.LayoutParams) more.getLayoutParams()).leftMargin = a.ui.px(narrow ? 12 : 16) - 2 * a.ui.inset();
        buttons.addView(more);
        // Left on the first button and Right on the last stay: Android's own search dropped into a cover of the row below
        heroPlay.setId(View.generateViewId());
        heroPlay.setNextFocusLeftId(heroPlay.getId());
        more.setId(View.generateViewId());
        more.setNextFocusRightId(more.getId());
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = a.ui.px(17) - a.ui.inset();
        bl.leftMargin = -a.ui.inset();
        text.addView(buttons, bl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = a.ui.px(narrow ? 28 : 40);
        hero.addView(text, tl);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, narrow ? ViewGroup.LayoutParams.WRAP_CONTENT : a.ui.px(372));
        col.addView(hero, hl);
        if (narrow) hero.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> { if (bt != ob) a.backdropPart.fitBackdrop(); });
        heroSection = hero;
        a.entries.put(hero, heroPlay);
        a.keys.put(heroPlay, "hero:play");
        a.keys.put(heroPage, "hero:page");
        a.keys.put(more, "hero:more");
        fillHero();
    }

    Library.Game heroGame() {
        if (a.data == null || a.data.played.isEmpty()) return null;
        return a.data.played.get(Math.max(0, Math.min(heroIndex, a.data.played.size() - 1)));
    }

    private void heroPlay() {
        Library.Game g = heroGame();
        if (g == null) return;
        if (playable(g.platform)) Library.play(a, a.store, g);
        else Library.openPage(a, g.id);
    }

    static boolean playable(String slug) {
        return Library.how(slug).plays();
    }

    /** What the list knew about a game, completed by its own page once that was read. */
    LibraryFeed.Extra extraOf(int id) {
        LibraryFeed.Extra x = a.data == null ? null : a.data.extras.get(id);
        LibraryFeed.Detail d = LibraryFeed.cachedDetail(id);
        if (d == null) return x;
        // the page's facts first, then the fresh list on top: a completion you changed since wins over the cached page
        LibraryFeed.Extra m = new LibraryFeed.Extra();
        LibraryFeed.fill(m, d.extra);
        LibraryFeed.fill(m, x);
        if (x != null && x.user) m.completion = x.completion;
        return m;
    }

    /** The billboard shows the focused Jump back in game (or the newest one: "Still"). */
    void fillHero() {
        final Library.Game g = heroGame();
        if (g == null || heroInfo == null) return;
        LibraryFeed.Extra x = extraOf(g.id);
        // poster
        heroPoster.removeAllViews();
        heroPoster.setBackground(a.tiles.diagonal(LibraryTiles.hue(g.platform), 16));
        heroPoster.setOutlineProvider(a.ui.outline(16));
        heroPoster.addView(heroNarrow ? a.tiles.art(g, HERO_N_W, HERO_N_H, 16) : a.tiles.art(g, 220, 308, 16), HomeBackdrop.match());
        if (heroNarrow) heroPoster.setContentDescription(g.name); // (a tap opens its page: the cover alone shows no words)
        heroInfo.removeAllViews();
        if (heroNarrow) { fillHeroNarrow(g, x); return; }
        // eyebrow: CONTINUE PLAYING · PLAYED TONIGHT
        SpannableStringBuilder eb = new SpannableStringBuilder((heroIndex == 0 ? "Continue playing" : "Jump back in").toUpperCase(java.util.Locale.ROOT));
        String ago = LibraryFeed.ago(g.lastPlayed);
        if (!ago.isEmpty()) {
            int st = eb.length();
            eb.append("  ·  PLAYED ").append(ago.toUpperCase(java.util.Locale.ROOT));
            eb.setSpan(new ForegroundColorSpan(Look.MUTED), st, eb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView eye = a.ui.text("", 18, Look.LAVENDER, 700);
        eye.setText(eb);
        eye.setLetterSpacing(.14f);
        eye.setSingleLine(true);
        eye.setCompoundDrawables(Icons.draw(Icons.I.PLAYCIRCLE, Look.LAVENDER, a.ui.px(22)), null, null, null);
        eye.setCompoundDrawablePadding(a.ui.px(10));
        heroInfo.addView(eye);
        TextView title = a.tiles.line(g.name, heroNarrow ? 52 : 72, Look.TEXT, 700);
        title.setLetterSpacing(-.01f);
        if (heroNarrow) { title.setSingleLine(false); title.setMaxLines(2); }
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = a.ui.px(13);
        heroInfo.addView(title, tl);
        // facts (upright: they wrap onto more lines)
        ViewGroup chips;
        if (heroNarrow) chips = new FlowRow(a, a.ui.px(10), a.ui.px(10));
        else {
            LinearLayout one = new LinearLayout(a);
            one.setGravity(Gravity.CENTER_VERTICAL);
            chips = one;
        }
        String year = x == null ? "" : LibraryTiles.year(x.released);
        addChip(chips, a.tiles.heroChip(LibraryTiles.join(" · ", BrowseUi.shortName(g.platform, g.platformName), year), null, 0));
        if (x != null && !x.genre.isEmpty()) addChip(chips, a.tiles.heroChip(x.genre, null, 0));
        if (x != null && !x.players.isEmpty()) addChip(chips, a.tiles.heroChip(x.players, null, 0));
        if (x != null && (!x.region.isEmpty() || !x.langs.isEmpty())) {
            String flag = Marks.flag(x.region);
            addChip(chips, a.tiles.heroChip((flag.isEmpty() ? "" : flag + " ") + LibraryTiles.join(" · ", x.region, x.langs), null, 0));
        }
        if (x != null && x.rating > 0) addChip(chips, a.tiles.heroChip(String.valueOf(x.rating), Icons.I.STAR, Look.AMBER));
        // how it plays (the old Continue card said so; the board has no place for it, so it closes the facts)
        How h = Library.how(g.platform);
        String how = h.plays() ? h.line(Device.here(a), Store.Server.inSentence(a.store.active()), "") : null;
        if (h == How.STREAMED) addChip(chips, a.tiles.heroChip(how, Icons.I.STREAM, Look.LAVENDER));
        else if (h == How.HERE) addChip(chips, a.tiles.heroChip(how, Icons.here(a), Look.GREEN));
        LinearLayout.LayoutParams cl = heroNarrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) : LibraryUi.wrap();
        cl.topMargin = a.ui.px(13);
        heroInfo.addView(chips, cl);
        // progress: your completion in RomM and the time you played
        int pct = x == null ? -1 : x.completion;
        long ms = LibraryFeed.cachedPlayMs(g.id);
        String played = ms > 0 ? LibraryFeed.duration(ms) : "";
        if (pct > 0 || !played.isEmpty()) {
            LinearLayout prog = new LinearLayout(a);
            prog.setGravity(Gravity.CENTER_VERTICAL);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            if (pct > 0) {
                prog.addView(a.tiles.bar(pct, 280, 8), new LinearLayout.LayoutParams(a.ui.px(280), a.ui.px(8)));
                sb.append(pct + "%");
                sb.setSpan(new ForegroundColorSpan(Look.TEXT), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new Look.FontSpan(Look.font(700), a.ui.px(19)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.append(" complete");
                if (!played.isEmpty()) sb.append(" · ");
            }
            if (!played.isEmpty()) sb.append(played).append(" played");
            TextView t = a.ui.text("", 19, Look.MUTED, 400);
            t.setText(sb);
            LinearLayout.LayoutParams pl = LibraryUi.wrap();
            if (pct > 0) pl.leftMargin = a.ui.px(16);
            prog.addView(t, pl);
            LinearLayout.LayoutParams ppl = LibraryUi.wrap();
            ppl.topMargin = a.ui.px(13);
            heroInfo.addView(prog, ppl);
        }
        // the buttons: Resume (Play with nothing to continue, as its page says) when it plays here, otherwise its page
        boolean canPlay = playable(g.platform);
        heroPlay.setText(canPlay ? LibraryFeed.startWord(g.id) : "Game page");
        heroPlay.setCompoundDrawables(canPlay ? Icons.draw(Icons.I.PLAY, Look.WHITE, a.ui.px(26)) : null, null, null, null);
        heroPage.setVisibility(canPlay && !heroNarrow ? View.VISIBLE : View.GONE); // (upright the poster opens the page)
        if (!canPlay && heroPage.hasFocus()) heroPlay.requestFocus();
        a.backdropPart.showBackdrop();
        heroDetail(g);
    }

    /**
     * The billboard's words upright on a phone, beside the small poster: what it is, the game's name, one line of
     * facts and one of when and how long you played. The rest is on the game's page, a tap on the poster away.
     */
    private void fillHeroNarrow(Library.Game g, LibraryFeed.Extra x) {
        TextView eye = a.ui.text((heroIndex == 0 ? "Continue playing" : "Jump back in").toUpperCase(java.util.Locale.ROOT), 18, Look.LAVENDER, 700);
        eye.setLetterSpacing(.12f);
        eye.setSingleLine(true);
        heroInfo.addView(eye);
        TextView title = a.tiles.line(g.name, 40, Look.TEXT, 700);
        title.setSingleLine(false);
        title.setMaxLines(2);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = a.ui.px(8);
        heroInfo.addView(title, tl);
        String year = x == null ? "" : LibraryTiles.year(x.released);
        TextView facts = a.tiles.line(LibraryTiles.join(" \u00B7 ", BrowseUi.shortName(g.platform, g.platformName), year, x == null ? "" : x.genre), 22, Look.SOFT, 400);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.topMargin = a.ui.px(8);
        heroInfo.addView(facts, fl);
        String ago = LibraryFeed.ago(g.lastPlayed);
        long ms = LibraryFeed.cachedPlayMs(g.id);
        int pct = x == null ? -1 : x.completion;
        String when = LibraryTiles.join(" \u00B7 ", ago.isEmpty() ? "" : "Played " + ago, ms > 0 ? LibraryFeed.duration(ms) : "", pct > 0 ? pct + "% complete" : "");
        if (!when.isEmpty()) {
            TextView w = a.tiles.line(when, 22, Look.MUTED, 400);
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wl.topMargin = a.ui.px(6);
            heroInfo.addView(w, wl);
        }
        boolean canPlay = playable(g.platform);
        heroPlay.setText(canPlay ? LibraryFeed.startWord(g.id) : "Game page");
        heroPlay.setCompoundDrawables(canPlay ? Icons.draw(Icons.I.PLAY, Look.WHITE, a.ui.px(26)) : null, null, null, null);
        heroPage.setVisibility(View.GONE); // (the poster opens the page)
        a.backdropPart.showBackdrop();
        heroDetail(g);
    }

    private void addChip(ViewGroup chips, View c) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.ui.px(38));
        if (chips.getChildCount() > 0 && !(chips instanceof FlowRow)) l.leftMargin = a.ui.px(10);
        chips.addView(c, l);
    }

    /** The billboard's game page facts (rating, players, screenshot) and play time, read once it stays focused. */
    private final Map<Integer, Long> heroMissed = new HashMap<>(); // game -> when its facts couldn't be read

    private void heroDetail(final Library.Game g) {
        if (a.data == null) return;
        if (LibraryFeed.cachedDetail(g.id) != null && LibraryFeed.cachedPlayMs(g.id) >= 0 && LibraryFeed.cachedResumes(g.id) != null) return;
        // a game whose page can't be read now (server restarting, game deleted) is asked for again after a minute,
        // not on every redraw
        Long missed = heroMissed.get(g.id);
        if (missed != null && android.os.SystemClock.uptimeMillis() - missed < 60_000) return;
        final String base = a.data.base;
        if (heroFetch != null) a.body.removeCallbacks(heroFetch);
        heroFetch = () -> Work.FEED.execute(() -> {
            boolean had = LibraryFeed.cachedDetail(g.id) != null;
            String word = LibraryFeed.startWord(g.id);
            LibraryFeed.detail(base, g.id);
            LibraryFeed.resumes(base, g.id);
            final boolean wordChanged = !word.equals(LibraryFeed.startWord(g.id));
            if (LibraryFeed.cachedPlayMs(g.id) < 0) LibraryFeed.playMs(base, g.id);
            final boolean got = LibraryFeed.cachedDetail(g.id) != null && LibraryFeed.cachedPlayMs(g.id) >= 0;
            a.runOnUiThread(() -> {
                if (got) heroMissed.remove(g.id); else heroMissed.put(g.id, android.os.SystemClock.uptimeMillis());
                Library.Game now = heroGame();
                if (!Ui.alive(a) || now == null || now.id != g.id || heroInfo == null) return;
                if (!had || wordChanged || LibraryFeed.cachedPlayMs(g.id) > 0) fillHero();
            });
        });
        a.body.postDelayed(heroFetch, 250);
    }

}
