package com.yosemite.arcade;

import android.app.Application;
import android.os.StrictMode;

/**
 * The first code the process runs. It has the app's own crashes and freezes written to the event log (CrashLog),
 * and, while Debug mode is on, has Android write the app's own
 * bad habits to the log, so a test session finds them before a player does: a network call on the main
 * thread (the screen freezes while it waits), a stream or socket that is never closed, a screen that is
 * still held in memory after it closed (a leak, and this TV is 32-bit).
 *
 * Log only: nothing is blocked and nothing changes for players. With Debug mode off, nothing is watched.
 * Read them with `adb logcat -s StrictMode`; tests\device\after-release.ps1 counts them.
 */
public final class ArcadeApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this); // first: a crash anywhere after this is in the event log
        Witness.init(this); // (before any screen asks which address answers: the first one does so as it is made)
        Prefs.wipeWebIfAsked(this); // (after a Reset: before anything opens a web view)
        try { boolean debug = new Store(this).debug(); watch(debug); PadBridge.fakePads = debug; } catch (Exception ignored) { }
        try { Look.loadEdges(this); } catch (Exception ignored) { } // a TV's safe line (Screen edges), before any screen is built
        handHeld();
        try { AppIcon.watch(this); } catch (Exception ignored) { } // the launcher's icon follows the accent once the app is left
        UiPrefs.region = UiPrefs.preferredRegionName(this);
    }

    /**
     * Android says memory is short (S12): the covers kept in memory go first; they come back from the disk copy
     * as screens need them. Also when the app is in the background, so it is the last to be closed.
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // (not at UI_HIDDEN: going to another app for a moment shouldn't make every cover load again)
        if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) Library.trimMemory();
    }

    /** A phone or tablet: notifications follow which of our screens is up, none are left for someone else (a profile
     *  switch starts this process again), and messages kept for someone away go when they are on. Nothing on a TV. */
    private void handHeld() {
        try {
            if (Device.tv(this)) { shareTarget(false); return; }
            registerActivityLifecycleCallbacks(Notify.WATCH);
            Notify.clearOthers(this);
            Outbox.init(this); // messages that wait for someone go once they are on
            shareTarget(true);
        } catch (Exception ignored) { }
    }

    /**
     * A friend's invite link shared or tapped in another app comes to us (LinkActivity): a game's to Join, a server's
     * to InviteActivity. On in the manifest, so it works before the app was first opened; a TV turns it off (rule 16).
     */
    private void shareTarget(boolean on) {
        android.content.ComponentName link = new android.content.ComponentName(this, LinkActivity.class);
        android.content.pm.PackageManager pm = getPackageManager();
        int want = on ? android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED : android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        if (pm.getComponentEnabledSetting(link) != want) pm.setComponentEnabledSetting(link, want, android.content.pm.PackageManager.DONT_KILL_APP);
    }

    /**
     * Debug mode went on or off (Store.setDebug). Call on the main thread. The watch, and whether every web view's
     * page is open to chrome://inspect: one switch for the whole process, which the website view and a phone's
     * controller only ever set as they open, so turned off with Debug mode it stayed open until the app restarted
     * (WL-D18). Not at start: that would load the web view with every start; each web view sets it as it opens.
     */
    static void strict(boolean on) {
        watch(on);
        try { android.webkit.WebView.setWebContentsDebuggingEnabled(on); } catch (Throwable ignored) { /* no web view on this device */ }
    }

    /** Call on the main thread: the thread half of the watch belongs to the thread that sets it. */
    private static void watch(boolean on) {
        if (!on) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX);
            StrictMode.setVmPolicy(StrictMode.VmPolicy.LAX);
            return;
        }
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                .detectNetwork()
                .penaltyLog()
                .build());
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build());
    }
}
