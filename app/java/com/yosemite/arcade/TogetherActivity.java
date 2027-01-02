package com.yosemite.arcade;

import android.content.Intent;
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
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Play together (board "Together"): the library's top bar, then your profile (Visibility, Others can join) next to
 * four big cards (Join with a link, Start a party, Players & controllers, Message), the inbox (invites and messages
 * that reached this TV), everyone playing on your server (Join / Ask to join), the others on Yosemite Arcade now, open
 * parties, and Host a game (Recent / Good with friends: OK starts a streamed game open to others).
 */
public class TogetherActivity extends TvActivity implements PlayingWatch.Listener {
    @Override protected boolean showsLibrary() { return true; } // (a refused sign-in takes it to Home: TvActivity.signInRefused)


    private static final int RIGHT_W = 1728; // 1920 minus the 96 px sides

    private Store store;
    private LibraryUi ui;
    private LibraryBar bars;                   // the top bar\'s maker
    private LibraryBar.TopBar topBar;           // the top bar, and on a phone its upright row and bottom tabs
    private int in;
    private ScrollView sc;
    private LinearLayout col;
    private final List<LibraryActivity.Playing> playing = new ArrayList<>();
    private boolean asked;
    private String base;
    private int hostTab;                       // 0 Recent, 1 Good with friends
    private LinearLayout hostRow;              // the covers of Host a game
    private long sinceAt;
    private View firstPerson;                  // where the page starts: the first person playing
    private Map<View, Object> ids = new HashMap<>(); // which item a view is, so a refresh keeps the focus on it

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        bars = new LibraryBar(ui);
        in = ui.inset();
        if (Device.tv(this)) Ui.immersive(this); else Device.edges(getWindow()); // (in the hand the navigation bar stays)

        LibraryActivity.Data d = LibraryActivity.lastData();
        if (d != null) { playing.addAll(d.playing); base = d.base; asked = true; }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);

        bars.togetherCount = playing.size();
        LibraryBar.Bar bar = new LibraryBar.Bar();
        bar.tabs = LibraryActivity.TABS;
        bar.open = 4; // (upright on a phone it is a tab along the bottom; the bar above has no tab for it)
        bar.pick = this::toLibrary;
        bar.search = () -> {
            startActivity(new Intent(this, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            if (Device.touch(this)) finish(); // tab to tab: this one closes
        };
        bar.together = () -> {
            if (Party.in()) startActivity(Party.screen(this));
            else sc.smoothScrollTo(0, 0); // you're here already
        };
        bar.settings = () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(this)));
        TextView[] tabs = new TextView[LibraryActivity.TABS.length];
        topBar = bars.bar(bar, tabs);
        content.addView(topBar.wide, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(150)));
        if (topBar.compact != null) // a phone or tablet: upright, the short row along the top (and the tabs along the bottom)
            content.addView(topBar.compact, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(LibraryUi.TOP_N)));

        // the page scrolls only as far as the focused item needs (Look.scrollIntoView), never by Android's own jump
        sc = new ScrollView(this) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }
            @Override protected void dispatchDraw(android.graphics.Canvas c) { // never over the top bar (content doesn't clip)
                c.save();
                c.clipRect(getScrollX(), getScrollY() - in, getScrollX() + getWidth(), getScrollY() + getHeight()); // (ring room above)
                super.dispatchDraw(c);
                c.restore();
            }
        };
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        sc.setFillViewport(true); // (clips its children: the page never slides over the top bar)
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        placeCol();
        col.setClipToPadding(false);
        col.setClipChildren(false);
        sc.addView(col);
        content.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        if (topBar.tabs != null) content.addView(topBar.tabs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(LibraryUi.TABS_N)));
        ui.mountHints(root, content, "OK", "Join or choose", "Hold OK", "More", "LB RB", "Library tabs", "Back", "Library");
        setContentView(root);
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> follow(now));

        render(true);
        art();
        final Store.Server s = store.active();
        Work.NET.execute(() -> { // fresh, in case the library's copy is a while old
            final String b0 = s == null ? null : Library.base(s);
            final List<LibraryActivity.Playing> now = b0 == null ? null : Presence.everyone(b0);
            if (b0 != null) {
                Presence.notifications(b0); // learns whether this server has messages
                TogetherData.loadMe(b0);
                TogetherData.loadSince(b0);
                sinceAt = System.currentTimeMillis();
            }
            runOnUiThread(() -> {
                if (!alive()) return;
                asked = true;
                if (b0 != null) base = b0;
                if (now != null) { playing.clear(); playing.addAll(now); }
                renderLater();
                art();
            });
        });
        // Host a game's lists come from RomM queries that can take minutes: kept, asked on their own, never in the way
        TogetherData.FRIENDS.want(s, base, this::slowArrived);
        if (LibraryActivity.lastData() == null) TogetherData.RECENT.want(s, base, this::slowArrived);
    }

    private void slowArrived() { if (alive()) fillHost(false); }

    /** On a phone Play together turns: upright, the short top row, the tabs along the bottom and one column of cards. */
    @Override
    public boolean turns() { return true; }

    @Override
    String backTitle() { return null; }

    @Override
    String placeName() { return "Play together"; }

    @Override
    int tabsHeight() { return topBar != null && topBar.bottomH() > 0 ? LibraryUi.TABS_N : 0; }

    /**
     * The phone turned (or the window changed size upright): the bar takes its form and the page is laid out again
     * from what it holds (render: nothing is asked of the server), the same card kept in view.
     */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (topBar == null || col == null) return;
        topBar.setForm(form);
        if (!newForm && !Look.narrow(this)) return; // wide: the page as built, scaled to the window
        Look.Anchor at = Look.anchor(sc);
        placeCol();
        render(false);
        Look.restore(sc, at);
    }

    /** The page's column, the page's edge in from each side (less the ring room). */
    private void placeCol() {
        col.setPadding(ui.px(ui.edge()) - in, ui.px(10), ui.px(ui.edge()) - in, ui.px(48));
    }

    /** Which item a view is; by finger also the places a turn comes back to (Look.mark). */
    private Map<View, Object> newIds() {
        if (!Device.touch(this)) return new HashMap<>();
        return new HashMap<View, Object>() {
            @Override public Object put(View v, Object k) {
                Look.mark(v, k);
                return super.put(v, k);
            }
        };
    }

    /** A library tab from the top bar (or LB / RB): back to the library on that tab. */
    private void toLibrary(int tab) {
        LibraryActivity.wantTab = tab;
        startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    @Override
    protected boolean keys(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1) {
            if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0)
                toLibrary(k == KeyEvent.KEYCODE_BUTTON_L1 ? LibraryActivity.TABS.length - 1 : 0);
            return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_X) { // More (as hold OK): a person's choices, a cover's quick menu
            if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0) {
                View f = getCurrentFocus();
                if (f != null && f.isLongClickable()) f.performLongClick();
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_Y) { // Play now on a Host a game cover (just you, not open to others)
            if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0) {
                View f = getCurrentFocus();
                if (f != null && f.getTag() instanceof Runnable) ((Runnable) f.getTag()).run();
            }
            return true;
        }
        return super.keys(e);
    }

    /** The focused item stays on screen: its row scrolls sideways, the page up or down. */
    private void follow(final View v) {
        if (v == null || !v.isFocused()) return;
        if (v.isLayoutRequested() || v.getWidth() == 0) { v.post(() -> follow(v)); return; } // a rebuilt page: once it's laid out
        boolean inPage = false;
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (p instanceof HorizontalScrollView) Look.scrollIntoView((View) p, v);
            if (p == sc) inPage = true;
        }
        if (!inPage) return;
        // the focused item comes into view with its row title above it, and a row of covers whole (names under the
        // covers too); the Host a game tabs bring their covers along
        View sec = v;
        while (sec != null && sec.getParent() != col) sec = sec.getParent() instanceof View ? (View) sec.getParent() : null;
        int at = sec == null ? -1 : col.indexOfChild(sec);
        android.graphics.Rect r = new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight());
        try { col.offsetDescendantRectToMyCoords(v, r); } catch (IllegalArgumentException e) { return; }
        int top = r.top, bottom = r.bottom, room = Look.scrollBottom(this) - ui.px(Look.SCROLL_TOP);
        if (at >= 0) {
            View rowEnd = sec instanceof HorizontalScrollView ? sec
                    : at + 1 < col.getChildCount() && col.getChildAt(at + 1) instanceof HorizontalScrollView ? col.getChildAt(at + 1) : null;
            if (rowEnd != null && rowEnd.getBottom() - top <= room) bottom = Math.max(bottom, rowEnd.getBottom());
            for (int k = at - 1; k >= 0 && k >= at - 2; k--) { // the title right above this row (no focusables in it)
                View t = col.getChildAt(k);
                if (t.hasFocusable()) break;
                if (bottom - t.getTop() <= room) top = Math.min(top, t.getTop());
                break;
            }
        }
        int[] loc = new int[2];
        sc.getLocationOnScreen(loc);
        loc[1] = Math.round(loc[1] / Device.scale(this)); // shown scaled (a Fold opened): into this screen's own px
        int y0 = loc[1] + col.getTop() - sc.getScrollY(); // the column's top on screen
        int sy = sc.getScrollY(), target = sy;
        if (y0 + top < ui.px(Look.SCROLL_TOP)) target = sy - (ui.px(Look.SCROLL_TOP) - (y0 + top));
        else if (y0 + bottom > Look.scrollBottom(this)) target = sy + (y0 + bottom - Look.scrollBottom(this));
        target = Math.max(0, Math.min(target, Math.max(0, col.getHeight() - sc.getHeight())));
        if (target == sy) return;
        android.animation.ObjectAnimator an = android.animation.ObjectAnimator.ofInt(sc, "scrollY", target).setDuration(Look.SCROLL_MS);
        an.setInterpolator(Look.EASE);
        an.start();
    }

    /** PlayingWatch: the same games as before. Each card says its time again, from this answer's starts. */
    @Override
    public void same(List<LibraryActivity.Playing> now) {
        if (!asked) { playing(now); return; }
        playing.clear();
        playing.addAll(now);
        for (Runnable r : timeLines) r.run();
    }

    /** PlayingWatch: someone started, stopped, or opened their game. */
    @Override
    public void playing(List<LibraryActivity.Playing> now) {
        StringBuilder was = new StringBuilder(), is = new StringBuilder();
        for (LibraryActivity.Playing p : playing) was.append(p.key()).append('\n');
        for (LibraryActivity.Playing p : now) is.append(p.key()).append('\n');
        boolean same = asked && was.toString().equals(is.toString());
        playing.clear();
        playing.addAll(now);
        asked = true;
        if (!same) renderLater(); // (asked every 10 s here: the page is only built again when something changed)
        else for (Runnable r : timeLines) r.run(); // (how long each game has run, said again)
        art();
        // how long each game has run: asked again when someone new shows up (at most every 30 s)
        final String b0 = base;
        boolean missing = false;
        for (LibraryActivity.Playing p : playing) missing |= TogetherData.running(p).isEmpty();
        if (missing && b0 != null && System.currentTimeMillis() - sinceAt > 30_000) {
            sinceAt = System.currentTimeMillis();
            Work.NET.execute(() -> {
                TogetherData.loadSince(b0);
                runOnUiThread(this::renderLater);
            });
        }
    }

    /** Box art and console name for the games people are playing (RomM's activity list has neither). */
    private void art() {
        List<Integer> want = new ArrayList<>();
        for (LibraryActivity.Playing p : playing) want.add(p.romId);
        TogetherData.art(this, base, want, this::renderLater);
    }

    // ---- the page ------------------------------------------------------------------------------------

    /**
     * Late data (who is playing, invites, parties, box art): the page drawn again. By finger only once no hand is on
     * it (afterHandsOff) and with the card nearest the top kept where it was (at the very top it stays at the top),
     * so a tap on its way down lands on what it was aimed at. A TV draws it now, as it always did.
     */
    /** The Playing now cards' status lines: each says its line again (playing), without building the page. */
    private final List<Runnable> timeLines = new ArrayList<>();

    /** "●  Open  ·  25 min  ·  Nintendo 64": the console stays, the card is the only place it shows. */
    private static CharSequence stateLine(LibraryActivity.Playing p, String console) {
        String time = TogetherData.running(p);
        SpannableStringBuilder ss = new SpannableStringBuilder("●  " + (p.joinable ? "Open" : "Closed")
                + (time.isEmpty() ? "" : "  ·  " + time) + (console.isEmpty() ? "" : "  ·  " + console));
        if (!p.joinable) ss.setSpan(new ForegroundColorSpan(Look.DIM), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); // private: a dim dot
        return ss;
    }

    private void renderLater() {
        afterHandsOff("page", () -> {
            if (!alive()) return;
            boolean hand = Device.touch(this) && sc.isInTouchMode() && sc.getScrollY() > 0;
            Look.Anchor at = hand ? Look.anchor(sc) : null;
            render(false);
            Look.restore(sc, at);
        });
    }

    private void render(boolean first) {
        View had = getCurrentFocus();
        Object hadTag = had == null ? null : ids.get(had);
        int hadScroll = sc.getScrollY();
        final int hostScroll = hostRow != null && hostRow.getParent() instanceof View ? ((View) hostRow.getParent()).getScrollX() : 0;
        ids = newIds();
        firstPerson = null;
        timeLines.clear();
        col.removeAllViews();
        bars.setTogether(playing.size());

        if (Look.narrow(this)) {
            // upright on a phone: what waits for you and who is playing come first, the three cards as short rows,
            // your own switches last (they are in Settings too)
            if (Hangout.needsWebSignIn()) section(signIn(), 12);
            if (Hangout.full()) section(roomFull(), 12);
            inbox();
            playingNow();
            View[] cards = {friendsCard(), messageCard(), playersCard()};
            for (int i = 0; i < cards.length; i++) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) cards[i].getLayoutParams();
                lp.topMargin = ui.px(i == 0 ? 28 : 14) - 2 * in;
                col.addView(cards[i], lp);
            }
            onArcadeTv();
            openParties();
            hostGame();
            title(Icons.I.USER, Look.LAVENDER, "You", "how others see you", 28);
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pl.setMargins(in, in, in, 0);
            col.addView(profile(), pl);
        } else {
            col.addView(topRow());
            if (Hangout.needsWebSignIn()) section(signIn(), 28);
            if (Hangout.full()) section(roomFull(), 28);
            inbox();
            playingNow();
            onArcadeTv();
            openParties();
            hostGame();
        }

        View again = hadTag == null ? null : find(col, hadTag);
        if (again != null) again.requestFocus();
        else if (first || had == null || !isAttached(had)) {
            View f = firstPerson != null ? firstPerson : firstItem(col);
            if (f != null) f.requestFocus();
        }
        if (!first) { // a refresh doesn't move the page (or the Host a game row) under you
            sc.scrollTo(0, hadScroll);
            final View hs = hostRow != null && hostRow.getParent() instanceof View ? (View) hostRow.getParent() : null;
            if (hs != null && hostScroll > 0) hs.post(() -> hs.scrollTo(hostScroll, 0));
        }
        // a refresh can arrive before the first layout: make sure something has the focus once it's laid out
        col.post(() -> {
            if (!alive()) return;
            View f = getCurrentFocus();
            if (f != null && isAttached(f)) return;
            View g = firstItem(col);
            if (g != null) g.requestFocus();
        });
    }

    private boolean isAttached(View v) { return v != null && v.isAttachedToWindow() && v.getWindowToken() != null; }

    private void section(View v, float top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.px(top) - in;
        col.addView(v, lp);
    }

    /** A row title (icon tile, title, hint), lined up with the cards' visible edge. */
    private void title(Icons.Icon icon, int color, String text, String hint, float top) {
        LinearLayout t = TogetherUi.rowTitle(ui, icon, color, text, hint);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.px(top) - in; // (the row above ends in its ring room)
        lp.leftMargin = in;
        lp.bottomMargin = ui.px(16) - in;
        col.addView(t, lp);
    }

    /**
     * Cards in rows of three (560 wide, 24 apart). Upright on a phone: sideways-laid cards (Device.WIDE_CARD), as many
     * as fit sharing the line (one on a phone).
     */
    private void grid(List<View> cards) {
        boolean narrow = Look.narrow(this);
        int per = narrow ? ui.perLine(Device.WIDE_CARD) : 3;
        LinearLayout row = null;
        for (int i = 0; i < cards.size(); i++) {
            if (i % per == 0) {
                row = new LinearLayout(this);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rl.topMargin = ui.px(24) - 2 * in;
                col.addView(row, rl);
            }
            View c = cards.get(i);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
            if (narrow) { lp.width = 0; lp.weight = 1; }
            if (i % per > 0) lp.leftMargin = ui.px(24) - 2 * in;
            row.addView(c, lp);
        }
        // upright: the last line keeps the cards' width (empty places after them)
        for (int i = cards.size(); narrow && row != null && i % per != 0; i++) {
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, 1, 1);
            fl.leftMargin = ui.px(24) - 2 * in;
            row.addView(new View(this), fl);
        }
    }

    // ---- profile and the four cards -------------------------------------------------------------------

    private View topRow() {
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ui.px(720), ui.px(390));
        pl.leftMargin = in;
        pl.topMargin = in;
        row.addView(profile(), pl);
        View[] cards = {playersCard(), friendsCard(), messageCard()}; // by where the other person is: here, elsewhere, talking
        for (int i = 0; i < cards.length; i++) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) cards[i].getLayoutParams();
            lp.leftMargin = i == 0 ? ui.px(20) - in : ui.px(20) - 2 * in;
            row.addView(cards[i], lp);
        }
        // Right past the last card stays: Android's own search dropped far down, into a cover of Host a game
        View last = cards[cards.length - 1];
        if (last.getId() == View.NO_ID) last.setId(View.generateViewId());
        last.setNextFocusRightId(last.getId());
        return row;
    }

    private TextView statusPill;

    /** Your profile: who you are here, and the two switches about others (each row toggles with OK). */
    private View profile() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setClipChildren(false);
        p.setClipToPadding(false);
        GradientDrawable face = TogetherUi.gradient(ui, 0xFF2F2838, Look.CARD, 24);
        face.setStroke(Math.max(1, ui.px(1)), 0xFF413A4F);
        p.setBackground(face);
        p.setPadding(ui.px(22) - in, ui.px(20) - in, ui.px(22) - in, ui.px(20) - in);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        String myName = TogetherData.myName(), me = !myName.isEmpty() ? myName : !Hangout.me().isEmpty() ? Hangout.me() : "You";
        Profiles.Profile who = Profiles.active(this); // the person's own colour, as on the top bar and Who's playing (it was always purple here)
        head.addView(ui.avatar(me, who != null ? Profiles.colour(this, who) : Look.ACCENT, 64, 28, 3, store.hidden() ? Look.FAINT : Look.LAVENDER));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(TogetherUi.one(ui, me, 30, Look.TEXT, 700));
        String role = TogetherData.roleLabel();
        TextView sub = TogetherUi.one(ui, "Your profile" + (role.isEmpty() ? "" : "  ·  " + role) + "  ·  " + TogetherData.tvName(this), 18, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(4);
        names.addView(sub, sl);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        nl.leftMargin = ui.px(14);
        head.addView(names, nl);
        boolean narrow = Look.narrow(this); // upright on a phone: the status under the name, so the name has the line
        statusPill = TogetherUi.pill(ui, "", Look.GREEN_BG, Look.GREEN, 44, 19, true);
        LinearLayout.LayoutParams spl = (LinearLayout.LayoutParams) statusPill.getLayoutParams();
        if (!narrow) {
            spl.leftMargin = ui.px(12);
            head.addView(statusPill, spl);
        }
        showStatus();
        // at least the circle's height, taller when the name and the profile line need it (a phone's larger text: it
        // clipped the line's g and y)
        head.setMinimumHeight(ui.px(64));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.setMargins(in, in, in, 0);
        p.addView(head, hl);
        if (narrow) {
            spl.setMargins(in, ui.px(14), in, 0);
            p.addView(statusPill, spl);
        }

        final boolean visible = !store.hidden();
        p.addView(toggle("show", Icons.I.WEB, "Visibility",
                "People on your server see what you play and when you’re online, and can message you. Hidden keeps that from them; RomM’s own website still shows your streamed games.",
                "Visible", "Hidden", visible, on -> {
                    store.setHidden(!on);
                    Hangout.visibilityChanged();
                    showStatus();
                    bars.setTogether(playing.size());
                }), toggleLp(18));
        p.addView(toggle("join", Icons.I.PEOPLE, "Others can join",
                "Open: people on your server get a Join button when you start a streamed game.",
                "Open", "Closed", store.playWithOthers(), on -> {
                    store.setPlayWithOthers(on);
                    showStatus();
                    bars.setTogether(playing.size());
                }), toggleLp(14));
        return p;
    }

    private LinearLayout.LayoutParams toggleLp(float gap) {
        // (upright the card is as tall as what is in it)
        LinearLayout.LayoutParams lp = Look.narrow(this) ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        lp.topMargin = ui.px(gap) - (gap >= 18 ? in : 2 * in);
        return lp;
    }

    private void showStatus() {
        if (statusPill == null) return;
        boolean visible = !store.hidden(), open = store.playWithOthers();
        statusPill.setText((visible ? "Visible" : "Hidden") + (open ? " · others can join" : ""));
        int color = visible ? Look.GREEN : Look.MUTED;
        statusPill.setTextColor(color);
        statusPill.setBackground(ui.round(visible ? Look.GREEN_BG : Look.RAISED, LibraryUi.PILL));
        GradientDrawable dot = Look.oval(color);
        dot.setBounds(0, 0, ui.px(10), ui.px(10));
        statusPill.setCompoundDrawables(dot, null, null, null);
    }

    /** A switch row (.tog): icon, name, what it means, and On / Off at the right. */
    private View toggle(String tag, Icons.Icon icon, String name, String about, String onLabel, String offLabel, boolean on,
                        final Ui.ToggleListener l) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int pv = Look.narrow(this) ? ui.px(18) : 0; // (upright the row is as tall as its words: some room around them)
        r.setPadding(in + ui.px(20), in + pv, in + ui.px(18), in + pv);
        r.setBackground(Look.control(this, ui.round(Look.alpha(Look.VEIL, 0x8C), 18), 18));
        Look.noShadow(r);
        r.addView(ui.iconView(icon, Look.LAVENDER, 26), new LinearLayout.LayoutParams(ui.px(26), ui.px(26)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(ui.text(name, 21, Look.TEXT, 700));
        TextView a = ui.text(about, 17, Look.MUTED, 400);
        a.setMaxLines(Look.narrow(this) ? 6 : 3); // (the Visibility line is long for the column next to the switch: never cut it; upright on a phone 3 cut it)
        a.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams al = LibraryUi.wrap();
        al.topMargin = ui.px(3);
        t.addView(a, al);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(18);
        r.addView(t, tl);
        final LibraryUi.OnOff sw = (LibraryUi.OnOff) ui.onOff(onLabel, offLabel, on);
        LinearLayout.LayoutParams wl = (LinearLayout.LayoutParams) sw.getLayoutParams();
        wl.leftMargin = ui.px(16);
        r.addView(sw, wl);
        ui.clickable(r, () -> {
            boolean now = !sw.isOn();
            sw.show(now, true);
            if (l != null) l.onToggle(now);
        });
        ui.lift(r, 1.02f);
        ids.put(r, tag);
        return r;
    }

    /** One of the four big cards: a gradient, an icon tile, a badge, the name, a line, and a live box at the bottom. */
    private View bigCard(String tag, int from, int to, Icons.Icon icon, String badge, String name, String about, String brief, View live, Runnable click) {
        if (Look.narrow(this)) return shortCard(tag, from, to, icon, badge, name, brief != null ? brief : about, click);
        TogetherUi.Card c = TogetherUi.card(ui, 316, 390, 24, TogetherUi.gradient(ui, from, to, 24), () -> { PlayingWatch.now(); click.run(); });
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(ui.px(22), ui.px(22), ui.px(22), ui.px(22));
        ImageView ic = new ImageView(this);
        ic.setImageDrawable(Icons.draw(icon, Look.WHITE, ui.px(30)));
        int ip = (ui.px(60) - ui.px(30)) / 2; // icons have no size of their own: the padding sets it
        ic.setPadding(ip, ip, ip, ip);
        ic.setBackground(ui.round(Look.alpha(Look.WHITE, 0x29), 18));
        v.addView(ic, new LinearLayout.LayoutParams(ui.px(60), ui.px(60)));
        TextView n = ui.text(name, 26, Look.WHITE, 700);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        Look.lineHeight(n, 1.08f);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(16);
        v.addView(n, nl);
        TextView a = ui.text(about, 17, Look.alpha(Look.WHITE, 0xCC), 400);
        a.setMaxLines(3); // Start a party's line takes three, as drawn
        a.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams al = LibraryUi.wrap();
        al.topMargin = ui.px(6);
        v.addView(a, al);
        if (live != null) {
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            ll.topMargin = ui.px(14);
            v.addView(live, ll);
        }
        c.inner.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (badge != null) {
            TextView bd = ui.text(badge, 17, Look.PAGE_DARK_TEXT, 700);
            bd.setGravity(Gravity.CENTER);
            bd.setPadding(ui.px(12), 0, ui.px(12), 0);
            bd.setBackground(ui.round(Look.WHITE, 16));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(32), Gravity.TOP | Gravity.END);
            bl.topMargin = ui.px(36);
            bl.rightMargin = ui.px(22);
            c.inner.addView(bd, bl);
        }
        ui.lift(c.outer, 1.02f);
        ids.put(c.outer, tag);
        return c.outer;
    }

    /**
     * Upright on a phone a big card is one short row across the width: its icon, its name over what is going on
     * there right now (line), its count, an arrow. The live box of the tall card is said in that one line.
     */
    private View shortCard(String tag, int from, int to, Icons.Icon icon, String badge, String name, String line, final Runnable click) {
        TogetherUi.Card c = TogetherUi.card(ui, 0, 0, 24, TogetherUi.gradient(ui, from, to, 24), () -> { PlayingWatch.now(); click.run(); });
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.px(22), ui.px(22), ui.px(18), ui.px(22));
        ImageView ic = new ImageView(this);
        ic.setImageDrawable(Icons.draw(icon, Look.WHITE, ui.px(30)));
        int ip = (ui.px(60) - ui.px(30)) / 2;
        ic.setPadding(ip, ip, ip, ip);
        ic.setBackground(ui.round(Look.alpha(Look.WHITE, 0x29), 18));
        r.addView(ic, new LinearLayout.LayoutParams(ui.px(60), ui.px(60)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(TogetherUi.one(ui, name, 26, Look.WHITE, 700));
        TextView l = ui.text(line, 18, Look.alpha(Look.WHITE, 0xE6), 400);
        l.setMaxLines(2);
        l.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = ui.px(4);
        words.addView(l, ll);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = ui.px(18);
        r.addView(words, wl);
        if (badge != null) {
            TextView bd = ui.text(badge, 17, Look.PAGE_DARK_TEXT, 700);
            bd.setGravity(Gravity.CENTER);
            bd.setSingleLine(true);
            bd.setPadding(ui.px(14), 0, ui.px(14), 0);
            bd.setBackground(ui.round(Look.WHITE, 20));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(40));
            bl.leftMargin = ui.px(12);
            r.addView(bd, bl);
        }
        ImageView chev = new ImageView(this);
        chev.setImageDrawable(Icons.draw(Icons.I.CHEV, Look.alpha(Look.WHITE, 0xB3), ui.px(24)));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ui.px(24), ui.px(24));
        cl.leftMargin = ui.px(8);
        r.addView(chev, cl);
        c.inner.addView(r, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ui.lift(c.outer, 1.02f);
        ids.put(c.outer, tag);
        return c.outer;
    }

    /** The darker box at the bottom of a big card. */
    private LinearLayout liveBox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(ui.px(14), ui.px(12), ui.px(14), ui.px(12));
        l.setBackground(ui.round(Look.alpha(Look.VEIL, 0x59), 16));
        return l;
    }

    private TextView liveText(String s) {
        TextView t = ui.text(s, 17, Look.WHITE, 400);
        Look.lineHeight(t, 1.25f);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxLines(5);
        return t;
    }

    /** People somewhere else: invite them, the party, a link from another server. */
    private View friendsCard() {
        LinearLayout live = liveBox();
        List<String> faces = new ArrayList<>();
        String name, about, line;
        if (Party.in()) {
            faces.addAll(Party.members);
            int n = Party.members.size();
            name = Party.hosting ? "Your party" : Party.host + "’s party";
            about = Party.game != null ? "Playing now: back to the party" : "Chat, the game up next, start together";
            line = n == 1 ? "Just you so far" : n + " in it" + (Party.next != null ? "  ·  up next: " + Party.next.optString("rom_name") : "");
        } else {
            for (String w : Hangout.names()) faces.add(w);
            name = "People";
            about = "People somewhere else: invite them, join them, or get a group together";
            line = faces.isEmpty() ? "Nobody else is on right now. When someone on your server opens Yosemite Arcade, invite them here."
                    : faces.size() == 1 ? faces.get(0) + " is on Yosemite Arcade now" : faces.size() + " people on Yosemite Arcade now";
        }
        if (!faces.isEmpty()) {
            LinearLayout row = new LinearLayout(this);
            for (int i = 0; i < faces.size() && i < 4; i++) {
                TextView av = ui.avatar(faces.get(i), Party.in() ? Look.SEATS[i] : Look.face(faces.get(i)), 40, 18, 3, 0xFF3D1A66);
                LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) av.getLayoutParams();
                if (i > 0) al.leftMargin = -ui.px(10);
                row.addView(av, al);
            }
            live.addView(row);
            LinearLayout.LayoutParams tl = LibraryUi.wrap();
            tl.topMargin = ui.px(10);
            TextView t = liveText(line);
            t.setMaxLines(3);
            live.addView(t, tl);
        } else live.addView(liveText(line));
        return bigCard("party", 0xFFA01CF5, 0xFF5A0896, Icons.I.PEOPLE, Party.in() ? Party.members.size() + " in it" : null, name, about,
                faces.isEmpty() ? "Nobody else is on right now" : line, live, this::friendsMenu);
    }

    private void friendsMenu() {
        // (Friends and Add friend: people on other servers too, FriendsUi)
        String[] items = {"Invite people", Party.in() ? "Back to the party" : "Start a party", "Join with a link", "Friends", "Add friend"};
        Icons.Icon[] icons = {Icons.I.PEOPLE, Icons.I.CHAT, Icons.I.PLAY, Icons.I.PEOPLE, Icons.I.PLUS};
        String about = "Someone who is playing is under Playing now. A link is for a game on another server. A friend can be on any server.";
        if (Device.touch(this)) { // a phone or tablet: also the controller for a game on a TV, by its code
            items = new String[]{items[0], items[1], items[2], items[3], items[4], "Use " + Device.here(this) + " as a controller"};
            icons = new Icons.Icon[]{icons[0], icons[1], icons[2], icons[3], icons[4], Icons.I.PAD};
            about += " The code in a game's Players & invites makes " + Device.here(this) + " a controller in that game.";
        }
        Ui.dialog(this, "People").setSubtitle(about)
                .setItems(items, icons, (d, w) -> {
                    d.dismiss();
                    if (w == 5) { startActivity(new Intent(this, PadActivity.class)); return; } // (the scanner first)
                    if (w == 4) { FriendsUi.add(this, false); return; }
                    if (w == 3) { FriendsUi.list(this); return; }
                    if (w == 2) { startActivity(new Intent(this, JoinActivity.class)); return; }
                    if (!Party.in() && !Hangout.on() && Hangout.needsWebSignIn()) {
                        Toasts.show(this, "Parties need one sign-in with your password  ·  see “Turn on messages and parties”", Toasts.WARN, 3500);
                        return;
                    }
                    if (w == 0) PartyActivity.pickInvite(this);
                    else startActivity(Party.screen(this));
                }).show();
    }

    private View playersCard() {
        LinearLayout live = liveBox();
        live.setPadding(ui.px(12), ui.px(10), ui.px(12), ui.px(10));
        Seats.Seat[] who = Seats.now(store); // the same seats as the party screen and Players & controllers
        for (int i = 0; i < who.length; i++) {
            Seats.Seat s = who[i];
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            TextView key = ui.text("P" + (i + 1), 14, Look.WHITE, 700);
            key.setGravity(Gravity.CENTER);
            key.setPadding(ui.px(7), 0, ui.px(7), 0);
            // a seat someone holds wears its colour, as on the party screen's chips
            key.setBackground(ui.round(s == null || s.spare ? Look.alpha(Look.WHITE, 0x33) : Look.SEATS[i], 8));
            r.addView(key, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(26)));
            TextView nm = TogetherUi.one(ui, s == null ? "Empty" : s.spare ? Seats.line(this, s) + " · sits out" : Seats.line(this, s), 17, Look.WHITE, 400);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            nl.leftMargin = ui.px(10);
            r.addView(nm, nl);
            if (s == null) r.setAlpha(.5f); // an empty seat: the whole row at half
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            live.addView(r, rl);
        }
        boolean friends = false;
        for (Seats.Seat s : who) friends |= s != null && s.friend;
        // (a host with no controller or phone has no seat in the party's game, alone too: the remote is no player)
        boolean watching = Party.in() && Party.hosting && !Party.playsHere();
        StringBuilder here = new StringBuilder(); // (the short card upright: who holds a seat, in one line)
        for (int i = 0; i < who.length; i++) {
            if (who[i] == null || watching) continue;
            if (here.length() > 0) here.append("  ·  ");
            here.append("P").append(i + 1).append(' ').append(Seats.line(this, who[i]));
        }
        return bigCard("players", 0xFF2C64C9, 0xFF16336B, Icons.I.PAD, Seats.taken(who) + " of 4", "On " + Device.here(this),
                watching ? "You watch · a controller or phone gets you a seat"
                        : friends ? "Controllers and phones here, and your party" : "People in the room: controllers and phones",
                here.length() > 0 ? here.toString() : null, live,
                () -> startActivity(SettingsActivity.players(this).putExtra(SettingsActivity.EXTRA_BACK, "Play together")));
    }

    private View messageCard() {
        LinearLayout live = liveBox();
        List<TogetherData.Entry> msgs = TogetherData.messages(this);
        int fresh = 0;
        for (TogetherData.Entry e : msgs) if (TogetherData.isNew(this, e)) fresh++;
        if (msgs.isEmpty()) {
            live.addView(liveText(Hangout.names().isEmpty() ? "No messages yet. When someone opens Yosemite Arcade, write to them here."
                    : "No messages yet. Write to anyone on Yosemite Arcade now."));
        }
        for (int i = 0; i < msgs.size() && i < 2; i++) {
            TogetherData.Entry e = msgs.get(i);
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            String who = Hangout.shown(e.from); // (a friend on another server: the name, not name@server)
            r.addView(ui.avatar(who, Look.face(e.from), 34, 15, 0));
            SpannableStringBuilder sb = new SpannableStringBuilder(who + ": ");
            sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(16)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(e.text);
            TextView t = ui.text("", 16, Look.WHITE, 400);
            t.setText(sb);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            tl.leftMargin = ui.px(10);
            r.addView(t, tl);
            LinearLayout.LayoutParams rl = LibraryUi.wrap();
            if (i > 0) rl.topMargin = ui.px(12);
            live.addView(r, rl);
        }
        if (Device.touch(this)) fresh = ChatStore.unreadTotal(this); // a phone: its chat screen's count, the same one
        return bigCard("msg", 0xFFC2457A, 0xFF6B1F44, Icons.I.SPARKLE, fresh > 0 ? fresh + " new" : null, "Messages",
                "Write or send a quick reaction", msgs.isEmpty() ? null : Hangout.shown(msgs.get(0).from) + ": " + msgs.get(0).text, live, () -> {
                    if (Device.touch(this)) { ChatActivity.openList(this); return; } // a phone: its chat screen
                    if (base == null) { Toasts.show(this, "Still finding your server. Try again in a moment.", Toasts.INFO); return; }
                    Messages.compose(this, base, null);
                });
    }

    /** Write to someone: on a phone or tablet their conversation on the chat screen; on a TV the message dialog. */
    private void write(String who, boolean reply) {
        if (Device.touch(this)) { ChatActivity.open(this, who); return; }
        if (reply) Messages.reply(this, base, who);
        else Messages.message(this, base, who);
    }

    // ---- turn on messages and parties ---------------------------------------------------------------

    /** RomM opens the rooms our messages and parties use only for its website sign-in, not a code sign-in. */
    private View signIn() {
        String why = Device.say(this, "Sign in once with your phone (username and password). A code sign-in can’t start them.",
                "Sign in once with your username and password. A code sign-in can’t start them.");
        return notice(Icons.I.WEB, "Turn on messages and parties", why, "Sign in", "web",
                () -> Party.askFirst(this, "Signing in as someone else", "sign in", () -> startActivity(new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Play together"))));
    }

    /** RomM has no place left in the server's hangout for this device (its limit on a room): nothing to press, it gets in by itself. */
    private View roomFull() {
        return notice(Icons.I.USER, Hangout.FULL_TITLE, Hangout.FULL_WHY, null, "full", () -> { });
    }

    /** An amber card across the screen: something stands between this device and messages and parties. */
    private View notice(Icons.Icon icon, String title, String why, String button, String id, Runnable tap) {
        boolean narrow = Look.narrow(this); // upright on a phone: across the width, as tall as its words
        TogetherUi.Card c = TogetherUi.card(ui, narrow ? 0 : RIGHT_W, narrow ? 0 : 110, 20, TogetherUi.cardFace(ui, 20), tap);
        View stripe = new View(this);
        stripe.setBackgroundColor(Look.AMBER);
        c.inner.addView(stripe, new FrameLayout.LayoutParams(ui.px(5), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.px(28), narrow ? ui.px(22) : 0, ui.px(24), narrow ? ui.px(22) : 0);
        r.addView(TogetherUi.iconTile(ui, icon, Look.AMBER, 52, 16, 26));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(ui.text(title, 24, Look.TEXT, 700));
        TextView s = narrow ? ui.text(why, 18, Look.MUTED, 400) : TogetherUi.one(ui, why, 18, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(4);
        t.addView(s, sl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(18);
        r.addView(t, tl);
        if (button != null) r.addView(visualButton(LibraryUi.SECONDARY, button, null));
        c.inner.addView(r, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.lift(c.outer, 1.01f);
        ids.put(c.outer, id);
        return c.outer;
    }

    /** A button's look inside a card (the card is what takes OK). */
    private TextView visualButton(int role, String label, Icons.Icon icon) {
        return visualButton(role, label, icon, LibraryUi.S_46);
    }

    private TextView visualButton(int role, String label, Icons.Icon icon, int size) {
        TextView b = ui.button(role, label, icon, size, null);
        b.setFocusable(false);
        b.setClickable(false);
        b.setOnFocusChangeListener(null);
        return b;
    }

    // ---- inbox ----------------------------------------------------------------------------------------

    private void inbox() {
        List<TogetherData.Entry> all = TogetherData.inbox(this);
        if (all.isEmpty()) return;
        int fresh = 0;
        for (TogetherData.Entry e : all) if (TogetherData.isNew(this, e)) fresh++;
        title(Icons.I.BOOKMARKS, Look.PINK, "Inbox", "invites and messages" + (fresh > 0 ? "  ·  " + fresh + " new" : ""), 28);
        List<View> cards = new ArrayList<>();
        for (int i = 0; i < all.size() && i < 3; i++) cards.add(entry(all.get(i)));
        grid(cards);
        if (all.size() > 3) { // the rest of the day's invites and messages: a list
            final List<Inb> rows = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (TogetherData.Entry e : all) {
                Inb d = describe(e);
                rows.add(d);
                labels.add(d.head + "  ·  " + d.sub);
            }
            final String[] items = labels.toArray(new String[0]);
            TextView more = ui.button(LibraryUi.SECONDARY, "All · " + all.size(), null, LibraryUi.S_46, () ->
                    Ui.dialog(this, "Inbox").setItems(items, (d, w) -> rows.get(w).go.run()).show());
            LinearLayout.LayoutParams ml = (LinearLayout.LayoutParams) more.getLayoutParams();
            ml.topMargin = ui.px(16) - 2 * in;
            col.addView(more, ml);
            ids.put(more, "inboxAll");
        }
    }

    /** What an inbox entry says and does. */
    private static final class Inb {
        String who, head, sub, act;
        boolean live;
        Runnable go;
    }

    private Inb describe(final TogetherData.Entry e) {
        final String from = e.from.isEmpty() ? "Someone" : e.from; // (a friend on another server: "name@host")
        final String who = Friends.claims(from) ? Friends.shown(from) + "  ·  " + FriendBook.OTHER : from;
        boolean live = false;
        String head, sub, act;
        final Runnable go;
        if ("friend-invite".equals(e.kind)) { // a friend's game on another server: joined by its link, as Join with a link does
            live = Hangout.online(from) && System.currentTimeMillis() - e.at < 3 * 3600_000L;
            head = e.game.isEmpty() ? "A game" : e.game;
            sub = who + " invited you  ·  " + (live ? TogetherData.ago(e.at, true) : "ended");
            act = live ? "Join" : "Message";
            final boolean on = live;
            go = () -> { if (on) JoinActivity.open(this, e.link); else write(from, false); };
        } else if ("invite".equals(e.kind)) {
            for (LibraryActivity.Playing p : playing) live |= p.joinable && p.romId == e.romId && p.host.equalsIgnoreCase(e.playing().host);
            head = e.game.isEmpty() ? "A game" : e.game;
            sub = who + " invited you  ·  " + (live ? TogetherData.ago(e.at, true) : "ended");
            act = live ? "Join" : "Message";
            final boolean on = live;
            go = () -> { if (on) PlayingWatch.join(this, e.playing(), base); else write(from, false); };
        } else if ("party".equals(e.kind)) {
            boolean mine = Party.in() && e.pid.equals(Party.id);
            String host = e.host.isEmpty() ? who : e.host;
            // Join only while its host is here: a host whose app was closed takes the party with it and can't say so
            // (while this device is itself between connections nobody counts as here: the button stays)
            live = mine || System.currentTimeMillis() - e.at < 3 * 3600_000L && (!Hangout.on() || Hangout.online(host));
            head = "Party";
            sub = (host.equalsIgnoreCase(who) ? who + " invited you" : who + " invited you to " + host + "’s party") + "  ·  " + TogetherData.ago(e.at, true);
            act = mine ? "Open" : live ? "Join" : "Message";
            final boolean on = live;
            go = () -> {
                if (mine) { startActivity(Party.screen(this)); return; }
                if (!on) { write(from, false); return; }
                // the host's connection from its own invite, while it is still here (an old one: the first party-state names it)
                Runnable join = () -> { Party.join(this, e.pid, host, Hangout.alive(e.hostKey) ? e.hostKey : ""); startActivity(Party.screen(this)); };
                Party.switchTo(this, e.pid, host, join);
            };
        } else {
            head = "“" + e.text + "”";
            sub = who + "  ·  " + TogetherData.ago(e.at, true);
            act = "Reply";
            live = true;
            go = () -> write(from, true);
        }
        Inb d = new Inb();
        d.who = Friends.shown(from);
        d.head = head;
        d.sub = sub;
        d.act = act;
        d.live = live;
        d.go = go;
        return d;
    }

    /** An invite or message that reached this TV: Join while the game / party is still on, else Reply / Message. */
    private View entry(final TogetherData.Entry e) {
        Inb d = describe(e);
        final String who = d.who, act = d.act;
        final Runnable go = d.go;
        boolean fresh = TogetherData.isNew(this, e);
        TogetherUi.Card c = TogetherUi.card(ui, 560, 120, 20, TogetherUi.cardFace(ui, 20), go);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.px(22), 0, ui.px(16), 0);
        r.addView(ui.avatar(who, Look.face(who), 52, 22, 0));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(TogetherUi.one(ui, d.head, 21, Look.TEXT, 700));
        TextView s = TogetherUi.one(ui, d.sub, 17, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(3);
        t.addView(s, sl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(16);
        tl.rightMargin = ui.px(8);
        r.addView(t, tl);
        boolean join = "Join".equals(act);
        r.addView(visualButton(join ? LibraryUi.JOIN : LibraryUi.SECONDARY, act, join ? Icons.I.PLAY : null));
        if (join && "invite".equals(e.kind)) Hands.guard(c.outer, "an invite's Join", () -> e.from + '|' + e.romId + '|' + e.host + '|' + e.container + '|' + e.pid + '|' + e.at); // a tap anywhere on it joins the game
        c.inner.addView(r, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (fresh) {
            View stripe = new View(this);
            stripe.setBackgroundColor(Look.ACCENT);
            c.inner.addView(stripe, new FrameLayout.LayoutParams(ui.px(5), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        }
        if (!d.live) c.inner.setAlpha(.6f);
        c.outer.setOnLongClickListener(x -> {
            List<String> items = new ArrayList<>();
            final List<Runnable> acts = new ArrayList<>();
            final List<Icons.Icon> marks = new ArrayList<>(); // a list of things to do: an icon on each row
            boolean talk = act.equals("Reply") || act.equals("Message");
            items.add(act.equals("Reply") ? "Reply to " + who : act.equals("Message") ? "Message " + who : act + (act.equals("Join") ? "" : " the party"));
            acts.add(go);
            marks.add(talk ? Icons.I.CHAT : act.equals("Join") ? Icons.I.PLAY : Icons.I.PEOPLE);
            if (!talk) { items.add("Message " + who); acts.add(() -> write(who, false)); marks.add(Icons.I.CHAT); }
            if (e.romId > 0) { items.add("Game page"); acts.add(() -> Library.openPage(this, e.romId)); marks.add(Icons.I.INFO); }
            Ui.dialog(this, who).setItems(items.toArray(new String[0]), marks.toArray(new Icons.Icon[0]), (dlg, w) -> acts.get(w).run()).show();
            return true;
        });
        ui.lift(c.outer, 1.02f);
        ids.put(c.outer, "i" + e.at + e.kind + who);
        return c.outer;
    }

    // ---- playing now ------------------------------------------------------------------------------------

    private void playingNow() {
        int open = 0;
        for (LibraryActivity.Playing p : playing) if (p.joinable) open++;
        int n = playing.size();
        String hint = !asked ? "checking who’s on…" : n == 0 ? null
                : (n == 1 ? "1 person" : n + " people") + (open > 0 ? "  ·  " + open + " open to join" : "");
        title(Icons.I.PLAYCIRCLE, Look.GREEN, "Playing now", hint, 28);
        if (playing.isEmpty()) {
            boolean narrow = Look.narrow(this); // upright: across the width, as tall as its words
            LinearLayout.LayoutParams lp = narrow ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(ui.px(RIGHT_W), ui.px(250));
            if (narrow) lp.rightMargin = in;
            lp.leftMargin = in;
            lp.topMargin = in;
            lp.bottomMargin = in;
            col.addView(nobody(), lp);
            return;
        }
        List<View> cards = new ArrayList<>();
        for (int i = 0; i < playing.size(); i++) cards.add(person(playing.get(i), i));
        grid(cards);
    }

    /** Someone who is playing: their game's box art, who they are, how long, and Join / Ask to join / Game page. */
    private View person(final LibraryActivity.Playing p, int i) {
        final String who = p.host.isEmpty() ? "Someone" : p.host;
        Library.Game g = TogetherData.game(p.romId);
        final String game = g != null && !g.name.isEmpty() ? g.name : p.game.isEmpty() ? "a game" : p.game;
        final boolean ask = !p.joinable && PlayingWatch.canAsk(p);
        final Runnable go = () -> {
            if (p.joinable) PlayingWatch.join(this, p, base);
            else if (ask) PlayingWatch.ask(this, p);
            else Library.openPage(this, p.romId);
        };
        TogetherUi.Card c = TogetherUi.card(ui, 560, 250, 22, TogetherUi.cardFace(ui, 22), go);
        if (p.joinable) Hands.guard(c.outer, "Join on Play together", p::key); // a tap anywhere on it joins the game
        int w = ui.px(560), h = ui.px(250);
        if (g != null && !g.cover.isEmpty()) {
            ImageView bg = TogetherUi.backdrop(ui, .22f);
            c.inner.addView(bg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            Library.picture(this, bg, g.cover, w / 3, h / 3);
        }
        LinearLayout r = new LinearLayout(this);
        r.setPadding(ui.px(18), ui.px(18), ui.px(22), ui.px(18));
        FrameLayout art = new FrameLayout(this);
        art.setBackground(ui.round(Look.RAISED, 12));
        art.setClipToOutline(true);
        art.setOutlineProvider(ui.outline(12));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Library.Game shown = g;
        if (shown == null && TogetherData.lookedUp(p.romId)) { // RomM couldn't say: what the activity list says
            shown = new Library.Game();
            shown.name = game;
            shown.platform = p.platform;
        }
        if (shown != null) Covers.same(this, iv, shown, ui.px(154), ui.px(214)); // (else the plain box while art() asks)
        r.addView(art, new LinearLayout.LayoutParams(ui.px(154), ui.px(214)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout face = new LinearLayout(this);
        face.setGravity(Gravity.CENTER_VERTICAL);
        face.addView(ui.avatar(who, Look.face(who), 40, 18, 0));
        TextView nm = TogetherUi.one(ui, who, 22, Look.TEXT, 700);
        LinearLayout.LayoutParams nml = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        nml.leftMargin = ui.px(12);
        face.addView(nm, nml);
        info.addView(face);
        TextView title = ui.text(game, 26, Look.TEXT, 700);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        Look.lineHeight(title, 1.1f);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(6);
        info.addView(title, tl);
        final String console = g != null && !g.platformName.isEmpty() ? g.platformName : "";
        final TextView st = TogetherUi.one(ui, "", 17, p.joinable ? Look.GREEN : Look.MUTED, 700);
        st.setText(stateLine(p, console));
        // said again with every answer (playing): the minutes go on, and a game quit and started again within one
        // answer keeps its line but has a new start. From the list as it is then, never from this card's own copy.
        final String host = p.host;
        final int rom = p.romId;
        timeLines.add(() -> {
            for (LibraryActivity.Playing q : playing) if (q.romId == rom && q.host.equalsIgnoreCase(host)) { st.setText(stateLine(q, console)); return; }
        });
        LinearLayout.LayoutParams stl = LibraryUi.wrap();
        stl.topMargin = ui.px(8);
        info.addView(st, stl);
        info.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        TextView b = visualButton(p.joinable ? LibraryUi.JOIN : ask ? LibraryUi.ASK : LibraryUi.SECONDARY,
                p.joinable ? "Join" : ask ? "Ask to join" : "Game page", null, LibraryUi.S_50);
        LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) b.getLayoutParams();
        bl.leftMargin = -in;
        bl.bottomMargin = -in;
        info.addView(b, bl);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        il.leftMargin = ui.px(22);
        r.addView(info, il);
        c.inner.addView(r, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        c.outer.setOnLongClickListener(x -> { personMenu(p, who, game, ask); return true; });
        ui.lift(c.outer, 1.02f);
        ids.put(c.outer, "p" + p.key());
        if (i == 0) firstPerson = c.outer;
        return c.outer;
    }

    /** Hold OK on a person: everything you can do about them and their game. */
    private void personMenu(final LibraryActivity.Playing p, final String who, String game, boolean ask) {
        List<String> items = new ArrayList<>();
        List<Icons.Icon> icons = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (p.joinable) { items.add("Join " + who + "’s game"); icons.add(Icons.I.PLAY); acts.add(() -> PlayingWatch.join(this, p, base)); }
        else if (ask) { items.add("Ask to join"); icons.add(Icons.I.PEOPLE); acts.add(() -> PlayingWatch.ask(this, p)); }
        items.add("Game page");
        icons.add(Icons.I.INFO);
        acts.add(() -> Library.openPage(this, p.romId));
        if (Hangout.online(p.host)) {
            items.add("Send " + who + " a message");
            icons.add(Icons.I.CHAT);
            acts.add(() -> write(who, false));
        }
        Ui.dialog(this, who + "  ·  " + game)
                .setItems(items.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> acts.get(w).run())
                .show();
    }

    /** The empty spot where people would be. */
    private View nobody() {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(TogetherUi.cardFace(ui, 24));
        boolean narrow = Look.narrow(this);
        if (narrow) card.setPadding(ui.px(32), ui.px(36), ui.px(32), ui.px(36));
        else card.setPadding(ui.px(48), 0, ui.px(48), 0);
        ImageView pad = new ImageView(this);
        pad.setImageDrawable(Icons.draw(Icons.I.PEOPLE, 0xFF463C57, ui.px(90)));
        pad.setScaleType(ImageView.ScaleType.CENTER);
        card.addView(pad, new LinearLayout.LayoutParams(ui.px(90), ui.px(90)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(ui.text(asked ? "It’s quiet on your server" : "Checking who’s on…", 30, Look.TEXT, 700));
        TextView s = ui.text("When someone starts a game, it shows up here and a card slides in wherever you are. "
                + "Invite others or host a game to get things going.", 22, Look.MUTED, 400);
        Look.lineHeight(s, 1.45f);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(900), ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(8);
        t.addView(s, sl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(narrow ? 28 : 36);
        card.addView(t, tl);
        return card;
    }

    // ---- on Yosemite Arcade now, open parties --------------------------------------------------------------------

    private void onArcadeTv() {
        List<String> idle = new ArrayList<>();
        for (String who : Hangout.names()) {
            boolean busy = false;
            for (LibraryActivity.Playing p : playing) busy |= p.host.equalsIgnoreCase(who);
            if (!busy) idle.add(who);
        }
        if (idle.isEmpty()) return;
        title(Icons.I.TV, Look.BLUE, "On Yosemite Arcade now", Device.say(this, "OK: message them or invite them to your party", "Tap: message or invite"), 28);
        List<View> cards = new ArrayList<>();
        for (String who : idle) cards.add(online(who));
        grid(cards);
    }

    /** Someone with Yosemite Arcade open who isn't playing: a message, or an invite to your party. */
    private View online(final String who) {
        final Runnable menu = () -> {
            String[] what = {"Send a message", Party.in() ? "Invite to the party" : "Start a party with " + who};
            Icons.Icon[] icons = {Icons.I.CHAT, Icons.I.PEOPLE};
            Ui.dialog(this, who).setItems(what, icons, (d, w) -> {
                if (w == 0) { write(who, false); return; }
                if (!Party.in()) {
                    if (!Hangout.on()) { Toasts.show(this, "Not sent  ·  still reconnecting to the others, try again in a moment", Toasts.WARN, 3000); return; }
                    Party.create(this);
                }
                if (Party.invite(java.util.Collections.singletonList(who))) Toasts.person(this, "Invited " + who + " to the party", who, Look.face(who));
                startActivity(Party.screen(this));
            }).show();
        };
        TogetherUi.Card c = TogetherUi.card(ui, 560, 120, 20, TogetherUi.cardFace(ui, 20), menu);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.px(22), 0, ui.px(16), 0);
        r.addView(ui.avatar(who, Look.face(who), 52, 22, 0));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(TogetherUi.one(ui, who, 23, Look.TEXT, 700));
        TextView s = TogetherUi.one(ui, "●  On Yosemite Arcade", 18, Look.GREEN, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(3);
        t.addView(s, sl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(16);
        r.addView(t, tl);
        r.addView(visualButton(LibraryUi.SECONDARY, "Message", null));
        c.inner.addView(r, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        c.outer.setOnLongClickListener(x -> { menu.run(); return true; });
        ui.lift(c.outer, 1.02f);
        ids.put(c.outer, "o" + who);
        return c.outer;
    }

    private void openParties() {
        List<JSONObject> parties = Party.openList();
        if (parties.isEmpty()) return;
        title(Icons.I.PEOPLE, Look.LAVENDER, "Open parties", "anyone on your server can join", 28);
        List<View> cards = new ArrayList<>();
        for (JSONObject p : parties) cards.add(openParty(p));
        grid(cards);
    }

    /** An open party someone else hosts: OK joins it. */
    private View openParty(final JSONObject p) {
        final String host = p.optString("host");
        int n = p.optInt("count", 1);
        String what = !p.optString("playing").isEmpty() ? "playing " + p.optString("playing")
                : !p.optString("next").isEmpty() ? "up next: " + p.optString("next") : "picking a game";
        final boolean mine = Party.in() && !Party.hosting && Party.host.equalsIgnoreCase(host);
        Runnable go = () -> {
            if (mine) { startActivity(Party.screen(this)); return; }
            Runnable join = () -> {
                Party.joinOpen(this, p);
                Toasts.person(this, "Joining " + host + "’s party", host, Look.face(host));
                startActivity(Party.screen(this));
            };
            Party.switchTo(this, p.optString("pid"), host, join);
        };
        TogetherUi.Card c = TogetherUi.card(ui, 560, 120, 20, TogetherUi.cardFace(ui, 20), go);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.px(22), 0, ui.px(16), 0);
        r.addView(ui.avatar(host, Look.face(host), 52, 22, 0));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(TogetherUi.one(ui, host + "’s party", 23, Look.TEXT, 700));
        TextView s = TogetherUi.one(ui, (n == 1 ? "1 in it" : n + " in it") + "  ·  " + what, 18, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(3);
        t.addView(s, sl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(16);
        tl.rightMargin = ui.px(8);
        r.addView(t, tl);
        r.addView(visualButton(mine ? LibraryUi.SECONDARY : LibraryUi.JOIN, mine ? "Open" : "Join", mine ? null : Icons.I.PLAY));
        c.inner.addView(r, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.lift(c.outer, 1.02f);
        ids.put(c.outer, "party" + host);
        return c.outer;
    }

    // ---- host a game ----------------------------------------------------------------------------------------

    private void hostGame() {
        boolean narrow = Look.narrow(this); // upright on a phone: the title, the two tabs and the hint one under another
        LinearLayout head = new LinearLayout(this);
        head.setGravity(narrow ? Gravity.START : Gravity.CENTER_VERTICAL);
        if (narrow) head.setOrientation(LinearLayout.VERTICAL);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        LinearLayout t = TogetherUi.rowTitle(ui, Icons.I.PLAY, Look.AMBER, "Host a game", null);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = in;
        head.addView(t, tl);
        LinearLayout seg = ui.seg(new String[]{"Recent", "Good together"}, hostTab, LibraryUi.SEG_TABS, i -> { hostTab = i; fillHost(true); });
        LinearLayout.LayoutParams gl = LibraryUi.wrap();
        if (narrow) gl.topMargin = ui.px(14) - in;
        else gl.leftMargin = ui.px(22) - in;
        head.addView(seg, gl);
        for (int i = 0; i < seg.getChildCount(); i++) ids.put(seg.getChildAt(i), "tab" + i);
        View lastTab = seg.getChildAt(seg.getChildCount() - 1); // Right past the tabs: stays (it used to drop onto a cover below)
        if (lastTab.getId() == View.NO_ID) lastTab.setId(View.generateViewId());
        lastTab.setNextFocusRightId(lastTab.getId());
        TextView hint = TogetherUi.one(ui, Device.say(this, "OK starts it open to others", "Tap one to start it, open to others"), 19, Look.DIM, 400);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        if (narrow) {
            hl.leftMargin = in;
            hl.topMargin = ui.px(10) - in;
        } else hl.leftMargin = ui.px(18);
        head.addView(hint, hl);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.px(28) - in;
        col.addView(head, lp);

        HorizontalScrollView hs = new HorizontalScrollView(this) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }
        };
        hs.setHorizontalScrollBarEnabled(false);
        hs.setFocusable(false); // an empty row (only words in it) must not take the focus itself: no ring, OK does nothing
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        hs.setFadingEdgeLength(0);
        hostRow = new LinearLayout(this);
        hostRow.setClipChildren(false);
        hs.addView(hostRow);
        LinearLayout.LayoutParams hsl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int e = ui.px(ui.edge()); // the covers start at the page's edge and scroll off the screen's
        hsl.leftMargin = -e + in;
        hsl.rightMargin = -e + in;
        hs.setPadding(e, ui.px(20), e, ui.px(10));
        col.addView(hs, hsl);
        fillHost(false);
    }

    /** ask: the tab was picked (asks RomM again after a lookup that got no answer). */
    private void fillHost(boolean ask) {
        if (hostRow == null) return;
        View had = getCurrentFocus();
        boolean wasHere = had != null && had.getParent() != null && isIn(had, hostRow);
        hostRow.removeAllViews();
        List<Library.Game> games = new ArrayList<>();
        String empty;
        TogetherData.Slow slow = hostTab == 0 ? TogetherData.RECENT : TogetherData.FRIENDS;
        if (hostTab == 0) {
            LibraryActivity.Data d = LibraryActivity.lastData();
            List<Library.Game> played = d != null ? d.played : TogetherData.RECENT.games;
            if (played != null) for (Library.Game g : played) {
                if (!Library.isStreamed(g.platform)) continue;
                games.add(g);
                if (games.size() >= 16) break;
            }
            if (d != null) slow = null; // (the library's list: nothing to wait for)
            empty = "Play a streamed game and it shows up here, ready to host.";
        } else {
            List<Library.Game> friends = TogetherData.FRIENDS.games;
            if (friends != null) for (Library.Game g : friends) if (Library.isStreamed(g.platform)) games.add(g);
            empty = "RomM has no multiplayer games on your streamed consoles yet.";
        }
        if (slow != null && slow.games == null) {
            if (slow.failed && !slow.asking() && !ask) { // RomM didn't answer: picking the tab again asks again
                empty = "RomM didn’t answer in time. Pick the tab again to try once more.";
            } else {
                empty = hostTab == 0 ? "Looking for your recent games…" : "Looking for games to play together…";
                slow.want(store.active(), base, this::slowArrived);
            }
        }
        if (games.isEmpty()) {
            TextView t = ui.text(empty, 20, Look.MUTED, 400);
            t.setGravity(Gravity.CENTER_VERTICAL);
            float w = Look.narrow(this) ? Look.dw(this) - 2 * ui.edge() : 1200; // (upright: within the screen)
            hostRow.addView(t, new LinearLayout.LayoutParams(ui.px(w), ui.px(120)));
            return;
        }
        for (int i = 0; i < games.size(); i++) {
            final Library.Game g = games.get(i);
            int max = TogetherData.maxPlayers(g.id);
            View c = TogetherUi.cover(ui, g, 194, 272, TogetherUi.sub(this, g), () -> host(g), max >= 2 ? max + "P" : null,
                    () -> Library.play(this, store, g));
            View box = ((ViewGroup) c).getChildAt(0);
            Hands.guard(box, "a game to host", () -> g.id); // a tap here starts it: never one aimed at what was there before
            ids.put(box, "g" + g.id);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
            if (i > 0) lp.leftMargin = ui.px(24);
            hostRow.addView(c, lp);
        }
        if (wasHere) {
            View f = hostRow.getChildCount() > 0 ? ((ViewGroup) hostRow.getChildAt(0)).getChildAt(0) : null;
            if (f != null && f.isFocusable()) f.requestFocus();
        }
    }

    private boolean isIn(View v, View parent) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (p == parent) return true;
        return false;
    }

    /** Starts a streamed game open to others (this launch only: the stored setting is untouched). */
    private void host(Library.Game g) {
        Store.Server s = store.active();
        String b = base != null ? base : s == null ? null : Library.known(s);
        if (s == null || b == null || !Library.isStreamed(g.platform)) { Library.openPage(this, g.id); return; }
        DebugLog.add(this, DebugLog.EVENT, "Play together: host game " + g.id + " open to others");
        startActivity(Library.streamIntent(this, s, g.id, b).putExtra(StreamActivity.EXTRA_OPEN, true));
    }

    // ---- focus memory ---------------------------------------------------------------------------------------

    /** The first card on the page (a row's own scroller can take the focus too: never start there). */
    private View firstItem(View v) {
        if (ids.containsKey(v) && v.isFocusable()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View hit = firstItem(g.getChildAt(i));
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private View find(View v, Object tag) {
        if (tag.equals(ids.get(v))) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View hit = find(g.getChildAt(i), tag);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    // ---- coming and going -----------------------------------------------------------------------------------

    private final Runnable refresh = this::renderLater;

    @Override
    protected void onResume() {
        super.onResume();
        place = 4;
        Hangout.watch(refresh);
        Party.openChanged.add(refresh);
        TogetherData.changed.add(refresh);
        Hangout.retry(); // (back from a website sign-in: now this TV can open the hangout)
        friendLink(getIntent());
        render(false); // back from the party or a game: the party card and who's on may have changed
    }

    /** Everything here is one person's on one server (who is on, the recent row, the address Join asks): made again. */
    @Override
    protected void whoChanged() { recreate(); }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
    }

    /** A friend link that was tapped or shared (LinkActivity): asked about once, here. */
    private void friendLink(Intent i) {
        String text = i == null ? null : i.getStringExtra(FriendsUi.EXTRA_LINK);
        if (text == null) return;
        i.removeExtra(FriendsUi.EXTRA_LINK);
        FriendsUi.open(this, text, null);
    }

    @Override
    protected void onPause() {
        Hangout.unwatch(refresh);
        Party.openChanged.remove(refresh);
        TogetherData.changed.remove(refresh);
        TogetherData.markSeen(this); // the inbox was looked at
        super.onPause();
    }
}
