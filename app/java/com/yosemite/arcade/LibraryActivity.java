package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.PaintDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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

    private Store store;
    private LibraryUi ui;
    private HomeTiles tiles;
    private FrameLayout root, body;
    private View topBar, hintsBar;
    private LibraryUi.TopBar bar;   // the top bar, and on a phone its upright row and bottom tabs
    private final TextView[] tabViews = new TextView[3];
    private int tab = -1;
    private Data data;
    private boolean loading;

    /** Everything the three tabs show, kept so coming back is instant. */
    static final class Data {
        String serverId, base;
        String profile;                                       // the TV's person when this was fetched (Profiles.activeId)
        boolean home, needsSignIn;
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
        final Map<Integer, HomeFeed.Extra> extras = new ConcurrentHashMap<>(); // year, genre, completion, ... per game
        int playedTotal = -1, addedTotal = -1, favTotal = -1;
        Side side;                                            // asked for after the rest (null until it arrives)
        Map<String, Integer> playedKept;                      // games played per console as last known (null: never)
        final Map<String, HomeFeed.Kind> kinds = new HashMap<>(); // "More ways to browse" (asked when Collections opens)
        boolean kindsAsked;
    }

    /** The Home rows RomM is asked for on the side: they follow the first picture. */
    static final class Side {
        final List<HomeFeed.Rec> recs = new ArrayList<>();
        final List<Library.Game> anniversaries = new ArrayList<>();
        final Map<Integer, HomeFeed.Extra> extras = new ConcurrentHashMap<>();
        HomeFeed.Detail random;
        int[] stats = {-1, -1};
        HomeFeed.PlayedBy playedBy;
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

    static volatile String debugPlaying; // test hook, set by HomeActivity in debug mode only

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
        if (store.active() == null) { startActivity(new Intent(this, HomeActivity.class)); finish(); return; }
        ui = new LibraryUi(this);
        tiles = new HomeTiles(this, ui, store);
        tiles.changed = this::refreshSoon;
        Icons.check(this); // debug mode: logs any icon path that doesn't parse
        if (last != null && store.active().id.equals(last.serverId)) data = last;
        lookShown = lookSignature();
        build();
        Profiles.Profile who = getIntent().getBooleanExtra(EXTRA_SWITCHED, false) ? Profiles.active(this) : null;
        if (who != null) Toasts.show(this, "Playing as " + who.name, Toasts.OK);
        // one listener for the window: the billboard follows the focus, rows scroll to keep it in view
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> focused(now));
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
        fitBackdrop();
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

    /** Home's backdrop: as tall as the billboard and a little more upright (where the billboard is tall), 870 wide. */
    private void fitBackdrop() {
        if (backdropLayer == null || bar == null) return;
        if (backdropDim != null) backdropDim.setVisibility(Look.narrow(this) ? View.VISIBLE : View.GONE);
        int h = Look.narrow(this) && heroSection != null && heroSection.getHeight() > 0
                ? bar.topH() + heroSection.getBottom() + ui.px(120) : ui.px(870);
        ViewGroup.LayoutParams lp = backdropLayer.getLayoutParams();
        if (lp != null && lp.height != h) { lp.height = h; backdropLayer.setLayoutParams(lp); }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ui == null) return;
        // another server was chosen in Settings, or someone else signed in (or nobody): its library and that person's
        // rows, not the last one's (CL-D3)
        Store.Server act = store.active();
        if (data != null && act != null && (!act.id.equals(data.serverId)
                || !java.util.Objects.equals(data.profile, Profiles.activeId(this, act.id)))) {
            HomeFeed.forgetAll(); // (Who.server did already: once more for a library that sat under the switch)
            data = null;
            last = null;
            loadedAt = 0;
            render(false);
        }
        ui.setTogether(ui.togetherCount); // (a party may have started or ended meanwhile)
        place = lastTab();
        if (wantTab >= 0 && wantTab < TABS.length && tabViews[0] != null) {
            int t = wantTab;
            if (t != tab) showTab(t);
            tabViews[t].requestFocus();
        }
        wantTab = -1;
        // back from Settings > Home & library (rows, cover titles, languages, backdrop, accent...): draw it anew
        String look = lookSignature();
        if (!look.equals(lookShown)) {
            // a new accent colour: the top bar (logo, tabs) is built once, so the whole frame is built again
            boolean recolour = accentShown != UiPrefs.accent(this);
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
    private int accentShown = -1; // set by build()

    /** The settings the library's tiles are drawn from: when this changes, the page is built again. */
    private String lookSignature() {
        return UiPrefs.homeRowsShown(this) + "|" + UiPrefs.coverLanguage(this) + "|" + UiPrefs.coverTitles(this) + "|"
                + UiPrefs.coverConsole(this) + "|" + UiPrefs.coverShape(this) + "|" + UiPrefs.completionBars(this) + "|" + UiPrefs.homeBackdrop(this) + "|"
                + UiPrefs.accent(this) + "|" + UiPrefs.preferredRegion(this);
    }

    // (only while this screen is in front: coming back to it asks again anyway)
    private final Runnable retryLoad = () -> { if (data == null && !loading && !this.needSignIn && !isFinishing() && PlayingWatch.front() == this) load(); };
    private long retryMs = 8000;       // doubles up to 2 minutes while the server stays away
    private boolean keepRetry;         // the page drawn again as it was (onResize): the waiting retry is left alone
    private static long dumpedAt;      // the "still loading" thread dump: once in 10 minutes
    private String whyLogged = "";     // "couldn't load": written when the reason changes, not every round

    /** After a change from a tile's quick menu (favorite, collection): ask RomM again. */
    private void refreshSoon() {
        if (isFinishing()) return;
        loadedAt = 0;
        if (loading) { loadAgain = true; return; } // the answer on its way may predate the change: one more after it
        load();
    }

    private boolean loadAgain, needSignIn;

    // ---- frame --------------------------------------------------------------------------------

    private FrameLayout backdropLayer;
    private View backdropDim;
    private final ImageView[] backdrop = new ImageView[2];
    private int backdropOn;
    private String backdropPath;

    /** Whose face the top bar shows (the first sign-in becomes a profile only once RomM answered). */
    private String faceShown;

    private String face() {
        Profiles.Profile p = Profiles.active(this);
        return p == null ? "" : p.name;
    }

    private void build() {
        accentShown = UiPrefs.accent(this); // the colour the frame is drawn in
        faceShown = face();
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        root.setClipChildren(false); // focus rings and the primary glow may reach past their rows
        setContentView(root);
        hintsBar = null;
        buildBackdrop();
        FrameLayout content = new FrameLayout(this);
        content.setClipChildren(false);
        root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.contentHeight(), Gravity.TOP));
        // a newer Yosemite Arcade was found (the once-a-day check): say so here until it's installed
        String found = store.updateFound();
        ui.updateLabel = found.isEmpty() || Updates.compare(found, BuildInfo.VERSION) <= 0 ? null : "Update " + found;
        ui.updateClick = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "about").putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(this)));
        ui.togetherCount = data == null ? 0 : data.playing.size();
        LibraryUi.Bar b = new LibraryUi.Bar();
        b.tabs = TABS;
        b.open = -1; // showTab() marks the open one
        b.pick = i -> { showTab(i); enterTab(); };
        b.search = () -> startActivity(new Intent(this, SearchActivity.class));
        b.settings = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(this)));
        bar = ui.bar(b, tabViews);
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
        root.addView(hintsBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(85), Gravity.BOTTOM));
    }

    /**
     * Home's backdrop (board: 1920x870 from the very top, under the top bar): the focused game's screenshot, or its
     * box art blurred, on the console's hue; darkened toward the left and the bottom so the text stays readable.
     */
    private void buildBackdrop() {
        backdropPath = null; // new picture views: the game's backdrop is put into them again
        backdropOn = 0;
        backdropLayer = new FrameLayout(this);
        backdropLayer.setClipChildren(true);
        for (int i = 0; i < 2; i++) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setAlpha(0f);
            backdrop[i] = iv;
            backdropLayer.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        int page = Look.PAGE & 0x00FFFFFF;
        backdropLayer.addView(shade(0, new int[]{page | 0xFF000000, page | 0xE6000000, page | 0x73000000, page | 0x0D000000},
                new float[]{0, .30f, .60f, 1}, 0), match());
        backdropLayer.addView(shade(1, new int[]{page | 0xFF000000, page | 0xBF000000, page}, new float[]{0, .22f, .52f}, 0), match());
        backdropLayer.addView(shade(2, new int[]{page | 0xBF000000, page}, new float[]{0, 1}, ui.px(190)), match());
        if (Device.touch(this)) { // upright on a phone the words sit across the whole picture, not in its dark left third
            backdropDim = new View(this);
            backdropDim.setBackgroundColor(page | 0x99000000);
            backdropDim.setVisibility(Look.narrow(this) ? View.VISIBLE : View.GONE);
            backdropLayer.addView(backdropDim, match());
        }
        backdropLayer.setVisibility(View.GONE);
        root.addView(backdropLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(870), Gravity.TOP));
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** A gradient with stops. dir 0: left to right, 1: bottom up, 2: top down over `length` px. */
    private View shade(final int dir, final int[] colors, final float[] stops, final int length) {
        PaintDrawable p = new PaintDrawable();
        p.setShape(new RectShape());
        p.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int w, int h) {
                if (dir == 0) return new LinearGradient(0, 0, w, 0, colors, stops, Shader.TileMode.CLAMP);
                if (dir == 1) return new LinearGradient(0, h, 0, 0, colors, stops, Shader.TileMode.CLAMP);
                return new LinearGradient(0, 0, 0, length, colors, stops, Shader.TileMode.CLAMP);
            }
        });
        View v = new View(this);
        v.setBackground(p);
        return v;
    }

    private boolean rendering; // rebuilding: focus jumping to a tab mustn't switch tabs
    private boolean restoring; // a fresh page isn't laid out yet: the focus listener leaves scrolling alone
    private ScrollView scroll;       // the current tab's page
    private LinearLayout column;     // its sections, top to bottom
    private View firstItem;          // where the tab starts (and where Down from the tabs lands)
    private final java.util.WeakHashMap<View, View> lastIn = new java.util.WeakHashMap<>();  // row -> item last used in it
    private final java.util.WeakHashMap<View, View> entries = new java.util.WeakHashMap<>(); // section -> where Up / Down lands
    private final java.util.WeakHashMap<View, String> keys = new java.util.WeakHashMap<View, String>() {  // focusable -> a name that survives a rebuild
        @Override public String put(View v, String k) {
            if (Device.touch(LibraryActivity.this)) Look.mark(v, k); // by finger: the places a turn comes back to
            return super.put(v, k);
        }
    };

    /** Each tab's place (the focused item's name and the page's scroll), kept while you visit the others. */
    private final String[] tabKey = new String[3];
    private final int[] tabY = new int[3];

    private void showTab(int i) {
        if (rendering) return;
        if (i == tab && body.getChildCount() > 0) return;
        if (tab >= 0 && tab < tabKey.length && scroll != null) {
            View f = getCurrentFocus();
            String k = f != null && !inBar(f) ? keys.get(f) : null;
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
    private void renderLater() {
        afterHandsOff("page", () -> { if (!isFinishing()) render(true); });
    }

    /** Builds the current tab's content. keepFocus: a refresh, so don't move the selection to the top. */
    private void render(boolean keepFocus) {
        rendering = true;
        try { renderNow(keepFocus); } finally { rendering = false; }
    }

    private void renderNow(boolean keepFocus) {
        View focused = getCurrentFocus();
        boolean inBar = focused != null && inBar(focused) && !firstData;
        // a refresh (coming back after a game, new data): remember the place, to put the selection back
        String keepKey = keepFocus && focused != null ? keys.get(focused) : null;
        int keepSection = -1, keepItem = -1, keepY = scroll != null ? scroll.getScrollY() : 0;
        // by finger nothing has focus: a refresh keeps the page where it is (the row nearest the top stays there), and
        // never jumps it to the top under a hand. At the very top it stays at the top (a section that arrived shows).
        boolean stay = keepFocus && focused == null && Device.touch(this) && scroll != null && scroll.isInTouchMode();
        Look.Anchor stayAt = stay && keepY > 0 ? Look.anchor(scroll) : null;
        if (keepFocus && focused != null && column != null) {
            View sec = sectionOf(focused);
            if (sec != null) {
                keepSection = column.indexOfChild(sec);
                keepItem = focusables(sec).indexOf(focused);
            }
        }
        body.removeAllViews();
        keys.clear();
        entries.clear();
        lastIn.clear(); // its items point back at their rows: kept, every old page would stay in memory
        scroll = null; column = null; firstItem = null; heroInfo = null; heroPlay = null; heroSection = null; jumpSection = null;
        backdropLayer.setVisibility(View.GONE);
        backdropLayer.setTranslationY(0);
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
        if (tab == 0) first = homeTab(col);
        else if (tab == 1) first = consolesTab(col);
        else first = collectionsTab(col);
        firstItem = first;
        sc.setOnScrollChangeListener((v, x, y, ox, oy) -> backdropLayer.setTranslationY(-y));
        View want = null;
        if (!inBar && keepKey != null) want = find(keepKey);
        if (!inBar && want == null && keepSection >= 0 && keepSection < col.getChildCount()) {
            List<View> items = focusables(col.getChildAt(keepSection));
            if (!items.isEmpty()) want = items.get(Math.max(0, Math.min(keepItem, items.size() - 1)));
        }
        if (!inBar && want == null && !keepFocus && tabKey[tab] != null) { // back on a tab: where you were on it
            want = find(tabKey[tab]);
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
                backdropLayer.setTranslationY(-y);
                if (w.isAttachedToWindow() && w.hasFocus()) focused(w);
            });
        }
    }

    /** Into the open tab's page: the item you last used on it (and its scroll), else its first item. */
    private void enterTab() {
        if (scroll == null || tab < 0) return;
        View w = tabKey[tab] != null ? find(tabKey[tab]) : null;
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
            backdropLayer.setTranslationY(-y);
            if (fw.isAttachedToWindow() && fw.hasFocus()) focused(fw);
        });
    }

    private View find(String key) {
        for (Map.Entry<View, String> e : keys.entrySet()) {
            if (key.equals(e.getValue()) && e.getKey().isAttachedToWindow()) return e.getKey();
        }
        return null;
    }

    /** Names a focusable (the first focusable in v) so a rebuild can put the selection back on it. Returns it. */
    private View key(View v, String key) {
        View f = focusableOf(v);
        if (f != null) keys.put(f, key);
        return f;
    }

    private static View focusableOf(View v) {
        if (v == null) return null;
        if (v.isFocusable()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = focusableOf(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }

    private boolean isTab(View v) {
        for (TextView t : tabViews) if (t == v) return true;
        return false;
    }

    private boolean inBar(View v) {
        while (v != null) {
            if (v == topBar || (bar != null && bar.compact != null && (v == bar.compact || v == bar.tabs))) return true;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    /** The page section (a direct child of the column) a view sits in, or null. */
    private View sectionOf(View v) {
        if (column == null) return null;
        while (v != null && v.getParent() != column) v = v.getParent() instanceof View ? (View) v.getParent() : null;
        return v;
    }

    private static List<View> focusables(View section) {
        ArrayList<View> out = new ArrayList<>();
        section.addFocusables(out, View.FOCUS_DOWN);
        return out;
    }

    private static HorizontalScrollView hsvIn(View v, int depth) {
        if (v instanceof HorizontalScrollView) return (HorizontalScrollView) v;
        if (depth <= 0 || !(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            HorizontalScrollView h = hsvIn(g.getChildAt(i), depth - 1);
            if (h != null) return h;
        }
        return null;
    }

    /** A sideways-scrolling row of covers or tiles (as opposed to a grid or a line of buttons). */
    private static boolean isRow(View section) { return hsvIn(section, 3) != null; }

    private static HorizontalScrollView hsvOf(View v) {
        while (v != null) {
            if (v instanceof HorizontalScrollView) return (HorizontalScrollView) v;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return null;
    }

    /**
     * The focus moved: the billboard follows a Jump back in cover, a row scrolls sideways to keep the item 96 px from
     * the screen's edges, the page scrolls to keep the whole section between 150 and 980 px from the top.
     */
    private void focused(View now) {
        if (now == null || scroll == null || restoring) return;
        String k = keys.get(now);
        if (k != null && k.startsWith("jump:") && data != null) { // named by the game, so a refresh keeps the same one
            try {
                int id = Integer.parseInt(k.substring(5));
                int i = -1;
                for (int j = 0; j < Math.min(7, data.played.size()); j++) if (data.played.get(j).id == id) { i = j; break; }
                // (upright on a phone the billboard stays on the newest game: the row under it leaves that one out)
                if (i >= 0 && i != heroIndex && !heroNarrow && UiPrefs.homeBackdrop(this) != UiPrefs.BACKDROP_STILL) { heroIndex = i; fillHero(); }
            } catch (NumberFormatException ignored) { } // "jump:all"
        }
        HorizontalScrollView h = hsvOf(now);
        if (h != null) Look.scrollIntoView(h, now);
        View sec = sectionOf(now);
        if (sec == null) return;
        if (tab == 0 && heroSection != null && sec.getParent() == column && column.indexOfChild(sec) <= column.indexOfChild(jumpSection)) {
            scrollTo(0); // the billboard and its strip: always the top of the page
            return;
        }
        Look.scrollIntoView(scroll, sec.getHeight() <= ui.px(830) ? sec : now);
    }

    private void scrollTo(int y) {
        if (scroll == null || scroll.getScrollY() == y) return;
        android.animation.ObjectAnimator an = android.animation.ObjectAnimator.ofInt(scroll, "scrollY", y).setDuration(Look.SCROLL_MS);
        an.setInterpolator(Look.EASE);
        an.start();
    }

    /**
     * Up and Down between the page's sections. Into a row: the item last used there, else its first (Android's
     * own search picks whatever is nearest, which drifts sideways row after row). Up from the top: the open tab
     * (not whichever tab happens to be above). Down from a tab: that tab's first item.
     */
    private boolean moveVertically(boolean down) {
        View f = getCurrentFocus();
        if (f == null) return false;
        if (inBar(f)) {
            if (!down) return true;
            for (int i = 0; i < tabViews.length; i++) if (tabViews[i] == f && i != tab) showTab(i);
            // the row under the top bar: Home's Resume, Consoles' Sort / Filter bar (the chosen sort), else the first item
            View to = heroPlay != null ? heroPlay : tab == 1 ? find("csort:" + UiPrefs.consoleSort(this)) : null;
            if (to == null) to = firstItem;
            if (to != null) { to.requestFocus(); return true; }
            return false;
        }
        View sec = sectionOf(f);
        if (sec == null) return false;
        if (isRow(sec) || sec == heroSection) lastIn.put(sec, f);
        int i = column.indexOfChild(sec);
        for (int j = i + (down ? 1 : -1); j >= 0 && j < column.getChildCount(); j += down ? 1 : -1) {
            View s = column.getChildAt(j);
            if (!s.hasFocusable()) continue;
            View t = entries.get(s);
            if (s == heroSection) { // the billboard's buttons: the one you last used there (Resume at first)
                View was = lastIn.get(s);
                if (was != null && was.isAttachedToWindow() && was.getVisibility() == View.VISIBLE && sectionOf(was) == s) t = was;
            }
            if (t == null || !t.isAttachedToWindow()) {
                if (!isRow(s)) return false; // a grid or buttons: the nearest one is right
                t = lastIn.get(s);
                if (t == null || !t.isAttachedToWindow() || sectionOf(t) != s) {
                    List<View> items = focusables(s);
                    t = items.isEmpty() ? null : items.get(0);
                }
            }
            if (t == null) return false;
            t.requestFocus();
            return true;
        }
        if (!down) { // nothing above: the tabs
            scrollTo(0);
            tabViews[tab].requestFocus();
            return true;
        }
        // past the last row: show what's left under it (Your library's numbers)
        if (scroll != null && scroll.getChildCount() > 0) scrollTo(Math.max(0, scroll.getChildAt(0).getHeight() - scroll.getHeight()));
        return true;
    }

    // ---- sections -------------------------------------------------------------------------------

    private LinearLayout section(LinearLayout col, float top) {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setClipChildren(false);
        s.setClipToPadding(false);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(top);
        col.addView(s, l);
        return s;
    }

    /** A row's title at the page's 96 px edge. */
    private void title(LinearLayout s, View head) {
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.leftMargin = ui.px(ui.edge());
        l.rightMargin = ui.px(ui.edge());
        s.addView(head, l);
    }

    /** A sideways row whose items start at the page's edge and scroll off the screen's. */
    private HomeTiles.Strip strip(LinearLayout s) {
        HomeTiles.Strip st = tiles.strip(ui.edge(), 24);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(4);
        s.addView(st.scroll, l);
        return st;
    }

    private static String num(int n) { return HomeFeed.num(n); }

    // ---- Home tab -------------------------------------------------------------------------------

    private LinearLayout heroSection, heroInfo, jumpSection;
    private FrameLayout heroPoster;
    private TextView heroPlay, heroPage;
    private int heroIndex;
    private boolean heroNarrow;            // the billboard was laid out upright (one column)
    private static final int HERO_N_W = 208, HERO_N_H = 300; // its poster then
    private Runnable heroFetch;

    private View homeTab(LinearLayout col) {
        View first = null;
        heroSection = null;
        jumpSection = null;
        if (!data.played.isEmpty()) {
            heroIndex = Look.narrow(this) || UiPrefs.homeBackdrop(this) == UiPrefs.BACKDROP_STILL ? 0 : Math.max(0, Math.min(heroIndex, Math.min(7, data.played.size()) - 1));
            heroSection(col);
            first = jumpRow(col);
        }
        for (String id : UiPrefs.homeRowsShown(this)) {
            View f = null;
            switch (id) {
                case UiPrefs.ROW_CONSOLES: f = consolesRow(col); break;
                case UiPrefs.ROW_FRIENDS: f = friendsRow(col); break;
                case UiPrefs.ROW_BECAUSE: f = recsRow(col); break;
                case UiPrefs.ROW_NEW: f = gameRow(col, "new", Icons.I.SPARKLE, Look.BLUE, "Recently added", addedHint(), data.added, data.addedTotal,
                        () -> startActivity(GamesActivity.all(this, "Recently added", null, null, "created_at"))); break;
                case UiPrefs.ROW_RANDOM: f = anniversariesRow(col); break;
                case UiPrefs.ROW_FAVORITES: f = gameRow(col, "fav", Icons.I.HEART, Look.RED, "Favorites", null, data.favorites, data.favTotal,
                        () -> startActivity(GamesActivity.all(this, "Favorites", null, "favorite=true", "name"))); break;
                case UiPrefs.ROW_LIBRARY: libraryRow(col); break;
                default: break;
            }
            if (first == null) first = f;
        }
        if (first == null) {
            TextView t = ui.text("Nothing here yet: your consoles and games show up once RomM has some.", 22, Look.MUTED, 400);
            LinearLayout s = section(col, 40);
            title(s, t);
        }
        if (heroSection != null) showBackdrop();
        return first;
    }

    /** The billboard: poster, what you played and when, facts, progress, Resume / Game page / ···. */
    private void heroSection(LinearLayout col) {
        // upright on a phone: short, so the rows under it start on the first screen: the poster small at the left, a
        // few words beside it, Resume as wide as its word with ··· beside it (a tap on the poster opens the page)
        final boolean narrow = Look.narrow(this);
        heroNarrow = narrow;
        LinearLayout hero = new LinearLayout(this);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        hero.setPadding(ui.px(ui.edge()), narrow ? ui.px(16) : 0, ui.px(ui.edge()), 0);
        heroPoster = new FrameLayout(this);
        heroPoster.setElevation(ui.px(16));
        hero.addView(heroPoster, narrow ? new LinearLayout.LayoutParams(ui.px(HERO_N_W), ui.px(HERO_N_H)) : new LinearLayout.LayoutParams(ui.px(220), ui.px(308)));
        if (narrow) ui.clickable(heroPoster, () -> { Library.Game g = heroGame(); if (g != null) Library.openPage(this, g.id); });
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setClipChildren(false);
        text.setClipToPadding(false);
        heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        text.addView(heroInfo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setClipChildren(false);
        heroPlay = ui.button(LibraryUi.PRIMARY, "Resume", Icons.I.PLAY, LibraryUi.S_76, this::heroPlay);
        Hands.guard(heroPlay, "Resume on Home", () -> { Library.Game g = heroGame(); return g == null ? 0 : g.id; }); // by finger: no start from a tap aimed at what was there before
        buttons.addView(heroPlay);
        heroPage = ui.button(LibraryUi.SECONDARY, "Game page", null, LibraryUi.S_76, () -> { Library.Game g = heroGame(); if (g != null) Library.openPage(this, g.id); });
        ((LinearLayout.LayoutParams) heroPage.getLayoutParams()).leftMargin = ui.px(16) - 2 * ui.inset();
        buttons.addView(heroPage);
        TextView more = ui.moreButton("···", () -> { Library.Game g = heroGame(); if (g != null) QuickActions.show(this, store, g, this::refreshSoon); });
        ((LinearLayout.LayoutParams) more.getLayoutParams()).leftMargin = ui.px(narrow ? 12 : 16) - 2 * ui.inset();
        buttons.addView(more);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(17) - ui.inset();
        bl.leftMargin = -ui.inset();
        text.addView(buttons, bl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(narrow ? 28 : 40);
        hero.addView(text, tl);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, narrow ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(372));
        col.addView(hero, hl);
        if (narrow) hero.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> { if (bt != ob) fitBackdrop(); });
        heroSection = hero;
        entries.put(hero, heroPlay);
        keys.put(heroPlay, "hero:play");
        keys.put(heroPage, "hero:page");
        keys.put(more, "hero:more");
        fillHero();
    }

    private Library.Game heroGame() {
        if (data == null || data.played.isEmpty()) return null;
        return data.played.get(Math.max(0, Math.min(heroIndex, data.played.size() - 1)));
    }

    private void heroPlay() {
        Library.Game g = heroGame();
        if (g == null) return;
        if (playable(g.platform)) Library.play(this, store, g);
        else Library.openPage(this, g.id);
    }

    private static boolean playable(String slug) {
        return Library.isStreamed(slug) || Library.worksOnThisTv(slug);
    }

    /** What the list knew about a game, completed by its own page once that was read. */
    private HomeFeed.Extra extraOf(int id) {
        HomeFeed.Extra x = data == null ? null : data.extras.get(id);
        HomeFeed.Detail d = HomeFeed.cachedDetail(id);
        if (d == null) return x;
        // the page's facts first, then the fresh list on top: a completion you changed since wins over the cached page
        HomeFeed.Extra m = new HomeFeed.Extra();
        HomeFeed.fill(m, d.extra);
        HomeFeed.fill(m, x);
        if (x != null && x.user) m.completion = x.completion;
        return m;
    }

    /** The billboard shows the focused Jump back in game (or the newest one: "Still"). */
    private void fillHero() {
        final Library.Game g = heroGame();
        if (g == null || heroInfo == null) return;
        HomeFeed.Extra x = extraOf(g.id);
        // poster
        heroPoster.removeAllViews();
        heroPoster.setBackground(tiles.diagonal(HomeTiles.hue(g.platform), 16));
        heroPoster.setOutlineProvider(ui.outline(16));
        heroPoster.addView(heroNarrow ? tiles.art(g, HERO_N_W, HERO_N_H, 16) : tiles.art(g, 220, 308, 16), match());
        heroInfo.removeAllViews();
        if (heroNarrow) { fillHeroNarrow(g, x); return; }
        // eyebrow: CONTINUE PLAYING · PLAYED TONIGHT
        SpannableStringBuilder eb = new SpannableStringBuilder((heroIndex == 0 ? "Continue playing" : "Jump back in").toUpperCase(java.util.Locale.ROOT));
        String ago = HomeFeed.ago(g.lastPlayed);
        if (!ago.isEmpty()) {
            int st = eb.length();
            eb.append("  ·  PLAYED ").append(ago.toUpperCase(java.util.Locale.ROOT));
            eb.setSpan(new ForegroundColorSpan(Look.MUTED), st, eb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView eye = ui.text("", 18, Look.LAVENDER, 700);
        eye.setText(eb);
        eye.setLetterSpacing(.14f);
        eye.setSingleLine(true);
        eye.setCompoundDrawables(Icons.draw(Icons.I.PLAYCIRCLE, Look.LAVENDER, ui.px(22)), null, null, null);
        eye.setCompoundDrawablePadding(ui.px(10));
        heroInfo.addView(eye);
        TextView title = tiles.line(g.name, heroNarrow ? 52 : 72, Look.TEXT, 700);
        title.setLetterSpacing(-.01f);
        if (heroNarrow) { title.setSingleLine(false); title.setMaxLines(2); }
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = ui.px(13);
        heroInfo.addView(title, tl);
        // facts (upright: they wrap onto more lines)
        ViewGroup chips;
        if (heroNarrow) chips = new LibraryUi.FlowRow(this, ui.px(10), ui.px(10));
        else {
            LinearLayout one = new LinearLayout(this);
            one.setGravity(Gravity.CENTER_VERTICAL);
            chips = one;
        }
        String year = x == null ? "" : HomeTiles.year(x.released);
        addChip(chips, tiles.heroChip(HomeTiles.join(" · ", BrowseUi.shortName(g.platform, g.platformName), year), null, 0));
        if (x != null && !x.genre.isEmpty()) addChip(chips, tiles.heroChip(x.genre, null, 0));
        if (x != null && !x.players.isEmpty()) addChip(chips, tiles.heroChip(x.players, null, 0));
        if (x != null && (!x.region.isEmpty() || !x.langs.isEmpty())) {
            String flag = HomeFeed.flag(x.region);
            addChip(chips, tiles.heroChip((flag.isEmpty() ? "" : flag + " ") + HomeTiles.join(" · ", x.region, x.langs), null, 0));
        }
        if (x != null && x.rating > 0) addChip(chips, tiles.heroChip(String.valueOf(x.rating), Icons.I.STAR, Look.AMBER));
        // how it plays (the old Continue card said so; the board has no place for it, so it closes the facts)
        if (Library.isStreamed(g.platform)) addChip(chips, tiles.heroChip("Streamed from " + Store.Server.inSentence(store.active()), Icons.I.STREAM, Look.LAVENDER));
        else if (Library.worksOnThisTv(g.platform)) addChip(chips, tiles.heroChip("Plays on " + Device.here(this), Icons.here(this), Look.GREEN));
        LinearLayout.LayoutParams cl = heroNarrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) : LibraryUi.wrap();
        cl.topMargin = ui.px(13);
        heroInfo.addView(chips, cl);
        // progress: your completion in RomM and the time you played
        int pct = x == null ? -1 : x.completion;
        long ms = HomeFeed.cachedPlayMs(g.id);
        String played = ms > 0 ? HomeFeed.duration(ms) : "";
        if (pct > 0 || !played.isEmpty()) {
            LinearLayout prog = new LinearLayout(this);
            prog.setGravity(Gravity.CENTER_VERTICAL);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            if (pct > 0) {
                prog.addView(tiles.bar(pct, 280, 8), new LinearLayout.LayoutParams(ui.px(280), ui.px(8)));
                sb.append(pct + "%");
                sb.setSpan(new ForegroundColorSpan(Look.TEXT), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(19)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.append(" complete");
                if (!played.isEmpty()) sb.append(" · ");
            }
            if (!played.isEmpty()) sb.append(played).append(" played");
            TextView t = ui.text("", 19, Look.MUTED, 400);
            t.setText(sb);
            LinearLayout.LayoutParams pl = LibraryUi.wrap();
            if (pct > 0) pl.leftMargin = ui.px(16);
            prog.addView(t, pl);
            LinearLayout.LayoutParams ppl = LibraryUi.wrap();
            ppl.topMargin = ui.px(13);
            heroInfo.addView(prog, ppl);
        }
        // the buttons: Resume (Play with nothing to continue, as its page says) when it plays here, otherwise its page
        boolean canPlay = playable(g.platform);
        heroPlay.setText(canPlay ? HomeFeed.startWord(g.id) : "Game page");
        heroPlay.setCompoundDrawables(canPlay ? Icons.draw(Icons.I.PLAY, Look.WHITE, ui.px(26)) : null, null, null, null);
        heroPage.setVisibility(canPlay && !heroNarrow ? View.VISIBLE : View.GONE); // (upright the poster opens the page)
        if (!canPlay && heroPage.hasFocus()) heroPlay.requestFocus();
        showBackdrop();
        heroDetail(g);
    }

    /**
     * The billboard's words upright on a phone, beside the small poster: what it is, the game's name, one line of
     * facts and one of when and how long you played. The rest is on the game's page, a tap on the poster away.
     */
    private void fillHeroNarrow(Library.Game g, HomeFeed.Extra x) {
        TextView eye = ui.text((heroIndex == 0 ? "Continue playing" : "Jump back in").toUpperCase(java.util.Locale.ROOT), 18, Look.LAVENDER, 700);
        eye.setLetterSpacing(.12f);
        eye.setSingleLine(true);
        heroInfo.addView(eye);
        TextView title = tiles.line(g.name, 40, Look.TEXT, 700);
        title.setSingleLine(false);
        title.setMaxLines(2);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = ui.px(8);
        heroInfo.addView(title, tl);
        String year = x == null ? "" : HomeTiles.year(x.released);
        TextView facts = tiles.line(HomeTiles.join(" \u00B7 ", BrowseUi.shortName(g.platform, g.platformName), year, x == null ? "" : x.genre), 22, Look.SOFT, 400);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.topMargin = ui.px(8);
        heroInfo.addView(facts, fl);
        String ago = HomeFeed.ago(g.lastPlayed);
        long ms = HomeFeed.cachedPlayMs(g.id);
        int pct = x == null ? -1 : x.completion;
        String when = HomeTiles.join(" \u00B7 ", ago.isEmpty() ? "" : "Played " + ago, ms > 0 ? HomeFeed.duration(ms) : "", pct > 0 ? pct + "% complete" : "");
        if (!when.isEmpty()) {
            TextView w = tiles.line(when, 22, Look.MUTED, 400);
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wl.topMargin = ui.px(6);
            heroInfo.addView(w, wl);
        }
        boolean canPlay = playable(g.platform);
        heroPlay.setText(canPlay ? HomeFeed.startWord(g.id) : "Game page");
        heroPlay.setCompoundDrawables(canPlay ? Icons.draw(Icons.I.PLAY, Look.WHITE, ui.px(26)) : null, null, null, null);
        heroPage.setVisibility(View.GONE); // (the poster opens the page)
        showBackdrop();
        heroDetail(g);
    }

    private void addChip(ViewGroup chips, View c) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(38));
        if (chips.getChildCount() > 0 && !(chips instanceof LibraryUi.FlowRow)) l.leftMargin = ui.px(10);
        chips.addView(c, l);
    }

    /** The billboard's game page facts (rating, players, screenshot) and play time, read once it stays focused. */
    private final Map<Integer, Long> heroMissed = new HashMap<>(); // game -> when its facts couldn't be read

    private void heroDetail(final Library.Game g) {
        if (data == null) return;
        if (HomeFeed.cachedDetail(g.id) != null && HomeFeed.cachedPlayMs(g.id) >= 0 && HomeFeed.cachedResumes(g.id) != null) return;
        // a game whose page can't be read now (server restarting, game deleted) is asked for again after a minute,
        // not on every redraw
        Long missed = heroMissed.get(g.id);
        if (missed != null && android.os.SystemClock.uptimeMillis() - missed < 60_000) return;
        final String base = data.base;
        if (heroFetch != null) body.removeCallbacks(heroFetch);
        heroFetch = () -> HomeFeed.POOL.execute(() -> {
            boolean had = HomeFeed.cachedDetail(g.id) != null;
            String word = HomeFeed.startWord(g.id);
            HomeFeed.detail(base, g.id);
            HomeFeed.resumes(base, g.id);
            final boolean wordChanged = !word.equals(HomeFeed.startWord(g.id));
            if (HomeFeed.cachedPlayMs(g.id) < 0) HomeFeed.playMs(base, g.id);
            final boolean got = HomeFeed.cachedDetail(g.id) != null && HomeFeed.cachedPlayMs(g.id) >= 0;
            runOnUiThread(() -> {
                if (got) heroMissed.remove(g.id); else heroMissed.put(g.id, android.os.SystemClock.uptimeMillis());
                Library.Game now = heroGame();
                if (isFinishing() || now == null || now.id != g.id || heroInfo == null) return;
                if (!had || wordChanged || HomeFeed.cachedPlayMs(g.id) > 0) fillHero();
            });
        });
        body.postDelayed(heroFetch, 250);
    }

    /** The billboard's backdrop: the game's screenshot (sharp) or its box art (blurred), cross-faded on a change. */
    private void showBackdrop() {
        Library.Game g = heroGame();
        if (tab != 0 || g == null || heroSection == null || UiPrefs.homeBackdrop(this) == UiPrefs.BACKDROP_OFF) {
            backdropLayer.setVisibility(View.GONE);
            return;
        }
        backdropLayer.setVisibility(View.VISIBLE);
        HomeFeed.Extra x = extraOf(g.id);
        boolean shot = x != null && !x.shot.isEmpty();
        String path = shot ? x.shot : g.cover;
        String id = g.id + "|" + path;
        if (id.equals(backdropPath)) return;
        backdropPath = id;
        ImageView in = backdrop[1 - backdropOn], out = backdrop[backdropOn];
        backdropOn = 1 - backdropOn;
        in.animate().cancel();
        in.setImageDrawable(null);
        in.setAlpha(0f);
        int hue = HomeTiles.hue(g.platform);
        in.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{HomeTiles.toPage(hue, .7f), HomeTiles.toPage(hue, .35f), HomeTiles.toPage(hue, .15f)}));
        if (Build.VERSION.SDK_INT >= 31) {
            in.setRenderEffect(shot ? null : android.graphics.RenderEffect.createBlurEffect(ui.px(40), ui.px(40), Shader.TileMode.CLAMP));
        }
        in.setImageAlpha(shot ? 255 : 150);
        // sized down (it sits under a heavy shade): a full-size screenshot would push the covers out of the picture cache
        if (path != null && !path.isEmpty()) Library.picture(this, in, path, ui.px(shot ? 800 : 480), ui.px(shot ? 363 : 218));
        in.animate().alpha(1f).setDuration(400).setInterpolator(Look.EASE).start();
        out.animate().alpha(0f).setDuration(400).setInterpolator(Look.EASE).start();
    }

    /** Jump back in: the 7 latest games (OK opens the game page, Y makes it a favorite), then All N. */
    private View jumpRow(LinearLayout col) {
        LinearLayout s = section(col, 4);
        jumpSection = s;
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView ic = ui.iconView(Icons.I.HISTORY, Look.LAVENDER, 24);
        head.addView(ic);
        TextView t = ui.text("Jump back in", 24, Look.TEXT, 700);
        LinearLayout.LayoutParams l1 = LibraryUi.wrap();
        l1.leftMargin = ui.px(14);
        head.addView(t, l1);
        TextView h = ui.text(Device.say(this, "OK opens · Y favorite · Up for more", "Hold a cover for more"), 19, Look.DIM, 400);
        LinearLayout.LayoutParams l2 = LibraryUi.wrap();
        l2.leftMargin = ui.px(14);
        head.addView(h, l2);
        title(s, head);
        HomeTiles.Strip st = strip(s);
        View first = null;
        int n = Math.min(7, data.played.size());
        // upright on a phone the game on the billboard is not shown a second time right under it
        int from = heroNarrow && heroSection != null && heroIndex == 0 && n > 1 ? 1 : 0;
        for (int i = from; i < n; i++) {
            final Library.Game g = data.played.get(i);
            View c = tiles.cover(g, data.extras.get(g.id), null, false, () -> Library.openPage(this, g.id), () -> Library.play(this, store, g));
            tiles.add(st, c);
            View f = key(c, "jump:" + g.id);
            if (first == null) first = f;
        }
        int total = Math.max(data.playedTotal, data.played.size());
        View all = tiles.all(num(total), 204, 272, 14,
                () -> startActivity(GamesActivity.all(this, "Recently played", LibraryUi.games(total), "last_played=true", "last_played")));
        tiles.add(st, all);
        key(all, "jump:all");
        return first;
    }

    /** The server has no console at all (not one the Filter hides): Home has no consoles row. */
    private boolean noConsoles() { return data.consoles.isEmpty(); }

    /**
     * Your consoles: the first 6 of the consoles the Consoles tab shows (its Filter), most played first as its "Most
     * played", then All N, N the tab's own count (shownConsoles). Until the played numbers arrive, and for ties, the
     * console you played most recently comes first. Its line names the Filter (the row follows it), and when the
     * Filter leaves none the row stays, saying so, with All to the tab where the Filter is changed.
     */
    private View consolesRow(LinearLayout col) {
        if (noConsoles()) return null;
        List<Console> list = shownConsoles(UiPrefs.CSORT_PLAYED);
        int filter = UiPrefs.consoleFilter(this);
        String name = UiPrefs.cshowNames(this)[filter];
        String line = list.isEmpty() ? "none with the Consoles tab's Filter: " + name
                : filter == UiPrefs.CSHOW_ALL ? "All · playable first, then most played" : name + " · most played first";
        LinearLayout s = section(col, 20);
        title(s, tiles.head(Icons.I.PAD, Look.LAVENDER, "Your consoles", line));
        HomeTiles.Strip st = strip(s);
        View first = null;
        for (int i = 0; i < Math.min(6, list.size()); i++) {
            final Console c = list.get(i);
            View t = tiles.consoleShort(c, () -> openConsole(c));
            tiles.add(st, t);
            View f = key(t, "con:" + c.slug);
            if (first == null) first = f;
        }
        View all = tiles.allWide(list.isEmpty() ? "" : num(list.size()), 204, Look.narrow(this) ? HomeTiles.CONSOLE_N[1] : 104,
                () -> { showTab(1); enterTab(); });
        tiles.add(st, all);
        View f = key(all, "con:all");
        return first != null ? first : f;
    }

    /** People are playing: a person card per game on the server, Join (open) / Ask to join (private). */
    private View friendsRow(LinearLayout col) {
        if (data.playing.isEmpty()) return null;
        LinearLayout s = section(col, 28);
        LinearLayout band = tiles.band(0x1A3DDC97, 0x2E3DDC97);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.leftMargin = ui.px(ui.edge() - 28); // its items start at the page's edge, as every row's do (68 on a TV)
        bl.rightMargin = ui.px(ui.edge() - 28);
        s.addView(band, bl);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.leftMargin = ui.px(28);
        band.addView(tiles.head(Icons.I.PEOPLE, Look.GREEN, "People are playing", "on your server right now"), hl);
        HomeTiles.Strip st = tiles.strip(28, 24);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(2);
        band.addView(st.scroll, sl);
        View first = null;
        for (final Playing p : data.playing) {
            TextView b;
            if (p.joinable) {
                b = ui.button(LibraryUi.JOIN, "Join", Icons.I.PLAY, LibraryUi.S_50, () -> PlayingWatch.join(this, p, data.base));
                Hands.guard(b, "Join on Home", p::key);
            } else if (PlayingWatch.canAsk(p)) b = ui.button(LibraryUi.ASK, "Ask to join", Icons.I.PEOPLE, LibraryUi.S_50, () -> PlayingWatch.ask(this, p));
            else b = ui.button(LibraryUi.SECONDARY, "Game page", null, LibraryUi.S_50, () -> Library.openPage(this, p.romId));
            b.setOnLongClickListener(v -> { personMenu(p); return true; });
            HomeFeed.Detail d = HomeFeed.cachedDetail(p.romId);
            // the cover once the game's read is in; "" when RomM couldn't give it (its stand-in); null while it's asked
            View card = tiles.friend(p, d != null ? d.game.cover : HomeFeed.detailMissed(p.romId) || p.romId <= 0 ? "" : null, b);
            tiles.add(st, card);
            keys.put(b, "friend:" + p.host + "|" + p.romId);
            if (first == null) first = b;
        }
        return first;
    }

    /** Hold OK on a person: join or ask, their game's page, a message. */
    private void personMenu(final Playing p) {
        final List<String> labels = new ArrayList<>();
        final List<Icons.Icon> icons = new ArrayList<>();
        final List<Runnable> runs = new ArrayList<>();
        if (p.joinable) { labels.add("Join"); icons.add(Icons.I.PLAY); runs.add(() -> PlayingWatch.join(this, p, data.base)); }
        else if (PlayingWatch.canAsk(p)) { labels.add("Ask to join"); icons.add(Icons.I.PEOPLE); runs.add(() -> PlayingWatch.ask(this, p)); }
        labels.add("Game page"); icons.add(Icons.I.INFO); runs.add(() -> Library.openPage(this, p.romId));
        if (Hangout.online(p.host) || Presence.canSend(data.base)) {
            labels.add("Send a message"); icons.add(Icons.I.CHAT); runs.add(() -> Messages.message(this, data.base, p.host));
        }
        Ui.dialog(this, (p.host.isEmpty() ? "Someone" : p.host) + (p.game.isEmpty() ? "" : " · " + p.game))
                .setItems(labels.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> runs.get(w).run())
                .show();
    }

    /** Because you played X: RomM's recommendations with the reason under each card. */
    private View recsRow(LinearLayout col) {
        if (data.side == null || data.side.recs.isEmpty()) return null;
        // the board's 4 cards. "Because you played X" when 4 come from X (the first game RomM names); a mix of
        // reasons is titled as one
        String seed = data.side.recs.get(0).seed;
        List<HomeFeed.Rec> recs = new ArrayList<>();
        if (!seed.isEmpty()) for (HomeFeed.Rec r : data.side.recs) if (seed.equals(r.seed) && recs.size() < 4) recs.add(r);
        if (recs.size() < Math.min(4, data.side.recs.size())) {
            recs.clear();
            for (HomeFeed.Rec r : data.side.recs) if (recs.size() < 4) recs.add(r);
            for (HomeFeed.Rec r : recs) if (!seed.equals(r.seed)) { seed = ""; break; }
        }
        LinearLayout s = section(col, 20);
        title(s, tiles.head(Icons.I.STAR, Look.AMBER, seed.isEmpty() ? "Recommended for you" : "Because you played " + seed, "recommended by RomM"));
        HomeTiles.Strip st = strip(s);
        View first = null;
        for (int i = 0; i < recs.size(); i++) {
            final HomeFeed.Rec r = recs.get(i);
            View c = tiles.rec(r, () -> Library.openPage(this, r.game.id), () -> Library.play(this, store, r.game));
            tiles.add(st, c);
            View f = key(c, "rec:" + r.game.id);
            if (first == null) first = f;
        }
        // every game RomM recommends (up to 50) as a grid
        if (data.side.recs.size() > recs.size()) {
            final List<HomeFeed.Rec> every = new ArrayList<>(data.side.recs);
            View a = tiles.all(num(every.size()), 204, 200, 16, () -> allRecs(every));
            tiles.add(st, a);
            key(a, "rec:all");
        }
        return first;
    }

    private void allRecs(List<HomeFeed.Rec> recs) {
        StringBuilder q = new StringBuilder();
        for (HomeFeed.Rec r : recs) q.append(q.length() == 0 ? "" : "&").append("rom_ids=").append(r.game.id);
        startActivity(GamesActivity.all(this, "Recommended for you", LibraryUi.games(recs.size()), q.toString(), "name"));
    }

    private String addedHint() {
        long week = System.currentTimeMillis() - 7L * 86_400_000L;
        boolean thisWeek = !data.added.isEmpty();
        for (int i = 0; i < Math.min(8, data.added.size()); i++) {
            HomeFeed.Extra x = data.extras.get(data.added.get(i).id);
            if (x == null || x.added < week) { thisWeek = false; break; }
        }
        return thisWeek ? "to your library this week" : "newest first";
    }

    /** A row of covers with names (Recently added, Favorites): day tags on new games, All N at the end. */
    private View gameRow(LinearLayout col, String key, Icons.Icon icon, int color, String title, String hint, List<Library.Game> games,
                         int total, Runnable all) {
        if (games.isEmpty()) return null;
        LinearLayout s = section(col, 20);
        title(s, tiles.head(icon, color, title, hint));
        HomeTiles.Strip st = strip(s);
        View first = null;
        boolean tags = "new".equals(key);
        for (int i = 0; i < Math.min(7, games.size()); i++) { // the board's 7, then All
            final Library.Game g = games.get(i);
            HomeFeed.Extra x = data.extras.get(g.id);
            String tag = tags && x != null ? HomeFeed.dayTag(x.added) : null;
            View c = tiles.cover(g, x, tag, true, () -> Library.openPage(this, g.id), () -> Library.play(this, store, g));
            tiles.add(st, c);
            View f = key(c, key + ":" + g.id);
            if (first == null) first = f;
        }
        View a = tiles.all(num(Math.max(total, games.size())), 204, 272, 14, all);
        tiles.add(st, a);
        key(a, key + ":all");
        return first;
    }

    /** Random pick & anniversaries: one panel. The random card's Y rolls another game. */
    private View anniversariesRow(LinearLayout col) {
        Side sd = data.side;
        if (sd == null || (sd.random == null && sd.anniversaries.isEmpty())) return null;
        LinearLayout s = section(col, 24);
        LinearLayout band = tiles.band(0xFF141119, Look.HBAR_LINE);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.leftMargin = ui.px(ui.edge() - 28); // its items start at the page's edge, as every row's do (68 on a TV)
        bl.rightMargin = ui.px(ui.edge() - 28);
        s.addView(band, bl);
        boolean ann = !sd.anniversaries.isEmpty();
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.leftMargin = ui.px(28);
        band.addView(tiles.head(ann ? Icons.I.CAKE : Icons.I.DICE, Look.PINK, ann ? "Anniversaries" : "Random pick",
                ann ? "released this week, years ago" : Device.say(this, "Y for another one", "one game, picked for you")), hl);
        HomeTiles.Strip st = tiles.strip(28, 24);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(2);
        band.addView(st.scroll, sl);
        View first = null;
        if (sd.random != null) {
            final Library.Game g = sd.random.game;
            View r = tiles.randomPick(g, () -> Library.openPage(this, g.id), this::reroll);
            tiles.add(st, r);
            first = key(r, "rand");
        }
        for (int i = 0; i < Math.min(6, sd.anniversaries.size()); i++) { // the board's 6 after the random pick
            final Library.Game g = sd.anniversaries.get(i);
            HomeFeed.Extra x = data.extras.get(g.id);
            int years = x == null ? 0 : HomeFeed.yearsAgo(x.released);
            View c = tiles.cover(g, x, years > 0 ? years + (years == 1 ? " year" : " years") : null, true,
                    () -> Library.openPage(this, g.id), () -> Library.play(this, store, g));
            tiles.add(st, c);
            View f = key(c, "ann:" + g.id);
            if (first == null) first = f;
        }
        return first;
    }

    private boolean rolling;

    /** Y on the random pick: another one. */
    private void reroll() {
        if (data == null || rolling) return;
        rolling = true;
        final Data d = data;
        HomeFeed.NOW.execute(() -> {
            HomeFeed.Detail r = HomeFeed.random(d.base, null);
            runOnUiThread(() -> {
                rolling = false;
                if (isFinishing() || r == null || d.side == null) return;
                d.side.random = r;
                d.extras.put(r.game.id, r.extra);
                if (data == d && tab == 0) renderLater();
            });
        });
    }

    /** Your library: RomM's numbers (not focusable). */
    private void libraryRow(LinearLayout col) {
        LinearLayout s = section(col, 24);
        title(s, tiles.head(Icons.I.BOOKMARKS, Look.LAVENDER, "Your library", "from RomM", 24));
        int games = data.side != null && data.side.stats[0] >= 0 ? data.side.stats[0] : 0;
        if (games <= 0) for (Console c : data.byCount) games += c.count;
        int streamed = 0;
        for (Console c : data.byCount) if (c.streamed) streamed++;
        int colls = data.mine.size();
        for (Integer n : data.totals.values()) colls += n == null ? 0 : n;
        boolean narrow = Look.narrow(this); // upright: two to a line
        LinearLayout line = new LinearLayout(this);
        LinearLayout lines = new LinearLayout(this);
        lines.setOrientation(LinearLayout.VERTICAL);
        String[][] stats = {{num(games), games == 1 ? "game" : "games"}, {num(data.byCount.size()), data.byCount.size() == 1 ? "console" : "consoles"},
                {num(streamed), (streamed == 1 ? "console streams" : "consoles stream") + (Look.narrow(this) ? "" : " from your server")}, {num(colls), colls == 1 ? "collection" : "collections"}};
        Icons.Icon[] icons = {Icons.I.BOOKMARKS, Icons.I.PAD, Icons.I.STREAM, Icons.I.STAR};
        for (int i = 0; i < stats.length; i++) {
            if (narrow && i > 0 && i % 2 == 0) {
                lines.addView(line);
                line = new LinearLayout(this);
            }
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ui.px(112), 1);
            if (narrow ? i % 2 > 0 : i > 0) l.leftMargin = ui.px(24);
            if (narrow && i >= 2) l.topMargin = ui.px(24);
            line.addView(tiles.stat(icons[i], stats[i][0], stats[i][1]), l);
        }
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.leftMargin = ui.px(ui.edge());
        ll.rightMargin = ui.px(ui.edge());
        ll.topMargin = ui.px(12);
        if (narrow) {
            lines.addView(line);
            s.addView(lines, ll);
        } else s.addView(line, ll);
    }

    /** PlayingWatch: the games open to others changed. */
    @Override
    public void playing(List<Playing> now) {
        final Data d = data;
        if (d == null || isFinishing()) return;
        Set<String> was = new HashSet<>();
        Map<String, Long> since = new HashMap<>();
        for (Playing p : d.playing) { was.add(p.key()); if (p.since > 0) since.put(p.host + '|' + p.romId, p.since); }
        Set<String> is = new HashSet<>();
        final List<Playing> missing = new ArrayList<>();
        for (Playing p : now) {
            is.add(p.key());
            Long t = since.get(p.host + '|' + p.romId);
            if (t != null && p.since <= 0) p.since = t;
            if (p.since <= 0 || HomeFeed.cachedDetail(p.romId) == null) missing.add(p);
        }
        d.playing.clear();
        d.playing.addAll(now);
        ui.setTogether(now.size());
        if (!was.equals(is) && tab == 0 && !loading) renderLater();
        if (!missing.isEmpty()) people(d, missing);
    }

    /** How long each person has been playing, and their game's box art; then the row again. */
    private void people(final Data d, final List<Playing> who) {
        final String base = d.base;
        HomeFeed.POOL.execute(() -> {
            HomeFeed.since(base, who);
            for (Playing p : who) HomeFeed.detail(base, p.romId);
            runOnUiThread(() -> { if (data == d && tab == 0 && !isFinishing() && !loading) renderLater(); });
        });
    }

    // ---- Consoles tab ---------------------------------------------------------------------------

    private TextView consoleCount;

    private View consolesTab(LinearLayout col) {
        if (Look.narrow(this)) return consolesTabNarrow(col);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        bar.setPadding(ui.px(96), 0, ui.px(96) - ui.inset(), 0);
        LinearLayout sort = ui.seg(UiPrefs.CSORT_NAMES, UiPrefs.consoleSort(this), LibraryUi.SEG_BOX, i -> { UiPrefs.setConsoleSort(this, i); fillConsoles(); });
        for (int i = 0; i < sort.getChildCount(); i++) keys.put(sort.getChildAt(i), "csort:" + i);
        bar.addView(ui.labelBox(Icons.I.SORT, "Sort", sort));
        LinearLayout show = ui.seg(UiPrefs.cshowNames(this), UiPrefs.consoleFilter(this), LibraryUi.SEG_BOX, i -> { UiPrefs.setConsoleFilter(this, i); fillConsoles(); });
        for (int i = 0; i < show.getChildCount(); i++) keys.put(show.getChildAt(i), "cshow:" + i);
        LinearLayout.LayoutParams fl = LibraryUi.wrap();
        fl.leftMargin = ui.px(28);
        bar.addView(ui.labelBox(Icons.I.FILTER, "Filter", show), fl);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        consoleCount = ui.text("", 21, Look.MUTED, 400);
        consoleCount.setSingleLine(true);
        bar.addView(consoleCount);
        TextView random = ui.chipI(Icons.I.DICE, "Random game", LibraryUi.C_56, () -> randomGame(null));
        ui.chipAccent(random);
        ((LinearLayout.LayoutParams) random.getLayoutParams()).leftMargin = ui.px(28) - ui.inset();
        bar.addView(random);
        keys.put(random, "crandom");
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(110)); // the board's 110 block
        col.addView(bar, bl);
        // the grid's lines are the page's sections (Up / Down between them), so they go straight into the column
        return fillConsoles(col);
    }

    /**
     * The Consoles tab upright on a phone: Sort and Filter as two chips on one line (each opens its list), the count
     * and Random game on the next, then the consoles as many to a line as fit (two on most phones).
     */
    private View consolesTabNarrow(LinearLayout col) {
        int in = ui.inset(), e = ui.px(ui.edge());
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setClipChildren(false);
        block.setClipToPadding(false);
        block.setPadding(e - in, ui.px(16), e - in, ui.px(24));
        LibraryUi.FlowRow choices = new LibraryUi.FlowRow(this, ui.px(12) - 2 * in, ui.px(12) - 2 * in);
        View sort = ui.choice(Icons.I.SORT, "Sort", UiPrefs.CSORT_NAMES, UiPrefs.consoleSort(this), LibraryUi.SEG_BOX, i -> { UiPrefs.setConsoleSort(this, i); fillConsoles(); });
        View show = ui.choice(Icons.I.FILTER, "Filter", UiPrefs.cshowNames(this), UiPrefs.consoleFilter(this), LibraryUi.SEG_BOX, i -> { UiPrefs.setConsoleFilter(this, i); fillConsoles(); });
        choices.addView(sort);
        choices.addView(show);
        keys.put(sort, "csort");
        keys.put(show, "cshow");
        block.addView(choices, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setClipChildren(false);
        line.setClipToPadding(false);
        consoleCount = ui.text("", 21, Look.MUTED, 400);
        consoleCount.setSingleLine(true);
        consoleCount.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ccl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        ccl.leftMargin = in;
        line.addView(consoleCount, ccl);
        TextView random = ui.chipI(Icons.I.DICE, "Random game", LibraryUi.C_52, () -> randomGame(null));
        ui.chipAccent(random);
        line.addView(random);
        keys.put(random, "crandom");
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = ui.px(12) - 2 * in;
        block.addView(line, ll);
        col.addView(block, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return fillConsoles(col);
    }

    private void fillConsoles() {
        if (column == null || tab != 1) return;
        View focused = getCurrentFocus();
        // the lines after the control bar are the grid: drop and rebuild them, the bar (and its focus) stays
        while (column.getChildCount() > 1) column.removeViewAt(1);
        fillConsoles(column);
        if (focused == null || !focused.isAttachedToWindow()) { if (firstItem != null) firstItem.requestFocus(); }
    }

    private View fillConsoles(LinearLayout col) {
        List<Console> list = shownConsoles(UiPrefs.consoleSort(this));
        final HomeFeed.PlayedBy pb = data.side == null ? null : data.side.playedBy;
        int games = 0;
        for (Console c : list) games += c.count;
        if (consoleCount != null) consoleCount.setText(num(list.size()) + (list.size() == 1 ? " console · " : " consoles · ") + LibraryUi.games(games));
        View first = null;
        LinearLayout line = null;
        // upright on a phone: cards (Device.CARD), as many to a line as fit sharing its width (two on every phone)
        boolean narrow = Look.narrow(this);
        int per = narrow ? ui.perLine(Device.CARD) : 5, gap = narrow ? Device.CARD[1] : 32;
        for (int i = 0; i < list.size(); i++) {
            if (i % per == 0) {
                line = tiles.line(); // Left / Right stay on the line: Right on a short last line's last console went up a line
                line.setClipChildren(false);
                line.setClipToPadding(false);
                line.setPadding(ui.px(ui.edge()), 0, ui.px(ui.edge()), 0);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = ui.px(i == 0 ? 0 : narrow ? gap : 60); // the board's lines are 350 apart
                col.addView(line, ll);
            }
            final Console c = list.get(i);
            int n = pb == null || !pb.ok ? -1 : playedOn(pb.count, c.slug);
            Library.Game lastGame = pb == null ? null : pb.last.get(c.slug);
            View t = tiles.consoleTile(c, n, lastGame, () -> openConsole(c), () -> playOn(c));
            LinearLayout.LayoutParams tl = narrow ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1)
                    : new LinearLayout.LayoutParams(ui.px(320), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i % per > 0) tl.leftMargin = ui.px(gap);
            line.addView(t, tl);
            keys.put(t, "cg:" + c.slug);
            if (first == null) first = t;
        }
        // upright: the last line keeps the tiles' width (empty places after them)
        for (int i = list.size(); narrow && line != null && i % per != 0; i++) {
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, 1, 1);
            fl.leftMargin = ui.px(gap);
            line.addView(new View(this), fl);
        }
        if (list.isEmpty()) {
            TextView t = ui.text("No consoles match this filter.", 22, Look.MUTED, 400);
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            l.leftMargin = ui.px(ui.edge());
            l.topMargin = ui.px(40);
            col.addView(t, l);
        }
        firstItem = first;
        return first;
    }

    /**
     * The consoles the Consoles tab shows (its Filter) in an order (CSORT_*). Home's "Your consoles" row is the first
     * of the same list, most played first, and its All tile counts it, so the row, the tile and the tab agree.
     */
    private List<Console> shownConsoles(int sort) {
        java.util.Set<String> here = new java.util.HashSet<>();
        for (Console c : data.consoles) if (Library.worksOnThisTv(c.slug)) here.add(c.slug);
        HomeFeed.PlayedBy pb = data.side == null ? null : data.side.playedBy;
        // until RomM's numbers come (Home's side rows, after the first picture) the last ones known stand in, so
        // the first picture is already in the order it settles to (it showed the library's order for 2-3 s first)
        return shown(data.consoles, UiPrefs.consoleFilter(this), sort, pb != null && pb.ok ? pb.count : data.playedKept, here);
    }

    /** Games played per console, kept per server and person for the next start's first picture (shownConsoles). */
    private android.content.SharedPreferences playedPrefs() { return getSharedPreferences(Prefs.PLAYED, MODE_PRIVATE); }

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

    private static int playedOn(Map<String, Integer> played, String slug) {
        Integer n = played.get(slug);
        return n == null ? 0 : n;
    }

    /** Y on a console: the game you played there last, else a random game of it (its page). */
    private void playOn(Console c) {
        HomeFeed.PlayedBy pb = data == null || data.side == null ? null : data.side.playedBy;
        Library.Game g = pb == null ? null : pb.last.get(c.slug);
        if (g != null && playable(g.platform)) { Library.play(this, store, g); return; }
        randomGame(c);
    }

    /** Random game: from one console, or (Consoles tab) from the consoles the filter shows. Opens its page. */
    private void randomGame(Console only) {
        if (data == null) return;
        final String base = data.base;
        String q = null;
        if (only != null) q = "platform_ids=" + only.id;
        else if (UiPrefs.consoleFilter(this) != UiPrefs.CSHOW_ALL) {
            // pick a console the way a random game would (bigger consoles more often), then a game of it
            List<Console> list = shownConsoles(UiPrefs.CSORT_AZ); // (the order doesn't matter here)
            long total = 0;
            for (Console c : list) total += c.count;
            if (total > 0) {
                long r = (long) (Math.random() * total);
                for (Console c : list) { r -= c.count; if (r < 0) { q = "platform_ids=" + c.id; break; } }
            }
        }
        final String query = q;
        HomeFeed.NOW.execute(() -> {
            HomeFeed.Detail d = HomeFeed.random(base, query);
            runOnUiThread(() -> {
                if (isFinishing() || PlayingWatch.front() != this) return; // (late: never over something started meanwhile)
                if (d == null) Toasts.show(this, "RomM didn't pick a game. Try again.", Toasts.WARN);
                else Library.openPage(this, d.game.id);
            });
        });
    }

    private void openConsole(Console c) {
        startActivity(GamesActivity.console(this, c.id, c.slug, c.name, c.count, c.files, c.streamed, lastOn(c.slug),
                tab == 1 ? TABS[1] : TABS[0])); // Back comes back to the tab it was opened from
    }

    /** The game you played last on a console, as far as this screen knows (RomM's played list), or null. */
    private Library.Game lastOn(String slug) {
        if (data == null) return null;
        HomeFeed.PlayedBy pb = data.side == null ? null : data.side.playedBy;
        Library.Game g = pb != null && pb.ok ? pb.last.get(slug) : null;
        if (g != null) return g;
        for (Library.Game p : data.played) if (p.lastPlayed > 0 && slug.equals(p.platform)) return p;
        return null;
    }

    // ---- Collections tab ------------------------------------------------------------------------

    private View collectionsTab(LinearLayout col) {
        View first;
        // Your collections: tall tiles (their own picture, a mosaic of their games, or an icon), then New collection
        LinearLayout s = section(col, 8);
        int smart = 0;
        for (Coll c : data.mine) if (c.smart) smart++;
        String hint = data.mine.isEmpty() ? "make one here" : num(data.mine.size()) + (smart > 0 ? " · " + smart + " smart" : "");
        title(s, tiles.head(Icons.I.BOOKMARKS, Look.LAVENDER, "Your collections", hint));
        HomeTiles.Strip st = strip(s);
        first = null;
        for (final Coll c : data.mine) {
            View t = tiles.collectionHero(c, () -> openColl(c), () -> collMenu(c));
            tiles.add(st, t);
            View f = key(t, "ycol:" + c.query);
            if (first == null) first = f;
        }
        View add = tiles.newCollection(this::newCollection);
        tiles.add(st, add);
        View fa = key(add, "ycol:new");
        if (first == null) first = fa;

        kindRow(col, "franchise", "Franchises", Icons.I.STAR, data.franchises, 4, 200);
        kindRow(col, "mode", "Game modes", Icons.I.PEOPLE, data.modes, 4, 128);
        kindRow(col, "genre", "Genres", Icons.I.SPARKLE, data.genres, 6, 128);

        // More ways to browse: four cards with how many there are and the biggest few
        LinearLayout m = section(col, 20);
        title(m, tiles.head(Icons.I.GRID, Look.LAVENDER, "More ways to browse", null));
        boolean narrow = Look.narrow(this); // upright: two to a line
        LinearLayout cards = tiles.line();
        cards.setClipChildren(false);
        cards.setClipToPadding(false);
        cards.setPadding(ui.px(ui.edge()), ui.px(14), ui.px(ui.edge()), ui.px(14));
        LinearLayout cardLines = new LinearLayout(this);
        cardLines.setOrientation(LinearLayout.VERTICAL);
        cardLines.setClipChildren(false);
        String[][] kinds = {{"collection", "Series"}, {"developer", "Developers"}, {"publisher", "Publishers"}, {"company", "Companies"}};
        Icons.Icon[] icons = {HomeTiles.SERIES, HomeTiles.DEV, HomeTiles.PUB, HomeTiles.COMPANY};
        for (int i = 0; i < kinds.length; i++) {
            final String[] k = kinds[i];
            HomeFeed.Kind info = data.kinds.get(k[0]);
            View c = tiles.browse(icons[i], k[1], info == null ? -1 : info.count, info == null ? null : info.names,
                    () -> startActivity(CollectionsActivity.of(this, k[0], k[1])));
            if (narrow && i > 0 && i % 2 == 0) {
                cardLines.addView(cards, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                cards = tiles.line();
                cards.setClipChildren(false);
                cards.setClipToPadding(false);
                cards.setPadding(ui.px(ui.edge()), ui.px(10), ui.px(ui.edge()), ui.px(14));
            }
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ui.px(128), 1);
            if (narrow ? i % 2 > 0 : i > 0) l.leftMargin = ui.px(24);
            cards.addView(c, l);
            keys.put(c, "br:" + k[0]);
        }
        if (narrow) {
            cardLines.addView(cards, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            m.addView(cardLines, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else m.addView(cards, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        askKinds(data);
        return first;
    }

    /** Franchises, Game modes or Genres: the biggest few, then All N (every one of that kind). */
    private void kindRow(LinearLayout col, final String type, final String name, Icons.Icon icon, List<Coll> items, int max, float allH) {
        if (items.isEmpty()) return;
        Integer total = data.totals.get(type);
        int all = total == null ? items.size() : total;
        LinearLayout s = section(col, 20);
        title(s, tiles.head(icon, Look.LAVENDER, name, num(all)));
        HomeTiles.Strip st = strip(s);
        for (int i = 0; i < Math.min(max, items.size()); i++) {
            final Coll c = items.get(i);
            View t = "franchise".equals(type) ? tiles.franchise(c, () -> openColl(c), () -> collMenu(c))
                    : tiles.kindTile(c, "mode".equals(type), () -> openColl(c), () -> collMenu(c));
            tiles.add(st, t);
            key(t, type + ":" + c.query);
        }
        // every row ends on the same edge with its All tile (the board shows it even when all of them fit)
        View a = tiles.allEnd(num(all), 204, allH, () -> startActivity(CollectionsActivity.of(this, type, name)));
        tiles.add(st, a);
        key(a, type + ":all");
    }

    private void openColl(Coll c) {
        startActivity(GamesActivity.all(this, c.name, LibraryUi.games(c.count), c.query, "name"));
    }

    /** Hold OK on a collection: open it, or a random game from it. */
    private void collMenu(final Coll c) {
        Ui.dialog(this, c.name)
                .setItems(new String[]{"Open", "A random game from it"}, new Icons.Icon[]{Icons.I.BOOKMARKS, Icons.I.DICE}, (d, w) -> {
                    if (w == 0) { openColl(c); return; }
                    if (data == null) return;
                    final String base = data.base;
                    HomeFeed.NOW.execute(() -> {
                        HomeFeed.Detail r = HomeFeed.random(base, c.query);
                        runOnUiThread(() -> {
                            if (isFinishing()) return;
                            if (r == null) Toasts.show(this, "RomM didn't pick a game. Try again.", Toasts.WARN);
                            else Library.openPage(this, r.game.id);
                        });
                    });
                })
                .show();
    }

    /** New collection from the TV: a name, then RomM makes it (empty: add games with Hold OK on any game). */
    private void newCollection() {
        final Store.Server s = store.active();
        if (s == null) return;
        final android.widget.EditText in = Ui.input(this, "Name, like Couch co-op", "");
        LinearLayout box = Ui.dialogBox(this);
        box.addView(in);
        Ui.showForm(Ui.dialog(this, "New collection").setView(box)
                .setPositiveButton("Make it", (d, w) -> {
                    final String name = in.getText().toString().trim();
                    if (name.isEmpty()) { Toasts.show(this, "Give it a name first.", Toasts.WARN); return; }
                    Library.WORK.execute(() -> {
                        String b = Library.base(s);
                        RommApi.Reply r = b == null ? null : HomeFeed.makeCollection(b, name);
                        final boolean ok = r != null && r.ok();
                        final String why = r == null ? "Can't reach your server" : r.code == 409 ? "You already have a collection called " + name
                                : "RomM didn't make it (" + r.code + ")";
                        runOnUiThread(() -> {
                            Toasts.show(this, ok ? "Made " + name + ". " + Device.say(this, "Add games with Hold OK on any game.", "Add games by holding any game.")
                                    : why, ok ? Toasts.OK : Toasts.WARN, 4000);
                            if (ok) refreshSoon();
                        });
                    });
                })
                .setNegativeButton("Cancel", null)); // the keyboard waits for OK on the field
    }

    /** Counts and the biggest few for "More ways to browse" (big lists: asked once, when Collections first opens). */
    private void askKinds(final Data d) {
        if (d.kindsAsked) return;
        d.kindsAsked = true;
        final String base = d.base;
        HomeFeed.POOL.execute(() -> {
            final Map<String, HomeFeed.Kind> got = new HashMap<>();
            for (String k : new String[]{"collection", "developer", "publisher", "company"}) got.put(k, HomeFeed.kind(base, k));
            runOnUiThread(() -> {
                if (isFinishing()) return;
                d.kinds.putAll(got);
                if (data == d && tab == 2) renderLater();
            });
        });
    }

    // ---- data -----------------------------------------------------------------------------------

    private volatile String why = ""; // why the last load gave nothing (for the event log)
    private long loadedAt;
    private int loadedChanges; // Library.collectionChanges() when the shown answer was asked for
    private boolean firstData;

    private void load() {
        if (loading) return;
        loading = true;
        if (data == null) render(false);
        final Store.Server s = store.active();
        Updates.autoCheck(this, () -> { if (!isFinishing()) { int t = Math.max(0, tab); build(); tab = -1; showTab(t); } }); // once a day
        // A load that takes over 10 s: note where every worker is waiting (it showed "Loading" for ever once)
        body.postDelayed(() -> {
            if (!loading || isFinishing() || android.os.SystemClock.elapsedRealtime() - dumpedAt < 600_000 && dumpedAt != 0) return;
            dumpedAt = android.os.SystemClock.elapsedRealtime();
            StringBuilder sb = new StringBuilder("Library: still loading after 10 s.");
            for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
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
        final int changesAsked = Library.collectionChanges(); // what this answer already holds
        Library.WORK.execute(() -> {
            long t0 = System.currentTimeMillis();
            Auth.shareBoth(s); // signed in on one of the server's addresses = signed in on both
            if (System.currentTimeMillis() - t0 > 3000) DebugLog.add(this, DebugLog.EVENT, "Library: sign-in cookies took " + (System.currentTimeMillis() - t0) + " ms");
            Data got = null;
            try { got = fetch(s); }
            catch (Throwable t) { why = t.toString(); } // never leave "loading" set: the screen would wait for ever
            final Data d = got;
            if (d == null && !why.equals(whyLogged)) DebugLog.add(this, DebugLog.NETWORK, "Library: couldn't load (" + why + "); trying again by itself");
            whyLogged = d == null ? why : "";
            if (d != null) retryMs = 8000;
            runOnUiThread(() -> {
                loading = false;
                if (isFinishing()) return;
                if (loadAgain) { // a change was made while this answer was on its way: ask once more after showing it
                    loadAgain = false;
                    body.post(() -> { if (!isFinishing()) { loadedAt = 0; load(); } });
                }
                if (d == null) { if (data == null) render(false); return; }
                Store.Server act = store.active();
                if (act != null && !act.id.equals(d.serverId)) { // an answer from the server that was left meanwhile
                    body.post(() -> { if (!isFinishing() && !loading) { loadedAt = 0; load(); } });
                    return;
                }
                if (d.needsSignIn) { signInNeeded(); return; }
                needSignIn = false;
                for (Library.Game g : d.played) HomeFeed.seen(g); // played again: its billboard facts are read anew
                loadedAt = System.currentTimeMillis();
                loadedChanges = changesAsked;
                boolean had = data != null;
                firstData = !had; // the first answer: start on its main item, not the tab
                if (had && data.serverId != null && data.serverId.equals(d.serverId)) carry(d, data);
                // a refresh while RomM is slow or a query failed: keep showing the rows we had
                if (had && data.serverId != null && data.serverId.equals(d.serverId)) {
                    if (d.rowsLater != null) merge(d, data);
                    else if (!d.missed.isEmpty()) {
                        DebugLog.add(this, DebugLog.NETWORK, "Library: RomM didn't answer for " + d.missed + "; those rows stay as they were");
                        copy(d, data, d.missed);
                        order(d);
                    }
                }
                if (d.rowsLater != null) {
                    final Future<Data> later = d.rowsLater;
                    DebugLog.add(this, DebugLog.EVENT, "Library: shown without the game rows (RomM is slow with them); they follow");
                    Library.SLOW.execute(() -> {
                        Data rows = null;
                        try { rows = later.get(5, java.util.concurrent.TimeUnit.MINUTES); } catch (Exception ignored) { }
                        final Data late = rows;
                        runOnUiThread(() -> {
                            if (late == null || data != d || isFinishing()) return;
                            for (Library.Game g : late.played) HomeFeed.seen(g);
                            merge(d, late);
                            renderLater(); // where you are stays where you are
                        });
                    });
                }
                keptCounts(d);
                data = d;
                // the top bar is built once: the first profile (or someone new signed in) puts their face on it
                if (!face().equals(faceShown)) { int t = Math.max(0, tab); build(); tab = -1; showTab(t); }
                last = d;
                ui.setTogether(d.playing.size());
                if (had) renderLater(); else render(false);
                firstData = false;
                side(d);
                if (!d.playing.isEmpty()) people(d, new ArrayList<>(d.playing));
            });
        });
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
        order(d);
        return true;
    }

    /** What a refresh keeps from the last answer until its own arrives: the side rows, the browse counts, play-time starts. */
    private static void carry(Data d, Data old) {
        if (d.side == null) d.side = old.side;
        if (old.side != null) for (Map.Entry<Integer, HomeFeed.Extra> e : old.side.extras.entrySet()) {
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
        final HomeFeed.Detail keepRandom = d.side == null ? null : d.side.random;
        new Thread(() -> {
            final Side s = new Side();
            Future<List<HomeFeed.Rec>> recs = HomeFeed.POOL.submit(() -> HomeFeed.recommendations(base, 50));
            Future<HomeFeed.Found> ann = HomeFeed.POOL.submit(() -> HomeFeed.anniversaries(base));
            Future<HomeFeed.Detail> rnd = keepRandom != null ? null : HomeFeed.POOL.submit(() -> HomeFeed.random(base, null));
            Future<int[]> stats = HomeFeed.POOL.submit(() -> HomeFeed.stats(base));
            Future<HomeFeed.PlayedBy> pb = HomeFeed.POOL.submit(() -> HomeFeed.playedBy(base));
            try { s.recs.addAll(recs.get(90, java.util.concurrent.TimeUnit.SECONDS)); } catch (Exception ignored) { }
            try {
                HomeFeed.Found f = ann.get(90, java.util.concurrent.TimeUnit.SECONDS);
                s.anniversaries.addAll(f.games);
                s.extras.putAll(f.extras);
            } catch (Exception ignored) { }
            try { s.random = rnd == null ? keepRandom : rnd.get(60, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
            try { s.stats = stats.get(60, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
            try { s.playedBy = pb.get(90, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
            for (HomeFeed.Rec r : s.recs) if (r.extra != null) s.extras.put(r.game.id, r.extra);
            if (s.random != null && s.random.extra != null) s.extras.put(s.random.game.id, s.random.extra);
            runOnUiThread(() -> {
                sideAsking = false;
                if (isFinishing()) return;
                String keep = playedKeyNow(d.serverId, d.profile, Profiles.activeId(this, d.serverId));
                if (s.playedBy != null && s.playedBy.ok && keep != null) { // for the next start's first picture
                    playedPrefs().edit().putString(keep, playedLine(s.playedBy.count)).apply();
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
                    for (Map.Entry<Integer, HomeFeed.Extra> e : s.extras.entrySet()) {
                        HomeFeed.Extra have = t.extras.get(e.getKey());
                        if (have == null) t.extras.put(e.getKey(), e.getValue());
                        else HomeFeed.fill(have, e.getValue());
                    }
                }
                if ((data == d || also) && (tab == 0 || tab == 1) && !loading) renderLater();
            });
        }, "arcade-home-side").start();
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
        Profiles.sync(this, s, base); // whoever RomM says is signed in is this TV's current profile
        // this device's own sign-in follows its web sign-in (approved when it has none, dropped when it is another
        // person's): once per web sign-in per run, nothing asked without one (a TV with a code sign-in only)
        final android.content.Context app = getApplicationContext();
        Library.SLOW.execute(() -> { if (Auth.ensureToken(app, s, base)) Profiles.sync(app, s, base); });
        d.streamed = Library.streamed(base);
        // The game rows (recently played, favorites, new, automatic collections) come from RomM's big games query.
        // Right after a game was played RomM can take minutes over it, and the whole library used to wait
        // ("Loading your library..." for ever). They're asked for on the side: here in time, they're part of this
        // answer; late, the library shows without them and they're filled in when they arrive.
        Future<Data> rows = Library.SLOW.submit(() -> rows(base));

        d.playing.addAll(Presence.everyone(base));
        // consoles: the ones you played (most recent first), then the rest by game count
        JSONArray pa = Library.array(base + "/api/platforms");
        if (pa == null) return null;
        List<Console> all = new ArrayList<>();
        for (int i = 0; i < pa.length(); i++) {
            JSONObject o = pa.optJSONObject(i);
            if (o == null || o.optInt("rom_count") <= 0) continue;
            Console c = new Console();
            c.id = o.optInt("id");
            c.slug = o.optString("slug");
            c.count = c.files = o.optInt("rom_count");
            String n = o.isNull("custom_name") ? "" : o.optString("custom_name", "");
            if (n.isEmpty()) n = o.optString("display_name", o.optString("name", c.slug));
            c.name = n;
            c.streamed = d.streamed.contains(c.slug);
            all.add(c);
        }
        // games, not files (RomM counts each version and disk): kept numbers now, the rest follow on the side.
        // They go to the answer on screen only (main thread): this d is still being filled here, and picks up
        // whatever arrived meanwhile from GameCounts.known when it is put on screen (keptCounts).
        final String sid = s.id;
        GameCounts.fill(this, sid, base, all, got -> {
            if (isFinishing() || data == null || !sid.equals(data.serverId)) return;
            for (Console c : data.byCount) { Integer n = got.get(c.id); if (n != null) c.count = n; }
            renderLater();
        });
        Collections.sort(all, (a, b) -> b.count - a.count);
        d.byCount.addAll(all);
        d.consoles.addAll(all);
        d.profile = Profiles.activeId(this, sid); // after Profiles.sync: who RomM says this library is
        String kept = playedKey(sid, d.profile);
        d.playedKept = kept == null ? null : playedFrom(playedPrefs().getString(kept, null)); // Home's consoles in their order from the start

        // collections: yours (Favorites first: Home's Favorites row is off by default, so this is its way in) + smart,
        // then RomM's automatic ones by type
        JSONArray mine = Library.array(base + "/api/collections");
        if (mine != null) for (int i = 0; i < mine.length(); i++) {
            JSONObject o = mine.optJSONObject(i);
            if (o == null || o.optBoolean("is_virtual")) continue;
            if (o.optBoolean("is_favorite")) Favorites.learn(s, o); // hearts on covers follow this
            Coll c = coll(o, "collection_id=");
            if (c == null) continue;
            if (o.optBoolean("is_favorite")) { c.favorite = true; d.mine.add(0, c); }
            else d.mine.add(c);
        }
        JSONArray smart = Library.array(base + "/api/collections/smart");
        if (smart != null) for (int i = 0; i < smart.length(); i++) {
            Coll c = coll(smart.optJSONObject(i), "smart_collection_id=");
            if (c != null) { c.smart = true; d.mine.add(c); }
        }
        try { merge(d, rows.get(2500, java.util.concurrent.TimeUnit.MILLISECONDS)); }
        catch (java.util.concurrent.TimeoutException slow) { d.rowsLater = rows; }
        catch (Exception failed) { d.missed.addAll(ROWS); }
        return d;
    }

    /** The part of the library that depends on RomM's games query. Blocking; may take long. */
    private static Data rows(String base) {
        long t0 = System.currentTimeMillis();
        Data d = new Data();
        String r = base + "/api/roms?";
        HomeFeed.Page played = HomeFeed.page(r + "last_played=true&order_by=last_played&order_dir=desc&limit=30", d.extras);
        if (!played.ok) d.missed.add("played");
        d.played.addAll(Library.oneEach(played.games));
        for (int i = d.played.size() - 1; i >= 0; i--) if (d.played.get(i).lastPlayed == 0) d.played.remove(i);
        // a RomM that ignored the "played" filter answered with every game: then its total isn't the played count
        d.playedTotal = played.total > 0 && allPlayed(played.games) ? played.total : d.played.size();
        long t1 = System.currentTimeMillis();
        HomeFeed.Page fav = HomeFeed.page(r + "favorite=true&order_by=name&order_dir=asc&limit=20", d.extras);
        if (!fav.ok) d.missed.add("favorites");
        d.favorites.addAll(fav.games);
        d.favTotal = fav.total;
        long t2 = System.currentTimeMillis();
        HomeFeed.Page added = HomeFeed.page(r + "order_by=created_at&order_dir=desc&limit=20&" + Library.GROUPED, d.extras);
        if (!added.ok) d.missed.add("added");
        d.added.addAll(Library.once(added.games));
        d.addedTotal = added.total;
        long t3 = System.currentTimeMillis();
        for (String type : new String[]{"mode", "franchise", "genre"}) {
            int n = virtual(base, type, "mode".equals(type) ? 6 : 12, "mode".equals(type) ? d.modes : "franchise".equals(type) ? d.franchises : d.genres);
            if (n < 0) d.missed.add(type); else d.totals.put(type, n);
        }
        long t4 = System.currentTimeMillis();
        if (t4 - t0 > 4000) android.util.Log.w("ArcadeTV", "Library: RomM was slow with the game rows: played " + (t1 - t0)
                + " ms, favorites " + (t2 - t1) + " ms, new " + (t3 - t2) + " ms, automatic collections " + (t4 - t3) + " ms");
        return d;
    }

    private static boolean allPlayed(List<Library.Game> games) {
        for (Library.Game g : games) if (g.lastPlayed <= 0) return false;
        return true;
    }

    /** The game rows, by name: each is its own RomM query and can fail on its own. */
    static final List<String> ROWS = java.util.Arrays.asList("played", "favorites", "added", "mode", "franchise", "genre");

    /**
     * Puts the game rows into the library's data, and the consoles you played first. A row RomM didn't answer for
     * is left as it is in d (a failed query never empties a row that was showing). Main thread, or before d is shared.
     */
    private static void merge(Data d, Data rows) {
        if (rows == null) return;
        Set<String> got = new HashSet<>(ROWS);
        got.removeAll(rows.missed);
        copy(d, rows, got);
        if (rows != d) {
            d.extras.putAll(rows.extras);
            d.missed.clear();
            d.missed.addAll(rows.missed);
        }
        order(d);
    }

    /** Copies the named game rows from one library's data into another. */
    private static void copy(Data d, Data from, Set<String> which) {
        if (from == d) return;
        if (which.contains("played")) { d.played.clear(); d.played.addAll(from.played); d.playedTotal = from.playedTotal; }
        if (which.contains("favorites")) { d.favorites.clear(); d.favorites.addAll(from.favorites); d.favTotal = from.favTotal; }
        if (which.contains("added")) { d.added.clear(); d.added.addAll(from.added); d.addedTotal = from.addedTotal; }
        if (which.contains("mode")) { d.modes.clear(); d.modes.addAll(from.modes); }
        if (which.contains("franchise")) { d.franchises.clear(); d.franchises.addAll(from.franchises); }
        if (which.contains("genre")) { d.genres.clear(); d.genres.addAll(from.genres); }
        for (String type : new String[]{"mode", "franchise", "genre"}) {
            if (!which.contains(type)) continue;
            Integer n = from.totals.get(type);
            if (n == null) d.totals.remove(type); else d.totals.put(type, n);
        }
        for (Library.Game g : d.played) { HomeFeed.Extra e = from.extras.get(g.id); if (e != null && !d.extras.containsKey(g.id)) d.extras.put(g.id, e); }
        for (Library.Game g : d.favorites) { HomeFeed.Extra e = from.extras.get(g.id); if (e != null && !d.extras.containsKey(g.id)) d.extras.put(g.id, e); }
        for (Library.Game g : d.added) { HomeFeed.Extra e = from.extras.get(g.id); if (e != null && !d.extras.containsKey(g.id)) d.extras.put(g.id, e); }
    }

    /** The consoles you played first, then the rest by size. */
    private static void order(Data d) {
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
        if (a == null) return -1;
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
        c.smart = o.optBoolean("is_smart");
        String own = o.isNull("path_cover_large") ? "" : o.optString("path_cover_large", "");
        if (own.isEmpty() && !o.isNull("path_cover_small")) own = o.optString("path_cover_small", "");
        c.cover = own;
        c.covers.addAll(CollectionsActivity.distinctCovers(o, 4)); // each picture once
        // RomM fills the collection's own picture from its first games when you gave it none: that's the mosaic's job
        if (!c.cover.isEmpty() && c.covers.contains(c.cover)) c.cover = "";
        return c;
    }

    private boolean askedSignIn;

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
        if (!askedSignIn && !Party.in()) { askedSignIn = true; startActivity(new Intent(this, SignInActivity.class)); }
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
        TextView go = ui.button(LibraryUi.PRIMARY, "Sign in", null, LibraryUi.S_64, () -> Party.askFirst(this, "Signing in as someone else", "sign in", () -> startActivity(new Intent(this, SignInActivity.class))));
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
            boolean wasBar = before != null && inBar(before);
            if (moveVertically(k == KeyEvent.KEYCODE_DPAD_DOWN)) return true;
            boolean handled = super.keys(e);
            // Android's own search going up can land on any tab: make it the open one
            View now = getCurrentFocus();
            if (k == KeyEvent.KEYCODE_DPAD_UP && !wasBar && now != null && isTab(now) && now != tabViews[tab]) tabViews[tab].requestFocus();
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
