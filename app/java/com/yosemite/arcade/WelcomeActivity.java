package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.HashMap;
import java.util.Map;

/**
 * The first run after the sign-in (design/first-run-build.md): Check, Make it yours and the Tour, one page at a time in
 * this one screen (FirstRun opens it; each page is a WelcomePage). It starts at the step FirstRun says is owed and keeps
 * each step it shows there, so a run closed half-way goes on where it was. Back is the page's (a step back), else it
 * leaves the app with the step still owed: never back over a finished sign-in (rule 12). Skip or Start playing ends it
 * (finishRun): StartActivity then starts the app as on any start, or, opened over the library, the library shows.
 * <p>
 * At its start, in the background: the person's profile (Profiles.sync, as the library's first load does: Make it
 * yours writes that person's settings) and the server's check (ServerCheck), which the pages read from here.
 */
public class WelcomeActivity extends TvActivity {

    /** Opened over the library (its safety net): the end only closes this screen. */
    static final String EXTRA_OVER_LIBRARY = "overLibrary";

    // ---- what the pages share ---------------------------------------------------------------------------------------
    Store store;
    LibraryUi ui;
    /** The step header; each page draws it with steps.bar(...). */
    SetupSteps steps;
    /** The server in use, its short name (step 1's answer) and the person signed in (null until known). */
    Store.Server server;
    String serverName, person;
    /** The server's check (null until it answered). */
    ServerCheck.Status status;

    private boolean overLibrary;
    private FrameLayout root, col;
    private View hintsBar;
    private WelcomePage page;
    private int step = FirstRun.NONE;
    private View primary;
    private final Map<String, View> keyed = new HashMap<>();

    @Override
    public boolean turns() { return true; }

    /** No Back bar upright: the step header is the top of the page, and Android's own Back stays. */
    @Override
    String backTitle() { return null; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        overLibrary = getIntent().getBooleanExtra(EXTRA_OVER_LIBRARY, false);
        server = store.active();
        int owed = FirstRun.owed(this);
        if (server == null || owed == FirstRun.NONE) { // (nothing to do here: the app's own start)
            if (!overLibrary) startActivity(new Intent(this, StartActivity.class));
            finish();
            return;
        }
        serverName = server.displayName();
        Profiles.Profile p = Profiles.active(this);
        person = p != null && p.name != null && !p.name.isEmpty() ? p.name : null;
        ui = new LibraryUi(this);
        steps = new SetupSteps(this, ui);
        if (Device.tv(this)) Ui.immersive(this); else Device.edges(getWindow());
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        root.setClipChildren(false);
        col = new FrameLayout(this);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.contentHeight(), Gravity.TOP));
        setContentView(root);
        step(owed);
        DebugLog.add(this, DebugLog.EVENT, "First run: step " + owed + " on " + serverName);

        // the person's profile first (Make it yours writes their settings), then the server's check
        final Store.Server s = server;
        final android.content.Context app = getApplicationContext();
        Work.SOON.execute(() -> {
            Profiles.sync(app, s, Library.base(s));
            runOnUiThread(() -> {
                if (!alive() || person != null) return;
                Profiles.Profile now = Profiles.active(this);
                if (now != null && now.name != null && !now.name.isEmpty()) learned(now.name);
            });
        });
        check(null);
    }

    @Override
    protected void onDestroy() {
        if (page != null) page.gone();
        page = null;
        super.onDestroy();
    }

    // ---- the steps --------------------------------------------------------------------------------------------------

    /** The step showing: FirstRun.CHECK, YOURS or TOUR. */
    int step() { return step; }

    /** Shows step s (FirstRun.CHECK, YOURS or TOUR): the page before it goes, the new one takes the focus. */
    void step(int s) {
        if (FirstRun.known(s) == FirstRun.NONE) return;
        step = s;
        show(null);
        FirstRun.reached(this, s);
    }

    /** The same page made again (a new accent colours it everywhere), the focus kept on focusKey (SettingsActivity.rebuild). */
    void rebuild(String focusKey) {
        if (page == null) return;
        if (steps != null) steps.restyle();
        show(focusKey);
    }

    private void show(String focusKey) {
        if (page != null) page.gone();
        col.removeAllViews();
        keyed.clear();
        primary = null;
        page = pageFor(step);
        View v = page.build(this);
        col.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        hints();
        View f = focusKey == null ? null : keyed.get(focusKey);
        if (f == null) f = primary;
        if (f != null) f.requestFocus();
    }

    private WelcomePage pageFor(int s) {
        if (s == FirstRun.YOURS) return new WelcomeYours();
        if (s == FirstRun.TOUR) return new WelcomeTour();
        return new WelcomeCheck();
    }

    /**
     * A page's column, header first: on a TV inside the safe area (Look.safeX / safeY: the header at 96 / 54), upright
     * Look.edge from the sides and 88 from the top. placeColumn lays it out again after a turn.
     */
    android.widget.LinearLayout column() {
        android.widget.LinearLayout c = new android.widget.LinearLayout(this);
        c.setOrientation(android.widget.LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        placeColumn(c);
        return c;
    }

    void placeColumn(View c) {
        boolean n = Look.narrow(this);
        int side = ui.px(Look.safeX(this, Look.edge(this))), top = ui.px(Look.safeY(this, n ? 88 : 54));
        c.setPadding(side, top, side, ui.px(Look.safeY(this, 40)));
    }

    /** The page's one purple button: it takes the focus first. */
    void primary(View v) { primary = v; }

    /** A place the focus can be kept on over a rebuild (an accent swatch: "acc_2"); SettingsKit.Keys. */
    void key(String k, View v) { if (k != null && v != null) keyed.put(k, v); }

    /** The hints bar again, from the page's hints() (a TV; a phone has none). */
    void hints() {
        if (hintsBar != null) root.removeView(hintsBar);
        hintsBar = null;
        String[] pairs = page == null ? null : page.hints();
        if (pairs == null || pairs.length < 2) return;
        hintsBar = ui.hints(pairs);
        String note = page.hintsNote();
        if (note != null && hintsBar instanceof LinearLayout) { // on the hints line, at the safe area's right
            LinearLayout bar = (LinearLayout) hintsBar;
            bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            bar.addView(ui.text(note, 19, Look.DIM, 400), LibraryUi.wrap());
        }
        root.addView(hintsBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(Look.HINTS_H), Gravity.BOTTOM));
    }

    /**
     * The end (Skip or Start playing): nothing more is owed; the app's start follows (the start screen, an unfinished
     * Add someone undone, the debug hooks), or the library under this screen shows.
     */
    void finishRun() {
        if (isFinishing()) return; // a second press (a double tap, Skip then Next) before the window went
        FirstRun.done(this);
        DebugLog.add(this, DebugLog.EVENT, "First run: done");
        if (!overLibrary) startActivity(new Intent(this, StartActivity.class));
        finish();
    }

    // ---- the server's check -----------------------------------------------------------------------------------------

    /** Check again (Check's "Check again"): past ServerCheck's 20 s wait; done runs on the main thread once it answered. */
    void recheck(Runnable done) {
        ServerCheck.forget();
        check(done);
    }

    private void check(final Runnable done) {
        ServerCheck.refresh(this, server, () -> {
            checked();
            if (done != null) done.run();
        });
        // a check from the last 20 s is not asked again (and says nothing): its answer is the one
        ServerCheck.Status had = ServerCheck.status(server);
        if (had != null && !had.running) {
            checked();
            if (done != null) done.run();
        }
    }

    private void checked() {
        if (!alive()) return;
        status = ServerCheck.status(server);
        if (status != null && status.user != null && !status.user.isEmpty()) learned(status.user);
        else if (page != null) page.changed();
    }

    /** Who is signed in, now known: the header's step 2 and the page. */
    private void learned(String name) {
        person = name;
        if (steps != null) steps.answer(SetupSteps.SIGN_IN, name);
        if (page != null) page.changed();
    }

    // ---- keys, Back and turning ---------------------------------------------------------------------------------------

    @Override
    protected boolean keys(KeyEvent e) {
        if (page != null && page.key(e)) return true;
        return super.keys(e);
    }

    @Override
    public void onBackPressed() {
        if (page != null && page.back()) return;
        // out of the app: the step stays owed, the next start comes back to it. Over the library (after RomM's website
        // sign-in) closing this would land in a working library with the step still owed, so the app goes to the back.
        if (overLibrary) moveTaskToBack(true);
        else super.onBackPressed();
    }

    @Override
    protected void onResize(int form, boolean newForm) {
        if (steps != null) steps.arrange();
        if (page != null) page.arrange(form, newForm);
    }
}
