package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;

/**
 * Yosemite Arcade's own library (boards "Home", "Consoles", "Collections" of the redesign): three tabs switched with
 * LB / RB or from the top bar, the hints bar along the bottom.
 *   Home         a billboard that follows the focused recent game, Jump back in, then the rows set in Settings >
 *                Home & library: your consoles, friends playing, because you played, recently added, random pick
 *                and anniversaries, favorites, your library's numbers
 *   Consoles     every console with games: Sort and Filter (remembered), what you played on each, Random game
 *   Collections  yours (+ New collection), franchises, game modes, genres, more ways to browse
 */
public class LibraryActivity extends TvActivity implements PlayingWatch.Listener {

    static final String[] TABS = {"Home", "Consoles", "Collections"};
    /** Set by Search's copy of the top bar: the tab to show when the library comes back to the front (-1: none). */
    static int wantTab = -1;

    /** The tab the library last showed (0 when it has shown none): the one a list opened from it sits under. */
    static int lastTab() { return Math.max(0, Math.min(shownTab, TABS.length - 1)); }

    private static int shownTab;
    /** Started again after switching profiles (RestartActivity): say who is playing now. */
    static final String EXTRA_SWITCHED = "switched";

    Store store;
    LibraryUi ui;
    LibraryBar bars;        // the top bar\'s maker: its counts and the update chip
    LibraryTiles tiles;
    FrameLayout root, body;
    View topBar, hintsBar;
    LibraryBar.TopBar bar;   // the top bar, and on a phone its upright row and bottom tabs
    final TextView[] tabViews = new TextView[3];
    int tab = -1;
    Data data;
    private boolean loading;

    // each tab's page is its own class (they read this screen's fields and draw into its column)
    final HomePage homePage = new HomePage(this);                   // Home: the billboard and the rows' order
    final HomeRows homeRows = new HomeRows(this);                   // Home's rows under the billboard
    final LibraryConsoles consolePart = new LibraryConsoles(this);  // the Consoles tab
    final LibraryCollections collectionPart = new LibraryCollections(this); // the Collections tab
    final HomeBackdrop backdropPart = new HomeBackdrop(this);       // Home's backdrop behind the billboard
    final LibraryFocus focus = new LibraryFocus(this);              // Up / Down between sections, a redraw's place
    final LibraryFetch fetcher = new LibraryFetch(this);            // what RomM is asked for the three tabs

    /** Everything the three tabs show, kept so coming back is instant. */
    static final class Data {
        String serverId, base;
        String profile;                                       // the TV's person when this was fetched (Profiles.activeId)
        boolean needsSignIn;
        final List<Console> consoles = new ArrayList<>(); // most played first
        final List<Library.Game> played = new ArrayList<>(), favorites = new ArrayList<>(), added = new ArrayList<>();
        final List<Coll> mine = new ArrayList<>(), modes = new ArrayList<>(), franchises = new ArrayList<>(), genres = new ArrayList<>();
        Set<String> streamed;
        final Map<String, Integer> totals = new HashMap<>(); // automatic collections of each kind
        final List<Console> byCount = new ArrayList<>();      // every console, biggest first (before "played first")
        final List<Playing> playing = new ArrayList<>();      // other people's games on this server you can join now
        Future<Data> rowsLater;                               // the game rows, when RomM is slow with them
        final Set<String> missed = new HashSet<>();           // game rows RomM didn't answer for this time (ROWS)
        // the redesign's extra facts
        final Map<Integer, LibraryFeed.Extra> extras = new ConcurrentHashMap<>(); // year, genre, completion, ... per game
        int playedTotal = -1, addedTotal = -1, favTotal = -1;
        Side side;                                            // asked for after the rest (null until it arrives)
        Map<String, Integer> playedKept;                      // games played per console as last known (null: never)
        final Map<String, LibraryFeed.Kind> kinds = new HashMap<>(); // "More ways to browse" (asked when Collections opens)
        boolean kindsAsked;
    }

    /** The Home rows RomM is asked for on the side: they follow the first picture. */
    static final class Side {
        final List<LibraryFeed.Rec> recs = new ArrayList<>();
        final List<Library.Game> anniversaries = new ArrayList<>();
        final Map<Integer, LibraryFeed.Extra> extras = new ConcurrentHashMap<>();
        LibraryFeed.Detail random;
        int[] stats = {-1, -1};
        LibraryFeed.PlayedBy playedBy;
    }

    static final class Console {
        int id, count; // count: games (GameCounts), or files until that is known
        int files;     // RomM's own count: its files
        String slug, name;
        boolean streamed;
    }

    /** Someone else on this server playing with "Play with others" on: their game can be joined. */
    static final class Playing {
        String host, game, platform, container;
        int romId;
        boolean joinable; // opened to others: can be joined. Otherwise it's only "they're playing this".
        boolean streamed; // a streamed game (RomM's activity says so): its host could open it to others
        long since;       // when their game started (RomM's activity; 0: not known)
        String key() { return host + '|' + romId + '|' + platform + '|' + container + '|' + joinable; }

        /** A game someone invited us into: its host is who sent the invite (RomM names them), never a name written
         *  in it (rule 11; review 2026-12-08 TG-D3, TG-C5: four copies of this read the host from the message). */
        static Playing fromInvite(String from, org.json.JSONObject m) {
            Playing p = new Playing();
            p.host = from;
            p.game = m.optString("rom_name");
            p.romId = m.optInt("rom_id");
            p.platform = m.optString("platform");
            p.container = m.optString("container");
            p.joinable = true;
            p.streamed = true;
            return p;
        }
    }

    static volatile String debugPlaying; // test hook, set by StartActivity in debug mode only

    /** RomM's list of joinable games (never our own). Blocking. */
    static List<Playing> playingNow(String base) {
        List<Playing> out = new ArrayList<>();
        String fake = debugPlaying;
        if (fake != null) {
            String[] f = fake.split("[|]");
            if (f.length >= 5) {
                Playing p = new Playing();
                p.host = f[0]; p.game = f[1]; p.platform = f[3]; p.container = f[4]; p.joinable = true;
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
            if (Hangout.hidden(p.host)) continue; // hidden: only the people they invite see their game
            out.add(p);
        }
        return out;
    }

    static final class Coll {
        String name, query; // query: the /api/roms filter for its games
        int count;
        String cover = "";  // the collection's own picture (yours, when you gave it one)
        boolean smart, favorite;
        final List<String> covers = new ArrayList<>();
    }

    private static Data last;

    static Data lastData() { return last; }

    /** Another server or person (Who): the rows kept for the next Library screen were the last one's (CL-D3, LB-D1). */
    static void forgetLast() { last = null; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        if (store.active() == null) { startActivity(new Intent(this, StartActivity.class)); finish(); return; }
        ui = new LibraryUi(this);
        bars = new LibraryBar(ui);
        tiles = new LibraryTiles(this, ui, store);
        tiles.changed = this::refreshSoon;
        Icons.check(this); // debug mode: logs any icon path that doesn't parse
        if (last != null && store.active().id.equals(last.serverId)) data = last;
        lookShown = lookSignature();
        build();
        Profiles.Profile who = getIntent().getBooleanExtra(EXTRA_SWITCHED, false) ? Profiles.active(this) : null;
        if (who != null) Toasts.show(this, "Playing as " + who.name, Toasts.OK);
        // one listener for the window: the billboard follows the focus, rows scroll to keep it in view
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> focus.focused(now));
        showTab(b != null ? b.getInt("tab", 0) : 0);
        load();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", Math.max(0, tab));
    }

    /** On a phone the library turns: upright it has the short top row, the tabs along the bottom and one column. */
    @Override
    public boolean turns() { return true; }

    @Override
    String backTitle() { return null; }

    @Override
    String placeName() { return tab >= 0 && tab < TABS.length ? TABS[tab] : TABS[lastTab()]; } // the tab a game was opened from

    @Override
    int tabsHeight() { return bar != null && bar.bottomH() > 0 ? LibraryUi.TABS_N : 0; }

    /**
     * The phone turned (or the window changed size): the bar takes its form, and the open tab lays itself out again
     * from what is already here (no asking the server), keeping the place on the page.
     */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (ui == null || bar == null) return;
        bar.setForm(form);
        placeBody();
        backdropPart.fitBackdrop();
        if (body.getChildCount() == 0) return;
        Look.Anchor at = Look.anchor(scroll);
        keepRetry = true; // turning isn't a new failure: "can't reach"'s waiting retry keeps its time and its wait
        try { render(true); } finally { keepRetry = false; }
        Look.restore(scroll, at);
    }

    /** The page between the top bar and (upright) the bottom tabs. */
    private void placeBody() {
        FrameLayout.LayoutParams cl = (FrameLayout.LayoutParams) body.getLayoutParams();
        cl.topMargin = bar.topH();
        cl.bottomMargin = bar.bottomH();
        body.setLayoutParams(cl);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ui == null) return;
        if (askAgain) { askAgain = false; loadedAt = 0; if (data != null && !loading) load(); } // (TvActivity.signInRefused)
        Profiles.finishAdding(this); // (an "Add someone" left with Back on RomM's website: back to who it was)
        // another server was chosen in Settings, or someone else signed in (or nobody): its library and that person's
        // rows, not the last one's (CL-D3)
        Store.Server act = store.active();
        if (data != null && act != null && (!act.id.equals(data.serverId)
                || !java.util.Objects.equals(data.profile, Profiles.activeId(this, act.id)))) {
            LibraryFeed.forgetAll(); // (Who.server did already: once more for a library that sat under the switch)
            data = null;
            last = null;
            loadedAt = 0;
            render(false);
        }
        bars.setTogether(bars.togetherCount); // (a party may have started or ended meanwhile)
        Updates.autoCheck(this, this::rebuildLater); // a TV left on the library for days still hears of a new version
        place = lastTab();
        if (wantTab >= 0 && wantTab < TABS.length && tabViews[0] != null) {
            int t = wantTab;
            if (t != tab) showTab(t);
            tabViews[t].requestFocus();
        }
        wantTab = -1;
        // another person or server than the top bar was built for (a server added or switched, someone signed out):
        // its name and face are built once, so the frame is built again (rule 11)
        if (!who().equals(whoShown)) { int t = Math.max(0, tab); build(); tab = -1; showTab(t); }
        // back from Settings > Home & library (rows, cover titles, languages, backdrop, accent...): draw it anew
        String look = lookSignature();
        if (!look.equals(lookShown)) {
            // a new accent colour, or a TV's safe line moved (Screen edges): the top bar (logo, tabs) and the hints bar
            // are built once, so the whole frame is built again
            boolean recolour = accentShown != UiPrefs.accent(this) || edgesShown != Look.edges();
            lookShown = look;
            if (recolour) { int t = Math.max(0, tab); build(); tab = -1; showTab(t); }
            else if (data != null && !needSignIn) render(true);
        }
        // a console's page got its game count anew from RomM: its card says the same (a refresh below draws it too)
        if (data != null && keptCounts(data) && !needSignIn) renderLater();
        if (data != null && System.currentTimeMillis() - loadedAt > 30_000) load(); // played something: refresh rows
        else if (data != null && loadedChanges != Library.collectionChanges()) refreshSoon(); // a heart or collection changed elsewhere
        else if (data == null && !loading) load(); // couldn't reach the server last time: try again
    }

    private String lookShown = "";
    private int accentShown = -1, edgesShown = -1; // set by build()

    /** The settings the library's tiles are drawn from: when this changes, the page is built again. */
    private String lookSignature() {
        return UiPrefs.homeRowsShown(this) + "|" + UiPrefs.coverLanguage(this) + "|" + UiPrefs.coverTitles(this) + "|"
                + UiPrefs.coverConsole(this) + "|" + UiPrefs.coverShape(this) + "|" + UiPrefs.completionBars(this) + "|" + UiPrefs.homeBackdrop(this) + "|"
                + UiPrefs.accent(this) + "|" + UiPrefs.preferredRegion(this) + "|" + Look.edges();
    }

    // (only while this screen is in front: coming back to it asks again anyway)
    private final Runnable retryLoad = () -> { if (data == null && !loading && !this.needSignIn && alive() && PlayingWatch.front() == this) load(); };
    private long retryMs = 8000;       // doubles up to 2 minutes while the server stays away
    private boolean keepRetry;         // the page drawn again as it was (onResize): the waiting retry is left alone
    private static long dumpedAt;      // the "still loading" thread dump: once in 10 minutes
    private String whyLogged = "";     // "couldn't load": written when the reason changes, not every round

    /** After a change from a tile's quick menu (favorite, collection): ask RomM again. */
    void refreshSoon() {
        if (!alive()) return;
        loadedAt = 0;
        if (loading) { loadAgain = true; return; } // the answer on its way may predate the change: one more after it
        load();
    }

    private boolean loadAgain, needSignIn;

    // ---- frame --------------------------------------------------------------------------------

    /** Whose face the top bar shows (the first sign-in becomes a profile only once RomM answered). */
    private String faceShown;

    private String face() {
        Profiles.Profile p = Profiles.active(this);
        return p == null ? "" : p.name;
    }

    private String whoShown = ""; // set by build()

    /** The server in use and the person on it, as the top bar names them. */
    private String who() {
        Store.Server s = new Store(this).active();
        Profiles.Profile p = Profiles.active(this);
        return (s == null ? "" : s.id) + "/" + (p == null ? "" : p.id);
    }

    private void build() {
        whoShown = who(); // the person the top bar names
        accentShown = UiPrefs.accent(this); // the colour the frame is drawn in
        edgesShown = Look.edges(); // and the safe line it keeps to
        faceShown = face();
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        root.setClipChildren(false); // focus rings and the primary glow may reach past their rows
        setContentView(root);
        hintsBar = null;
        backdropPart.buildBackdrop();
        FrameLayout content = new FrameLayout(this);
        content.setClipChildren(false);
        root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.contentHeight(), Gravity.TOP));
        // a newer Yosemite Arcade was found (the once-a-day check): say so here until it's installed
        String found = store.updateFound();
        bars.updateLabel = Updates.newer(found) ? "Update " + found : null;
        bars.updateClick = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "about").putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(this)));
        bars.togetherCount = data == null ? 0 : data.playing.size();
        LibraryBar.Bar b = new LibraryBar.Bar();
        b.tabs = TABS;
        b.open = -1; // showTab() marks the open one
        b.pick = i -> { showTab(i); enterTab(); };
        b.search = () -> startActivity(new Intent(this, SearchActivity.class));
        b.settings = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(this)));
        bar = bars.bar(b, tabViews);
        topBar = bar.wide;
        content.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(150), Gravity.TOP));
        if (bar.compact != null) { // a phone or tablet: the upright row along the top, the tabs along the bottom
            content.addView(bar.compact, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(LibraryUi.TOP_N), Gravity.TOP));
            content.addView(bar.tabs, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(LibraryUi.TABS_N), Gravity.BOTTOM));
        }
        body = new FrameLayout(this);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        cl.topMargin = ui.px(150);
        content.addView(body, cl);
        if (bar.compact != null) placeBody();
    }

    /** The bar along the bottom: what the buttons do on this tab. */
    private void showHints() {
        if (hintsBar != null) root.removeView(hintsBar);
        if (tab == 0) hintsBar = ui.hints("OK", "Open", "Hold OK", "More", "Y", "Favorite", "LB RB", "Tabs", "Back", "Leave Yosemite Arcade");
        else if (tab == 1) hintsBar = ui.hints("OK", "Open", "Y", "Play now", "LB RB", "Tabs", "Back", "Home");
        else hintsBar = ui.hints("OK", "Open", "Hold OK", "More", "LB RB", "Tabs", "Back", "Home");
        root.addView(hintsBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(Look.HINTS_H), Gravity.BOTTOM));
    }

    private boolean rendering; // rebuilding: focus jumping to a tab mustn't switch tabs
    boolean restoring; // a fresh page isn't laid out yet: the focus listener leaves scrolling alone
    ScrollView scroll;       // the current tab's page
    LinearLayout column;     // its sections, top to bottom
    View firstItem;          // where the tab starts (and where Down from the tabs lands)
    final java.util.WeakHashMap<View, View> lastIn = new java.util.WeakHashMap<>();  // row -> item last used in it
    final java.util.WeakHashMap<View, View> entries = new java.util.WeakHashMap<>(); // section -> where Up / Down lands
    final java.util.WeakHashMap<View, String> keys = new java.util.WeakHashMap<View, String>() {  // focusable -> a name that survives a rebuild
        @Override public String put(View v, String k) {
            if (Device.touch(LibraryActivity.this)) Look.mark(v, k); // by finger: the places a turn comes back to
            return super.put(v, k);
        }
    };

    /** Each tab's place (the focused item's name and the page's scroll), kept while you visit the others. */
    private final String[] tabKey = new String[3];
    private final int[] tabY = new int[3];

    void showTab(int i) {
        if (rendering) return;
        if (i == tab && body.getChildCount() > 0) return;
        if (tab >= 0 && tab < tabKey.length && scroll != null) {
            View f = getCurrentFocus();
            String k = f != null && !focus.inBar(f) ? keys.get(f) : null;
            if (k != null) tabKey[tab] = k;
            tabY[tab] = scroll.getScrollY();
        }
        tab = i;
        shownTab = i;
        place = i;
        bar.open(i);
        showHints();
        render(false);
        // a heart given on this screen (Y) since the last answer: Your collections and the rows read RomM again
        if (data != null && loadedChanges != Library.collectionChanges()) refreshSoon();
    }

    /**
     * Late data for the open tab (a row, the people playing, counts): drawn again where you are. By finger only once
     * no hand is on the page (afterHandsOff), so a tap on its way down lands on what it was aimed at; one redraw for
     * several answers that came meanwhile. A TV draws it now, as it always did.
     */
    void renderLater() {
        afterHandsOff("page", () -> { if (alive()) render(true); });
    }

    /** Late news for the whole screen (an update found, a face for the top bar): built again, on the same tab, the same way. */
    private void rebuildLater() {
        afterHandsOff("build", () -> { if (alive()) { int t = Math.max(0, tab); build(); tab = -1; showTab(t); } });
    }

    /** Builds the current tab's content. keepFocus: a refresh, so don't move the selection to the top. */
    private void render(boolean keepFocus) {
        rendering = true;
        try { renderNow(keepFocus); } finally { rendering = false; }
    }

    private void renderNow(boolean keepFocus) {
        View focused = getCurrentFocus();
        boolean inBar = focused != null && focus.inBar(focused) && !firstData;
        // a refresh (coming back after a game, new data): remember the place, to put the selection back
        String keepKey = keepFocus && focused != null ? keys.get(focused) : null;
        int keepSection = -1, keepItem = -1, keepY = scroll != null ? scroll.getScrollY() : 0;
        // by finger nothing has focus: a refresh keeps the page where it is (the row nearest the top stays there), and
        // never jumps it to the top under a hand. At the very top it stays at the top (a section that arrived shows).
        boolean stay = keepFocus && focused == null && Device.touch(this) && scroll != null && scroll.isInTouchMode();
        Look.Anchor stayAt = stay && keepY > 0 ? Look.anchor(scroll) : null;
        if (keepFocus && focused != null && column != null) {
            View sec = focus.sectionOf(focused);
            if (sec != null) {
                keepSection = column.indexOfChild(sec);
                keepItem = LibraryFocus.focusables(sec).indexOf(focused);
            }
        }
        body.removeAllViews();
        keys.clear();
        entries.clear();
        lastIn.clear(); // its items point back at their rows: kept, every old page would stay in memory
        scroll = null; column = null; firstItem = null; homePage.heroInfo = null; homePage.heroPlay = null; homePage.heroSection = null; homePage.jumpSection = null;
        backdropPart.backdropLayer.setVisibility(View.GONE);
        backdropPart.backdropLayer.setTranslationY(0);
        if (needSignIn) { signInBox(); return; }
        if (data == null) {
            TextView t = ui.text(loading ? "Loading your library…" : Reach.line(this), 26, Look.MUTED, 400); // (offline here, or the server doesn't answer)
            if (!loading && !keepRetry) { // a Wi-Fi blip: retry by itself, slower each time
                body.removeCallbacks(retryLoad);
                body.postDelayed(retryLoad, retryMs);
                retryMs = Math.min(120_000, retryMs * 2);
            }
            body.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            if (!inBar && tabViews[tab] != null) tabViews[tab].requestFocus();
            return;
        }
        final ScrollView sc = new ScrollView(this) {
            // scrolling follows the focus through Look.scrollIntoView (the boards' 150 / 980 band), not Android's own jumps
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }
        };
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipChildren(false);
        sc.setClipToPadding(false);
        sc.setFillViewport(true);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        // the boards' pages start right under the top bar (150): Consoles' control bar, Collections' first title
        col.setPadding(0, 0, 0, ui.px(60));
        sc.addView(col);
        body.addView(sc);
        scroll = sc; column = col;
        View first;
        if (tab == 0) first = homePage.homeTab(col);
        else if (tab == 1) first = consolePart.consolesTab(col);
        else first = collectionPart.collectionsTab(col);
        firstItem = first;
        sc.setOnScrollChangeListener((v, x, y, ox, oy) -> backdropPart.backdropLayer.setTranslationY(-y));
        View want = null;
        if (!inBar && keepKey != null) want = focus.find(keepKey);
        if (!inBar && want == null && keepSection >= 0 && keepSection < col.getChildCount()) {
            List<View> items = LibraryFocus.focusables(col.getChildAt(keepSection));
            if (!items.isEmpty()) want = items.get(Math.max(0, Math.min(keepItem, items.size() - 1)));
        }
        if (!inBar && want == null && !keepFocus && tabKey[tab] != null) { // back on a tab: where you were on it
            want = focus.find(tabKey[tab]);
            if (want != null) keepY = tabY[tab];
        }
        if (stay) {
            final int y = keepY;
            sc.post(() -> sc.scrollTo(0, y)); // (the backdrop follows: the scroll listener)
            Look.restore(sc, stayAt);
            return;
        }
        if (want == null && !inBar && first != null && (!keepFocus || focused == null || !focused.isAttachedToWindow())) {
            want = first;
            keepY = 0;
        }
        if (want != null) {
            restoring = true;
            want.requestFocus();
            final View w = want;
            final int y = keepY;
            sc.post(() -> {
                restoring = false;
                sc.scrollTo(0, y);
                backdropPart.backdropLayer.setTranslationY(-y);
                if (w.isAttachedToWindow() && w.hasFocus()) focus.focused(w);
            });
        }
    }

    /** Into the open tab's page: the item you last used on it (and its scroll), else its first item. */
    void enterTab() {
        if (scroll == null || tab < 0) return;
        View w = tabKey[tab] != null ? focus.find(tabKey[tab]) : null;
        final int y = w != null ? tabY[tab] : 0;
        if (w == null) w = firstItem;
        if (w == null || w.hasFocus()) return;
        final View fw = w;
        final ScrollView sc = scroll;
        restoring = true;
        fw.requestFocus();
        sc.post(() -> {
            restoring = false;
            sc.scrollTo(0, y);
            backdropPart.backdropLayer.setTranslationY(-y);
            if (fw.isAttachedToWindow() && fw.hasFocus()) focus.focused(fw);
        });
    }

    // ---- sections -------------------------------------------------------------------------------

    LinearLayout section(LinearLayout col, float top) {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setClipChildren(false);
        s.setClipToPadding(false);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(top);
        col.addView(s, l);
        return s;
    }

    /** A tab with nothing to show says so: one muted line at the page's edge, under what is above it. */
    void emptyNote(LinearLayout col, String words) {
        title(section(col, 40), ui.emptyNote(words));
    }

    /** A row's title at the page's 96 px edge. */
    void title(LinearLayout s, View head) {
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.leftMargin = ui.px(ui.edge());
        l.rightMargin = ui.px(ui.edge());
        s.addView(head, l);
    }

    /** A sideways row whose items start at the page's edge and scroll off the screen's. */
    LibraryTiles.Strip strip(LinearLayout s) {
        LibraryTiles.Strip st = tiles.strip(ui.edge(), 24);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(4);
        s.addView(st.scroll, l);
        return st;
    }

    static String num(int n) { return LibraryFeed.num(n); }

    // ---- people playing (Home's row) --------------------------------------------------------------

    /** PlayingWatch: the games open to others changed. */
    @Override
    public void playing(List<Playing> now) {
        final Data d = data;
        if (d == null || !alive()) return;
        Set<String> was = new HashSet<>();
        Map<String, Long> since = new HashMap<>();
        for (Playing p : d.playing) { was.add(p.key()); if (p.since > 0) since.put(p.host + '|' + p.romId, p.since); }
        Set<String> is = new HashSet<>();
        final List<Playing> missing = new ArrayList<>();
        for (Playing p : now) {
            is.add(p.key());
            Long t = since.get(p.host + '|' + p.romId);
            if (t != null && p.since <= 0) p.since = t;
            if (p.since <= 0 || LibraryFeed.cachedDetail(p.romId) == null) missing.add(p);
        }
        d.playing.clear();
        d.playing.addAll(now);
        bars.setTogether(now.size());
        if (!was.equals(is) && tab == 0 && !loading) renderLater();
        if (!missing.isEmpty()) people(d, missing);
    }

    /** How long each person has been playing, and their game's box art; then the row again. */
    private void people(final Data d, final List<Playing> who) {
        final String base = d.base;
        Work.FEED.execute(() -> {
            LibraryFeed.since(base, who);
            for (Playing p : who) LibraryFeed.detail(base, p.romId);
            runOnUiThread(() -> { if (data == d && tab == 0 && alive() && !loading) renderLater(); });
        });
    }

    // ---- what the Consoles tab and Home's consoles row show (plain logic, tests) -------------------

    /** Where a person's numbers are kept on a server; null (nothing kept) when either isn't known. */
    static String playedKey(String serverId, String person) { return serverId == null || person == null ? null : serverId + "|" + person; }

    /**
     * Where RomM's numbers for the library fetched as askedAs (Data.profile) are kept, now that onNow is the TV's
     * person: nowhere when that changed meanwhile (a switch in Profiles, a sync that found another sign-in). The
     * round takes up to 90 s, and its answer, stored under who was on when it landed, gave the next person's first
     * start the last one's order.
     */
    static String playedKeyNow(String serverId, String askedAs, String onNow) {
        return askedAs != null && askedAs.equals(onNow) ? playedKey(serverId, askedAs) : null;
    }

    /** "nes=3,psx=6": console slug -> games played on it. */
    static String playedLine(Map<String, Integer> played) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : new java.util.TreeMap<>(played).entrySet()) {
            if (e.getKey().isEmpty() || e.getKey().contains(",") || e.getKey().contains("=") || e.getValue() == null) continue;
            sb.append(sb.length() == 0 ? "" : ",").append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** playedLine read back; null when there is none. A part that doesn't read is left out. */
    static Map<String, Integer> playedFrom(String line) {
        if (line == null) return null;
        Map<String, Integer> m = new HashMap<>();
        for (String part : line.split(",")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            try { m.put(part.substring(0, eq), Integer.parseInt(part.substring(eq + 1))); }
            catch (NumberFormatException ignored) { }
        }
        return m;
    }

    /**
     * Plain logic of shownConsoles. all: the library's consoles, the ones played most recently first. filter: CSHOW_*.
     * sort: CSORT_*; most played is how many of a console's games you played (played: console slug -> that number,
     * null until RomM said), ties keeping all's order. here: the slugs that play on this device. Under the All filter
     * what plays here (streamed or here) comes first, each part in the order picked.
     */
    static List<Console> shown(List<Console> all, int filter, int sort, final Map<String, Integer> played, final java.util.Set<String> here) {
        List<Console> list = new ArrayList<>();
        for (Console c : all) {
            boolean playable = c.streamed || here.contains(c.slug);
            if (filter == UiPrefs.CSHOW_PLAYABLE && !playable) continue;
            if (filter == UiPrefs.CSHOW_STREAMED && !c.streamed) continue;
            if (filter == UiPrefs.CSHOW_TV && !here.contains(c.slug)) continue;
            list.add(c);
        }
        if (sort == UiPrefs.CSORT_AZ) Collections.sort(list, (a, b) -> a.name.compareToIgnoreCase(b.name));
        else if (sort == UiPrefs.CSORT_GAMES) Collections.sort(list, (a, b) -> b.count - a.count);
        else if (played != null) Collections.sort(list, (a, b) -> playedOn(played, b.slug) - playedOn(played, a.slug));
        if (filter == UiPrefs.CSHOW_ALL) { // (a stable sort keeps the order picked within each part)
            Collections.sort(list, (a, b) -> Boolean.compare(!(a.streamed || here.contains(a.slug)), !(b.streamed || here.contains(b.slug))));
        }
        return list;
    }

    static int playedOn(Map<String, Integer> played, String slug) {
        Integer n = played.get(slug);
        return n == null ? 0 : n;
    }

    // ---- data -----------------------------------------------------------------------------------

    volatile String why = ""; // why the last load gave nothing (for the event log)
    private long loadedAt;
    private int loadedChanges; // Library.collectionChanges() when the shown answer was asked for
    private boolean firstData;

    /** Another screen found the sign-in refused and came back here: the next resume asks RomM again. Main thread. */
    static boolean askAgain;

    /** Here, RomM stopped accepting the sign-in: ask now, so the sign-in page comes up (needsSignIn). */
    @Override protected void signInRefused() {
        if (!alive()) return;
        loadedAt = 0;
        if (!loading) load(); else loadAgain = true;
    }

    private void load() {
        if (loading) return;
        loading = true;
        if (data == null) render(false);
        final Store.Server s = store.active();
        Updates.autoCheck(this, this::rebuildLater); // every few hours
        // A load that takes over 10 s: note where every worker is waiting (it showed "Loading" for ever once)
        body.postDelayed(() -> {
            if (!loading || !alive() || android.os.SystemClock.elapsedRealtime() - dumpedAt < 600_000 && dumpedAt != 0) return;
            dumpedAt = android.os.SystemClock.elapsedRealtime();
            final android.content.Context app = getApplicationContext();
            new Thread(() -> stillLoading(app), "arcade-load-dump").start(); // (every thread's stack: not on the main thread)
        }, 10_000);
        final int changesAsked = Library.collectionChanges(); // what this answer already holds
        Work.NET.execute(() -> {
            long t0 = System.currentTimeMillis();
            Auth.shareBoth(s); // signed in on one of the server's addresses = signed in on both
            if (System.currentTimeMillis() - t0 > 3000) DebugLog.add(this, DebugLog.EVENT, "Library: sign-in cookies took " + (System.currentTimeMillis() - t0) + " ms");
            Data got = null;
            try { got = fetcher.fetch(s); }
            catch (Throwable t) { why = t.toString(); } // never leave "loading" set: the screen would wait for ever
            final Data d = got;
            if (d == null && !why.equals(whyLogged)) DebugLog.add(this, DebugLog.NETWORK, "Library: couldn't load (" + why + "); trying again by itself");
            whyLogged = d == null ? why : "";
            if (d != null) retryMs = 8000;
            runOnUiThread(() -> {
                loading = false;
                if (!alive()) return;
                if (loadAgain) { // a change was made while this answer was on its way: ask once more after showing it
                    loadAgain = false;
                    body.post(() -> { if (alive()) { loadedAt = 0; load(); } });
                }
                if (d == null) { if (data == null) render(false); return; }
                Store.Server act = store.active();
                if (act != null && !act.id.equals(d.serverId)) { // an answer from the server that was left meanwhile
                    body.post(() -> { if (alive() && !loading) { loadedAt = 0; load(); } });
                    return;
                }
                if (d.needsSignIn) { signInNeeded(); return; }
                needSignIn = false;
                // signed in while the first run is owed (RomM's website sign-in, a Share before the app was ever
                // opened, the start after a profile switch): its steps after the sign-in, over this screen, once
                if (!firstRunAsked) { firstRunAsked = true; FirstRun.open(this, true); }
                for (Library.Game g : d.played) LibraryFeed.seen(g); // played again: its billboard facts are read anew
                loadedAt = System.currentTimeMillis();
                loadedChanges = changesAsked;
                boolean had = data != null;
                firstData = !had; // the first answer: start on its main item, not the tab
                if (had && data.serverId != null && data.serverId.equals(d.serverId)) carry(d, data);
                // a refresh while RomM is slow or a query failed: keep showing the rows we had
                if (had && data.serverId != null && data.serverId.equals(d.serverId)) {
                    if (d.rowsLater != null) LibraryFetch.merge(d, data);
                    else if (!d.missed.isEmpty()) {
                        DebugLog.add(this, DebugLog.NETWORK, "Library: RomM didn't answer for " + d.missed + "; those rows stay as they were");
                        LibraryFetch.copy(d, data, d.missed);
                        LibraryFetch.order(d);
                    }
                }
                if (d.rowsLater != null) {
                    final Future<Data> later = d.rowsLater;
                    DebugLog.add(this, DebugLog.EVENT, "Library: shown without the game rows (RomM is slow with them); they follow");
                    Work.SLOW.execute(() -> {
                        Data rows = null;
                        try { rows = later.get(5, java.util.concurrent.TimeUnit.MINUTES); } catch (Exception ignored) { }
                        final Data late = rows;
                        runOnUiThread(() -> {
                            if (late == null || data != d || !alive()) return;
                            for (Library.Game g : late.played) LibraryFeed.seen(g);
                            LibraryFetch.merge(d, late);
                            renderLater(); // where you are stays where you are
                        });
                    });
                }
                keptCounts(d);
                data = d;
                // the top bar is built once: the first profile (or someone new signed in) puts their face on it
                if (!face().equals(faceShown)) rebuildLater();
                last = d;
                bars.setTogether(d.playing.size());
                if (had) renderLater(); else render(false);
                firstData = false;
                side(d);
                if (!d.playing.isEmpty()) people(d, new ArrayList<>(d.playing));
            });
        });
    }

    /** A load that takes over 10 s: where every worker is waiting, for the event log. */
    private static void stillLoading(android.content.Context app) {
        StringBuilder sb = new StringBuilder("Library: still loading after 10 s.");
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            String n = e.getKey().getName();
            if (!n.startsWith("pool-") && !n.startsWith("arcade") || e.getKey() == Thread.currentThread()) continue;
            sb.append(" [").append(n).append(' ').append(e.getKey().getState());
            StackTraceElement[] st = e.getValue();
            for (int i = 0; i < st.length && i < 7; i++) sb.append(" < ").append(st[i].getClassName().replace("com.yosemite.arcade.", "")).append('.').append(st[i].getMethodName()).append(':').append(st[i].getLineNumber());
            sb.append(']');
        }
        android.util.Log.w("ArcadeTV", sb.toString());
        DebugLog.add(app, DebugLog.NETWORK, sb.toString());
    }

    /**
     * Game counts that RomM gave while this answer was being put together (GameCounts keeps each one as it comes)
     * go into it before it is shown, and the consoles are put in order again. Main thread, before d is on screen;
     * and on the way back to this screen (a console's page asks RomM for its own number anew). True: one changed.
     */
    private boolean keptCounts(Data d) {
        boolean changed = false;
        for (Console c : d.byCount) {
            int n = c.files > 0 ? GameCounts.known(this, d.serverId, c.id, c.files) : -1;
            if (n > 0 && n != c.count) { c.count = n; changed = true; }
        }
        if (!changed) return false;
        Collections.sort(d.byCount, (a, b) -> b.count - a.count);
        LibraryFetch.order(d);
        return true;
    }

    /** What a refresh keeps from the last answer until its own arrives: the side rows, the browse counts, play-time starts. */
    private static void carry(Data d, Data old) {
        if (d.side == null) d.side = old.side;
        if (old.side != null) for (Map.Entry<Integer, LibraryFeed.Extra> e : old.side.extras.entrySet()) {
            if (!d.extras.containsKey(e.getKey())) d.extras.put(e.getKey(), e.getValue());
        }
        d.kinds.putAll(old.kinds);
        d.kindsAsked = !d.kinds.isEmpty();
        Map<String, Long> since = new HashMap<>();
        for (Playing p : old.playing) if (p.since > 0) since.put(p.host + '|' + p.romId, p.since);
        for (Playing p : d.playing) { Long t = since.get(p.host + '|' + p.romId); if (t != null && p.since <= 0) p.since = t; }
    }

    /**
     * Home's other rows, asked for after the first picture (each is its own RomM query; a slow one never holds up
     * the rest of the library): recommendations, anniversaries, a random pick, library numbers, what you played on
     * each console. One render when they're all in.
     */
    private boolean sideAsking; // one round of side queries at a time: a slow RomM mustn't pile them up

    private void side(final Data d) {
        if (sideAsking) return;
        sideAsking = true;
        final String base = d.base;
        final LibraryFeed.Detail keepRandom = d.side == null ? null : d.side.random;
        new Thread(() -> {
            final Side s = new Side();
            Future<List<LibraryFeed.Rec>> recs = Work.FEED.submit(() -> LibraryFeed.recommendations(base, 50));
            Future<LibraryFeed.Found> ann = Work.FEED.submit(() -> LibraryFeed.anniversaries(base));
            Future<LibraryFeed.Detail> rnd = keepRandom != null ? null : Work.FEED.submit(() -> LibraryFeed.random(base, null));
            Future<int[]> stats = Work.FEED.submit(() -> LibraryFeed.stats(base));
            Future<LibraryFeed.PlayedBy> pb = Work.FEED.submit(() -> LibraryFeed.playedBy(base));
            try { s.recs.addAll(recs.get(90, java.util.concurrent.TimeUnit.SECONDS)); } catch (Exception ignored) { }
            try {
                LibraryFeed.Found f = ann.get(90, java.util.concurrent.TimeUnit.SECONDS);
                s.anniversaries.addAll(f.games);
                s.extras.putAll(f.extras);
            } catch (Exception ignored) { }
            try { s.random = rnd == null ? keepRandom : rnd.get(60, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
            try { s.stats = stats.get(60, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
            try { s.playedBy = pb.get(90, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
            for (LibraryFeed.Rec r : s.recs) if (r.extra != null) s.extras.put(r.game.id, r.extra);
            if (s.random != null && s.random.extra != null) s.extras.put(s.random.game.id, s.random.extra);
            runOnUiThread(() -> {
                sideAsking = false;
                if (!alive()) return;
                String keep = playedKeyNow(d.serverId, d.profile, Profiles.activeId(this, d.serverId));
                if (s.playedBy != null && s.playedBy.ok && keep != null) { // for the next start's first picture
                    consolePart.playedPrefs().edit().putString(keep, playedLine(s.playedBy.count)).apply();
                }
                // a query that didn't answer this time keeps what the last one showed
                Side old = d.side;
                if (old != null) {
                    if (s.recs.isEmpty()) s.recs.addAll(old.recs);
                    if (s.stats == null || s.stats[0] < 0) s.stats = old.stats;
                    if (s.playedBy == null || !s.playedBy.ok) s.playedBy = old.playedBy;
                }
                if (s.stats == null) s.stats = new int[]{-1, -1};
                // a newer answer for the same server arrived meanwhile (its own round was skipped): it gets these too
                Data now = data;
                boolean also = now != null && now != d && now.serverId != null && now.serverId.equals(d.serverId);
                for (Data t : also ? new Data[]{d, now} : new Data[]{d}) {
                    t.side = s;
                    for (Map.Entry<Integer, LibraryFeed.Extra> e : s.extras.entrySet()) {
                        LibraryFeed.Extra have = t.extras.get(e.getKey());
                        if (have == null) t.extras.put(e.getKey(), e.getValue());
                        else LibraryFeed.fill(have, e.getValue());
                    }
                }
                if ((data == d || also) && (tab == 0 || tab == 1) && !loading) renderLater();
            });
        }, "arcade-home-side").start();
    }

    private boolean askedSignIn;
    /** This screen has looked once whether the first run's steps are owed (FirstRun.open). */
    private boolean firstRunAsked;

    /**
     * Not signed in to RomM on this TV: the old library goes (nothing of it may come back over the prompt with a tab
     * switch or a friends update), the code sign-in is offered (once per visit) and a button kept for later.
     */
    private void signInNeeded() {
        needSignIn = true;
        data = null;
        last = null;
        render(false);
        // (not by itself over a party: the page's own Sign in button asks about the party first)
        if (!askedSignIn && !Party.in()) {
            askedSignIn = true;
            // someone else is saved on this TV for this server: who's playing, not a bare sign-in (the person in use whose
            // sign-in ran out is not "someone else": the sign-in screen, as after a sign-out with nobody else here)
            if (!Profiles.othersHere(this).isEmpty()) startActivity(new Intent(this, ProfilesActivity.class));
            else startActivity(FirstRun.tag(this, new Intent(this, SignInActivity.class)));
        }
    }

    private void signInBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(ui.text("Sign in to see your library", 34, Look.TEXT, 700));
        TextView t = ui.text(Device.tv(this) ? "Scan a code and sign in on your phone: nothing to type on the TV."
                : "Sign in from another phone, with a code, or type it here.", 21, Look.MUTED, 400);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(14);
        box.addView(t, tl);
        TextView go = ui.button(LibraryUi.PRIMARY, "Sign in", null, LibraryUi.S_64, () -> Party.askFirst(this, "Signing in as someone else", "sign in", () -> startActivity(FirstRun.tag(this, new Intent(this, SignInActivity.class)))));
        LinearLayout.LayoutParams gl = (LinearLayout.LayoutParams) go.getLayoutParams();
        gl.topMargin = ui.px(30) - ui.inset();
        box.addView(go, gl);
        body.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (Look.narrow(this)) { // upright: a centred column inside the page's edges
            t.setGravity(Gravity.CENTER);
            box.setPadding(ui.px(ui.edge()), 0, ui.px(ui.edge()), 0);
        }
        go.requestFocus();
    }

    // ---- keys -----------------------------------------------------------------------------------
    // (the idle screen is the app-wide IdleScreen, run by TvActivity on every screen: none of its own here)

    @Override
    protected boolean keys(KeyEvent e) {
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
            View before = getCurrentFocus();
            boolean wasBar = before != null && focus.inBar(before);
            if (focus.moveVertically(k == KeyEvent.KEYCODE_DPAD_DOWN)) return true;
            boolean handled = super.keys(e);
            // Android's own search going up can land on any tab: make it the open one
            View now = getCurrentFocus();
            if (k == KeyEvent.KEYCODE_DPAD_UP && !wasBar && now != null && focus.isTab(now) && now != tabViews[tab]) tabViews[tab].requestFocus();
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
        return super.keys(e);
    }

    @Override
    public void onBackPressed() {
        if (tab > 0 && data != null) { // Consoles, Collections: Back is Home, where you were on it
            showTab(0);
            enterTab();
            return;
        }
        Dlg.confirm(this, "Leave Yosemite Arcade?",
                Party.in() ? "Your party stays open, and you stay signed in to RomM." : "You stay signed in to RomM.",
                "Stay", "Leave", false, this::finishAffinity);
    }
}
