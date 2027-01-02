package com.yosemite.arcade;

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
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The party screen (board "Party"): who is in (a tile each, with their camera picture, mic and ready state), the
 * chat with quick lines, the game up next with Start for everyone, and Pick a game (Good for N / Your recent /
 * Search). Party has the logic. Back leaves the screen, not the party: Play together brings you back to it.
 *
 * Camera pictures sit inside the member tiles (PartyCall.cards): on this screen the tile IS the person, so a
 * picture floating in the corner would show the same people twice and cover the header buttons.
 */
public class PartyActivity extends TvActivity {
    @Override protected boolean showsLibrary() { return true; } // (a refused sign-in takes it to Home: TvActivity.signInRefused)


    private static final float LEFT_X = 96, TILE_W = 302, TILE_H = 262, STAGE_H = 178, GAP = 16, TOP_Y = 200;
    private static final float RIGHT_X = 752, RIGHT_W = 1072;

    private LibraryUi ui;
    private int in;
    private FrameLayout root, page;
    private Map<View, String> ids = new HashMap<>();
    private boolean resumed;                  // in front: only then is the page built (onResume builds it anyway)
    private boolean askingMedia;              // Android's mic / camera question is up: not a leaving of this screen
    private final Runnable refresh = () -> { if (alive() && resumed) render(); };
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    /** The chat's lines on the page now, with what each says (the clock below keeps their times true). */
    private final Map<TextView, String[]> chatShown = new HashMap<>();
    private int pickTab = -1;                 // 0 suggested, 1 good for N, 2 your recent, 3 search; -1: not chosen yet
    private List<Library.Game> found;         // the last search (null: none yet)
    private String query = "";
    private HorizontalScrollView picks;
    private int picksScroll;
    private String cardsSent = "";

    /** The people tiles, for updates without building the page again (lower-case name, "@me" for this TV). */
    private static final class Tile {
        String name;
        boolean me, host;
        int seat;
        float x, y, w = TILE_W, stage = STAGE_H; // where it is, how wide, how tall its camera part (design px)
        View talkRing, halo;
        ImageView mic;
        TextView sub;
    }

    private final Map<String, Tile> tiles = new HashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Party.in()) {
            if (!Hangout.on()) { // nobody to have a party with until this TV is in the hangout
                Toasts.show(this, "Still connecting to the others on your server  ·  try again in a moment", Toasts.WARN, 3500);
                finish();
                return;
            }
            Party.create(this);
        }
        ui = new LibraryUi(this);
        in = ui.inset();
        if (Device.tv(this)) Ui.immersive(this); else Device.edges(getWindow()); // (in the hand the navigation bar stays)
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        setContentView(root);
        if (Device.touch(this)) { // upright the chat's bar rides on the keyboard itself: the window must not move
            getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            root.getViewTreeObserver().addOnGlobalLayoutListener(this::keyboardMoved);
        }
        // Good for N and Your recent: RomM queries that can take minutes, kept and asked once at a time
        Store.Server s = new Store(this).active();
        TogetherData.FRIENDS.want(s, base(), this::slowArrived);
        if (LibraryActivity.lastData() == null) TogetherData.RECENT.want(s, base(), this::slowArrived);
    }

    private void slowArrived() { if (alive()) fillPicks(false); }

    @Override
    public void finish() {
        if (Party.untouched()) Party.leave(); // only looked in: no party was meant, so none is left running
        super.finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (!Party.in() || ui == null) { finish(); return; }
        Party.changed.add(refresh);
        Hangout.watch(refresh);
        PartyCall.peopleChanged.add(people);
        Phones.onChange.add(refresh); // a phone joins or leaves: its seat tile
        render();
        askingMedia = false;
        // back from Home or a game (neither is a screen of ours that asks): now Android's notifications question.
        // On joining the flag is down, so nothing pops up over the party.
        boolean notifying = PartyService.leftPartyScreen;
        PartyService.afterPartyScreen(this);
        if (!notifying) mediaStart(); // (one of Android's questions at a time)
    }

    /**
     * A phone or tablet in a party that came from a game with the mic or camera on (a new party starts them off,
     * MediaStart): once for the whole party, its games included, the notice that they are on.
     */
    private void mediaStart() {
        if (!Device.touch(this)) return;
        boolean cam = new Store(this).sendCam() && LocalMedia.allowed(this, android.Manifest.permission.CAMERA);
        String t = MediaStart.notice(LocalMedia.micOn(this), cam, micButton != null || camButton != null ? MediaStart.BAR : MediaStart.TILE); // (upright the bar has Mic and Camera)
        if (t != null && MediaStart.first("party:" + Party.id)) Toasts.show(this, t, Toasts.INFO, 3500);
    }

    @Override
    protected void onPause() {
        resumed = false;
        main.removeCallbacks(chatTimes); // (the times are brought up to date when the page is drawn again)
        // still in the party and really leaving (not our own mic or camera question, not a rotation): the next
        // screen to come up asks for notifications, this one included when Home or a game comes first
        if (Party.in() && !askingMedia && !isChangingConfigurations()) PartyService.leftPartyScreen = true;
        if (ui != null) {
            Party.changed.remove(refresh);
            Hangout.unwatch(refresh);
            Phones.onChange.remove(refresh);
            PartyCall.peopleChanged.remove(people);
            PartyCall.cards(this, null); // the other screens show the pictures floating again
            cardsSent = "";
        }
        super.onPause();
    }

    @Override
    protected boolean keys(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BUTTON_Y || k == KeyEvent.KEYCODE_BUTTON_X) {
            if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0) {
                if (k == KeyEvent.KEYCODE_BUTTON_X) say();
                else if (LocalMedia.hasMic(this)) toggleMedia(false);
            }
            return true;
        }
        return super.keys(e);
    }

    // ---- the page ----------------------------------------------------------------------------------

    private void render() {
        if (!Party.in()) { finish(); return; }
        if (Look.narrow(this)) { renderNarrow(); return; }
        if (sayBar != null && sayBar.getParent() != null) { // upright no more: the typing bar goes, and its keyboard
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(sayField.getWindowToken(), 0);
            keyboard = 0;
        }
        mid = null;
        tilesX = LEFT_X;
        tilesY = TOP_Y;
        tileW = TILE_W;
        tileH = TILE_H;
        tileStage = STAGE_H;
        tilesPer = 2;
        compact = false;
        View had = getCurrentFocus();
        String hadTag = had == null ? null : ids.get(had);
        if (picks != null) picksScroll = picks.getScrollX();
        ids = new HashMap<>();
        tiles.clear();
        chatShown.clear();
        root.removeAllViews();
        page = new FrameLayout(this);
        page.setClipChildren(false);

        header();
        members();
        chat();
        upNext();
        pickRow();
        View inv = find(page, "invite"); // Up from the Up next button: the header above it, not the seat tiles beside
        if (inv != null) {
            if (inv.getId() == View.NO_ID) inv.setId(View.generateViewId());
            for (String k : new String[]{"start", "follow", "ready"}) {
                View b = find(page, k);
                if (b != null) b.setNextFocusUpId(inv.getId());
            }
        }

        boolean mic = LocalMedia.hasMic(this);
        String ok = Party.hosting ? "Put up next" : "Suggest it";
        if (mic) ui.mountHints(root, page, "OK", ok, "Y", "Mic on / off", "X", "Say something", "Back", Party.untouched() ? "Close" : "Close (you stay in)");
        else ui.mountHints(root, page, "OK", ok, "X", "Say something", "Back", Party.untouched() ? "Close" : "Close (you stay in)");

        View again = hadTag == null ? null : find(page, hadTag);
        View f = again;
        if (f == null) f = Party.game != null && !Party.inGame ? find(page, "follow") : firstPick;
        if (f == null) f = find(page, "start");
        if (f == null) f = find(page, "invite");
        if (f != null) f.requestFocus();
        if (picks != null) {
            final HorizontalScrollView hs = picks;
            final int x = picksScroll;
            hs.post(() -> hs.scrollTo(x, 0));
        }
        page.post(this::sendCards);
        chatClock();
    }

    // ---- upright on a phone --------------------------------------------------------------------------

    /** On a phone the party turns: upright it is the one screen laid out anew (renderNarrow). */
    @Override
    public boolean turns() { return true; }

    @Override
    String backTitle() { return Party.hosting ? "Your party" : Party.host + "’s party"; }

    /** The phone turned (or the window changed size upright): the page again for its form, cameras following. */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (ui == null || !resumed) return;
        if (newForm || Look.narrow(this)) render();
    }

    /** The bar along the bottom upright, in design px: the field, your mic and camera and Send (taller with the words under those). */
    private static final int BAR_N = 120;

    /** Upright, notices keep above the typing bar (Look.noticeBottom). */
    @Override
    int tabsHeight() { return sayBar != null && sayBar.getParent() != null ? barN : 0; }

    private LinearLayout sayBar;   // upright: typed chat along the bottom (kept over re-renders: what is typed stays)
    private EditText sayField;
    private LinearLayout micButton;
    private android.widget.ScrollView mid; // upright: Up next, Pick a game and the chat, under the people
    private int keyboard;          // upright: how high the keyboard stands (px; 0 when down)

    /**
     * Upright on a phone. A fixed top: the header (who hosts, the buttons wrapping) and the people's four tiles, two
     * to a line, with their camera pictures laid in (PartyCall.cards). Under it, scrolling: Up next with its button
     * across the width, Pick a game, and the whole chat with the quick lines. Along the bottom: a field to type in,
     * your mic and camera, and Send. While the keyboard is up the tiles go four to a smaller line and the bar rides on it.
     */
    private void renderNarrow() {
        View had = getCurrentFocus();
        String hadTag = had == null ? null : ids.get(had);
        if (picks != null) picksScroll = picks.getScrollX();
        final int midY = mid != null ? mid.getScrollY() : 0;
        final boolean atEnd = mid != null && mid.getChildCount() > 0 && midY + mid.getHeight() >= mid.getChildAt(0).getHeight() - ui.px(8);
        ids = new HashMap<>();
        tiles.clear();
        chatShown.clear();
        for (int i = root.getChildCount() - 1; i >= 0; i--) if (root.getChildAt(i) != sayBar) root.removeViewAt(i);
        page = new FrameLayout(this);
        page.setClipChildren(false);
        root.addView(page, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        float dw = Look.dw(this), k = Look.k(this);
        int e = ui.edge();

        // the fixed top: the header, then the people
        LinearLayout head = narrowHeader();
        int headW = ui.px(dw - 2 * e);
        head.measure(View.MeasureSpec.makeMeasureSpec(headW, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(headW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        hl.leftMargin = ui.px(e);
        hl.topMargin = ui.px(TOP_N);
        page.addView(head, hl);
        compact = keyboard > 0;
        float[] t = Device.partyTiles(dw, e, GAP, compact);
        tilesX = e;
        tilesY = TOP_N + head.getMeasuredHeight() / k + 20;
        tileW = t[0];
        tileH = t[1];
        tileStage = t[2];
        tilesPer = (int) t[3];
        members();
        int lines = (4 + tilesPer - 1) / tilesPer;
        float under = tilesY + lines * tileH + (lines - 1) * GAP + 16;

        // the scrolling middle
        mid = new android.widget.ScrollView(this);
        mid.setVerticalScrollBarEnabled(false);
        mid.setClipToPadding(false);
        mid.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS); // (the page doesn't clip its children: what is
        mid.setClipToOutline(true);                                      //  scrolled away must not draw over the people)
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(ui.px(e), ui.px(8), ui.px(e), ui.px(32));
        mid.addView(col);
        upNextNarrow(col);
        pickRowNarrow(col);
        chatNarrow(col);
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        ml.topMargin = ui.px(under);
        page.addView(mid, ml);

        // the bar along the bottom (made once: what is typed stays)
        sayBar();
        showMic();
        if (sayBar.getParent() == null) root.addView(sayBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(barN), Gravity.BOTTOM));
        placeBottom();

        if (had != sayField) { // (typing: the field keeps the keyboard)
            View again = hadTag == null ? null : find(page, hadTag);
            if (again != null) again.requestFocus();
        }
        if (picks != null) {
            final HorizontalScrollView hs = picks;
            final int x = picksScroll;
            hs.post(() -> hs.scrollTo(x, 0));
        }
        final android.widget.ScrollView m = mid;
        m.post(() -> { if (atEnd) m.fullScroll(View.FOCUS_DOWN); else m.scrollTo(0, midY); }); // reading the chat's end: stays there
        page.post(this::sendCards);
        chatClock();
        backBar(); // (the host changed: the name on it)
    }

    /** Upright, the header starts this far under the Back bar (design px). */
    private static final int TOP_N = 8;

    /** The bar and the middle sit above the keyboard. */
    private void placeBottom() {
        if (sayBar == null || mid == null) return;
        FrameLayout.LayoutParams bl = (FrameLayout.LayoutParams) sayBar.getLayoutParams();
        if (bl != null && bl.bottomMargin != keyboard) { bl.bottomMargin = keyboard; sayBar.setLayoutParams(bl); }
        FrameLayout.LayoutParams ml = (FrameLayout.LayoutParams) mid.getLayoutParams();
        int b = ui.px(barN) + keyboard;
        if (ml != null && ml.bottomMargin != b) { ml.bottomMargin = b; mid.setLayoutParams(ml); }
    }

    /**
     * Upright: the keyboard came up or went down (the window doesn't move for it: SOFT_INPUT_ADJUST_NOTHING). The bar
     * rides on it; when it comes up or goes down the people's tiles change size, so the page is laid out again.
     */
    private void keyboardMoved() {
        if (!resumed || !alive() || !Look.narrow(this) || sayBar == null || sayBar.getParent() == null) return;
        int k = Device.keyboardHeight(root);
        if (k == keyboard) return;
        boolean change = (k > 0) != (keyboard > 0);
        keyboard = k;
        if (change) root.post(this::render); else placeBottom();
    }

    /** The header upright: eyebrow, the party's name, who may do what (two lines at most), the buttons wrapping. */
    private LinearLayout narrowHeader() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.addView(ui.eyebrow(eyebrowLine()));
        // (the party's name is on the Back bar above)
        boolean on = Hangout.on();
        TextView sub = ui.text(on ? rolesLine() : RECONNECTING, 22, on ? Look.MUTED : Look.AMBER, 400);
        sub.setMaxLines(2);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(8);
        head.addView(sub, sl);
        FlowRow btns = new FlowRow(this, ui.px(12) - 2 * in, ui.px(10) - 2 * in);
        for (View b : headerButtons()) btns.addView(b);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.setMargins(-in, ui.px(14) - in, -in, -in);
        head.addView(btns, bl);
        return head;
    }

    /**
     * Up next's card, wide or upright: its face, and the cover blurred behind (clipped to the corners), decoded for
     * about w x h design px.
     */
    private FrameLayout nextCard(String cover, float w, float h) {
        FrameLayout card = new FrameLayout(this);
        card.setClipChildren(false);
        card.setBackground(TogetherUi.cardFace(ui, 24));
        FrameLayout clip = new FrameLayout(this);
        clip.setClipToOutline(true);
        clip.setOutlineProvider(ui.outline(24));
        card.addView(clip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (!cover.isEmpty()) {
            ImageView bg = TogetherUi.backdrop(ui, .3f);
            clip.addView(bg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            Library.picture(this, bg, cover, ui.px(w) / 3, ui.px(h) / 3);
        }
        return card;
    }

    /** Up next upright: across the width, the box art beside the words, the button across the card under them. */
    private void upNextNarrow(LinearLayout into) {
        final JSONObject g = Party.game != null ? Party.game : Party.next;
        final boolean running = Party.game != null;
        int romId = g == null ? 0 : g.optInt("rom_id");
        Library.Game known = TogetherData.game(romId);
        String cover = nextCover(g, romId, known);
        FrameLayout card = nextCard(cover, Look.dw(this), 400);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(ui.px(22), ui.px(22), ui.px(22), ui.px(22));
        LinearLayout top = new LinearLayout(this);
        top.addView(nextArt(g, cover, 150, 210), new LinearLayout.LayoutParams(ui.px(150), ui.px(210)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView ebv = ui.eyebrow(nextEyebrow(g, running));
        if (running) ebv.setTextColor(Look.GREEN);
        tx.addView(ebv, padded(0));
        TextView title = ui.text(nextName(g), 34, Look.TEXT, 800);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(title, padded(8));
        TextView lv = ui.text(nextLine(g, romId, known), 19, Look.SOFT, 400);
        lv.setMaxLines(5);
        lv.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(lv, padded(8));
        LinearLayout.LayoutParams txl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        txl.leftMargin = ui.px(20);
        top.addView(tx, txl);
        body.addView(top);
        if (g != null) body.addView(seats(romId), padded(16));
        LinearLayout go = goRow(running);
        if (go.getChildCount() > 0) { // one under another: the button across the card, its note under it
            go.setOrientation(LinearLayout.VERTICAL);
            go.setGravity(Gravity.START);
            for (int i = 0; i < go.getChildCount(); i++) {
                View v = go.getChildAt(i);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, v.getLayoutParams().height);
                if (v instanceof TextView && v.isFocusable()) ((TextView) v).setGravity(Gravity.CENTER);
                else lp.setMargins(in, i > 0 ? ui.px(10) : in, in, in);
                v.setLayoutParams(lp);
            }
            LinearLayout.LayoutParams gl = padded(18);
            gl.setMargins(-in, ui.px(18) - in, -in, -in);
            body.addView(go, gl);
        }
        String url = Phones.start(this); // the phone code, always here: someone whose phone lost its page scans again
        if (url != null) body.addView(phoneCodeBox(url), padded(18));
        card.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        into.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Pick a game upright: the title, the tabs (sliding sideways), the hint, then the covers in a sideways row. */
    private void pickRowNarrow(LinearLayout into) {
        int e = ui.px(ui.edge());
        TextView t = ui.text("Pick a game", 28, Look.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(36);
        into.addView(t, tl);
        HorizontalScrollView tabs = new HorizontalScrollView(this);
        tabs.setHorizontalScrollBarEnabled(false);
        tabs.setFadingEdgeLength(0);
        tabs.setClipToPadding(false);
        tabs.setPadding(e - in, 0, e - in, 0);
        tabs.addView(pickTabs());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.setMargins(-e, ui.px(12), -e, 0);
        into.addView(tabs, sl);
        TextView hint = pickHint();
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(8);
        into.addView(hint, hl);
        picks = newPicks(e, e);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pl.setMargins(-e, 0, -e, 0);
        into.addView(picks, pl);
        fillPicks(false);
    }

    /** The chat's line before anyone said something. */
    private TextView noChatYet() { return ui.text("Nothing said yet. Say hi!", 18, Look.DIM, 400); }

    /** The chat upright: every line (they wrap), then the quick lines sliding sideways. Typing is in the bar below. */
    private void chatNarrow(LinearLayout into) {
        int e = ui.px(ui.edge());
        TextView t = ui.text("Chat", 28, Look.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(28);
        into.addView(t, tl);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(TogetherUi.cardFace(ui, 22));
        box.setPadding(ui.px(20), ui.px(18), ui.px(20), ui.px(18));
        List<String[]> all = Party.chat;
        if (all.isEmpty()) box.addView(noChatYet());
        long now = System.currentTimeMillis();
        for (String[] c : all) {
            TextView l = ui.text("", 18, Look.TEXT, 400);
            l.setText(chatLine(c, now));
            chatShown.put(l, c);
            Look.lineHeight(l, 1.3f);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (box.getChildCount() > 0) ll.topMargin = ui.px(10);
            box.addView(l, ll);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = ui.px(14);
        into.addView(box, bl);
        HorizontalScrollView qs = new HorizontalScrollView(this);
        qs.setHorizontalScrollBarEnabled(false);
        qs.setFadingEdgeLength(0);
        qs.setClipToPadding(false);
        qs.setPadding(e - in, 0, e - in, 0);
        qs.addView(quickLines());
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ql.setMargins(-e, ui.px(14) - in, -e, 0);
        into.addView(qs, ql);
    }

    /** The bar along the bottom upright: "Say something" to type in, your mic and camera (round, their words under them), and Send. Made once. */
    private void sayBar() {
        if (sayBar != null) return;
        int e = ui.px(ui.edge());
        sayBar = new LinearLayout(this);
        sayBar.setGravity(Gravity.CENTER_VERTICAL);
        sayBar.setPadding(e - in, Math.max(1, ui.px(1)), e - in, 0);
        android.graphics.drawable.GradientDrawable line = new android.graphics.drawable.GradientDrawable();
        line.setColor(Look.HBAR_LINE);
        android.graphics.drawable.GradientDrawable body = new android.graphics.drawable.GradientDrawable();
        body.setColor(Look.PAGE);
        android.graphics.drawable.LayerDrawable bg = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{line, body});
        bg.setLayerInset(1, 0, Math.max(1, ui.px(1)), 0, 0);
        sayBar.setBackground(bg);
        sayBar.setClickable(true); // a tap between its parts doesn't reach the page under it
        sayField = Ui.input(this, "Say something", "");
        sayField.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        sayField.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        sayField.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(ChatLog.MAX_CHARS)}); // as the chat screen's
        sayField.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(Look.BODY_N));
        sayField.setTypeface(Look.font(400));
        sayField.setBackgroundTintList(null);
        sayField.setBackground(Look.control(this, ui.round(Look.RAISED, 40), 40));
        sayField.setPadding(in + ui.px(24), 0, in + ui.px(24), 0);
        sayField.setGravity(Gravity.CENTER_VERTICAL);
        Look.noShadow(sayField);
        sayField.setOnEditorActionListener((v, action, ev) -> { sendTyped(); return true; });
        sayBar.addView(sayField, new LinearLayout.LayoutParams(0, ui.px(Look.TAP_N) + 2 * in, 1));
        boolean words = false; // the round buttons' words go under them: the field and Send sit level with the buttons
        if (LocalMedia.hasMic(this)) {
            micButton = roundButton(() -> toggleMedia(false));
            micWord = (TextView) micButton.getChildAt(1);
            words = true;
        }
        if (LocalMedia.hasCamera(this)) {
            camButton = roundButton(() -> toggleMedia(true));
            camWord = (TextView) camButton.getChildAt(1);
            words = true;
        }
        barN = words ? BAR_WORDS_N : BAR_N;
        if (words) ((LinearLayout.LayoutParams) sayField.getLayoutParams()).bottomMargin = ui.px(WORDS_N);
        if (micButton != null) sayBar.addView(micButton);
        if (camButton != null) sayBar.addView(camButton);
        TextView send = ui.button(LibraryUi.PRIMARY, "Send", null, LibraryUi.S_64, this::sendTyped);
        LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) send.getLayoutParams();
        sl.leftMargin = ui.px(10) - 2 * in;
        if (words) sl.bottomMargin = ui.px(WORDS_N);
        sayBar.addView(send, sl);
    }

    /** The bar's height with words under its round buttons, and the room the words take (design px). */
    private static final int BAR_WORDS_N = 160, WORDS_N = 34;
    private int barN = BAR_N;
    private LinearLayout camButton;
    private TextView micWord, camWord;

    /** A round button on the bar (your mic, your camera): the button, and its word under it ("Mic off"). */
    private LinearLayout roundButton(Runnable click) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout b = new FrameLayout(this);
        b.addView(new ImageView(this), new FrameLayout.LayoutParams(ui.px(36), ui.px(36), Gravity.CENTER));
        Look.noShadow(b);
        ui.clickable(b, click);
        col.addView(b, new LinearLayout.LayoutParams(ui.px(Look.TAP_N) + 2 * in, ui.px(Look.TAP_N) + 2 * in));
        TextView w = ui.text("", 17, Look.MUTED, 500);
        w.setSingleLine(true);
        w.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        w.setPadding(ui.px(4), ui.px(4), ui.px(4), 0);
        // (up into the button's focus-ring room: the words take WORDS_N under the button as it shows)
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(WORDS_N) + in);
        wl.topMargin = -in;
        col.addView(w, wl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = ui.px(10) - 2 * in;
        col.setLayoutParams(cl);
        return col;
    }

    /** Your mic and camera on the bar: green while the party hears / sees you, the card's colour while off. */
    private void showMic() {
        if (micButton != null) showRound(micButton, micWord, LocalMedia.micOn(this), Icons.I.MIC, Icons.I.MIC_OFF, "Mic");
        if (camButton != null) {
            boolean on = new Store(this).sendCam() && LocalMedia.allowed(this, android.Manifest.permission.CAMERA);
            showRound(camButton, camWord, on, Icons.I.CAMERA, Icons.I.CAMERA_OFF, "Camera");
        }
    }

    private void showRound(LinearLayout col, TextView word, boolean on, Icons.Icon onIcon, Icons.Icon offIcon, String what) {
        FrameLayout b = (FrameLayout) col.getChildAt(0);
        ((ImageView) b.getChildAt(0)).setImageDrawable(Icons.draw(on ? onIcon : offIcon, on ? Look.GREEN_TEXT : Look.TEXT, ui.px(36)));
        GradientDrawable face = ui.round(on ? Look.GREEN : Look.CARD, LibraryUi.PILL);
        if (!on) face.setStroke(Math.max(1, ui.px(2)), Look.KEY);
        b.setBackground(Look.control(this, face, LibraryUi.PILL));
        // (a background swapped on a shown view fades in from nothing and that fade never runs: show it at once)
        b.getBackground().jumpToCurrentState();
        String s = what + (on ? " on" : " off");
        b.setContentDescription(s);
        word.setText(s);
        word.setTextColor(on ? Look.GREEN : Look.MUTED);
    }

    /** Sends what is typed to the party's chat (the field empties; the keyboard stays for the next line). */
    private void sendTyped() {
        if (sayField == null) return;
        String text = sayField.getText().toString().trim();
        if (text.isEmpty()) return;
        if (Party.say(text)) sayField.setText(""); // (not sent between connections: the words stay to send again)
    }

    /** The header's eyebrow, wide and upright: how many are here, and who may come in. */
    private static String eyebrowLine() {
        int n = Party.members.size();
        return "Party  ·  " + (n <= 4 ? n + " of 4 here" : n + " here") + (Party.open ? "  ·  open" : "  ·  invite only");
    }

    /** Who may do what, wide and upright: the host picks the game, starts it for everyone and can end the party; everyone suggests. */
    private static String rolesLine() {
        return Party.hosting ? "You’re the host: you pick the game and start it for everyone. Anyone can suggest one."
                : Party.host + " is the host: picks the game and starts it for everyone. You can suggest one.";
    }

    /** Under the header while the hangout is down, in place of rolesLine. */
    private static final String RECONNECTING = "Reconnecting to the other Yosemite Arcade devices…";

    private void header() {
        TogetherUi.put(ui, page, ui.eyebrow(eyebrowLine()), LEFT_X, 52, 0, 0, false);
        TextView h1 = ui.text(Party.hosting ? "Your party" : Party.host + "’s party", 56, Look.TEXT, 700);
        h1.setSingleLine(true);
        h1.setEllipsize(TextUtils.TruncateAt.END);
        TogetherUi.put(ui, page, h1, LEFT_X, 76, 1000, 0, false);
        boolean on = Hangout.on();
        TextView sub = ui.text(on ? rolesLine() : RECONNECTING, 21, on ? Look.MUTED : Look.AMBER, 400);
        TogetherUi.put(ui, page, sub, LEFT_X, 150, 1100, 0, false);

        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        btns.setClipChildren(false);
        for (View b : headerButtons()) addGap(btns, b, 14);
        View first = btns.getChildAt(0), last = btns.getChildAt(btns.getChildCount() - 1); // Left / Right stay in the header
        if (first.getId() == View.NO_ID) first.setId(View.generateViewId());
        if (last.getId() == View.NO_ID) last.setId(View.generateViewId());
        first.setNextFocusLeftId(first.getId());
        last.setNextFocusRightId(last.getId());
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        bl.topMargin = ui.px(118) - in;
        bl.rightMargin = ui.px(96) - in;
        page.addView(btns, bl);
    }

    /** The header's buttons: the host's Open / Invite only, Invite, and End party / Leave party. */
    private List<View> headerButtons() {
        List<View> btns = new ArrayList<>();
        if (Party.hosting) {
            final boolean open = Party.open;
            TextView o = ui.button(LibraryUi.SECONDARY, open ? "Party: Open" : "Party: Invite only", open ? Icons.I.PEOPLE : Icons.I.LOCK,
                    LibraryUi.S_56, () -> { Party.setOpen(!Party.open); render(); });
            ids.put(o, "open");
            btns.add(o);
        }
        // the board's accent chip: flat purple, 20/700 (Start for everyone stays the one big call to action)
        TextView inv = ui.button(LibraryUi.SECONDARY, "Invite", Icons.I.PLUS, LibraryUi.S_56, () -> pickInvite(this));
        inv.setTextColor(Look.WHITE);
        inv.setCompoundDrawables(Icons.draw(Icons.I.PLUS, Look.WHITE, ui.px(20)), null, null, null);
        inv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(20));
        inv.setPadding(ui.px(22) + in, 0, ui.px(22) + in, 0);
        inv.setBackground(Look.control(this, ui.round(Look.ACCENT, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(inv);
        ids.put(inv, "invite");
        btns.add(inv);
        TextView leave = ui.button(LibraryUi.SECONDARY, Party.hosting ? "End party" : "Leave party", null, LibraryUi.S_56, () ->
                Dlg.confirm(this, Party.hosting ? "End the party for everyone?" : "Leave the party?",
                        Party.hosting ? "Everyone goes back to their own screens." : "You can be invited again.",
                        "Stay", Party.hosting ? "End the party" : "Leave the party", Party.hosting, () -> { Party.leave(); finish(); }));
        ids.put(leave, "leave");
        btns.add(leave);
        return btns;
    }

    private void addGap(LinearLayout row, View v, float gap) {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
        if (row.getChildCount() > 0) lp.leftMargin = ui.px(gap) - 2 * in;
        row.addView(v, lp);
    }

    // ---- people --------------------------------------------------------------------------------------

    private void members() {
        String me = Hangout.me();
        List<String> all = new ArrayList<>(Party.members);
        int shown = all.size() > 4 ? 3 : all.size();
        // phones that are controllers on this TV sit in the free tiles (they play on this TV's stream)
        // (this TV's first, then the others'); with no tile free they are named on their person's tile instead
        List<String[]> phones = new ArrayList<>(); // {phone's name, whose TV}
        for (String n : Party.phonesOf(me)) phones.add(new String[]{n, me});
        for (String m : all) if (!m.equalsIgnoreCase(me)) for (String n : Party.phonesOf(m)) phones.add(new String[]{n, m});
        int free = all.size() > 4 ? 0 : 4 - all.size();
        noTile.clear();
        for (int i = free; i < phones.size(); i++) {
            String k = phones.get(i)[1].toLowerCase(java.util.Locale.ROOT);
            noTile.put(k, (noTile.containsKey(k) ? noTile.get(k) + ", " : "") + phones.get(i)[0]);
        }
        for (int i = 0; i < 4; i++) {
            float x = tilesX + (i % tilesPer) * (tileW + GAP), y = tilesY + (i / tilesPer) * (tileH + GAP);
            View v;
            if (i < shown) {
                String m = all.get(i);
                v = member(m, i, m.equalsIgnoreCase(Party.host), m.equalsIgnoreCase(me), x, y);
            } else if (i == 3 && all.size() > 4) {
                v = more(all.subList(3, all.size()));
            } else if (all.size() <= 4 && i - shown < phones.size()) {
                v = phoneSeat(phones.get(i - shown)[0], phones.get(i - shown)[1], i);
            } else {
                v = emptyPlace(i + 1);
            }
            TogetherUi.put(ui, page, v, x, y, tileW, tileH, true);
        }
    }

    /**
     * Where the people tiles go and their size, in design px: the board's (two by two at the left) and, upright on a
     * phone, the page's share (Device.partyTiles); compact: four small ones on a line while the keyboard is up (the
     * name only under the picture).
     */
    private float tilesX = LEFT_X, tilesY = TOP_Y, tileW = TILE_W, tileH = TILE_H, tileStage = STAGE_H;
    private int tilesPer = 2;
    private boolean compact;

    /** The seat colours as text colours (P1 lavender, P2 blue, P3 green, P4 amber): names in the chat. */
    private static int seatText(int seat) { // (read each time: the accent may have been changed in Settings)
        switch (seat % 4) { case 0: return Look.LAVENDER; case 1: return Look.BLUE; case 2: return Look.GREEN; default: return Look.AMBER; }
    }

    private int seatOf(String name) {
        for (int i = 0; i < Party.members.size(); i++) if (Party.members.get(i).equalsIgnoreCase(name)) return i;
        return -1;
    }

    // ---- a tile's stage, a person's and a phone's alike --------------------------------------------------------

    /** The top of a tile: its seat colour glowing up from under the middle. */
    private FrameLayout stage(int color) {
        FrameLayout stage = new FrameLayout(this);
        GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{(color & 0x00FFFFFF) | 0x55000000, Look.CARD});
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientRadius(ui.px(200));
        glow.setGradientCenter(.5f, .55f);
        stage.setBackground(glow);
        return stage;
    }

    /** The big initial's size (compact: smaller, while typing upright). */
    private float avatarSize() { return compact ? 56 : 96; }

    /** The big initial in the middle of a stage. */
    private void avatarIn(FrameLayout stage, String name, int color) {
        float av = avatarSize();
        TextView big = compact ? ui.avatar(name, color, 56, 24, 0) : ui.avatar(name, color, 96, 40, 0);
        stage.addView(big, new FrameLayout.LayoutParams(ui.px(av), ui.px(av), Gravity.CENTER));
    }

    /** The small icon in a stage's top corner, margin in from its edges: an 18 icon in a 36 box. */
    private ImageView cornerIcon(FrameLayout stage, int margin) {
        ImageView icon = new ImageView(this);
        int p = (ui.px(36) - ui.px(18)) / 2; // icons have no size of their own: the padding sets it
        icon.setPadding(p, p, p, p);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ui.px(36), ui.px(36), Gravity.TOP | Gravity.END);
        l.topMargin = ui.px(margin);
        l.rightMargin = ui.px(margin);
        stage.addView(icon, l);
        return icon;
    }

    private View member(final String name, int seat, boolean host, final boolean me, float x, float y) {
        int color = Look.SEATS[seat % 4];
        TogetherUi.Card c = TogetherUi.card(ui, tileW, tileH, 22, TogetherUi.cardFace(ui, 22), () -> memberMenu(name, me));
        c.outer.setOnLongClickListener(v -> { memberMenu(name, me); return true; });
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        FrameLayout stage = stage(color);
        Tile t = new Tile();
        t.name = name;
        t.me = me;
        t.host = host;
        t.seat = seat;
        t.x = x;
        t.y = y;
        t.w = tileW;
        t.stage = tileStage;
        // talking: two soft green rings around the big initial
        float av = avatarSize();
        FrameLayout halo = new FrameLayout(this);
        View halo2 = new View(this);
        halo2.setBackground(Look.oval(0x263DDC97));
        halo.addView(halo2, new FrameLayout.LayoutParams(ui.px(av + 24), ui.px(av + 24), Gravity.CENTER));
        View halo1 = new View(this);
        halo1.setBackground(Look.oval(0x593DDC97));
        halo.addView(halo1, new FrameLayout.LayoutParams(ui.px(av + 12), ui.px(av + 12), Gravity.CENTER));
        stage.addView(halo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        t.halo = halo;
        avatarIn(stage, name, color);
        t.mic = cornerIcon(stage, compact ? 6 : 12);
        col.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(tileStage)));

        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(ui.px(compact ? 10 : 18), 0, ui.px(compact ? 8 : 16), 0);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(TogetherUi.one(ui, name, 22, Look.TEXT, 700));
        TextView sub = TogetherUi.one(ui, "", 15, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(3);
        names.addView(sub, sl);
        if (compact) sub.setVisibility(View.GONE); // (the name only: no room for more)
        t.sub = sub;
        // the room beside the chip is known, or changed (a Ready chip came or went): lay the words out for it
        // (the column's width: the line itself is only as wide as its last words)
        names.addOnLayoutChangeListener((v, l, tp, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) v.post(() -> { if (alive()) showTile(t); });
        });
        foot.addView(names, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView pill = compact ? null : readyPill(name, host);
        if (pill != null) {
            LinearLayout.LayoutParams pl = (LinearLayout.LayoutParams) pill.getLayoutParams();
            pl.leftMargin = ui.px(10);
            foot.addView(pill, pl);
        }
        col.addView(foot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View ring = new View(this);
        GradientDrawable rd = new GradientDrawable();
        rd.setColor(0);
        rd.setCornerRadius(ui.px(22));
        rd.setStroke(ui.px(4), Look.GREEN);
        ring.setBackground(rd);
        c.inner.addView(ring, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        t.talkRing = ring;

        tiles.put(me ? "@me" : name.toLowerCase(java.util.Locale.ROOT), t);
        showTile(t);
        ui.lift(c.outer, 1f); // no growing: the camera picture over it stays lined up
        ids.put(c.outer, "m" + name);
        return c.outer;
    }

    /** "Ready" (green) / "Not ready" (amber) before the game; nothing while it runs. */
    private TextView readyPill(String name, boolean host) {
        if (Party.game != null) return null;
        boolean r = host ? Party.next != null : Party.isReady(name);
        if (host && Party.next == null) return null;
        TextView p = TogetherUi.pill(ui, r ? "Ready" : "Not ready", r ? Look.GREEN_BG : Look.AMBER_BG, r ? Look.GREEN : Look.AMBER, 36, 16, false);
        p.setPadding(ui.px(14), 0, ui.px(14), 0);
        return p;
    }

    private PartyCall.Person person(Tile t) {
        return PartyCall.people.get(t.me ? "@me" : t.name.toLowerCase(java.util.Locale.ROOT));
    }

    /** Talking, mic and the line under the name, from the call. */
    private void showTile(Tile t) {
        PartyCall.Person p = person(t);
        boolean mic = t.me ? LocalMedia.micOn(this) : p != null && p.mic;
        boolean cam = p != null && p.cam;
        boolean talk = p != null && p.talk && !PartyCall.isMuted(t.name);
        boolean muted = !t.me && PartyCall.isMuted(t.name);
        t.talkRing.setVisibility(talk ? View.VISIBLE : View.GONE);
        t.halo.setVisibility(talk && !cam ? View.VISIBLE : View.GONE);
        t.mic.setBackground(Look.oval(mic && !muted ? Look.GREEN : 0x990C0A10));
        t.mic.setImageDrawable(Icons.draw(muted ? Icons.I.MUTE : Icons.I.MIC, mic && !muted ? Look.GREEN_TEXT : Look.MUTED, ui.px(18)));
        List<String> bits = new ArrayList<>();
        bits.add(t.host ? "Host" : "Member");
        if (t.me) bits.add(Device.here(this));
        // the call to them never connected (two networks with no relay between them): said here, or they would
        // look like a member with the mic off while nobody hears anybody (review 2026-12-24, 38). It stands in
        // for their mic and camera words (nothing of those arrives here) and may take a second line: beside a
        // "Not ready" chip one line cut it to "Voice can't…" on a TV and on a phone (seen 2026-12-25)
        boolean stuck = !t.me && p != null && p.stuck;
        t.sub.setSingleLine(!stuck);
        t.sub.setMaxLines(stuck ? 2 : 1);
        if (stuck) bits.add("Voice can't connect");
        else if (muted) bits.add("Muted for you");
        else if (talk) bits.add("Talking");
        else if (cam) bits.add("Camera on");
        else if (mic) bits.add("Mic on");
        // their call goes through the hangout (voice only): no picture of theirs can come, and yours doesn't reach
        // them. Said on their tile, and on yours while your camera is on, or a black tile looks like a fault
        boolean voiceOnly = !t.me && p != null && p.relay && !stuck;
        String unseen = t.me && cam ? PartyCall.unseenBy(PartyCall.people) : null;
        if (voiceOnly) bits.add("Voice only");
        if (unseen != null) bits.add(unseen);
        boolean two = stuck || voiceOnly || unseen != null;
        if (two) { t.sub.setSingleLine(false); t.sub.setMaxLines(2); }
        if (Party.game != null && t.name.equalsIgnoreCase(Party.host)) bits.add("playing");
        String withPhones = noTile.get(t.name.toLowerCase(java.util.Locale.ROOT));
        if (withPhones != null) bits.add("+ " + withPhones + " on a phone");
        // the camera switch lives in your tile's menu (Y is the mic): say so where you look for it
        // (upright the bar's Camera button says it)
        if (t.me && !cam && !talk && LocalMedia.hasCamera(this) && !Look.narrow(this)) bits.add(Device.say(this, "OK: camera", "Tap your tile: camera"));
        // two lines break between the parts, never inside one; before the first layout the width isn't known:
        // the tile's layout listener comes back here
        View col = (View) t.sub.getParent();
        int room = col == null ? 0 : col.getWidth() - col.getPaddingLeft() - col.getPaddingRight();
        t.sub.setText(two && room > 0 ? PartyCall.tileLines(bits, 2, s -> t.sub.getPaint().measureText(s) <= room)
                : TextUtils.join(PartyCall.TILE_DOT, bits));
    }

    private final Runnable people = () -> {
        if (!alive()) return;
        for (Tile t : tiles.values()) showTile(t);
        sendCards();
    };

    /** The camera pictures go into the tiles' top part (only resent when something they show changed). */
    private void sendCards() {
        if (!resumed || !alive()) return; // (PartyCall keeps the screen it lays into: only the one in front)
        JSONObject l = new JSONObject();
        try {
            for (Map.Entry<String, Tile> e : tiles.entrySet()) {
                Tile t = e.getValue();
                PartyCall.Person p = person(t);
                boolean mic = t.me ? LocalMedia.micOn(this) : p != null && p.mic;
                l.put(e.getKey(), new JSONObject().put("x", Math.round(t.x)).put("y", Math.round(t.y)).put("w", Math.round(t.w))
                        .put("h", Math.round(t.stage)).put("c", TogetherUi.hex(Look.SEATS[t.seat % 4]))
                        .put("i", TogetherUi.initial(t.name)).put("m", mic));
            }
        } catch (Exception ignored) { }
        String s = l.toString();
        if (s.equals(cardsSent)) return;
        cardsSent = s;
        PartyCall.cards(this, l);
    }

    /** OK on a tile: your own mic, camera and ready; someone else: a message, mute them for you. */
    private void memberMenu(final String name, boolean me) {
        List<String> items = new ArrayList<>();
        List<Icons.Icon> icons = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (me) {
            Store st = new Store(this);
            if (LocalMedia.hasMic(this)) {
                boolean m = LocalMedia.micOn(this);
                items.add(m ? "Turn your mic off" : "Turn your mic on");
                icons.add(m ? Icons.I.MUTE : Icons.I.MIC);
                acts.add(() -> toggleMedia(false));
            }
            if (LocalMedia.hasCamera(this)) {
                boolean c = st.sendCam() && LocalMedia.allowed(this, android.Manifest.permission.CAMERA);
                items.add(c ? "Turn your camera off" : "Turn your camera on");
                icons.add(Icons.I.CAMERA);
                acts.add(() -> toggleMedia(true));
            }
            if (!Party.hosting && Party.game == null) {
                final boolean r = Party.isReady(Hangout.me());
                items.add(r ? "Not ready after all" : "I’m ready");
                icons.add(Icons.I.PLAY);
                acts.add(() -> Party.setReady(!r));
            }
            if (items.isEmpty()) {
                Toasts.show(this, Device.hereCap(this) + " has no mic or camera. Phones and TVs with one show their picture here.", Toasts.INFO, 3500);
                return;
            }
        } else {
            items.add("Send " + name + " a message");
            icons.add(Icons.I.CHAT);
            acts.add(() -> write(name));
            final boolean muted = PartyCall.isMuted(name);
            items.add(muted ? "Hear " + name + " again" : "Mute " + name + " for you");
            icons.add(muted ? Icons.I.MIC : Icons.I.MUTE);
            acts.add(() -> { PartyCall.mute(name, !muted); people.run(); });
        }
        Ui.dialog(this, me ? "You" : name).setItems(items.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> acts.get(w).run()).show();
    }

    /** Phone players with no tile of their own: lower-case name of their TV's person -> "Sam, Ana". */
    private final java.util.Map<String, String> noTile = new java.util.HashMap<>();

    /** A phone that is a controller on a TV in the party: a tile of its own, in the look of a person's tile. OK on
     *  one of this TV's opens Players & controllers, where its seat can be changed. */
    private View phoneSeat(String name, final String whose, int seat) {
        int color = Look.SEATS[seat % 4];
        final boolean here = whose.equalsIgnoreCase(Hangout.me());
        TogetherUi.Card c = TogetherUi.card(ui, tileW, tileH, 22, TogetherUi.cardFace(ui, 22), () -> {
            if (here) startActivity(SettingsActivity.players(this));
            else memberMenu(whose, false); // someone else's phone: its TV's person is who you can reach
        });
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout stage = stage(color);
        avatarIn(stage, name, color);
        cornerIcon(stage, 12).setImageDrawable(Icons.draw(Icons.I.PHONE, Look.MUTED, ui.px(18)));
        col.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(tileStage)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setGravity(Gravity.CENTER_VERTICAL);
        names.setPadding(ui.px(18), 0, ui.px(16), 0);
        names.addView(TogetherUi.one(ui, name, 22, Look.TEXT, 700));
        TextView sub = TogetherUi.one(ui, here ? "Phone controller  ·  plays on " + Device.here(this) : (Device.tv(this) ? "Phone controller  ·  on " + whose + "’s TV" : "Phone controller  ·  with " + whose), 15, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(3);
        names.addView(sub, sl);
        if (compact) {
            sub.setVisibility(View.GONE);
            names.setPadding(ui.px(10), 0, ui.px(8), 0);
        }
        col.addView(names, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.lift(c.outer, 1f);
        ids.put(c.outer, "ph" + whose + "/" + name);
        return c.outer;
    }

    /**
     * A free place in the party (tile n of four). Worded without a number: a party place is not a player number,
     * and "Seat 3" next to the game's "P2 free" chips read as one.
     */
    private View emptyPlace(int n) {
        GradientDrawable face = new GradientDrawable();
        face.setColor(0);
        face.setCornerRadius(ui.px(22));
        face.setStroke(ui.px(2), Look.KEY);
        TogetherUi.Card c = TogetherUi.card(ui, tileW, tileH, 22, face, () -> pickInvite(this));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(ui.px(24), 0, ui.px(24), 0);
        ImageView plus = new ImageView(this);
        plus.setImageDrawable(Icons.draw(Icons.I.PLUS, Look.LAVENDER, ui.px(34)));
        int pp = (ui.px(72) - ui.px(34)) / 2;
        plus.setPadding(pp, pp, pp, pp);
        plus.setBackground(Look.oval(Look.CARD));
        col.addView(plus, new LinearLayout.LayoutParams(ui.px(72), ui.px(72)));
        if (compact) { // while typing upright: the plus alone
            c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ui.lift(c.outer, 1f);
            ids.put(c.outer, "place" + n);
            return c.outer;
        }
        TextView t = ui.text("Room for one more", 22, Look.LAVENDER, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(12);
        col.addView(t, tl);
        TextView s = ui.text("Invite someone who has Yosemite Arcade open", 16, Look.MUTED, 400);
        s.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(6);
        col.addView(s, sl);
        c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.lift(c.outer, 1f);
        ids.put(c.outer, "place" + n);
        return c.outer;
    }

    /** More than four in the party: the rest in one tile (a list to message them). */
    private View more(final List<String> rest) {
        final List<String> names = new ArrayList<>(rest);
        TogetherUi.Card c = TogetherUi.card(ui, tileW, tileH, 22, TogetherUi.cardFace(ui, 22), () ->
                Ui.dialog(this, "Also in the party").setItems(names.toArray(new String[0]), (d, w) ->
                        write(names.get(w))).show());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        LinearLayout faces = new LinearLayout(this);
        for (int i = 0; i < names.size() && i < 4; i++) {
            TextView av = ui.avatar(names.get(i), Look.face(names.get(i)), 56, 24, 3, Look.CARD);
            LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) av.getLayoutParams();
            if (i > 0) al.leftMargin = -ui.px(14);
            faces.addView(av, al);
        }
        if (!compact) col.addView(faces); // (while typing upright: the count alone)
        TextView t = ui.text("+" + names.size() + " more", 24, Look.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        if (!compact) tl.topMargin = ui.px(14);
        col.addView(t, tl);
        TextView s = TogetherUi.one(ui, TextUtils.join(", ", names), 16, Look.MUTED, 400);
        s.setPadding(ui.px(20), 0, ui.px(20), 0);
        if (!compact) col.addView(s, LibraryUi.wrap());
        c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.lift(c.outer, 1f);
        ids.put(c.outer, "more");
        return c.outer;
    }

    // ---- chat ----------------------------------------------------------------------------------------

    private void chat() {
        // down to just above the hints bar (a TV: its keys keep to the safe area, LibraryUi.contentHeight)
        float x = LEFT_X, y = TOP_Y + 2 * TILE_H + 2 * GAP, w = 2 * TILE_W + GAP, h = (Device.tv(this) ? 1080 - Look.HINTS_H - 5 : 990) - y;
        View box = new View(this);
        box.setBackground(TogetherUi.cardFace(ui, 22));
        TogetherUi.put(ui, page, box, x, y, w, h, false);

        LinearLayout lines = new LinearLayout(this);
        lines.setOrientation(LinearLayout.VERTICAL);
        List<String[]> all = Party.chat;
        if (all.isEmpty()) lines.addView(noChatYet());
        long now = System.currentTimeMillis();
        int most = Math.max(1, Math.min(3, (int) ((h - 18 - 124 - 6 + 9) / 31))); // the lines (22, 9 apart) above the quick lines
        for (int i = Math.max(0, all.size() - most); i < all.size(); i++) {
            TextView l = TogetherUi.one(ui, "", 18, Look.TEXT, 400);
            l.setText(chatLine(all.get(i), now));
            chatShown.put(l, all.get(i));
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(22));
            if (lines.getChildCount() > 0) ll.topMargin = ui.px(9);
            lines.addView(l, ll);
        }
        TogetherUi.put(ui, page, lines, x + 20, y + 18, w - 40, 0, false);

        // quick lines
        TogetherUi.put(ui, page, fit(quickLines(), ui.px(w - 40), 5), x + 20, y + h - 18 - 50 - 10 - 46, 0, 46, true);

        // say something (your mic state next to it)
        boolean micOn = LocalMedia.micOn(this);
        TextView say = ui.text("", 18, Look.MUTED, 400);
        SpannableStringBuilder sb = new SpannableStringBuilder("Say something");
        if (LocalMedia.hasMic(this)) {
            sb.append("  ·  ");
            int s0 = sb.length();
            sb.append(micOn ? "mic on" : "mic off");
            sb.setSpan(new ForegroundColorSpan(micOn ? Look.GREEN : Look.DIM), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        say.setText(sb);
        say.setSingleLine(true);
        say.setGravity(Gravity.CENTER_VERTICAL);
        say.setCompoundDrawables(Icons.draw(Icons.I.MIC, Look.MUTED, ui.px(20)), null, null, null);
        say.setCompoundDrawablePadding(ui.px(10));
        say.setPadding(in + ui.px(18), 0, in + ui.px(18), 0);
        say.setBackground(Look.control(this, ui.round(Look.RAISED, 25), 25));
        Look.noShadow(say);
        ui.clickable(say, this::say);
        ui.lift(say, 1.01f);
        ids.put(say, "say");
        TogetherUi.put(ui, page, say, x + 20, y + h - 18 - 50, w - 40, 50, true);
    }

    /**
     * The times beside the chat's lines ("now", "7 min") keep up while the page is in front: redrawn when the first of
     * them would read differently (ChatLog.nextChange, at most a minute away), never in the background (onPause stops
     * it; drawing the page starts it again). Only the lines' text changes, the rest of the page stays as it is.
     */
    private void chatClock() {
        main.removeCallbacks(chatTimes);
        if (!resumed) return;
        long in = ChatLog.nextChange(chatShown.values(), System.currentTimeMillis());
        if (in > 0) main.postDelayed(chatTimes, in);
    }

    private final Runnable chatTimes = () -> {
        if (!alive() || !resumed) return;
        // by finger a line that grows by a character could wrap and move the page: not under a finger (rule 13)
        afterHandsOff("chat times", () -> {
            if (!alive() || !resumed) return;
            long now = System.currentTimeMillis();
            for (Map.Entry<TextView, String[]> e : chatShown.entrySet()) e.getKey().setText(chatLine(e.getValue(), now));
            chatClock();
        });
    };

    /** A chat line: the name in its seat's colour, what was said, and how long ago it was first seen here. */
    private CharSequence chatLine(String[] c, long now) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (!c[0].isEmpty()) {
            int seat = seatOf(c[0]);
            sb.append(c[0]).append(": ");
            sb.setSpan(new ForegroundColorSpan(seat >= 0 ? seatText(seat) : Look.MUTED), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(Look.text(this, 18))), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int st = sb.length();
        sb.append(c[1]);
        if (c[0].isEmpty()) sb.setSpan(new ForegroundColorSpan(Look.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("  ");
        int ts = sb.length();
        sb.append(ChatLog.saidAgo(c, now));
        sb.setSpan(new ForegroundColorSpan(Look.DIM), ts, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new Look.FontSpan(Look.font(400), ui.px(Look.text(this, 15))), ts, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    /**
     * A row of chips kept inside `width` px: trailing chips go until it fits, never fewer than `keep` (a device whose
     * emoji are wider, as on a Fire TV, would push the last reactions out of the chat's card). Returns the row.
     */
    private static LinearLayout fit(LinearLayout row, int width, int keep) {
        int unbound = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        row.measure(unbound, unbound);
        while (row.getChildCount() > keep && row.getMeasuredWidth() > width) {
            row.removeViewAt(row.getChildCount() - 1);
            row.measure(unbound, unbound);
        }
        return row;
    }

    /** The quick lines: Ready, One more?, Brb, GG and four reactions (Ready also says you're ready). */
    private LinearLayout quickLines() {
        LinearLayout quick = new LinearLayout(this);
        quick.setClipChildren(false);
        String[] q = {"Ready", "One more?", "Brb", "GG", Messages.REACTIONS[0], Messages.REACTIONS[1], Messages.REACTIONS[2], Messages.REACTIONS[4]};
        for (int i = 0; i < q.length; i++) {
            final String line = q[i];
            final boolean ready = i == 0;
            TextView chip = ui.chipI(null, line, LibraryUi.C_46, () -> {
                if (ready && !Party.hosting && Party.game == null) Party.setReady(true);
                Party.say(line);
            });
            chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(Look.text(this, 17)));
            ids.put(chip, "q" + i);
            addGap(quick, chip, 10);
        }
        return quick;
    }

    private void say() { Messages.pickText(this, "Say what?", Party::say); }

    // ---- the game ----------------------------------------------------------------------------------------

    private void upNext() {
        final JSONObject g = Party.game != null ? Party.game : Party.next;
        final boolean running = Party.game != null;
        int romId = g == null ? 0 : g.optInt("rom_id");
        Library.Game known = TogetherData.game(romId);
        String cover = nextCover(g, romId, known);
        FrameLayout card = nextCard(cover, RIGHT_W, 300);
        TogetherUi.put(ui, page, card, RIGHT_X, TOP_Y, RIGHT_W, 300, false);

        TogetherUi.put(ui, page, nextArt(g, cover, 180, 252), RIGHT_X + 24, TOP_Y + 24, 180, 252, false);

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setClipChildren(false);
        tx.setClipToPadding(false);
        tx.setGravity(Gravity.CENTER_VERTICAL);
        TextView ebv = ui.eyebrow(nextEyebrow(g, running));
        if (running) ebv.setTextColor(Look.GREEN);
        tx.addView(ebv, padded(0));
        TextView title = TogetherUi.one(ui, nextName(g), 42, Look.TEXT, 800);
        tx.addView(title, padded(10));
        TextView lv = TogetherUi.one(ui, nextLine(g, romId, known), 19, Look.SOFT, 400);
        if (g == null) { lv.setSingleLine(false); lv.setMaxLines(3); } // what to do: in full (on one line it was cut at "Everyone gets rea…")
        tx.addView(lv, padded(10));
        if (g != null) tx.addView(seats(romId), padded(12));

        LinearLayout go = goRow(running);
        if (go.getChildCount() > 0) {
            LinearLayout.LayoutParams gl = padded(8);
            gl.leftMargin = -in;
            gl.topMargin = ui.px(8) - in;
            gl.bottomMargin = -in;
            tx.addView(go, gl);
        }
        float tx0 = RIGHT_X + 24 + 180 + 30;
        // the phone code, always here: someone whose phone lost its page scans again without leaving the party
        String url = Phones.start(this);
        float codeW = url == null ? 0 : 372;
        TogetherUi.put(ui, page, tx, tx0, TOP_Y + 24, RIGHT_X + RIGHT_W - 24 - tx0 - (codeW > 0 ? codeW + 24 : 0), 252, false);
        if (url == null) return;
        TogetherUi.put(ui, page, phoneCodeBox(url), RIGHT_X + RIGHT_W - 24 - codeW, TOP_Y + 24 + 45, codeW, 162, false);
    }

    /** The cover of the game up next (or running): the party's, else the one we know; asks RomM for it once. */
    private String nextCover(JSONObject g, int romId, Library.Game known) {
        String cover = g == null ? "" : g.optString("cover");
        if (cover.isEmpty() && known != null) cover = known.cover;
        if (romId > 0 && (known == null || TogetherData.maxPlayers(romId) == 0)) {
            List<Integer> want = new ArrayList<>();
            want.add(romId);
            TogetherData.art(this, base(), want, refresh); // the cover and how many can play
        }
        return cover;
    }

    /**
     * The Up next card's box art, w x h design px: the game's cover (its stand-in when it has none), a pad icon when no
     * game is up next or while the game's cover is still being asked of RomM (nextCover).
     */
    private View nextArt(JSONObject g, String cover, float w, float h) {
        FrameLayout art = new FrameLayout(this);
        art.setBackground(ui.round(Look.RAISED, 14));
        art.setClipToOutline(true);
        art.setOutlineProvider(ui.outline(14));
        art.setElevation(ui.px(10));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (g != null && (!cover.isEmpty() || TogetherData.lookedUp(g.optInt("rom_id")))) {
            Library.Game shown = Party.gameOf(g);
            shown.cover = cover;
            Covers.same(this, iv, shown, ui.px(w), ui.px(h));
        } else {
            ImageView pad = new ImageView(this);
            pad.setImageDrawable(Icons.draw(Icons.I.PAD, Look.DIM, ui.px(56)));
            pad.setPadding(ui.px((w - 56) / 2), ui.px((h - 56) / 2), ui.px((w - 56) / 2), ui.px((h - 56) / 2)); // a 56 icon in the middle
            art.addView(pad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return art;
    }

    private String nextEyebrow(JSONObject g, boolean running) {
        String idea = !running && g != null && g.optJSONArray("by") != null ? Party.byLine(g) : "";
        return running ? "Playing now" : g == null ? "Up next"
                : !idea.isEmpty() ? "Up next  ·  suggested by " + idea : Party.hosting ? "Up next  ·  your pick" : "Up next  ·  the host’s pick";
    }

    private String nextName(JSONObject g) {
        return g != null ? g.optString("rom_name", "A game") : Party.hosting ? "Pick a game below" : "The host is picking";
    }

    /** Under the game's name: what to do when there is none yet, else its console, players and how it plays. */
    private String nextLine(JSONObject g, int romId, Library.Game known) {
        if (g == null) {
            int ns = Party.suggested.size();
            return Party.hosting ? (ns > 0 ? (ns == 1 ? "1 game suggested" : ns + " games suggested") + ": pick one under Suggested, or any cover below."
                    : Device.say(this, "OK on a cover puts it up next. Everyone gets ready, then you start it for everyone.",
                            "Tap a cover to put it up next. Everyone gets ready, then you start it for everyone."))
                    : Device.say(this, "Suggest one: any game in your library (hold OK on it, or its game page), or a cover below. The host picks.",
                            "Suggest one: any game in your library (hold it, or its game page), or a cover below. The host picks.");
        }
        List<String> bits = new ArrayList<>();
        String console = g.optString("console");
        if (console.isEmpty() && known != null) console = known.platformName;
        if (!console.isEmpty()) bits.add(console);
        int max = TogetherData.maxPlayers(romId);
        if (max > 1) bits.add("up to " + max + " players");
        bits.add("streamed from your server");
        return TextUtils.join("  ·  ", bits);
    }

    /** Join the game / Start for everyone / I'm ready, with its note beside it (empty when there is nothing to do). */
    private LinearLayout goRow(boolean running) {
        LinearLayout go = new LinearLayout(this);
        go.setGravity(Gravity.CENTER_VERTICAL);
        go.setClipChildren(false);
        if (running) {
            if (!Party.inGame) {
                TextView b = ui.button(LibraryUi.JOIN, "Join the game", Icons.I.PLAY, LibraryUi.S_64, () -> Party.follow(this));
                startSize(b);
                Hands.guard(b, "Join the game in a party", () -> Party.id); // by finger: no seat taken by a tap aimed at the button that was here
                ids.put(b, "follow");
                go.addView(b);
                go.addView(note("You join as another player", Look.MUTED), noteLp());
            } else go.addView(note("You’re in the game", Look.GREEN));
        } else if (Party.hosting) {
            if (Party.next != null) {
                TextView b = ui.button(LibraryUi.JOIN, "Start for everyone", Icons.I.PLAY, LibraryUi.S_64, () -> Party.start(this));
                startSize(b);
                Hands.guard(b, "Start for everyone in a party", () -> Party.id);
                ids.put(b, "start");
                go.addView(b);
                go.addView(readyLine(), noteLp());
            }
        } else if (Party.next != null) {
            final boolean r = Party.isReady(Hangout.me());
            TextView b = ui.button(r ? LibraryUi.SECONDARY : LibraryUi.JOIN, r ? "Not ready after all" : "I’m ready", r ? null : Icons.I.PLAY,
                    LibraryUi.S_64, () -> Party.setReady(!r));
            startSize(b);
            ids.put(b, "ready");
            go.addView(b);
            go.addView(note(r ? "The host starts it for everyone" : "Tell the host you’re set", Look.MUTED), noteLp());
        }
        return go;
    }

    /** The phones' code: scan to play or talk (lost the page? scan again). */
    private View phoneCodeBox(String url) {
        LinearLayout pc = new LinearLayout(this);
        pc.setGravity(Gravity.CENTER_VERTICAL);
        pc.setBackground(ui.round(Look.RAISED, 18));
        pc.setPadding(ui.px(14), ui.px(14), ui.px(14), ui.px(14));
        android.widget.ImageView q = new android.widget.ImageView(this);
        // made off the main thread: the first code of a run loads its maker too, and a slow device took over 5 s
        // of the main thread for it (Android closed the app on both test emulators, 2026-12-25)
        if (phoneCode != null && url.equals(phoneCodeUrl)) q.setImageBitmap(phoneCode);
        else Work.SOON.execute(() -> {
            final android.graphics.Bitmap made = Ui.qr(url, 420);
            runOnUiThread(() -> {
                phoneCode = made;
                phoneCodeUrl = url;
                if (Ui.alive(this)) q.setImageBitmap(made);
            });
        });
        q.setBackground(ui.round(Look.WHITE, 10));
        q.setPadding(ui.px(6), ui.px(6), ui.px(6), ui.px(6));
        pc.addView(q, new LinearLayout.LayoutParams(ui.px(132), ui.px(132)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(ui.px(14), 0, 0, 0);
        TextView eb2 = ui.text("Phones", 15, Look.LAVENDER, 700);
        Look.caps(eb2, .14f);
        words.addView(eb2);
        words.addView(ui.text("Scan to play or talk", 20, Look.TEXT, 700));
        words.addView(ui.text("Lost the page? Scan again.", 17, Look.MUTED, 400));
        pc.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return pc;
    }

    private android.graphics.Bitmap phoneCode; // the phones' code on the Up next card
    private String phoneCodeUrl;

    /** The board's .startall: 64 high, 22 px words, 30 at the sides. */
    private void startSize(TextView b) {
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(22));
        b.setPadding(ui.px(30) + in, 0, ui.px(30) + in, 0);
    }

    private LinearLayout.LayoutParams padded(float top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.px(top);
        return lp;
    }

    private TextView note(String s, int color) {
        return TogetherUi.one(ui, s, 18, color, 400);
    }

    private LinearLayout.LayoutParams noteLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.leftMargin = ui.px(18) - in;
        return lp;
    }

    /** "2 of 3 ready · waiting on Alex" (the host counts as ready once a game is up). */
    private TextView readyLine() {
        String me = Hangout.me();
        List<String> waiting = new ArrayList<>();
        int ready = 0;
        for (String m : Party.members) {
            if (m.equalsIgnoreCase(me) || Party.isReady(m)) ready++;
            else waiting.add(m);
        }
        int n = Party.members.size();
        TextView t = note("", Look.AMBER);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (n == 1) sb.append("Just you so far: invite people, or start it alone");
        else if (waiting.isEmpty()) sb.append("Everyone’s ready");
        else {
            sb.append(ready + " of " + n + " ready");
            sb.setSpan(new ForegroundColorSpan(Look.TEXT), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(18)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("  ·  waiting on ").append(TextUtils.join(", ", waiting));
        }
        t.setText(sb);
        boolean all = n > 1 && waiting.isEmpty();
        t.setTextColor(all ? Look.GREEN : Look.AMBER);
        t.setCompoundDrawables(Icons.draw(Icons.I.CLOCK, all ? Look.GREEN : Look.AMBER, ui.px(20)), null, null, null);
        t.setCompoundDrawablePadding(ui.px(8));
        return t;
    }

    /** Seat chips P1..P4 as the game will seat people: a host with no controller or phone watches (the remote is no
     *  player), the first member is P1. */
    private View seats(int romId) {
        // (upright on a phone the chips wrap onto another line)
        boolean narrow = Look.narrow(this);
        ViewGroup row = narrow ? new FlowRow(this, ui.px(10), ui.px(8)) : new LinearLayout(this);
        int max = TogetherData.maxPlayers(romId);
        int count = max >= 2 ? Math.min(4, max) : 4;
        java.util.List<String> order = Party.seatChips();
        // the host watches: say so, in front of the seats (alone too: the remote holds no seat; a member only hears
        // "<host> watches" when there are others to seat)
        if (Party.hostSeats.isEmpty() && (Party.hosting || Party.members.size() > 1)) {
            TextView w = ui.text(Party.hosting ? (Device.tv(this) ? "You watch  ·  connect a controller or a phone to play"
                    : "You watch  ·  connect a controller to play")
                    : Party.host + " watches", 16, Look.MUTED, 500);
            LinearLayout.LayoutParams wl = LibraryUi.wrap();
            if (!narrow) wl.rightMargin = ui.px(14);
            wl.gravity = Gravity.CENTER_VERTICAL;
            row.addView(w, wl);
        }
        for (int i = 0; i < count; i++) {
            String who = i < order.size() ? order.get(i) : null;
            LinearLayout chip = new LinearLayout(this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(ui.px(who != null ? 8 : 14), 0, ui.px(14), 0);
            chip.setBackground(ui.round(0x800C0A10, 18));
            if (who != null) {
                TextView av = ui.avatar(who, Look.SEATS[i % 4], 22, 12, 0);
                chip.addView(av);
            }
            TextView l = ui.text("P" + (i + 1) + (who == null ? " free" : ""), 16, Look.TEXT, 700);
            LinearLayout.LayoutParams ll = LibraryUi.wrap();
            if (who != null) ll.leftMargin = ui.px(8);
            chip.addView(l, ll);
            if (who == null) chip.setAlpha(.55f);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(36));
            if (i > 0 && !narrow) cl.leftMargin = ui.px(10);
            row.addView(chip, cl);
        }
        return row;
    }

    // ---- pick a game -------------------------------------------------------------------------------------

    private void pickRow() {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        TextView t = ui.text("Pick a game", 28, Look.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = in;
        head.addView(t, tl);
        LinearLayout seg = pickTabs();
        LinearLayout.LayoutParams gl = LibraryUi.wrap();
        gl.leftMargin = ui.px(18);
        head.addView(seg, gl);
        TextView hint = pickHint();
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.leftMargin = ui.px(18);
        head.addView(hint, hl);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lp.leftMargin = ui.px(RIGHT_X) - in;
        lp.topMargin = ui.px(524) - in;
        page.addView(head, lp);

        // the row clips (newPicks): its left room holds the focused cover's ring and its lift (Look.FOCUS_SCALE), not only
        // the ring; the covers stay on RIGHT_X
        int room = in + ui.px(8);
        picks = newPicks(room, ui.px(96));
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        pl.leftMargin = ui.px(RIGHT_X) - room;
        pl.topMargin = ui.px(590);
        page.addView(picks, pl);
        fillPicks(false);
    }

    /** What OK on a cover does, under the tabs. */
    private TextView pickHint() {
        return TogetherUi.one(ui, Party.hosting ? Device.say(this, "OK: up next", "Tap: up next") : Device.say(this, "OK: suggest it", "Tap: suggest it"), 18, Look.DIM, 400);
    }

    /** The covers' sideways row, wide or upright (fillPicks fills it); left and right: its ends' room in px. */
    private HorizontalScrollView newPicks(int left, int right) {
        HorizontalScrollView s = new HorizontalScrollView(this);
        s.setHorizontalScrollBarEnabled(false);
        s.setFocusable(false); // an empty row (only words in it) must not take the focus itself: no ring, OK does nothing
        s.setFadingEdgeLength(0);
        s.setClipToPadding(false);
        // the page doesn't clip its children (focus rings, lifted tiles): covers scrolled off the row's left end would
        // draw over the people and the chat beside it. The row keeps them inside itself; its padding holds the rings.
        // Only there: inside, the covers' rings and lifts may reach into that padding (the row itself would cut them)
        s.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS);
        s.setClipToOutline(true);
        s.setClipChildren(false);
        s.setPadding(left, ui.px(18), right, ui.px(10));
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        s.addView(row);
        return s;
    }

    /** Suggested, Good for N, Your recent, Search: the suggestions first when there are some. */
    private LinearLayout pickTabs() {
        int n = Math.max(2, Party.members.size());
        int ns = Party.suggested.size();
        if (pickTab < 0) pickTab = ns > 0 ? 0 : 1; // the suggestions first when there are some
        LinearLayout seg = ui.seg(new String[]{ns > 0 ? "Suggested · " + ns : "Suggested", "Good for " + n, "Your recent", "Search"}, pickTab,
                LibraryUi.SEG_TABS, i -> {
            pickTab = i;
            if (i == 3) askSearch(); else fillPicks(true);
        });
        for (int i = 0; i < seg.getChildCount(); i++) ids.put(seg.getChildAt(i), "tab" + i);
        pickSeg = seg;
        return seg;
    }

    /** ask: the tab was picked (asks RomM again after a lookup that got no answer). */
    private void fillPicks(boolean ask) {
        if (picks == null) return;
        LinearLayout row = (LinearLayout) picks.getChildAt(0);
        View had = getCurrentFocus();
        boolean wasHere = had != null && isIn(had, row);
        row.removeAllViews();
        firstPick = null;
        pickBoxes.clear();
        int n = Math.max(2, Party.members.size());
        List<Library.Game> games = new ArrayList<>();
        String empty;
        TogetherData.Slow slow = null;
        if (pickTab == 0) {
            for (JSONObject o : Party.suggested) games.add(Party.gameOf(o));
            empty = Party.hosting ? "Nobody has suggested a game yet. Pick any cover in the other tabs."
                    : Device.say(this, "Nobody has suggested a game yet. OK on a cover in the other tabs suggests it.",
                            "Nobody has suggested a game yet. Tap a cover in the other tabs to suggest it.");
        } else if (pickTab == 1) {
            slow = TogetherData.FRIENDS;
            List<Library.Game> fit = new ArrayList<>(), unknown = new ArrayList<>();
            List<Library.Game> friends = TogetherData.FRIENDS.games;
            if (friends != null) for (Library.Game g : friends) {
                if (!Library.isStreamed(g.platform)) continue;
                int max = TogetherData.maxPlayers(g.id);
                if (max >= n) fit.add(g); else if (max == 0) unknown.add(g);
            }
            games.addAll(fit);
            if (games.size() < 5) games.addAll(unknown);
            empty = "No multiplayer games for " + n + " on your streamed consoles. Try Your recent.";
        } else if (pickTab == 2) {
            LibraryActivity.Data d = LibraryActivity.lastData();
            List<Library.Game> all = new ArrayList<>();
            if (d != null) {
                all.addAll(d.played);
                all.addAll(d.favorites);
            } else {
                slow = TogetherData.RECENT; // the library hasn't loaded its rows: ask RomM here
                if (TogetherData.RECENT.games != null) all.addAll(TogetherData.RECENT.games);
            }
            for (Library.Game g : all) {
                if (!Library.isStreamed(g.platform)) continue;
                boolean dup = false;
                for (Library.Game x : games) dup |= x.id == g.id;
                if (!dup) games.add(g);
                if (games.size() >= 25) break;
            }
            empty = "Play a streamed game once (or mark one as a favorite) and it shows up here.";
        } else {
            if (found != null) games.addAll(found);
            empty = found == null ? Device.say(this, "OK on Search to look for a game by name.", "Tap Search to look for a game by name.") : "Nothing streamed matches “" + query + "”.";
        }
        if (slow != null && slow.games == null) {
            if (slow.failed && !slow.asking() && !ask) { // RomM didn't answer: picking the tab again asks again
                empty = "RomM didn’t answer in time. Pick the tab again to try once more.";
            } else {
                empty = pickTab == 1 ? "Looking for games to play together…" : "Looking for your recent games…";
                slow.want(new Store(this).active(), base(), this::slowArrived);
            }
        }
        if (games.isEmpty()) {
            TextView t = ui.text(empty, 20, Look.MUTED, 400);
            t.setGravity(Gravity.CENTER_VERTICAL);
            float w = Look.narrow(this) ? Look.dw(this) - 2 * ui.edge() : 1000; // (upright: within the screen)
            row.addView(t, new LinearLayout.LayoutParams(ui.px(w), ui.px(120)));
            return;
        }
        for (int i = 0; i < games.size(); i++) {
            final Library.Game g = games.get(i);
            int max = TogetherData.maxPlayers(g.id);
            String sub = pickTab == 0 ? "by " + Party.byLine(Party.suggestion(g.id)) : TogetherUi.sub(this, g);
            View c = TogetherUi.cover(ui, g, 194, 272, sub, () -> choose(g), max >= 2 ? max + "P" : null);
            View box = ((ViewGroup) c).getChildAt(0);
            ids.put(box, "g" + g.id);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
            if (i > 0) lp.leftMargin = ui.px(26);
            row.addView(c, lp);
            pickBoxes.add(box);
            if (i == 0) firstPick = box;
        }
        linkPicks();
        if (wasHere && firstPick != null) firstPick.requestFocus();
    }

    /**
     * The board's third focus row is the quick lines, then the covers: Left from the first cover goes to GG and
     * Right from GG to the first cover (Android's own search would pick the Seat 4 tile, which overlaps more).
     */
    private void linkPicks() {
        upFromPicks();
        View gg = find(page, "q3");
        if (gg == null || firstPick == null) return;
        firstPick.setNextFocusLeftId(idOf(gg));
        gg.setNextFocusRightId(idOf(firstPick));
    }

    /**
     * Up goes by rows (covers, then the tabs above them, then the game's button): Up from a cover goes to the open
     * tab, and Up from a tab to Start for everyone (Join the game, I'm ready), else to Invite in the header. Android's
     * own search took the seat tiles on the left, a few pixels nearer than the tabs and the button, so Start for
     * everyone could not be reached from the covers.
     */
    private void upFromPicks() {
        if (pickSeg == null || pickBoxes.isEmpty()) return;
        List<View> tabs = new ArrayList<>();
        for (int i = 0; i < pickSeg.getChildCount(); i++) if (pickSeg.getChildAt(i).isFocusable()) tabs.add(pickSeg.getChildAt(i));
        if (tabs.isEmpty()) return;
        View open = tabs.get(Math.max(0, Math.min(tabs.size() - 1, pickTab)));
        for (View box : pickBoxes) box.setNextFocusUpId(idOf(open));
        View go = null;
        for (String k : new String[]{"start", "follow", "ready", "invite"}) if (go == null) go = find(page, k);
        if (go != null) for (View t : tabs) t.setNextFocusUpId(idOf(go));
    }

    private static int idOf(View v) {
        if (v.getId() == View.NO_ID) v.setId(View.generateViewId());
        return v.getId();
    }

    private View firstPick;
    private LinearLayout pickSeg;                       // Pick a game's tabs
    private final List<View> pickBoxes = new ArrayList<>(); // the covers in the row now

    /** Host: up next. Others: a suggestion (on the party's Suggested list, and in the chat). */
    private void choose(Library.Game g) {
        if (Party.hosting) {
            Party.pick(g);
            Toasts.show(this, g.name + " is up next", Toasts.OK);
        } else if (Party.suggestedBy(g.id, Hangout.me())) {
            Toasts.show(this, "You already suggested " + g.name + ". The host picks.", Toasts.INFO);
        } else {
            boolean listed = Party.isSuggested(g.id);
            Party.suggest(g);
            Toasts.show(this, listed ? "You’re in for " + g.name + " too" : "Suggested " + g.name + ": the host sees it under Suggested", Toasts.OK);
        }
    }

    private void askSearch() {
        final EditText field = Ui.input(this, "Game name", query);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        LinearLayout box = Ui.dialogBox(this);
        box.addView(field);
        Ui.dialog(this, "Search your streamed games").setView(box)
                .setPositiveButton("Search", (d, w) -> {
                    final String q = field.getText().toString().trim();
                    if (q.isEmpty()) return;
                    query = q;
                    final String base = base();
                    Work.NET.execute(() -> {
                        final List<Library.Game> got = TogetherData.search(base, q);
                        runOnUiThread(() -> {
                            if (!alive()) return;
                            found = got;
                            if (pickTab == 3) fillPicks(false);
                        });
                    });
                })
                .setNegativeButton("Cancel", null).show();
        field.requestFocus();
        fillPicks(false);
    }

    // ---- helpers -----------------------------------------------------------------------------------------

    private boolean isIn(View v, View parent) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (p == parent) return true;
        return false;
    }

    private View find(View v, String tag) {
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

    private String base() {
        Store.Server s = new Store(this).active();
        return s == null ? null : Library.known(s);
    }

    /** Write to someone in the party: on a phone or tablet their conversation on the chat screen (as Together does,
     *  TogetherActivity.write); on a TV the message dialog. */
    private void write(String name) {
        if (Device.touch(this)) ChatActivity.open(this, name);
        else Messages.message(this, base(), name);
    }

    // ---- actions -----------------------------------------------------------------------------------------

    /** Your mic / camera to the party (and in games): asks Android the first time. */
    private void toggleMedia(boolean cam) {
        Store st = new Store(this);
        String perm = cam ? android.Manifest.permission.CAMERA : android.Manifest.permission.RECORD_AUDIO;
        boolean on = !((cam ? st.sendCam() : st.sendMic()) && LocalMedia.allowed(this, perm));
        if (on && !LocalMedia.allowed(this, perm)) { askingMedia = true; requestPermissions(new String[]{perm}, cam ? MineControl.ASK_CAM : MineControl.ASK_MIC); return; }
        if (cam) st.setSendCam(on); else st.setSendMic(on);
        DebugLog.add(this, DebugLog.EVENT, (cam ? "Your camera " : "Your mic ") + (on ? "on" : "off") + " (party)");
        Toasts.show(this, (cam ? "Your camera is " : "Your mic is ") + (on ? "on" : "off"), Toasts.INFO);
        PartyCall.refresh();
        render();
    }

    /** The call couldn't start your mic or camera: show the switch as it really is. */
    void mediaChanged() { render(); }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != MineControl.ASK_MIC && code != MineControl.ASK_CAM) return;
        boolean cam = code == MineControl.ASK_CAM;
        if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) toggleMedia(cam);
        else Toasts.show(this, "Without that, the party can't " + (cam ? "see" : "hear") + " you", Toasts.WARN, 3500);
    }

    /** Anyone with Yosemite Arcade open on the server, not in the party yet (also from the game menu). */
    static void pickInvite(final android.app.Activity a) {
        if (!Party.in() && !Hangout.on()) {
            Toasts.show(a, Hangout.needsWebSignIn() ? "Inviting needs one sign-in with your password  ·  see “Turn on messages and parties” on Play together"
                    : Hangout.full() ? Hangout.FULL_SHORT + "  ·  try again when one leaves"
                    : "Still connecting to the others on your server  ·  try again in a moment", Toasts.WARN, 3500);
            return;
        }
        final List<String> can = new ArrayList<>();
        for (String n : Hangout.names()) {
            boolean in = false;
            for (String m : Party.members) in |= m.equalsIgnoreCase(n);
            if (!in) can.add(n);
        }
        if (can.isEmpty()) {
            Toasts.show(a, "Nobody else has Yosemite Arcade open on your server right now.", Toasts.INFO, 3500);
            return;
        }
        final String[] names = can.toArray(new String[0]);
        final boolean[] on = new boolean[names.length];
        if (names.length == 1) on[0] = true; // the only one who can come: Invite just works
        final CharSequence[] doing = new CharSequence[names.length];
        for (int i = 0; i < names.length; i++) doing[i] = PlayingWatch.doing(names[i]);
        Ui.dialog(a, Party.in() ? "Invite who to the party?" : "Invite who?")
                .setSubtitle(Party.in() ? null : "They join your party: the group that stays together between games.")
                .setPeople(names, doing, on, (d, w, c) -> on[w] = c)
                .setPickedLabel((n, only) -> Dlg.pickedWords("Invite", n, only))
                .setPositiveButton("Invite", (d, w) -> {
                    List<String> to = new ArrayList<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) to.add(names[i]);
                    if (to.isEmpty()) { Toasts.show(a, "Nobody picked. Tick a name first.", Toasts.WARN); return; } // as Messages says it
                    List<String> old = new ArrayList<>();
                    for (String n : to) if (Hangout.tooOld(n)) old.add(n);
                    to.removeAll(old);
                    boolean fresh = !to.isEmpty() && !Party.in(); // the first invite makes the party
                    if (fresh) Party.create(a);
                    boolean went = !to.isEmpty() && Party.invite(to); // (false between connections: it says so itself)
                    if (fresh) a.startActivity(Party.screen(a));
                    String said = went ? "Invited " + android.text.TextUtils.join(", ", to) + ". " : "";
                    String all = old.isEmpty() ? said.trim() : said + Messages.needsUpdate(old);
                    if (!all.isEmpty()) Toasts.show(a, all, Toasts.INFO, old.isEmpty() ? 3000 : 3500);
                })
                .setNegativeButton("Cancel", null).show();
    }
}
