package com.yosemite.arcade;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;

/**
 * Base for Yosemite Arcade's own screens: a controller works like the remote.
 * A presses the selected item, B goes back; the D-pad and sticks move focus
 * (Android does that natively).
 */
public class TvActivity extends Activity implements Device.Turning {
    /** Whether this screen is still alive (Ui.alive): the check before late work touches it. */
    boolean alive() { return Ui.alive(this); }

    @Override
    protected void onCreate(android.os.Bundle b) {
        Device.enter(this); // TV: kept sideways. In the hand: its way up, the whole display, measured before any view is sized
        builtW = Device.windowWidth(this);
        int h = Device.windowHeight(this);
        builtK = Device.tv(this) ? builtW / 1920f : Device.kFor(false, turns(), builtW, h, getResources().getDisplayMetrics().density);
        form = formNow();
        seenW = builtW;
        seenH = h;
        Look.applyAccent(this); // before the screen builds its views
        super.onCreate(b);
        builtOn = serverNow();
        builtAs = Who.mark(this);
    }

    /** Who this device was, and on which server, when this screen was made or last told of a change (Who.mark). */
    private String builtAs;

    /** Whether who or where the device is differs from what a screen was built for. */
    static boolean whoMoved(String builtAs, String now) { return builtAs != null && !builtAs.equals(now); }

    /**
     * Another server or person is in use than when this screen was made (a switch in Settings or Who's playing
     * opened over it): called as it comes back to the front, once per change. A screen that shows one person's
     * things on one server (their people, messages, the address its buttons act on) builds itself again or closes
     * here, so nothing of the last person or server is shown or asked (rule 12; review 2026-12-26, 16: Play
     * together kept the old server's address and asked it for the new server's game). tests/unit
     * EveryScreenSaysWhatASwitchDoesToIt makes each new screen decide.
     */
    protected void whoChanged() { }

    /** The server in use when this screen was made (ofOneLibrary). */
    private String builtOn;

    private String serverNow() {
        Store.Server s = new Store(this).active();
        return s == null ? "" : s.id;
    }

    /**
     * true: this screen shows one server's games (Search, a console's games, a game's page, its manual). It closes
     * when another server is in use by the time it comes back to the front (a switch in Settings opened over it): its
     * games, and the numbers its buttons act on, are the last server's (rule 12). The library under it draws the
     * new server's by itself (LibraryActivity.onResume).
     */
    protected boolean ofOneLibrary() { return false; }

    /** ofOneLibrary, and the server is another one now: this screen is closing (onResume); nothing more is asked of it. */
    boolean left() { return ofOneLibrary() && !serverNow().equals(builtOn); }

    /** A screen that turns, made wide: it is 1920 design px wide from the start, shown scaled to the window (fit). */
    @Override
    protected void onPostCreate(android.os.Bundle b) {
        super.onPostCreate(b);
        if (Device.touch(this) && turns()) fit();
        backBar();
        built = true;
    }

    /** onPostCreate ran: what lies over the page (the Back bar, the tabs, a party call's tiles) is up. */
    private boolean built;

    /**
     * A screen that sets its page again (Settings, for a new accent colour or new Screen edges) takes what lay over
     * the old one off with it: it is put up again here, so no screen has to remember to.
     */
    @Override
    public void setContentView(View v) {
        super.setContentView(v);
        if (!built) return;
        backBar();
        PartyCall.replaced(this);
    }

    // ---- in the hand: Back is always in reach ------------------------------------------------------------------

    /**
     * In the hand: this screen keeps Android's navigation bar (Device.keepsBack), as every screen of ours does
     * except while it holds itself sideways for a trailer playing full screen.
     */
    boolean keepsBack() { return !heldSideways(); }

    /** The Back bar's height in design px (as tall as the library's short top row). */
    static final int BACK_N = 112;

    /**
     * Upright on a phone: the name on this screen's Back bar, a bar along the top with a Back arrow that every screen
     * below the tabs gets ("" for the arrow alone). null: no bar (a screen with the top row and the tabs, or one with
     * a Back of its own). Asked again by backBar().
     */
    String backTitle() { return ""; }

    /**
     * This screen's name in the hint of a screen opened from it, where Back comes back here ("Back · GameCube",
     * "Back · Search", "Back · Home"): its Back bar's name by default. null: none to give.
     */
    String placeName() { String t = backTitle(); return t == null || t.isEmpty() ? null : t; }

    /** The place name of the screen a game's page is opened from (Library.openPage), or null. */
    static String placeOf(android.app.Activity a) { return a instanceof TvActivity ? ((TvActivity) a).placeName() : null; }

    /** True: the Back arrow alone, floating over the top of the page, which keeps the whole height (a game's page, a manual). */
    boolean backFloats() { return false; }

    /**
     * Upright on a phone: a control at the right end of the Back bar (Messages' New message), or null. Asked once, when
     * the bar is made; it shows and goes with the bar.
     */
    View backEnd() { return null; }

    private android.widget.FrameLayout backBar;
    private android.widget.TextView backName;
    private int backCut;

    /** Upright on a phone, where a small standing mark fits in this screen's top (PartyCall's live mark). */
    static final int MARK_BAR_END = 0, MARK_TOP_ROW = 1, MARK_UNDER = 2;

    /**
     * MARK_BAR_END: the free right end of the Back bar. MARK_TOP_ROW: a screen with the library's top row, left of its
     * buttons. MARK_UNDER: under the top (the bar's end is taken, or the arrow floats over the page).
     */
    int markSpot() {
        if (backTitle() == null) return MARK_TOP_ROW;
        return backWanted() && !backFloats() && !backHasEnd ? MARK_BAR_END : MARK_UNDER;
    }

    private boolean backHasEnd;

    private boolean backWanted() { return Device.touch(this) && form == Device.NARROW && backTitle() != null; }

    /**
     * Upright on a phone: the tab this screen sits under (0 Home, 1 Consoles, 2 Collections, 3 Search, 4 Play
     * together), for a screen that keeps the tabs along its bottom with that one lit: a tap goes to that tab. -1: no
     * tabs here (or the screen has its own).
     */
    int underTab() { return -1; }

    /**
     * In the hand: the tab the player last stood on (as underTab counts them). A page opened from there (a game's
     * page, a list from Home) keeps that one lit.
     */
    static int place;

    private View tabBar, sideBack;

    /**
     * In the hand, held sideways (the wide layout): a Back arrow in the page's top left corner, in the margin the
     * TV's layouts leave there, on every screen that has a Back bar upright. Android's own Back is there too.
     */
    private boolean sideBackWanted() { return Device.touch(this) && form != Device.NARROW && backTitle() != null && keepsBack(); }

    private boolean tabsWanted() { return Device.touch(this) && form == Device.NARROW && underTab() >= 0; }

    /** The room the tabs kept along the bottom take from the page's height, in px (0: none). */
    int tabRoom() { return tabsWanted() ? Math.round(LibraryUi.TABS_N * builtK) : 0; }

    /**
     * RomM no longer accepts this device's sign-in (Auth.REFUSED, review S5). A screen of the library (shows Library:
     * true) says so and goes to Home, whose next load asks the player to sign in again; the others (Settings, sign-in,
     * servers, tools) are where it is put right, and stay. Home reloads itself (LibraryActivity).
     */
    protected void signInRefused() {
        if (!showsLibrary() || !alive()) return;
        Toasts.show(getApplicationContext(), "RomM no longer accepts your sign-in  ·  Sign in again to carry on", Toasts.WARN, 5000);
        LibraryActivity.askAgain = true;
        toTab(Math.max(0, LibraryActivity.wantTab));
    }
    private final Runnable refused = this::signInRefused;

    /** A screen that shows the library's games or people (its own content needs the sign-in). */
    protected boolean showsLibrary() { return false; }

    /** To a tab of the library, every screen above it closed. */
    void toTab(int tab) {
        LibraryActivity.wantTab = tab;
        startActivity(new android.content.Intent(this, LibraryActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    /** The room the Back bar takes from the page's height, in px (0: none, or it floats). Device.height leaves it out. */
    int backRoom() {
        if (!backWanted() || backFloats()) return 0;
        return Math.round(BACK_N * builtK) + backCut;
    }

    /**
     * Puts the Back bar up, takes it away or renames it, as the screen stands now (its form, backTitle()). A screen
     * calls it when its name changes (Settings going into a section).
     */
    void backBar() {
        android.view.ViewGroup content = (android.view.ViewGroup) findViewById(android.R.id.content);
        if (content == null) return;
        int foot = tabRoom();
        // (a screen that sets its content after this was first asked takes the bars off with it: they are put up again)
        if (tabBar != null && tabBar.getParent() != content) tabBar = null;
        if (backBar != null && backBar.getParent() != content) backBar = null;
        if (foot > 0 && tabBar == null) {
            tabBar = new LibraryBar(new LibraryUi(this)).tabsBelow(underTab(), this::toTab,
                    () -> startActivity(new android.content.Intent(this, SearchActivity.class)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
            content.setClipToPadding(false);
            android.widget.FrameLayout.LayoutParams tl = new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, foot, android.view.Gravity.BOTTOM);
            tl.bottomMargin = -foot; // in the room the content's padding leaves at the bottom
            content.addView(tabBar, tl);
        }
        if (tabBar != null) {
            tabBar.setVisibility(foot > 0 ? View.VISIBLE : View.GONE);
            if (foot > 0) tabBar.bringToFront();
        }
        boolean side = sideBackWanted();
        if (sideBack != null && sideBack.getParent() != content) sideBack = null;
        if (side && sideBack == null) {
            // (the page's own margin is 96 design px: the corner is the arrow's, the circle sits in its middle)
            android.widget.FrameLayout corner = new android.widget.FrameLayout(this);
            View circle = new View(this);
            circle.setBackground(Look.round(this, Look.CARD_85, 34));
            corner.addView(circle, new android.widget.FrameLayout.LayoutParams(Look.px(this, 68), Look.px(this, 68), android.view.Gravity.CENTER));
            android.widget.ImageView arrow = new android.widget.ImageView(this);
            arrow.setImageDrawable(Icons.draw(Icons.I.ARROW, Look.TEXT, Look.px(this, 36)));
            arrow.setRotation(180);
            corner.addView(arrow, new android.widget.FrameLayout.LayoutParams(Look.px(this, 36), Look.px(this, 36), android.view.Gravity.CENTER));
            corner.setContentDescription("Back");
            corner.setFocusable(false); // a finger's: a controller has B
            corner.setOnClickListener(v -> onBackPressed());
            content.addView(corner, new android.widget.FrameLayout.LayoutParams(Look.px(this, 96), Look.px(this, 96), android.view.Gravity.TOP | android.view.Gravity.LEFT));
            sideBack = corner;
        }
        if (sideBack != null) {
            sideBack.setVisibility(side ? View.VISIBLE : View.GONE);
            if (side) sideBack.bringToFront();
        }
        if (!backWanted()) {
            if (backBar != null) backBar.setVisibility(View.GONE);
            if (content.getPaddingTop() != 0 || content.getPaddingBottom() != foot) content.setPadding(0, 0, 0, foot);
            return;
        }
        final boolean floats = backFloats();
        int tap = Look.px(this, Look.TAP_N), left = Look.px(this, Look.edge(this) - 8), h = Look.px(this, BACK_N);
        if (backBar == null) {
            backCut = Device.cutTopLeft(this, left + tap);
            backBar = new android.widget.FrameLayout(this);
            if (!floats) {
                backBar.setBackgroundColor(Look.PAGE);
                backBar.setClickable(true); // a tap beside the arrow doesn't reach the page
            }
            android.widget.FrameLayout b = new android.widget.FrameLayout(this);
            b.setBackground(Look.round(this, floats ? Look.CARD_85 : Look.RAISED, Look.TAP_N / 2f));
            android.widget.ImageView arrow = new android.widget.ImageView(this);
            arrow.setImageDrawable(Icons.draw(Icons.I.ARROW, Look.TEXT, Look.px(this, 44)));
            arrow.setRotation(180);
            b.addView(arrow, new android.widget.FrameLayout.LayoutParams(Look.px(this, 44), Look.px(this, 44), android.view.Gravity.CENTER));
            b.setContentDescription("Back");
            b.setFocusable(false); // a finger's: a controller has B, the remote Back
            b.setOnClickListener(v -> onBackPressed());
            android.widget.FrameLayout.LayoutParams bl = new android.widget.FrameLayout.LayoutParams(tap, tap, android.view.Gravity.BOTTOM | android.view.Gravity.LEFT);
            bl.leftMargin = left;
            bl.bottomMargin = (h - tap) / 2;
            backBar.addView(b, bl);
            backName = new android.widget.TextView(this);
            backName.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Look.px(this, 40));
            backName.setTextColor(Look.TEXT);
            backName.setTypeface(Look.font(700));
            backName.setSingleLine(true);
            backName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            backName.setGravity(android.view.Gravity.CENTER_VERTICAL);
            android.widget.FrameLayout.LayoutParams nl = new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, h, android.view.Gravity.BOTTOM);
            nl.leftMargin = left + tap + Look.px(this, 20);
            nl.rightMargin = Look.px(this, Look.edge(this));
            backBar.addView(backName, nl);
            View end = floats ? null : backEnd();
            backHasEnd = end != null;
            if (end != null) {
                int eh = end.getLayoutParams() != null && end.getLayoutParams().height > 0 ? end.getLayoutParams().height : tap;
                android.widget.FrameLayout.LayoutParams el = new android.widget.FrameLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT, eh, android.view.Gravity.BOTTOM | android.view.Gravity.RIGHT);
                el.rightMargin = Look.px(this, Look.edge(this)) - Look.inset(this); // (its focus ring's room lies outside the edge)
                el.bottomMargin = (h - eh) / 2;
                backBar.addView(end, el);
            }
            content.setClipToPadding(false);
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                    floats ? left + tap : android.view.ViewGroup.LayoutParams.MATCH_PARENT, h + backCut, android.view.Gravity.TOP | android.view.Gravity.LEFT);
            if (!floats) lp.topMargin = -(h + backCut); // in the room the content's padding leaves at the top
            content.addView(backBar, lp);
        }
        backBar.setVisibility(View.VISIBLE);
        backBar.bringToFront();
        LiveMark.front(this);
        String name = backTitle();
        backName.setText(floats || name == null ? "" : name);
        int room = backRoom();
        if (content.getPaddingTop() != room || content.getPaddingBottom() != foot) content.setPadding(0, room, 0, foot);
    }

    /**
     * The window width this screen was built for, for good: its sizes (and its LibraryUi's) come from it. On a
     * phone or tablet a later window of another width shows the screen scaled (fit), never built again.
     */
    private int builtW;

    int builtWidth() { return builtW; }

    /**
     * True when this screen has an upright layout and turns with the phone (Device.Turning). Off by default: the
     * screen stays sideways on a phone or tablet. A TV never asks.
     */
    @Override
    public boolean turns() { return false; }

    /**
     * In the hand: true while the screen holds itself sideways for a moment (a game page's trailer playing full
     * screen). Device.turn asks for sideways then and for the screen's own way again once it is false; the screen calls
     * Device.turn when it changes. Never on a TV.
     */
    boolean heldSideways() { return false; }

    /** One design px in real px, fixed when the screen was made (Device.kFor): a turn never changes it. */
    private float builtK;

    float builtK() { return builtK; }

    /** The form the screen is laid out in now: Device.WIDE, or Device.NARROW (a screen that turns, held upright). */
    private int form;

    int form() { return form; }

    private int formNow() {
        if (Device.tv(this) || !turns()) return Device.WIDE;
        return Device.formFor(Device.windowWidth(this) / builtK, Device.windowHeight(this) / builtK);
    }

    /** The width in px the screen lays itself out in now: the one it was built for, or for its form (Device.layoutWidth). */
    int layoutWidth() {
        return turns() ? Device.layoutWidth(form, Device.windowWidth(this), builtK) : builtW;
    }

    /** Upright on a phone: how tall the tabs along the bottom are, in design px (0: none). Notices keep above them. */
    int tabsHeight() { return tabsWanted() ? LibraryUi.TABS_N : 0; }

    /** The window size the screen last laid itself out for (in the hand). */
    private int seenW, seenH;

    /**
     * A folding phone opened or closed, split screen resized, or (on a screen that turns) the phone turned: the
     * screen follows the new window (see fit), and a screen that turns is told (onResize).
     */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        follow();
    }

    /**
     * The window as it is now: measured again and followed. Also when the screen comes back to the front in the
     * hand: a game or the controller screen in between took the whole display and measured that.
     */
    private void follow() {
        Device.resized(this);
        Device.turn(this); // a Fold closed while upright: a screen that stays sideways turns sideways again
        int was = form;
        form = formNow();
        fit(); // compared with what this screen was built for: another screen may have measured the new size first
        if (!Device.touch(this) || !turns()) return;
        int w = Device.windowWidth(this), h = Device.windowHeight(this);
        if (w == seenW && h == seenH && form == was) return;
        seenW = w;
        seenH = h;
        backBar(); // (before the screen re-arranges: the height it reads leaves the bar's room out)
        onResize(form, form != was);
        PartyCall.resized(this); // the call's floating strip, when it is up here
    }

    /**
     * A screen that turns, in the hand: its window is another size now (turned, a Fold opened or closed, split
     * screen), and newForm when it went from upright to wide or back. The screen re-arranges what it has (never
     * builds itself again from scratch, never asks the server again) and re-places what it sized from
     * Device.width / height. Sizes stay what they were: the design pixel does not change.
     */
    protected void onResize(int form, boolean newForm) { }

    /**
     * On a phone or tablet whose window changed width since this screen was built: the screen as built, scaled to
     * the new width. A wide screen is 1920 design px wide, so that is the picture a fresh build would give, and
     * nothing in it starts again: what is typed, a sign-in code, a party, a search, a download all carry on.
     * A taller or shorter window gives the page more or less height (pages take the height there is). The whole
     * content area is scaled, so layers a screen adds beside its root (a trailer, the party's camera) come along.
     * A screen that turns, held upright, takes the window as it is (narrow: not scaled).
     */
    private void fit() {
        if (!Device.touch(this) || builtW == 0) return;
        View content = findViewById(android.R.id.content);
        if (content == null || content.getLayoutParams() == null) return;
        int w = Device.windowWidth(this), h = Device.windowHeight(this), lw = layoutWidth();
        boolean same = w == lw;
        float s = same ? 1f : w / (float) lw;
        content.setPivotX(0);
        content.setPivotY(0);
        content.setScaleX(s);
        content.setScaleY(s);
        android.view.ViewGroup.LayoutParams lp = content.getLayoutParams();
        lp.width = same ? android.view.ViewGroup.LayoutParams.MATCH_PARENT : lw;
        lp.height = same ? android.view.ViewGroup.LayoutParams.MATCH_PARENT : Math.round(h / s);
        content.setLayoutParams(lp);
        followKeyboard(content, !same);
    }

    /**
     * While the screen is scaled (fit), a text field being typed in is kept above the keyboard: Android's own pan
     * works from the field's unscaled place and misses (Device.keyboardPan). Watched before each frame, worked out
     * just after it, when Android's pan for that frame is in place; it never reacts to our move, so it settles.
     * Only the screen's own window: a dialog is a window of its own, not scaled, and pans by itself.
     */
    private android.view.ViewTreeObserver.OnPreDrawListener keyboardWatch;
    private boolean panQueued;
    private final Runnable panNow = () -> { panQueued = false; pan(); };

    private void followKeyboard(final View content, boolean scaled) {
        android.view.ViewTreeObserver vto = content.getViewTreeObserver();
        if (scaled && keyboardWatch == null) {
            keyboardWatch = () -> {
                if ((getCurrentFocus() instanceof android.widget.EditText || content.getTranslationY() != 0) && !panQueued) {
                    panQueued = true;
                    content.post(panNow);
                }
                return true;
            };
            vto.addOnPreDrawListener(keyboardWatch);
        } else if (!scaled && keyboardWatch != null) {
            if (vto.isAlive()) vto.removeOnPreDrawListener(keyboardWatch);
            keyboardWatch = null;
            content.setTranslationY(0);
        }
    }

    private void pan() {
        View content = findViewById(android.R.id.content);
        if (content == null || keyboardWatch == null) return;
        float was = content.getTranslationY(), t = 0;
        View f = getCurrentFocus();
        if (f instanceof android.widget.EditText && hasWindowFocus() && f.isAttachedToWindow()) {
            android.graphics.Rect vis = new android.graphics.Rect();
            content.getWindowVisibleDisplayFrame(vis);
            // the keyboard is up over this window: it leaves far less of it than a system bar coming back does
            if (vis.height() < Device.windowHeight(this) * 4 / 5) {
                View box = ringOf(f, content);
                int[] at = new int[2], top = new int[2];
                box.getLocationOnScreen(at);     // scale, our move and Android's pan all in it
                content.getLocationOnScreen(top);
                t = Device.keyboardPan(at[1] - was, box.getHeight() * Device.scale(this), top[1] - was,
                        vis.top, vis.bottom, Math.round(8 * getResources().getDisplayMetrics().density));
            }
        }
        if (Math.abs(t - was) >= 1) content.setTranslationY(t);
    }

    /**
     * What shows a field's focus: the field, or the row around it that draws the ring for it (a settings row lit
     * while its field types), so the ring clears the keyboard too, not only the text.
     */
    private static View ringOf(View f, View content) {
        int[] focused = {android.R.attr.state_focused};
        android.view.ViewParent p = f.getParent();
        for (int i = 0; i < 4 && p instanceof View && p != content; i++, p = p.getParent()) {
            if (android.util.StateSet.stateSetMatches(focused, ((View) p).getDrawableState())) return (View) p;
        }
        return f;
    }

    /**
     * In the hand: Android has finished bringing this screen's window in (a new screen, or one coming back to the
     * front). Frames drawn while it was still coming in can stay on screen cut off: a screen behind another while the
     * phone turned came back (Back) with its lower part black, its page laid out right, until something on it moved.
     * One more frame now, of the page as it is. A TV draws as it always did.
     */
    @Override
    public void onEnterAnimationComplete() {
        super.onEnterAnimationComplete();
        if (Device.touch(this)) getWindow().getDecorView().invalidate();
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) Device.edges(getWindow()); // the system bars came back with the keyboard or a dialog: away again
    }

    /** A finger counts as "someone is here" for the idle screen, and a tap takes it away like any press. */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        int act = e.getActionMasked();
        if (act == android.view.MotionEvent.ACTION_DOWN) {
            fingerDown = true;
            fingerDownAt = e.getEventTime();
        } else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
            fingerDown = false;
            fingerUpAt = e.getEventTime();
            if (!held.isEmpty()) runHeld();
        }
        if (IdleScreen.touch(e)) return true;
        return super.dispatchTouchEvent(e);
    }

    // ---- hands off: late data moves the page only while no finger is on it (Hands) ----------------------------

    private boolean fingerDown;
    private long fingerDownAt, fingerUpAt;
    /** Page updates waiting for the hand to lift, in the order they came; one per key (the newest). */
    private final java.util.LinkedHashMap<Object, Runnable> held = new java.util.LinkedHashMap<>();
    private final android.os.Handler handsOff = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable runHeld = this::runHeld;

    /**
     * Late data that moves what is on the page (rows filling in, a Resume button appearing, a page redrawn): on a
     * TV it runs now; by finger it runs once no finger is on the glass and Hands.QUIET_MS after the last one
     * lifted, so nothing moves under a tap on its way down. key: updates with the same key replace each other (a
     * page redrawn twice is drawn once, the newest); null keeps each one, in order. Main thread.
     */
    void afterHandsOff(Object key, Runnable r) {
        if (!Device.touch(this)) { r.run(); return; }
        Object k = key != null ? key : new Object();
        held.remove(k); // (re-added at the end: the newest of a key runs after the ones that came before it)
        held.put(k, r);
        runHeld();
    }

    private void runHeld() {
        handsOff.removeCallbacks(runHeld);
        if (held.isEmpty()) return;
        if (!alive()) { held.clear(); return; }
        long now = android.os.SystemClock.uptimeMillis();
        long wait = Hands.quietIn(fingerDown, fingerDownAt, fingerUpAt, now);
        if (wait != 0) { // a finger down: the lift runs them (a look now and then, in case the lift never comes)
            handsOff.postDelayed(runHeld, wait < 0 ? Math.max(1, fingerDownAt + Hands.STUCK_MS - now) : wait);
            return;
        }
        java.util.List<Runnable> due = new java.util.ArrayList<>(held.values());
        held.clear();
        for (Runnable r : due) r.run();
    }

    @Override
    protected void onDestroy() {
        handsOff.removeCallbacks(runHeld);
        held.clear();
        super.onDestroy();
    }

    /** The screen of ours in front now (resumed), or null: phones between games work its menus. Main thread. */
    private static java.lang.ref.WeakReference<TvActivity> front = new java.lang.ref.WeakReference<>(null);

    static TvActivity front() { return front.get(); }

    @Override
    protected void onResume() {
        super.onResume();
        if (left()) finish(); // (the rest below is harmless on a screen that is going)
        else {
            String as = Who.mark(this);
            if (whoMoved(builtAs, as)) { builtAs = as; whoChanged(); }
        }
        front = new java.lang.ref.WeakReference<>(this);
        if (Device.touch(this)) follow(); // a game in between measured the whole display; the Fold opened or closed
        Device.turn(this); // the Fold opened or closed while another screen was in front (a TV stays sideways)
        IdleScreen.resume(this); // (the accent colour setting: Ui.applyDisplayMode below, once)
        UiSounds.warm(this);
        Auth.load(this); // this TV's own sign-in token for the active server
        Auth.REFUSED.add(refused);
        Ui.applyDisplayMode(this); // same picture mode on every Yosemite Arcade screen: no switching between them
        Toasts.reattach(this); // a toast shown just before the screen changed stays up here
        SetupTips.show(this);  // a setup tip picked when the last stream ended (2.4 GHz Wi-Fi, surround sound, game mode)
        // just left the party screen, still in the party: Android 13+'s notifications question, once (phones only)
        if (!(this instanceof PartyActivity)) PartyService.afterPartyScreen(this); // (the party screen asks after its page is up)
        PartyService.sayEnded(this); // a game that ended while its player was away says so here (a TV: only "Are you still playing?" with no answer)
        // someone on the server opened a game to others: offered here, wherever you are in the app
        if (!(this instanceof StartActivity)) PlayingWatch.resume(this, this instanceof PlayingWatch.Listener ? (PlayingWatch.Listener) this : null);
        // a controller turning on is said here (the Players screens show it themselves)
        if (padNotice == null && !(this instanceof SettingsActivity)) {
            padNotice = PadNotice.forScreen(this);
            ((android.hardware.input.InputManager) getSystemService(INPUT_SERVICE)).registerInputDeviceListener(padNotice, null);
        }
    }

    private android.hardware.input.InputManager.InputDeviceListener padNotice;

    @Override
    protected void onPause() {
        if (front.get() == this) front = new java.lang.ref.WeakReference<>(null);
        Auth.REFUSED.remove(refused);
        PlayingWatch.pause(this);
        IdleScreen.pause(this);
        if (padNotice != null) {
            ((android.hardware.input.InputManager) getSystemService(INPUT_SERVICE)).unregisterInputDeviceListener(padNotice);
            padNotice = null;
        }
        super.onPause();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (IdleScreen.key(e)) return true; // the idle screen was up: this press only takes it away
        UiSounds.key(this, getWindow(), e);
        // a card in the corner offers something (join a game): holding OK or Select takes it; a short OK stays an OK
        if (PlayingWatch.key(this, e, k -> {
            long t = android.os.SystemClock.uptimeMillis();
            keys(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0));
            keys(new KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0));
        })) return true;
        if (keys(e)) return true;
        // Remotes with media keys (Fire TV: ⏪ ⏯ ⏩ and ≡): a screen that didn't use one gets it as the controller
        // button it stands for, so LB / RB (tabs), Y (Play now) and "More" work without a controller. Sent through
        // dispatchKeyEvent: some screens look for those buttons there, before handing keys on to this class
        int as = remoteAlias(e);
        return as != 0 && dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), as, e.getRepeatCount(), e.getMetaState()));
    }

    /** The controller button a remote's media / menu key stands for on our screens, or 0. */
    static int remoteAlias(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_MEDIA_REWIND: return KeyEvent.KEYCODE_BUTTON_L1;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return KeyEvent.KEYCODE_BUTTON_R1;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: return KeyEvent.KEYCODE_BUTTON_Y;
            case KeyEvent.KEYCODE_MENU: return KeyEvent.KEYCODE_BUTTON_X;
            default: return 0;
        }
    }

    /** The screen's own key handling (subclasses' included). */
    protected boolean keys(KeyEvent e) {
        if (PadBridge.isFromController(e.getDevice(), e.getSource())) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_BUTTON_A) {
                // A = the remote's OK, delivered as OK: works on buttons, grids (opens the highlighted game,
                // which a plain click on the grid didn't) and anything else that takes OK
                View f = getCurrentFocus();
                if (f instanceof android.widget.EditText) {
                    if (e.getAction() == KeyEvent.ACTION_UP) Ui.press(f);
                    return true;
                }
                if (e.getRepeatCount() > 0) return true;
                return super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(),
                        KeyEvent.KEYCODE_DPAD_CENTER, 0, e.getMetaState()));
            }
            if (k == KeyEvent.KEYCODE_BUTTON_B) {
                if (e.getAction() == KeyEvent.ACTION_UP) onBackPressed();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }
}
