package com.yosemite.arcade;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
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
import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Yosemite Arcade's own game page (board "GamePage"): a banner with the box art, the title, facts and scores, Play /
 * Resume (straight in from the newest save state), Trailer, Manual, favorite and a "···" menu; who can join;
 * your save states (start from one), screenshots, "About this game" (description, your own settings saved in
 * RomM, values that open the games sharing them), other versions, and "More from" (similar games, the franchise,
 * the maker, your collection).
 */
public class GameActivity extends TvActivity {

    static final String EXTRA_ROM = "rom";

    private Store store;
    private LibraryUi ui;
    private int romId;
    private FrameLayout root;
    private TrailerPlayer trailer; // the trailer pop-up, while it's up
    private JSONObject rom;
    private String base;
    private GameData data;

    // your settings for this game (RomM's rom_user)
    private boolean nowPlaying, backlogged, hidden;
    private int rating, difficulty, completion;
    private String status; // incomplete, finished, completed_100, retired, never_playing or null
    private int favoritesId = -1;
    private boolean favorite;
    private final List<JSONObject> myCollections = new ArrayList<>();
    private final List<JSONObject> pickableStates = new ArrayList<>();
    private final List<Library.Game> similar = new ArrayList<>();

    // filled in after the page is up (asked again after each load: who plays it now, your play time)
    private List<JSONObject> versionDetails;
    private LibraryActivity.Playing playing;
    private long playedMs = -1; // total play time from RomM's play sessions, -1 unknown
    private final Map<String, GameData.Shelf> shelves = new HashMap<>();
    private int moreTab;
    private boolean pendingRender; // a reload arrived while the trailer was up: drawn when it closes

    private int in; // the focus ring's room around every control

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        in = ui.inset();
        romId = getIntent().getIntExtra(EXTRA_ROM, 0);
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

    @Override
    protected void onResume() {
        super.onResume();
        ui.showConsole = UiPrefs.coverConsole(this);
        SavePictureUpload.listener = savesChanged;
        if (loadedOnce) load(false); // back from playing: new states, last played
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        int id = intent.getIntExtra(EXTRA_ROM, 0);
        if (id > 0 && id != romId) { // e.g. back from an in-browser game that was started from another game's page
            romId = id;
            rom = null;
            data = null;
            versionDetails = null;
            playing = null;
            playedMs = -1;
            saveInfo = null;       // the game before's in-game saves and states must not show (or start) on this one
            refreshDraw = null;    // (nor its refresh be drawn)
            pickableStates.clear();
            myCollections.clear();
            pendingRender = false;
            shelves.clear();
            moreTab = 0;
            loadedOnce = false; // onResume comes next: this first load is the only one
            showWait();
            load(true);
        }
    }

    // ---- data ---------------------------------------------------------------------------------------

    /** A refresh is on its way (back from playing, a save filed): the save states on the page may be old ones. */
    private boolean refreshing;

    private void load(final boolean first) {
        final Store.Server s = store.active();
        final int want = romId;
        if (!first) refreshing = true;
        Library.WORK.execute(() -> {
            final GameData d = GameData.load(s, want, first);
            runOnUiThread(() -> {
                if (isFinishing() || want != romId) return;
                if (!first && rom == null) return; // a refresh that overtook the first load: that one draws the page
                if (d == null) { if (first) fail(); return; } // (a refresh that got no answer keeps the page)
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
                pickableStates.clear();
                pickableStates.addAll(d.states);
                refreshing = false;
                if (first) { similar.clear(); similar.addAll(d.similar); }
                loadedOnce = true;
                if (!first && trailer != null && trailer.showing()) pendingRender = true; // not under a playing trailer
                else if (first) render(true);
                else {
                    // a refresh (back from playing, a tidy-up): by finger drawn once no hand is on the page (Hands),
                    // and once the in-game saves are read again (at most BELOW_SAVES_MS), so it is drawn once, with
                    // them: a section of saves that came in after it would push what is under it down
                    final Runnable draw = () -> afterHandsOff("page", () -> {
                        if (isFinishing() || want != romId || rom == null) return;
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
        Library.WORK.execute(() -> {
            SaveArchives.Overview read = null;
            try {
                if (readSaves) read = SaveArchives.overview(b, us, ust, READ_SAVES, KEEP_SAVES);
            } catch (RuntimeException e) { // (never a kept place that waits for good)
                DebugLog.add(this, DebugLog.EVENT, "Game page: in-game saves not read: " + e);
            }
            final SaveArchives.Overview so = read;
            runOnUiThread(() -> {
                if (isFinishing() || want != romId || rom == null || ask != savesAsked) return; // (a newer read is coming)
                saveInfo = so;
                saveInfoOf = savesKey(us);
                savesReading = false;
                Runnable r = refreshDraw;
                if (r != null) { refreshDraw = null; r.run(); return; } // the refresh waited for them: drawn whole now
                // (by finger once no hand is on the page: the saves come in above Screenshots and More like this)
                afterHandsOff(null, () -> {
                    if (isFinishing() || want != romId || rom == null) return;
                    keepFocus(() -> { fillSaves(); showBelow(); playWordsAgain(); });
                });
            });
        });
        Library.WORK.execute(() -> {
            final List<JSONObject> v = sib == null ? null : sib.length() == 0 ? new ArrayList<>() : GameData.versions(b, sib, 8);
            final LibraryActivity.Playing p = st ? GameData.playing(b, want) : null;
            final long ms = GameData.playTime(b, want);
            runOnUiThread(() -> {
                if (isFinishing() || want != romId || rom == null) return;
                if (v != null) versionDetails = v;
                playing = p;
                playedMs = ms;
                afterHandsOff(null, () -> { // (each in turn: the first one brings the versions)
                    if (isFinishing() || want != romId || rom == null) return;
                    keepFocus(() -> {
                        if (v != null) fillVersions(); // (not yet there while the sections under the saves wait: versions() uses them)
                        fillJoin();
                        fillPlayed();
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
    private void keepFocus(Runnable rebuild) {
        View f = getCurrentFocus();
        String key = f == null ? null : keyOf.get(f);
        Look.Anchor at = Device.touch(this) && f == null && scroll != null && scroll.getScrollY() > 0 ? Look.anchor(scroll) : null;
        refilling = true;
        try { rebuild.run(); } finally { refilling = false; }
        Look.restore(scroll, at);
        if (f == null || (f.isAttachedToWindow() && f.isShown() && f.isFocused())) return;
        View again = key == null ? null : byKey.get(key);
        if (again != null && again.isShown()) again.requestFocus();
    }

    private boolean refilling;

    private void fail() { notice("Couldn't load this game from your server."); }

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

    private String slug() { return rom.optString("platform_slug"); }

    private boolean streamed() { return Library.isStreamed(slug()) || (data != null && data.streamed); }

    private boolean onTv() { return Library.worksOnThisTv(slug()); }

    private String emulatorName() {
        String emu = Library.emulator(slug());
        if (emu.isEmpty() && data != null) emu = data.emulatorLabel;
        return emu;
    }

    private String howLine() {
        String emu = emulatorName();
        if (streamed() && onTv()) return "Streams from " + Store.Server.inSentence(store.active()) + (emu.isEmpty() ? "" : " (" + emu + ")")
                + ": best picture and sound. It can also run right here on " + Device.here(this) + ".";
        if (streamed()) return "Streams from " + Store.Server.inSentence(store.active()) + ": " + (emu.isEmpty() ? "your server" : emu)
                + " runs it there, picture and sound come to " + Device.here(this)
                + (Device.tv(this) ? ", your controller goes back." : ", your controls go back.");
        if (onTv()) return "Plays on " + Device.here(this) + ": the game runs right here in RomM's browser player, nothing is streamed.";
        if (Library.playsOnTv(slug())) return "This console is too big for " + Device.here(this) + "'s browser, and your server doesn't stream it.";
        return (Device.tv(this) ? "This console doesn't play on a TV yet:" : "This console doesn't play here yet:")
                + " your server doesn't stream it and there's no browser player for it.";
    }

    // ---- page ---------------------------------------------------------------------------------------

    private View firstFocus;
    private ScrollView scroll;
    private LinearLayout page;
    private final Map<View, String> keyOf = new WeakHashMap<>();
    private final Map<String, View> byKey = new HashMap<>();
    private final Map<View, View> rowMemory = new WeakHashMap<>();

    private void name(View v, String key) {
        keyOf.put(v, key);
        byKey.put(key, v);
    }

    private void render(boolean first) {
        int scrollY = scroll == null ? 0 : scroll.getScrollY();
        // by finger nothing has focus to follow: the section nearest the top stays there (a turn changes the page's height)
        Look.Anchor at = Device.touch(this) ? Look.anchor(scroll) : null;
        View had = getCurrentFocus();
        String hadKey = had == null ? null : keyOf.get(had);
        pendingRender = false;
        dropTrailer();
        root.removeAllViews();
        byKey.clear();
        rowMemory.clear();
        scroll = new ScrollView(this) {
            // the page scrolls by itself (follow): keeps the focused section between 150 and 980 px, eased
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.setClipToPadding(false);
        page.setPadding(0, 0, 0, ui.px(60));
        scroll.addView(page);
        ui.mountHints(root, scroll, "OK", "Choose", "Hold OK", "More", "Back", "Where you came from");

        page.addView(hero());
        if (first) {
            // the page opens on its banner; the sections below are built once the first frame is up
            final ScrollView mine = scroll;
            page.post(() -> { if (scroll == mine && !isFinishing()) lower(true); });
        } else lower(false);

        if (first || hadKey == null) {
            if (firstFocus != null) firstFocus.requestFocus();
        } else {
            View again = byKey.get(hadKey);
            if (again != null && again.isShown()) again.requestFocus(); else if (firstFocus != null) firstFocus.requestFocus();
        }
        if (first) return;
        if (at != null) Look.restore(scroll, at);
        else scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    /** opening: the page's first drawing (else a refresh or a turn drawing it again). */
    private void lower(boolean opening) {
        states();
        savesHolder = new LinearLayout(this);
        savesHolder.setOrientation(LinearLayout.VERTICAL);
        savesHolder.setClipChildren(false);
        savesHolder.setClipToPadding(false);
        page.addView(savesHolder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fillSaves();
        // by finger, while the in-game saves are still being read the sections under them wait (GameData.belowSavesWait):
        // Screenshots drawn first would be pushed down by the saves, and a tap meant for it land on a save
        belowHeld = GameData.belowSavesWait(Device.touch(this), savesSettled(), savesMayShow());
        if (!belowHeld) { below(); return; }
        if (!opening) { // drawn again (a turn, a refresh that waited too long): the saves' place is kept instead
            belowHeld = false;
            keepSavesPlace();
            below();
            return;
        }
        versionsItems = null; // (fillVersions waits for versions())
        final LinearLayout mine = page;
        // a slow read: the saves' place is kept (keepSavesPlace) and the rest shows under it, never pushed down later;
        // read but held for a finger: the saves go in first (all of it at the page's end, so nothing moves)
        page.postDelayed(() -> {
            if (page != mine || isFinishing() || !belowHeld) return;
            keepFocus(() -> {
                if (savesReading) keepSavesPlace(); else fillSaves();
                showBelow();
            });
        }, GameData.BELOW_SAVES_MS);
    }

    /** Is what the page shows for the in-game saves final (GameData.savesSettled)? */
    private boolean savesSettled() {
        return GameData.savesSettled(saveInfo != null, savesReading, savesHolder != null && savesHolder.getChildCount() > 0);
    }

    /** A read of the in-game saves is under way (later()); savesAsked numbers them, only the newest counts. */
    private boolean savesReading;
    private int savesAsked;
    /** A refresh's drawing, waiting for the in-game saves read with it (load). */
    private Runnable refreshDraw;

    /** True while the sections under the in-game saves wait for them (by finger, lower). */
    private boolean belowHeld;

    /** Screenshots, About this game, other versions and More like this: everything under the in-game saves. */
    private void below() {
        screenshots();
        about();
        versions();
        moreFrom();
    }

    /** The in-game saves are in (or took too long): the sections under them, once, added at the page's end. */
    private void showBelow() {
        if (!belowHeld || page == null) return;
        belowHeld = false;
        below();
    }

    // ---- banner -------------------------------------------------------------------------------------

    private LinearLayout joinLine;

    private View hero() {
        final boolean narrow = Look.narrow(this);
        int bannerH = ui.px(560); // (upright: then as tall as the column in front of it)
        FrameLayout hero = new FrameLayout(this);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        if (!narrow) hero.setMinimumHeight(ui.px(560)); // the board's banner: its backdrop is exactly this high (a taller one pushed the rows down)
        ImageView back = new ImageView(this);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.setAlpha(0.6f);
        back.setCropToPadding(true); // CENTER_CROP draws past the view's own bounds when nothing above clips (the page doesn't)
        JSONArray shots = rom.optJSONArray("merged_screenshots");
        String bg = shots == null || shots.isNull(0) ? "" : shots.optString(0, "");
        if (bg.isEmpty()) bg = RommApi.str(rom, "path_cover_large");
        Library.picture(this, back, bg, ui.px(960), ui.px(540));
        hero.addView(back, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bannerH));
        View side = new View(this);
        side.setBackground(narrow ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, // upright: the words sit over all of it
                new int[]{0xB30C0B0F, 0xCC0C0B0F, 0xEB0C0B0F, 0xF50C0B0F})
                : new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF50C0B0F, 0xEB0C0B0F, 0x990C0B0F, 0x330C0B0F}));
        hero.addView(side, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bannerH));
        View fade = new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x000C0B0F, 0x000C0B0F, 0x990C0B0F, Look.PAGE}));
        hero.addView(fade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bannerH));

        LinearLayout row = narrow ? heroUpright() : heroWide();
        row.setClipChildren(false);
        row.setClipToPadding(false);
        hero.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (narrow) {
            // the heart and ··· at the top right, level with the Back arrow at the top left
            LinearLayout corner = new LinearLayout(this);
            corner.setClipChildren(false);
            corner.setClipToPadding(false);
            int tap = ui.px(Look.TAP_N);
            corner.addView(heart(Look.TAP_N, Look.CARD_85), new LinearLayout.LayoutParams(tap + 2 * in, tap + 2 * in));
            TextView more = ui.moreButton("···", this::openMore);
            more.setBackground(Look.control(this, ui.round(Look.CARD_85, LibraryUi.PILL), LibraryUi.PILL));
            more.setContentDescription("More");
            name(more, "more");
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(tap + 2 * in, tap + 2 * in);
            ml.leftMargin = ui.px(12) - 2 * in;
            corner.addView(more, ml);
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            cl.topMargin = (ui.px(BACK_N) - tap) / 2 - in;
            cl.rightMargin = ui.px(ui.edge() - 8) - in;
            hero.addView(corner, cl);
            // the backdrop follows the column's height (a picture told to fill would take its own size instead)
            final View[] layers = {back, side, fade};
            row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int rh = b - t;
                for (View x : layers) {
                    ViewGroup.LayoutParams lp = x.getLayoutParams();
                    if (lp.height != rh) { lp.height = rh; x.setLayoutParams(lp); }
                }
            });
        }
        hero.setTag("hero");
        if (Device.touch(this)) Look.mark(hero, "hero"); // a place a turn comes back to
        return hero;
    }

    /** The box art (the stand-in with its name when RomM has no picture or it can't be loaded). */
    private FrameLayout poster(int pw, int ph) {
        FrameLayout poster = new FrameLayout(this);
        poster.setBackground(ui.round(LibraryUi.CHIP, 18));
        poster.setClipToOutline(true);
        poster.setOutlineProvider(ui.outline(18));
        poster.setElevation(ui.px(14));
        ImageView posterArt = new ImageView(this);
        posterArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.addView(posterArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        poster.setLayoutParams(new LinearLayout.LayoutParams(pw, ph));
        Covers.into(this, posterArt, Library.Game.from(rom), poster, pw, ph, 0);
        return poster;
    }

    /** "NINTENDO 64 · 1998". */
    private String eyebrowLine() {
        StringBuilder eye = new StringBuilder(platformName());
        long released = released();
        if (released > 0) eye.append(" · ").append(utc("yyyy").format(new java.util.Date(released)));
        return eye.toString();
    }

    /** The banner's facts, shortest first: genres, players, where it is from, its age rating. */
    private List<String> heroFacts() {
        List<String> out = new ArrayList<>();
        List<String> genres = meta("genres");
        if (!genres.isEmpty()) out.add(TextUtils.join(" · ", genres.subList(0, Math.min(2, genres.size()))));
        String players = players();
        if (!players.isEmpty()) out.add(players);
        String place = place();
        if (!place.isEmpty()) out.add(place);
        List<String> ages = ages();
        if (!ages.isEmpty()) out.add(ages.get(0));
        return out;
    }

    /** The heart: a new account has no Favorites collection yet, the first heart makes it. size: its circle, design px. */
    private View heart(float size, int fill) {
        ImageView heart = new ImageView(this);
        heart.setImageDrawable(favorite ? Icons.drawFilled(Icons.I.HEART, Look.RED, ui.px(26)) : Icons.draw(Icons.I.HEART, LibraryUi.TEXT, ui.px(26)));
        heart.setScaleType(ImageView.ScaleType.FIT_CENTER);
        heart.setBackground(Look.control(this, ui.round(fill, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(heart);
        ui.lift(heart);
        heart.setContentDescription(favorite ? "Remove from favorites" : "Add to favorites");
        ui.clickable(heart, this::toggleFavorite);
        name(heart, "favorite");
        holdForMore(heart);
        int hs = ui.px(size) + 2 * in, hp = (hs - ui.px(26)) / 2; // icons have no size of their own: the padding sets it
        heart.setPadding(hp, hp, hp, hp);
        heart.setLayoutParams(new LinearLayout.LayoutParams(hs, hs));
        return heart;
    }

    /** Start for the party / Suggest to the party, or null outside a party. */
    private TextView partyButton() {
        final Library.Game asGame = Library.Game.from(rom);
        String party = Party.canStartNow(asGame) ? "Start for the party" : Party.libraryLabel(asGame);
        if (party == null) return null;
        // in a party: the host starts it for everyone (queueing is in ···), others suggest it
        final boolean start = Party.canStartNow(asGame);
        TextView t = ui.button(LibraryUi.SECONDARY, party, start ? Icons.I.PEOPLE : Icons.I.SPARKLE, LibraryUi.S_76, () -> {
            if (start) { Party.startNow(this, asGame); return; }
            Party.fromLibrary(this, asGame);
            partyDone();
        });
        name(t, "party");
        holdForMore(t);
        return t;
    }

    private String trailerId() { return rom.isNull("youtube_video_id") ? "" : rom.optString("youtube_video_id", ""); }

    /** The banner on a TV and sideways: the poster, and beside it the name, facts, summary, the buttons and who can join. */
    private LinearLayout heroWide() {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(ui.px(96), ui.px(96), ui.px(96), ui.px(16)); // the banner: 96 + 448 + 16 = 560
        row.addView(poster(ui.px(320), ui.px(448)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setClipChildren(false);
        info.setClipToPadding(false);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = ui.px(56);
        row.addView(info, il);

        // the info column: 14 between its parts, 6 more above the buttons
        info.addView(ui.eyebrow(eyebrowLine()), LibraryUi.wrap());
        TextView title = ui.text(gameName(), 72, LibraryUi.TEXT, 700); // always 72 on one line; a long name is cut
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLetterSpacing(-0.015f);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(14);
        info.addView(title, tl);

        // facts and scores
        LinearLayout chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        for (String f : heroFacts()) heroChip(chips, f);
        View scores = scores();
        if (scores != null) {
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(38));
            if (chips.getChildCount() > 0) sl.leftMargin = ui.px(16); // the chips' 10 + the board's 6 px spacer
            chips.addView(scores, sl);
        }
        if (chips.getChildCount() > 0) {
            LinearLayout.LayoutParams cl = LibraryUi.wrap();
            cl.topMargin = ui.px(14);
            info.addView(chips, cl);
        }

        String summary = rom.isNull("summary") ? "" : rom.optString("summary", "");
        if (!summary.isEmpty()) {
            TextView sm = ui.text(summary.replaceAll("\\s+", " "), 20, LibraryUi.MUTED, 400);
            sm.setLineSpacing(0, 1.45f);
            sm.setMaxLines(2);
            sm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sml = new LinearLayout.LayoutParams(ui.px(1080), ViewGroup.LayoutParams.WRAP_CONTENT);
            sml.topMargin = ui.px(14);
            info.addView(sm, sml);
        }

        // Play / Resume, Trailer, Manual, favorite, ···
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setClipChildren(false);
        buttons.setClipToPadding(false);
        TextView play = playButton();
        Hands.guard(play, "Play on a game's page", () -> romId); // by finger: no start from a tap aimed at what was there before
        name(play, "play");
        holdForMore(play);
        buttons.addView(play);
        firstFocus = play;
        TextView party = partyButton();
        if (party != null) addAction(buttons, party);
        if (!trailerId().isEmpty()) {
            TextView t = ui.button(LibraryUi.SECONDARY, "Trailer", Icons.I.PLAYCIRCLE, LibraryUi.S_76, this::openTrailer);
            name(t, "trailer");
            holdForMore(t);
            addAction(buttons, t);
        }
        if (hasManual()) {
            TextView t = ui.button(LibraryUi.SECONDARY, "Manual", Icons.I.BOOK, LibraryUi.S_76, this::openManual);
            name(t, "manual");
            holdForMore(t);
            addAction(buttons, t);
        }
        addAction(buttons, heart(76, Look.RAISED));
        TextView more = ui.moreButton("···", this::openMore);
        more.setContentDescription("More");
        name(more, "more");
        addAction(buttons, more);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(20) - in;
        bl.leftMargin = -in;
        info.addView(buttons, bl);

        // who can join, in plain words
        joinLine = new LinearLayout(this);
        joinLine.setGravity(Gravity.CENTER_VERTICAL);
        joinLine.setClipChildren(false);
        joinLine.setClipToPadding(false);
        joinLine.setMinimumHeight(ui.px(52) + 2 * in); // the board's line is 52 high, its 46 controls centred
        LinearLayout.LayoutParams jl = LibraryUi.wrap();
        jl.topMargin = ui.px(14) - 2 * in;
        info.addView(joinLine, jl);
        fillJoin();
        return row;
    }

    /**
     * The banner upright on a phone, under the floating Back arrow: the poster small with the name and facts beside
     * it; one line of actions (Play as wide as is left, Trailer and Manual small beside it); who can join as a row
     * with its switch; then the summary, three lines until it is tapped. The heart and ··· sit at the top right.
     */
    private LinearLayout heroUpright() {
        int e = ui.px(ui.edge());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(e, ui.px(BACK_N), e, ui.px(16));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setClipChildren(false);
        top.setClipToPadding(false);
        // the poster: 344 tall, and a box wider than it is tall (a cartridge, a Switch case laid flat) less tall, so
        // that it stays no wider than 300 and the name beside it keeps its room
        int ph = ui.px(344);
        Library.Game me = Library.Game.from(rom);
        if (Covers.natural(this)) {
            float shape = Covers.clamp(Covers.of(me.cover, me.platform));
            if (ph * shape > ui.px(300)) ph = Math.round(ui.px(300) / shape);
        }
        top.addView(poster(ui.px(240), ph));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = ui.px(28);
        top.addView(info, il);
        long released = released(); // (the console's short name: its full one takes three lines beside the poster)
        info.addView(ui.eyebrow(HomeTiles.join(" · ", BrowseUi.shortName(slug(), platformName()),
                released > 0 ? utc("yyyy").format(new java.util.Date(released)) : "")), LibraryUi.wrap());
        TextView title = ui.text(gameName(), 40, LibraryUi.TEXT, 700);
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = ui.px(10);
        info.addView(title, tl);
        List<String> facts = heroFacts();
        if (!facts.isEmpty()) {
            TextView f = ui.text(TextUtils.join("\n", facts.subList(0, Math.min(3, facts.size()))), 22, Look.SOFT, 400);
            f.setMaxLines(3);
            f.setEllipsize(TextUtils.TruncateAt.END);
            f.setLineSpacing(0, 1.2f);
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fl.topMargin = ui.px(10);
            info.addView(f, fl);
        }
        col.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View scores = scores();
        if (scores != null) { // (its own line: with every score it is as wide as the page)
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
            hs.addView(scores, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(44)));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = ui.px(20);
            col.addView(hs, sl);
        }

        // one line: Play, and beside it Trailer and Manual, each an icon over its word
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setClipChildren(false);
        buttons.setClipToPadding(false);
        TextView play = playButton();
        Hands.guard(play, "Play on a game's page", () -> romId); // by finger: no start from a tap aimed at what was there before
        name(play, "play");
        holdForMore(play);
        play.setGravity(Gravity.CENTER_VERTICAL);
        buttons.addView(play);
        firstFocus = play;
        boolean beside = false;
        if (!trailerId().isEmpty()) {
            View t = ui.stackButton(Icons.I.PLAYCIRCLE, "Trailer", this::openTrailer);
            name(t, "trailer");
            ((LinearLayout.LayoutParams) t.getLayoutParams()).leftMargin = ui.px(12) - 2 * in;
            buttons.addView(t);
            beside = true;
        }
        if (hasManual()) {
            View t = ui.stackButton(Icons.I.BOOK, "Manual", this::openManual);
            name(t, "manual");
            ((LinearLayout.LayoutParams) t.getLayoutParams()).leftMargin = ui.px(12) - 2 * in;
            buttons.addView(t);
            beside = true;
        }
        LinearLayout.LayoutParams pl = (LinearLayout.LayoutParams) play.getLayoutParams();
        if (beside) { pl.width = 0; pl.weight = 1; } // alone it is as wide as its words, not the page
        else play.setMinWidth(ui.px(380));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = ui.px(24) - in;
        bl.leftMargin = bl.rightMargin = -in;
        col.addView(buttons, bl);
        TextView party = partyButton();
        if (party != null) {
            LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, party.getLayoutParams().height);
            ql.topMargin = ui.px(12) - 2 * in;
            ql.leftMargin = ql.rightMargin = -in;
            party.setGravity(Gravity.CENTER);
            col.addView(party, ql);
        }

        // who can join: the words, and the switch or Join
        joinLine = new LinearLayout(this);
        joinLine.setOrientation(LinearLayout.VERTICAL);
        joinLine.setClipChildren(false);
        joinLine.setClipToPadding(false);
        LinearLayout.LayoutParams jl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        jl.topMargin = ui.px(16) - 2 * in;
        jl.leftMargin = jl.rightMargin = -in;
        col.addView(joinLine, jl);
        fillJoin();

        String summary = rom.isNull("summary") ? "" : rom.optString("summary", "");
        if (!summary.isEmpty()) {
            final TextView sm = ui.text(summary.replaceAll("\\s+", " "), 20, LibraryUi.MUTED, 400);
            sm.setLineSpacing(0, 1.4f);
            sm.setMaxLines(3);
            sm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sml.topMargin = ui.px(20);
            col.addView(sm, sml);
            final TextView all = ui.text("More", 20, Look.LAVENDER, 700);
            all.setPadding(0, ui.px(10), ui.px(40), ui.px(10));
            all.setVisibility(View.GONE);
            col.addView(all, LibraryUi.wrap());
            View.OnClickListener open = v -> {
                boolean cut = sm.getMaxLines() <= 3;
                sm.setMaxLines(cut ? 200 : 3);
                all.setText(cut ? "Less" : "More");
            };
            sm.setOnClickListener(open);
            all.setOnClickListener(open);
            sm.post(() -> { // "More" only when three lines cut it
                android.text.Layout l = sm.getLayout();
                if (l != null && l.getLineCount() > 0 && l.getEllipsisCount(l.getLineCount() - 1) > 0) all.setVisibility(View.VISIBLE);
            });
        }
        return col;
    }

    /** The game's name as its tile shows it (RomM's name can be null: then the file's name, cleaned up). */
    private String gameName() { return Library.Game.from(rom).name; }

    private String platformName() {
        String platform = rom.isNull("platform_custom_name") ? "" : rom.optString("platform_custom_name", "");
        if (platform.isEmpty()) platform = RommApi.str(rom, "platform_display_name", slug());
        return platform;
    }

    private void addAction(ViewGroup row, View v) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p : LibraryUi.wrap();
        l.leftMargin = row instanceof LibraryUi.FlowRow ? 0 : ui.px(14) - 2 * in; // a wrapping row keeps its own gaps
        row.addView(v, l);
    }

    /** Hold OK (or X on a controller) on anything in the banner or a section: the ··· menu. */
    private void holdForMore(View v) {
        v.setOnLongClickListener(x -> { openMore(); return true; });
    }

    /** Chips over the banner: see-through dark with a faint white edge. */
    private GradientDrawable chipFace() {
        GradientDrawable g = ui.round(Look.HERO_CHIP, LibraryUi.PILL);
        g.setStroke(Math.max(1, ui.px(1)), Look.WHITE_14);
        return g;
    }

    private void heroChip(ViewGroup row, String s) {
        TextView t = ui.text(s, 18, Look.SOFT, 400);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(14), 0, ui.px(14), 0);
        t.setBackground(chipFace());
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(38));
        if (row.getChildCount() > 0 && !(row instanceof LibraryUi.FlowRow)) l.leftMargin = ui.px(10);
        row.addView(t, l);
    }

    /** IGDB score, LaunchBox stars, How Long To Beat: one pill, only what RomM has. */
    private View scores() {
        LinearLayout p = new LinearLayout(this);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(ui.px(4), 0, ui.px(16), 0);
        p.setBackground(chipFace());
        JSONObject igdb = rom.optJSONObject("igdb_metadata");
        double igdbRating = igdb == null ? 0 : parse(igdb.optString("total_rating"));
        if (igdbRating > 0) {
            TextView n = ui.text(String.valueOf(Math.round(igdbRating)), 17, Look.GREEN_TEXT, 700);
            n.setGravity(Gravity.CENTER);
            n.setMinWidth(ui.px(42));
            n.setPadding(ui.px(8), 0, ui.px(8), 0);
            n.setBackground(ui.round(Look.GREEN, LibraryUi.PILL));
            p.addView(n, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(30)));
            scoreText(p, null, "IGDB", 8);
        }
        JSONObject lb = rom.optJSONObject("launchbox_metadata");
        double community = lb == null ? 0 : lb.optDouble("community_rating", 0);
        if (community > 0) {
            scoreDivider(p);
            p.addView(ui.iconView(Icons.I.STAR, Look.AMBER, 18));
            int votes = lb.optInt("community_rating_count");
            scoreText(p, String.format(Locale.US, "%.1f", community), votes > 0 ? "LaunchBox (" + votes + ")" : "LaunchBox", 7);
        }
        JSONObject hltb = rom.optJSONObject("hltb_metadata");
        long story = hltb == null ? 0 : hltb.optLong("main_story"), all = hltb == null ? 0 : hltb.optLong("completionist");
        if (story > 0 || all > 0) {
            scoreDivider(p);
            p.addView(ui.iconView(Icons.I.CLOCK, Look.LAVENDER, 18));
            if (story > 0) scoreText(p, hours(story), "story", 7);
            if (story > 0 && all > 0) {
                TextView dot = ui.text("·", 18, Look.FAINT, 400);
                LinearLayout.LayoutParams dl = LibraryUi.wrap();
                dl.leftMargin = ui.px(7);
                p.addView(dot, dl);
            }
            if (all > 0) scoreText(p, hours(all), "for 100%", 7);
        }
        if (p.getChildCount() == 0) return null;
        if (igdbRating <= 0) p.setPadding(ui.px(16), 0, ui.px(16), 0); // the green score sits close to the edge, text doesn't
        return p;
    }

    /** "17 h story": the value 18 bold, the label 16 muted. gap: from what's before it (design px). */
    private void scoreText(LinearLayout p, String value, String label, float gap) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (value != null) {
            sb.append(value);
            sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(18)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(LibraryUi.TEXT), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ");
        }
        sb.append(label);
        TextView t = ui.text("", 16, LibraryUi.MUTED, 400);
        t.setText(sb);
        t.setSingleLine(true);
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.leftMargin = ui.px(p.getChildCount() == 0 ? 0 : gap);
        p.addView(t, l);
    }

    private void scoreDivider(LinearLayout p) {
        if (p.getChildCount() == 0) return;
        View d = new View(this);
        d.setBackgroundColor(0x29FFFFFF); // rgba(255,255,255,.16)
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Math.max(1, ui.px(1)), ui.px(22));
        l.leftMargin = ui.px(14);
        l.rightMargin = ui.px(14);
        p.addView(d, l);
    }

    /** "Resume · from tonight, 8:40 PM": straight into the newest save state (the start screen only when there's a choice). */
    private TextView playButton() {
        boolean st = streamed(), tv = onTv();
        String label, sub;
        Runnable go;
        int role = LibraryUi.PRIMARY;
        if (rom.optBoolean("missing_from_fs")) {
            // RomM lists the game but its file is gone from the library folder: neither a stream nor the browser
            // player could start it, so the page says why instead of offering Play
            return ui.button(LibraryUi.SECONDARY, "File missing on the server", Icons.I.INFO, LibraryUi.S_76,
                    () -> Toasts.show(this, missingLine(), Toasts.WARN, 5000));
        }
        if (st) {
            String[] w = streamWords();
            label = w[0];
            sub = w[1];
            // (as the words say when pressed; during a refresh the stream picks: the newest state here may be the
            // one from before the game just played)
            go = () -> Library.playStream(this, store, romId, refreshing ? 0 : resumeState());
        } else if (tv) {
            label = "Play on " + Device.here(this);
            sub = Device.tv(this) ? "runs on this TV" : "in RomM's browser player";
            go = () -> Library.playOnTv(this, romId);
        } else {
            label = "Can't play here";
            sub = null;
            role = LibraryUi.SECONDARY;
            go = () -> Toasts.show(this, howLine(), Toasts.INFO, 3500);
        }
        TextView b = ui.button(role, label, st || tv ? Icons.I.PLAY : Icons.I.LOCK, LibraryUi.S_76, go);
        playWords(b, label, sub);
        return b;
    }

    /** Play's words: what it starts from beside the word, or (upright on a phone) under it. */
    private void playWords(TextView b, String label, String sub) {
        if (Look.narrow(this)) { ui.buttonUnder(b, label, sub); return; }
        b.setText(label);
        if (sub != null) ui.buttonSuffix(b, "· " + sub);
    }

    /** Why a game whose file is gone can't start (the stream's own words for it, StreamActivity.missingText). */
    private String missingLine() {
        return "Its file isn't in the library folder on " + Store.Server.inSentence(store.active())
                + " any more. Put the file back, or rescan the library in RomM.";
    }

    /** A streamed game with no save state to start from: "Resume" with an in-game save, else "Play" (GameData.resumes). */
    private String startWord() {
        JSONArray saves = rom.optJSONArray("user_saves");
        return GameData.resumes(false, SaveArchives.anyChangedBare(saves), SaveArchives.anyArchive(saves) || SaveArchives.anyBare(saves),
                saveInfo) ? "Resume" : "Play";
    }

    /**
     * A streamed game's play button words {label, the part after the dot}: "Resume · from <the newest state>" goes
     * straight into it; "Resume · pick where to start" when the start screen offers an in-game save newer than it
     * (consoles without a save picker, like GameCube, load their memory card by themselves); with no save state,
     * Resume only with an in-game save to continue (playing before is not enough).
     */
    private String[] streamWords() {
        JSONObject newest = pickableStates.isEmpty() ? null : pickableStates.get(0);
        if (newest == null) return new String[]{startWord(), "streams from " + Store.Server.inSentence(store.active())};
        // (a console whose in-game saves the page can't read: the stream nearly always goes straight in)
        return resumeState() != 0 || !store.resumeAsks() && !pageReadsSaves()
                ? new String[]{"Resume", "from " + friendly(GameData.when(newest), false)}
                : new String[]{"Resume", "pick where to start"};
    }

    /** Whether the page itself can tell that an in-game save is newer than the save state (else only the stream can). */
    private boolean pageReadsSaves() { return data != null && data.savePicker; }

    /**
     * The save state Resume goes straight into, 0: the stream decides. 0 with no state, with an in-game save newer
     * than it, with "Always ask" (the start screen is the stream's), and on a console whose saves this page can't
     * compare (GameCube, Wii, PS2: only the stream sees a memory card written after the state).
     */
    private int resumeState() {
        JSONObject newest = pickableStates.isEmpty() ? null : pickableStates.get(0);
        if (newest == null || store.resumeAsks() || !pageReadsSaves()) return 0;
        return offeredSave(newest) <= GameData.when(newest) + 120_000L ? newest.optInt("id") : 0;
    }

    /**
     * When the in-game save the start screen offers beside this save state was written (0: none). Read: the saves
     * row's first in-game save, or a newer archive that couldn't be read (as the start screen's SaveArchives.newest),
     * none when it is the save filed with this state (the start screen's sameSave). Not read yet, or read from a list
     * of RomM's saves older than the page's (a refresh: RomM filed a save since; until it is read again): the newest
     * of RomM's saves, any (the words are told again once read, playWordsAgain).
     */
    private long offeredSave(JSONObject state) {
        JSONArray saves = rom.optJSONArray("user_saves");
        SaveArchives.Overview o = saveInfo;
        if (o != null && !savesKey(saves).equals(saveInfoOf)) o = null;
        long t = 0;
        if (o == null) {
            for (int i = 0; saves != null && i < saves.length(); i++) {
                JSONObject s = saves.optJSONObject(i);
                if (s != null) t = Math.max(t, GameData.when(s));
            }
            return t;
        }
        if (!o.versions.isEmpty()) {
            SaveArchives.Version v = o.versions.get(0);
            JSONObject paired = saves == null ? null : SaveArchives.pairedWith(state, saves);
            boolean withState = false;
            for (JSONObject c : v.all) withState |= paired != null && c != null && c.optInt("id") == paired.optInt("id");
            if (!withState) t = v.time;
        }
        return Math.max(t, o.unreadAt);
    }

    /**
     * The in-game saves were read: a play button drawn before that may say Play where a real game save makes it
     * Resume, or "pick where to start" where only old copies are newer than the save state. Only its words change,
     * in its place (what it starts is decided when pressed, resumeState).
     */
    private void playWordsAgain() {
        View v = byKey.get("play");
        if (!(v instanceof TextView) || rom == null || !streamed() || rom.optBoolean("missing_from_fs")) return;
        TextView play = (TextView) v;
        String[] w = streamWords();
        String now = play.getText().toString();
        if (now.equals(w[0] + "  · " + w[1]) || now.equals(w[0] + '\n' + w[1])) return;
        playWords(play, w[0], w[1]); // (upright on a phone the second words sit under the first)
    }

    /** The line under the buttons: who can join, the Others can join switch, Join / Ask someone playing it now. */
    private void fillJoin() {
        if (joinLine == null || rom == null) return;
        joinLine.removeAllViews();
        boolean st = streamed();
        boolean open = store.playWithOthers();
        String players = players();
        boolean multi = maxPlayers() > 1;
        String text;
        int dot;
        if (st) {
            String who = players.isEmpty() ? "" : players + ": ";
            // "closed" rather than the board's "hidden": Hidden is the separate Visibility setting in this app
            text = multi ? who + (open ? "people on your server can join when you start it" : "it's closed, so nobody can join")
                    : who + (open ? "people on your server can watch and talk while you play" : "it's closed, so nobody can watch");
            dot = open ? Look.GREEN : Look.DIM;
        } else if (onTv()) {
            text = "Runs on " + Device.here(this) + ": people elsewhere can't join this one. Phones in the room can play.";
            dot = Look.DIM;
        } else {
            text = howLine();
            dot = Look.RED;
        }
        final boolean canJoin = playing != null && playing.joinable, canAsk = playing != null && !canJoin && PlayingWatch.canAsk(playing);
        if (playing != null) {
            text = playing.host + " is playing this right now on your server." + (canJoin ? " There is a seat for you." : "");
            dot = Look.GREEN;
        }
        // upright the line is a column: the dot and the words (wrapping), then Join under them; your own setting is
        // one row, the words and its switch
        boolean narrow = joinLine.getOrientation() == LinearLayout.VERTICAL;
        if (narrow && st && !canJoin && !canAsk && playing == null) {
            final String say = text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
            View r = ui.toggleRow("Others can join", say, open, on -> {
                store.setPlayWithOthers(on);
                Toasts.show(this, on ? "Others on your server can join the games you start" : "Closed: others can't join the games you start",
                        on ? Toasts.OK : Toasts.INFO);
                joinLine.postDelayed(() -> { if (!isFinishing()) keepFocus(this::fillJoin); }, 260); // after the switch's slide
            });
            name(r, "others");
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = ui.px(12); // a little air under the buttons
            joinLine.addView(r, rl);
            return;
        }
        LinearLayout words = joinLine;
        if (narrow) {
            words = new LinearLayout(this);
            words.setGravity(Gravity.CENTER_VERTICAL);
            joinLine.addView(words, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        View d = new View(this);
        d.setBackground(Look.oval(dot));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ui.px(12), ui.px(12));
        dl.leftMargin = in;
        words.addView(d, dl);
        TextView t = ui.text(text, 19, Look.SOFT, 400);
        if (narrow) t.setMaxLines(3);
        else {
            t.setSingleLine(true);
            t.setMaxWidth(ui.px(820));
        }
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = narrow ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) : LibraryUi.wrap();
        tl.leftMargin = ui.px(12);
        words.addView(t, tl);
        if (st && !canJoin && !canAsk) { // the board: the switch makes way for Join when a friend is in it
            View sw = othersSwitch(open);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(46) + 2 * in);
            sl.leftMargin = narrow ? 0 : ui.px(14) - in;
            if (narrow) sl.topMargin = ui.px(12) - in;
            joinLine.addView(sw, sl);
        }
        if (canJoin) {
            final LibraryActivity.Playing p = playing;
            // the board's green chip (not the big JOIN button): 46 high, people icon 18
            TextView j = ui.chipI(null, "Join " + p.host, LibraryUi.C_46, () -> PlayingWatch.join(this, p, base));
            Hands.guard(j, "Join on a game's page", p::key);
            j.setCompoundDrawables(Icons.draw(Icons.I.PEOPLE, Look.GREEN, ui.px(18)), null, null, null);
            j.setCompoundDrawablePadding(ui.px(8));
            ui.chipGreen(j);
            j.setMaxWidth(ui.px(420));
            holdForMore(j);
            name(j, "join");
            LinearLayout.LayoutParams jl = (LinearLayout.LayoutParams) j.getLayoutParams();
            jl.leftMargin = narrow ? 0 : ui.px(14) - in;
            if (narrow) jl.topMargin = ui.px(12) - in;
            joinLine.addView(j, jl);
        } else if (canAsk) {
            final LibraryActivity.Playing p = playing;
            TextView j = ui.button(LibraryUi.ASK, "Ask " + p.host + " to join", null, LibraryUi.S_46, () -> PlayingWatch.ask(this, p));
            name(j, "ask");
            if (narrow) {
                LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) j.getLayoutParams();
                al.topMargin = ui.px(12) - in;
                joinLine.addView(j, al);
            } else addAction(joinLine, j);
        }
    }

    /** "Others can join  [switch] Open": the setting for every game you start (Settings > Streaming has it too). */
    private View othersSwitch(boolean open) {
        final LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(ui.px(16) + in, 0, ui.px(10) + in, 0);
        c.setBackground(Look.control(this, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(c);
        c.addView(ui.iconView(Icons.I.PEOPLE, LibraryUi.TEXT, 18));
        TextView l = ui.text("Others can join", 18, LibraryUi.MUTED, 400); // the board's chip label (.chip i) is muted
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.leftMargin = ui.px(10);
        c.addView(l, ll);
        final LibraryUi.OnOff sw = (LibraryUi.OnOff) ui.onOff("Open", "Closed", open);
        LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) sw.getLayoutParams();
        sl.leftMargin = ui.px(12);
        c.addView(sw, sl);
        ui.clickable(c, () -> {
            boolean on = !sw.isOn();
            store.setPlayWithOthers(on);
            sw.show(on, true);
            Toasts.show(this, on ? "Others on your server can join the games you start" : "Closed: others can't join the games you start",
                    on ? Toasts.OK : Toasts.INFO);
            c.postDelayed(() -> { if (!isFinishing()) keepFocus(this::fillJoin); }, 260); // after the switch's slide
        });
        ui.lift(c);
        holdForMore(c);
        name(c, "others");
        return c;
    }

    // ---- the ··· menu ---------------------------------------------------------------------------------

    private void openMore() {
        if (rom == null || isFinishing()) return;
        final List<String> labels = new ArrayList<>();
        final List<Icons.Icon> icons = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        final List<Runnable> runs = new ArrayList<>();
        boolean st = streamed(), tv = onTv();
        final Library.Game asGame = Library.Game.from(rom);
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
                    SaveArchives.anyArchive(saves) || SaveArchives.anyBare(saves), saveInfo)) {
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
            runs.add(this::pickVersion);
        }
        labels.add("Add to a collection"); icons.add(Icons.I.BOOKMARKS);
        int n = inCollections();
        notes.add(n == 0 ? null : "in " + n + " of yours");
        runs.add(this::pickCollections);
        labels.add(hidden ? "Show this game again" : "Hide this game"); icons.add(Icons.I.LOCK); notes.add(null);
        runs.add(this::hideOrShow);
        labels.add("Open in RomM"); icons.add(Icons.I.WEB); notes.add("RomM's own page for this game");
        runs.add(() -> Library.openRoute(this, "/rom/" + romId));
        Dlg.Builder b = Ui.dialog(this, gameName())
                .setItems(labels.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> runs.get(w).run())
                .setItemNotes(notes.toArray(new String[0]));
        if (!hidden) b.setDangerItem(labels.indexOf("Hide this game"));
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
    private void partyDone() {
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
            saveProps("Shown again in your library");
            return;
        }
        Dlg.confirm(this, "Hide " + gameName() + "?",
                "It leaves your library lists in RomM, on every device. This page's ··· menu shows it again.",
                "Cancel", "Hide", true, () -> {
                    hidden = true;
                    saveProps("Hidden from your library lists");
                });
    }

    // ---- save states --------------------------------------------------------------------------------

    private void states() {
        if (pickableStates.isEmpty()) return;
        LinearLayout sec = section(Icons.I.SAVE, Look.GREEN, "Your save states",
                Device.say(this, "OK starts the game from one", "Tap one to start the game from it"), true);
        LinearLayout items = strip(sec);
        for (int i = 0; i < Math.min(12, pickableStates.size()); i++) {
            JSONObject st = pickableStates.get(i);
            final int id = st.optInt("id");
            FrameLayout box = picture(SAVE_W, SAVE_H, null);
            ownOrStandIn(box, ownPicture(st), Icons.I.SAVE, Look.GREEN); // the section's icon and colour
            if (i == 0) tag(box, "Newest");
            ui.clickable(box, () -> Library.playStream(this, store, romId, id));
            Hands.guard(box, "a save state", () -> id); // (a newer one may take this tile's place)
            holdForMore(box);
            name(box, "state" + id);
            LinearLayout col = tile(box, friendly(GameData.when(st), true), slotName(st), 326, false);
            add(items, col, 24);
        }
        page.addView(sec);
    }

    // ---- in-game saves ------------------------------------------------------------------------------

    /** In-game saves a tidy-up keeps (each as one copy, the one holding its picture), besides the ones save states use. */
    private static final int KEEP_SAVES = 5;
    /** How many archives of a game are looked at, newest first (each costs one small request, once). */
    private static final int READ_SAVES = 80;
    private LinearLayout savesHolder;
    private SaveArchives.Overview saveInfo;
    /** Which of RomM's saves saveInfo was read from (savesKey), so a newer list isn't judged by an older read. */
    private String saveInfoOf;

    /** RomM's list of saves as one string: each save's id and when it was last written, sorted. */
    private static String savesKey(JSONArray saves) {
        List<String> each = new ArrayList<>();
        for (int i = 0; saves != null && i < saves.length(); i++) {
            JSONObject s = saves.optJSONObject(i);
            if (s != null) each.add(s.optInt("id") + "@" + RommApi.str(s, "updated_at"));
        }
        java.util.Collections.sort(each);
        return TextUtils.join(",", each);
    }

    /**
     * The game's own saves (memory card, battery save) as RomM keeps them for streams: one tile per different save,
     * however many quits stored a copy of it. Read in the background (later()), so it fills in after the page.
     */
    private void fillSaves() {
        if (savesHolder == null) return;
        savesHolder.removeAllViews();
        SaveArchives.Overview o = saveInfo;
        if (o == null || o.versions.isEmpty() && o.spare.isEmpty() || !streamed()) return;
        // only old copies and no save yet (a game without a battery save: each quit filed a state's copy): no "OK starts"
        LinearLayout sec = section(Icons.I.SAVE, Look.BLUE, "Your in-game saves", o.versions.isEmpty()
                ? "None yet, only old copies RomM kept at each quit" : savesHint(), true);
        LinearLayout items = strip(sec);
        for (int i = 0; i < Math.min(12, o.versions.size()); i++) {
            SaveArchives.Version v = o.versions.get(i);
            final int id = v.newest.optInt("id");
            String shot = shotPath(SaveArchives.picture(v));
            FrameLayout box = picture(SAVE_W, SAVE_H, null);
            ownOrStandIn(box, shot, Icons.I.SAVE, Look.BLUE); // its state's picture, else the copy's own (SaveArchives.picture)
            if (i == 0) tag(box, "Newest");
            // a bare save starts only where RomM takes a picked save (it imports it: resolve_save_archive); a console
            // the stream config says always boots its newest archive has nothing to make one of these. Not known (the
            // config wasn't read): the stream asks it itself, as for an archive (StreamActivity.startWithSave)
            if (v.bare && data != null && data.configRead && !data.savePicker) ui.clickable(box, () -> Toasts.show(this, "This save can't be picked to start the game here", Toasts.INFO, 3500));
            else ui.clickable(box, () -> Library.playStreamSave(this, store, romId, id));
            Hands.guard(box, "an in-game save", () -> id); // (these arrive late, above Screenshots and More like this)
            holdForMore(box);
            name(box, "save" + id);
            String second = v.state != null ? "Goes with a save state" : v.copies > 1 ? "In-game save · " + v.copies + " copies" : "In-game save";
            add(items, tile(box, friendly(v.time, true), second, 326, false), 24);
        }
        if (!o.spare.isEmpty()) {
            FrameLayout box = picture(326, 184, null);
            centreIcon(box, Icons.I.SPARKLE);
            ui.clickable(box, this::tidySaves);
            holdForMore(box);
            name(box, "tidy");
            int n = o.spare.size();
            add(items, tile(box, "Tidy up · " + n + (n == 1 ? " old copy" : " old copies"), o.versions.isEmpty() ? "No in-game save in them"
                    : onlyBare(o.spare) ? "Keeps one copy of each" : "Keeps your newest " + o.keepNewest, 326, false), 24);
        }
        savesHolder.addView(sec);
    }

    private String savesHint() {
        return data != null && data.savePicker
                ? Device.say(this, "OK starts the game with one", "Tap one to start the game with it")
                : Device.say(this, "OK starts at the title screen with that save: load it in the game",
                        "Tap one to start at the title screen with that save: load it in the game");
    }

    /**
     * By finger, while the in-game saves are still being read and nothing shows for them: their section's place,
     * as high as it will be (the same head, hint and one tile, which does nothing), so what is drawn under it is not
     * pushed down when they come in. fillSaves takes it away (the saves, or nothing when there are none after all).
     */
    private void keepSavesPlace() {
        if (savesHolder == null || savesHolder.getChildCount() > 0 || !Device.touch(this)) return;
        LinearLayout sec = section(Icons.I.SAVE, Look.BLUE, "Your in-game saves", savesHint(), true);
        LinearLayout items = strip(sec);
        FrameLayout box = picture(326, 184, null);
        centreIcon(box, Icons.I.SAVE);
        add(items, tile(box, "Looking for them…", "Asking RomM", 326, false), 24);
        savesHolder.addView(sec);
    }

    /** A save's or state's own picture (RomM's screenshot of that moment), "" when it has none. */
    private static String ownPicture(JSONObject saveOrState) {
        return shotPath(saveOrState == null ? null : saveOrState.optJSONObject("screenshot"));
    }

    /** A RomM screenshot's path, "" when there is none or its file is gone. */
    private static String shotPath(JSONObject s) {
        return s == null || s.optBoolean("missing_from_fs") ? "" : RommApi.str(s, "download_path");
    }

    /** A save or state tile's picture box (the ring's room around it). */
    private static final float SAVE_W = 326, SAVE_H = 184;

    /**
     * A save or state tile's picture: its own (RomM's screenshot of that moment), and when it has none or that can't be
     * loaded, the game's own picture in its place (standIn), the section's icon small in its corner.
     */
    private void ownOrStandIn(final FrameLayout box, String own, final Icons.Icon kind, final int color) {
        final ImageView iv = (ImageView) box.getChildAt(0);
        if (own.isEmpty()) standIn(box, iv, kind, color);
        else Library.picture(this, iv, own, ui.px(SAVE_W), ui.px(SAVE_H), () -> standIn(box, iv, kind, color));
    }

    /**
     * A save or state tile with no picture of its own (most in-game saves a stream filed): the game's own picture in
     * its place, darkened, with the section's icon small in a corner (LibraryUi.standIn). The picture is read once for the
     * page and shared by every such tile (standInPicture); with none, that icon big in the middle.
     */
    private void standIn(final FrameLayout box, final ImageView iv, final Icons.Icon kind, final int color) {
        iv.setTag(null); // no picture of its own comes in later
        standInPicture(bm -> {
            if (bm == null) { centreIcon(box, kind); return; }
            iv.setImageBitmap(bm);
            ui.standIn(box, iv, in, kind, color);
        });
    }

    /** The stand-in picture as read, what it was read from, and the tiles waiting for it while it is read. */
    private android.graphics.Bitmap standInBm;
    private String standInFrom;
    private List<Library.Got> standInWaiting;

    /**
     * The game's picture for save tiles that have none (GameData.standIn: RomM's first screenshot, else the title
     * screen; when that has none or can't be loaded, the cover whole on its blurred art), at a tile's size. Read once
     * per page, from memory when the page has it at any size (the banner's screenshot), and given to every tile asking.
     */
    private void standInPicture(Library.Got done) {
        final String shot = GameData.standIn(GameData.shots(rom));
        final String cover = rom == null || rom.isNull("path_cover_large") ? "" : rom.optString("path_cover_large", "");
        String from = shot + "|" + cover;
        if (from.equals(standInFrom)) {
            if (standInWaiting != null) standInWaiting.add(done);
            else done.got(standInBm);
            return;
        }
        standInFrom = from;
        standInBm = null;
        final List<Library.Got> waiting = new ArrayList<>();
        waiting.add(done);
        standInWaiting = waiting;
        final int w = ui.px(SAVE_W), h = ui.px(SAVE_H);
        final Library.Got finish = bm -> {
            if (!from.equals(standInFrom)) return; // the page moved on to another game
            standInBm = bm;
            standInWaiting = null;
            if (bm == null) standInFrom = null; // tried again when tiles are drawn next (a refresh, the saves coming in)
            for (Library.Got g : waiting) g.got(bm);
        };
        final Library.Got orCover = bm -> {
            if (bm != null || cover.isEmpty()) finish.got(bm);
            else Library.load(this, cover, w, h, true, false, finish);
        };
        if (shot != null) Library.load(this, shot, w, h, false, true, orCover);
        else orCover.got(null);
    }

    private void centreIcon(FrameLayout box, Icons.Icon icon) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.draw(icon, LibraryUi.DIM, ui.px(64)));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(iv, new FrameLayout.LayoutParams(ui.px(64), ui.px(64), Gravity.CENTER));
    }

    /** Every quit stores a copy of the game's saves, also when nothing changed: removes the copies nobody needs. */
    private void tidySaves() {
        final SaveArchives.Overview o = saveInfo;
        if (o == null || o.spare.isEmpty()) return;
        final int n = o.spare.size();
        final boolean bare = onlyBare(o.spare);
        Dlg.confirm(this, "Remove " + n + (n == 1 ? " old in-game save copy?" : " old in-game save copies?"),
                (bare ? "RomM filed the same in-game save more than once. This keeps one copy of each (the one with its picture), "
                        : "RomM stores a copy of the game's saves at every quit, also when nothing changed, and never removes one. "
                        + (o.versions.isEmpty() ? "None of these holds an in-game save. This keeps "
                                : "This keeps your newest " + o.keepNewest + " in-game saves (one copy each, with its picture), "))
                        + "the copies your save states use and the one the game "
                        + "starts with next. The other " + n + " go from RomM for good. Your save states stay.",
                "Cancel", "Remove " + n + (n == 1 ? " copy" : " copies"), true, () -> {
                    final String b = base;
                    final int want = romId;
                    final List<JSONObject> shown = new ArrayList<>(o.spare);
                    Library.WORK.execute(() -> {
                        // The list on screen was worked out a while ago. A start since then (also one that failed)
                        // may have made an old copy the one the game starts with next: RomM is asked again now,
                        // and only copies that are spare in both looks go.
                        JSONObject fresh = Library.json(b + "/api/roms/" + want);
                        JSONArray us = fresh == null || fresh.optInt("id") != want ? null : fresh.optJSONArray("user_saves");
                        if (us == null) {
                            runOnUiThread(() -> { if (!isFinishing()) Toasts.show(this, "Couldn't check your saves with RomM just now. Nothing was removed."); });
                            return;
                        }
                        java.util.Set<Integer> spareNow = new java.util.HashSet<>();
                        for (JSONObject sv : SaveArchives.overview(b, us, fresh.optJSONArray("user_states"), READ_SAVES, KEEP_SAVES).spare) spareNow.add(sv.optInt("id"));
                        final List<JSONObject> list = new ArrayList<>();
                        for (JSONObject sv : shown) if (spareNow.contains(sv.optInt("id"))) list.add(sv);
                        if (list.size() < shown.size()) DebugLog.add(this, DebugLog.EVENT, "Game page: tidy-up keeps " + (shown.size() - list.size()) + " copies that are needed since the page was read");
                        int done = SaveArchives.delete(b, list);
                        DebugLog.add(this, DebugLog.EVENT, "Game page: tidied in-game saves of " + romId + ": " + done + " of " + list.size() + " removed");
                        runOnUiThread(() -> {
                            if (isFinishing()) return;
                            if (done < 0) Dlg.confirm(this, "Sign in again to tidy up", "RomM didn't let your sign-in here remove "
                                    + "saves. Sign in again, then try again.", "Not now", "Sign in again", false,
                                    () -> Party.askFirst(this, "Signing in again", "sign in", () -> startActivity(
                                            new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Not now"))));
                            else if (list.isEmpty()) Toasts.show(this, "Nothing to remove: those copies are in use now");
                            else if (done < list.size()) Toasts.show(this, "Removed " + done + " of " + list.size() + " copies");
                            else Toasts.show(this, "Removed " + done + (done == 1 ? " old copy" : " old copies"), Toasts.OK);
                            load(false);
                        });
                    });
                });
    }

    /** Every copy a tidy-up would remove is a bare save (a RetroArch game's battery save filed again with the same content). */
    private static boolean onlyBare(List<JSONObject> spare) {
        for (JSONObject sv : spare) if (!SaveArchives.isBare(sv)) return false;
        return !spare.isEmpty();
    }

    /** "Quick save · RomM keeps this one", "Slot 2" or "Save state", from the state's file name. */
    private String slotName(JSONObject st) {
        String f = RommApi.str(st, "file_name");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(?:slot|state|\\.st)[ _-]?(\\d+)").matcher(f);
        int slot = -1;
        while (m.find()) slot = Integer.parseInt(m.group(1));
        if (slot < 0) return "Save state";
        if (data != null && slot == data.autosaveSlot) return "Quick save · RomM keeps this one";
        return "Slot " + slot;
    }

    // ---- screenshots --------------------------------------------------------------------------------

    /** RomM's screenshots, the title screen and your own (GameData.shots). */
    private void screenshots() {
        final List<GameData.Shot> shots = GameData.shots(rom);
        if (shots.isEmpty()) return;
        LinearLayout sec = section(Icons.I.PICTURE, Look.BLUE, "Screenshots",
                Device.say(this, "OK opens them full screen", "Tap one to see it full screen"), true);
        LinearLayout items = strip(sec);
        for (int i = 0; i < shots.size(); i++) {
            final int idx = i;
            GameData.Shot s = shots.get(i);
            FrameLayout box = picture(326, 184, s.path);
            if (s.tag != null) tag(box, s.tag);
            ui.clickable(box, () -> showShots(shots, idx));
            holdForMore(box);
            name(box, "shot" + i);
            add(items, box, 24);
        }
        page.addView(sec);
    }

    /** Full screen: left / right to page, Back to close. */
    private void showShots(final List<GameData.Shot> shots, int start) {
        final Dialog d = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(0xFF000000);
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // plain centred text over the picture, 40 from the bottom (as on the board), on a soft dark fade so a bright
        // screenshot doesn't swallow it
        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xB3000000, 0x00000000}));
        box.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(200), Gravity.BOTTOM));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        final boolean touch = Device.touch(this); // by finger: swipe to page, tap to close; the line is only the count
        if (!touch) bar.addView(ui.key("Left Right"));
        final TextView count = ui.text("", 21, Look.SOFT, 400);
        count.setShadowLayer(ui.px(8), 0, ui.px(2), 0xB3000000);
        bar.addView(count);
        if (!touch) {
            TextView back = ui.key("Back");
            ((LinearLayout.LayoutParams) back.getLayoutParams()).leftMargin = ui.px(30);
            bar.addView(back);
            TextView close = ui.text("Close", 21, Look.SOFT, 400);
            close.setShadowLayer(ui.px(8), 0, ui.px(2), 0xB3000000);
            bar.addView(close);
        }
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = ui.px(40);
        box.addView(bar, bl);
        final int[] at = {start};
        final int w = Device.width(this), h = Device.height(this);
        final Runnable show = () -> {
            GameData.Shot s = shots.get(at[0]);
            Library.picture(this, iv, s.path, w, h);
            count.setText("Screenshot " + (at[0] + 1) + " of " + shots.size() + (s.tag == null ? "" : " · " + s.tag));
        };
        show.run();
        d.setContentView(box);
        d.setOnKeyListener((dlg, key, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return key == KeyEvent.KEYCODE_BUTTON_B;
            int step = key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_BUTTON_R1 ? 1
                    : key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 0;
            if (step == 0) {
                if (key == KeyEvent.KEYCODE_BUTTON_B) { d.dismiss(); return true; }
                return false;
            }
            at[0] = (at[0] + step + shots.size()) % shots.size();
            show.run();
            return true;
        });
        if (touch) {
            final float min = 48 * getResources().getDisplayMetrics().density;
            final int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
            final float[] down = new float[2];
            box.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { down[0] = e.getX(); down[1] = e.getY(); }
                else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                    float dx = e.getX() - down[0], dy = e.getY() - down[1];
                    int step = Device.swipeStep(dx, dy, min);
                    if (step != 0) {
                        at[0] = (at[0] + step + shots.size()) % shots.size();
                        show.run();
                    } else if (Math.abs(dx) < slop && Math.abs(dy) < slop) d.dismiss(); // a tap closes it
                }
                return true;
            });
        }
        d.show();
        if (touch) Device.edges(d.getWindow()); // the whole screen, as every other window in the hand
    }

    // ---- about this game ----------------------------------------------------------------------------

    private static final String[] STATUS_LABELS = {"Not set", "Now playing", "Backlog", "Incomplete", "Finished", "100% done", "Retired", "Never playing"};
    private static final String[] STATUS_KEYS = {null, null, null, "incomplete", "finished", "completed_100", "retired", "never_playing"};

    private int statusIndex() {
        if (nowPlaying) return 1;
        if (backlogged) return 2;
        for (int i = 3; i < STATUS_KEYS.length; i++) if (STATUS_KEYS[i].equals(status)) return i;
        return 0;
    }

    private void about() {
        final boolean narrow = Look.narrow(this); // upright: one fact per line, controls wrapping
        LinearLayout sec = section(Icons.I.INFO, Look.LAVENDER, "About this game",
                Device.say(this, "OK on any value shows the games that share it", "Tap a value for the games that share it"), false);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setBackground(ui.round(LibraryUi.CARD, 24));
        int cp = ui.px(narrow ? 28 : 36);
        card.setPadding(cp, ui.px(30), cp, ui.px(30));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = ui.px(ui.edge());
        cl.rightMargin = ui.px(ui.edge());
        cl.topMargin = ui.px(16);
        sec.addView(card, cl);

        // description
        String summary = rom.isNull("summary") ? "" : rom.optString("summary", "").trim();
        if (!summary.isEmpty()) {
            card.addView(label("Description"));
            TextView t = ui.text(summary, 21, Look.SOFT, 400);
            t.setLineSpacing(0, 1.5f);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(1500),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.topMargin = ui.px(10);
            card.addView(t, tl);
            divider(card, 28, 20);
        }

        // you and this game: saved in RomM, the same on every device
        playedHead = new LinearLayout(this);
        playedHead.setGravity(Gravity.CENTER_VERTICAL);
        playedHead.addView(label("You and this game"));
        fillPlayed();
        card.addView(playedHead);
        LinearLayout mine = new LinearLayout(this); // upright: one row each, its value and a chevron at the right
        if (narrow) mine.setOrientation(LinearLayout.VERTICAL);
        mine.setClipChildren(false);
        mine.setClipToPadding(false);
        mine.addView(setting("Status", STATUS_LABELS[statusIndex()], "status", () -> pick("Status", STATUS_LABELS, statusIndex(), i -> {
            nowPlaying = i == 1;
            backlogged = i == 2;
            status = STATUS_KEYS[i];
            saveProps("Status: " + STATUS_LABELS[i]);
        })));
        String[] pct = new String[11];
        pct[0] = "Not set";
        for (int i = 1; i <= 10; i++) pct[i] = (i * 10) + "%";
        addChip(mine, setting("Completion", completion == 0 ? "Not set" : completion + "%", "completion", () -> pick("Completion", pct, Math.round(completion / 10f), i -> {
            completion = i * 10;
            saveProps(i == 0 ? "Completion cleared" : "Completion " + completion + "%");
        })));
        addChip(mine, setting("Rating", rating == 0 ? "Not rated" : rating + " / 10", "rating", () -> pick("Your rating", scale("Not rated"), rating, i -> {
            rating = i;
            saveProps(i == 0 ? "Rating cleared" : "Rated " + i + " / 10");
        })));
        addChip(mine, setting("Difficulty", difficulty == 0 ? "Not set" : difficulty + " / 10", "difficulty", () -> pick("Difficulty", scale("Not set"), difficulty, i -> {
            difficulty = i;
            saveProps(i == 0 ? "Difficulty cleared" : "Difficulty " + i + " / 10");
        })));
        int n = inCollections();
        addChip(mine, setting("Collections", n == 0 ? "Add" : n == 1 ? "1 collection" : n + " collections", "collections", this::pickCollections));
        LinearLayout.LayoutParams ml = narrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : LibraryUi.wrap();
        ml.topMargin = ui.px(12) - in;
        ml.leftMargin = -in;
        if (narrow) ml.rightMargin = -in;
        card.addView(mine, ml);
        divider(card, 22, 28);

        // the facts: each value opens the games that share it
        List<View> cells = new ArrayList<>();
        facet(cells, "Genres", meta("genres"), "genres", "Genre");
        facet(cells, "Franchise", meta("franchises"), "franchises", "Franchise");
        facet(cells, "Series", meta("collections"), "collections", "Series");
        List<String> devs = meta("developers");
        if (!devs.isEmpty()) facet(cells, "Made by", devs, "developers", "Made by");
        else facet(cells, "Made by", meta("companies"), "companies", "Made by");
        facet(cells, "Published by", meta("publishers"), "publishers", "Published by");
        String players = players();
        List<String> modes = meta("game_modes");
        if (!players.isEmpty() || !modes.isEmpty()) {
            String pc = playerCount();
            String rest = TextUtils.join(", ", modes);
            View v = players.isEmpty() ? plain(rest)
                    : pc.isEmpty() ? plain(players + (rest.isEmpty() ? "" : " · " + rest))
                    : chipsPlus(chips(one(players), x -> "player_counts=" + Library.enc(pc), "Players"), rest);
            cells.add(cell("Players", v));
        }
        long released = released();
        // RomM has no filter for one release year (only released_before_year), so the year is plain text here
        if (released > 0) cells.add(cell("Released", plain(utc("MMMM d, yyyy").format(new java.util.Date(released)))));
        List<String> regions = strings(rom.optJSONArray("regions"));
        List<String> langs = strings(rom.optJSONArray("languages"));
        if (!regions.isEmpty() || !langs.isEmpty()) {
            // the first region (with the first language) opens its games; the others are listed after it
            List<String> more = new ArrayList<>();
            if (regions.size() > 1) more.add(TextUtils.join(", ", regions.subList(1, regions.size())));
            if (langs.size() > (regions.isEmpty() ? 0 : 1)) more.add(TextUtils.join(", ", langs.subList(regions.isEmpty() ? 0 : 1, langs.size())));
            String rest = TextUtils.join(" · ", more);
            View v;
            if (regions.isEmpty()) v = chipsPlus(chips(one(langs.get(0)), x -> "languages=" + Library.enc(langs.get(0)), "Language"),
                    langs.size() > 1 ? TextUtils.join(", ", langs.subList(1, langs.size())) : "");
            else {
                final String region = regions.get(0);
                String shown = region + (langs.isEmpty() ? "" : " · " + langs.get(0));
                v = chipsPlus(chips(one(shown), x -> "regions=" + Library.enc(region), "Region"), rest.isEmpty() ? "" : "+ " + rest);
            }
            cells.add(cell("Region · language", v));
        }
        List<String> ages = ages();
        if (!ages.isEmpty()) cells.add(cell("Age rating", plain(TextUtils.join(" · ", ages))));
        for (int i = 0; narrow && i < cells.size(); i++) { // upright: one fact to a line
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ll.topMargin = ui.px(i == 0 ? 0 : 24);
            card.addView(cells.get(i), ll);
        }
        LinearLayout line = null;
        for (int i = 0; !narrow && i < cells.size(); i++) {
            if (i % 3 == 0) {
                line = new LinearLayout(this);
                line.setClipChildren(false);
                line.setClipToPadding(false);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = ui.px(i == 0 ? 0 : 28);
                card.addView(line, ll);
            }
            LinearLayout.LayoutParams cl3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i % 3 != 0) cl3.leftMargin = ui.px(40);
            line.addView(cells.get(i), cl3);
        }
        while (line != null && line.getChildCount() < 3) {
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, 1, 1);
            fl.leftMargin = ui.px(40);
            line.addView(new View(this), fl);
        }

        // also known as · files · added (one line, 40 apart), then how it plays
        List<String> foot = new ArrayList<>();
        LinkedHashSet<String> aka = new LinkedHashSet<>(strings(rom.optJSONArray("alternative_names")));
        JSONObject igdb = rom.optJSONObject("igdb_metadata");
        if (igdb != null) aka.addAll(strings(igdb.optJSONArray("alternative_names")));
        aka.remove(RommApi.str(rom, "name"));
        String akaLine = aka.isEmpty() ? "" : "Also known as " + TextUtils.join(", ", new ArrayList<>(aka).subList(0, Math.min(4, aka.size())));
        String files = files();
        if (!files.isEmpty()) foot.add(files);
        long added = StreamScreens.isoTime(RommApi.str(rom, "created_at"));
        if (added > 0) foot.add("Added to your library " + new java.text.SimpleDateFormat("MMM d, yyyy", Locale.US).format(new java.util.Date(added)));
        if (cells.size() > 0) divider(card, 28, 18);
        LinearLayout footRow = new LinearLayout(this);
        footRow.setGravity(Gravity.CENTER_VERTICAL);
        if (narrow) footRow.setOrientation(LinearLayout.VERTICAL); // upright: one under the other, wrapping
        if (!akaLine.isEmpty()) {
            TextView a = ui.text(akaLine, 18, LibraryUi.DIM, 400);
            if (narrow) a.setMaxLines(2);
            else {
                a.setSingleLine(true);
                a.setMaxWidth(ui.px(900)); // the board's line: left to right, 40 apart; a long list of names is cut, not the rest
            }
            a.setEllipsize(TextUtils.TruncateAt.END);
            footRow.addView(a, LibraryUi.wrap());
        }
        for (String s : foot) {
            TextView t = ui.text(s, 18, LibraryUi.DIM, 400);
            t.setSingleLine(!narrow);
            LinearLayout.LayoutParams l = LibraryUi.wrap();
            if (footRow.getChildCount() > 0) {
                if (narrow) l.topMargin = ui.px(8);
                else l.leftMargin = ui.px(40);
            }
            footRow.addView(t, l);
        }
        if (footRow.getChildCount() > 0) card.addView(footRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView how = ui.text(howLine(), 18, LibraryUi.DIM, 400);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        if (footRow.getChildCount() > 0) hl.topMargin = ui.px(12);
        card.addView(how, hl);
        page.addView(sec);
    }

    private LinearLayout playedHead; // "YOU AND THIS GAME  ⏱ 12 h played · last tonight"

    /** The play-time part of the "You and this game" line (play time arrives after the page is up). */
    private void fillPlayed() {
        if (playedHead == null || rom == null) return;
        while (playedHead.getChildCount() > 1) playedHead.removeViewAt(1);
        String played = playedLine();
        if (played.isEmpty()) return;
        ImageView clock = ui.iconView(Icons.I.CLOCK, Look.LAVENDER, 16);
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ui.px(16), ui.px(16));
        kl.leftMargin = ui.px(14);
        playedHead.addView(clock, kl);
        TextView pl = ui.text("", 17, LibraryUi.MUTED, 400);
        pl.setText(boldFirst(played));
        LinearLayout.LayoutParams pll = LibraryUi.wrap();
        pll.leftMargin = ui.px(6);
        playedHead.addView(pl, pll);
    }

    /** Caps labels in the About card: 17/700, spaced, dim. */
    private TextView label(String s) {
        TextView t = ui.text(s, 17, LibraryUi.DIM, 700);
        Look.caps(t, .14f);
        return t;
    }

    /** A line across the card: `above` and `below` it (design px). */
    private void divider(LinearLayout card, float above, float below) {
        View d = new View(this);
        d.setBackgroundColor(Look.HBAR_LINE);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.px(1)));
        l.topMargin = ui.px(above);
        l.bottomMargin = ui.px(below);
        card.addView(d, l);
    }

    /** Chips, then plain text with the rest (other regions, game modes) beside them, up to two lines. */
    private View chipsPlus(View chips, String rest) {
        if (rest == null || rest.isEmpty()) return chips;
        boolean narrow = Look.narrow(this); // upright: the rest goes under the chips
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (narrow) {
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.START);
        }
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.addView(chips, LibraryUi.wrap());
        TextView t = ui.text(rest, 18, LibraryUi.MUTED, 400);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams l = narrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        if (narrow) {
            l.leftMargin = in;
            l.topMargin = ui.px(4) - in;
        } else l.leftMargin = ui.px(10) - in;
        row.addView(t, l);
        return row;
    }

    private void addChip(ViewGroup row, View v) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p : LibraryUi.wrap();
        l.leftMargin = row instanceof LibraryUi.FlowRow ? 0 : ui.px(10) - 2 * in; // a wrapping row keeps its own gaps
        row.addView(v, l);
    }

    /** "12 h played · last tonight" with "12 h" 18 bold. */
    private CharSequence boldFirst(String s) {
        SpannableStringBuilder sb = new SpannableStringBuilder(s);
        int sp = s.indexOf(" played");
        if (sp > 0) {
            sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(18)), 0, sp, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(Look.TEXT), 0, sp, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** "12 h played · last tonight" (what RomM knows of it). */
    private String playedLine() {
        List<String> parts = new ArrayList<>();
        long ms = playedMs;
        if (ms > 0) {
            long min = ms / 60_000L;
            parts.add((min < 60 ? Math.max(1, min) + " min" : Math.round(min / 60.0) + " h") + " played");
        }
        JSONObject u = rom.optJSONObject("rom_user");
        long last = u == null || u.isNull("last_played") ? 0 : StreamScreens.isoTime(u.optString("last_played"));
        if (last > 0) parts.add("last " + friendly(last, false).replaceFirst(", .*$", ""));
        return TextUtils.join(" · ", parts);
    }

    /** "Status  Now playing": a chip that opens the choice. */
    private View setting(String label, String value, String key, Runnable click) {
        if (Look.narrow(this)) {
            View r = ui.valueRow(label, null, value, click);
            r.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            holdForMore(r);
            name(r, key);
            return r;
        }
        TextView t = ui.chipI(null, "", LibraryUi.C_46, click);
        ui.chipLabel(t, label, value);
        holdForMore(t);
        name(t, key);
        return t;
    }

    private interface Filter { String of(String value); }

    private void facet(List<View> cells, String title, List<String> values, final String param, String what) {
        if (values.isEmpty()) return;
        cells.add(cell(title, chips(values.subList(0, Math.min(3, values.size())), v -> param + "=" + Library.enc(v), what)));
    }

    private View cell(String title, View content) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        c.addView(label(title));
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.topMargin = ui.px(10) - (content instanceof TextView ? 0 : in);
        if (!(content instanceof TextView)) l.leftMargin = -in;
        c.addView(content, l);
        return c;
    }

    /** A plain value: 20, one 46 high line like the chips beside it. */
    private View plain(String s) {
        TextView t = ui.text(s, 20, Look.SOFT, 400);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(ui.px(46));
        return t;
    }

    /** Values you can press: 46 high, 19 text, a dim chevron (the board's facet chips). */
    private View chips(List<String> values, Filter f, final String what) {
        // upright: the values wrap onto more lines
        ViewGroup row = Look.narrow(this) ? new LibraryUi.FlowRow(this, ui.px(10) - 2 * in, ui.px(10) - 2 * in) : new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (final String v : values) {
            final String filter = f.of(v);
            TextView c = ui.chipI(null, v, LibraryUi.C_46, () -> startActivity(GamesActivity.all(this, v, what, filter, "name")));
            c.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(19));
            c.setPadding(ui.px(18) + in, 0, ui.px(14) + in, 0);
            c.setCompoundDrawables(null, null, Icons.draw(Icons.I.CHEV, LibraryUi.DIM, ui.px(18)), null);
            c.setCompoundDrawablePadding(ui.px(6));
            c.setMaxWidth(ui.px(460));
            holdForMore(c);
            name(c, "facet:" + filter);
            if (row.getChildCount() == 0) row.addView(c); else addChip(row, c);
        }
        return row;
    }

    private static String[] scale(String zero) {
        String[] s = new String[11];
        s[0] = zero;
        for (int i = 1; i <= 10; i++) s[i] = i + " / 10";
        return s;
    }

    interface Picked { void at(int i); }

    private void pick(String title, String[] items, int current, Picked p) {
        Ui.dialog(this, title)
                .setSingleChoiceItems(items, Math.max(0, Math.min(current, items.length - 1)), (dlg, which) -> { dlg.dismiss(); p.at(which); })
                .setFooter("Pick", "Keep as it is")
                .show();
    }

    private int inCollections() {
        int n = 0;
        for (JSONObject c : myCollections) if (GameData.has(c.optJSONArray("rom_ids"), romId)) n++;
        return n;
    }

    private void pickCollections() {
        final Store.Server sv = store.active();
        if (myCollections.isEmpty()) { // none yet: make the first one, with this game in it
            if (sv != null) QuickActions.newCollection(this, sv, romId, () -> load(false));
            return;
        }
        // the list as it is now: a refresh while the dialog is open may swap or empty myCollections
        final List<JSONObject> list = new ArrayList<>(myCollections);
        final String[] names = new String[list.size()];
        final boolean[] inIt = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = RommApi.str(list.get(i), "name");
            inIt[i] = GameData.has(list.get(i).optJSONArray("rom_ids"), romId);
        }
        final boolean[] was = inIt.clone();
        final boolean[] saved = {false};
        // the board's tick list: OK ticks, Done or Back saves and closes; "New collection…" kept (answer 11)
        final Runnable save = () -> {
            if (saved[0]) return;
            saved[0] = true;
            for (int i = 0; i < names.length; i++) {
                if (inIt[i] == was[i]) continue;
                int id = list.get(i).optInt("id");
                sendThenReload(inIt[i] ? "POST" : "DELETE", "/api/collections/" + id + "/roms",
                        "{\"rom_ids\":[" + romId + "]}", (inIt[i] ? "Added to " : "Removed from ") + names[i]);
            }
        };
        Ui.dialog(this, "Collections")
                .setMultiChoiceItems(names, inIt, (d, w, on) -> inIt[w] = on)
                .setPositiveButton("Done", (d, w) -> save.run())
                .setNeutralButton("New collection…", (d, w) -> {
                    save.run();
                    if (sv != null) QuickActions.newCollection(this, sv, romId, () -> load(false));
                })
                .setOnCancelListener(d -> save.run())
                .show();
    }

    private void toggleFavorite() {
        favorite = !favorite;
        Favorites.forget(); // read again for the hearts on covers
        QuickActions.stale();
        render(false);
        final boolean add = favorite;
        final int known = favoritesId;
        final Store.Server s = store.active();
        final String method = add ? "POST" : "DELETE", body = "{\"rom_ids\":[" + romId + "]}";
        // no Favorites collection yet (a new account): the first heart makes it, then the game goes in
        queueWrite(() -> {
            int id = known > 0 ? known : Favorites.ensure(s);
            RommApi.Reply r = id <= 0 ? new RommApi.Reply(id, "no Favorites collection") : Library.send(s, method, "/api/collections/" + id + "/roms", body);
            Favorites.forget(); // ensure() learnt the collection from before this change: read it again for the hearts on covers
            return r;
        }, method + " /api/collections/" + (known > 0 ? String.valueOf(known) : "(Favorites)") + "/roms",
                add ? "Added to favorites" : "Removed from favorites");
    }

    /** Your settings for this game, as RomM's own game page saves them (PUT /api/roms/{id}/props). */
    private void saveProps(String done) {
        render(false);
        try {
            JSONObject o = new JSONObject();
            o.put("now_playing", nowPlaying);
            o.put("backlogged", backlogged);
            o.put("hidden", hidden);
            o.put("rating", rating);
            o.put("difficulty", difficulty);
            o.put("completion", completion);
            o.put("status", status == null ? JSONObject.NULL : status);
            sendThenReload("PUT", "/api/roms/" + romId + "/props", o.toString(), done);
        } catch (Exception ignored) { }
    }

    private void sendThenReload(String method, String path, String json, String done) {
        final Store.Server s = store.active();
        queueWrite(() -> Library.send(s, method, path, json), method + " " + path, done);
    }

    private int pendingWrites; // main thread: changes sent and not answered yet

    /**
     * A change to RomM, on the one writer thread, so quick presses reach RomM in the order they were made. The page
     * is read again once the last one is answered (not in between, when RomM holds only some of them), and the last
     * one's success is the toast; every failure says so.
     */
    private void queueWrite(final java.util.concurrent.Callable<RommApi.Reply> send, final String what, final String done) {
        pendingWrites++;
        Library.WRITES.execute(() -> {
            RommApi.Reply r;
            try { r = send.call(); } catch (Exception e) { r = null; }
            final boolean ok = r != null && r.ok();
            DebugLog.add(this, ok ? DebugLog.EVENT : DebugLog.ERROR, "Game page: " + what + " -> " + (r == null ? "no server" : r.code));
            runOnUiThread(() -> {
                pendingWrites--;
                if (isFinishing() || isDestroyed()) { // the page is gone: only a failure is worth saying (on the screen in front)
                    if (!ok) Toasts.show(this, "Couldn't save that to your server", Toasts.WARN);
                    return;
                }
                if (!ok) Toasts.show(this, "Couldn't save that to your server", Toasts.WARN);
                else if (pendingWrites == 0) Toasts.show(this, done, Toasts.OK);
                if (pendingWrites == 0) load(false);
            });
        });
    }

    // ---- trailer, manual ------------------------------------------------------------------------------

    private boolean hasManual() {
        String manual = rom.isNull("path_manual") ? "" : rom.optString("path_manual", "");
        return rom.optBoolean("has_manual") && !manual.isEmpty();
    }

    private void openTrailer() {
        String video = rom.isNull("youtube_video_id") ? "" : rom.optString("youtube_video_id", "");
        if (video.isEmpty() || (trailer != null && trailer.showing())) return; // one at a time: a second would play on unseen
        final TrailerPlayer tp = new TrailerPlayer(this, root, video, gameName());
        tp.setOnClose(() -> {
            if (trailer != tp) return; // dropped by the page itself (it's being rebuilt)
            trailer = null;
            if (pendingRender && rom != null && !isFinishing()) render(false); // a reload that came in while it played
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

    private void openManual() {
        String manual = RommApi.str(rom, "path_manual");
        startActivity(new Intent(this, ManualActivity.class)
                .putExtra(ManualActivity.EXTRA_URL, base + ImageCache.RESOURCES + manual.replaceFirst("^/?(assets/romm/resources/)?", ""))
                .putExtra(ManualActivity.EXTRA_TITLE, gameName()));
    }

    // ---- other versions -------------------------------------------------------------------------------

    /** The ··· menu's "Other versions": every copy of this game by region and size; picking one opens its page. */
    private void pickVersion() {
        final List<JSONObject> all = new ArrayList<>();
        all.add(rom);
        if (versionDetails != null) all.addAll(versionDetails);
        else {
            JSONArray sib = rom.optJSONArray("sibling_roms");
            for (int i = 0; sib != null && i < sib.length(); i++) if (sib.optJSONObject(i) != null) all.add(sib.optJSONObject(i));
        }
        String[] labels = new String[all.size()], notes = new String[all.size()];
        Icons.Icon[] icons = new Icons.Icon[all.size()];
        for (int i = 0; i < all.size(); i++) {
            JSONObject o = all.get(i);
            List<String> regions = strings(o.optJSONArray("regions"));
            String file = RommApi.str(o, "fs_name_no_ext");
            labels[i] = regions.isEmpty() ? file.isEmpty() ? RommApi.str(o, "name") : file : TextUtils.join(", ", regions);
            String size = size(o.optLong("fs_size_bytes"));
            notes[i] = i == 0 ? "this one" : !regions.isEmpty() && !file.isEmpty() ? file : size.isEmpty() ? null : size;
            icons[i] = Icons.I.DISC;
        }
        Ui.dialog(this, "Other versions").setSubtitle("The same game in other regions and files. Each keeps its own saves.")
                .setItems(labels, icons, (d, w) -> {
                    int id = all.get(w).optInt("id");
                    if (w > 0 && id > 0) startActivity(new Intent(this, GameActivity.class).putExtra(EXTRA_ROM, id));
                })
                .setItemNotes(notes).show();
    }

    private LinearLayout versionsItems;

    private void versions() {
        versionsItems = null;
        JSONArray sib = rom.optJSONArray("sibling_roms");
        if (sib == null || sib.length() == 0) return;
        LinearLayout sec = section(Icons.I.DISC, Look.AMBER, "Other versions", "the same game, other regions and files", true);
        versionsItems = strip(sec);
        page.addView(sec);
        fillVersions();
    }

    private void fillVersions() {
        if (versionsItems == null) return;
        versionsItems.removeAllViews();
        List<JSONObject> all = new ArrayList<>();
        all.add(rom);
        if (versionDetails != null) all.addAll(versionDetails);
        else {
            JSONArray sib = rom.optJSONArray("sibling_roms");
            for (int i = 0; sib != null && i < sib.length(); i++) if (sib.optJSONObject(i) != null) all.add(sib.optJSONObject(i));
        }
        for (JSONObject o : all) {
            final int id = o.optInt("id");
            Library.Game g = Library.Game.from(o);
            g.versions = 1; // the "N versions" mark would say what this row already shows
            if (g.cover.isEmpty() && id == romId) g.cover = rom.isNull("path_cover_large") ? "" : rom.optString("path_cover_large", "");
            List<String> regions = strings(o.optJSONArray("regions"));
            String size = size(o.optLong("fs_size_bytes"));
            String first = regions.isEmpty() ? RommApi.str(o, "fs_name_no_ext") : TextUtils.join(", ", regions);
            if (!size.isEmpty()) first = first + (first.isEmpty() ? "" : " · ") + size;
            String second = langOnly(Library.marks(o.optJSONArray("regions"), o.optJSONArray("languages")));
            boolean now = id == romId;
            Runnable open = now ? () -> { if (firstFocus != null) firstFocus.requestFocus(); }
                    : () -> startActivity(new Intent(this, GameActivity.class).putExtra(EXTRA_ROM, id));
            // hold OK: this page's ··· on "Now", the quick menu of that version on the others
            View c = gameCover(g, first, second, now ? "Now" : null, open, now ? null : () -> Library.play(this, store, g), !now, "ver");
            add(versionsItems, c, 24);
        }
    }

    // ---- more from --------------------------------------------------------------------------------------

    private LinearLayout moreItems;
    private TextView moreHint;
    private final List<String[]> moreTabs = new ArrayList<>(); // {label, filter (null: similar), what}
    private final List<TextView> tabViews = new ArrayList<>();

    private void moreFrom() {
        moreTabs.clear();
        tabViews.clear();
        // {chip, filter (null: similar), hint, what the full grid is called}
        if (!similar.isEmpty()) moreTabs.add(new String[]{"Similar games", null, "RomM's similar games", "Similar games"});
        List<String> fr = meta("franchises");
        if (!fr.isEmpty()) moreTabs.add(new String[]{fr.get(0), "franchises=" + Library.enc(fr.get(0)), "the franchise", "Franchise"});
        List<String> devs = meta("developers");
        if (!devs.isEmpty()) moreTabs.add(new String[]{devs.get(0), "developers=" + Library.enc(devs.get(0)), "made by", "Made by"});
        else {
            List<String> cos = meta("companies");
            if (!cos.isEmpty()) moreTabs.add(new String[]{cos.get(0), "companies=" + Library.enc(cos.get(0)), "made by", "Made by"});
        }
        for (JSONObject c : myCollections) if (GameData.has(c.optJSONArray("rom_ids"), romId)) {
            moreTabs.add(new String[]{RommApi.str(c, "name"), "collection_id=" + c.optInt("id"), "your collection", "Your collection"});
            break;
        }
        if (moreTabs.isEmpty()) return;
        if (moreTab >= moreTabs.size()) moreTab = 0;

        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setClipChildren(false);
        sec.setClipToPadding(false);
        sec.setTag("row");
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.setPadding(ui.px(ui.edge()), 0, ui.px(ui.edge()), 0);
        head.setMinimumHeight(ui.px(56));
        head.addView(iconTile(Icons.I.SPARKLE, Look.LAVENDER));
        TextView t = ui.text("More from", 30, LibraryUi.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(18);
        head.addView(t, tl);
        boolean narrow = Look.narrow(this);
        if (Device.touch(this)) Look.mark(sec, "More from"); // a place a turn comes back to
        LinearLayout tabs = new LinearLayout(this);
        tabs.setClipChildren(false);
        tabs.setClipToPadding(false);
        tabs.setTag("tabs");
        for (int i = 0; i < moreTabs.size(); i++) {
            final int idx = i;
            TextView c = ui.chipI(null, moreTabs.get(i)[0], LibraryUi.C_46, () -> pickTab(idx));
            c.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(19));
            c.setMaxWidth(ui.px(360));
            ui.chipOn(c, i == moreTab);
            holdForMore(c);
            name(c, "tab" + i);
            tabViews.add(c);
            if (i == 0) tabs.addView(c); else addChip(tabs, c);
        }
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.leftMargin = ui.px(22) - in;
        if (!narrow) head.addView(tabs, sl);
        moreHint = ui.text("", 20, LibraryUi.DIM, 400);
        moreHint.setSingleLine(true);
        moreHint.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        hl.leftMargin = ui.px(26) - in;
        head.addView(moreHint, hl);
        LinearLayout.LayoutParams sec0 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sec0.topMargin = sectionGap();
        sec.addView(head);
        if (narrow) { // upright: the tabs on their own line under the title, sliding sideways when they don't fit
            HorizontalScrollView th = new HorizontalScrollView(this);
            th.setHorizontalScrollBarEnabled(false);
            th.setClipChildren(false);
            th.setClipToPadding(false);
            th.setFadingEdgeLength(0);
            th.setPadding(ui.px(ui.edge()) - in, 0, ui.px(ui.edge()) - in, 0);
            th.addView(tabs);
            LinearLayout.LayoutParams thl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            thl.topMargin = ui.px(10) - in;
            sec.addView(th, thl);
        }
        moreItems = strip(sec);
        ((LinearLayout.LayoutParams) ((View) moreItems.getParent()).getLayoutParams()).topMargin = ui.px(14) - in;
        page.addView(sec, sec0);
        fillMore();
    }

    private void pickTab(int i) {
        if (i == moreTab) return;
        moreTab = i;
        for (int j = 0; j < tabViews.size(); j++) ui.chipOn(tabViews.get(j), j == i);
        fillMore();
    }

    private void fillMore() {
        if (moreItems == null || moreTab >= moreTabs.size()) return;
        // the row keeps its height while another tab loads: the page (at its end) would otherwise shrink and jump up,
        // leaving the new covers under the hints bar
        moreItems.setMinimumHeight(Math.max(moreItems.getMinimumHeight(), moreItems.getHeight()));
        moreItems.removeAllViews();
        final String[] tab = moreTabs.get(moreTab);
        if (tab[1] == null) {
            moreHint.setText(tab[2] + " · " + LibraryUi.games(similar.size()));
            for (Library.Game g : similar) add(moreItems, moreCover(g), 24);
            return;
        }
        GameData.Shelf s = shelves.get(tab[1]);
        if (s == null) {
            moreHint.setText("Asking your server…");
            final int want = moreTab, rid = romId;
            final String b = base;
            Library.WORK.execute(() -> {
                final GameData.Shelf got = GameData.shelf(b, tab[1], rid);
                runOnUiThread(() -> {
                    if (isFinishing() || rid != romId) return; // another game's page by now
                    shelves.put(tab[1], got);
                    if (moreTab == want) keepFocus(this::fillMore);
                });
            });
            return;
        }
        int total = s.total > 0 ? Math.max(0, s.total - 1) : s.games.size(); // not counting this game
        moreHint.setText(tab[2] + " · " + LibraryUi.games(total));
        if (s.games.isEmpty()) {
            TextView none = ui.text("No other games here on your server.", 19, LibraryUi.MUTED, 400);
            none.setPadding(in, ui.px(20), 0, ui.px(20));
            moreItems.addView(none);
            return;
        }
        for (int i = 0; i < Math.min(7, s.games.size()); i++) add(moreItems, moreCover(s.games.get(i)), 24);
        if (s.total < 0 || total > Math.min(7, s.games.size())) {
            View all = ui.viewAll("All", s.total > 0 ? String.format(Locale.US, "%,d", total) : null, 202, 272, 14,
                    () -> startActivity(GamesActivity.all(this, tab[0], tab[3], tab[1], "name")));
            name(all, "more:all:" + tab[1]);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ui.px(202), ui.px(272));
            l.topMargin = in;
            l.leftMargin = ui.px(24) - in;
            moreItems.addView(all, l);
        }
    }

    private View moreCover(final Library.Game g) {
        String how = Library.isStreamed(g.platform) ? "Streamed" : Library.worksOnThisTv(g.platform) ? "On " + Device.here(this) : "";
        String marks = langOnly(g.marks);
        String second = marks.isEmpty() ? how : how.isEmpty() ? marks : marks + " · " + how;
        return gameCover(g, UiPrefs.coverTitles(this) ? g.name : null, second, null, () -> Library.openPage(this, g.id),
                () -> Library.play(this, store, g), true, "more");
    }

    // ---- shared pieces --------------------------------------------------------------------------------

    /** A section: a coloured icon tile, the title (30/700) and a hint, 96 from the sides. row: a sideways row follows. */
    private LinearLayout section(Icons.Icon icon, int color, String title, String hint, boolean row) {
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
    private int sectionGap() {
        return ui.px(page.getChildCount() <= 1 ? 10 : 30);
    }

    private View iconTile(Icons.Icon icon, int color) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.draw(icon, color, ui.px(24)));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setPadding(ui.px(10), ui.px(10), ui.px(10), ui.px(10)); // 24 in 44: icons have no size of their own
        iv.setBackground(ui.round(Look.tint(color), 14));
        iv.setLayoutParams(new LinearLayout.LayoutParams(ui.px(44), ui.px(44)));
        return iv;
    }

    /** The sideways row under a section's head (items laid out with the ring's room; scrolls to the screen's edges). */
    private LinearLayout strip(LinearLayout sec) {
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
    private void add(LinearLayout items, View v, float gap) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p
                : p != null ? new LinearLayout.LayoutParams(p.width, p.height) : LibraryUi.wrap();
        l.leftMargin = items.getChildCount() == 0 ? 0 : ui.px(gap) - 2 * in;
        items.addView(v, l);
    }

    /** A picture tile with the ring's room around it (save states, screenshots). */
    private FrameLayout picture(float w, float h, String path) {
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
    private void tag(FrameLayout box, String s) {
        TextView t = ui.text(s, 14, LibraryUi.TEXT, 700);
        t.setGravity(Gravity.CENTER);
        t.setPadding(ui.px(9), 0, ui.px(9), 0);
        GradientDrawable g = ui.round(Look.BADGE_BG, 8); // rgba(12,10,16,.82)
        g.setStroke(Math.max(1, ui.px(1)), Look.WHITE_14);
        t.setBackground(g);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(28), Gravity.TOP | Gravity.START);
        l.setMargins(in + ui.px(10), in + ui.px(10), 0, 0);
        box.addView(t, l);
    }

    /** A tile with two lines under it: covers 20/500 and 18 (10 and 4 apart), save states 19/500 and 17 (10 and 3). */
    private LinearLayout tile(View box, String first, String second, float w, boolean cover) {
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
     * Hold OK: the quick menu; Y on a controller: play at once. quickMenu false: hold OK opens this page's ··· menu.
     */
    private View gameCover(final Library.Game g, String first, String second, String tagText, Runnable open, Runnable quickPlay,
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
        ui.badges(marks, g);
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

    /** Flags and languages as the cover-language setting wants them. */
    private String langOnly(String marks) {
        int mode = UiPrefs.coverLanguage(this);
        if (marks == null || mode == UiPrefs.LANG_OFF) return "";
        if (mode == UiPrefs.LANG_ONLY) {
            String s = marks.replaceAll("[\\x{1F1E6}-\\x{1F1FF}\\x{1F30D}-\\x{1F30F}]", "").trim();
            return s.replaceFirst("^·\\s*", "").trim();
        }
        return marks;
    }

    // ---- facts ----------------------------------------------------------------------------------------

    /** "🇺🇸 USA · EN": the first region and language. */
    private String place() {
        List<String> regions = strings(rom.optJSONArray("regions")), langs = strings(rom.optJSONArray("languages"));
        if (regions.isEmpty() && langs.isEmpty()) return "";
        String flag = regions.isEmpty() ? "" : langOnly(Library.marks(arr(regions.get(0)), null));
        StringBuilder sb = new StringBuilder();
        if (!regions.isEmpty()) {
            if (!flag.isEmpty() && !flag.equalsIgnoreCase(regions.get(0)) && !flag.equalsIgnoreCase(regions.get(0).substring(0, Math.min(3, regions.get(0).length()))))
                sb.append(flag).append(' ');
            sb.append(regions.get(0));
        }
        if (!langs.isEmpty()) {
            String l = langs.get(0);
            sb.append(sb.length() > 0 ? " · " : "").append(l.length() > 2 ? l.substring(0, 2).toUpperCase(Locale.US) : l.toUpperCase(Locale.US));
        }
        return sb.toString();
    }

    private static JSONArray arr(String s) {
        JSONArray a = new JSONArray();
        a.put(s);
        return a;
    }

    /** Release dates are calendar days (UTC midnight): don't shift them into the TV's time zone. */
    private static java.text.SimpleDateFormat utc(String pattern) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f;
    }

    private static String hours(long seconds) {
        long h = Math.round(seconds / 3600.0);
        return h < 1 ? "< 1 h" : h + " h";
    }

    private static double parse(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    /** "tonight, 8:40 PM" / "yesterday, 11:46 PM" / "Nov 29, 11:46 PM" (capital: as a tile's first line). */
    static String friendly(long t, boolean capital) {
        if (t <= 0) return "";
        Calendar now = Calendar.getInstance(), c = Calendar.getInstance();
        c.setTimeInMillis(t);
        String time = new java.text.SimpleDateFormat("h:mm a", Locale.US).format(new java.util.Date(t));
        String day;
        if (now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) {
            day = c.get(Calendar.HOUR_OF_DAY) >= 17 ? "tonight" : "today";
        } else {
            Calendar y = Calendar.getInstance();
            y.add(Calendar.DAY_OF_YEAR, -1);
            if (y.get(Calendar.YEAR) == c.get(Calendar.YEAR) && y.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) day = "yesterday";
            else day = new java.text.SimpleDateFormat(now.get(Calendar.YEAR) == c.get(Calendar.YEAR) ? "MMM d" : "MMM d, yyyy", Locale.US)
                    .format(new java.util.Date(t));
        }
        String s = day + ", " + time;
        return capital ? Character.toUpperCase(s.charAt(0)) + s.substring(1) : s;
    }

    private List<String> meta(String key) {
        JSONObject m = rom.optJSONObject("metadatum");
        return new ArrayList<>(new LinkedHashSet<>(strings(m == null ? null : m.optJSONArray(key))));
    }

    private static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i, "");
            if (!s.trim().isEmpty() && !"null".equals(s)) out.add(s.trim());
        }
        return out;
    }

    private static List<String> one(String s) {
        List<String> l = new ArrayList<>();
        l.add(s);
        return l;
    }

    private long released() {
        JSONObject m = rom.optJSONObject("metadatum");
        long t = m == null ? 0 : m.optLong("first_release_date");
        if (t > 0 && t < 100_000_000_000L) t *= 1000; // seconds
        if (t <= 0) {
            JSONObject igdb = rom.optJSONObject("igdb_metadata");
            t = igdb == null ? 0 : igdb.optLong("first_release_date") * 1000;
        }
        return t;
    }

    private String playerCount() {
        JSONObject m = rom.optJSONObject("metadatum");
        String pc = m == null || m.isNull("player_count") ? "" : m.optString("player_count", "");
        return "null".equals(pc) ? "" : pc;
    }

    private int maxPlayers() {
        JSONObject lb = rom.optJSONObject("launchbox_metadata");
        int max = lb == null ? 0 : lb.optInt("max_players");
        if (max > 0) return max;
        String pc = playerCount().replaceAll("[^0-9-]", "");
        try { return pc.contains("-") ? Integer.parseInt(pc.substring(pc.lastIndexOf('-') + 1)) : pc.isEmpty() ? 0 : Integer.parseInt(pc); }
        catch (Exception e) { return 0; }
    }

    private String players() {
        String pc = playerCount();
        JSONObject lb = rom.optJSONObject("launchbox_metadata");
        int max = lb == null ? 0 : lb.optInt("max_players");
        if (max > 1) return "Up to " + max + " players";
        if (max == 1 || "1".equals(pc)) return "1 player";
        if (!pc.isEmpty()) return pc + " players";
        return "";
    }

    private List<String> ages() {
        List<String> out = new ArrayList<>();
        JSONObject igdb = rom.optJSONObject("igdb_metadata");
        JSONArray a = igdb == null ? null : igdb.optJSONArray("age_ratings");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String cat = RommApi.str(o, "category"), r = RommApi.str(o, "rating");
            if (!r.isEmpty() && (cat.equalsIgnoreCase("ESRB") || cat.equalsIgnoreCase("PEGI"))) out.add(cat.toUpperCase(Locale.US) + " " + r);
        }
        return out;
    }

    private static String size(long bytes) {
        if (bytes <= 0) return "";
        return bytes >= 1L << 30 ? String.format(Locale.US, "%.2f GB", bytes / (double) (1L << 30))
                : String.format(Locale.US, "%d MB", Math.max(1, bytes >> 20));
    }

    /** "1 file · 1.35 GB · .rvz" */
    private String files() {
        List<String> out = new ArrayList<>();
        JSONArray f = rom.optJSONArray("files");
        int n = f == null ? 0 : f.length();
        if (n > 0) out.add(n > 1 ? n + " files" : "1 file");
        String s = size(rom.optLong("fs_size_bytes"));
        if (!s.isEmpty()) out.add(s);
        String ext = rom.isNull("fs_extension") ? "" : rom.optString("fs_extension", "");
        if (!ext.isEmpty()) out.add("." + ext.toLowerCase(Locale.US));
        return TextUtils.join(" · ", out);
    }

    // ---- focus and keys ---------------------------------------------------------------------------------

    @Override
    protected void onPause() {
        if (trailer != null) trailer.close(); // no trailer sound behind a game or the TV's home (a waiting reload follows)
        if (SavePictureUpload.listener == savesChanged) SavePictureUpload.listener = null;
        super.onPause();
    }

    /**
     * This game's saves on RomM changed after a game you hosted ended (RomM filed its in-game save and save state a few
     * seconds after you came back here, or the save got the game's last picture): the page reads them again.
     */
    private final SavePictureUpload.Listener savesChanged = id -> runOnUiThread(() -> {
        if (id == romId && loadedOnce && !isFinishing()) load(false);
    });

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
        if (back != null && back != to && back.isShown() && sectionOf(from) != sec && isInside(back, sec)
                && !isInsideTag(to, "tabs") && !isInsideTag(back, "tabs")) to = back;
        to.requestFocus();
    }

    private static boolean isInsideTag(View v, String tag) {
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (tag.equals(((View) p).getTag())) return true;
        return false;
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
