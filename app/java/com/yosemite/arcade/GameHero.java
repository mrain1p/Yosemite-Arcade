package com.yosemite.arcade;

import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The game page's banner (board GamePage): the poster, eyebrow, name, facts, scores and summary, the buttons
 * (Play from GameStart, Trailer, Manual, the heart, ···, the party's) and the join line, as one wide banner on a TV
 * and sideways, or one column upright on a phone. Main thread.
 */
final class GameHero {

    private final GameActivity a;

    GameHero(GameActivity a) { this.a = a; }

    // ---- banner -------------------------------------------------------------------------------------

    LinearLayout joinLine;

    View build() {
        final boolean narrow = Look.narrow(a);
        int bannerH = a.ui.px(560); // (upright: then as tall as the column in front of it)
        FrameLayout hero = new FrameLayout(a);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        if (!narrow) hero.setMinimumHeight(a.ui.px(560)); // the board's banner: its backdrop is exactly this high (a taller one pushed the rows down)
        ImageView back = new ImageView(a);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.setAlpha(0.6f);
        back.setCropToPadding(true); // CENTER_CROP draws past the view's own bounds when nothing above clips (the page doesn't)
        JSONArray shots = a.rom.optJSONArray("merged_screenshots");
        String bg = shots == null || shots.isNull(0) ? "" : shots.optString(0, "");
        if (bg.isEmpty()) bg = RommApi.str(a.rom, "path_cover_large");
        Library.picture(a, back, bg, a.ui.px(960), a.ui.px(540));
        hero.addView(back, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bannerH));
        View side = new View(a);
        side.setBackground(narrow ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, // upright: the words sit over all of it
                new int[]{0xB30C0B0F, 0xCC0C0B0F, 0xEB0C0B0F, 0xF50C0B0F})
                : new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF50C0B0F, 0xEB0C0B0F, 0x990C0B0F, 0x330C0B0F}));
        hero.addView(side, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bannerH));
        View fade = new View(a);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x000C0B0F, 0x000C0B0F, 0x990C0B0F, Look.PAGE}));
        hero.addView(fade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bannerH));

        LinearLayout row = narrow ? heroUpright() : heroWide();
        row.setClipChildren(false);
        row.setClipToPadding(false);
        hero.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (narrow) {
            // the heart and ··· at the top right, level with the Back arrow at the top left
            LinearLayout corner = new LinearLayout(a);
            corner.setClipChildren(false);
            corner.setClipToPadding(false);
            int tap = a.ui.px(Look.TAP_N);
            corner.addView(heart(Look.TAP_N, Look.CARD_85), new LinearLayout.LayoutParams(tap + 2 * a.in, tap + 2 * a.in));
            TextView more = a.ui.moreButton("···", a::openMore);
            more.setBackground(Look.control(a, a.ui.round(Look.CARD_85, LibraryUi.PILL), LibraryUi.PILL));
            more.setContentDescription("More");
            a.name(more, "more");
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(tap + 2 * a.in, tap + 2 * a.in);
            ml.leftMargin = a.ui.px(12) - 2 * a.in;
            corner.addView(more, ml);
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            cl.topMargin = (a.ui.px(TvActivity.BACK_N) - tap) / 2 - a.in;
            cl.rightMargin = a.ui.px(a.ui.edge() - 8) - a.in;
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
        if (Device.touch(a)) Look.mark(hero, "hero"); // a place a turn comes back to
        return hero;
    }

    /** The box art (the stand-in with its name when RomM has no picture or it can't be loaded). */
    private FrameLayout poster(int pw, int ph) {
        FrameLayout poster = new FrameLayout(a);
        poster.setBackground(a.ui.round(LibraryUi.CHIP, 18));
        poster.setClipToOutline(true);
        poster.setOutlineProvider(a.ui.outline(18));
        poster.setElevation(a.ui.px(14));
        ImageView posterArt = new ImageView(a);
        posterArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.addView(posterArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        poster.setLayoutParams(new LinearLayout.LayoutParams(pw, ph));
        Covers.into(a, posterArt, Library.Game.from(a.rom), poster, pw, ph, 0);
        return poster;
    }

    /** "NINTENDO 64 · 1998". */
    private String eyebrowLine() {
        StringBuilder eye = new StringBuilder(platformName());
        long released = GameFacts.released(a.rom);
        if (released > 0) eye.append(" · ").append(GameFacts.utc("yyyy").format(new java.util.Date(released)));
        return eye.toString();
    }

    /** The banner's facts, shortest first: genres, players, where it is from, its age rating. */
    private List<String> heroFacts() {
        List<String> out = new ArrayList<>();
        List<String> genres = GameFacts.meta(a.rom, "genres");
        if (!genres.isEmpty()) out.add(TextUtils.join(" · ", genres.subList(0, Math.min(2, genres.size()))));
        String players = GameFacts.players(a.rom);
        if (!players.isEmpty()) out.add(players);
        String place = GameFacts.place(a.rom, UiPrefs.coverLanguage(a));
        if (!place.isEmpty()) out.add(place);
        List<String> ages = GameFacts.ages(a.rom);
        if (!ages.isEmpty()) out.add(ages.get(0));
        return out;
    }

    /** The heart: a new account has no Favorites collection yet, the first heart makes it. size: its circle, design px. */
    private View heart(float size, int fill) {
        ImageView heart = new ImageView(a);
        heart.setImageDrawable(a.favorite ? Icons.drawFilled(Icons.I.HEART, Look.RED, a.ui.px(26)) : Icons.draw(Icons.I.HEART, LibraryUi.TEXT, a.ui.px(26)));
        heart.setScaleType(ImageView.ScaleType.FIT_CENTER);
        heart.setBackground(Look.control(a, a.ui.round(fill, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(heart);
        a.ui.lift(heart);
        heart.setContentDescription(a.favorite ? "Remove from favorites" : "Add to favorites");
        a.ui.clickable(heart, a.about::toggleFavorite);
        a.name(heart, "favorite");
        a.holdForMore(heart);
        int hs = a.ui.px(size) + 2 * a.in, hp = (hs - a.ui.px(26)) / 2; // icons have no size of their own: the padding sets it
        heart.setPadding(hp, hp, hp, hp);
        heart.setLayoutParams(new LinearLayout.LayoutParams(hs, hs));
        return heart;
    }

    /** Start for the party / Suggest to the party, or null outside a party. */
    private TextView partyButton() {
        final Library.Game asGame = Library.Game.from(a.rom);
        String party = Party.canStartNow(asGame) ? "Start for the party" : Party.libraryLabel(asGame);
        if (party == null) return null;
        // in a party: the host starts it for everyone (queueing is in ···), others suggest it
        final boolean start = Party.canStartNow(asGame);
        TextView t = a.ui.button(LibraryUi.SECONDARY, party, start ? Icons.I.PEOPLE : Icons.I.SPARKLE, LibraryUi.S_76, () -> {
            if (start) { Party.startNow(a, asGame); return; }
            Party.fromLibrary(a, asGame);
            a.partyDone();
        });
        a.name(t, "party");
        a.holdForMore(t);
        return t;
    }

    private String trailerId() { return a.rom.isNull("youtube_video_id") ? "" : a.rom.optString("youtube_video_id", ""); }

    /** The banner on a TV and sideways: the poster, and beside it the name, facts, summary, the buttons and who can join. */
    private LinearLayout heroWide() {
        LinearLayout row = new LinearLayout(a);
        row.setPadding(a.ui.px(96), a.ui.px(96), a.ui.px(96), a.ui.px(16)); // the banner: 96 + 448 + 16 = 560
        row.addView(poster(a.ui.px(320), a.ui.px(448)));

        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setClipChildren(false);
        info.setClipToPadding(false);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = a.ui.px(56);
        row.addView(info, il);

        // the info column: 14 between its parts, 6 more above the buttons
        info.addView(a.ui.eyebrow(eyebrowLine()), LibraryUi.wrap());
        TextView title = a.ui.text(gameName(), 72, LibraryUi.TEXT, 700); // always 72 on one line; a long name is cut
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLetterSpacing(-0.015f);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = a.ui.px(14);
        info.addView(title, tl);

        // facts and scores
        LinearLayout chips = new LinearLayout(a);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        for (String f : heroFacts()) heroChip(chips, f);
        View scores = scores();
        if (scores != null) {
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.ui.px(38));
            if (chips.getChildCount() > 0) sl.leftMargin = a.ui.px(16); // the chips' 10 + the board's 6 px spacer
            chips.addView(scores, sl);
        }
        if (chips.getChildCount() > 0) {
            LinearLayout.LayoutParams cl = LibraryUi.wrap();
            cl.topMargin = a.ui.px(14);
            info.addView(chips, cl);
        }

        String summary = a.rom.isNull("summary") ? "" : a.rom.optString("summary", "");
        if (!summary.isEmpty()) {
            TextView sm = a.ui.text(summary.replaceAll("\\s+", " "), 20, LibraryUi.MUTED, 400);
            sm.setLineSpacing(0, 1.45f);
            sm.setMaxLines(2);
            sm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sml = new LinearLayout.LayoutParams(a.ui.px(1080), ViewGroup.LayoutParams.WRAP_CONTENT);
            sml.topMargin = a.ui.px(14);
            info.addView(sm, sml);
        }

        // Play / Resume, Trailer, Manual, favorite, ···
        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setClipChildren(false);
        buttons.setClipToPadding(false);
        TextView play = a.start.playButton();
        Hands.guard(play, "Play on a game's page", () -> a.romId); // by finger: no start from a tap aimed at what was there before
        a.name(play, "play");
        a.holdForMore(play);
        buttons.addView(play);
        a.firstFocus = play;
        TextView party = partyButton();
        if (party != null) addAction(buttons, party);
        if (!trailerId().isEmpty()) {
            TextView t = a.ui.button(LibraryUi.SECONDARY, "Trailer", Icons.I.PLAYCIRCLE, LibraryUi.S_76, a::openTrailer);
            a.name(t, "trailer");
            a.holdForMore(t);
            addAction(buttons, t);
        }
        if (a.hasManual()) {
            TextView t = a.ui.button(LibraryUi.SECONDARY, "Manual", Icons.I.BOOK, LibraryUi.S_76, a::openManual);
            a.name(t, "manual");
            a.holdForMore(t);
            addAction(buttons, t);
        }
        addAction(buttons, heart(76, Look.RAISED));
        TextView more = a.ui.moreButton("···", a::openMore);
        more.setContentDescription("More");
        a.name(more, "more");
        addAction(buttons, more);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = a.ui.px(20) - a.in;
        bl.leftMargin = -a.in;
        info.addView(buttons, bl);

        // who can join, in plain words
        joinLine = new LinearLayout(a);
        joinLine.setGravity(Gravity.CENTER_VERTICAL);
        joinLine.setClipChildren(false);
        joinLine.setClipToPadding(false);
        joinLine.setMinimumHeight(a.ui.px(52) + 2 * a.in); // the board's line is 52 high, its 46 controls centred
        LinearLayout.LayoutParams jl = LibraryUi.wrap();
        jl.topMargin = a.ui.px(14) - 2 * a.in;
        info.addView(joinLine, jl);
        a.start.fillJoin();
        return row;
    }

    /**
     * The banner upright on a phone, under the floating Back arrow: the poster small with the name and facts beside
     * it; one line of actions (Play as wide as is left, Trailer and Manual small beside it); who can join as a row
     * with its switch; then the summary, three lines until it is tapped. The heart and ··· sit at the top right.
     */
    private LinearLayout heroUpright() {
        int e = a.ui.px(a.ui.edge());
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(e, a.ui.px(TvActivity.BACK_N), e, a.ui.px(16));

        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setClipChildren(false);
        top.setClipToPadding(false);
        // the poster: 344 tall, and a box wider than it is tall (a cartridge, a Switch case laid flat) less tall, so
        // that it stays no wider than 300 and the name beside it keeps its room
        int ph = a.ui.px(344);
        Library.Game me = Library.Game.from(a.rom);
        if (Covers.natural(a)) {
            float shape = Covers.clamp(Covers.of(me.cover, me.platform));
            if (ph * shape > a.ui.px(300)) ph = Math.round(a.ui.px(300) / shape);
        }
        top.addView(poster(a.ui.px(240), ph));
        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = a.ui.px(28);
        top.addView(info, il);
        long released = GameFacts.released(a.rom); // (the console's short name: its full one takes three lines beside the poster)
        info.addView(a.ui.eyebrow(LibraryTiles.join(" · ", BrowseUi.shortName(a.slug(), platformName()),
                released > 0 ? GameFacts.utc("yyyy").format(new java.util.Date(released)) : "")), LibraryUi.wrap());
        TextView title = a.ui.text(gameName(), 40, LibraryUi.TEXT, 700);
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = a.ui.px(10);
        info.addView(title, tl);
        List<String> facts = heroFacts();
        if (!facts.isEmpty()) {
            TextView f = a.ui.text(TextUtils.join("\n", facts.subList(0, Math.min(3, facts.size()))), 22, Look.SOFT, 400);
            f.setMaxLines(3);
            f.setEllipsize(TextUtils.TruncateAt.END);
            f.setLineSpacing(0, 1.2f);
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fl.topMargin = a.ui.px(10);
            info.addView(f, fl);
        }
        col.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View scores = scores();
        if (scores != null) { // (its own line: with every score it is as wide as the page)
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
            hs.addView(scores, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.ui.px(44)));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.topMargin = a.ui.px(20);
            col.addView(hs, sl);
        }

        // one line: Play, and beside it Trailer and Manual, each an icon over its word
        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setClipChildren(false);
        buttons.setClipToPadding(false);
        TextView play = a.start.playButton();
        Hands.guard(play, "Play on a game's page", () -> a.romId); // by finger: no start from a tap aimed at what was there before
        a.name(play, "play");
        a.holdForMore(play);
        play.setGravity(Gravity.CENTER_VERTICAL);
        buttons.addView(play);
        a.firstFocus = play;
        boolean beside = false;
        if (!trailerId().isEmpty()) {
            View t = a.ui.stackButton(Icons.I.PLAYCIRCLE, "Trailer", a::openTrailer);
            a.name(t, "trailer");
            ((LinearLayout.LayoutParams) t.getLayoutParams()).leftMargin = a.ui.px(12) - 2 * a.in;
            buttons.addView(t);
            beside = true;
        }
        if (a.hasManual()) {
            View t = a.ui.stackButton(Icons.I.BOOK, "Manual", a::openManual);
            a.name(t, "manual");
            ((LinearLayout.LayoutParams) t.getLayoutParams()).leftMargin = a.ui.px(12) - 2 * a.in;
            buttons.addView(t);
            beside = true;
        }
        LinearLayout.LayoutParams pl = (LinearLayout.LayoutParams) play.getLayoutParams();
        if (beside) { pl.width = 0; pl.weight = 1; } // alone it is as wide as its words, not the page
        else play.setMinWidth(a.ui.px(380));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = a.ui.px(24) - a.in;
        bl.leftMargin = bl.rightMargin = -a.in;
        col.addView(buttons, bl);
        TextView party = partyButton();
        if (party != null) {
            LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, party.getLayoutParams().height);
            ql.topMargin = a.ui.px(12) - 2 * a.in;
            ql.leftMargin = ql.rightMargin = -a.in;
            party.setGravity(Gravity.CENTER);
            col.addView(party, ql);
        }

        // who can join: the words, and the switch or Join
        joinLine = new LinearLayout(a);
        joinLine.setOrientation(LinearLayout.VERTICAL);
        joinLine.setClipChildren(false);
        joinLine.setClipToPadding(false);
        LinearLayout.LayoutParams jl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        jl.topMargin = a.ui.px(16) - 2 * a.in;
        jl.leftMargin = jl.rightMargin = -a.in;
        col.addView(joinLine, jl);
        a.start.fillJoin();

        String summary = a.rom.isNull("summary") ? "" : a.rom.optString("summary", "");
        if (!summary.isEmpty()) {
            final TextView sm = a.ui.text(summary.replaceAll("\\s+", " "), 20, LibraryUi.MUTED, 400);
            sm.setLineSpacing(0, 1.4f);
            sm.setMaxLines(3);
            sm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sml.topMargin = a.ui.px(20);
            col.addView(sm, sml);
            final TextView all = a.ui.text("More", 20, Look.LAVENDER, 700);
            all.setPadding(0, a.ui.px(10), a.ui.px(40), a.ui.px(10));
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
    String gameName() { return Library.Game.from(a.rom).name; }

    private String platformName() {
        String platform = a.rom.isNull("platform_custom_name") ? "" : a.rom.optString("platform_custom_name", "");
        if (platform.isEmpty()) platform = RommApi.str(a.rom, "platform_display_name", a.slug());
        return platform;
    }

    void addAction(ViewGroup row, View v) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        LinearLayout.LayoutParams l = p instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) p : LibraryUi.wrap();
        l.leftMargin = row instanceof FlowRow ? 0 : a.ui.px(14) - 2 * a.in; // a wrapping row keeps its own gaps
        row.addView(v, l);
    }

    /** Chips over the banner: see-through dark with a faint white edge. */
    private GradientDrawable chipFace() {
        GradientDrawable g = a.ui.round(Look.HERO_CHIP, LibraryUi.PILL);
        g.setStroke(Math.max(1, a.ui.px(1)), Look.WHITE_14);
        return g;
    }

    private void heroChip(ViewGroup row, String s) {
        TextView t = a.ui.text(s, 18, Look.SOFT, 400);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(a.ui.px(14), 0, a.ui.px(14), 0);
        t.setBackground(chipFace());
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.ui.px(38));
        if (row.getChildCount() > 0 && !(row instanceof FlowRow)) l.leftMargin = a.ui.px(10);
        row.addView(t, l);
    }

    /** IGDB score, LaunchBox stars, How Long To Beat: one pill, only what RomM has. */
    private View scores() {
        LinearLayout p = new LinearLayout(a);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(a.ui.px(4), 0, a.ui.px(16), 0);
        p.setBackground(chipFace());
        JSONObject igdb = a.rom.optJSONObject("igdb_metadata");
        double igdbRating = igdb == null ? 0 : GameFacts.number(igdb.optString("total_rating"));
        if (igdbRating > 0) {
            TextView n = a.ui.text(String.valueOf(Math.round(igdbRating)), 17, Look.GREEN_TEXT, 700);
            n.setGravity(Gravity.CENTER);
            n.setMinWidth(a.ui.px(42));
            n.setPadding(a.ui.px(8), 0, a.ui.px(8), 0);
            n.setBackground(a.ui.round(Look.GREEN, LibraryUi.PILL));
            p.addView(n, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.ui.px(30)));
            scoreText(p, null, "IGDB", 8);
        }
        JSONObject lb = a.rom.optJSONObject("launchbox_metadata");
        double community = lb == null ? 0 : lb.optDouble("community_rating", 0);
        if (community > 0) {
            scoreDivider(p);
            p.addView(a.ui.iconView(Icons.I.STAR, Look.AMBER, 18));
            int votes = lb.optInt("community_rating_count");
            scoreText(p, String.format(Locale.US, "%.1f", community), votes > 0 ? "LaunchBox (" + votes + ")" : "LaunchBox", 7);
        }
        JSONObject hltb = a.rom.optJSONObject("hltb_metadata");
        long story = hltb == null ? 0 : hltb.optLong("main_story"), all = hltb == null ? 0 : hltb.optLong("completionist");
        if (story > 0 || all > 0) {
            scoreDivider(p);
            p.addView(a.ui.iconView(Icons.I.CLOCK, Look.LAVENDER, 18));
            if (story > 0) scoreText(p, GameFacts.hours(story), "story", 7);
            if (story > 0 && all > 0) {
                TextView dot = a.ui.text("·", 18, Look.FAINT, 400);
                LinearLayout.LayoutParams dl = LibraryUi.wrap();
                dl.leftMargin = a.ui.px(7);
                p.addView(dot, dl);
            }
            if (all > 0) scoreText(p, GameFacts.hours(all), "for 100%", 7);
        }
        if (p.getChildCount() == 0) return null;
        if (igdbRating <= 0) p.setPadding(a.ui.px(16), 0, a.ui.px(16), 0); // the green score sits close to the edge, text doesn't
        return p;
    }

    /** "17 h story": the value 18 bold, the label 16 muted. gap: from what's before it (design px). */
    private void scoreText(LinearLayout p, String value, String label, float gap) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (value != null) {
            sb.append(value);
            sb.setSpan(new Look.FontSpan(Look.font(700), a.ui.px(18)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(LibraryUi.TEXT), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ");
        }
        sb.append(label);
        TextView t = a.ui.text("", 16, LibraryUi.MUTED, 400);
        t.setText(sb);
        t.setSingleLine(true);
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.leftMargin = a.ui.px(p.getChildCount() == 0 ? 0 : gap);
        p.addView(t, l);
    }

    private void scoreDivider(LinearLayout p) {
        if (p.getChildCount() == 0) return;
        View d = new View(a);
        d.setBackgroundColor(Look.alpha(Look.WHITE, 0x29)); // rgba(255,255,255,.16)
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Math.max(1, a.ui.px(1)), a.ui.px(22));
        l.leftMargin = a.ui.px(14);
        l.rightMargin = a.ui.px(14);
        p.addView(d, l);
    }
}
