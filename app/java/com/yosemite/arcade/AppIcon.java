package com.yosemite.arcade;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * The logo in the player's accent colour (Settings, Accent color). In the app: the mark in the top bar and the
 * Players &amp; controllers mountain ({@link #mark}, {@link #mountain}), read each time a screen is built. Outside it:
 * the app's icon on a phone's launcher and its banner on a TV's home screen. Android takes those from the manifest,
 * so there is one launcher entry per accent colour (activity-alias, all opening StartActivity) and only the chosen
 * one is on.
 * <p>
 * The entry is switched only while no screen of ours is up and nothing waits in the background (a party, a held
 * game: PartyService). Android closes a task when the launcher entry that opened it is turned off: switched while a
 * player is in the app, it would close the app in their hands. So a new colour reaches the launcher once they leave
 * the app, and the app opens anew from the start screen the next time.
 * <p>
 * Pictures: design/logo/build_logo.py (accents), named &lt;name&gt;_&lt;accent id&gt;; purple's are the unsuffixed ones.
 */
final class AppIcon {
    private AppIcon() { }

    /** The launcher entries in the manifest, in UiPrefs.ACCENT_IDS order. Purple's keeps its old name (rule 15). */
    static final String[] ENTRY = {".HomeActivity", ".LauncherBlue", ".LauncherGreen", ".LauncherOrange", ".LauncherPink"};
    /** The one entry the manifest has on. */
    static final int ON_BY_DEFAULT = 0;

    private static final int[] MARK = {R.drawable.logo_mark_small, R.drawable.logo_mark_small_blue,
            R.drawable.logo_mark_small_green, R.drawable.logo_mark_small_orange, R.drawable.logo_mark_small_pink};
    private static final int[] MOUNTAIN = {R.drawable.players_mountain, R.drawable.players_mountain_blue,
            R.drawable.players_mountain_green, R.drawable.players_mountain_orange, R.drawable.players_mountain_pink};

    /** The logo's mark in the accent colour: the top bar. */
    static int mark(Context c) { return MARK[UiPrefs.accent(c)]; }

    /** The logo's mountain in the accent colour, without seats: Players &amp; controllers, the page's quick menu. */
    static int mountain(Context c) { return MOUNTAIN[UiPrefs.accent(c)]; }

    // ---- the launcher entry ----------------------------------------------------------------------------------------

    /** After the last screen of ours stops: long enough that a screen opening another is never taken for leaving. */
    private static final long WAIT_MS = 1500;
    private static int started; // our screens between onStart and onStop, on every device (Notify counts a phone's only)
    private static Handler main;
    private static Context app;
    private static final Runnable SWITCH = () -> { if (app != null) follow(app); };

    /** From ArcadeApp.onCreate: the entry follows the accent once the player leaves the app. */
    static void watch(Application a) {
        app = a.getApplicationContext();
        main = new Handler(Looper.getMainLooper());
        a.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity x) { started++; main.removeCallbacks(SWITCH); }
            @Override public void onActivityStopped(Activity x) {
                if (started > 0) started--;
                if (started == 0) { main.removeCallbacks(SWITCH); main.postDelayed(SWITCH, WAIT_MS); }
            }
            @Override public void onActivityCreated(Activity x, Bundle b) { }
            @Override public void onActivityResumed(Activity x) { }
            @Override public void onActivityPaused(Activity x) { }
            @Override public void onActivitySaveInstanceState(Activity x, Bundle b) { }
            @Override public void onActivityDestroyed(Activity x) { }
        });
    }

    /** The accent's entry on and the others off, if they aren't yet and nothing is in the way now. Main thread. */
    static void follow(Context c) {
        if (started > 0 || PartyService.needed()) return; // a screen is up, or a party or held game waits: next time
        int want = UiPrefs.accent(c);
        try {
            PackageManager pm = c.getPackageManager();
            boolean changed = set(pm, c, want, true); // the new one first: the launcher is never left without the app
            for (int i = 0; i < ENTRY.length; i++) if (i != want) changed |= set(pm, c, i, false);
            if (changed) DebugLog.add(c, DebugLog.EVENT, "App icon: now " + UiPrefs.ACCENT_IDS[want]);
        } catch (Exception e) {
            DebugLog.add(c, DebugLog.EVENT, "App icon: couldn't switch to " + UiPrefs.ACCENT_IDS[want] + " (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** One entry on or off; true if it changed. */
    private static boolean set(PackageManager pm, Context c, int i, boolean on) {
        ComponentName cn = new ComponentName(c.getPackageName(), "com.yosemite.arcade" + ENTRY[i]);
        boolean byDefault = i == ON_BY_DEFAULT;
        if (isOn(pm.getComponentEnabledSetting(cn), byDefault) == on) return false;
        pm.setComponentEnabledSetting(cn, setting(on, byDefault), PackageManager.DONT_KILL_APP);
        return true;
    }

    /** What to store for an entry: the manifest's own value (DEFAULT) wherever it already says so. */
    static int setting(boolean on, boolean onByDefault) {
        if (on == onByDefault) return PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
        return on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    /** Whether an entry with this stored setting is on. */
    static boolean isOn(int setting, boolean onByDefault) {
        return setting == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || (setting == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && onByDefault);
    }
}
