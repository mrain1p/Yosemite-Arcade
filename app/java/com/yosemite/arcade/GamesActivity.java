package com.yosemite.arcade;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * A console's page (board "Console page"): a banner with the console's art and your numbers, Resume / All games /
 * Random game, then rows (Continue playing, Browse by genre, Top rated, Multiplayer, Favorites, Recently added,
 * Never played), each ending in an All tile.
 * Or every game of a filter as a grid (board "Games grid"): Sort and Filter controls, Random game, 8 columns and a
 * letter slider down the right edge. OK opens a game, hold OK (or X) the quick menu, Y makes it a favorite.
 */
public class GamesActivity extends TvActivity {

    private static final String X_TITLE = "title", X_SUB = "sub", X_FILTER = "filter", X_SORT = "sort", X_SLUG = "slug",
            X_PLATFORM = "platform", X_COUNT = "count", X_STREAMED = "streamed", X_ROWS = "rows", X_GFILTER = "gfilter",
            X_REMEMBER = "remember", X_FILES = "files", X_RESUME = "resume", X_RESUME_NAME = "resumeName",
            X_BACK = "back";
    private static final int PAGE = 64, COLS = 8;
    private static final String SORT_RATING = "average_rating";

    /**
     * A console's page (its rows). files: RomM's number of files for it (its count of games is asked for that).
     * last: the game you played last on it as far as the opener knows (null: none known), so Resume is there, and
     * focused, from the first picture. back: where Back goes, for the hint ("Home", "Consoles").
     */
    static Intent console(Context c, int platformId, String slug, String name, int count, int files, boolean streamed,
                          Library.Game last, String back) {
        return new Intent(c, GamesActivity.class).putExtra(X_TITLE, name).putExtra(X_SLUG, slug)
                .putExtra(X_PLATFORM, platformId).putExtra(X_COUNT, count).putExtra(X_FILES, files).putExtra(X_STREAMED, streamed)
                .putExtra(X_RESUME, last == null ? 0 : last.id).putExtra(X_RESUME_NAME, last == null ? null : last.name)
                .putExtra(X_BACK, back)
                .putExtra(X_FILTER, "platform_ids=" + platformId).putExtra(X_SORT, "name").putExtra(X_ROWS, true);
    }

    /** All games matching a filter (null: everything), as a grid. sort: name, last_played or created_at. */
    static Intent all(Context c, String title, String sub, String filter, String sort) {
        return new Intent(c, GamesActivity.class).putExtra(X_TITLE, title).putExtra(X_SUB, sub)
                .putExtra(X_FILTER, filter).putExtra(X_SORT, sort);
    }

    /** A grid opened from a console's page: gfilter = one of UiPrefs.GFILTER_* to start with, or -1. */
    private Intent grid(Context c, String title, String sub, String filter, String sort, int gfilter) {
        return all(c, title, sub, filter, sort).putExtra(X_GFILTER, gfilter).putExtra(X_SHAPE, slug); // one console: its box shape
    }

    private Store store;
    private LibraryUi ui;
    private BrowseUi bu;
    private String title, slug, filter, sort, sub;
    private int platformId, count, files;
    private boolean streamed, rowsView;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        bu = new BrowseUi(this, ui);
        Intent i = getIntent();
        title = i.getStringExtra(X_TITLE);
        if (title == null) title = "Games";
        sub = i.getStringExtra(X_SUB);
        slug = i.getStringExtra(X_SLUG);
        shapeSlug = slug != null ? slug : i.getStringExtra(X_SHAPE);
        filter = i.getStringExtra(X_FILTER);
        sort = i.getStringExtra(X_SORT);
        if (sort == null) sort = "name";
        platformId = i.getIntExtra(X_PLATFORM, 0);
        count = i.getIntExtra(X_COUNT, 0);
        files = i.getIntExtra(X_FILES, -1);
        streamed = i.getBooleanExtra(X_STREAMED, false);
        rowsView = i.getBooleanExtra(X_ROWS, false) && slug != null;
        if (rowsView) buildConsole(); else buildGrid(i.getIntExtra(X_GFILTER, -1));
    }

    /** On a phone a console's page and a grid of games turn: upright they lay themselves out in one narrow column. */
    @Override
    public boolean turns() { return true; }

    /** Upright on a phone the Back bar carries the name: the console's, or the list's. */
    @Override
    String backTitle() { return rowsView ? title : shownTitle(); }

    /** A console's page and its grids sit under Consoles; any other list under the tab it was opened from. */
    @Override
    int underTab() { return rowsView || platformId > 0 || shapeSlug != null ? 1 : under; }

    private final int under = place; // (the tab it was opened from)

    /**
     * The phone turned: the page re-arranges what it has. A console's page moves its billboard about and its rows'
     * margins; a grid re-counts its columns and swaps its Sort / Filter controls, the same game kept in view. Nothing
     * is asked of the server again.
     */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (rowsView) {
            if (heroRow == null) return;
            Look.Anchor at = Look.anchor(sv); // the row nearest the top stays there
            arrangeConsole(form == Device.NARROW);
            Look.restore(sv, at);
            return;
        }
        if (gridView == null) return;
        final int pos = gridView.getFirstVisiblePosition();
        if (newForm) arrangeGrid(form == Device.NARROW);
        gridView.post(() -> { if (pos > 0 && pos < adapter.getCount()) gridView.setSelection(pos); });
    }

    private void setCount(int c) {
        count = c;
        allBtn.setText("All games");
        // (upright on a phone the number is beside the art, and the button has no room for it)
        if (count > 0 && !Look.narrow(this)) ui.buttonSuffix(allBtn, "· " + String.format(Locale.US, "%,d", count));
    }

    private String baseOrNull() {
        return Library.known(store.active());
    }

    // ==== the console page ===========================================================================

    private ScrollView sv;
    private LinearLayout heroButtons;
    private ViewGroup strip; // the facts: a pill (LinearLayout), or upright on a phone a FlowRow of chips
    private TextView eyebrowV, descV, allBtn;
    private View resumeBtn;
    private LinearLayout slotCont, slotGenres, slotTop, slotMulti, slotFav, slotRecent, slotNever;
    private final List<LinearLayout> sectionItems = new ArrayList<>(); // focus rows, top to bottom
    private final List<View> sectionSlots = new ArrayList<>();
    private final WeakHashMap<View, View> lastIn = new WeakHashMap<>(); // row -> item last used in it
    private int playedCount = -1;
    private double hoursPlayed = -1;
    private JSONObject container;

    private void buildConsole() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        // the page scrolls only where this screen says (Look.scrollIntoView), not by Android's own nudges
        sv = new ScrollView(this) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }
        };
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setFillViewport(true);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setPadding(0, 0, 0, ui.px(40));
        sv.addView(column);

        column.addView(hero(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(500)));
        sectionItems.add(heroButtons);
        sectionSlots.add(heroButtons);
        slotCont = slot(column);
        slotGenres = slot(column);
        slotTop = slot(column);
        slotMulti = slot(column);
        slotFav = slot(column);
        slotRecent = slot(column);
        slotNever = slot(column);
        String back = getIntent().getStringExtra(X_BACK); // the screen it was opened from: Home or the Consoles tab
        ui.mountHints(root, sv, "OK", "Open", "Hold OK", "More", "Y", "Favorite", "Back", back != null ? back : "Library");
        // Resume when the opener knew your last game here; the page's own answer only changes its game later. The
        // first focus is decided here, once: Resume, else All games. Nothing late takes it (a Resume that came in
        // half a second later used to pull the focus off All games on a Fire TV).
        int last = getIntent().getIntExtra(X_RESUME, 0);
        String lastName = getIntent().getStringExtra(X_RESUME_NAME);
        if (last > 0 && lastName != null) {
            Library.Game g = new Library.Game();
            g.id = last;
            g.name = lastName;
            g.platform = slug;
            setResume(g);
        }
        if (Look.narrow(this)) arrangeConsole(true);
        (resumeBtn != null ? resumeBtn : allBtn).requestFocus();
        loadConsole();
    }

    private FrameLayout heroView, heroArt;
    private LinearLayout heroRow, heroInfo, heroCol;
    private TextView randomBtn;
    private View randomRound;
    private ImageView heroPic;
    private TextView heroName;

    /**
     * The console's page for the way the phone is held (touch only; nothing is built again). Upright: its name is on
     * the Back bar, so the banner is short: the art small beside the numbers, a line about how its games play, then
     * one line of buttons (Resume, All games, the die), and the rows at the narrow edge. Sideways, the TV's layout.
     */
    private void arrangeConsole(boolean narrow) {
        int in = ui.inset(), e = ui.px(ui.edge());
        ViewGroup.LayoutParams hl = heroView.getLayoutParams();
        hl.height = narrow ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(500);
        heroView.setLayoutParams(hl);
        heroCol.setPadding(0, 0, 0, narrow ? ui.px(28) - in : 0);
        heroRow.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                narrow ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT));
        heroRow.setGravity(narrow ? Gravity.CENTER_VERTICAL : Gravity.NO_GRAVITY);
        heroRow.setPadding(e, ui.px(narrow ? 16 : 96), e, 0);
        heroArt.setLayoutParams(new LinearLayout.LayoutParams(ui.px(narrow ? 144 : 340), ui.px(narrow ? 144 : 340)));
        heroPic.setLayoutParams(new FrameLayout.LayoutParams(ui.px(narrow ? 112 : 270), ui.px(narrow ? 112 : 270), Gravity.CENTER));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = ui.px(narrow ? 28 : 56);
        heroInfo.setLayoutParams(il);
        heroInfo.setPadding(0, narrow ? 0 : ui.px(6), 0, 0);
        heroName.setVisibility(narrow ? View.GONE : View.VISIBLE);
        descV.setSingleLine(!narrow);
        if (narrow) descV.setMaxLines(3);
        // the facts: one pill sideways; upright two plain lines beside the art
        int at = heroInfo.indexOfChild(strip);
        if (narrow != strip instanceof LibraryUi.FlowRow && at >= 0) {
            heroInfo.removeViewAt(at);
            strip = narrow ? new LibraryUi.FlowRow(this, ui.px(10), ui.px(8)) : stripPill();
            LinearLayout.LayoutParams nl = narrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(40));
            nl.topMargin = ui.px(narrow ? 10 : 16);
            heroInfo.addView(strip, at, nl);
            fillStrip();
        }
        // the line about the console and the buttons: under the name sideways, under the whole banner upright
        ViewGroup to = narrow ? heroCol : heroInfo;
        if (descV.getParent() != to) {
            ((ViewGroup) descV.getParent()).removeView(descV);
            ((ViewGroup) heroButtons.getParent()).removeView(heroButtons);
            to.addView(descV);
            to.addView(heroButtons);
        }
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.topMargin = ui.px(narrow ? 20 : 16);
        dl.leftMargin = dl.rightMargin = narrow ? e : 0;
        descV.setLayoutParams(dl);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = ui.px(narrow ? 20 : 24) - in;
        bl.leftMargin = narrow ? e - in : -in;
        bl.rightMargin = narrow ? e - in : 0;
        heroButtons.setLayoutParams(bl);
        arrangeButtons();
        for (LinearLayout s : new LinearLayout[]{slotCont, slotGenres, slotTop, slotMulti, slotFav, slotRecent, slotNever}) {
            s.setPadding(e, s.getPaddingTop(), e, s.getPaddingBottom());
        }
    }

    /**
     * The billboard's buttons, in one line either way. Upright: Resume takes the room that is left and says its game
     * under its word, All games beside it, the die alone at the end.
     */
    private void arrangeButtons() {
        if (!Device.touch(this)) return;
        boolean narrow = Look.narrow(this);
        int in = ui.inset();
        if (randomRound != null) {
            randomRound.setVisibility(narrow ? View.VISIBLE : View.GONE);
            randomBtn.setVisibility(narrow ? View.GONE : View.VISIBLE);
        }
        View wide = resumeBtn != null ? resumeBtn : allBtn; // the one that takes the room left over, upright
        boolean first = true;
        for (int i = 0; i < heroButtons.getChildCount(); i++) {
            View b = heroButtons.getChildAt(i);
            LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) b.getLayoutParams();
            if (b != randomRound) {
                l.width = narrow && b == wide ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT;
                l.weight = narrow && b == wide ? 1 : 0;
            }
            l.leftMargin = first ? 0 : ui.px(narrow ? 12 : 14) - 2 * in;
            l.topMargin = 0;
            b.setLayoutParams(l);
            if (b.getVisibility() != View.GONE) first = false;
        }
        allBtn.setGravity(narrow ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        setCount(count);
        resumeLabel();
    }

    /** Resume's words for the way the phone is held: its game beside the word, or (upright) under it. */
    private void resumeLabel() {
        if (resumeBtn == null || resumeGame == null) return;
        TextView b = (TextView) resumeBtn;
        String word = HomeFeed.startWord(resumeGame.id);
        if (Look.narrow(this)) {
            b.setMaxWidth(Integer.MAX_VALUE);
            ui.buttonUnder(b, word, resumeGame.name);
        } else {
            b.setSingleLine(true);
            b.setMaxWidth(ui.px(620));
            b.setText(word);
            ui.buttonSuffix(b, "\u00B7 " + resumeGame.name);
        }
    }

    /** The facts' pill (sideways and on a TV). */
    private LinearLayout stripPill() {
        LinearLayout s = new LinearLayout(this);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.setPadding(ui.px(18), 0, ui.px(18), 0);
        GradientDrawable sbg = ui.round(Look.HERO_CHIP, 20);
        sbg.setStroke(Math.max(1, ui.px(1)), Look.WHITE_14);
        s.setBackground(sbg);
        return s;
    }

    private LinearLayout slot(LinearLayout column) {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setClipChildren(false);
        s.setClipToPadding(false);
        s.setPadding(ui.px(ui.edge()), 0, ui.px(ui.edge()), 0);
        s.setVisibility(View.GONE);
        if (Device.touch(this)) Look.mark(s, column.getChildCount()); // by finger: a place a turn comes back to
        column.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }

    private View hero() {
        int h = BrowseUi.hue(slug);
        FrameLayout hero = new FrameLayout(this);
        hero.setClipChildren(false);
        hero.setBackground(backdrop(h));
        heroView = hero;
        if (Device.touch(this)) Look.mark(hero, -1);

        LinearLayout row = new LinearLayout(this);
        heroRow = row;
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(ui.px(96), ui.px(96), ui.px(96), 0);

        // the console's own art in a big rounded tile
        FrameLayout art = new FrameLayout(this);
        GradientDrawable artBg = new GradientDrawable();
        artBg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        artBg.setColors(new int[]{BrowseUi.hsl(h, 45, 34), BrowseUi.hsl(h, 50, 14)});
        artBg.setGradientCenter(.5f, .4f);
        artBg.setGradientRadius(ui.px(260));
        artBg.setCornerRadius(ui.px(28));
        artBg.setStroke(Math.max(1, ui.px(1)), Look.WHITE_12);
        art.setBackground(artBg);
        art.setElevation(ui.px(30));
        heroArt = art;
        ImageView pic = new ImageView(this);
        heroPic = pic;
        pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pic.setElevation(ui.px(8));
        Library.picture(this, pic, Library.consoleArt(slug), ui.px(270), ui.px(270));
        art.addView(pic, new FrameLayout.LayoutParams(ui.px(270), ui.px(270), Gravity.CENTER));
        row.addView(art, new LinearLayout.LayoutParams(ui.px(340), ui.px(340)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setClipChildren(false);
        info.setClipToPadding(false);
        info.setPadding(0, ui.px(6), 0, 0);
        heroInfo = info;
        eyebrowV = ui.eyebrow("Console");
        info.addView(eyebrowV);
        TextView name = ui.line(title, 72, LibraryUi.TEXT, true);
        heroName = name;
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(16);
        info.addView(name, nl);
        strip = stripPill();
        LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(40));
        stl.topMargin = ui.px(16);
        info.addView(strip, stl);
        fillStrip();
        descV = ui.text("", 20, LibraryUi.MUTED, 400);
        descV.setSingleLine(true);
        descV.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dl = LibraryUi.wrap();
        dl.topMargin = ui.px(16);
        info.addView(descV, dl);
        descV.setText(describe());

        int in = ui.inset();
        heroButtons = new LinearLayout(this);
        heroButtons.setGravity(Gravity.CENTER_VERTICAL);
        heroButtons.setClipChildren(false);
        heroButtons.setClipToPadding(false);
        allBtn = ui.button(LibraryUi.SECONDARY, "All games", Icons.I.GRID, LibraryUi.S_76, this::allGames);
        ui.buttonSuffix(allBtn, count > 0 ? "· " + String.format(Locale.US, "%,d", count) : null);
        heroButtons.addView(allBtn);
        TextView random = ui.button(LibraryUi.SECONDARY, "Random game", Icons.I.DICE, LibraryUi.S_76, () -> randomGame(platformQuery()));
        LinearLayout.LayoutParams rl = (LinearLayout.LayoutParams) random.getLayoutParams();
        rl.leftMargin = ui.px(14) - 2 * in;
        heroButtons.addView(random);
        randomBtn = random;
        if (Device.touch(this)) { // upright on a phone: the die alone, round, at the end of the one line of buttons
            randomRound = ui.roundButton(Icons.I.DICE, "Random game", () -> randomGame(platformQuery()));
            randomRound.setVisibility(View.GONE);
            heroButtons.addView(randomRound);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = ui.px(16 + 8) - in;
        bl.leftMargin = -in;
        info.addView(heroButtons, bl);

        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = ui.px(56);
        row.addView(info, il);
        heroCol = new LinearLayout(this);
        heroCol.setOrientation(LinearLayout.VERTICAL);
        heroCol.setClipChildren(false);
        heroCol.setClipToPadding(false);
        heroCol.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        hero.addView(heroCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return hero;
    }

    /** The banner behind the hero: the console's colour, a glow at the top right, fading into the page left and down. */
    private Drawable backdrop(int h) {
        Drawable base = BrowseUi.linear(120, new int[]{BrowseUi.hsl(h, 50, 16), BrowseUi.hsl(h, 60, 32), BrowseUi.hsl(h + 40, 70, 50)},
                new float[]{0, .55f, 1});
        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        int gc = BrowseUi.hsl(h + 30, 85, 64);
        glow.setColors(new int[]{(gc & 0x00FFFFFF) | 0xB3000000, gc & 0x00FFFFFF});
        glow.setGradientCenter(1505f / 1920f, 195f / 500f);
        glow.setGradientRadius(ui.px(560));
        // the board's shades: left 0% solid, 40% .92, 70% .45, 100% .10; bottom 0% solid, 20% .75, 55% clear
        Drawable left = BrowseUi.linear(90, new int[]{BrowseUi.shade(1), BrowseUi.shade(.92f), BrowseUi.shade(.45f), BrowseUi.shade(.10f)},
                new float[]{0, .4f, .7f, 1});
        Drawable bottom = BrowseUi.linear(0, new int[]{BrowseUi.shade(1), BrowseUi.shade(.75f), BrowseUi.shade(0)},
                new float[]{0, .2f, .55f});
        return new LayerDrawable(new Drawable[]{base, glow, left, bottom});
    }

    /** "2,266 games | 31 played | 146 h playing time | Streams from your server with Dolphin". */
    private void fillStrip() {
        strip.removeAllViews();
        if (strip instanceof LibraryUi.FlowRow) { // upright on a phone: the numbers on a line, how it plays under it
            StringBuilder n = new StringBuilder(String.format(Locale.US, "%,d %s", count, count == 1 ? "game" : "games"));
            if (playedCount >= 0) n.append(" \u00B7 ").append(String.format(Locale.US, "%,d", playedCount)).append(" played");
            if (hoursPlayed > 0) n.append(" \u00B7 ").append(hoursPlayed < 1 ? "<1 h" : Math.round(hoursPlayed) + " h");
            strip.addView(ui.text(n.toString(), 26, LibraryUi.TEXT, 700), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            String how = null;
            if (Library.isStreamed(slug) || (streamed && !Library.streamsKnown())) {
                String emu = Library.emulator(slug);
                how = "Streams from " + Store.Server.inSentence(store.active()) + (emu.isEmpty() ? "" : " with " + emu);
            } else if (Library.worksOnThisTv(slug)) how = "Plays on " + Device.here(this);
            else if (Library.streamsKnown()) how = "Can't play here yet";
            if (how != null) {
                TextView h = ui.text(how, 22, LibraryUi.MUTED, 400);
                h.setMaxLines(2);
                h.setEllipsize(TextUtils.TruncateAt.END);
                strip.addView(h, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            return;
        }
        stripPart(null, 0, String.format(Locale.US, "%,d", count), count == 1 ? "game" : "games");
        if (playedCount >= 0) stripPart(Icons.I.PAD, Look.GREEN, String.format(Locale.US, "%,d", playedCount), "played");
        if (hoursPlayed > 0) stripPart(Icons.I.CLOCK, Look.LAVENDER, hoursPlayed < 1 ? "<1 h" : Math.round(hoursPlayed) + " h", "playing time");
        if (Library.isStreamed(slug) || (streamed && !Library.streamsKnown())) {
            String emu = Library.emulator(slug);
            stripPart(Icons.I.STREAM, Look.BLUE, "Streams", "from " + Store.Server.inSentence(store.active()) + (emu.isEmpty() ? "" : " with " + emu));
        } else if (Library.worksOnThisTv(slug)) {
            stripPart(Icons.here(this), Look.GREEN, "Plays", "on " + Device.here(this));
        } else if (Library.streamsKnown()) {
            stripPart(Icons.I.LOCK, Look.AMBER, "Can't play", "here yet");
        }
    }

    private void stripPart(Icons.Icon icon, int color, String bold, String label) {
        ViewGroup strip = this.strip;
        if (strip instanceof LibraryUi.FlowRow) { // upright on a phone: each part its own chip, kept whole when the line wraps
            LinearLayout piece = stripPill();
            strip.addView(piece, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(40)));
            strip = piece;
        } else if (strip.getChildCount() > 0) {
            View sep = new View(this);
            sep.setBackgroundColor(0x29FFFFFF);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(Math.max(1, ui.px(1)), ui.px(22));
            sl.leftMargin = ui.px(14);
            sl.rightMargin = ui.px(14);
            strip.addView(sep, sl);
        }
        if (icon != null) {
            ImageView iv = ui.iconView(icon, color, 18);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(ui.px(18), ui.px(18));
            il.rightMargin = ui.px(7);
            strip.addView(iv, il);
        }
        strip.addView(ui.text(bold, 18, LibraryUi.TEXT, 700));
        TextView l = ui.text(label, 16, LibraryUi.MUTED, 400);
        l.setSingleLine(true);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.leftMargin = ui.px(7);
        strip.addView(l, ll);
    }

    /** A plain line about how this console's games play here. */
    private String describe() {
        StringBuilder sb = new StringBuilder();
        if (Library.isStreamed(slug)) {
            sb.append("Games stream from ").append(Store.Server.inSentence(store.active())).append(".");
            if (container != null) {
                if (container.optBoolean("supports_live_states")) sb.append(" Save states work in every game.");
                if (container.has("supports_save_picker") && !container.optBoolean("supports_save_picker"))
                    sb.append(" In-game saves load by themselves.");
            }
            if (Library.worksOnThisTv(slug)) sb.append(" They also play on ").append(Device.here(this)).append(".");
        } else if (Library.worksOnThisTv(slug)) {
            sb.append("Games play right here on ").append(Device.here(this)).append(", in RomM's player.");
        } else if (Library.streamsKnown()) {
            sb.append("Nothing here can play these games yet: no stream on your server and no player on ")
                    .append(Device.here(this)).append(".");
        }
        return sb.toString();
    }

    private String platformQuery() {
        return "platform_ids=" + platformId + "&" + Library.GROUPED;
    }

    /** "GameCube" for "Nintendo GameCube" (the boards' hints and grid titles). */
    private String shortTitle() {
        return BrowseUi.plainConsoleName(title);
    }

    private void allGames() {
        startActivity(grid(this, shortTitle() + " · all games", count > 0 ? LibraryUi.games(count) : null,
                "platform_ids=" + platformId, "name", -1).putExtra(X_PLATFORM, platformId).putExtra(X_REMEMBER, true));
    }

    private void openGrid(String what, String extraFilter, String sortBy, int gfilter) {
        startActivity(grid(this, shortTitle() + " · " + what, null, "platform_ids=" + platformId + extraFilter, sortBy, gfilter)
                .putExtra(X_PLATFORM, platformId));
    }

    /** The screen was left: long jobs stop asking RomM (they share the app's few worker threads). */
    private boolean gone() {
        return isFinishing() || isDestroyed();
    }

    private boolean consoleLoaded;
    private String playedKey;
    private Library.Game resumeGame;

    @Override
    protected void onResume() {
        super.onResume();
        // back from a game: Resume and Continue playing follow what you just played
        if (rowsView && consoleLoaded) {
            final String known = baseOrNull();
            Library.WORK.execute(() -> {
                String b = known != null ? known : Library.base(store.active());
                if (b != null && !gone()) loadPlayed(b);
            });
        }
    }

    private int askedFiles = -1; // (Library.WORK only)

    /**
     * Games, not files: RomM's platform counts each version and disk (616 files are 592 games). The kept number came
     * with the console's card; asked again here, because RomM can group files into games anew (a game matched later)
     * without the number of files changing, and this page's All games grid counts live: both say the same, and the
     * card follows once kept (LibraryActivity.keptCounts on its return). The kept number shows at once; RomM's answer
     * comes on the side (ahead of the library's round of every console, and once with it: GameCounts.askAside), so
     * the rows below never wait for it. Worker thread.
     */
    private void askCount(String b, int n) {
        if (n <= 0 || n == askedFiles) return;
        askedFiles = n;
        String sid = store.active().id;
        final int kept = GameCounts.known(this, sid, platformId, n);
        if (kept > 0) page(() -> { if (kept != count) { setCount(kept); fillStrip(); descV.setText(describe()); } });
        GameCounts.askAside(getApplicationContext(), sid, b, platformId, n, games -> {
            if (!gone()) page(() -> { if (games != count) { setCount(games); fillStrip(); descV.setText(describe()); } });
        });
    }

    private void loadConsole() {
        final String known = baseOrNull();
        Library.WORK.execute(() -> {
            String b = known != null ? known : Library.base(store.active());
            if (b == null) { page(() -> descV.setText("Can't reach your server right now")); return; }
            askCount(b, files); // first: the library may still be asking RomM for every console's number
            Library.streamed(b); // so "Streamed" / "On this TV" are known
            final String q = platformQuery(), r = b + "/api/roms?" + q;
            final int nPlayed = loadPlayed(b);
            ui(() -> consoleLoaded = true);
            if (gone()) return;
            final JSONObject plat = BrowseData.platform(b, platformId);
            final JSONObject cont = Library.isStreamed(slug) ? BrowseData.container(b, slug) : null;
            page(() -> {
                container = cont;
                if (plat != null) {
                    int c = plat.optInt("rom_count", -1);
                    if (c > 0 && count <= 0) setCount(c);
                    eyebrowV.setText(eyebrow(plat));
                }
                fillStrip();
                descV.setText(describe());
            });
            if (gone()) return;
            if (plat != null) askCount(b, plat.optInt("rom_count", -1)); // (asks again only when the number of files changed)
            if (gone()) return;

            // RomM's filter values (genres, player counts) once for the rows that need them
            final JSONObject fv = BrowseData.filterValues(b, q);
            final int genreTotal = BrowseData.values(fv, "genres").size();
            final List<String[]> genres = genreTotal > 0 ? BrowseData.genres(b, q, fv, 12, this::gone) : new ArrayList<>();
            page(() -> genreRow(genres, genreTotal));
            if (gone()) return;

            BrowseData.Page top = BrowseData.page(r + "&order_by=" + SORT_RATING + "&order_dir=desc&limit=7");
            final boolean rated = top.ok;
            page(() -> coverRow(slotTop, Icons.I.STAR, Look.AMBER, "Top rated", "best score first", top.hits, "score", top.total,
                    () -> openGrid("top rated", "", SORT_RATING, -1)));
            if (gone()) return;

            String mq = BrowseData.playersQuery(fv, true);
            BrowseData.Page multi = ranked(r + mq, rated, 7);
            page(() -> coverRow(slotMulti, Icons.I.PEOPLE, Look.GREEN, "Multiplayer", "on the couch, or with people on your server",
                    multi.hits, "players", multi.total, () -> openGrid("multiplayer", "", "name", UiPrefs.GFILTER_MULTI)));
            if (gone()) return;

            BrowseData.Page fav = BrowseData.page(r + "&favorite=true&order_by=name&order_dir=asc&limit=7");
            page(() -> {
                if (fav.ok && fav.hits.isEmpty()) { emptyFavorites(); return; }
                coverRow(slotFav, Icons.I.HEART, Look.PINK, "Favorites", LibraryUi.games(fav.total), fav.hits, null,
                        fav.total > fav.hits.size() ? fav.total : -1, () -> openGrid("favorites", "&favorite=true", "name", -1));
            });
            if (gone()) return;

            BrowseData.Page added = BrowseData.page(r + "&order_by=created_at&order_dir=desc&limit=7");
            page(() -> coverRow(slotRecent, Icons.I.SPARKLE, Look.BLUE, "Recently added", null, added.hits, "added", added.total,
                    () -> openGrid("recently added", "", "created_at", -1)));
            if (gone()) return;

            BrowseData.Page never = ranked(r + "&last_played=false", rated, 7);
            for (Iterator<BrowseData.Hit> it = never.hits.iterator(); it.hasNext(); ) if (it.next().g.lastPlayed != 0) it.remove();
            page(() -> coverRow(slotNever, Icons.I.DICE, Look.AMBER, "Never played",
                    never.total > 0 ? String.format(Locale.US, "%,d game%s you haven't started", never.total, never.total == 1 ? "" : "s") : null,
                    never.hits, null, never.total, () -> openGrid("never played", "&last_played=false", "name", -1)));
            if (gone()) return;

            if (nPlayed != 0) {
                double hrs = BrowseData.hours(b, BrowseData.playedIds(b, q));
                page(() -> { hoursPlayed = hrs; fillStrip(); });
            }
        });
    }

    /**
     * Blocking: the console's played games -> Resume, Continue playing and the played count (only redrawn when
     * they changed). Returns how many games you played (-1 when RomM didn't say).
     */
    private int loadPlayed(String b) {
        final String r = b + "/api/roms?" + platformQuery();
        BrowseData.Page pl = BrowseData.page(r + "&order_by=last_played&order_dir=desc&limit=20");
        for (Iterator<BrowseData.Hit> it = pl.hits.iterator(); it.hasNext(); ) if (it.next().g.lastPlayed == 0) it.remove();
        final List<BrowseData.Hit> played = pl.hits;
        final int nPlayed = BrowseData.total(r + "&last_played=true");
        StringBuilder key = new StringBuilder().append(nPlayed);
        for (BrowseData.Hit h : played) key.append(',').append(h.g.id).append(':').append(h.g.lastPlayed);
        final String k = key.toString();
        page(() -> {
            if (k.equals(playedKey)) return;
            playedKey = k;
            playedCount = nPlayed >= 0 ? nPlayed : played.size();
            fillStrip();
            if (!played.isEmpty()) setResume(played.get(0).g);
            // keep the place when the row is redrawn under the focus
            int at = -1;
            View f = getCurrentFocus();
            ArrayList<View> old = new ArrayList<>();
            int sec = sectionSlots.indexOf(slotCont);
            if (sec >= 0 && f != null) { sectionItems.get(sec).addFocusables(old, View.FOCUS_DOWN); at = old.indexOf(f); }
            List<BrowseData.Hit> cp = played.size() > 7 ? played.subList(0, 7) : played;
            coverRow(slotCont, Icons.I.HISTORY, Look.GREEN, "Continue playing", "your " + shortTitle() + " games, last played first",
                    cp, "played", playedCount > cp.size() ? playedCount : -1,
                    () -> openGrid("played", "&last_played=true", "last_played", -1));
            if (at >= 0) {
                ArrayList<View> now = new ArrayList<>();
                int s2 = sectionSlots.indexOf(slotCont);
                if (s2 >= 0) sectionItems.get(s2).addFocusables(now, View.FOCUS_DOWN);
                if (!now.isEmpty()) now.get(Math.min(at, now.size() - 1)).requestFocus();
                else if (resumeBtn != null) resumeBtn.requestFocus();
            }
        });
        return nPlayed;
    }

    /** No favorites on this console yet: the row's title says how to add some (nothing to focus). */
    private void emptyFavorites() {
        slotFav.removeAllViews();
        slotFav.addView(bu.rowTitle(Icons.I.HEART, Look.PINK, "Favorites", "none here yet: open a game and pick the heart"),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(46)));
        slotFav.setPadding(ui.px(ui.edge()), 0, ui.px(ui.edge()), ui.px(34));
        slotFav.setVisibility(View.VISIBLE);
    }

    /** Best score first when RomM can sort by it, else by name. */
    private BrowseData.Page ranked(String url, boolean rated, int limit) {
        if (rated) {
            BrowseData.Page p = BrowseData.page(url + "&order_by=" + SORT_RATING + "&order_dir=desc&limit=" + limit);
            if (p.ok) return p;
        }
        return BrowseData.page(url + "&order_by=name&order_dir=asc&limit=" + limit);
    }

    private void ui(Runnable r) {
        runOnUiThread(() -> { if (!isFinishing()) r.run(); });
    }

    /**
     * A console page's late data that moves the page (Resume, the count, the facts, a row filling in): by finger
     * drawn only once no hand is on the page (afterHandsOff), each in turn, so a tap meant for "All games" can't
     * land on a Resume that came in front of it, and the row nearest the top stays where it is once you have scrolled
     * down. A TV draws it now.
     */
    private void page(Runnable r) {
        runOnUiThread(() -> afterHandsOff(null, () -> {
            if (isFinishing()) return;
            Look.Anchor at = Device.touch(this) && sv != null && sv.getScrollY() > 0 ? Look.anchor(sv) : null;
            r.run();
            Look.restore(sv, at);
        }));
    }

    /** "NINTENDO · HOME CONSOLE" from RomM's console data. */
    private static String eyebrow(JSONObject plat) {
        List<String> parts = new ArrayList<>();
        String fam = RommApi.str(plat, "family_name");
        if (!fam.isEmpty()) parts.add(fam);
        String cat = RommApi.str(plat, "category");
        if (!cat.isEmpty()) parts.add(cat);
        return parts.isEmpty() ? "Console" : TextUtils.join(" · ", parts);
    }

    /**
     * Resume (purple, first in the hero) with the game you played last; later calls change its game. It never takes
     * the focus itself (buildConsole decides the first focus once).
     */
    private void setResume(final Library.Game g) {
        resumeGame = g;
        startWordFor(g);
        if (resumeBtn != null) {
            resumeLabel();
            return;
        }
        int in = ui.inset();
        TextView b = ui.button(LibraryUi.PRIMARY, HomeFeed.startWord(g.id), Icons.I.PLAY, LibraryUi.S_76,
                () -> { if (resumeGame != null) Library.play(this, store, resumeGame); });
        Hands.guard(b, "Resume on a console's page", () -> resumeGame == null ? 0 : resumeGame.id); // by finger: it arrives late, in front of All games
        resumeBtn = b;
        resumeLabel();
        heroButtons.addView(b, 0);
        ((LinearLayout.LayoutParams) allBtn.getLayoutParams()).leftMargin = ui.px(14) - 2 * in;
        allBtn.requestLayout();
        arrangeButtons(); // (by finger: for the way the phone is held)
    }

    /** Resume or Play, as the game's page would say (HomeFeed.resumes): read once, then the button's word follows. */
    private void startWordFor(final Library.Game g) {
        if (HomeFeed.cachedResumes(g.id) != null) return;
        final String known = baseOrNull();
        final String was = HomeFeed.startWord(g.id);
        HomeFeed.POOL.execute(() -> {
            String b = known != null ? known : Library.base(store.active());
            if (b == null || gone()) return;
            HomeFeed.resumes(b, g.id);
            if (was.equals(HomeFeed.startWord(g.id))) return;
            runOnUiThread(() -> afterHandsOff(null, () -> {
                if (gone() || resumeGame != g || resumeBtn == null) return;
                resumeLabel();
            }));
        });
    }

    /** tag: "score", "players", "added", "played" or null. allCount < 0: no All tile. */
    private void coverRow(LinearLayout slot, Icons.Icon icon, int color, String name, String hint, List<BrowseData.Hit> hits,
                          String tag, int allCount, Runnable all) {
        slot.removeAllViews();
        if (hits.isEmpty()) { slot.setVisibility(View.GONE); return; }
        slot.addView(bu.rowTitle(icon, color, name, hint), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(46)));
        LinearLayout items = bu.rowItems(slot, 24);
        for (BrowseData.Hit h : hits) {
            final Library.Game g = h.g;
            String t = "score".equals(tag) ? BrowseUi.scoreTag(h.o) : "players".equals(tag) ? BrowseUi.playersTag(h.o)
                    : "added".equals(tag) ? BrowseUi.addedTag(h.o) : "played".equals(tag) ? BrowseUi.playedTag(g.lastPlayed) : null;
            bu.add(items, bu.rowCover(g, t, true, () -> Library.openPage(this, g.id), () -> Library.play(this, store, g)));
        }
        if (allCount >= 0 && all != null) bu.add(items, bu.allTile(allCount > 0 ? String.format(Locale.US, "%,d", allCount) : null, all));
        slot.setPadding(ui.px(ui.edge()), 0, ui.px(ui.edge()), ui.px(34));
        slot.setVisibility(View.VISIBLE);
        register(slot, items);
    }

    private void genreRow(List<String[]> genres, int total) {
        slotGenres.removeAllViews();
        if (genres.isEmpty()) { slotGenres.setVisibility(View.GONE); return; }
        slotGenres.addView(bu.rowTitle(Icons.I.BOOKMARKS, Look.PINK, "Browse by genre",
                total + (total == 1 ? " genre" : " genres") + " on this console"),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(46)));
        LinearLayout items = bu.rowItems(slotGenres, 12);
        for (final String[] gn : genres) {
            TextView c = ui.chipI(null, gn[0], LibraryUi.C_52, () -> openGrid(gn[0], "&genres=" + Library.enc(gn[0]), "name", -1));
            SpannableStringBuilder sb = new SpannableStringBuilder(gn[0] + " ");
            sb.setSpan(new BrowseUi.Gap(ui.px(10)), sb.length() - 1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int st = sb.length();
            sb.append(String.format(Locale.US, "%,d", Integer.parseInt(gn[1])));
            sb.setSpan(new ForegroundColorSpan(LibraryUi.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new Look.FontSpan(Look.font(400), ui.px(17)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            c.setText(sb);
            bu.add(items, c);
        }
        slotGenres.setPadding(ui.px(ui.edge()), 0, ui.px(ui.edge()), ui.px(49));
        slotGenres.setVisibility(View.VISIBLE);
        register(slotGenres, items);
    }

    /** Keeps the focus rows in page order (rows arrive in any order). */
    private void register(View slot, LinearLayout items) {
        int at = sectionSlots.indexOf(slot);
        if (at >= 0) { sectionItems.set(at, items); return; }
        View[] order = {heroButtons, slotCont, slotGenres, slotTop, slotMulti, slotFav, slotRecent, slotNever};
        int mine = java.util.Arrays.asList(order).indexOf(slot);
        int pos = 0;
        while (pos < sectionSlots.size() && java.util.Arrays.asList(order).indexOf(sectionSlots.get(pos)) < mine) pos++;
        sectionSlots.add(pos, slot);
        sectionItems.add(pos, items);
    }

    /** The focus row (index in sectionItems) holding the focus, or -1. */
    private int focusRow(View f) {
        int sec = -1;
        for (View v = f; v != null && sec < 0; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            sec = sectionItems.indexOf(v);
        }
        return sec;
    }

    /** Left / Right stop at a row's ends (Android would jump into another row, maybe off screen). */
    private boolean atRowEnd(boolean right) {
        View f = getCurrentFocus();
        if (f == null) return false;
        int sec = focusRow(f);
        if (sec < 0) return false;
        return android.view.FocusFinder.getInstance().findNextFocus(sectionItems.get(sec), f,
                right ? View.FOCUS_RIGHT : View.FOCUS_LEFT) == null;
    }

    /** Up / Down between rows: back to the item you last used in a row, else the same place, clamped. */
    private boolean moveVertically(boolean down) {
        View f = getCurrentFocus();
        if (f == null) return false;
        int sec = focusRow(f);
        if (sec < 0) return false;
        LinearLayout from = sectionItems.get(sec);
        ArrayList<View> mine = new ArrayList<>();
        from.addFocusables(mine, View.FOCUS_DOWN);
        int idx = Math.max(0, mine.indexOf(f));
        lastIn.put(from, f);
        for (int j = sec + (down ? 1 : -1); j >= 0 && j < sectionItems.size(); j += down ? 1 : -1) {
            LinearLayout s = sectionItems.get(j);
            View slot = sectionSlots.get(j);
            if (slot.getVisibility() != View.VISIBLE || !s.hasFocusable()) continue;
            View t = lastIn.get(s);
            if (t == null || !t.isAttachedToWindow()) {
                ArrayList<View> items = new ArrayList<>();
                s.addFocusables(items, View.FOCUS_DOWN);
                if (items.isEmpty()) continue;
                t = items.get(Math.min(idx, items.size() - 1));
            }
            t.requestFocus();
            if (j == 0) {
                android.animation.ObjectAnimator an = android.animation.ObjectAnimator.ofInt(sv, "scrollY", 0).setDuration(Look.SCROLL_MS);
                an.setInterpolator(Look.EASE);
                an.start();
            } else {
                Look.scrollIntoView(sv, slot);
            }
            return true;
        }
        return true; // nothing further that way
    }

    // ==== the grid ====================================================================================

    private FrameLayout content;
    private View header;
    private TextView titleV, empty;
    private LinearLayout sortSeg, filterSeg;
    private boolean ranked; // a hand-picked list in RomM's own order (Recommended for you): no Sort
    private GridView gridView;
    private int coverW, coverH; // the grid's art size in pixels
    private int wideCoverW;     // its width sideways (and on a TV): the board's 194, or as wide as the console's box at 272 high
    private float gridShape;    // its covers' shape (width / height): the console's own box, or the board's 194 x 272
    private String shapeSlug; // the one console this grid shows (its covers share a shape), or null
    private static final String X_SHAPE = "shape";
    private GameAdapter adapter;
    private BrowseUi.Slider slider;
    private int sortIdx, filterIdx;
    // RomM's player counts for the Multiplayer / 1 player filters (one each: a quick switch can't mix them up)
    private volatile String playersMulti, playersSolo;
    private boolean favoritesInFilter, remember, quietSort;
    private String[] sortNames, sortBy; // the Sort control's options (UiPrefs' plus "Best score" when opened that way)

    private void buildGrid(int gfilter) {
        favoritesInFilter = filter != null && filter.contains("favorite=true");
        // the last Sort / Filter come back on "All games" lists only; rows' All tiles, genres and collections open as asked
        remember = getIntent().getBooleanExtra(X_REMEMBER, false)
                || ((filter == null || filter.isEmpty()) && "name".equals(sort) && gfilter < 0);
        sortNames = UiPrefs.GSORT_NAMES;
        sortBy = UiPrefs.GSORT_ORDER_BY;
        if (indexOf(sortBy, sort) < 0) { // e.g. best score first, from a console's Top rated row
            sortNames = append(sortNames, SORT_RATING.equals(sort) ? "Best score" : sort);
            sortBy = append(sortBy, sort);
        }
        sortIdx = indexOf(sortBy, sort);
        if (remember) { sortIdx = UiPrefs.gridSort(this); sort = sortBy[sortIdx]; }
        filterIdx = gfilter >= 0 ? gfilter : favoritesInFilter ? UiPrefs.GFILTER_FAVORITES : remember ? UiPrefs.gridFilter(this) : UiPrefs.GFILTER_ALL;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        content = new FrameLayout(this);
        content.setClipChildren(false);
        int in = ui.inset();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.BOTTOM);
        head.setBackgroundColor(LibraryUi.BG);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.setPadding(ui.px(96), 0, ui.px(96), ui.px(30) - in);
        gridEyebrow = ui.eyebrow("Games");
        head.addView(gridEyebrow);
        titleV = ui.line("", 56, LibraryUi.TEXT, true);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(10);
        head.addView(titleV, tl);
        // a hand-picked list (Recommended for you): RomM keeps its own order there and ignores any sort
        ranked = filter != null && filter.startsWith("rom_ids=");
        LinearLayout controls = wideControls(in);
        TextView random = randomChip;
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = ui.px(24) - in;
        head.addView(controls, cl);
        header = head;
        gridHead = head;
        controlsV = controls;
        content.addView(head, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(300), Gravity.TOP));

        // a console's own grid, with "Box's own shape": columns as wide as that console's box art
        boolean own = shapeSlug != null && Covers.natural(this);
        gridShape = own ? Covers.clamp(Covers.console(shapeSlug)) : BrowseUi.CW / BrowseUi.CH;
        coverW = wideCoverW = own ? Covers.width(ui.px(BrowseUi.CH), gridShape) : ui.px(BrowseUi.CW);
        coverH = ui.px(BrowseUi.CH);
        // by finger the grid counts its columns from its width (a turn re-counts them); the TV's is fixed
        gridView = Device.touch(this) ? new BrowseUi.AutoGrid(this, coverW + 2 * in, 0) : new GridView(this);
        gridView.setId(View.generateViewId());
        int cols = coverW == ui.px(BrowseUi.CW) ? COLS : Math.max(3, Math.min(12, ui.px(1728) / (coverW + 2 * in))); // 1728: the grid's width on the board
        gridView.setNumColumns(cols);
        gridView.setColumnWidth(coverW + 2 * in);
        gridView.setStretchMode(GridView.STRETCH_SPACING);
        gridView.setVerticalSpacing(ui.px(360 - BrowseUi.CELL_H));
        gridView.setVerticalScrollBarEnabled(false);
        gridView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        gridView.setClipToPadding(false);
        gridView.setClipChildren(false);
        gridView.setPadding(0, ui.px(300) - in, 0, ui.px(40)); // the art's top at 300 (cells carry the ring's room)
        gridView.setSelector(new android.graphics.drawable.ColorDrawable(0));
        gridView.setDrawSelectorOnTop(false);
        gridView.setFocusable(true);
        adapter = new GameAdapter();
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener((p, v, pos, id) -> { Library.Game g = adapter.at(pos); if (g != null) Library.openPage(this, g.id); });
        gridView.setOnItemLongClickListener((p, v, pos, id) -> { Library.Game g = adapter.at(pos); if (g != null) QuickActions.show(this, store, g, null, hearts(v)); return true; });
        gridView.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            View lastSel;
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (lastSel != null) adapter.mark(lastSel, false);
                if (gridView.hasFocus()) adapter.mark(v, true);
                lastSel = v;
                markLetter(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        gridView.setOnFocusChangeListener((v, has) -> { View s = gridView.getSelectedView(); if (s != null) adapter.mark(s, has); });
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(ui.px(1728) + 2 * in, ViewGroup.LayoutParams.MATCH_PARENT);
        gl.leftMargin = ui.px(96) - in;
        content.addView(gridView, gl);

        slider = bu.new Slider();
        FrameLayout.LayoutParams sl = slider.params();
        sl.topMargin = ui.px(300) - in;
        slider.pick = this::jumpToLetter;
        slider.done = () -> gridView.requestFocus();
        slider.setVisibility(View.GONE);
        content.addView(slider, sl);

        empty = ui.text("", 22, LibraryUi.MUTED, 400);
        empty.setVisibility(View.GONE);
        FrameLayout.LayoutParams el = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        el.leftMargin = ui.px(96);
        el.topMargin = ui.px(330);
        content.addView(empty, el);

        BrowseUi.follow(gridView, header, slider, Device.touch(this) ? 0 : ui.px(300), null); // (by finger: the header's own height)
        // Down from the header lands in the grid (it lies under the header, so Android's own search misses it)
        for (LinearLayout seg : new LinearLayout[]{sortSeg, filterSeg}) {
            for (int i = 0; i < seg.getChildCount(); i++) seg.getChildAt(i).setNextFocusDownId(gridView.getId());
        }
        random.setNextFocusDownId(gridView.getId());
        upFromGrid();

        ui.mountHints(root, content, "OK", "Game page", "Hold OK", "More", "Y", "Favorite", "Back", "Up one level");
        showTitle(sub);
        // the board starts on the chosen sort
        View start = sortIdx >= 0 && !ranked ? sortSeg.getChildAt(sortIdx) : filterSeg.getChildAt(Math.max(0, filterIdx));
        if (start != null) start.requestFocus();
        if (Device.touch(this)) { // the header's height decides where the grid starts (upright it wraps)
            head.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (b - t != ob - ot) placeUnderHeader(b - t); });
            if (Look.narrow(this)) arrangeGrid(true);
        }
        loadPage(0, true);
    }

    private LinearLayout gridHead;
    private View controlsV, gridEyebrow;
    private TextView randomChip;

    /** Sort and Filter with every option showing, and Random game (on a TV, and a phone held sideways). */
    private LinearLayout wideControls(int in) {
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        sortSeg = ui.seg(sortNames, sortIdx, LibraryUi.SEG_BOX, this::sortPicked);
        View sortBox = ui.labelBox(Icons.I.SORT, "Sort", sortSeg);
        if (ranked) sortBox.setVisibility(View.GONE);
        controls.addView(sortBox);
        filterSeg = ui.seg(UiPrefs.GFILTER_NAMES, filterIdx, LibraryUi.SEG_BOX, this::filterPicked);
        LinearLayout.LayoutParams fl = LibraryUi.wrap();
        fl.leftMargin = ranked ? 0 : ui.px(24);
        controls.addView(ui.labelBox(Icons.I.FILTER, "Filter", filterSeg), fl);
        controls.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        TextView random = ui.chipI(Icons.I.DICE, "Random game", LibraryUi.C_56, () -> randomGame(null));
        ui.chipAccent(random);
        LinearLayout.LayoutParams rl = (LinearLayout.LayoutParams) random.getLayoutParams();
        rl.rightMargin = -in;
        controls.addView(random);
        randomChip = random;
        return controls;
    }

    /** Upright on a phone: Sort and Filter as chips (each opens its list) and Random game as a die, on one line. */
    private View narrowControls(int in) {
        sortSeg = null;
        filterSeg = null;
        LibraryUi.FlowRow row = new LibraryUi.FlowRow(this, ui.px(12) - 2 * in, ui.px(12) - 2 * in);
        if (!ranked) row.addView(ui.choice(Icons.I.SORT, "Sort", sortNames, sortIdx, LibraryUi.SEG_BOX, this::sortPicked));
        row.addView(ui.choice(Icons.I.FILTER, "Filter", UiPrefs.GFILTER_NAMES, filterIdx, LibraryUi.SEG_BOX, this::filterPicked));
        TextView random = ui.chipI(Icons.I.DICE, "", LibraryUi.C_52, () -> randomGame(null));
        random.setCompoundDrawablePadding(0);
        random.setContentDescription("Random game");
        ui.chipAccent(random);
        row.addView(random);
        randomChip = random;
        return row;
    }

    private void sortPicked(int i) {
        sortIdx = i;
        sort = sortBy[i];
        upFromGrid();
        if (quietSort) return; // set by the screen itself (RomM couldn't sort that way)
        if (remember && i < UiPrefs.GSORT_ORDER_BY.length) UiPrefs.setGridSort(this, i);
        reload();
    }

    private void filterPicked(int i) {
        filterIdx = i;
        upFromGrid();
        if (remember) UiPrefs.setGridFilter(this, i);
        reload();
    }

    /**
     * The grid's header for the way the phone is held (touch only; the grid and what it loaded stay): upright, a
     * smaller title and the chips, the header as tall as it needs; the grid across the page with room for the
     * letter slider. Sideways, the TV's header and grid.
     */
    private void arrangeGrid(boolean narrow) {
        int in = ui.inset(), e = ui.px(ui.edge());
        // upright the list's name is on the Back bar: the header keeps only how many there are; sideways the TV's title
        gridEyebrow.setVisibility(narrow ? View.GONE : View.VISIBLE);
        titleV.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(narrow ? 26 : 56));
        titleV.setTextColor(narrow ? LibraryUi.MUTED : LibraryUi.TEXT);
        titleV.setTypeface(narrow ? Look.font(400) : android.graphics.Typeface.DEFAULT_BOLD);
        ((LinearLayout.LayoutParams) titleV.getLayoutParams()).topMargin = narrow ? 0 : ui.px(10);
        titleV.setSingleLine(!narrow);
        if (narrow) titleV.setMaxLines(2);
        titleV.setEllipsize(TextUtils.TruncateAt.END);
        showTitle(titleCount);
        int at = gridHead.indexOfChild(controlsV);
        ViewGroup.LayoutParams cl = controlsV.getLayoutParams();
        gridHead.removeView(controlsV);
        controlsV = narrow ? narrowControls(in) : wideControls(in);
        gridHead.addView(controlsV, at, cl);
        gridHead.setPadding(e, narrow ? ui.px(8) : 0, e, ui.px(30) - in);
        FrameLayout.LayoutParams hl = (FrameLayout.LayoutParams) gridHead.getLayoutParams();
        hl.height = narrow ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(300);
        gridHead.setLayoutParams(hl);
        FrameLayout.LayoutParams gl = (FrameLayout.LayoutParams) gridView.getLayoutParams();
        gl.width = narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(1728) + 2 * in;
        gl.leftMargin = e - in;
        gl.rightMargin = narrow ? ui.px(36 + 52 + 12) : 0; // upright: room for the letter slider at the right
        gridView.setLayoutParams(gl);
        slider.hand(narrow);
        if (gridView instanceof BrowseUi.AutoGrid) {
            BrowseUi.AutoGrid ag = (BrowseUi.AutoGrid) gridView;
            if (narrow) ag.fill(Device.coverFamily(gridShape), in, this::gridTile); // (wide boxes: two to a line)
            else {
                ag.fill(null, 0, null);
                gridView.setStretchMode(GridView.STRETCH_SPACING);
                coverW = wideCoverW;
                coverH = ui.px(BrowseUi.CH);
                adapter.notifyDataSetChanged();
            }
        }
        if (!narrow) {
            for (LinearLayout seg : new LinearLayout[]{sortSeg, filterSeg}) {
                for (int i = 0; i < seg.getChildCount(); i++) seg.getChildAt(i).setNextFocusDownId(gridView.getId());
            }
            randomChip.setNextFocusDownId(gridView.getId());
        }
        upFromGrid();
    }

    /** By finger: the grid's first row, the letter slider and the empty note start under the header, however tall it is. */
    private void placeUnderHeader(int headH) {
        int in = ui.inset();
        boolean moved = gridView.getPaddingTop() != headH - in;
        gridView.setPadding(0, headH - in, 0, ui.px(40));
        // a grid keeps its first row where it was drawn: at the top of the list it starts under the new header again
        // (a turn, a header that grew), or the header would sit shifted over it
        if (moved && gridView.getFirstVisiblePosition() == 0 && gridView.getChildCount() > 0) gridView.post(() -> gridView.setSelection(0));
        FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) slider.getLayoutParams();
        if (sl.topMargin != headH - in) { sl.topMargin = headH - in; slider.setLayoutParams(sl); }
        FrameLayout.LayoutParams el = (FrameLayout.LayoutParams) empty.getLayoutParams();
        if (el.topMargin != headH + ui.px(30)) { el.topMargin = headH + ui.px(30); el.leftMargin = ui.px(ui.edge()); empty.setLayoutParams(el); }
    }

    /**
     * Upright the covers fill the grid's lines (BrowseUi.AutoGrid): three to a line, two for a console whose boxes
     * are wide; each as tall as its shape makes it, so nothing is cut or overlaps. The cells are built again at the
     * new size from what was loaded (nothing is asked of the server).
     */
    private void gridTile(int w) {
        coverW = w;
        coverH = Math.round(w / gridShape);
        adapter.notifyDataSetChanged();
    }

    /** Up from the grid's first row goes to the chosen sort (the header lies over the grid). */
    private void upFromGrid() {
        if (gridView == null || sortSeg == null) return;
        View o = ranked ? filterSeg.getChildAt(Math.max(0, filterIdx)) : sortSeg.getChildAt(Math.max(0, sortIdx));
        if (o == null) return;
        if (o.getId() == View.NO_ID) o.setId(View.generateViewId());
        gridView.setNextFocusUpId(o.getId());
    }

    private static int indexOf(String[] a, String s) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(s)) return i;
        return -1;
    }

    private static String[] append(String[] a, String s) {
        String[] out = java.util.Arrays.copyOf(a, a.length + 1);
        out[a.length] = s;
        return out;
    }

    private void showTitle(String countText) {
        titleCount = countText;
        String note = filterIdx == UiPrefs.GFILTER_FAVORITES ? "  · showing your favorites"
                : filterIdx == UiPrefs.GFILTER_MULTI ? "  · showing multiplayer games"
                : filterIdx == UiPrefs.GFILTER_SOLO ? "  · showing 1-player games" : null;
        if (Look.narrow(this)) { // upright on a phone: the name on the Back bar, the count (and what the Filter shows) here
            String line = (countText == null ? "" : countText) + (note == null ? "" : countText == null ? note.replace("  · ", "") : note);
            titleV.setText(line);
            titleV.setVisibility(View.VISIBLE); // the line keeps its room while loading, so the header never grows over the first row
            backBar();
            return;
        }
        titleV.setVisibility(View.VISIBLE);
        titleV.setText(bu.titleLine(shownTitle(), countText, note));
    }

    /** The count the title shows now ("1,964 games"), so a turn can lay the title out again. */
    private String titleCount;

    /** A favorites list with the Filter on All shows every game: its title says so. */
    private String shownTitle() {
        if (!favoritesInFilter || filterIdx == UiPrefs.GFILTER_FAVORITES) return title;
        if (title.endsWith(" · favorites")) return title.substring(0, title.length() - " · favorites".length()) + " · all games";
        if (title.equalsIgnoreCase("Favorites")) return "All games";
        return title;
    }

    /** The intent's filter (minus favorites, which the Filter control decides) plus the Filter control. */
    private String baseQuery() {
        StringBuilder q = new StringBuilder();
        if (filter != null && !filter.isEmpty()) q.append(filter.replace("favorite=true", "")).append('&');
        q.append(Library.GROUPED); // one tile per game: its discs, regions and revisions are on its page
        return q.toString().replace("&&", "&").replaceFirst("^&", "");
    }

    /** The query for Filter `fi` (read on the UI thread). Runs on a worker: it may ask RomM for the player counts once. */
    private String query(String base, int fi) {
        String q = baseQuery();
        if (fi == UiPrefs.GFILTER_FAVORITES) q += "&favorite=true";
        else if (fi == UiPrefs.GFILTER_MULTI || fi == UiPrefs.GFILTER_SOLO) {
            boolean multi = fi == UiPrefs.GFILTER_MULTI;
            String pq = multi ? playersMulti : playersSolo;
            if (pq == null) {
                pq = BrowseData.playersQuery(base, q, multi);
                if (multi) playersMulti = pq; else playersSolo = pq;
            }
            q += pq;
        }
        return q;
    }

    private void reload() {
        if (adapter == null) return;
        adapter.games.clear();
        adapter.total = 0;
        adapter.notifyDataSetChanged();
        slider.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        showTitle(null);
        loadPage(0, true);
    }

    private static String gridUrl(String base, String q, String by, int offset, boolean first) {
        String dir = "name".equals(by) ? "asc" : "desc";
        return base + "/api/roms?" + q + "&order_by=" + by + "&order_dir=" + dir + "&limit=" + PAGE + "&offset=" + offset
                + (first ? "&with_char_index=" + "name".equals(by) : "");
    }

    private final Set<Integer> pagesAsked = new HashSet<>(); // UI thread only
    private int sortGen;

    private void loadPage(final int page, final boolean first) {
        if (!pagesAsked.add(page) && !first) return;
        if (first) { pagesAsked.clear(); pagesAsked.add(page); sortGen++; }
        final int gen = sortGen, fi = filterIdx;
        final String by = sort;
        final String known = baseOrNull();
        Library.WORK.execute(() -> {
            String b = known != null ? known : Library.base(store.active());
            if (b == null) {
                ui(() -> {
                    if (gen != sortGen) return;
                    pagesAsked.remove(page);
                    if (first) { empty.setText("Can't reach your server right now"); empty.setVisibility(View.VISIBLE); }
                });
                return;
            }
            Library.streamed(b);
            String q = query(b, fi);
            JSONObject r0 = Library.json(gridUrl(b, q, by, page * PAGE, first));
            boolean byName0 = false;
            if (r0 == null && first && indexOf(UiPrefs.GSORT_ORDER_BY, by) < 0) {
                // RomM can't sort this way (an older server): by name instead
                r0 = Library.json(gridUrl(b, q, "name", page * PAGE, true));
                byName0 = r0 != null;
            }
            final JSONObject r = r0;
            final boolean byName = byName0;
            if (r == null) {
                ui(() -> {
                    if (gen != sortGen) return;
                    pagesAsked.remove(page);
                    if (first) { empty.setText("Couldn't load these games from your server"); empty.setVisibility(View.VISIBLE); }
                });
                return;
            }
            final List<Library.Game> got = new ArrayList<>();
            org.json.JSONArray items = r.optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o != null) got.add(Library.Game.listed(o, q)); // (always grouped, query(); favorites and collections show their members)
            }
            final int total = r.optInt("total", got.size()), sent = got.size(), counted = r.optInt("total", -1);
            final JSONObject idx = r.optJSONObject("char_index");
            ui(() -> {
                if (gen != sortGen || adapter == null) return;
                if (byName) { // show "Name A–Z" as the chosen sort, without loading again
                    quietSort = true;
                    View o = sortSeg == null ? null : sortSeg.getChildAt(0);
                    if (o != null) o.performClick();
                    else {
                        sortIdx = 0;
                        sort = "name";
                        if (sortSeg == null && controlsV != null && Look.narrow(this)) arrangeGrid(true); // the Sort chip says so
                    }
                    quietSort = false;
                }
                if (first) {
                    adapter.total = total;
                    showTitle(LibraryUi.games(total));
                    buildLetters(idx);
                    empty.setText(filterIdx == UiPrefs.GFILTER_FAVORITES ? "No favorites here yet. Open a game and pick the heart."
                            : filterIdx == UiPrefs.GFILTER_MULTI ? "RomM doesn't list any multiplayer games here."
                            : "No games here.");
                    empty.setVisibility(total == 0 ? View.VISIBLE : View.GONE);
                }
                for (int i = 0; i < got.size(); i++) adapter.games.put(page * PAGE + i, got.get(i));
                if (!first) { // games went from the server since the first page: no blank cells past the real end
                    int end = gridEnd(adapter.total, page * PAGE, sent, PAGE, counted);
                    if (end < adapter.total) {
                        for (int i = adapter.games.size() - 1; i >= 0; i--) if (adapter.games.keyAt(i) >= end) adapter.games.removeAt(i);
                        adapter.total = end;
                        showTitle(LibraryUi.games(end));
                        empty.setVisibility(end == 0 ? View.VISIBLE : View.GONE);
                    }
                }
                adapter.notifyDataSetChanged();
                if (first && total > 0) gridView.setSelection(0);
            });
        });
    }

    /**
     * How many cells the grid has after a later page came back: {@code had} as the first page counted, fewer when
     * games went meanwhile. A short page is the end; a full one keeps what RomM now counts, never fewer than it holds.
     */
    static int gridEnd(int had, int offset, int sent, int pageSize, int reported) {
        int end = sent < pageSize ? offset + sent : Math.max(offset + sent, reported < 0 ? had : reported);
        return Math.min(had, end);
    }

    // ---- letters -------------------------------------------------------------------------------------

    private final int[] letterAt = new int[BrowseUi.LETTERS.length()];

    private void buildLetters(JSONObject idx) {
        java.util.Arrays.fill(letterAt, -1);
        if (idx == null || !"name".equals(sort)) { slider.setVisibility(View.GONE); return; }
        Iterator<String> keys = idx.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            int at = idx.optInt(k, -1);
            if (at < 0 || k.isEmpty()) continue;
            char c = Character.toUpperCase(k.charAt(0));
            int letter = c >= 'A' && c <= 'Z' ? c - 'A' + 1 : 0;
            if (letterAt[letter] < 0 || at < letterAt[letter]) letterAt[letter] = at;
        }
        boolean[] have = new boolean[letterAt.length];
        boolean any = false;
        for (int i = 0; i < have.length; i++) { have[i] = letterAt[i] >= 0; any |= have[i]; }
        slider.setHave(have);
        slider.setVisibility(any ? View.VISIBLE : View.GONE);
        markLetter(Math.max(0, gridView.getSelectedItemPosition()));
    }

    private void jumpToLetter(int letter) {
        int pos = letterAt[letter];
        if (pos < 0 || gridView == null) return;
        loadPage(pos / PAGE, false);
        gridView.setSelection(pos);
    }

    /** The slider shows the letter of the selected game (sorted by name). */
    private void markLetter(int pos) {
        if (slider == null || slider.getVisibility() != View.VISIBLE) return;
        int cur = -1;
        for (int i = 0; i < letterAt.length; i++) if (letterAt[i] >= 0 && letterAt[i] <= pos && (cur < 0 || letterAt[i] >= letterAt[cur])) cur = i;
        slider.show(cur);
    }

    private final class GameAdapter extends BaseAdapter {
        int total;
        final SparseArray<Library.Game> games = new SparseArray<>();

        Library.Game at(int pos) { return games.get(pos); }

        @Override public int getCount() { return total; }
        @Override public Object getItem(int pos) { return games.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override public View getView(int pos, View convert, ViewGroup parent) {
            BrowseUi.Cover c;
            // a cell of another size (the phone turned) is not used again
            if (convert != null && (((BrowseUi.Cover) convert.getTag()).cw != coverW || ((BrowseUi.Cover) convert.getTag()).ch != coverH)) convert = null;
            if (convert == null) {
                c = bu.new Cover(true, coverW, coverH);
                c.col.setLayoutParams(new AbsListView.LayoutParams(coverW + 2 * ui.inset(),
                        Look.narrow(GamesActivity.this) ? coverH + ui.px(BrowseUi.CELL_H - BrowseUi.CH) : ui.px(BrowseUi.CELL_H)));
                c.col.setTag(c);
                convert = c.col;
            }
            c = (BrowseUi.Cover) convert.getTag();
            Library.Game g = games.get(pos);
            if (g == null) loadPage(pos / PAGE, false);
            c.bind(g, null, true);
            boolean sel = gridView != null && gridView.hasFocus() && gridView.getSelectedItemPosition() == pos;
            if (c.ring != null) c.ring.setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            c.box.setScaleX(sel ? Look.FOCUS_SCALE : 1f);
            c.box.setScaleY(sel ? Look.FOCUS_SCALE : 1f);
            return convert;
        }

        void mark(View v, boolean on) {
            if (v == null || !(v.getTag() instanceof BrowseUi.Cover)) return;
            ((BrowseUi.Cover) v.getTag()).mark(on);
        }
    }

    // ---- actions -------------------------------------------------------------------------------------

    /** A random game of a query (runs the query on a worker). */
    private void randomGame(final String q0) {
        if (picking) return; // (one at a time: RomM can be slow, and a second press must not open a second page)
        final String known = baseOrNull();
        final boolean gridMode = !rowsView;
        final int fi = filterIdx;
        if (gridMode && filter != null && filter.startsWith("rom_ids=") && adapter.games.size() > 0) {
            // a hand-picked list: RomM gives no total for it, the whole list is already here
            Library.Game g = adapter.games.valueAt(new java.util.Random().nextInt(adapter.games.size()));
            if (g != null) Library.openPage(this, g.id);
            return;
        }
        picking = true;
        Library.WORK.execute(() -> {
            int id = 0;
            try {
                String b = known != null ? known : Library.base(store.active());
                if (b == null) return;
                String q = gridMode ? query(b, fi) : q0;
                int total = BrowseData.total(b + "/api/roms?" + q);
                if (total <= 0) return;
                int pick = new java.util.Random().nextInt(total);
                List<Library.Game> g = Library.games(b + "/api/roms?" + q + "&order_by=name&order_dir=asc&limit=1&offset=" + pick);
                if (!g.isEmpty()) id = g.get(0).id;
            } finally {
                final int open = id;
                // only while this list is still the screen in front: an answer that comes late must not open a
                // game page over something started meanwhile (a stream under it would save and quit)
                ui(() -> { picking = false; if (open > 0 && PlayingWatch.front() == this) Library.openPage(this, open); });
            }
        });
    }

    private boolean picking; // a random game is being looked up

    /** A grid cell's frame for the game's heart, or null. */
    private static View hearts(View cell) {
        return cell != null && cell.getTag() instanceof BrowseUi.Cover ? ((BrowseUi.Cover) cell.getTag()).marks : null;
    }

    @Override
    protected boolean keys(KeyEvent e) {
        int k = e.getKeyCode();
        if (rowsView && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && moveVertically(k == KeyEvent.KEYCODE_DPAD_DOWN)) return true;
        }
        if (rowsView && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && atRowEnd(k == KeyEvent.KEYCODE_DPAD_RIGHT)) return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_X) { // the quick menu: favorite, collections, play
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f == gridView && adapter != null) {
                    Library.Game g = adapter.at(gridView.getSelectedItemPosition());
                    if (g != null) QuickActions.show(this, store, g, null, hearts(gridView.getSelectedView()));
                } else if (f != null) {
                    f.performLongClick();
                }
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_Y) { // play now
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f == gridView && adapter != null) {
                    Library.Game g = adapter.at(gridView.getSelectedItemPosition());
                    if (g != null) Favorites.toggle(this, store, g, hearts(gridView.getSelectedView()));
                } else if (f != null && f.getTag() instanceof Runnable) {
                    ((Runnable) f.getTag()).run();
                }
            }
            return true;
        }
        return super.keys(e);
    }
}
