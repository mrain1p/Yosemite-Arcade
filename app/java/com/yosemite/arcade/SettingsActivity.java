package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The app's settings. Changes are saved as they're made; the player rebuilds
 * itself on return when something it depends on changed (Store.revision).
 */
public class SettingsActivity extends TvActivity {

    static final String EXTRA_SECTION = "section";
    private Store store;
    private String section; // null = everything
    private TextView updateStatus;
    private ImageView updateQr;
    private TextView installButton;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        section = getIntent().getStringExtra(EXTRA_SECTION);
    }

    private boolean show(String name) {
        return section == null || section.equals(name);
    }

    private static String sectionTitle(String s) {
        if (s == null) return "Settings";
        switch (s) {
            case "server": return "Server & sign-in";
            case "display": return "Display";
            case "controller": return "Controllers & players";
            case "streaming": return "Streaming";
            case "sound": return "Sound";
            case "about": return "Updates & about";
            default: return "Settings";
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        render(); // reflect changes made on the servers screen
    }

    private void render() {
        LinearLayout col = Ui.page(this);
        col.addView(Ui.title(this, sectionTitle(section)));

        // ---- server
        if (show("server")) {
            col.addView(Ui.heading(this, "Server"));
            Store.Server s = store.active();
            String where = s == null ? "None" : s.name + "   ·   " + (s.local != null ? "home " + Romm.shortForm(s.local) : "")
                    + (s.local != null && s.remote != null ? "   /   " : "") + (s.remote != null ? "away " + Romm.shortForm(s.remote) : "");
            TextView servers = Ui.button(this, "Servers:  " + where, v -> startActivity(new Intent(this, ServersActivity.class)));
            col.addView(servers);
            col.addView(Ui.button(this, "Sign out", v -> Ui.dialog(this, "Sign out?")
                    .setMessage("Signs this TV out of RomM. You'll sign in again with your phone or the remote.")
                    .setPositiveButton("Sign out", (d, w) -> {
                        CookieManager.getInstance().removeAllCookies(ok -> CookieManager.getInstance().flush());
                        store.touch(); // the player reloads on return
                        Toast.makeText(this, "Signed out", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Cancel", null).show()));
            col.addView(Ui.button(this, "Sign in with a code (approve this TV from your phone)",
                    v -> startActivity(new Intent(this, SignInActivity.class))));
            if (s != null && store.token(s.id) != null) {
                col.addView(Ui.button(this, "Forget this TV's code sign-in", v -> {
                    store.setToken(s.id, null);
                    Auth.load(this);
                    Toast.makeText(this, "This TV's code sign-in was removed", Toast.LENGTH_SHORT).show();
                }));
            }
            col.addView(Ui.choice(this, "When Arcade TV starts", new String[]{"Arcade TV library", "RomM", "This settings screen"},
                    store.startScreen(), store::setStartScreen));
            col.addView(Ui.text(this, "The library is Arcade TV's own home: your consoles, collections and games. From RomM you "
                    + "always come back by holding Back (or Select on a controller).", 14, Ui.MUTED));
        }

        // ---- display
        if (show("display")) {
            col.addView(Ui.heading(this, "Display"));
            col.addView(Ui.choice(this, "TV layout", Store.LAYOUT_NAMES,
                    Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2), i -> store.setLayoutWidth(Store.LAYOUTS[i])));
            col.addView(Ui.text(this, "How much of RomM fits on screen. Standard suits most TVs; Large and Extra large have bigger text "
                    + "and fit less, Small fits the most.", 14, Ui.MUTED));
            col.addView(Ui.toggle(this, "TV performance mode", store.perf(), store::setPerf));
            col.addView(Ui.text(this, "Turns off RomM's blur effects and animations, which are slow on TV hardware. "
                    + "Faster menus and pictures; the stream itself is unaffected.", 14, Ui.MUTED));
            col.addView(Ui.toggle(this, "1080p picture on 4K TVs", store.hd1080(), on -> {
                store.setHd1080(on);
                Ui.applyDisplayMode(this);
            }));
            col.addView(Ui.text(this, "While Arcade TV is on screen, the TV gets a 1080p picture instead of 4K: a quarter of "
                    + "the pixels to draw, which keeps menus and in-browser games smooth. The TV may go dark for a moment "
                    + "when it switches. Leaving the app returns to the TV's own picture.", 14, Ui.MUTED));
            col.addView(Ui.choice(this, "Picture cache", Store.PICTURE_CACHE_NAMES,
                    Store.indexOf(Store.PICTURE_CACHE, store.pictureCacheMb(), 3), i -> {
                        store.setPictureCacheMb(Store.PICTURE_CACHE[i]);
                        ImageCache.shared(this);
                    }));
            final TextView clear = Ui.button(this, "Clear picture cache", null);
            clear.setOnClickListener(v -> new Thread(() -> {
                ImageCache.shared(this).clear();
                runOnUiThread(() -> clear.setText("Clear picture cache   (now empty)"));
            }).start());
            col.addView(clear);
            new Thread(() -> {
                long mb = ImageCache.shared(this).usedBytes() / (1024 * 1024);
                runOnUiThread(() -> clear.setText("Clear picture cache   (using " + mb + " MB)"));
            }).start();
            col.addView(Ui.text(this, "Keeps game covers and screenshots on this TV so they appear instantly, shared by "
                    + "your home and away addresses. Covers update automatically when RomM changes them.", 14, Ui.MUTED));
        }

        // ---- controller
        if (show("controller")) {
            col.addView(Ui.heading(this, "Controller"));
            col.addView(Ui.button(this, "Players (who is Player 1-4)", v -> startActivity(new Intent(this, PlayersActivity.class))));
            col.addView(Ui.button(this, "Test a controller", v -> startActivity(new Intent(this, ControllerTestActivity.class))));
            col.addView(Ui.toggle(this, "Controller rumble", store.rumble(), store::setRumble));
            col.addView(Ui.toggle(this, "Controller bridge", store.bridge(), store::setBridge));
            col.addView(Ui.text(this, "Passes controllers to RomM and its stream player directly. Leave it on unless "
                    + "a controller misbehaves and you want to compare.", 14, Ui.MUTED));
            col.addView(Ui.text(this, "On a game: A opens it, Y starts it, X (or hold OK on the remote) shows its buttons.\n"
                    + "Hold Select: Arcade TV menu (in a game: the game menu). A quick tap of Select works as usual.\n"
                    + "Also, on controllers that have them: L3 Arcade TV menu · R3 Quick settings · L3 + R3 game menu.\n"
                    + "On the remote, hold Back for the Arcade TV menu or game menu.", 14, Ui.MUTED));
        }

        // ---- streaming
        if (show("streaming")) {
            col.addView(Ui.heading(this, "Streaming"));
            col.addView(Ui.choice(this, "Keep a game running in the background for", Store.GRACE_NAMES,
                    Store.indexOf(Store.GRACE, store.graceMinutes(), 1), i -> store.setGraceMinutes(Store.GRACE[i])));
            col.addView(Ui.text(this, "If you leave the app mid-game, RomM saves and frees the server after this long. "
                    + "Come back sooner and you carry on playing.", 14, Ui.MUTED));
            col.addView(Ui.toggle(this, "Arcade TV's own stream player", store.nativeStreams(), store::setNativeStreams));
            col.addView(Ui.text(this, "Plays streams natively: less delay, sound in sync, smoother picture. Off: RomM's web "
                    + "player. If the native player can't start a game, RomM's player takes over by itself.", 14, Ui.MUTED));
            col.addView(Ui.toggle(this, "Stream stats on screen", store.stats(), store::setStats));
            col.addView(Ui.text(this, "Frame rate, delay, data rate and dropped frames in the corner during a game.", 14, Ui.MUTED));
            col.addView(Ui.button(this, "Test connection", v -> startActivity(new Intent(this, ConnectionTestActivity.class))));
        }

        // ---- sound
        if (show("sound")) {
            col.addView(Ui.heading(this, "Sound"));
            col.addView(Ui.toggle(this, "Navigation sounds", store.sounds(), store::setSounds));
            String music = store.musicUrl();
            col.addView(Ui.button(this, "Background music:  " + (music.isEmpty() ? "Off" : Romm.shortForm(music)), v -> editMusic()));
            col.addView(Ui.text(this, "Plays an internet radio or audio address quietly while you browse (never during a game). "
                    + "Your SUB/WAVE station works here.", 14, Ui.MUTED));
        }

        // ---- about
        if (show("about")) {
            col.addView(Ui.heading(this, "About"));
            col.addView(Ui.text(this, "Arcade TV " + BuildInfo.VERSION, 16, Ui.TEXT));
            col.addView(Ui.button(this, "This TV  ·  why it's fast or slow", v -> startActivity(new Intent(this, DeviceCheckActivity.class))));
            col.addView(Ui.button(this, "Recent errors & events  (" + DebugLog.errorCount(this) + " errors)",
                    v -> startActivity(new Intent(this, DebugActivity.class))));
            col.addView(Ui.toggle(this, "Debug mode", store.debug(), store::setDebug));
            boolean fire = DeviceCheckActivity.isFireTv(this);
            col.addView(Ui.text(this, "Records every press and page change in the list above, and lets a computer on your "
                    + "network inspect RomM running on this TV. Slows things a little: turn it off when you're done.\n"
                    + (fire
                    ? "1. On the Fire TV: Settings › My Fire TV › About, press OK on the device name 7 times; then "
                    + "Settings › My Fire TV › Developer options › ADB debugging: On.\n"
                    + "2. On the computer: adb connect <Fire TV address>:5555 (Settings › My Fire TV › About › Network "
                    + "shows the address), and allow it on the TV.\n"
                    : "1. On the TV: Settings › System › About, press OK on \"Android TV OS build\" 7 times; then "
                    + "Settings › System › Developer options › Wireless debugging: On (or USB debugging).\n"
                    + "2. On the computer: adb pair / adb connect with the address shown there, and allow it on the TV.\n")
                    + "3. Open chrome://inspect in Chrome: Arcade TV's page appears under the TV.",
                    14, Ui.MUTED));
            col.addView(Ui.button(this, "Check for updates", v -> checkUpdates()));
            updateStatus = Ui.text(this, "", 15, Ui.MUTED);
            col.addView(updateStatus);
            installButton = Ui.button(this, "", null);
            installButton.setVisibility(android.view.View.GONE);
            col.addView(installButton);
            updateQr = new ImageView(this);
            col.addView(updateQr, new LinearLayout.LayoutParams(Ui.dp(this, 180), Ui.dp(this, 180)));
            updateQr.setVisibility(android.view.View.GONE);
            col.addView(Ui.button(this, "Reset Arcade TV", v -> Ui.dialog(this, "Reset everything?")
                    .setMessage("Removes all servers, settings and sign-ins from this TV, and starts setup again.")
                    .setPositiveButton("Reset", (d, w) -> reset())
                    .setNegativeButton("Cancel", null).show()));
        }

        View firstFocus = col.findFocus();
        for (int i = 0; i < col.getChildCount() && firstFocus == null; i++) {
            View c = col.getChildAt(i);
            if (c.isFocusable()) firstFocus = c;
        }
        if (firstFocus != null) firstFocus.requestFocus();
    }

    private void checkUpdates() {
        updateStatus.setText("Checking…");
        new Thread(() -> {
            Updates.Result r = Updates.check();
            store.setLastUpdateCheck(System.currentTimeMillis());
            runOnUiThread(() -> {
                if (r.error != null) { updateStatus.setText(r.error); return; }
                if (!r.newer) { updateStatus.setText("You're up to date (" + BuildInfo.VERSION + ")."); return; }
                String url = r.apkUrl != null ? r.apkUrl : r.pageUrl;
                updateStatus.setText("Version " + r.latest + " is available.");
                if (r.apkUrl != null) {
                    installButton.setText("Download and install " + r.latest);
                    installButton.setOnClickListener(v -> install(r));
                    installButton.setVisibility(android.view.View.VISIBLE);
                    installButton.requestFocus();
                } else {
                    updateStatus.setText("Version " + r.latest + " is available. Scan to download it, or open "
                            + url + " in the Downloader app.");
                    updateQr.setImageBitmap(Ui.qr(url, Ui.dp(this, 180)));
                    updateQr.setVisibility(android.view.View.VISIBLE);
                }
            });
        }, "arcade-updates").start();
    }

    private void editMusic() {
        final android.widget.EditText in = Ui.input(this, "https://… (leave empty for off)", store.musicUrl());
        LinearLayout box = Ui.dialogBox(this);
        box.addView(Ui.text(this, "An internet radio or audio stream address. Leave empty to turn music off.", 14, Ui.MUTED));
        box.addView(in);
        Ui.dialog(this, "Background music").setView(box)
                .setPositiveButton("Save", (d, w) -> { store.setMusicUrl(in.getText().toString()); render(); })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
    }

    /** Download the release APK and hand it to Android's installer. */
    private void install(Updates.Result r) {
        installButton.setEnabled(false);
        updateStatus.setText("Downloading " + r.latest + "…");
        new Thread(() -> {
            java.io.File apk = Updates.download(r.apkUrl, new java.io.File(getCacheDir(), "updates"),
                    pct -> runOnUiThread(() -> updateStatus.setText("Downloading " + r.latest + "…  " + pct + "%")));
            String problem = apk == null ? null : Updates.verify(this, apk, r.sumUrl);
            if (problem != null) apk.delete();
            runOnUiThread(() -> {
                installButton.setEnabled(true);
                if (apk == null) { updateStatus.setText("The download didn't finish. Try again."); return; }
                if (problem != null) { updateStatus.setText(problem); return; }
                if (android.os.Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                    // Android asks once per app: let Arcade TV install its own updates, then come back
                    updateStatus.setText("Checked and ready. Allow Arcade TV to install apps on the next screen, "
                            + "then press Back and choose Download and install again.");
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                android.net.Uri.parse("package:" + getPackageName())));
                        return;
                    } catch (Exception ignored) { /* some TVs have no such screen: the installer asks instead */ }
                }
                updateStatus.setText("Checked: genuine Arcade TV " + r.latest + ". Opening the installer…");
                android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
                Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(i); }
                catch (Exception e) { updateStatus.setText("This TV couldn't open the installer: " + e.getMessage()); }
            });
        }, "arcade-update-dl").start();
    }

    private void reset() {
        store.resetAll();
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        WebStorage.getInstance().deleteAllData();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }
}
