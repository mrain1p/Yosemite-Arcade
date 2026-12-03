package com.yosemite.arcade;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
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
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Arcade TV's own game page (milestone 6d; board "Game page"): how the game plays (streamed from the
 * server or on this TV, said plainly), Play / Resume, favorite, your own settings for the game saved in
 * RomM (status, rating, difficulty, completion, backlog, collections, hide), trailer, manual, your save
 * states (start from one), screenshots, details, other versions and similar games.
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

    // your settings for this game (RomM's rom_user)
    private boolean nowPlaying, backlogged, hidden;
    private int rating, difficulty, completion;
    private String status; // incomplete, finished, completed_100, retired, never_playing or null
    private int favoritesId = -1;
    private boolean favorite;
    private final List<JSONObject> myCollections = new ArrayList<>();
    private final List<JSONObject> pickableStates = new ArrayList<>();
    private final List<Library.Game> similar = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        romId = getIntent().getIntExtra(EXTRA_ROM, 0);
        root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        TextView wait = ui.text("Loading…", 26, LibraryUi.MUTED, false);
        root.addView(wait, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        load(true);
    }

    private boolean loadedOnce;

    @Override
    protected void onResume() {
        super.onResume();
        if (loadedOnce) load(false); // back from playing: new states, last played
    }

    // ---- data ---------------------------------------------------------------------------------------

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        int id = intent.getIntExtra(EXTRA_ROM, 0);
        if (id > 0 && id != romId) { // e.g. back from an in-browser game that was started from another game's page
            romId = id;
            rom = null;
            load(true);
        }
    }

    private void load(final boolean first) {
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            JSONObject r = b == null ? null : Library.json(b + "/api/roms/" + romId);
            if (r == null) {
                runOnUiThread(() -> { if (first) fail(); });
                return;
            }
            Set<String> streamedSet = Library.streamed(b);
            boolean streamed = streamedSet.contains(r.optString("platform_slug"));
            List<JSONObject> states = new ArrayList<>();
            if (streamed) {
                int[] ids = new StreamSession(b, romId).resumableStates();
                Set<Integer> ok = new java.util.HashSet<>();
                for (int id : ids) ok.add(id);
                JSONArray all = r.optJSONArray("user_states");
                if (all != null) for (int i = 0; i < all.length(); i++) {
                    JSONObject st = all.optJSONObject(i);
                    if (st != null && ok.contains(st.optInt("id"))) states.add(st);
                }
                java.util.Collections.sort(states, (x, y) -> Long.compare(when(y), when(x)));
            }
            JSONArray cols = Library.array(b + "/api/collections");
            List<JSONObject> mine = new ArrayList<>();
            int favId = -1;
            boolean fav = false;
            if (cols != null) for (int i = 0; i < cols.length(); i++) {
                JSONObject c = cols.optJSONObject(i);
                if (c == null) continue;
                if (c.optBoolean("is_favorite")) { favId = c.optInt("id"); fav = has(c.optJSONArray("rom_ids"), romId); }
                else if (!c.optBoolean("is_virtual") && !c.optBoolean("is_smart")) mine.add(c);
            }
            List<Library.Game> sim = new ArrayList<>();
            if (first) {
                String body = Library.get(b + "/api/roms/" + romId + "/similar");
                sim.addAll(parseSimilar(body));
            }
            final int fFav = favId;
            final boolean fIsFav = fav;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                base = b;
                rom = r;
                JSONObject u = r.optJSONObject("rom_user");
                nowPlaying = u != null && u.optBoolean("now_playing");
                backlogged = u != null && u.optBoolean("backlogged");
                hidden = u != null && u.optBoolean("hidden");
                rating = u == null ? 0 : u.optInt("rating");
                difficulty = u == null ? 0 : u.optInt("difficulty");
                completion = u == null ? 0 : u.optInt("completion");
                status = u == null || u.isNull("status") ? null : u.optString("status", null);
                favoritesId = fFav;
                favorite = fIsFav;
                myCollections.clear();
                myCollections.addAll(mine);
                pickableStates.clear();
                pickableStates.addAll(states);
                if (first) { similar.clear(); similar.addAll(sim); }
                loadedOnce = true;
                render(first);
            });
        });
    }

    private static boolean has(JSONArray ids, int id) {
        if (ids == null) return false;
        for (int i = 0; i < ids.length(); i++) if (ids.optInt(i) == id) return true;
        return false;
    }

    private static long when(JSONObject st) {
        String t = st.isNull("updated_at") ? st.optString("created_at") : st.optString("updated_at");
        return StreamScreens.isoTime(t);
    }

    /** RomM's similar games: a list of games (or of {rom: game}); only ones on this server. */
    private static List<Library.Game> parseSimilar(String body) {
        List<Library.Game> out = new ArrayList<>();
        if (body == null) return out;
        try {
            Object v = new org.json.JSONTokener(body).nextValue();
            JSONArray a = v instanceof JSONArray ? (JSONArray) v : v instanceof JSONObject
                    ? ((JSONObject) v).optJSONArray("items") : null;
            if (a == null && v instanceof JSONObject) a = ((JSONObject) v).optJSONArray("roms");
            if (a == null) return out;
            for (int i = 0; i < a.length() && out.size() < 16; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                if (!o.has("name") && o.optJSONObject("rom") != null) o = o.optJSONObject("rom");
                if (o.optInt("id") > 0 && !o.optString("name").isEmpty()) out.add(Library.Game.from(o));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void fail() {
        root.removeAllViews();
        TextView t = ui.text("Couldn't load this game from your server.", 26, LibraryUi.MUTED, false);
        root.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    // ---- what plays where ---------------------------------------------------------------------------

    private String slug() { return rom.optString("platform_slug"); }

    private boolean streamed() { return Library.isStreamed(slug()); }

    private boolean onTv() { return Library.worksOnThisTv(slug()); }

    private String serverName() {
        Store.Server s = store.active();
        return s == null || s.name == null || s.name.trim().isEmpty() || s.name.matches("[0-9.:]+") ? "your server" : s.name.trim();
    }

    // ---- page ---------------------------------------------------------------------------------------

    private View firstFocus;
    private ScrollView scroll;

    private void render(boolean first) {
        int scrollY = scroll == null ? 0 : scroll.getScrollY();
        View had = getCurrentFocus();
        String hadTag = had != null && had.getTag() instanceof String ? (String) had.getTag() : null;
        root.removeAllViews();
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        page.setClipToPadding(false);
        scroll.addView(page);
        root.addView(scroll);

        page.addView(hero());
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(ui.px(96), ui.px(10), ui.px(96), ui.px(120));
        page.addView(body);
        mine(body);
        extras(body);
        if (first) {
            // the page opens on its top part; save states, screenshots, details and similar games are below the
            // screen, so they're built once the first frame is up (opening was the library's one heavy step)
            final ScrollView mine = scroll;
            body.post(() -> { if (scroll == mine && !isFinishing()) lower(body); });
        } else lower(body);

        if (first) {
            if (firstFocus != null) firstFocus.requestFocus();
        } else {
            View again = hadTag == null ? null : root.findViewWithTag(hadTag);
            if (again != null) again.requestFocus(); else if (firstFocus != null) firstFocus.requestFocus();
            scroll.post(() -> scroll.scrollTo(0, scrollY));
        }
    }

    private void lower(LinearLayout body) {
        states(body);
        screenshots(body);
        details(body);
        versions(body);
        similarRow(body);
    }

    private View hero() {
        FrameLayout hero = new FrameLayout(this);
        hero.setClipChildren(false);
        ImageView back = new ImageView(this);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.setAlpha(0.5f);
        if (Build.VERSION.SDK_INT >= 31) {
            back.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(ui.px(8), ui.px(8), android.graphics.Shader.TileMode.CLAMP));
        }
        JSONArray shots = rom.optJSONArray("merged_screenshots");
        String bg = shots != null && shots.length() > 0 ? shots.optString(0) : rom.optString("path_cover_large");
        Library.picture(this, back, bg, ui.px(960), ui.px(540));
        hero.addView(back, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(720))); // blur spills a little: stays under the fade
        View side = new View(this);
        side.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xF50B0612, 0xF50B0612, 0x8C0B0612, 0x4D0B0612}));
        hero.addView(side, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(760)));
        View fade = new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x000B0612, 0x000B0612, 0xFF0B0612, 0xFF0B0612}));
        hero.addView(fade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(760)));

        LinearLayout row = new LinearLayout(this);
        row.setPadding(ui.px(96), ui.px(84), ui.px(96), ui.px(40));
        row.setClipChildren(false);
        row.setClipToPadding(false);
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setClipToOutline(true);
        cover.setOutlineProvider(ui.outline(22));
        cover.setElevation(ui.px(14));
        cover.setBackground(ui.round(LibraryUi.CHIP, 22));
        Library.picture(this, cover, rom.optString("path_cover_large"), ui.px(330), ui.px(462));
        row.addView(cover, new LinearLayout.LayoutParams(ui.px(330), ui.px(462)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setClipChildren(false);
        info.setClipToPadding(false);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = ui.px(64);
        row.addView(info, il);

        String platform = rom.optString("platform_custom_name", "");
        if (platform.isEmpty()) platform = rom.optString("platform_display_name", slug());
        StringBuilder eye = new StringBuilder(platform.toUpperCase(Locale.US));
        long released = released();
        if (released > 0) eye.append(" · ").append(utc("yyyy").format(new java.util.Date(released)));
        List<String> regions = strings(rom.optJSONArray("regions"));
        if (!regions.isEmpty()) eye.append(" · ").append(android.text.TextUtils.join(", ", regions).toUpperCase(Locale.US));
        TextView e = ui.text(eye.toString(), 18, LibraryUi.EYEBROW, true);
        e.setLetterSpacing(0.14f);
        info.addView(e);
        TextView title = ui.text(rom.optString("name"), rom.optString("name").length() > 28 ? 64 : 84, LibraryUi.TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLetterSpacing(-0.015f);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(16);
        info.addView(title, tl);

        // chips: release date, players, genres, manual
        LinearLayout chips = new LinearLayout(this);
        if (released > 0) chips.addView(chip(utc("MMM d, yyyy").format(new java.util.Date(released))));
        String players = players();
        if (!players.isEmpty()) addChip(chips, players);
        List<String> genres = meta("genres");
        if (!genres.isEmpty()) addChip(chips, android.text.TextUtils.join(" · ", genres.subList(0, Math.min(3, genres.size()))));
        LinearLayout.LayoutParams cl = LibraryUi.wrap();
        cl.topMargin = ui.px(18);
        info.addView(chips, cl);

        // scores
        LinearLayout scores = new LinearLayout(this);
        JSONObject igdb = rom.optJSONObject("igdb_metadata");
        double igdbRating = igdb == null ? 0 : parse(igdb.optString("total_rating"));
        if (igdbRating > 0) score(scores, String.valueOf(Math.round(igdbRating)), "IGDB rating");
        JSONObject lb = rom.optJSONObject("launchbox_metadata");
        double community = lb == null ? 0 : lb.optDouble("community_rating", 0);
        if (community > 0) score(scores, String.format(Locale.US, "%.1f / 5", community), "LaunchBox players (" + lb.optInt("community_rating_count") + ")");
        JSONObject hltb = rom.optJSONObject("hltb_metadata");
        if (hltb != null && hltb.optLong("main_story") > 0) score(scores, hours(hltb.optLong("main_story")), "main story · How Long To Beat");
        if (hltb != null && hltb.optLong("completionist") > 0) score(scores, hours(hltb.optLong("completionist")), "everything · How Long To Beat");
        if (scores.getChildCount() > 0) {
            LinearLayout.LayoutParams sl = LibraryUi.wrap();
            sl.topMargin = ui.px(18);
            info.addView(scores, sl);
        }

        // play buttons
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setClipChildren(false);
        boolean st = streamed(), tv = onTv();
        boolean played = rom.optJSONObject("rom_user") != null && !rom.optJSONObject("rom_user").isNull("last_played");
        String label, sub;
        Runnable go;
        if (st) {
            label = played || !pickableStates.isEmpty() ? "Resume" : "Play";
            sub = "streams from " + serverName();
            go = () -> Library.playStream(this, store, romId, 0);
        } else if (tv) {
            label = "Play on this TV";
            sub = "runs right here";
            go = () -> Library.playOnTv(this, romId);
        } else {
            label = "Can't play here";
            sub = "see below";
            go = () -> Toast.makeText(this, howLine(), Toast.LENGTH_LONG).show();
        }
        View play = playButton(label, sub, st || tv, go);
        play.setTag("play");
        buttons.addView(play, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(84)));
        firstFocus = play;
        if (st && tv) {
            TextView alt = button("Play on this TV instead", () -> Library.playOnTv(this, romId));
            alt.setTag("ontv");
            addButton(buttons, alt);
        }
        if (favoritesId > 0) {
            ImageView heart = new ImageView(this);
            heart.setImageDrawable(favorite ? Icons.filled(HEART, 0xFFFF6B81) : Icons.line(HEART, LibraryUi.TEXT, 2f));
            heart.setPadding(ui.px(25), ui.px(25), ui.px(25), ui.px(25));
            heart.setBackground(ui.pill(LibraryUi.KEY, LibraryUi.KEY, 42));
            heart.setContentDescription(favorite ? "Remove from favorites" : "Add to favorites");
            ui.clickable(heart, this::toggleFavorite);
            heart.setTag("favorite");
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ui.px(84), ui.px(84));
            hl.leftMargin = ui.px(16);
            buttons.addView(heart, hl);
        }
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(26);
        bl.leftMargin = -ui.px(6);
        info.addView(buttons, bl);

        // how it plays, in plain words
        LinearLayout how = new LinearLayout(this);
        how.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(ui.round(st ? LibraryUi.EYEBROW : tv ? LibraryUi.GREEN : 0xFFFF6B81, 6));
        how.addView(dot, new LinearLayout.LayoutParams(ui.px(12), ui.px(12)));
        TextView hl2 = ui.text(howLine(), 19, 0xFFD9CCF0, false);
        LinearLayout.LayoutParams hll = LibraryUi.wrap();
        hll.leftMargin = ui.px(12);
        how.addView(hl2, hll);
        LinearLayout.LayoutParams hwl = LibraryUi.wrap();
        hwl.topMargin = ui.px(18);
        info.addView(how, hwl);

        String summary = rom.optString("summary", "");
        if (!summary.isEmpty() && !"null".equals(summary)) {
            TextView sm = ui.text(summary, 21, 0xFFD9CCF0, false);
            sm.setLineSpacing(0, 1.35f);
            sm.setMaxLines(3);
            sm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sml = new LinearLayout.LayoutParams(ui.px(1180), ViewGroup.LayoutParams.WRAP_CONTENT);
            sml.topMargin = ui.px(18);
            info.addView(sm, sml);
        }
        hero.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hero;
    }

    private String howLine() {
        String emu = Library.emulator(slug());
        if (streamed() && onTv()) return "Streams from " + serverName() + (emu.isEmpty() ? "" : " (" + emu + ")")
                + ": best picture and sound. It can also run right here on this TV.";
        if (streamed()) return "Streams from " + serverName() + ": " + (emu.isEmpty() ? "the emulator" : emu)
                + " runs it there, picture and sound come to this TV, your controller goes back.";
        if (onTv()) return "Plays on this TV: the game runs right here in RomM's browser player, nothing is streamed.";
        if (Library.playsOnTv(slug())) return "This console's emulator is too big for this TV, and your server doesn't stream it.";
        return "This console doesn't play on a TV yet: your server doesn't stream it and there's no browser player for it.";
    }

    private static final String HEART = "M12 20s-7-4.4-9-9a4.6 4.6 0 0 1 9-3 4.6 4.6 0 0 1 9 3c-2 4.6-9 9-9 9z";

    private View playButton(String label, String sub, boolean enabled, Runnable go) {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(ui.px(30), 0, ui.px(36), 0);
        b.setBackground(ui.pill(enabled ? LibraryUi.ACCENT : LibraryUi.KEY, enabled ? LibraryUi.ACCENT : LibraryUi.KEY, 42));
        ImageView p = new ImageView(this);
        p.setImageDrawable(Icons.filled(Icons.PLAY, 0xFFFFFFFF));
        b.addView(p, new LinearLayout.LayoutParams(ui.px(26), ui.px(26)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        TextView lt = ui.text(label, 26, 0xFFFFFFFF, true);
        lt.setSingleLine(true);
        t.addView(lt, LibraryUi.wrap()); // its own width (it was stretched to the shorter line under it: "Play on t")
        TextView s = ui.text(sub, 15, 0xD9FFFFFF, false);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(4);
        t.addView(s, sl);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(14);
        b.addView(t, tl);
        ui.clickable(b, go);
        return b;
    }

    private TextView button(String label, Runnable r) {
        TextView t = ui.text(label, 21, LibraryUi.TEXT, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(28), 0, ui.px(28), 0);
        t.setBackground(ui.pill(LibraryUi.KEY, LibraryUi.KEY, 42));
        ui.clickable(t, r);
        return t;
    }

    private void addButton(LinearLayout row, View v) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(84));
        l.leftMargin = ui.px(16);
        row.addView(v, l);
    }

    private TextView chip(String s) {
        TextView t = ui.text(s, 18, LibraryUi.TEXT, false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(16), ui.px(9), ui.px(16), ui.px(9));
        t.setBackground(ui.round(0xE624123D, 20));
        return t;
    }

    private void addChip(LinearLayout row, String s) {
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        if (row.getChildCount() > 0) l.leftMargin = ui.px(12);
        row.addView(chip(s), l);
    }

    private void score(LinearLayout row, String v, String k) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.addView(ui.text(v, 34, LibraryUi.TEXT, true));
        TextView kk = ui.text(k, 15, LibraryUi.DIM, false);
        LinearLayout.LayoutParams kl = LibraryUi.wrap();
        kl.topMargin = ui.px(4);
        c.addView(kk, kl);
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        if (row.getChildCount() > 0) l.leftMargin = ui.px(40);
        row.addView(c, l);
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

    // ---- you and this game ----------------------------------------------------------------------------

    private static final String[] STATUS_LABELS = {"Not set", "Now playing", "Backlog", "Incomplete", "Finished", "100% done", "Retired", "Never playing"};
    private static final String[] STATUS_KEYS = {null, null, null, "incomplete", "finished", "completed_100", "retired", "never_playing"};

    private int statusIndex() {
        if (nowPlaying) return 1;
        if (backlogged) return 2;
        for (int i = 3; i < STATUS_KEYS.length; i++) if (STATUS_KEYS[i].equals(status)) return i;
        return 0;
    }

    private void mine(LinearLayout body) {
        LibraryUi.Row r = ui.row("You and this game", "saved in RomM: the same on every device", 16);
        ui.add(r, setting("STATUS", STATUS_LABELS[statusIndex()], "status", () -> pick("Status", STATUS_LABELS, statusIndex(), i -> {
            nowPlaying = i == 1;
            backlogged = i == 2;
            status = STATUS_KEYS[i];
            saveProps("Status: " + STATUS_LABELS[i]);
        })));
        ui.add(r, setting("YOUR RATING", rating == 0 ? "Not set" : rating + " / 10", "rating", () -> pick("Your rating", scale("Not set", "/ 10"), rating, i -> {
            rating = i;
            saveProps(i == 0 ? "Rating cleared" : "Rated " + i + " / 10");
        })));
        ui.add(r, setting("DIFFICULTY", difficulty == 0 ? "Not set" : difficulty + " / 10", "difficulty", () -> pick("Difficulty", scale("Not set", "/ 10"), difficulty, i -> {
            difficulty = i;
            saveProps(i == 0 ? "Difficulty cleared" : "Difficulty " + i + " / 10");
        })));
        String[] pct = new String[11];
        pct[0] = "Not set";
        for (int i = 1; i <= 10; i++) pct[i] = (i * 10) + "%";
        ui.add(r, setting("COMPLETION", completion == 0 ? "Not set" : completion + "%", "completion", () -> pick("Completion", pct, Math.round(completion / 10f), i -> {
            completion = i * 10;
            saveProps(i == 0 ? "Completion cleared" : "Completion " + completion + "%");
        })));
        ui.add(r, setting("COLLECTIONS", collectionsLabel(), "collections", this::pickCollections));
        ui.add(r, setting("HIDE GAME", hidden ? "Hidden" : "No", "hide", () -> {
            hidden = !hidden;
            saveProps(hidden ? "Hidden from your library lists in RomM" : "Shown again");
        }));
        body.addView(r.section);
        gap(body, 26);
    }

    private static String[] scale(String zero, String unit) {
        String[] s = new String[11];
        s[0] = zero;
        for (int i = 1; i <= 10; i++) s[i] = i + " " + unit;
        return s;
    }

    private View setting(String k, String v, String tag, Runnable click) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(24), 0, ui.px(24), 0);
        t.setMinimumWidth(ui.px(190));
        t.setBackground(ui.pill(LibraryUi.CARD, LibraryUi.KEY, 20));
        TextView kk = ui.text(k, 14, LibraryUi.EYEBROW, true);
        kk.setLetterSpacing(0.1f);
        t.addView(kk);
        TextView vv = ui.text(v, 20, LibraryUi.TEXT, true);
        LinearLayout.LayoutParams vl = LibraryUi.wrap();
        vl.topMargin = ui.px(6);
        t.addView(vv, vl);
        ui.clickable(t, click);
        t.setTag(tag);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(90)));
        return t;
    }

    interface Picked { void at(int i); }

    private void pick(String title, String[] items, int current, Picked p) {
        AlertDialog d = Ui.dialog(this, title)
                .setSingleChoiceItems(items, Math.max(0, Math.min(current, items.length - 1)), (dlg, which) -> { dlg.dismiss(); p.at(which); })
                .setNegativeButton("Cancel", null)
                .create();
        d.show();
    }

    private String collectionsLabel() {
        int n = 0;
        for (JSONObject c : myCollections) if (has(c.optJSONArray("rom_ids"), romId)) n++;
        if (favorite) n++;
        return n == 0 ? "Add  +" : n + " · change";
    }

    private void pickCollections() {
        final Store.Server sv = new Store(this).active();
        if (myCollections.isEmpty()) { // none yet: make the first one, with this game in it
            if (sv != null) QuickActions.newCollection(this, sv, romId, () -> load(false));
            return;
        }
        final String[] names = new String[myCollections.size()];
        final boolean[] in = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = myCollections.get(i).optString("name");
            in[i] = has(myCollections.get(i).optJSONArray("rom_ids"), romId);
        }
        final boolean[] was = in.clone();
        Ui.dialog(this, "Collections")
                .setMultiChoiceItems(names, in, (d, w, on) -> in[w] = on)
                .setPositiveButton("Done", (d, w) -> {
                    for (int i = 0; i < names.length; i++) {
                        if (in[i] == was[i]) continue;
                        int id = myCollections.get(i).optInt("id");
                        sendThenReload(in[i] ? "POST" : "DELETE", "/api/collections/" + id + "/roms",
                                "{\"rom_ids\":[" + romId + "]}", (in[i] ? "Added to " : "Removed from ") + names[i]);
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
                Toast.makeText(this, ok ? done : "Couldn't save that to your server", Toast.LENGTH_SHORT).show();
                load(false);
            });
        });
    }

    // ---- trailer, manual ------------------------------------------------------------------------------

    private void extras(LinearLayout body) {
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        final String video = rom.isNull("youtube_video_id") ? "" : rom.optString("youtube_video_id", "");
        if (!video.isEmpty()) {
            TextView t = extra("Trailer", "plays right here", () -> {
                trailer = new TrailerPlayer(this, root, video);
                trailer.show();
            });
            t.setTag("trailer");
            addExtra(row, t);
        }
        final String manual = rom.isNull("path_manual") ? "" : rom.optString("path_manual", "");
        if (rom.optBoolean("has_manual") && !manual.isEmpty()) {
            TextView t = extra("Manual", "page through it here", () -> startActivity(new Intent(this, ManualActivity.class)
                    .putExtra(ManualActivity.EXTRA_URL, base + ImageCache.RESOURCES + manual.replaceFirst("^/?(assets/romm/resources/)?", ""))
                    .putExtra(ManualActivity.EXTRA_TITLE, rom.optString("name"))));
            t.setTag("manual");
            addExtra(row, t);
        }
        if (row.getChildCount() == 0) return;
        HorizontalWrap(body, row);
        gap(body, 30);
    }

    private void HorizontalWrap(LinearLayout body, View row) {
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.topMargin = ui.px(6);
        body.addView(row, l);
    }

    private TextView extra(String label, String sub, Runnable r) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(label + "   ");
        int st = sb.length();
        sb.append(sub);
        sb.setSpan(new android.text.style.ForegroundColorSpan(LibraryUi.DIM), st, sb.length(), 0);
        TextView t = ui.text("", 19, LibraryUi.TEXT, true);
        t.setText(sb);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(26), 0, ui.px(26), 0);
        t.setBackground(ui.pill(LibraryUi.CARD, LibraryUi.KEY, 32));
        ui.clickable(t, r);
        return t;
    }

    private void addExtra(LinearLayout row, View v) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(64));
        if (row.getChildCount() > 0) l.leftMargin = ui.px(16);
        row.addView(v, l);
    }

    // ---- save states (streamed games: start from one) -------------------------------------------------

    private void states(LinearLayout body) {
        if (pickableStates.isEmpty()) return;
        JSONArray saves = rom.optJSONArray("user_saves");
        LibraryUi.Row r = ui.row("Your save states", pickableStates.size() + " · pick one to start from it"
                + (saves != null && saves.length() > 0 ? " · " + saves.length() + " in-game saves" : ""), 24);
        for (int i = 0; i < Math.min(12, pickableStates.size()); i++) {
            JSONObject st = pickableStates.get(i);
            final int id = st.optInt("id");
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            FrameLayout box = new FrameLayout(this);
            box.setBackground(ui.round(LibraryUi.CHIP, 16));
            box.setForeground(ui.ring(16));
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(ui.outline(16));
            JSONObject shot = st.optJSONObject("screenshot");
            Library.picture(this, iv, shot == null ? "" : shot.optString("download_path"), ui.px(240), ui.px(180));
            box.addView(iv, new FrameLayout.LayoutParams(ui.px(240), ui.px(180)));
            ui.clickable(box, () -> Library.playStream(this, store, romId, id));
            ui.lift(box, 1.05f);
            box.setTag("state" + id);
            col.addView(box, new LinearLayout.LayoutParams(ui.px(240), ui.px(180)));
            TextView w = ui.text(StreamScreens.when(when(st)), 17, LibraryUi.TEXT, false);
            LinearLayout.LayoutParams wl = LibraryUi.wrap();
            wl.topMargin = ui.px(10);
            col.addView(w, wl);
            ui.add(r, col);
        }
        body.addView(r.section);
        gap(body, 26);
    }

    // ---- screenshots ---------------------------------------------------------------------------------

    private void screenshots(LinearLayout body) {
        final JSONArray shots = rom.optJSONArray("merged_screenshots");
        if (shots == null || shots.length() == 0) return;
        LibraryUi.Row r = ui.row("Screenshots", String.valueOf(shots.length()), 24);
        for (int i = 0; i < shots.length(); i++) {
            final int idx = i;
            FrameLayout box = new FrameLayout(this);
            box.setBackground(ui.round(LibraryUi.CHIP, 16));
            box.setForeground(ui.ring(16));
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(ui.outline(16));
            Library.picture(this, iv, shots.optString(i), ui.px(320), ui.px(240));
            box.addView(iv, new FrameLayout.LayoutParams(ui.px(320), ui.px(240)));
            ui.clickable(box, () -> showShots(shots, idx));
            ui.lift(box, 1.04f);
            box.setTag("shot" + i);
            box.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(320), ui.px(240)));
            ui.add(r, box);
        }
        body.addView(r.section);
        gap(body, 26);
    }

    /** Full-screen screenshots: left / right to page, Back to close. */
    private void showShots(final JSONArray shots, int start) {
        final Dialog d = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(0xFF000000);
        final int[] at = {start};
        final int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        Library.picture(this, iv, shots.optString(at[0]), w, h);
        d.setContentView(iv);
        d.setOnKeyListener((dlg, key, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            int step = key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_BUTTON_R1 ? 1
                    : key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 0;
            if (step == 0) {
                if (key == KeyEvent.KEYCODE_BUTTON_B) { d.dismiss(); return true; }
                return false;
            }
            at[0] = (at[0] + step + shots.length()) % shots.length();
            Library.picture(this, iv, shots.optString(at[0]), w, h);
            return true;
        });
        d.show();
    }

    // ---- details ------------------------------------------------------------------------------------

    private void details(LinearLayout body) {
        List<String[]> rows = new ArrayList<>();
        add(rows, "GENRES", meta("genres"));
        Set<String> fr = new LinkedHashSet<>(meta("franchises"));
        fr.addAll(meta("collections"));
        add(rows, "FRANCHISE", new ArrayList<>(fr));
        add(rows, "MADE BY", meta("companies"));
        String p = players();
        List<String> modes = meta("game_modes");
        if (modes.isEmpty() && !p.isEmpty()) modes.add(p);
        add(rows, "PLAYERS", modes);
        long released = released();
        if (released > 0) add(rows, "RELEASED", single(utc("MMM d, yyyy").format(new java.util.Date(released))));
        add(rows, "AGE RATING", ages());
        List<String> rl = strings(rom.optJSONArray("regions"));
        rl.addAll(strings(rom.optJSONArray("languages")));
        add(rows, "REGION · LANGUAGE", rl);
        Set<String> aka = new LinkedHashSet<>(strings(rom.optJSONArray("alternative_names")));
        JSONObject igdb = rom.optJSONObject("igdb_metadata");
        if (igdb != null) aka.addAll(strings(igdb.optJSONArray("alternative_names")));
        aka.remove(rom.optString("name"));
        add(rows, "ALSO KNOWN AS", new ArrayList<>(aka).subList(0, Math.min(4, aka.size())));
        add(rows, "FILES", files());
        if (rows.isEmpty()) return;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(ui.round(LibraryUi.CARD, 28));
        box.setPadding(ui.px(36), ui.px(30), ui.px(36), ui.px(14));
        LinearLayout line = null;
        for (int i = 0; i < rows.size(); i++) {
            if (i % 4 == 0) {
                line = new LinearLayout(this);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.bottomMargin = ui.px(18);
                box.addView(line, ll);
            }
            String[] r = rows.get(i);
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            TextView k = ui.text(r[0], 15, LibraryUi.EYEBROW, true);
            k.setLetterSpacing(0.12f);
            c.addView(k);
            TextView v = ui.text(r[1], 19, LibraryUi.TEXT, false);
            v.setLineSpacing(0, 1.3f);
            LinearLayout.LayoutParams vl = LibraryUi.wrap();
            vl.topMargin = ui.px(8);
            c.addView(v, vl);
            line.addView(c, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        while (line != null && line.getChildCount() < 4) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        body.addView(box);
        gap(body, 30);
    }

    private static void add(List<String[]> rows, String k, List<String> v) {
        List<String> clean = new ArrayList<>();
        for (String s : v) if (s != null && !s.trim().isEmpty() && !"null".equals(s)) clean.add(s.trim());
        if (!clean.isEmpty()) rows.add(new String[]{k, android.text.TextUtils.join("\n", clean)});
    }

    private static List<String> single(String s) {
        List<String> l = new ArrayList<>();
        l.add(s);
        return l;
    }

    private List<String> meta(String key) {
        JSONObject m = rom.optJSONObject("metadatum");
        List<String> out = new ArrayList<>(new LinkedHashSet<>(strings(m == null ? null : m.optJSONArray(key))));
        return out;
    }

    private static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i, "");
            if (!s.isEmpty() && !"null".equals(s)) out.add(s);
        }
        return out;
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

    private String players() {
        JSONObject m = rom.optJSONObject("metadatum");
        String pc = m == null || m.isNull("player_count") ? "" : m.optString("player_count", "");
        JSONObject lb = rom.optJSONObject("launchbox_metadata");
        int max = lb == null ? 0 : lb.optInt("max_players");
        if (max > 1) return "Up to " + max + " players";
        if (max == 1 || "1".equals(pc)) return "1 player";
        if (!pc.isEmpty() && !"null".equals(pc)) return pc + " players";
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

    private List<String> files() {
        List<String> out = new ArrayList<>();
        JSONArray f = rom.optJSONArray("files");
        int n = f == null ? 0 : f.length();
        long size = rom.optLong("fs_size_bytes");
        if (n > 0 || size > 0) {
            String s = size >= 1L << 30 ? String.format(Locale.US, "%.1f GB", size / (double) (1L << 30))
                    : String.format(Locale.US, "%d MB", Math.max(1, size >> 20));
            out.add((n > 1 ? n + " files" : "1 file") + " · " + s);
        }
        String ext = rom.optString("fs_extension", "");
        if (!ext.isEmpty()) out.add(ext.toUpperCase(Locale.US));
        return out;
    }

    // ---- other versions, similar ---------------------------------------------------------------------

    private void versions(LinearLayout body) {
        JSONArray sib = rom.optJSONArray("sibling_roms");
        if (sib == null || sib.length() == 0) return;
        LibraryUi.Row r = ui.row("Other versions", "on your server · other regions or revisions", 16);
        for (int i = 0; i < sib.length(); i++) {
            JSONObject o = sib.optJSONObject(i);
            if (o == null) continue;
            final int id = o.optInt("id");
            String n = o.optString("fs_name_no_ext", o.optString("name"));
            TextView t = ui.chip(null, n, () -> startActivity(new Intent(this, GameActivity.class).putExtra(EXTRA_ROM, id)));
            t.setTag("sib" + id);
            ui.add(r, t);
        }
        body.addView(r.section);
        gap(body, 26);
    }

    private void similarRow(LinearLayout body) {
        if (similar.isEmpty()) return;
        LibraryUi.Row r = ui.row("More like this", "from RomM's similar games", 28);
        for (Library.Game g : similar) {
            ui.add(r, ui.cover(g, g.platformName, () -> Library.openPage(this, g.id), () -> Library.play(this, store, g)));
        }
        body.addView(r.section);
    }

    private void gap(LinearLayout col, float h) {
        col.addView(new View(this), new LinearLayout.LayoutParams(1, ui.px(h)));
    }

    @Override
    protected void onPause() {
        if (trailer != null) trailer.close(); // no trailer sound behind a game or the TV's home
        super.onPause();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (trailer != null && trailer.showing() && trailer.onKey(e)) return true;
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f != null && f.getTag() instanceof Runnable) ((Runnable) f.getTag()).run();
            }
            return true;
        }
        int k = e.getKeyCode();
        if ((k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_UP) && scroll != null) {
            View f = getCurrentFocus();
            if (f != null && isInside(f, scroll)) {
                if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
                if (stepRow(scroll, f, k == KeyEvent.KEYCODE_DPAD_DOWN)) return true;
                return true; // nothing further that way: stay (Android's own search would jump sideways)
            }
        }
        return super.dispatchKeyEvent(e);
    }

    private static boolean isInside(View v, View group) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == group) return true;
        return false;
    }

    /**
     * Up / Down by rows as they look on screen: the nearest row that way, and in it the item closest sideways.
     * Android's own search prefers whatever lies straight below, however far away: Down from Play skipped
     * "You and this game", the trailer and the save states and landed in "More like this".
     */
    static boolean stepRow(android.view.ViewGroup content, View from, boolean down) {
        android.graphics.Rect a = new android.graphics.Rect(), r = new android.graphics.Rect();
        from.getDrawingRect(a);
        content.offsetDescendantRectToMyCoords(from, a);
        java.util.ArrayList<View> all = content.getFocusables(View.FOCUS_DOWN);
        java.util.ArrayList<View> near = new java.util.ArrayList<>();
        java.util.ArrayList<android.graphics.Rect> rects = new java.util.ArrayList<>();
        int min = Integer.MAX_VALUE;
        for (View v : all) {
            if (v == from || !v.isShown() || v instanceof android.widget.ScrollView || v instanceof android.widget.HorizontalScrollView) continue;
            v.getDrawingRect(r);
            try { content.offsetDescendantRectToMyCoords(v, r); } catch (IllegalArgumentException gone) { continue; }
            if (down ? r.centerY() <= a.bottom : r.centerY() >= a.top) continue; // the same row, or the other way
            int dy = Math.max(0, down ? r.top - a.bottom : a.top - r.bottom);
            near.add(v);
            rects.add(new android.graphics.Rect(r));
            if (dy < min) min = dy;
        }
        int tol = Math.max(8, content.getWidth() / 40); // tops in one row differ a little (a cover next to chips)
        View best = null;
        long bestDx = Long.MAX_VALUE;
        for (int i = 0; i < near.size(); i++) {
            android.graphics.Rect q = rects.get(i);
            int dy = Math.max(0, down ? q.top - a.bottom : a.top - q.bottom);
            if (dy > min + tol) continue;
            long gap = q.left > a.right ? q.left - a.right : a.left > q.right ? a.left - q.right : 0;
            long dx = gap * 10000L + Math.abs(q.centerX() - a.centerX());
            if (dx < bestDx) { bestDx = dx; best = near.get(i); }
        }
        return best != null && best.requestFocus();
    }
}
