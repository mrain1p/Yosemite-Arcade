package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

/**
 * The first run's steps after the sign-in: Check, Make it yours and the Tour (design/first-run-build.md), all in
 * WelcomeActivity. What this device still owes is one value in Store (firstRunOwed): an owed step, never a done one,
 * so an install from before the first run never sees it.
 * <ul>
 * <li>Owed from the first-run screen (StartActivity.setup) and from an invite on a device with no server yet
 *     (InviteActivity), never by Add someone: a second person gets none of it.</li>
 * <li>A sign-in started while it is owed carries EXTRA (tag), and SignInActivity then never shows the typed code.</li>
 * <li>Opened once signed in (open): from StartActivity after the sign-in and at its start, from InviteActivity, and from
 *     the library after a signed-in load (the safety net for the website sign-in and a Share before the first start).</li>
 * <li>Each step reached is kept (reached), so a run closed half-way goes on from there; Skip or Start playing ends it
 *     (done).</li>
 * </ul>
 */
final class FirstRun {

    private FirstRun() { }

    /** The steps (numbered as SetupSteps counts them; the Tour is the fifth, after the four of the header). */
    static final int NONE = 0, CHECK = 3, YOURS = 4, TOUR = 5;

    /** On a SignInActivity intent only: started while the first run is owed. */
    static final String EXTRA = "firstRun";

    /** The step owed: NONE, CHECK, YOURS or TOUR. */
    static int owed(Context c) { return known(new Store(c).firstRunOwed()); }

    /** A new device is being set up: Check is owed from now on. A step already reached stays. */
    static void owe(Context c) {
        Store s = new Store(c);
        if (s.firstRunDone()) return; // (the only server removed and added again: not a new device)
        int now = known(s.firstRunOwed()), then = afterOwe(now);
        if (then != now) s.setFirstRunOwed(then);
    }

    /** WelcomeActivity shows step (on every step change): a run closed now goes on from it. */
    static void reached(Context c, int step) {
        Store s = new Store(c);
        int now = known(s.firstRunOwed()), then = afterReached(now, step);
        if (then != now) s.setFirstRunOwed(then);
    }

    /** Skip or Start playing: nothing more is owed. */
    static void done(Context c) { Store s = new Store(c); s.setFirstRunOwed(NONE); s.setFirstRunDone(); }

    /** Signed in on the server in use: this device's own token, or RomM's web sign-in. */
    static boolean signedIn(Store s) {
        Store.Server a = s == null ? null : s.active();
        return a != null && (s.token(a.id) != null || Auth.webSignedIn(a));
    }

    /** A sign-in intent, marked as part of the first run while a step is owed (else as it was). */
    static Intent tag(Context c, Intent signIn) {
        if (tags(owed(c))) signIn.putExtra(EXTRA, true);
        return signIn;
    }

    /** SignInActivity: started as part of the first run. */
    static boolean in(Intent i) { return i != null && i.getBooleanExtra(EXTRA, false); }

    /**
     * Owed and signed in: opens WelcomeActivity at the owed step and says true (the caller then gets out of the way).
     * overLibrary: the library is under it, so the end just closes it (else the end starts StartActivity's start).
     */
    static boolean open(Activity a, boolean overLibrary) {
        if (!shouldOpen(owed(a), signedIn(new Store(a)))) return false;
        DebugLog.add(a, DebugLog.EVENT, "First run: the steps after the sign-in open (step " + owed(a) + ")");
        a.startActivity(new Intent(a, WelcomeActivity.class).putExtra(WelcomeActivity.EXTRA_OVER_LIBRARY, overLibrary));
        return true;
    }

    // ---- the rules, plain (tests/unit/FirstRunIsOwedOnce) ------------------------------------------------------------

    /** A stored value as a step: anything unknown is NONE (nothing is shown for a value no version wrote). */
    static int known(int step) { return step == CHECK || step == YOURS || step == TOUR ? step : NONE; }

    /** What owe() leaves: Check when nothing was owed, else the step already reached. */
    static int afterOwe(int now) { return known(now) == NONE ? CHECK : known(now); }

    /** What reached() leaves: the step shown, or what was owed when that isn't a step of the run. */
    static int afterReached(int now, int step) { return known(step) == NONE ? known(now) : step; }

    /** Whether the steps open now: a step owed, and signed in (else the sign-in comes first). */
    static boolean shouldOpen(int owed, boolean signedIn) { return known(owed) != NONE && signedIn; }

    /** Whether a sign-in started now is part of the first run. */
    static boolean tags(int owed) { return known(owed) != NONE; }
}
