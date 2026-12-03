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
 * Arcade TV's own game page (board "GamePage"): a banner with the box art, the title, facts and scores, Play /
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

    // filled in after the page is up
    private List<JSONObject> versionDetails;
    private LibraryActivity.Playing playing;
    private final Map<String, GameData.Shelf> shelves = new HashMap<>();
    private int moreTab;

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

    private void showWait() {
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
            versionDetails = null;
            playing = null;
            shelves.clear();
            moreTab = 0;
            showWait();
            load(true);
        }
    }

    // ---- data ---------------------------------------------------------------------------------------

    private void load(final boolean first) {
        final Store.Server s = store.active();
        final int want = romId;
        Library.WORK.execute(() -> {
            final GameData d = GameData.load(s, want, first);
            runOnUiThread(() -> {
                if (isFinishing() || want != romId) return;
                if (d == null) { if (first) fail(); return; }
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
                if (first) { similar.clear(); similar.addAll(d.similar); }
                loadedOnce = true;
                render(first);
                if (first) later();
            });
        });
    }

    /** Other versions' details and who plays this game right now: after the page is up. */
    private void later() {
        final String b = base;
        final int want = romId;
        final JSONArray sib = rom.optJSONArray("sibling_roms");
        final boolean st = streamed();
        Library.WORK.execute(() -> {
            final List<JSONObject> v = sib == null || sib.length() == 0 ? new ArrayList<>() : GameData.versions(b, sib, 8);
            final LibraryActivity.Playing p = st ? GameData.playing(b, want) : null;
            runOnUiThread(() -> {
                if (isFinishing() || want != romId) return;
                versionDetails = v;
                playing = p;
                fillVersions();
                fillJoin();
            });
        });
    }

    private void fail() {
        root.removeAllViews();
        scroll = null;
        TextView t = ui.text("Couldn't load this game from your server.", 26, LibraryUi.MUTED, false);
        root.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    // ---- what plays where ---------------------------------------------------------------------------

    private String slug() { return rom.optString("platform_slug"); }

    private boolean streamed() { return Library.isStreamed(slug()) || (data != null && data.streamed); }

    private boolean onTv() { return Library.worksOnThisTv(slug()); }

    private String serverName() {
        Store.Server s = store.active();
        return s == null || s.name == null || s.name.trim().isEmpty() || s.name.matches("[0-9.:]+") ? "your server" : s.name.trim();
    }

    private String emulatorName() {
        String emu = Library.emulator(slug());
        if (emu.isEmpty() && data != null) emu = data.emulatorLabel;
        return emu;
    }

    private String howLine() {
        String emu = emulatorName();
        if (streamed() && onTv()) return "Streams from " + serverName() + (emu.isEmpty() ? "" : " (" + emu + ")")
                + ": best picture and sound. It can also run right here on this TV.";
        if (streamed()) return "Streams from " + serverName() + ": " + (emu.isEmpty() ? "the emulator" : emu)
                + " runs it there, picture and sound come to this TV, your controller goes back.";
        if (onTv()) return "Plays on this TV: the game runs right here in RomM's browser player, nothing is streamed.";
        if (Library.playsOnTv(slug())) return "This console's emulator is too big for this TV, and your server doesn't stream it.";
        return "This console doesn't play on a TV yet: your server doesn't stream it and there's no browser player for it.";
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
        View had = getCurrentFocus();
        String hadKey = had == null ? null : keyOf.get(had);
        if (trailer != null && trailer.showing()) trailer.close();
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
            page.post(() -> { if (scroll == mine && !isFinishing()) lower(); });
        } else lower();

        if (first || hadKey == null) {
            if (firstFocus != null) firstFocus.requestFocus();
        } else {
            View again = byKey.get(hadKey);
            if (again != null && again.isShown()) again.requestFocus(); else if (firstFocus != null) firstFocus.requestFocus();
        }
        if (!first) scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    private void lower() {
        states();
        screenshots();
        about();
        versions();
        moreFrom();
    }

    // ---- banner -------------------------------------------------------------------------------------

    private LinearLayout joinLine;

    private View hero() {
        FrameLayout hero = new FrameLayout(this);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        hero.setMinimumHeight(ui.px(560));
        ImageView back = new ImageView(this);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.setAlpha(0.6f);
        JSONArray shots = rom.optJSONArray("merged_screenshots");
        String bg = shots != null && shots.length() > 0 ? shots.optString(0) : rom.optString("path_cover_large");
        Library.picture(this, back, bg, ui.px(960), ui.px(540));
        hero.addView(back, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(620)));
        View side = new View(this);
        side.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF50C0B0F, 0xEB0C0B0F, 0x990C0B0F, 0x330C0B0F}));
        hero.addView(side, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(620)));
        View fade = new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x000C0B0F, 0x000C0B0F, 0x990C0B0F, Look.PAGE}));
        hero.addView(fade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(620)));

        LinearLayout row = new LinearLayout(this);
        row.setPadding(ui.px(96), ui.px(96), ui.px(96), ui.px(24));
        row.setClipChildren(false);
        row.setClipToPadding(false);

        // the box art (its name on it when RomM has no picture)
        FrameLayout poster = new FrameLayout(this);
        poster.setBackground(ui.round(LibraryUi.CHIP, 18));
        poster.setClipToOutline(true);
        poster.setOutlineProvider(ui.outline(18));
        poster.setElevation(ui.px(14));
        String cover = rom.isNull("path_cover_large") ? "" : rom.optString("path_cover_large", "");
        if (cover.isEmpty()) {
            TextView t = ui.text(rom.optString("name"), 28, LibraryUi.TEXT, 700);
            t.setPadding(ui.px(20), 0, ui.px(20), ui.px(22));
            poster.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        } else {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Library.picture(this, iv, cover, ui.px(320), ui.px(448));
            poster.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        row.addView(poster, new LinearLayout.LayoutParams(ui.px(320), ui.px(448)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setClipChildren(false);
        info.setClipToPadding(false);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = ui.px(56);
        row.addView(info, il);

        // CONSOLE · YEAR
        StringBuilder eye = new StringBuilder(platformName());
        long released = released();
        if (released > 0) eye.append(" · ").append(utc("yyyy").format(new java.util.Date(released)));
        LinearLayout.LayoutParams el = LibraryUi.wrap();
        el.topMargin = ui.px(6);
        info.addView(ui.eyebrow(eye.toString()), el);
        String name = rom.optString("name");
        TextView title = ui.text(name, name.length() > 30 ? 60 : 72, LibraryUi.TEXT, 700);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLetterSpacing(-0.015f);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(10);
        info.addView(title, tl);

        // facts and scores
        LinearLayout chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        List<String> genres = meta("genres");
        if (!genres.isEmpty()) heroChip(chips, TextUtils.join(" · ", genres.subList(0, Math.min(2, genres.size()))));
        String players = players();
        if (!players.isEmpty()) heroChip(chips, players);
        String place = place();
        if (!place.isEmpty()) heroChip(chips, place);
        List<String> ages = ages();
        if (!ages.isEmpty()) heroChip(chips, ages.get(0));
        View scores = scores();
        if (scores != null) {
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(38));
            if (chips.getChildCount() > 0) sl.leftMargin = ui.px(10);
            chips.addView(scores, sl);
        }
        if (chips.getChildCount() > 0) {
            LinearLayout.LayoutParams cl = LibraryUi.wrap();
            cl.topMargin = ui.px(16);
            info.addView(chips, cl);
        }

        String summary = rom.isNull("summary") ? "" : rom.optString("summary", "");
        if (!summary.isEmpty()) {
            TextView sm = ui.text(summary.replaceAll("\\s+", " "), 20, LibraryUi.MUTED, 400);
            sm.setLineSpacing(0, 1.4f);
            sm.setMaxLines(2);
            sm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sml = new LinearLayout.LayoutParams(ui.px(1100), ViewGroup.LayoutParams.WRAP_CONTENT);
            sml.topMargin = ui.px(16);
            info.addView(sm, sml);
        }

        // Play / Resume, Trailer, Manual, favorite, ···
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setClipChildren(false);
        buttons.setClipToPadding(false);
        TextView play = playButton();
        name(play, "play");
        holdForMore(play);
        buttons.addView(play);
        firstFocus = play;
        final String video = rom.isNull("youtube_video_id") ? "" : rom.optString("youtube_video_id", "");
        if (!video.isEmpty()) {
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
        if (favoritesId > 0) {
            ImageView heart = new ImageView(this);
            heart.setImageDrawable(favorite ? Icons.drawFilled(Icons.I.HEART, Look.RED, ui.px(26)) : Icons.draw(Icons.I.HEART, LibraryUi.TEXT, ui.px(26)));
            heart.setScaleType(ImageView.ScaleType.CENTER);
            heart.setBackground(Look.control(this, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
            Look.noShadow(heart);
            ui.lift(heart);
            heart.setContentDescription(favorite ? "Remove from favorites" : "Add to favorites");
            ui.clickable(heart, this::toggleFavorite);
            name(heart, "favorite");
            holdForMore(heart);
            int hs = ui.px(76) + 2 * in;
            heart.setLayoutParams(new LinearLayout.LayoutParams(hs, hs));
            addAction(buttons, heart);
        }
        TextView more = ui.moreButton("···", this::openMore);
        more.setContentDescription("More");
        name(more, "more");
        addAction(buttons, more);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(22) - in;
        bl.leftMargin = -in;
        info.addView(buttons, bl);

        // who can join, in plain words
        joinLine = new LinearLayout(this);
        joinLine.setGravity(Gravity.CENTER_VERTICAL);
        joinLine.setClipChildren(false);
        joinLine.setClipToPadding(false);
        LinearLayout.LayoutParams jl = LibraryUi.wrap();
        jl.topMargin = ui.px(14) - in;
        info.addView(joinLine, jl);
        fillJoin();

        hero.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hero.setTag("hero");
        return hero;
    }

    private String platformName() {
        String platform = rom.isNull("platform_custom_name") ? "" : rom.optString("platform_custom_name", "");
        if (platform.isEmpty()) platform = rom.optString("platform_display_name", slug());
        return platform;
    }

    private void addAction(LinearLayout row, View v) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p : LibraryUi.wrap();
        l.leftMargin = ui.px(14) - 2 * in;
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

    private void heroChip(LinearLayout row, String s) {
        TextView t = ui.text(s, 18, Look.SOFT, 400);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(14), 0, ui.px(14), 0);
        t.setBackground(chipFace());
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(38));
        if (row.getChildCount() > 0) l.leftMargin = ui.px(10);
        row.addView(t, l);
    }

    /** IGDB score, LaunchBox stars, How Long To Beat: one pill, only what RomM has. */
    private View scores() {
        LinearLayout p = new LinearLayout(this);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(ui.px(6), 0, ui.px(14), 0);
        p.setBackground(chipFace());
        JSONObject igdb = rom.optJSONObject("igdb_metadata");
        double igdbRating = igdb == null ? 0 : parse(igdb.optString("total_rating"));
        if (igdbRating > 0) {
            TextView n = ui.text(String.valueOf(Math.round(igdbRating)), 16, Look.GREEN_TEXT, 700);
            n.setGravity(Gravity.CENTER);
            n.setPadding(ui.px(9), 0, ui.px(9), 0);
            n.setBackground(ui.round(Look.GREEN, LibraryUi.PILL));
            p.addView(n, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(26)));
            scoreText(p, null, "IGDB");
        }
        JSONObject lb = rom.optJSONObject("launchbox_metadata");
        double community = lb == null ? 0 : lb.optDouble("community_rating", 0);
        if (community > 0) {
            scoreDivider(p);
            p.addView(ui.iconView(Icons.I.STAR, Look.AMBER, 18));
            scoreText(p, String.format(Locale.US, "%.1f", community), "LaunchBox");
        }
        JSONObject hltb = rom.optJSONObject("hltb_metadata");
        long story = hltb == null ? 0 : hltb.optLong("main_story"), all = hltb == null ? 0 : hltb.optLong("completionist");
        if (story > 0 || all > 0) {
            scoreDivider(p);
            p.addView(ui.iconView(Icons.I.CLOCK, Look.LAVENDER, 18));
            if (story > 0) scoreText(p, hours(story), "story");
            if (all > 0) scoreText(p, hours(all), "for 100%");
        }
        if (p.getChildCount() == 0) return null;
        if (igdbRating <= 0) p.setPadding(ui.px(14), 0, ui.px(14), 0); // the green score sits close to the edge, text doesn't
        return p;
    }

    private void scoreText(LinearLayout p, String value, String label) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (value != null) {
            sb.append(value);
            sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(17)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(LibraryUi.TEXT), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ");
        }
        sb.append(label);
        TextView t = ui.text("", 16, LibraryUi.MUTED, 400);
        t.setText(sb);
        t.setSingleLine(true);
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.leftMargin = ui.px(p.getChildCount() == 0 ? 0 : 8);
        p.addView(t, l);
    }

    private void scoreDivider(LinearLayout p) {
        if (p.getChildCount() == 0) return;
        View d = new View(this);
        d.setBackgroundColor(Look.WHITE_14);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Math.max(1, ui.px(1)), ui.px(18));
        l.leftMargin = ui.px(12);
        l.rightMargin = ui.px(12);
        p.addView(d, l);
    }

    /** "Resume · from tonight, 8:40 PM": straight into the newest save state (the start screen only when there's a choice). */
    private TextView playButton() {
        boolean st = streamed(), tv = onTv();
        JSONObject u = rom.optJSONObject("rom_user");
        boolean played = u != null && !u.isNull("last_played");
        String label, sub;
        Runnable go;
        int role = LibraryUi.PRIMARY;
        if (st) {
            JSONObject newest = pickableStates.isEmpty() ? null : pickableStates.get(0);
            long saveAt = newestSave();
            if (newest != null && saveAt <= GameData.when(newest) + 120_000L) {
                final int id = newest.optInt("id");
                label = "Resume";
                sub = "from " + friendly(GameData.when(newest), false);
                go = () -> Library.playStream(this, store, romId, id);
            } else if (newest != null) {
                // an in-game save is newer than the newest state: the start screen says so and lets you pick
                label = "Resume";
                sub = "pick where to start";
                go = () -> Library.playStream(this, store, romId, 0);
            } else {
                label = played ? "Resume" : "Play";
                sub = "streams from " + serverName();
                go = () -> Library.playStream(this, store, romId, 0);
            }
        } else if (tv) {
            label = "Play on this TV";
            sub = "runs right here";
            go = () -> Library.playOnTv(this, romId);
        } else {
            label = "Can't play here";
            sub = null;
            role = LibraryUi.SECONDARY;
            go = () -> Toasts.show(this, howLine(), Toasts.INFO, 3500);
        }
        TextView b = ui.button(role, label, st || tv ? Icons.I.PLAY : Icons.I.LOCK, LibraryUi.S_76, go);
        if (sub != null) ui.buttonSuffix(b, "· " + sub);
        return b;
    }

    /** The newest in-game save's time (0: none). */
    private long newestSave() {
        long t = 0;
        JSONArray saves = rom.optJSONArray("user_saves");
        for (int i = 0; saves != null && i < saves.length(); i++) {
            JSONObject s = saves.optJSONObject(i);
            if (s != null) t = Math.max(t, GameData.when(s));
        }
        return t;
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
            text = open ? who + (multi ? "friends on your server can join as players" : "friends on your server can watch and talk while you play")
                    : who + "only you while it's closed";
            dot = open ? Look.GREEN : Look.FAINT;
        } else if (onTv()) {
            text = "Plays right here on this TV: nothing is streamed, so others can't join";
            dot = Look.LAVENDER;
        } else {
            text = howLine();
            dot = Look.RED;
        }
        if (playing != null) {
            text = playing.host + " is playing this now" + (playing.joinable ? ": you can join" : "");
            dot = Look.GREEN;
        }
        View d = new View(this);
        d.setBackground(Look.oval(dot));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ui.px(12), ui.px(12));
        dl.leftMargin = in;
        joinLine.addView(d, dl);
        TextView t = ui.text(text, 19, Look.SOFT, 400);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(ui.px(820));
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(12);
        joinLine.addView(t, tl);
        if (st) {
            View sw = othersSwitch(open);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(46) + 2 * in);
            sl.leftMargin = ui.px(14) - in;
            joinLine.addView(sw, sl);
        }
        if (playing != null && playing.joinable) {
            final LibraryActivity.Playing p = playing;
            TextView j = ui.button(LibraryUi.JOIN, "Join " + p.host, null, LibraryUi.S_46, () -> PlayingWatch.join(this, p, base));
            name(j, "join");
            addAction(joinLine, j);
        } else if (playing != null && PlayingWatch.canAsk(playing)) {
            final LibraryActivity.Playing p = playing;
            TextView j = ui.button(LibraryUi.ASK, "Ask " + p.host + " to join", null, LibraryUi.S_46, () -> PlayingWatch.ask(this, p));
            name(j, "ask");
            addAction(joinLine, j);
        }
    }

    /** "Others can join  [switch] Open": the setting for every game you start (Settings > Streaming has it too). */
    private View othersSwitch(boolean open) {
        final LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(ui.px(16) + in, 0, ui.px(12) + in, 0);
        c.setBackground(Look.control(this, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(c);
        c.addView(ui.iconView(Icons.I.PEOPLE, LibraryUi.TEXT, 20));
        TextView l = ui.text("Others can join", 18, LibraryUi.TEXT, 400);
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
            c.postDelayed(() -> { View f = getCurrentFocus(); fillJoin(); View again = byKey.get("others"); if (f == c && again != null) again.requestFocus(); }, 260);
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
        if (st) {
            labels.add("Pick a save to start from"); icons.add(Icons.I.LOAD);
            notes.add(pickableStates.isEmpty() ? null : pickableStates.size() + (pickableStates.size() == 1 ? " save state" : " save states"));
            runs.add(() -> Library.playStream(this, store, romId, 0));
            if (!pickableStates.isEmpty()) {
                labels.add("Start fresh"); icons.add(Icons.I.PLAY); notes.add("from the start screen");
                runs.add(() -> Library.playStream(this, store, romId, 0));
            }
        }
        if (st && tv) {
            labels.add("Play on this TV instead"); icons.add(Icons.I.TV); notes.add("runs here, nothing streamed");
            runs.add(() -> Library.playOnTv(this, romId));
        }
        labels.add("Add to a collection"); icons.add(Icons.I.BOOKMARKS);
        int n = inCollections();
        notes.add(n == 0 ? null : "in " + n + " of yours");
        runs.add(this::pickCollections);
        labels.add(hidden ? "Show this game again" : "Hide this game"); icons.add(Icons.I.LOCK); notes.add(null);
        runs.add(this::hideOrShow);
        labels.add("Open in RomM"); icons.add(Icons.I.WEB); notes.add("RomM's own page for this game");
        runs.add(() -> Library.openRoute(this, "/rom/" + romId));
        Dlg.Builder b = Ui.dialog(this, rom.optString("name"))
                .setItems(labels.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> runs.get(w).run())
                .setItemNotes(notes.toArray(new String[0]));
        if (!hidden) b.setDangerItem(labels.indexOf("Hide this game"));
        b.show();
    }

    private void hideOrShow() {
        if (hidden) {
            hidden = false;
            saveProps("Shown again in your library");
            return;
        }
        Dlg.confirm(this, "Hide " + rom.optString("name") + "?",
                "It leaves your library lists in RomM, on every device. This page's ··· menu shows it again.",
                "Cancel", "Hide", true, () -> {
                    hidden = true;
                    saveProps("Hidden from your library lists");
                });
    }

    // ---- save states --------------------------------------------------------------------------------

    private void states() {
        if (pickableStates.isEmpty()) return;
        LinearLayout sec = section(Icons.I.SAVE, Look.GREEN, "Your save states", "OK starts the game from one", true);
        LinearLayout items = strip(sec);
        for (int i = 0; i < Math.min(12, pickableStates.size()); i++) {
            JSONObject st = pickableStates.get(i);
            final int id = st.optInt("id");
            JSONObject shot = st.optJSONObject("screenshot");
            FrameLayout box = picture(326, 184, shot == null ? "" : shot.optString("download_path"));
            if (i == 0) tag(box, "Newest");
            ui.clickable(box, () -> Library.playStream(this, store, romId, id));
            holdForMore(box);
            name(box, "state" + id);
            LinearLayout col = tile(box, friendly(GameData.when(st), true), slotName(st), 326);
            add(items, col, 24);
        }
        page.addView(sec);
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

    private void screenshots() {
        final JSONArray shots = rom.optJSONArray("merged_screenshots");
        if (shots == null || shots.length() == 0) return;
        LinearLayout sec = section(Icons.I.PICTURE, Look.BLUE, "Screenshots", "OK opens them full screen", true);
        LinearLayout items = strip(sec);
        for (int i = 0; i < shots.length(); i++) {
            final int idx = i;
            FrameLayout box = picture(326, 184, shots.optString(i));
            ui.clickable(box, () -> showShots(shots, idx));
            holdForMore(box);
            name(box, "shot" + i);
            add(items, box, 24);
        }
        page.addView(sec);
    }

    /** Full screen: left / right to page, Back to close. */
    private void showShots(final JSONArray shots, int start) {
        final Dialog d = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(0xFF000000);
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.px(20), ui.px(10), ui.px(24), ui.px(10));
        bar.setBackground(ui.round(Look.HERO_CHIP, LibraryUi.PILL));
        bar.addView(ui.key("Left Right"));
        final TextView count = ui.text("", 20, Look.SOFT, 400);
        bar.addView(count);
        TextView back = ui.key("Back");
        ((LinearLayout.LayoutParams) back.getLayoutParams()).leftMargin = ui.px(32);
        bar.addView(back);
        bar.addView(ui.text("Close", 20, Look.SOFT, 400));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = ui.px(40);
        box.addView(bar, bl);
        final int[] at = {start};
        final int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        final Runnable show = () -> {
            Library.picture(this, iv, shots.optString(at[0]), w, h);
            count.setText("Screenshot " + (at[0] + 1) + " of " + shots.length());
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
            at[0] = (at[0] + step + shots.length()) % shots.length();
            show.run();
            return true;
        });
        d.show();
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
        LinearLayout sec = section(Icons.I.INFO, Look.LAVENDER, "About this game", "OK on any value shows the games that share it", false);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setBackground(ui.round(LibraryUi.CARD, 24));
        card.setPadding(ui.px(36), ui.px(30), ui.px(36), ui.px(30));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = ui.px(96);
        cl.rightMargin = ui.px(96);
        cl.topMargin = ui.px(20);
        sec.addView(card, cl);

        // description
        String summary = rom.isNull("summary") ? "" : rom.optString("summary", "").trim();
        if (!summary.isEmpty()) {
            card.addView(label("Description"));
            TextView t = ui.text(summary, 21, LibraryUi.TEXT, 400);
            t.setLineSpacing(0, 1.45f);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ui.px(1540), ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.topMargin = ui.px(12);
            card.addView(t, tl);
            divider(card);
        }

        // you and this game: saved in RomM, the same on every device
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("You and this game"));
        String played = playedLine();
        if (!played.isEmpty()) {
            ImageView clock = ui.iconView(Icons.I.CLOCK, Look.LAVENDER, 18);
            LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ui.px(18), ui.px(18));
            kl.leftMargin = ui.px(18);
            head.addView(clock, kl);
            TextView pl = ui.text("", 18, LibraryUi.SOFT, 400);
            pl.setText(boldFirst(played));
            LinearLayout.LayoutParams pll = LibraryUi.wrap();
            pll.leftMargin = ui.px(8);
            head.addView(pl, pll);
        }
        card.addView(head);
        LinearLayout mine = new LinearLayout(this);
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
        LinearLayout.LayoutParams ml = LibraryUi.wrap();
        ml.topMargin = ui.px(14) - in;
        ml.leftMargin = -in;
        card.addView(mine, ml);
        divider(card);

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
        if (!players.isEmpty()) {
            String pc = playerCount();
            cells.add(cell("Players", pc.isEmpty() ? plain(players) : chips(one(players), v -> "player_counts=" + Library.enc(pc), "Players")));
        }
        long released = released();
        if (released > 0) cells.add(cell("Released", plain(utc("yyyy").format(new java.util.Date(released)) + "   "
                + utc("MMMM d").format(new java.util.Date(released)))));
        List<String> regions = strings(rom.optJSONArray("regions"));
        if (!regions.isEmpty()) {
            List<String> langs = strings(rom.optJSONArray("languages"));
            String shown = regions.get(0) + (langs.isEmpty() ? "" : " · " + langs.get(0));
            final String region = regions.get(0);
            cells.add(cell("Region · language", chips(one(shown),v -> "regions=" + Library.enc(region), "Region")));
        }
        List<String> ages = ages();
        if (!ages.isEmpty()) cells.add(cell("Age rating", plain(TextUtils.join(" · ", ages))));
        LinearLayout line = null;
        for (int i = 0; i < cells.size(); i++) {
            if (i % 3 == 0) {
                line = new LinearLayout(this);
                line.setClipChildren(false);
                line.setClipToPadding(false);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = ui.px(i == 0 ? 0 : 22);
                card.addView(line, ll);
            }
            line.addView(cells.get(i), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        while (line != null && line.getChildCount() < 3) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));

        // also known as · files · added · how it plays
        List<String> foot = new ArrayList<>();
        LinkedHashSet<String> aka = new LinkedHashSet<>(strings(rom.optJSONArray("alternative_names")));
        JSONObject igdb = rom.optJSONObject("igdb_metadata");
        if (igdb != null) aka.addAll(strings(igdb.optJSONArray("alternative_names")));
        aka.remove(rom.optString("name"));
        if (!aka.isEmpty()) foot.add("Also known as " + TextUtils.join(", ", new ArrayList<>(aka).subList(0, Math.min(3, aka.size()))));
        String files = files();
        if (!files.isEmpty()) foot.add(files);
        long added = StreamScreens.isoTime(RommApi.str(rom, "created_at"));
        if (added > 0) foot.add("Added to your library " + new java.text.SimpleDateFormat("MMM d, yyyy", Locale.US).format(new java.util.Date(added)));
        foot.add(howLine());
        if (cells.size() > 0) divider(card);
        TextView f = ui.text(TextUtils.join("     ·     ", foot), 18, LibraryUi.MUTED, 400);
        f.setLineSpacing(0, 1.4f);
        card.addView(f);
        page.addView(sec);
    }

    private TextView label(String s) {
        TextView t = ui.text(s, 15, LibraryUi.DIM, 700);
        Look.caps(t, .14f);
        return t;
    }

    private void divider(LinearLayout card) {
        View d = new View(this);
        d.setBackgroundColor(Look.HBAR_LINE);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.px(1)));
        l.topMargin = ui.px(24);
        l.bottomMargin = ui.px(24);
        card.addView(d, l);
    }

    private void addChip(LinearLayout row, View v) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p : LibraryUi.wrap();
        l.leftMargin = ui.px(10) - 2 * in;
        row.addView(v, l);
    }

    private static CharSequence boldFirst(String s) {
        SpannableStringBuilder sb = new SpannableStringBuilder(s);
        int sp = s.indexOf(" played");
        if (sp > 0) {
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, sp, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(Look.TEXT), 0, sp, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** "12 h played · last tonight" (what RomM knows of it). */
    private String playedLine() {
        List<String> parts = new ArrayList<>();
        long ms = data == null ? -1 : data.playedMs;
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

    private View plain(String s) {
        TextView t = ui.text(s, 19, LibraryUi.TEXT, 400);
        t.setPadding(0, ui.px(10), 0, ui.px(10));
        return t;
    }

    private View chips(List<String> values, Filter f, final String what) {
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (final String v : values) {
            final String filter = f.of(v);
            TextView c = ui.chipI(null, v, LibraryUi.C_44, () -> startActivity(GamesActivity.all(this, v, what, filter, "name")));
            c.setCompoundDrawables(null, null, Icons.draw(Icons.I.CHEV, LibraryUi.MUTED, ui.px(16)), null);
            c.setCompoundDrawablePadding(ui.px(8));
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
        final String[] names = new String[myCollections.size()];
        final boolean[] inIt = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = RommApi.str(myCollections.get(i), "name");
            inIt[i] = GameData.has(myCollections.get(i).optJSONArray("rom_ids"), romId);
        }
        final boolean[] was = inIt.clone();
        Ui.dialog(this, "Collections")
                .setMultiChoiceItems(names, inIt, (d, w, on) -> inIt[w] = on)
                .setPositiveButton("Done", (d, w) -> {
                    for (int i = 0; i < names.length; i++) {
                        if (inIt[i] == was[i]) continue;
                        int id = myCollections.get(i).optInt("id");
                        sendThenReload(inIt[i] ? "POST" : "DELETE", "/api/collections/" + id + "/roms",
                                "{\"rom_ids\":[" + romId + "]}", (inIt[i] ? "Added to " : "Removed from ") + names[i]);
                    }
                })
                .setNeutralButton("New collection…", (d, w) -> { if (sv != null) QuickActions.newCollection(this, sv, romId, () -> load(false)); })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void toggleFavorite() {
        if (favoritesId <= 0) return;
        favorite = !favorite;
        render(false);
        sendThenReload(favorite ? "POST" : "DELETE", "/api/collections/" + favoritesId + "/roms",
                "{\"rom_ids\":[" + romId + "]}", favorite ? "Added to favorites" : "Removed from favorites");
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
        Library.WORK.execute(() -> {
            RommApi.Reply r = Library.send(s, method, path, json);
            boolean ok = r != null && r.ok();
            DebugLog.add(this, ok ? DebugLog.EVENT : DebugLog.ERROR, "Game page: " + method + " " + path + " -> " + (r == null ? "no server" : r.code));
            runOnUiThread(() -> {
                Toasts.show(this, ok ? done : "Couldn't save that to your server", ok ? Toasts.OK : Toasts.WARN);
                load(false);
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
        if (video.isEmpty()) return;
        trailer = new TrailerPlayer(this, root, video, rom.optString("name"));
        trailer.show();
    }

    private void openManual() {
        String manual = rom.optString("path_manual", "");
        startActivity(new Intent(this, ManualActivity.class)
                .putExtra(ManualActivity.EXTRA_URL, base + ImageCache.RESOURCES + manual.replaceFirst("^/?(assets/romm/resources/)?", ""))
                .putExtra(ManualActivity.EXTRA_TITLE, rom.optString("name")));
    }

    // ---- other versions -------------------------------------------------------------------------------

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
            Runnable open = id == romId ? () -> { if (firstFocus != null) firstFocus.requestFocus(); }
                    : () -> startActivity(new Intent(this, GameActivity.class).putExtra(EXTRA_ROM, id));
            View c = gameCover(g, first, second, id == romId ? "Now" : null, open, id == romId ? null : () -> Library.play(this, store, g), false);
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
        if (!similar.isEmpty()) moreTabs.add(new String[]{"Similar games", null, "RomM's similar games"});
        List<String> fr = meta("franchises");
        if (!fr.isEmpty()) moreTabs.add(new String[]{fr.get(0), "franchises=" + Library.enc(fr.get(0)), "Franchise"});
        List<String> devs = meta("developers");
        if (!devs.isEmpty()) moreTabs.add(new String[]{devs.get(0), "developers=" + Library.enc(devs.get(0)), "Made by"});
        else {
            List<String> cos = meta("companies");
            if (!cos.isEmpty()) moreTabs.add(new String[]{cos.get(0), "companies=" + Library.enc(cos.get(0)), "Made by"});
        }
        for (JSONObject c : myCollections) if (GameData.has(c.optJSONArray("rom_ids"), romId)) {
            moreTabs.add(new String[]{RommApi.str(c, "name"), "collection_id=" + c.optInt("id"), "Your collection"});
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
        head.setPadding(ui.px(96), 0, ui.px(96), 0);
        head.addView(iconTile(Icons.I.SPARKLE, Look.LAVENDER));
        TextView t = ui.text("More from", 30, LibraryUi.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(16);
        head.addView(t, tl);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setClipChildren(false);
        tabs.setClipToPadding(false);
        tabs.setTag("tabs");
        for (int i = 0; i < moreTabs.size(); i++) {
            final int idx = i;
            TextView c = ui.chipI(null, moreTabs.get(i)[0], LibraryUi.C_44, () -> pickTab(idx));
            c.setMaxWidth(ui.px(360));
            ui.chipOn(c, i == moreTab);
            holdForMore(c);
            name(c, "tab" + i);
            tabViews.add(c);
            if (i == 0) tabs.addView(c); else addChip(tabs, c);
        }
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.leftMargin = ui.px(24) - in;
        head.addView(tabs, sl);
        moreHint = ui.text("", 19, LibraryUi.DIM, 400);
        moreHint.setSingleLine(true);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.leftMargin = ui.px(20) - in;
        head.addView(moreHint, hl);
        LinearLayout.LayoutParams sec0 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sec0.topMargin = ui.px(40);
        sec.addView(head);
        moreItems = strip(sec);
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
            final int want = moreTab;
            final String b = base;
            Library.WORK.execute(() -> {
                final GameData.Shelf got = GameData.shelf(b, tab[1], romId);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    shelves.put(tab[1], got);
                    if (moreTab == want) fillMore();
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
                    () -> startActivity(GamesActivity.all(this, tab[0], tab[2], tab[1], "name")));
            name(all, "all:" + tab[1]);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ui.px(202), ui.px(272));
            l.topMargin = in;
            l.leftMargin = ui.px(24) - in;
            moreItems.addView(all, l);
        }
    }

    private View moreCover(final Library.Game g) {
        String how = Library.isStreamed(g.platform) ? "Streamed" : Library.worksOnThisTv(g.platform) ? "On this TV" : "";
        String marks = langOnly(g.marks);
        String second = marks.isEmpty() ? how : how.isEmpty() ? marks : marks + " · " + how;
        return gameCover(g, UiPrefs.coverTitles(this) ? g.name : null, second, null, () -> Library.openPage(this, g.id),
                () -> Library.play(this, store, g), true);
    }

    // ---- shared pieces --------------------------------------------------------------------------------

    /** A section: a coloured icon tile, the title (30/700) and a hint, 96 from the sides. row: a sideways row follows. */
    private LinearLayout section(Icons.Icon icon, int color, String title, String hint, boolean row) {
        LinearLayout sec = new LinearLayout(this);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setClipChildren(false);
        sec.setClipToPadding(false);
        sec.setTag(row ? "row" : "section");
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(ui.px(96), 0, ui.px(96), 0);
        head.addView(iconTile(icon, color));
        TextView t = ui.text(title, 30, LibraryUi.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(16);
        head.addView(t, tl);
        if (hint != null) {
            TextView h = ui.text(hint, 19, LibraryUi.DIM, 400);
            h.setSingleLine(true);
            LinearLayout.LayoutParams hl = LibraryUi.wrap();
            hl.leftMargin = ui.px(16);
            head.addView(h, hl);
        }
        sec.addView(head);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(40);
        sec.setLayoutParams(sl);
        return sec;
    }

    private View iconTile(Icons.Icon icon, int color) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.draw(icon, color, ui.px(24)));
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setBackground(ui.round(Look.tint(color), 14));
        iv.setLayoutParams(new LinearLayout.LayoutParams(ui.px(44), ui.px(44)));
        return iv;
    }

    /** The sideways row under a section's head (items laid out with the ring's room; scrolls to the screen's edges). */
    private LinearLayout strip(LinearLayout sec) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        hs.setFadingEdgeLength(0);
        hs.setPadding(ui.px(96) - in, 0, ui.px(96) - in, 0);
        LinearLayout items = new LinearLayout(this);
        items.setClipChildren(false);
        items.setClipToPadding(false);
        hs.addView(items);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(20) - in;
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

    /** "Newest" / "Now": the green tag in a tile's top left corner. */
    private void tag(FrameLayout box, String s) {
        TextView t = ui.text(s, 14, Look.GREEN_TEXT, 700);
        t.setGravity(Gravity.CENTER);
        t.setPadding(ui.px(10), 0, ui.px(10), 0);
        t.setBackground(ui.round(Look.GREEN, 8));
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(28), Gravity.TOP | Gravity.START);
        l.setMargins(in + ui.px(10), in + ui.px(10), 0, 0);
        box.addView(t, l);
    }

    /** A tile with two lines under it: 19/500 and 17 MUTED. */
    private LinearLayout tile(View box, String first, String second, float w) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.addView(box);
        if (first != null && !first.isEmpty()) {
            TextView a = ui.text(first, 19, LibraryUi.TEXT, 500);
            a.setSingleLine(true);
            a.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ui.px(w), ViewGroup.LayoutParams.WRAP_CONTENT);
            al.leftMargin = in;
            al.topMargin = ui.px(12) - in;
            col.addView(a, al);
        }
        if (second != null && !second.isEmpty()) {
            TextView b = ui.text(second, 17, LibraryUi.MUTED, 400);
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ui.px(w), ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.leftMargin = in;
            bl.topMargin = ui.px(first == null || first.isEmpty() ? 12 : 6) - (first == null || first.isEmpty() ? in : 0);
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
                           boolean quickMenu) {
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
        if (g.cover.isEmpty()) {
            TextView t = ui.text(g.name, 20, LibraryUi.TEXT, 700);
            t.setPadding(ui.px(14), 0, ui.px(14), ui.px(16));
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ui.px(194), ui.px(272));
            tl.setMargins(in, in, in, in);
            t.setGravity(Gravity.BOTTOM);
            box.addView(t, tl);
        } else {
            Library.picture(this, iv, g.cover, ui.px(194), ui.px(272));
        }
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
        if (quickMenu) box.setOnLongClickListener(x -> { QuickActions.show(this, store, g, null); return true; });
        else holdForMore(box);
        if (quickPlay != null) box.setTag(quickPlay); // Y on a controller
        ui.lift(box);
        name(box, "game" + g.id + (tagText == null ? "" : tagText));
        box.setLayoutParams(new LinearLayout.LayoutParams(ui.px(194) + 2 * in, ui.px(272) + 2 * in));
        return tile(box, first, second, 194);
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
            String cat = o.optString("category", ""), r = o.optString("rating", "");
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
        if (trailer != null) trailer.close(); // no trailer sound behind a game or the TV's home
        super.onPause();
    }

    /** Keeps what has focus in view: the banner scrolls the page to the top, a section shows whole when it fits. */
    private void follow(View n) {
        if (scroll == null || n == null || !isInside(n, scroll)) return;
        View sec = sectionOf(n);
        if (sec != null && "row".equals(sec.getTag())) rowMemory.put(sec, n);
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

    /**
     * Up / Down by rows as they look on screen: the nearest row that way, and in it the item closest sideways.
     * Android's own search prefers whatever lies straight below, however far away.
     */
    static boolean stepRow(ViewGroup content, View from, boolean down) {
        View best = stepTarget(content, from, down);
        return best != null && best.requestFocus();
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
