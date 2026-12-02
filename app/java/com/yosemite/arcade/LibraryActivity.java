package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Arcade TV's own library home (milestone 6; boards "Home tab", "Consoles tab", "Collections tab"):
 * three tabs switched with LB / RB or from the top bar.
 *   Home         continue playing, your consoles, recently played, favorites, recently added, settings
 *   Consoles     every console with games, sortable and filterable
 *   Collections  yours, and RomM's automatic ones: play modes, franchises, genres
 * Opening a game shows RomM's game page for now; Play / Resume / Y start it (native stream or in-browser).
 */
public class LibraryActivity extends TvActivity {

    static final String[] TABS = {"Home", "Consoles", "Collections"};
    /** Set by Search's copy of the top bar: the tab to show when the library comes back to the front (-1: none). */
    static int wantTab = -1;

    private Store store;
    private LibraryUi ui;
    private FrameLayout body;
    private final TextView[] tabViews = new TextView[3];
    private int tab = -1;
    private Data data;
    private boolean loading;
    private int consoleSort; // 0 most played, 1 A-Z, 2 most games
    private int consoleFilter; // 0 all, 1 streamed, 2 on this TV

    /** Everything the three tabs show, kept so coming back is instant. */
    static final class Data {
        String serverId, base;
        boolean home, needsSignIn;
        final List<Console> consoles = new ArrayList<>(); // most played first
        final List<Library.Game> played = new ArrayList<>(), favorites = new ArrayList<>(), added = new ArrayList<>();
        final List<Coll> mine = new ArrayList<>(), modes = new ArrayList<>(), franchises = new ArrayList<>(), genres = new ArrayList<>();
        Set<String> streamed;
        final Map<String, Integer> totals = new HashMap<>(); // automatic collections of each kind
        final List<Console> byCount = new ArrayList<>();      // every console, biggest first (before "played first")
        final List<Playing> playing = new ArrayList<>();      // other people's games on this server you can join now
        java.util.concurrent.Future<Data> rowsLater;          // the game rows, when RomM is slow with them
    }

    static final class Console {
        int id, count;
        String slug, name;
        boolean streamed;
    }

    /** Someone else on this server playing with "Play with others" on: their game can be joined. */
    static final class Playing {
        String host, game, platform, container;
        int romId;
        String key() { return host + '|' + romId + '|' + platform + '|' + container; }
    }

    static volatile String debugPlaying; // test hook, set by HomeActivity in debug mode only

    /** RomM's list of joinable games (never our own). Blocking. */
    private static List<Playing> playingNow(String base) {
        List<Playing> out = new ArrayList<>();
        String fake = debugPlaying;
        if (fake != null) {
            String[] f = fake.split("[|]");
            if (f.length >= 5) {
                Playing p = new Playing();
                p.host = f[0]; p.game = f[1]; p.platform = f[3]; p.container = f[4];
                try { p.romId = Integer.parseInt(f[2]); } catch (Exception ignored) { }
                if (p.romId > 0) out.add(p);
            }
        }
        JSONObject j = Library.json(base + "/api/streaming/sessions/joinable");
        JSONArray a = j == null ? null : j.optJSONArray("sessions");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optInt("rom_id") <= 0) continue;
            Playing p = new Playing();
            p.host = RommApi.str(o, "host_username");
            p.game = RommApi.str(o, "rom_name");
            p.platform = RommApi.str(o, "platform");
            p.container = RommApi.str(o, "container");
            p.romId = o.optInt("rom_id");
            out.add(p);
        }
        return out;
    }

    static final class Coll {
        String name, query; // query: the /api/roms filter for its games
        int count;
        final List<String> covers = new ArrayList<>();
    }

    private static Data last;

    static Data lastData() { return last; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        if (store.active() == null) { startActivity(new Intent(this, HomeActivity.class)); finish(); return; }
        ui = new LibraryUi(this);
        build();
        if (last != null && store.active().id.equals(last.serverId)) data = last;
        showTab(b != null ? b.getInt("tab", 0) : 0);
        load();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", Math.max(0, tab));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (body != null) body.postDelayed(watchPlaying, 40_000);
        if (wantTab >= 0 && wantTab < TABS.length && tabViews[0] != null) {
            int t = wantTab;
            if (t != tab) showTab(t);
            tabViews[t].requestFocus();
        }
        wantTab = -1;
        if (data != null && System.currentTimeMillis() - loadedAt > 30_000) load(); // played something: refresh rows
        else if (data == null && !loading) load(); // couldn't reach the server last time: try again
    }

    private final Runnable retryLoad = () -> { if (data == null && !loading && !isFinishing()) load(); };

    // ---- frame --------------------------------------------------------------------------------

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        Store.Server s = store.active();
        String name = s.name == null || s.name.trim().isEmpty() || s.name.matches("[0-9.:]+") ? "RomM" : s.name.trim();
        // a newer Arcade TV was found (the once-a-day check): say so here until it's installed
        String found = store.updateFound();
        ui.updateLabel = found.isEmpty() || Updates.compare(found, BuildInfo.VERSION) <= 0 ? null : "Update " + found;
        ui.updateClick = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "about"));
        View bar = ui.topBar(name, false, TABS, tabViews, this::showTab,
                () -> startActivity(new Intent(this, SearchActivity.class)),
                () -> startActivity(new Intent(this, SettingsActivity.class)));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(64), Gravity.TOP);
        bl.setMargins(ui.px(96), ui.px(36), ui.px(96), 0);
        root.addView(bar, bl);
        body = new FrameLayout(this);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        cl.topMargin = ui.px(112);
        root.addView(body, cl);
    }

    private boolean rendering; // rebuilding: focus jumping to a tab mustn't switch tabs
    private ScrollView scroll;       // the current tab's page
    private LinearLayout column;     // its sections, top to bottom
    private View firstItem;          // where Down from the tabs lands
    private final java.util.WeakHashMap<View, View> lastIn = new java.util.WeakHashMap<>(); // row -> item last used in it

    private void showTab(int i) {
        if (rendering) return;
        if (i == tab && body.getChildCount() > 0) return;
        tab = i;
        for (int t = 0; t < tabViews.length; t++) ui.styleTab(tabViews[t], t == i);
        render(false);
    }

    /** Builds the current tab's content. keepFocus: a refresh, so don't move the selection to the top. */
    private void render(boolean keepFocus) {
        rendering = true;
        try { renderNow(keepFocus); } finally { rendering = false; }
    }

    private void renderNow(boolean keepFocus) {
        View focused = getCurrentFocus();
        boolean inBar = focused != null && isTab(focused) && !firstData;
        // a refresh (coming back after a game, new data): remember the place, to put the selection back
        int keepSection = -1, keepItem = -1, keepY = scroll != null ? scroll.getScrollY() : 0;
        if (keepFocus && focused != null && column != null) {
            View sec = sectionOf(focused);
            if (sec != null) {
                keepSection = column.indexOfChild(sec);
                keepItem = focusables(sec).indexOf(focused);
            }
        }
        body.removeAllViews();
        scroll = null; column = null; firstItem = null;
        if (data == null) {
            TextView t = ui.text(loading ? "Loading your library…" : "Can't reach your server right now · trying again", 26, LibraryUi.MUTED, false);
            if (!loading) { body.removeCallbacks(retryLoad); body.postDelayed(retryLoad, 8000); } // a Wi-Fi blip: retry by itself
            body.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            if (!inBar) tabViews[tab].requestFocus();
            return;
        }
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipChildren(false);
        sc.setClipToPadding(false);
        sc.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(ui.px(96), ui.px(24), ui.px(96), ui.px(120));
        sc.addView(col);
        body.addView(sc);
        View first;
        if (tab == 0) first = homeTab(col);
        else if (tab == 1) first = consolesTab(col);
        else first = collectionsTab(col);
        scroll = sc; column = col; firstItem = first;
        if (!inBar && keepSection >= 0 && keepSection < col.getChildCount()) {
            java.util.List<View> items = focusables(col.getChildAt(keepSection));
            if (!items.isEmpty()) {
                items.get(Math.max(0, Math.min(keepItem, items.size() - 1))).requestFocus();
                final int y = keepY;
                sc.post(() -> sc.scrollTo(0, y));
                return;
            }
        }
        if (!inBar && !keepFocus && first != null) first.requestFocus();
        else if (!inBar && keepFocus && (focused == null || !focused.isAttachedToWindow()) && first != null) first.requestFocus();
    }

    private boolean isTab(View v) {
        for (TextView t : tabViews) if (t == v) return true;
        return false;
    }

    /** The page section (a direct child of the column) a view sits in, or null. */
    private View sectionOf(View v) {
        if (column == null) return null;
        while (v != null && v.getParent() != column) v = v.getParent() instanceof View ? (View) v.getParent() : null;
        return v;
    }

    private static java.util.List<View> focusables(View section) {
        java.util.ArrayList<View> out = new java.util.ArrayList<>();
        section.addFocusables(out, View.FOCUS_DOWN);
        return out;
    }

    /** A sideways-scrolling row of covers or tiles (as opposed to a grid or a line of buttons). */
    private static boolean isRow(View section) {
        if (section instanceof android.widget.HorizontalScrollView) return true;
        if (!(section instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) section;
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i) instanceof android.widget.HorizontalScrollView) return true;
        return false;
    }

    /**
     * Up and Down between the page's sections. Into a row: the item last used there, else its first (Android's
     * own search picks whatever is nearest, which drifts sideways row after row). Up from the top: the open tab
     * (not whichever tab happens to be above). Down from a tab: that tab's first item.
     */
    private boolean moveVertically(boolean down) {
        View f = getCurrentFocus();
        if (f == null) return false;
        if (isTab(f)) {
            if (!down) return true;
            for (int i = 0; i < tabViews.length; i++) if (tabViews[i] == f && i != tab) showTab(i);
            if (firstItem != null) { firstItem.requestFocus(); return true; }
            return false;
        }
        View sec = sectionOf(f);
        if (sec == null) return false;
        if (isRow(sec)) lastIn.put(sec, f);
        int i = column.indexOfChild(sec);
        for (int j = i + (down ? 1 : -1); j >= 0 && j < column.getChildCount(); j += down ? 1 : -1) {
            View s = column.getChildAt(j);
            if (!s.hasFocusable()) continue;
            if (!isRow(s)) return false; // a grid or buttons: the nearest one is right
            View t = lastIn.get(s);
            if (t == null || !t.isAttachedToWindow() || sectionOf(t) != s) {
                java.util.List<View> items = focusables(s);
                t = items.isEmpty() ? null : items.get(0);
            }
            if (t == null) return false;
            t.requestFocus();
            // the whole row on screen, with the names under its covers
            s.requestRectangleOnScreen(new android.graphics.Rect(0, -ui.px(8), s.getWidth(), s.getHeight() + ui.px(28)), false);
            return true;
        }
        if (!down) { // nothing above: the tabs
            if (scroll != null) scroll.smoothScrollTo(0, 0);
            tabViews[tab].requestFocus();
            return true;
        }
        return false;
    }

    private void gap(LinearLayout col, float h) {
        col.addView(new View(this), new LinearLayout.LayoutParams(1, ui.px(h)));
    }

    // ---- Home tab -------------------------------------------------------------------------------

    private View homeTab(LinearLayout col) {
        View first = null;
        if (!data.played.isEmpty()) {
            first = continueCard(col, data.played.get(0));
            gap(col, 40);
        }
        // friends on this server who opened their game to others: join without any link
        if (!data.playing.isEmpty()) {
            LibraryUi.Row pr = ui.row("Playing now on your server", "join their game with your own controller", 16);
            for (final Playing p : data.playing) {
                String who = p.host.isEmpty() ? "Someone" : p.host;
                ui.add(pr, ui.chip(Icons.PLAY, "Join " + who + (p.game.isEmpty() ? "" : "  \u00b7  " + p.game), () -> joinPlaying(p)));
            }
            col.addView(pr.section);
            if (first == null && pr.items.getChildCount() > 0) first = pr.items.getChildAt(0);
            gap(col, 30);
        }
        // your consoles: most played first
        LibraryUi.Row cr = ui.row("Your consoles", "most played first · RB for all " + data.consoles.size(), 24);
        for (int i = 0; i < Math.min(6, data.consoles.size()); i++) {
            Console c = data.consoles.get(i);
            ui.add(cr, ui.consoleCompact(c.slug, c.name, c.count, c.streamed, () -> openConsole(c)));
        }
        ui.add(cr, ui.viewAll("All " + data.consoles.size(), null, 150, 104, 20, () -> showTab(1)));
        col.addView(cr.section);
        if (first == null && cr.items.getChildCount() > 0) first = cr.items.getChildAt(0);
        gap(col, 36);

        gameRow(col, "Recently played", "hold OK on a game: favorite, collections \u00b7 Y: play", data.played, true, "last_played", null);
        gameRow(col, "Favorites", data.favorites.size() + (data.favorites.size() == 1 ? " game" : " games"),
                data.favorites, false, "name", "favorite=true");
        gameRow(col, "Recently added", "new on your server", data.added, false, "created_at", null);

        LibraryUi.Row more = ui.row("Settings & more", null, 16);
        ui.add(more, ui.chip(Icons.SETTINGS, "Settings", () -> startActivity(new Intent(this, SettingsActivity.class))));
        ui.add(more, ui.chip(Icons.GAMEPAD, "Players", () -> startActivity(new Intent(this, PlayersActivity.class))));
        ui.add(more, ui.chip(Icons.PLAY, "Join a friend's game", () -> startActivity(new Intent(this, JoinActivity.class))));
        ui.add(more, ui.chip(Icons.SEARCH, "Search", () -> startActivity(new Intent(this, SearchActivity.class))));
        col.addView(more.section);
        return first;
    }

    private void joinPlaying(Playing p) {
        Store.Server s = store.active();
        if (s == null || data == null) return;
        DebugLog.add(this, DebugLog.EVENT, "Library: join " + p.host + "'s game " + p.romId);
        startActivity(Library.streamIntent(this, s, p.romId, data.base)
                .putExtra(StreamActivity.EXTRA_JOIN_PLATFORM, p.platform)
                .putExtra(StreamActivity.EXTRA_JOIN_CONTAINER, p.container)
                .putExtra(StreamActivity.EXTRA_JOIN_HOST, p.host));
    }

    // While the library is on screen: a look every 40 s at who opened a game to others (one small request).
    private final Runnable watchPlaying = new Runnable() {
        @Override public void run() {
            body.removeCallbacks(this);
            if (isFinishing()) return;
            final Data d = data;
            if (d != null && d.base != null && !loading) Library.WORK.execute(() -> {
                final List<Playing> now = playingNow(d.base);
                StringBuilder a = new StringBuilder(), b = new StringBuilder();
                for (Playing p : now) a.append(p.key()).append(';');
                for (Playing p : d.playing) b.append(p.key()).append(';');
                if (a.toString().equals(b.toString())) return;
                runOnUiThread(() -> {
                    if (data != d || isFinishing()) return;
                    d.playing.clear();
                    d.playing.addAll(now);
                    if (tab == 0) render(true);
                });
            });
            body.postDelayed(this, 40_000);
        }
    };

    @Override
    protected void onPause() {
        if (body != null) body.removeCallbacks(watchPlaying);
        super.onPause();
    }

    private View continueCard(LinearLayout col, Library.Game g) {
        FrameLayout card = new FrameLayout(this);
        card.setBackground(ui.round(LibraryUi.CARD, 36));
        card.setClipToOutline(true);
        card.setOutlineProvider(ui.outline(36));
        ImageView back = new ImageView(this);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.setAlpha(0.42f);
        if (Build.VERSION.SDK_INT >= 31) {
            back.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(ui.px(48), ui.px(48),
                    android.graphics.Shader.TileMode.CLAMP));
        }
        Library.picture(this, back, g.cover, ui.px(300), ui.px(420));
        card.addView(back, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xF2160B26, 0xF2160B26, 0x8C160B26}));
        card.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.px(64), 0, ui.px(64), 0);
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setClipToOutline(true);
        cover.setOutlineProvider(ui.outline(18));
        cover.setElevation(ui.px(12));
        Library.picture(this, cover, g.cover, ui.px(212), ui.px(284));
        row.addView(cover, new LinearLayout.LayoutParams(ui.px(212), ui.px(284)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(56);
        row.addView(text, tl);
        TextView eye = ui.text("CONTINUE PLAYING", 18, LibraryUi.EYEBROW, true);
        eye.setLetterSpacing(0.16f);
        text.addView(eye);
        TextView title = ui.line(g.name, 80, LibraryUi.TEXT, true);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(16);
        text.addView(title, nl);
        LinearLayout chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        boolean streamed = data.streamed != null && data.streamed.contains(g.platform);
        chips.addView(tag(g.platformName));
        if (streamed || Library.playsOnTv(g.platform)) {
            View t = tag(streamed ? "Streamed from " + serverName() : "Plays on this TV");
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.leftMargin = ui.px(12);
            chips.addView(t, l);
        }
        TextView when = ui.text("Played " + StreamScreens.when(g.lastPlayed).replace("Today", "today")
                .replace("Yesterday", "yesterday").replace("Last night", "last night"), 17, LibraryUi.MUTED, false);
        LinearLayout.LayoutParams wl = LibraryUi.wrap();
        wl.leftMargin = ui.px(16);
        chips.addView(when, wl);
        LinearLayout.LayoutParams chl = LibraryUi.wrap();
        chl.topMargin = ui.px(16);
        text.addView(chips, chl);

        LinearLayout buttons = new LinearLayout(this);
        TextView resume = ui.text("Resume", 26, 0xFFFFFFFF, true);
        android.graphics.drawable.Drawable play = Icons.filled(Icons.PLAY, 0xFFFFFFFF);
        play.setBounds(0, 0, ui.px(26), ui.px(26));
        resume.setCompoundDrawables(play, null, null, null);
        resume.setCompoundDrawablePadding(ui.px(14));
        resume.setGravity(Gravity.CENTER_VERTICAL);
        resume.setPadding(ui.px(32), 0, ui.px(38), 0);
        resume.setBackground(ui.pill(LibraryUi.ACCENT, LibraryUi.ACCENT, 36));
        ui.clickable(resume, () -> Library.play(this, store, g));
        buttons.addView(resume, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(80)));
        TextView page = ui.text("Game page", 24, LibraryUi.TEXT, true);
        page.setGravity(Gravity.CENTER_VERTICAL);
        page.setPadding(ui.px(34), 0, ui.px(34), 0);
        page.setBackground(ui.pill(LibraryUi.KEY, LibraryUi.KEY, 36));
        ui.clickable(page, () -> Library.openPage(this, g.id));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(80));
        pl.leftMargin = ui.px(16);
        buttons.addView(page, pl);
        LinearLayout.LayoutParams btl = LibraryUi.wrap();
        btl.topMargin = ui.px(22);
        btl.leftMargin = -ui.px(6);
        text.addView(buttons, btl);

        card.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        col.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(380)));
        return resume;
    }

    private View tag(String s) {
        TextView t = ui.text(s, 17, LibraryUi.TEXT, false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(14), ui.px(8), ui.px(14), ui.px(8));
        t.setBackground(ui.round(LibraryUi.CHIP, 18));
        return t;
    }

    private void gameRow(LinearLayout col, String title, String hint, List<Library.Game> games, boolean whenPlayed,
                         String sort, String filter) {
        if (games.isEmpty()) return;
        LibraryUi.Row r = ui.row(title, hint, 28);
        for (int i = 0; i < Math.min(12, games.size()); i++) {
            Library.Game g = games.get(i);
            String sub = whenPlayed ? g.platformName + " · " + lower(StreamScreens.when(g.lastPlayed)) : g.platformName;
            ui.add(r, ui.cover(g, sub, () -> Library.openPage(this, g.id), () -> Library.play(this, store, g)));
        }
        String allSub = "last_played".equals(sort) ? "by last played" : "created_at".equals(sort) ? "newest first" : "A–Z";
        ui.add(r, ui.viewAll("View all", allSub, LibraryUi.COVER_W, LibraryUi.COVER_H, 14,
                () -> startActivity(GamesActivity.all(this, title, null, filter, sort))));
        col.addView(r.section);
        gap(col, 30);
    }

    private static String lower(String when) {
        if (when.startsWith("Today") || when.startsWith("Yesterday") || when.startsWith("Last night")) {
            return Character.toLowerCase(when.charAt(0)) + when.substring(1);
        }
        return when;
    }

    // ---- Consoles tab ---------------------------------------------------------------------------

    private View consolesTab(LinearLayout col) {
        LinearLayout opts = new LinearLayout(this);
        opts.setGravity(Gravity.CENTER_VERTICAL);
        String[] sorts = {"Most played", "A–Z", "Most games"};
        View first = null;
        for (int i = 0; i < sorts.length; i++) {
            final int idx = i;
            TextView o = ui.option(sorts[i], consoleSort == i, () -> { consoleSort = idx; render(true); focusOption(idx); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(50));
            if (i > 0) l.leftMargin = ui.px(10);
            opts.addView(o, l);
            o.setTag("opt" + i);
        }
        String[] filters = {"Playable", "Streamed", "On this TV", "All"}; // "All" also shows what can't be played here yet
        for (int i = 0; i < filters.length; i++) {
            final int idx = i;
            TextView o = ui.option(filters[i], consoleFilter == i, () -> { consoleFilter = idx; render(true); focusOption(3 + idx); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(50));
            l.leftMargin = ui.px(i == 0 ? 36 : 10);
            opts.addView(o, l);
            o.setTag("opt" + (3 + i));
        }
        List<Console> list = new ArrayList<>();
        for (Console c : data.consoles) {
            boolean playable = c.streamed || Library.worksOnThisTv(c.slug);
            if (consoleFilter == 0 && !playable) continue;
            if (consoleFilter == 1 && !c.streamed) continue;
            if (consoleFilter == 2 && !Library.worksOnThisTv(c.slug)) continue;
            list.add(c);
        }
        if (consoleSort == 1) Collections.sort(list, (a, b) -> a.name.compareToIgnoreCase(b.name));
        if (consoleSort == 2) Collections.sort(list, (a, b) -> b.count - a.count);
        if (consoleFilter == 3) { // everything: what plays here first, then the rest (stable sort keeps the order picked)
            Collections.sort(list, (a, b) -> Boolean.compare(!(a.streamed || Library.worksOnThisTv(a.slug)), !(b.streamed || Library.worksOnThisTv(b.slug))));
        }
        View spacer = new View(this);
        opts.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        opts.addView(ui.text(list.size() + " consoles", 18, LibraryUi.DIM, false));
        col.addView(opts);
        gap(col, 24);
        LinearLayout line = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % 5 == 0) {
                line = new LinearLayout(this);
                line.setClipChildren(false);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.bottomMargin = ui.px(32);
                col.addView(line, ll);
            }
            Console c = list.get(i);
            View t = ui.console(c.slug, c.name, c.count, c.streamed, 316, () -> openConsole(c));
            if (!c.streamed && !Library.worksOnThisTv(c.slug)) t.setAlpha(0.45f); // no emulator for it here (yet)
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ui.px(316), ui.px(250));
            if (i % 5 > 0) tl.leftMargin = ui.px(37);
            line.addView(t, tl);
            if (first == null) first = t;
        }
        return first;
    }

    private void focusOption(int i) {
        View v = body.findViewWithTag("opt" + i);
        if (v != null) v.requestFocus();
    }

    private void openConsole(Console c) {
        startActivity(GamesActivity.console(this, c.id, c.slug, c.name, c.count, c.streamed));
    }

    // ---- Collections tab ------------------------------------------------------------------------

    private View collectionsTab(LinearLayout col) {
        View first = null;
        first = collRow(col, "Your collections", "made in RomM", data.mine, first, null, null);
        first = collRow(col, "Play together", "from the games' info", data.modes, first, "mode", "Play together");
        first = collRow(col, "Franchises", "biggest first", data.franchises, first, "franchise", "Franchises");
        first = collRow(col, "Genres", "biggest first", data.genres, first, "genre", "Genres");
        LibraryUi.Row more = ui.row("More ways to browse", "RomM groups your games by these too", 16);
        String[][] kinds = {{"collection", "Series"}, {"developer", "Developers"}, {"publisher", "Publishers"}, {"company", "Companies"}};
        for (String[] k : kinds) {
            ui.add(more, ui.chip(null, k[1], () -> startActivity(CollectionsActivity.of(this, k[0], k[1]))));
        }
        col.addView(more.section);
        gap(col, 30);
        if (data.mine.isEmpty()) {
            TextView t = ui.text("Collections you make in full RomM show up here.", 20, LibraryUi.MUTED, false);
            col.addView(t);
        }
        return first;
    }

    private View collRow(LinearLayout col, String title, String hint, List<Coll> items, View first, String type, String allTitle) {
        if (items.isEmpty()) return first;
        LibraryUi.Row r = ui.row(title, hint, 24);
        for (Coll c : items) {
            ui.add(r, ui.collection(c.name, c.count, c.covers,
                    () -> startActivity(GamesActivity.all(this, c.name, ui.games(c.count), c.query, "name"))));
        }
        Integer total = type == null ? null : data.totals.get(type);
        if (type != null && total != null && total > items.size()) {
            String noun = "mode".equals(type) ? "play modes" : allTitle.toLowerCase(java.util.Locale.US);
            ui.add(r, ui.viewAll("All", total + " " + noun, 160, 250, 24,
                    () -> startActivity(CollectionsActivity.of(this, type, allTitle))));
        }
        col.addView(r.section);
        gap(col, 30);
        return first != null ? first : r.items.getChildAt(0);
    }

    // ---- data -----------------------------------------------------------------------------------

    private volatile String why = ""; // why the last load gave nothing (for the event log)
    private long loadedAt;
    private boolean firstData;

    private void load() {
        if (loading) return;
        loading = true;
        if (data == null) render(false);
        final Store.Server s = store.active();
        Updates.autoCheck(this, () -> { if (!isFinishing()) { int t = Math.max(0, tab); build(); tab = -1; showTab(t); } }); // once a day
        // A load that takes over 10 s: note where every worker is waiting (it showed "Loading" for ever once)
        body.postDelayed(() -> {
            if (!loading || isFinishing()) return;
            StringBuilder sb = new StringBuilder("Library: still loading after 10 s.");
            for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                String n = e.getKey().getName();
                if (!n.startsWith("pool-") && !n.startsWith("arcade")) continue;
                sb.append(" [").append(n).append(' ').append(e.getKey().getState());
                StackTraceElement[] st = e.getValue();
                for (int i = 0; i < st.length && i < 7; i++) sb.append(" < ").append(st[i].getClassName().replace("com.yosemite.arcade.", "")).append('.').append(st[i].getMethodName()).append(':').append(st[i].getLineNumber());
                sb.append(']');
            }
            android.util.Log.w("ArcadeTV", sb.toString());
            DebugLog.add(this, DebugLog.NETWORK, sb.toString());
        }, 10_000);
        Library.WORK.execute(() -> {
            long t0 = System.currentTimeMillis();
            Auth.shareBoth(s); // signed in on one of the server's addresses = signed in on both
            if (System.currentTimeMillis() - t0 > 3000) DebugLog.add(this, DebugLog.EVENT, "Library: sign-in cookies took " + (System.currentTimeMillis() - t0) + " ms");
            Data got = null;
            try { got = fetch(s); }
            catch (Throwable t) { why = t.toString(); } // never leave "loading" set: the screen would wait for ever
            final Data d = got;
            if (d == null) DebugLog.add(this, DebugLog.NETWORK, "Library: couldn't load (" + why + ")");
            runOnUiThread(() -> {
                loading = false;
                if (isFinishing()) return;
                if (d == null) { if (data == null) render(false); return; }
                if (d.needsSignIn) { signInNeeded(); return; }
                loadedAt = System.currentTimeMillis();
                boolean had = data != null;
                firstData = !had; // the first answer: start on its main item (Resume), not the tab
                if (d.rowsLater != null) {
                    if (had) merge(d, data); // a refresh while RomM is slow: keep showing the rows we had
                    final java.util.concurrent.Future<Data> later = d.rowsLater;
                    DebugLog.add(this, DebugLog.EVENT, "Library: shown without the game rows (RomM is slow with them); they follow");
                    Library.WORK.execute(() -> {
                        Data rows = null;
                        try { rows = later.get(5, java.util.concurrent.TimeUnit.MINUTES); } catch (Exception ignored) { }
                        final Data late = rows;
                        runOnUiThread(() -> {
                            if (late == null || data != d || isFinishing()) return;
                            merge(d, late);
                            render(true); // where you are stays where you are
                        });
                    });
                }
                data = d;
                last = d;
                View bar = getWindow().getDecorView().findViewWithTag("server");
                if (bar instanceof TextView) {
                    GradientDrawable dot = new GradientDrawable();
                    dot.setShape(GradientDrawable.OVAL);
                    dot.setColor(LibraryUi.GREEN);
                    dot.setSize(ui.px(12), ui.px(12));
                    ((TextView) bar).setCompoundDrawablesWithIntrinsicBounds(dot, null, null, null);
                }
                render(had);
                firstData = false;
            });
        });
    }

    private Data fetch(Store.Server s) {
        why = "no answer from the server's addresses";
        String base = Library.base(s);
        if (base == null) return null;
        why = "the consoles list didn't arrive from " + base;
        Data d = new Data();
        d.serverId = s.id;
        d.base = base;
        d.home = Library.atHome();
        int me = Library.status(base + "/api/users/me");
        if (me == 401 || me == 403) { d.needsSignIn = true; return d; }
        d.streamed = Library.streamed(base);
        // The game rows (recently played, favorites, new, automatic collections) come from RomM's big games query.
        // Right after a game was played RomM can take minutes over it, and the whole library used to wait
        // ("Loading your library..." for ever). They're asked for on the side: here in time, they're part of this
        // answer; late, the library shows without them and they're filled in when they arrive.
        java.util.concurrent.Future<Data> rows = Library.WORK.submit(() -> rows(base));

        d.playing.addAll(playingNow(base));
        // consoles: the ones you played (most recent first), then the rest by game count
        JSONArray pa = Library.array(base + "/api/platforms");
        if (pa == null) return null;
        Map<String, Console> bySlug = new HashMap<>();
        List<Console> all = new ArrayList<>();
        for (int i = 0; i < pa.length(); i++) {
            JSONObject o = pa.optJSONObject(i);
            if (o == null || o.optInt("rom_count") <= 0) continue;
            Console c = new Console();
            c.id = o.optInt("id");
            c.slug = o.optString("slug");
            c.count = o.optInt("rom_count");
            String n = o.isNull("custom_name") ? "" : o.optString("custom_name", "");
            if (n.isEmpty()) n = o.optString("display_name", o.optString("name", c.slug));
            c.name = n;
            c.streamed = d.streamed.contains(c.slug);
            all.add(c);
            bySlug.put(c.slug, c);
        }
        Collections.sort(all, (a, b) -> b.count - a.count);
        d.byCount.addAll(all);
        d.consoles.addAll(all);

        // collections: yours (+ smart), then RomM's automatic ones by type
        JSONArray mine = Library.array(base + "/api/collections");
        if (mine != null) for (int i = 0; i < mine.length(); i++) {
            Coll c = coll(mine.optJSONObject(i), "collection_id=");
            if (c != null) d.mine.add(c);
        }
        JSONArray smart = Library.array(base + "/api/collections/smart");
        if (smart != null) for (int i = 0; i < smart.length(); i++) {
            Coll c = coll(smart.optJSONObject(i), "smart_collection_id=");
            if (c != null) d.mine.add(c);
        }
        try { merge(d, rows.get(2500, java.util.concurrent.TimeUnit.MILLISECONDS)); }
        catch (java.util.concurrent.TimeoutException slow) { d.rowsLater = rows; }
        catch (Exception ignored) { }
        return d;
    }

    /** The part of the library that depends on RomM's games query. Blocking; may take long. */
    private static Data rows(String base) {
        long t0 = System.currentTimeMillis();
        Data d = new Data();
        String r = base + "/api/roms?";
        d.played.addAll(Library.oneEach(Library.games(r + "order_by=last_played&order_dir=desc&limit=30")));
        for (int i = d.played.size() - 1; i >= 0; i--) if (d.played.get(i).lastPlayed == 0) d.played.remove(i);
        long t1 = System.currentTimeMillis();
        d.favorites.addAll(Library.games(r + "favorite=true&order_by=name&order_dir=asc&limit=20"));
        long t2 = System.currentTimeMillis();
        d.added.addAll(Library.gamesOnce(r + "order_by=created_at&order_dir=desc&limit=20&" + Library.GROUPED));
        long t3 = System.currentTimeMillis();
        d.totals.put("mode", virtual(base, "mode", 6, d.modes));
        d.totals.put("franchise", virtual(base, "franchise", 12, d.franchises));
        d.totals.put("genre", virtual(base, "genre", 12, d.genres));
        long t4 = System.currentTimeMillis();
        if (t4 - t0 > 4000) android.util.Log.w("ArcadeTV", "Library: RomM was slow with the game rows: played " + (t1 - t0)
                + " ms, favorites " + (t2 - t1) + " ms, new " + (t3 - t2) + " ms, automatic collections " + (t4 - t3) + " ms");
        return d;
    }

    /** Puts the game rows into the library's data, and the consoles you played first. Main thread, or before d is shared. */
    private static void merge(Data d, Data rows) {
        if (rows == null) return;
        d.played.clear(); d.played.addAll(rows.played);
        d.favorites.clear(); d.favorites.addAll(rows.favorites);
        d.added.clear(); d.added.addAll(rows.added);
        d.modes.clear(); d.modes.addAll(rows.modes);
        d.franchises.clear(); d.franchises.addAll(rows.franchises);
        d.genres.clear(); d.genres.addAll(rows.genres);
        d.totals.clear(); d.totals.putAll(rows.totals);
        Map<String, Console> bySlug = new HashMap<>();
        for (Console c : d.byCount) bySlug.put(c.slug, c);
        Set<String> order = new LinkedHashSet<>();
        for (Library.Game g : d.played) if (g.lastPlayed > 0 && bySlug.containsKey(g.platform)) order.add(g.platform);
        d.consoles.clear();
        for (String slug : order) d.consoles.add(bySlug.get(slug));
        for (Console c : d.byCount) if (!order.contains(c.slug)) d.consoles.add(c);
    }

    /** The biggest automatic collections of one kind into the list; returns how many there are in all. */
    private static int virtual(String base, String type, int max, List<Coll> into) {
        JSONArray a = Library.array(base + "/api/collections/virtual?type=" + type + "&limit=10000");
        if (a == null) return 0;
        int total = 0;
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) list.add(a.optJSONObject(i));
        Collections.sort(list, (x, y) -> y.optInt("rom_count") - x.optInt("rom_count"));
        for (JSONObject o : list) {
            if ("mode".equals(type) && o.optString("name").toLowerCase(java.util.Locale.US).startsWith("single")) continue;
            if (o.optInt("rom_count") <= 0) continue;
            total++;
            if (into.size() >= max) continue;
            Coll c = coll(o, "virtual_collection_id=");
            if (c != null) into.add(c);
        }
        return total;
    }

    private static Coll coll(JSONObject o, String key) {
        if (o == null || o.optInt("rom_count") <= 0) return null;
        Coll c = new Coll();
        c.name = o.optString("name");
        c.count = o.optInt("rom_count");
        c.query = key + Library.enc(o.optString("id"));
        JSONArray covers = o.optJSONArray("path_covers_large");
        if (covers == null || covers.length() == 0) covers = o.optJSONArray("path_covers_small");
        if (covers != null) for (int i = 0; i < covers.length() && c.covers.size() < 3; i++) {
            String p = covers.optString(i, "");
            if (!p.isEmpty()) c.covers.add(p);
        }
        return c;
    }

    private boolean askedSignIn;

    /** Not signed in to RomM on this TV: offer the code sign-in (once per visit), keep a button for later. */
    private void signInNeeded() {
        body.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(ui.text("Sign in to see your library", 34, LibraryUi.TEXT, true));
        TextView t = ui.text("Approve this TV from your phone: no password on the TV.", 21, LibraryUi.MUTED, false);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(14);
        box.addView(t, tl);
        TextView go = ui.chip(null, "Sign in with a code", () -> startActivity(new Intent(this, SignInActivity.class)));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(60));
        gl.topMargin = ui.px(30);
        box.addView(go, gl);
        body.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        go.requestFocus();
        if (!askedSignIn) { askedSignIn = true; startActivity(new Intent(this, SignInActivity.class)); }
    }

    private String serverName() {
        Store.Server s = store.active();
        return s == null || s.name == null || s.name.matches("[0-9.:]+") ? "your server" : s.name;
    }

    // ---- keys -----------------------------------------------------------------------------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                // Home, Consoles, Collections, Search: RB past Collections (or LB before Home) opens Search
                int next = tab + (k == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1);
                if (next < 0 || next >= TABS.length) startActivity(new Intent(this, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
                else showTab(next);
            }
            return true;
        }
        if ((k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) && e.getAction() == KeyEvent.ACTION_DOWN) {
            boolean wasTab = getCurrentFocus() != null && isTab(getCurrentFocus());
            if (moveVertically(k == KeyEvent.KEYCODE_DPAD_DOWN)) return true;
            boolean handled = super.dispatchKeyEvent(e);
            // Android's own search going up can land on any tab: make it the open one
            View now = getCurrentFocus();
            if (k == KeyEvent.KEYCODE_DPAD_UP && !wasTab && now != null && isTab(now) && now != tabViews[tab]) tabViews[tab].requestFocus();
            return handled;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_X) { // the quick menu on a cover: favorite, collections, play
            if (e.getAction() == KeyEvent.ACTION_UP && getCurrentFocus() != null) getCurrentFocus().performLongClick();
            return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f != null && f.getTag() instanceof Runnable) ((Runnable) f.getTag()).run();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void onBackPressed() {
        View f = getCurrentFocus();
        if (f != null && !isTab(f)) { tabViews[tab].requestFocus(); return; } // first Back: up to the tabs
        Ui.dialog(this, "Exit Arcade TV?")
                .setMessage("You'll stay signed in to RomM.")
                .setPositiveButton("Exit", (d, w) -> finishAffinity())
                .setNegativeButton("Stay", null)
                .show();
    }
}
