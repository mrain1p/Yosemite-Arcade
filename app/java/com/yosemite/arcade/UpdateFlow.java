package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;

import java.io.File;
import java.lang.ref.WeakReference;

/**
 * The one update download and its hand-over to Android's installer (Settings › Updates & about). It outlives the
 * screen that started it: the Settings screen in front now hears its progress and its end (ST-D7), and a file already
 * downloaded and checked is not downloaded again. The check for a newer version is the screen's own (Updates.check).
 */
final class UpdateFlow {

    private UpdateFlow() { }

    /** The screen that shows the download: its status line and its install button. */
    interface Screen {
        Activity activity();
        /** What the download says now (progress, the installer's step, or why it stopped). Main thread. */
        void say(String s);
        /** The install button's words, and whether it can be pressed. Main thread. */
        void button(String words, boolean enabled);
    }

    private static volatile boolean downloading;
    private static volatile String status;  // what it says now (null: nothing running or said)
    private static volatile File readyApk;  // downloaded and checked, waiting for the installer
    private static volatile String readyFor;
    private static WeakReference<Screen> screen = new WeakReference<>(null);

    /** s is the Settings screen in front now (onResume): the download tells it. */
    static void showing(Screen s) { screen = new WeakReference<>(s); }

    /** What a download under way says now, or null when none runs. */
    static String running() { return downloading ? status : null; }

    static boolean downloading() { return downloading; }

    /** The install button's words for r. */
    static String buttonWords(Updates.Result r) {
        return downloading ? "Downloading…" : readyApk != null && r.latest.equals(readyFor) ? "Install " + r.latest : "Download and install";
    }

    /** The screen to tell about the download, if one is still up. */
    private static Screen screen() {
        Screen s = screen.get();
        Activity a = s == null ? null : s.activity();
        return !Ui.alive(a) ? null : s;
    }

    private static void say(String s) {
        status = s;
        Screen to = screen();
        if (to != null) to.activity().runOnUiThread(() -> to.say(s));
    }

    /** Download the release APK and hand it to Android's installer (a copy already checked goes straight there). */
    static void install(Screen from, Updates.Result r) {
        showing(from);
        File ready = readyApk;
        if (ready != null && ready.exists() && r.latest.equals(readyFor)) { openInstaller(from, r, ready); return; }
        if (downloading) return; // a rebuilt screen's button, or another Settings screen, is already downloading it
        downloading = true;
        from.button("Downloading…", false);
        say("Downloading " + r.latest + "…");
        final android.content.Context app = from.activity().getApplicationContext();
        new Thread(() -> {
            File apk = null;
            String problem = null;
            try {
                apk = Updates.download(r.apkUrl, new File(app.getCacheDir(), "updates"),
                        pct -> say("Downloading " + r.latest + "…  " + pct + "%"));
                problem = apk == null ? null : Updates.verify(app, apk, r.sumUrl);
                if (problem != null) apk.delete();
            } finally {
                if (apk != null && problem == null) { readyApk = apk; readyFor = r.latest; }
                downloading = false;
            }
            final File got = problem == null ? apk : null;
            final String said = apk == null ? "The download didn't finish. Try again." : problem;
            status = said;
            Screen to = screen();
            if (to != null) to.activity().runOnUiThread(() -> ended(to, r, got, said));
        }, "arcade-update-dl").start();
    }

    /** The download ended (on the Settings screen in front now, whichever started it). */
    private static void ended(Screen s, Updates.Result r, File got, String said) {
        s.button(got != null ? "Install " + r.latest : "Download and install", true);
        if (said != null) { s.say(said); return; }
        openInstaller(s, r, got);
    }

    /**
     * How the installer is opened: in our own task, never a new one. The file (and so its address) is the same for every
     * update, so with FLAG_ACTIVITY_NEW_TASK Android found the installer's task left over from the update before, with
     * the very same intent, and only brought it to the front, where it closed (0.27.51 on the Google TV: "Opening the
     * installer…" and nothing; the second press worked, the old task gone by then).
     */
    static final int INSTALLER_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION;

    private static void openInstaller(Screen s, Updates.Result r, File apk) {
        Activity a = s.activity();
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            // Android asks once per app: let Yosemite Arcade install its own updates, then come back
            s.say("Checked and ready. Allow Yosemite Arcade to install apps on the next screen, then press Back and choose Install " + r.latest + ".");
            try {
                a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        android.net.Uri.parse("package:" + a.getPackageName())));
                return;
            } catch (Exception ignored) { /* some TVs have no such screen: the installer asks instead */ }
        }
        s.say("Checked: genuine Yosemite Arcade " + r.latest + ". Opening the installer…");
        android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(a, a.getPackageName() + ".files", apk);
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(INSTALLER_FLAGS);
        try { a.startActivity(i); }
        catch (Exception e) { s.say(Device.hereCap(a) + " couldn't open the installer: " + e.getMessage()); }
    }
}
