package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.TextUtils;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Yosemite Arcade's own game page (board "GamePage"): a banner with the box art, the title, facts and scores, Play /
 * Resume (straight in from the newest save state), Trailer, Manual, favorite and a "···" menu; who can join;
 * your save states (start from one), screenshots, "About this game" (description, your own settings saved in
 * RomM, values that open the games sharing them), other versions, and the More rows (Recommended, the franchise,
 * the series, the maker, your collections, one row under another).
 * This class owns the page's data (load, later: what is read and when), its drawing order (render, lower, below),
 * the ··· menu, the trailer, the shared tile pieces and focus; each section is its own class: GameHero, GameStart,
 * GameSaves, GameShots, GameAchievements, GameAbout, GameMore.
 */
public class GameActivity extends TvActivity {
    @Override protected boolean showsLibrary() { return true; } // (a refused sign-in takes it to Home: TvActivity.signInRefused)

    @Override protected boolean ofOneLibrary() { return true; }

    static final String EXTRA_ROM = "rom";
    /** Back from an in-browser game that ran below full speed here (MainActivity): said once, when the game also streams. */
    static final String EXTRA_RAN_SLOW = "ranSlow";
    /** The screen Back goes to, named for the hint ("GameCube", "Search", "Home"; TvActivity.placeName). */
    static final String EXTRA_BACK = "back";

    Store store;
    LibraryUi ui;
    int romId;
    private FrameLayout root;
    private TrailerPlayer trailer; // the trailer pop-up, while it's up
    JSONObject rom;
    String base;
    GameData data;

    // your settings for this game (RomM's rom_user)
    boolean nowPlaying, backlogged, hidden;
    int rating, difficulty, completion;
    String status; // incomplete, finished, completed_100, retired, never_playing or null
    int favoritesId = -1;
    boolean favorite;
    final List<JSONObject> myCollections = new ArrayList<>();
    final List<JSONObject> pickableStates = new ArrayList<>();
    final List<Library.Game> similar = new ArrayList<>();

    // filled in after the page is up (asked again after each load: who plays it now, your play time)
    List<JSONObject> versionDetails;
    LibraryActivity.Playing playing;
    long playedMs = -1; // total play time from RomM's play sessions, -1 unknown
    /** The More rows' answers by filter, kept through a redraw (GameMore). */
    final Map<String, GameData.Shelf> shelves = new HashMap<>();
    private boolean pendingRender; // a reload arrived while the trailer was up: drawn when it closes

    int in; // the focus ring's room around every control

    // the page's sections, each its own class (they read this page's fields and draw into its page)
    final GameHero hero = new GameHero(this);       // the banner
    final GameStart start = new GameStart(this);    // what Play starts, the join line
    final GameSaves saveRows = new GameSaves(this); // save states, in-game saves, Tidy up
    final GameShots shots = new GameShots(this);    // Screenshots and the full-screen viewer
    final GameAchievements achievements = new GameAchievements(this); // RetroAchievements' badges, yours first
    final GameAbout about = new GameAbout(this);    // About this game, your settings, collections, the heart
    final GameMore more = new GameMore(this);       // other versions, the More rows

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        in = ui.inset();
        romId = getIntent().getIntExtra(EXTRA_ROM, 0);
        ranSlow = getIntent().getBooleanExtra(EXTRA_RAN_SLOW, false);
        root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        showWait();
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((o, n) -> follow(n));
        load(true);
    }

    /** On a phone a game's page turns: upright it lays itself out in one narrow column. */
    @Override
    public boolean turns() { return true; }

    @Override
    boolean backFloats() { return true; }

    /** Another game's page opened from here (another version, a game like it): Back · this game's name. */
    @Override
    String placeName() { return rom == null || hero == null ? null : hero.gameName(); }

    /** Upright on a phone the tabs stay under a game's page, the one it was opened from lit. */
    @Override
    int underTab() { return under; }

    private final int under = place;

    /** In the hand the trailer plays full screen, sideways: the page is held so while it is up (TrailerPlayer). */
    @Override
    boolean heldSideways() { return trailer != null && trailer.holdsSideways(); }

    /**
     * The phone turned: the page is drawn again for its new form from what it already holds (render(false): nothing
     * is asked of the server), the same section kept in view. While the trailer plays it waits: the page is drawn
     * when the trailer closes, as a reload is then.
     */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (trailer != null && trailer.showing()) trailer.resized(); // the trailer takes the new size; the video plays on
        if (!newForm || rom == null || scroll == null) return;
        if (trailer != null && trailer.showing()) { pendingRender = true; return; }
        render(false);
    }

    private void showWait() {
        dropTrailer();
        root.removeAllViews();
        scroll = null;
        TextView wait = ui.text("Loading…", 26, LibraryUi.MUTED, false);
        root.addView(wait, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    private boolean loadedOnce;
    private boolean ranSlow; // an in-browser game just ran below full speed here: said once the page knows the game streams

    /** The in-browser game ran below full speed and this game also streams: point at the stream. Nothing to offer otherwise. */
    private void saySlow() {
        if (!ranSlow || data == null) return;
        ranSlow = false;
        if (!streamed()) return;
        Toasts.show(this, Device.hereCap(this) + " ran the game below full speed. Streaming it is smoother.", Toasts.INFO, 7000);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.showConsole = UiPrefs.coverConsole(this);
        SavePictureUpload.listeners.add(savesChanged);
        if (loadedOnce && !left()) load(false); // back from playing: new states, last played (not on another server: closing)
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        ranSlow = intent.getBooleanExtra(EXTRA_RAN_SLOW, false);
        int id = intent.getIntExtra(EXTRA_ROM, 0);
        if (id == romId) saySlow();
        if (id > 0 && id != romId) { // e.g. back from an in-browser game that was started from another game's page
            romId = id;
            refreshing = false; // (a refresh of the game before is nobody's now)
            rom = null;
            data = null;
            versionDetails = null;
            playing = null;
            playedMs = -1;
            saveRows.saveInfo = null;       // the game before's in-game saves and states must not show (or start) on this one
            refreshDraw = null;    // (nor its refresh be drawn)
            pickableStates.clear();
            myCollections.clear();
            pendingRender = false;
            shelves.clear();
            more.reset();
            loadedOnce = false; // onResume comes next: this first load is the only one
            showWait();
            load(true);
        }
    }

    // ---- data ---------------------------------------------------------------------------------------

    /** A refresh is on its way (back from playing, a save filed): the save states on the page may be old ones. */
    boolean refreshing;
    /** A read of the in-game saves is under way (later()); savesAsked numbers them, only the newest counts. */
    private boolean savesReading;
    private int savesAsked;
    /** A refresh's drawing, waiting for the in-game saves read with it (load). */
    private Runnable refreshDraw;
    private boolean refilling;
    /** Where the focus goes at the next redraw when what had it is gone from the page (a key, see name); used once. */
    String focusElse;

    void load(final boolean first) {
        final Store.Server s = store.active();
        final int want = romId;
        if (!first) refreshing = true;
        Work.NET.execute(() -> {
            final GameData d = GameData.load(s, want, first);
            runOnUiThread(() -> {
                if (!alive() || want != romId) return;
                if (!first && rom == null) return; // a refresh that overtook the first load: that one draws the page
                if (d == null) { refreshing = false; if (first) fail(); return; } // (a refresh that got no answer keeps the page, and Resume its named state)
                if (d.gone) { removed(); return; }
                data = d;
                base = d.base;
                rom = d.rom;
                JSONObject u = rom.optJSONObject("rom_user");
                nowPlaying = u != null && u.optBoolean("now_playing");
                backlogged = u != null && u.optBoolean("backlogged");
                hidden = u != null && u.optBoolean("hidden");
                rating = u == null ? 0 : u.optInt("rating");
                difficulty = u == null ? 0 : u.optInt("difficulty");
                completion = u == null ? 0 : u.optInt("completion");
                status = u == null || u.isNull("status") ? null : u.optString("status", null);
                favoritesId = d.favoritesId;
                favorite = d.favorite;
                myCollections.clear();
                myCollections.addAll(d.mine);
                if (d.statesRead || first) { // (a refresh that couldn't read them keeps the ones shown)
                    pickableStates.clear();
                    pickableStates.addAll(d.states);
                }
                refreshing = false;
                if (first) { similar.clear(); similar.addAll(d.similar); }
                loadedOnce = true;
                saySlow();
                if (!first && trailer != null && trailer.showing()) pendingRender = true; // not under a playing trailer
                else if (first) render(true);
                else {
                    // a refresh (back from playing, a tidy-up): by finger drawn once no hand is on the page (Hands),
                    // and once the in-game saves are read again (at most BELOW_SAVES_MS), so it is drawn once, with
                    // them: a section of saves that came in after it would push what is under it down
                    final Runnable draw = () -> afterHandsOff("page", () -> {
                        if (!alive() || want != romId || rom == null) return;
                        if (trailer != null && trailer.showing()) pendingRender = true;
                        else render(false);
                    });
                    if (Device.touch(this) && savesMayShow()) {
                        refreshDraw = draw;
                        root.postDelayed(() -> { if (refreshDraw == draw) { refreshDraw = null; draw.run(); } }, GameData.BELOW_SAVES_MS);
                    } else draw.run();
                }
                later();
            });
        });
    }

    /**
     * After the page is up (and again after each refresh): who plays this game right now, your play time, and
     * (once) the other versions' details. Focus stays where it is while those parts are rebuilt.
     */
    private void later() {
        final String b = base;
        final int want = romId;
        final JSONArray sib = versionDetails == null ? rom.optJSONArray("sibling_roms") : null;
        final boolean st = streamed(), readSaves = savesMayShow();
        final JSONArray us = rom.optJSONArray("user_saves"), ust = rom.optJSONArray("user_states");
        // the in-game saves on their own, first: by finger what comes under them on the page waits for them (lower)
        final int ask = ++savesAsked;
        savesReading = true;
        Work.NET.execute(() -> {
            SaveArchives.Overview read = null;
            try {
                if (readSaves) read = SaveArchives.overview(b, us, ust, GameSaves.READ_SAVES, GameSaves.KEEP_SAVES);
            } catch (RuntimeException e) { // (never a kept place that waits for good)
                DebugLog.add(this, DebugLog.EVENT, "Game page: in-game saves not read: " + e);
            }
            final SaveArchives.Overview so = read;
            runOnUiThread(() -> {
                if (!alive() || want != romId || rom == null || ask != savesAsked) return; // (a newer read is coming)
                saveRows.saveInfo = so;
                saveRows.saveInfoOf = GameSaves.savesKey(us);
                savesReading = false;
                Runnable r = refreshDraw;
                if (r != null) { refreshDraw = null; r.run(); return; } // the refresh waited for them: drawn whole now
                // (by finger once no hand is on the page: the saves come in above Screenshots and More like this)
                afterHandsOff(null, () -> {
                    if (!alive() || want != romId || rom == null) return;
                    keepFocus(() -> { saveRows.fillSaves(); showBelow(); start.playWordsAgain(); });
                });
            });
        });
        Work.NET.execute(() -> {
            final List<JSONObject> v = sib == null ? null : sib.length() == 0 ? new ArrayList<>() : GameData.versions(b, sib, 8);
            final LibraryActivity.Playing p = st ? GameData.playing(b, want) : null;
            final long ms = PlaySessions.ofGame(b, want);
            runOnUiThread(() -> {
                if (!alive() || want != romId || rom == null) return;
                if (v != null) versionDetails = v;
                playing = p;
                playedMs = ms;
                afterHandsOff(null, () -> { // (each in turn: the first one brings the versions)
                    if (!alive() || want != romId || rom == null) return;
                    keepFocus(() -> {
                        if (v != null) more.fillVersions(); // (not yet there while the sections under the saves wait: versions() uses them)
                        start.fillJoin();
                        about.fillPlayed();
                    });
                });
            });
        });
    }

    /** RomM keeps stream saves of this game for you, so the page may show "Your in-game saves" once they are read. */
    private boolean savesMayShow() {
        JSONArray us = rom.optJSONArray("user_saves");
        return streamed() && us != null && us.length() > 0;
    }

    /**
     * Rebuilds part of the page; whatever had focus there gets it back (by its key), and the page doesn't jump. By
     * finger nothing has focus: the section nearest the top stays where it is (scrolled down: what you look at).
     */
    void keepFocus(Runnable rebuild) {
        View f = getCurrentFocus();
        String key = f == null ? null : keyOf.get(f);
        int rowX = rowX(f);
        Look.Anchor at = Device.touch(this) && f == null && scroll != null && scroll.getScrollY() > 0 ? Look.anchor(scroll) : null;
        refilling = true;
        try { rebuild.run(); } finally { refilling = false; }
        Look.restore(scroll, at);
        if (f == null || (f.isAttachedToWindow() && f.isShown() && f.isFocused())) return;
        View again = key == null ? null : byKey.get(key);
        if (again != null && again.isShown()) { again.requestFocus(); keepRowPlace(again, rowX); }
    }

    /** How far the sideways row v sits in is scrolled; -1: v is in none. */
    private static int rowX(View v) {
        HorizontalScrollView hs = rowOf(v);
        return hs == null ? -1 : hs.getScrollX();
    }

    private static HorizontalScrollView rowOf(View v) {
        for (android.view.ViewParent p = v == null ? null : v.getParent(); p instanceof View; p = p.getParent())
            if (p instanceof HorizontalScrollView) return (HorizontalScrollView) p;
        return null;
    }

    /**
     * v takes the focus of an item in a row that was drawn again (a refresh, back from a grid): once laid out, its row
     * is scrolled where the old one was, and v kept in view. The focus came before the layout, so follow() couldn't:
     * until 2026-12-13 the row came back at its start, the focused item (an All tile) off the screen.
     */
    private void keepRowPlace(final View v, final int x) {
        final HorizontalScrollView hs = rowOf(v);
        if (hs == null || x < 0) return;
        hs.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                hs.getViewTreeObserver().removeOnPreDrawListener(this);
                hs.scrollTo(x, 0);
                if (v.isFocused()) Look.scrollIntoView(hs, v);
                return true;
            }
        });
    }

    /**
     * The first load got no answer: why, in the words every screen uses (Reach: this device offline, or the server
     * not answering), and Try again (review L7: one sentence for every failure, no way to try again but leaving).
     * A refused sign-in is not this: Auth.REFUSED takes the player to signing in again.
     */
    private void fail() {
        dropTrailer();
        root.removeAllViews();
        scroll = null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(ui.text(Reach.heading(this), 34, Look.TEXT, 700));
        TextView t = ui.text(Reach.message(this), 21, Look.MUTED, 400);
        t.setGravity(Gravity.CENTER);
        t.setMaxWidth(ui.px(1000));
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(14);
        box.addView(t, tl);
        TextView again = ui.button(LibraryUi.PRIMARY, "Try again", null, LibraryUi.S_64, () -> { notice("Loading…"); load(true); });
        LinearLayout.LayoutParams al = LibraryUi.wrap();
        al.topMargin = ui.px(30);
        box.addView(again, al);
        root.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        again.requestFocus();
    }

    /** RomM has no such game any more (deleted while its page was open, or before): the page goes, Play with it. */
    private void removed() {
        rom = null;
        data = null;
        refreshDraw = null;
        pendingRender = false;
        loadedOnce = false; // (nothing to read again when it comes back to the front)
        notice("This game was removed from your server.");
    }

    /** The page gives way to one line in its middle. */
    private void notice(String words) {
        dropTrailer();
        root.removeAllViews();
        scroll = null;
        TextView t = ui.text(words, 26, LibraryUi.MUTED, false);
        root.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    // ---- what plays where ---------------------------------------------------------------------------

    String slug() { return rom.optString("platform_slug"); }

    /** How it plays: the server's stream list, or the game's own stream config when that says streamed. */
    private How how() { return Library.how(slug(), data != null && data.streamed); }

    boolean streamed() { return how() == How.STREAMED; }

    boolean onTv() { return Library.worksOnThisTv(slug()); }

    private String emulatorName() {
        String emu = Library.emulator(slug());
        if (emu.isEmpty() && data != null) emu = data.emulatorLabel;
        return emu;
    }

    String howLine() {
        String emu = emulatorName();
        if (streamed() && onTv()) return "Streams from " + Store.Server.inSentence(store.active()) + (emu.isEmpty() ? "" : " (" + emu + ")")
                + ": best picture and sound. It can also run right here on " + Device.here(this) + ".";
        if (streamed()) return "Streams from " + Store.Server.inSentence(store.active()) + ": " + (emu.isEmpty() ? "your server" : emu)
                + " runs it there, picture and sound come to " + Device.here(this)
                + (Device.tv(this) ? ", your controller goes back." : ", your controls go back.");
        if (onTv()) return "Plays on " + Device.here(this) + ": the game runs right here in RomM's browser player, nothing is streamed.";
        String server = Store.Server.inSentence(store.active());
        String hint = Library.streamsNothing() ? How.noStreamsHint(server) : "";
        if (Library.playsOnTv(slug())) return "This console is too big for " + Device.here(this) + "'s browser, and your server doesn't stream it." + hint;
        return (Device.tv(this) ? "This console doesn't play on a TV yet:" : "This console doesn't play here yet:")
                + " your server doesn't stream it and there's no browser player for it." + hint;
    }

    // ---- page ---------------------------------------------------------------------------------------

    View firstFocus;
    private ScrollView scroll;
    LinearLayout page;

    ScrollView scroll() { return scroll; }
    private final Map<View, String> keyOf = new WeakHashMap<>();
    final Map<String, View> byKey = new HashMap<>();
    private final Map<View, View> rowMemory = new WeakHashMap<>();

    void name(View v, String key) {
        keyOf.put(v, key);
        byKey.put(key, v);
    }

    /**
     * A favourite changed from a cover (Favorites.set), maybe while this game's page is in front: an undo taken from a
     * note that followed you here. The page's heart is its own copy (read at load), so it is told. Main thread.
     */
    static void favoriteChanged(int romId, boolean on) {
        TvActivity f = TvActivity.front();
        if (!(f instanceof GameActivity) || !Ui.alive(f)) return;
        GameActivity a = (GameActivity) f;
        if (a.romId != romId || a.favorite == on) return;
        a.favorite = on;
        if (a.rom == null || a.scroll == null) return; // (still loading: drawn with it)
        if (a.trailer != null && a.trailer.showing()) { a.pendingRender = true; return; } // (as a turn: drawn when it closes)
        a.render(false);
    }

    void render(boolean first) {
        int scrollY = scroll == null ? 0 : scroll.getScrollY();
        // by finger nothing has focus to follow: the section nearest the top stays there (a turn changes the page's height)
        Look.Anchor at = Device.touch(this) ? Look.anchor(scroll) : null;
        View had = getCurrentFocus();
        String hadKey = had == null ? null : keyOf.get(had);
        int rowX = rowX(had);
        pendingRender = false;
        dropTrailer();
        root.removeAllViews();
        byKey.clear();
        rowMemory.clear();
        scroll = new ScrollView(this) {
            // the page scrolls by itself (follow): keeps the focused section between Look.SCROLL_TOP and SCROLL_BOTTOM px, eased
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setFillViewport(true);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> more.check()); // a More row coming into view asks for the next
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.setClipToPadding(false);
        page.setPadding(0, 0, 0, ui.px(60));
        scroll.addView(page);
        String back = getIntent().getStringExtra(EXTRA_BACK); // the screen it was opened from, by name
        ui.mountHints(root, scroll, "OK", "Choose", "Hold OK", "More", "Back", back != null ? back : "Where you came from");

        page.addView(hero.build());
        if (first) {
            // the page opens on its banner; the sections below are built once the first frame is up
            final ScrollView mine = scroll;
            page.post(() -> { if (scroll == mine && alive()) lower(true); });
        } else lower(false);

        if (first || hadKey == null) {
            if (firstFocus != null) firstFocus.requestFocus();
        } else {
            View again = byKey.get(hadKey);
            // what had the focus is gone from the page (a save state just deleted): its neighbour, not Play / Resume
            if ((again == null || !again.isShown()) && focusElse != null) again = byKey.get(focusElse);
            if (again != null && again.isShown()) { again.requestFocus(); keepRowPlace(again, rowX); }
            else if (firstFocus != null) firstFocus.requestFocus();
        }
        focusElse = null;
        if (first) return;
        if (at != null) Look.restore(scroll, at);
        else scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    /** opening: the page's first drawing (else a refresh or a turn drawing it again). */
    private void lower(boolean opening) {
        saveRows.states();
        saveRows.savesHolder = new LinearLayout(this);
        saveRows.savesHolder.setOrientation(LinearLayout.VERTICAL);
        saveRows.savesHolder.setClipChildren(false);
        saveRows.savesHolder.setClipToPadding(false);
        page.addView(saveRows.savesHolder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        saveRows.fillSaves();
        // by finger, while the in-game saves are still being read the sections under them wait (GameData.belowSavesWait):
        // Screenshots drawn first would be pushed down by the saves, and a tap meant for it land on a save
        belowHeld = GameData.belowSavesWait(Device.touch(this), savesSettled(), savesMayShow());
        if (!belowHeld) { below(); return; }
        if (!opening) { // drawn again (a turn, a refresh that waited too long): the saves' place is kept instead
            belowHeld = false;
            saveRows.keepSavesPlace();
            below();
            return;
        }
        more.versionsItems = null; // (fillVersions waits for versions())
        final LinearLayout mine = page;
        // a slow read: the saves' place is kept (keepSavesPlace) and the rest shows under it, never pushed down later;
        // read but held for a finger: the saves go in first (all of it at the page's end, so nothing moves)
        page.postDelayed(() -> {
            if (page != mine || !alive() || !belowHeld) return;
            keepFocus(() -> {
                if (savesReading) saveRows.keepSavesPlace(); else saveRows.fillSaves();
                showBelow();
            });
        }, GameData.BELOW_SAVES_MS);
    }

    /** Is what the page shows for the in-game saves final (GameData.savesSettled)? */
    private boolean savesSettled() {
        return GameData.savesSettled(saveRows.saveInfo != null, savesReading, saveRows.savesHolder != null && saveRows.savesHolder.getChildCount() > 0);
    }

    /** True while the sections under the in-game saves wait for them (by finger, lower). */
    private boolean belowHeld;

    /** Screenshots, Achievements, About this game, other versions and More like this: everything under the in-game saves. */
    private void below() {
        shots.add();
        achievements.add();
        about.add();
        more.versions();
        more.moreFrom();
    }

    /** The in-game saves are in (or took too long): the sections under them, once, added at the page's end. */
    private void showBelow() {
        if (!belowHeld || page == null) return;
        belowHeld = false;
        below();
    }

    // ---- the ··· menu ---------------------------------------------------------------------------------

    /** Hold OK (or X on a controller) on anything in the banner or a section: the ··· menu. */
    void holdForMore(View v) {
        v.setOnLongClickListener(x -> { openMore(); return true; });
    }

    void openMore() { openMore(null); }

    /** held: the save state whose tile was held (null from anything else); its Delete comes first. */
    void openMore(final JSONObject held) {
        if (rom == null || !alive()) return;
        final List<String> labels = new ArrayList<>();
        final List<Icons.Icon> icons = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        final List<Runnable> runs = new ArrayList<>();
        boolean st = streamed(), tv = onTv();
        final Library.Game asGame = Library.Game.from(rom);
        if (held != null) {
            labels.add("Delete this save state"); icons.add(Icons.I.CLOSE); notes.add(GameFacts.friendly(GameData.when(held), true));
            runs.add(() -> saveRows.deleteState(held));
        }
        if (Party.canStartNow(asGame)) {
            labels.add("Start for the party now"); icons.add(Icons.I.PEOPLE); notes.add(Party.startNote());
            runs.add(() -> Party.startNow(this, asGame));
        }
        String party = Party.libraryLabel(asGame);
        if (party != null) {
            labels.add(party); icons.add(Icons.I.SPARKLE); notes.add(Party.hosting ? "start it later from the party" : Party.host + " picks");
            runs.add(() -> { Party.fromLibrary(this, asGame); partyDone(); });
        }
        if (st) {
            // only with something to pick (a save state, an in-game save): with none the start screen has no choice
            // to offer and the game would start at once, as Play does
            JSONArray saves = rom.optJSONArray("user_saves");
            if (GameData.resumes(!pickableStates.isEmpty(), SaveArchives.anyChangedBare(saves),
                    SaveArchives.anyArchive(saves) || SaveArchives.anyBare(saves), saveRows.saveInfo)) {
                labels.add("Pick a save or start fresh"); icons.add(Icons.I.LOAD); // one line in the 560 card
                notes.add(pickableStates.isEmpty() ? null : pickableStates.size() + (pickableStates.size() == 1 ? " save state" : " save states"));
                runs.add(() -> Library.pickStream(this, store, romId));
            }
            // (no "Start fresh" row of its own: the start screen above offers it)
            final List<JSONObject> discs = GameData.discs(rom);
            if (discs.size() > 1 && Discs.startsOnAnyDisc(slug())) {
                labels.add("Start on another disc"); icons.add(Icons.I.DISC); notes.add(discs.size() + " discs");
                runs.add(() -> pickDisc(discs));
            }
        }
        if (st && tv) {
            labels.add("Play on " + Device.here(this) + " instead"); icons.add(Icons.here(this)); notes.add("nothing streamed"); // one line in the 560 card
            runs.add(() -> Library.playOnTv(this, romId));
        }
        final JSONArray sib = rom.optJSONArray("sibling_roms");
        if (sib != null && sib.length() > 0 && GameData.discs(rom).size() <= 1) {
            labels.add("Other versions"); icons.add(Icons.I.DISC); notes.add((sib.length() + 1) + " of this game");
            runs.add(more::pickVersion);
        }
        labels.add("Add to a collection…"); icons.add(Icons.I.BOOKMARKS);
        int n = about.inCollections();
        notes.add(n == 0 ? null : "in " + n + " of yours");
        runs.add(about::pickCollections);
        labels.add(hidden ? "Show this game again" : "Hide this game"); icons.add(Icons.I.LOCK); notes.add(null);
        runs.add(this::hideOrShow);
        labels.add("Open in RomM"); icons.add(Icons.I.WEB); notes.add("RomM's own page for this game");
        runs.add(() -> Library.openRoute(this, "/rom/" + romId));
        Dlg.Builder b = Ui.dialog(this, hero.gameName())
                .setItems(labels.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> runs.get(w).run())
                .setItemNotes(notes.toArray(new String[0]));
        if (!hidden) b.setDangerItem(labels.indexOf("Hide this game"));
        b.setDangerItem(labels.indexOf("Delete this save state"));
        b.show();
    }

    /** "Start on another disc": the game's discs in order; OK starts the stream on that one, without a save state. */
    private void pickDisc(final List<JSONObject> discs) {
        String folder = RommApi.str(rom, "fs_name");
        String[] labels = new String[discs.size()], notes = new String[discs.size()];
        Icons.Icon[] icons = new Icons.Icon[discs.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = "Disc " + (i + 1);
            notes[i] = Discs.tail(RommApi.str(discs.get(i), "file_name"), folder);
            icons[i] = Icons.I.DISC;
        }
        Ui.dialog(this, "Start on which disc?")
                .setMessage("The game starts on that disc, not from a save state.")
                .setItems(labels, icons, (d, w) -> Library.playStreamDisc(this, store, romId, discs.get(w).optInt("id")))
                .setItemNotes(notes)
                .show();
    }

    /** Suggested / put up next: the banner's party button has done its job and goes (focus back on Play). */
    void partyDone() {
        View b = byKey.get("party");
        if (b == null) return;
        boolean had = b.hasFocus();
        b.setVisibility(View.GONE);
        View play = byKey.get("play");
        if (had && play != null) play.requestFocus();
    }

    private void hideOrShow() {
        if (hidden) {
            hidden = false;
            about.saveProps("Shown again in your library");
            return;
        }
        Dlg.confirm(this, "Hide " + hero.gameName() + "?",
                "It leaves your library lists in RomM, on every device. This page's ··· menu shows it again.",
                "Cancel", "Hide", true, () -> {
                    hidden = true;
                    about.saveProps("Hidden from your library lists");
                });
    }

    // ---- trailer, manual ------------------------------------------------------------------------------

    boolean hasManual() {
        String manual = rom.isNull("path_manual") ? "" : rom.optString("path_manual", "");
        return rom.optBoolean("has_manual") && !manual.isEmpty();
    }

    void openTrailer() {
        String video = rom.isNull("youtube_video_id") ? "" : rom.optString("youtube_video_id", "");
        if (video.isEmpty() || (trailer != null && trailer.showing())) return; // one at a time: a second would play on unseen
        final TrailerPlayer tp = new TrailerPlayer(this, root, video, hero.gameName());
        tp.setOnClose(() -> {
            if (trailer != tp) return; // dropped by the page itself (it's being rebuilt)
            trailer = null;
            if (pendingRender && rom != null && alive()) render(false); // a reload that came in while it played
        });
        trailer = tp;
        tp.show();
    }

    /** Closes the trailer without anything following (the page is being rebuilt or left). */
    private void dropTrailer() {
        TrailerPlayer t = trailer;
        trailer = null;
        if (t != null) t.close();
    }

    void openManual() {
        String manual = RommApi.str(rom, "path_manual");
        startActivity(new Intent(this, ManualActivity.class)
                .putExtra(ManualActivity.EXTRA_URL, base + ImageCache.RESOURCES + manual.replaceFirst("^/?(assets/romm/resources/)?", ""))
                .putExtra(ManualActivity.EXTRA_TITLE, hero.gameName()));
    }

    // ---- shared pieces --------------------------------------------------------------------------------

    /** A section: a coloured icon tile, the title (30/700) and a hint, 96 from the sides. row: a sideways row follows. */
    LinearLayout section(Icons.Icon icon, int color, String title, String hint, boolean row) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setClipChildren(false);
        sec.setClipToPadding(false);
        sec.setTag(row ? "row" : "section");
        if (Device.touch(this)) Look.mark(sec, title); // a place a turn comes back to
        boolean narrow = Look.narrow(this);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(ui.px(ui.edge()), 0, ui.px(ui.edge()), 0);
        head.addView(iconTile(icon, color));
        TextView t = ui.text(title, 30, LibraryUi.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(16);
        head.addView(t, tl);
        if (hint != null && !narrow) {
            TextView h = ui.text(hint, 19, LibraryUi.DIM, 400);
            h.setSingleLine(true);
            LinearLayout.LayoutParams hl = LibraryUi.wrap();
            hl.leftMargin = ui.px(18);
            head.addView(h, hl);
        }
        sec.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(46)));
        if (hint != null && narrow) { // upright: the hint on its own line under the title, wrapping
            TextView h = ui.text(hint, 19, LibraryUi.DIM, 400);
            h.setMaxLines(2);
            h.setEllipsize(TextUtils.TruncateAt.END);
            h.setPadding(ui.px(ui.edge()), ui.px(8), ui.px(ui.edge()), 0);
            sec.addView(h, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = sectionGap();
        sec.setLayoutParams(sl);
        return sec;
    }

    /** Space above a section: the board's blocks leave ~10 under the banner and ~30 between rows. */
    int sectionGap() {
        return ui.px(page.getChildCount() <= 1 ? 10 : 30);
    }

    /** A section's icon tile: the same 44 / 24 tinted square as Home's and the library's rows. */
    View iconTile(Icons.Icon icon, int color) {
        return ui.iconTile(icon, color, 44, 24, 14, Look.tint(color));
    }

    /** The sideways row under a section's head (items laid out with the ring's room; scrolls to the screen's edges). */
    LinearLayout strip(LinearLayout sec) {
        HorizontalScrollView hs = new HorizontalScrollView(this) {
            // follow() scrolls the row (eased, 96 from the screen's edges); the view's own scroll would race it and
            // leave the last item at the very edge, its ring cut
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; }
        };
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        hs.setFadingEdgeLength(0);
        hs.setPadding(ui.px(ui.edge()) - in, 0, ui.px(ui.edge()) - in, 0);
        LinearLayout items = new LinearLayout(this);
        items.setClipChildren(false);
        items.setClipToPadding(false);
        hs.addView(items);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(16) - in;
        sec.addView(hs, l);
        return items;
    }

    /** gap: the visible gap between items (design px). */
    void add(LinearLayout items, View v, float gap) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p
                : p != null ? new LinearLayout.LayoutParams(p.width, p.height) : LibraryUi.wrap();
        l.leftMargin = items.getChildCount() == 0 ? 0 : ui.px(gap) - 2 * in;
        items.addView(v, l);
    }

    /** A picture tile with the ring's room around it (save states, screenshots). */
    FrameLayout picture(float w, float h, String path) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Look.control(this, ui.round(LibraryUi.CHIP, 14), 14));
        Look.noShadow(box);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(ui.outline(14));
        if (path != null && !path.isEmpty()) Library.picture(this, iv, path, ui.px(w), ui.px(h));
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(ui.px(w), ui.px(h));
        il.setMargins(in, in, in, in);
        box.addView(iv, il);
        ui.lift(box);
        box.setLayoutParams(new LinearLayout.LayoutParams(ui.px(w) + 2 * in, ui.px(h) + 2 * in));
        return box;
    }

    /** "Newest" / "Now": an info tag in a tile's top left corner, neutral (green is for things you act on). */
    void tag(FrameLayout box, String s) {
        TextView t = ui.infoTag(s);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(ui.badgeH()), Gravity.TOP | Gravity.START);
        l.setMargins(in + ui.px(10), in + ui.px(10), 0, 0);
        box.addView(t, l);
    }

    /** A tile with two lines under it: covers 20/500 and 18 (10 and 4 apart), save states 19/500 and 17 (10 and 3). */
    LinearLayout tile(View box, String first, String second, float w, boolean cover) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.addView(box);
        boolean hasFirst = first != null && !first.isEmpty();
        if (hasFirst) {
            TextView a = ui.text(first, cover ? 20 : 19, LibraryUi.TEXT, 500);
            a.setSingleLine(true);
            a.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ui.px(w), ViewGroup.LayoutParams.WRAP_CONTENT);
            al.leftMargin = in;
            al.topMargin = ui.px(10) - in;
            col.addView(a, al);
        }
        if (second != null && !second.isEmpty()) {
            TextView b = ui.text(second, cover ? 18 : 17, LibraryUi.MUTED, 400);
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ui.px(w), ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.leftMargin = in;
            bl.topMargin = hasFirst ? ui.px(cover ? 4 : 3) : ui.px(10) - in;
            col.addView(b, bl);
        }
        col.setLayoutParams(new LinearLayout.LayoutParams(ui.px(w) + 2 * in, ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    /**
     * A game's cover (194 x 272, the ring's room around it) with RomM's marks on it and two lines under it.
     * Hold OK: the quick menu; the quick button (Y on a controller): favourite. quickMenu false: hold OK opens this
     * page's ··· menu.
     */
    View gameCover(final Library.Game g, String first, String second, String tagText, Runnable open,
                           boolean quickMenu, String row) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Look.control(this, ui.round(LibraryUi.CHIP, 14), 14));
        Look.noShadow(box);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(ui.outline(14));
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(ui.px(194), ui.px(272));
        il.setMargins(in, in, in, in);
        box.addView(iv, il);
        FrameLayout marks = new FrameLayout(this);
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(ui.px(194), ui.px(272));
        ml.setMargins(in, in, in, in);
        box.addView(marks, ml);
        String m = g.marks;
        g.marks = ""; // shown under the cover here, as on the board
        CoverMarks.badges(ui, marks, g);
        g.marks = m;
        if (tagText != null) tag(box, tagText);
        ui.clickable(box, open);
        if (quickMenu) box.setOnLongClickListener(x -> { QuickActions.show(this, store, g, null, marks); return true; });
        else holdForMore(box);
        box.setTag((Runnable) () -> Favorites.toggle(this, store, g, marks)); // the quick button: favorite
        Favorites.mark(marks, Favorites.is(g));
        ui.lift(box);
        name(box, row + ":game" + g.id); // the row in the key: the same game can sit in two rows
        box.setLayoutParams(new LinearLayout.LayoutParams(ui.px(194) + 2 * in, ui.px(272) + 2 * in));
        View whole = tile(box, first, second, 194, true);
        Covers.into(this, iv, g, whole, ui.px(194), ui.px(272), in);
        return whole;
    }

    static List<String> one(String s) {
        List<String> l = new ArrayList<>();
        l.add(s);
        return l;
    }

    // ---- focus and keys ---------------------------------------------------------------------------------

    @Override
    protected void onPause() {
        if (trailer != null) trailer.close(); // no trailer sound behind a game or the TV's home (a waiting reload follows)
        SavePictureUpload.listeners.remove(savesChanged);
        super.onPause();
    }

    /**
     * This game's saves on RomM changed after a game you hosted ended (RomM filed its in-game save and save state a few
     * seconds after you came back here, or the save got the game's last picture): the page reads them again.
     */
    private final SavePictureUpload.Listener savesChanged = id -> runOnUiThread(() -> {
        if (id == romId && loadedOnce && alive()) load(false);
    });

    /** Scrolls the page to v, as a focus move would (a row that changed shape under the focus: GameMore). */
    void reveal(View v) { follow(v); }

    /** Keeps what has focus in view: the banner scrolls the page to the top, a section shows whole when it fits. */
    private void follow(View n) {
        if (refilling || scroll == null || n == null || !isInside(n, scroll)) return;
        View sec = sectionOf(n);
        if (sec != null && "row".equals(sec.getTag())) rowMemory.put(sec, n);
        for (android.view.ViewParent p = n.getParent(); p instanceof View && p != page; p = p.getParent())
            if (p instanceof HorizontalScrollView) { Look.scrollIntoView((View) p, n); break; } // 96 from the screen's edges
        if (sec == null || "hero".equals(sec.getTag())) {
            if (scroll.getScrollY() != 0) android.animation.ObjectAnimator.ofInt(scroll, "scrollY", 0).setDuration(180).start();
            return;
        }
        Look.scrollIntoView(scroll, sec.getHeight() <= ui.px(760) ? sec : n);
    }

    /** The page section a view is in (the banner, a row, About). */
    private View sectionOf(View v) {
        View last = null;
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (p == page) return last;
            last = (View) p;
        }
        return null;
    }

    @Override
    protected boolean keys(KeyEvent e) {
        if (trailer != null && trailer.showing() && trailer.onKey(e)) return true;
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f != null && f.getTag() instanceof Runnable) ((Runnable) f.getTag()).run();
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_X) { // a controller's "hold OK"
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f != null && f.isLongClickable()) f.performLongClick(); else openMore();
            }
            return true;
        }
        if ((k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_UP) && scroll != null) {
            View f = getCurrentFocus();
            if (f != null && isInside(f, scroll)) {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
                step(f, k == KeyEvent.KEYCODE_DPAD_DOWN);
                return true; // nothing further that way: stay (Android's own search would jump sideways)
            }
        }
        if ((k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) && scroll != null) {
            View f = getCurrentFocus();
            if (f != null && isInside(f, scroll) && e.getAction() == KeyEvent.ACTION_DOWN) {
                // at the end of a row, stay: Android's search would jump diagonally into another section
                View next = f.focusSearch(k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT);
                if (next == null || sectionOf(next) != sectionOf(f)) return true;
            }
        }
        return super.keys(e);
    }

    /** stepRow, but a sideways row is entered on the item you last left it on. */
    private void step(View from, boolean down) {
        View to = stepTarget(page, from, down);
        if (to == null) return;
        View sec = sectionOf(to);
        View back = sec == null ? null : rowMemory.get(sec);
        if (back != null && back != to && back.isShown() && sectionOf(from) != sec && isInside(back, sec)) to = back;
        else if (back == null && sectionOf(from) != sec) to = firstInRow(to);
        to.requestFocus();
    }

    /**
     * A sideways row entered for the first time starts on its first item, not on the one that happens to lie under
     * where you came from: under the Others can join switch that was the second save state, the older one, and OK
     * starts the game from it.
     */
    private static View firstInRow(View to) {
        for (android.view.ViewParent p = to.getParent(); p instanceof View; p = p.getParent()) {
            if (!(p instanceof HorizontalScrollView)) continue;
            for (View v : ((View) p).getFocusables(View.FOCUS_RIGHT)) if (v != p && v.isShown()) return v;
            break;
        }
        return to;
    }

    private static boolean isInside(View v, View group) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == group) return true;
        return false;
    }

    static View stepTarget(ViewGroup content, View from, boolean down) {
        Rect a = new Rect(), r = new Rect();
        from.getDrawingRect(a);
        content.offsetDescendantRectToMyCoords(from, a);
        ArrayList<View> all = content.getFocusables(View.FOCUS_DOWN);
        ArrayList<View> near = new ArrayList<>();
        ArrayList<Rect> rects = new ArrayList<>();
        int min = Integer.MAX_VALUE;
        for (View v : all) {
            if (v == from || !v.isShown() || v instanceof ScrollView || v instanceof HorizontalScrollView) continue;
            v.getDrawingRect(r);
            try { content.offsetDescendantRectToMyCoords(v, r); } catch (IllegalArgumentException gone) { continue; }
            if (down ? r.centerY() <= a.bottom : r.centerY() >= a.top) continue; // the same row, or the other way
            int dy = Math.max(0, down ? r.top - a.bottom : a.top - r.bottom);
            near.add(v);
            rects.add(new Rect(r));
            if (dy < min) min = dy;
        }
        int tol = Math.max(8, content.getWidth() / 40); // tops in one row differ a little (a cover next to chips)
        View best = null;
        long bestDx = Long.MAX_VALUE;
        for (int i = 0; i < near.size(); i++) {
            Rect q = rects.get(i);
            int dy = Math.max(0, down ? q.top - a.bottom : a.top - q.bottom);
            if (dy > min + tol) continue;
            long gap = q.left > a.right ? q.left - a.right : a.left > q.right ? a.left - q.right : 0;
            long dx = gap * 10000L + Math.abs(q.centerX() - a.centerX());
            if (dx < bestDx) { bestDx = dx; best = near.get(i); }
        }
        return best;
    }
}
