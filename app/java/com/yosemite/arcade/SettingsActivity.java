package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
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
    private TextView updateNotes;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        section = getIntent().getStringExtra(EXTRA_SECTION);
    }

    private boolean show(String name) {
        return name.equals(section);
    }

    private static String sectionTitle(String s) {
        if (s == null) return "Settings";
        switch (s) {
            case "server": return "Server & sign-in";
            case "display": return "Picture";
            case "controller": return "Players & controllers";
            case "streaming": return "Streaming";
            case "web": case "sound": return "RomM website";
            case "about": return "Updates & about";
            default: return "Settings";
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (section == null) home(); else render(); // reflect changes made on other screens
    }

    @Override
    public void onBackPressed() {
        // opened as the start screen (nothing under it): Back goes to the library, the app's home
        if (section == null && isTaskRoot()) startActivity(new Intent(this, LibraryActivity.class));
        super.onBackPressed();
    }

    // ---- settings home: what's connected, and a card per area -------------------------------------

    private int homeFocus;

    private void home() {
        final LibraryUi ui = new LibraryUi(this);
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.setBackgroundColor(LibraryUi.BG);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(ui.px(96), ui.px(56), ui.px(96), ui.px(72));
        sc.setFillViewport(true);
        sc.addView(col, new android.widget.ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sc);

        TextView eye = ui.text("ARCADE TV " + BuildInfo.VERSION, 18, LibraryUi.EYEBROW, true);
        eye.setLetterSpacing(0.16f);
        col.addView(eye);
        TextView title = ui.text("Settings", 64, LibraryUi.TEXT, true);
        title.setLetterSpacing(-0.02f);
        col.addView(title);

        Store.Server s = store.active();
        String name = s == null ? "No server" : s.displayName();
        String where = s == null ? "" : (Library.known(s) == null ? "" : Library.atHome() ? "  \u00b7  on your home network" : "  \u00b7  away from home");
        TextView status = ui.text(name + where, 24, LibraryUi.MUTED, false);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(6);
        sl.bottomMargin = ui.px(36);
        col.addView(status, sl);

        final java.util.List<View> cards = new java.util.ArrayList<>();
        LinearLayout row = null;
        Object[][] areas = {
                {Icons.USER, "Server & sign-in", s == null ? "Add your RomM server" : "Your server, signing in and out, where Arcade TV starts", "server"},
                {Icons.GAMEPAD, "Players & controllers", "Who is player 1-4, button options, rumble, test a controller", "controller"},
                {Icons.STREAM, "Streaming", "Arcade TV's stream player, stats, connection test", "streaming"},
                {Icons.DISPLAY, "Picture", "1080p on 4K TVs, picture cache", "display"},
                {Icons.SERVER, "RomM website", "Open it, and how it looks and sounds on this TV", "web"},
                {Icons.UPDATE, "Updates & about", "New versions, this TV, recent errors"
                        + (DebugLog.errorCount(this) > 0 ? " (" + DebugLog.errorCount(this) + ")" : ""), "about"},
        };
        for (int i = 0; i < areas.length; i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rl.bottomMargin = ui.px(24);
                col.addView(row, rl);
            }
            final String sec = (String) areas[i][3];
            final int idx = i;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(ui.px(32), ui.px(30), ui.px(32), ui.px(30));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0xFF24123D, 0xFF140A22});
            bg.setCornerRadius(ui.px(24));
            card.setBackground(bg);
            card.setForeground(ui.ring(24));
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(Icons.line((String) areas[i][0], LibraryUi.EYEBROW, 1.8f));
            card.addView(icon, new LinearLayout.LayoutParams(ui.px(44), ui.px(44)));
            TextView t = ui.text((String) areas[i][1], 30, LibraryUi.TEXT, true);
            LinearLayout.LayoutParams tl = LibraryUi.wrap();
            tl.topMargin = ui.px(20);
            card.addView(t, tl);
            TextView d = ui.text((String) areas[i][2], 19, LibraryUi.MUTED, false);
            d.setLineSpacing(0, 1.15f);
            LinearLayout.LayoutParams dl = LibraryUi.wrap();
            dl.topMargin = ui.px(8);
            card.addView(d, dl);
            ui.clickable(card, () -> { homeFocus = idx; startActivity(new Intent(this, SettingsActivity.class).putExtra(EXTRA_SECTION, sec)); });
            ui.lift(card, 1.03f);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ui.px(236), 1);
            if (i % 3 > 0) cl.leftMargin = ui.px(24);
            row.addView(card, cl);
            cards.add(card);
        }
        TextView back = ui.text("B or Back: your library", 18, LibraryUi.DIM, false);
        col.addView(back);
        cards.get(Math.max(0, Math.min(homeFocus, cards.size() - 1))).requestFocus(); // back where you were
    }

    private void render() {
        LinearLayout col = Ui.page(this);
        col.addView(Ui.title(this, sectionTitle(section)));

        // ---- server
        if (show("server")) {
            col.addView(Ui.heading(this, "Server"));
            Store.Server s = store.active();
            String where = s == null ? "None" : s.displayName() + "   ·   " + (s.local != null ? "home " + Romm.shortForm(s.local) : "")
                    + (s.local != null && s.remote != null ? "   /   " : "") + (s.remote != null ? "away " + Romm.shortForm(s.remote) : "");
            TextView servers = Ui.button(this, "Servers:  " + where, v -> startActivity(new Intent(this, ServersActivity.class)));
            col.addView(servers);
            col.addView(Ui.button(this, "Sign out", v -> Ui.dialog(this, "Sign out?")
                    .setMessage("Signs this TV out of RomM. You'll sign in again with your phone or the remote.")
                    .setPositiveButton("Sign out", (d, w) -> {
                        Auth.signOut(this); // RomM's web sign-in and this TV's code sign-in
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
            col.addView(Ui.choice(this, "When Arcade TV starts", new String[]{"Your library", "The RomM website", "Settings"},
                    store.startScreen(), store::setStartScreen));
            col.addView(Ui.note(this, "The library is Arcade TV's home: your consoles, collections and games."));
            col.addView(Ui.heading(this, "Start over"));
            col.addView(Ui.button(this, "Reset Arcade TV", v -> {
                android.app.AlertDialog d = Ui.dialog(this, "Reset everything?")
                        .setMessage("Removes all servers, settings and sign-ins from this TV, and starts setup again.")
                        .setPositiveButton("Reset", (dd, w) -> reset())
                        .setNegativeButton("Cancel", null).show();
                android.widget.Button cancel = d.getButton(android.content.DialogInterface.BUTTON_NEGATIVE);
                if (cancel != null) cancel.requestFocus(); // a stray OK must not wipe the TV
            }));
        }

        // ---- display
        if (show("display")) {
            col.addView(Ui.heading(this, "Picture"));
            col.addView(Ui.toggle(this, "1080p picture on 4K TVs", store.hd1080(), on -> {
                store.setHd1080(on);
                Ui.applyDisplayMode(this);
            }));
            col.addView(Ui.note(this, "While Arcade TV is on screen, the TV gets a 1080p picture instead of 4K: a quarter of "
                    + "the pixels to draw, which keeps menus and in-browser games smooth. The TV may go dark for a moment "
                    + "when it switches. Leaving the app returns to the TV's own picture."));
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
            col.addView(Ui.note(this, "Keeps game covers and screenshots on this TV so they appear instantly, shared by "
                    + "your home and away addresses. Covers update automatically when RomM changes them."));
        }

        // ---- controller
        if (show("controller")) {
            col.addView(Ui.heading(this, "Controller"));
            col.addView(Ui.button(this, "Players (who is Player 1-4)", v -> startActivity(new Intent(this, PlayersActivity.class))));
            col.addView(Ui.button(this, "Test a controller", v -> startActivity(new Intent(this, ControllerTestActivity.class))));
            col.addView(Ui.toggle(this, "Controller rumble", store.rumble(), store::setRumble));
            col.addView(Ui.note(this, "In Arcade TV's own screens a controller works like the remote: A opens, B goes back, "
                    + "LB / RB switch tabs, Y on a game starts it. In a game, hold Select (or hold Back on the remote) for the game menu."));
        }

        // ---- streaming
        if (show("streaming")) {
            col.addView(Ui.heading(this, "Streaming"));
            col.addView(Ui.toggle(this, "Arcade TV's own stream player", store.nativeStreams(), store::setNativeStreams));
            col.addView(Ui.note(this, "Plays streams natively: less delay, sound in sync, smoother picture. Off: RomM's web "
                    + "player. If the native player can't start a game, RomM's player takes over by itself."));
            col.addView(Ui.toggle(this, "Show games played on this TV to others", store.shareActivity(), store::setShareActivity));
            col.addView(Ui.note(this, "For games that run on this TV itself. Off: nobody on your server sees them. On: they show "
                    + "as \"now playing\" while you play. Streamed games are always shown to the people on your server: RomM "
                    + "announces those itself, and has no setting to hide them."));
            col.addView(Ui.toggle(this, "People on your server can join your games", store.playWithOthers(), store::setPlayWithOthers));
            col.addView(Ui.note(this, "On: a game you start shows up on their Arcade TV (\"Playing now on your server\") and they can "
                    + "join as another player. Off: your games are yours alone. You can also switch it on the start screen "
                    + "of a game, or open a running game to others from its menu."));
            col.addView(Ui.toggle(this, "Stream stats on screen", store.stats(), store::setStats));
            col.addView(Ui.note(this, "Frame rate, delay, data rate and dropped frames in the corner during a game."));
            col.addView(Ui.button(this, "Test connection", v -> startActivity(new Intent(this, ConnectionTestActivity.class))));
        }

        // ---- the RomM website (and RomM's own players): everything that only applies there
        if (show("web") || show("sound")) {
            Store.Server sv = store.active();
            col.addView(Ui.note(this, "RomM's own website, for what Arcade TV's screens don't do: uploads, scanning, editing game info, "
                    + "admin. These settings only apply there and in RomM's own players."));
            col.addView(Ui.button(this, "Open the " + (sv == null ? "RomM" : sv.displayName()) + " website", v ->
                    startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))));
            col.addView(Ui.note(this, "Come back with Hold Back on the remote, or Hold Select on a controller."));
            col.addView(Ui.heading(this, "How it looks"));
            col.addView(Ui.choice(this, "Page size", Store.LAYOUT_NAMES,
                    Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2), i -> store.setLayoutWidth(Store.LAYOUTS[i])));
            col.addView(Ui.note(this, "How much of the page fits on screen. Standard suits most TVs; Large and Extra large have bigger "
                    + "text and fit less, Small fits the most."));
            col.addView(Ui.toggle(this, "Lighter effects", store.perf(), store::setPerf));
            col.addView(Ui.note(this, "Turns off the website's blur effects and animations, which are slow on TV hardware."));
            col.addView(Ui.heading(this, "Sound"));
            col.addView(Ui.toggle(this, "Navigation sounds", store.sounds(), store::setSounds));
            String music = store.musicUrl();
            col.addView(Ui.button(this, "Background music:  " + (music.isEmpty() ? "Off" : Romm.shortForm(music)), v -> editMusic()));
            col.addView(Ui.note(this, "Plays an internet radio or audio address quietly while you browse the website (never during a game)."));
            col.addView(Ui.heading(this, "Controllers and games"));
            if (PageAudio.supported()) {
                col.addView(Ui.toggle(this, "In-browser games: sound through Arcade TV", store.nativeGameSound(), store::setNativeGameSound));
                col.addView(Ui.note(this, "Plays the sound of games that run on this TV through Arcade TV's own output: in step with "
                        + "the picture, no crackle. Off: the web view's own sound, which runs late on TVs."));
            }
            col.addView(Ui.toggle(this, "Pass controllers to the website", store.bridge(), store::setBridge));
            col.addView(Ui.note(this, "Needed for controllers in in-browser games and RomM's own stream player. Leave it on unless a "
                    + "controller misbehaves and you want to compare."));
            col.addView(Ui.choice(this, "RomM's stream player: keep a game running in the background for", Store.GRACE_NAMES,
                    Store.indexOf(Store.GRACE, store.graceMinutes(), 1), i -> store.setGraceMinutes(Store.GRACE[i])));
            col.addView(Ui.note(this, "Only for RomM's own stream player: leave the app mid-game and RomM saves and frees the server "
                    + "after this long. Arcade TV's stream player saves and quits right away."));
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
            col.addView(Ui.note(this, "Records every press and page change in the list above, and lets a computer on your "
                    + "network inspect RomM running on this TV. Slows things a little: turn it off when you're done.\n"
                    + (fire
                    ? "1. On the Fire TV: Settings › My Fire TV › About, press OK on the device name 7 times; then "
                    + "Settings › My Fire TV › Developer options › ADB debugging: On.\n"
                    + "2. On the computer: adb connect <Fire TV address>:5555 (Settings › My Fire TV › About › Network "
                    + "shows the address), and allow it on the TV.\n"
                    : "1. On the TV: Settings › System › About, press OK on \"Android TV OS build\" 7 times; then "
                    + "Settings › System › Developer options › Wireless debugging: On (or USB debugging).\n"
                    + "2. On the computer: adb pair / adb connect with the address shown there, and allow it on the TV.\n")
                    + "3. Open chrome://inspect in Chrome: Arcade TV's page appears under the TV."));
            col.addView(Ui.button(this, "Check for updates", v -> checkUpdates()));
            updateStatus = Ui.text(this, "", 15, Ui.MUTED);
            col.addView(updateStatus);
            updateNotes = Ui.note(this, "");
            updateNotes.setTextColor(Ui.TEXT);
            updateNotes.setVisibility(android.view.View.GONE);
            col.addView(updateNotes);
            installButton = Ui.button(this, "", null);
            installButton.setVisibility(android.view.View.GONE);
            col.addView(installButton);
            updateQr = new ImageView(this);
            col.addView(updateQr, new LinearLayout.LayoutParams(Ui.dp(this, 180), Ui.dp(this, 180)));
            updateQr.setVisibility(android.view.View.GONE);
        }

        col.addView(Ui.note(this, "B or Back: settings"));
        View firstFocus = col.findFocus();
        for (int i = 0; i < col.getChildCount() && firstFocus == null; i++) {
            View c = col.getChildAt(i);
            if (c.isFocusable()) firstFocus = c;
        }
        if (firstFocus != null) firstFocus.requestFocus();
        // came here from the library's "Update" chip: show the new version and what's in it right away
        if (updateStatus != null && show("about") && !store.updateFound().isEmpty()
                && Updates.compare(store.updateFound(), BuildInfo.VERSION) > 0) checkUpdates();
    }

    private void checkUpdates() {
        updateStatus.setText("Checking…");
        new Thread(() -> {
            Updates.Result r = Updates.check();
            store.setLastUpdateCheck(System.currentTimeMillis());
            runOnUiThread(() -> {
                if (r.error != null) { updateStatus.setText(r.error); return; }
                if (!r.newer) { store.setUpdateFound(""); updateStatus.setText("You're up to date (" + BuildInfo.VERSION + ")."); return; }
                String url = r.apkUrl != null ? r.apkUrl : r.pageUrl;
                updateStatus.setText("Version " + r.latest + " is available. You have " + BuildInfo.VERSION + ".");
                store.setUpdateFound(r.latest);
                if (r.notes != null && !r.notes.isEmpty()) { // what's new, before anything is downloaded
                    updateNotes.setText("What's new\n\n" + r.notes);
                    updateNotes.setVisibility(android.view.View.VISIBLE);
                }
                if (r.apkUrl != null) {
                    installButton.setText("Download and install " + r.latest);
                    installButton.setOnClickListener(v -> install(r));
                    installButton.setVisibility(android.view.View.VISIBLE);
                    installButton.requestFocus();
                } else {
                    updateStatus.setText("Version " + r.latest + " is available. You have " + BuildInfo.VERSION + ". Scan to download it, or open "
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
        box.addView(Ui.note(this, "An internet radio or audio stream address. Leave empty to turn music off."));
        box.addView(in);
        Ui.dialog(this, "Background music").setView(box)
                .setPositiveButton("Save", (d, w) -> { store.setMusicUrl(in.getText().toString()); render(); })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
    }

    /** Download the release APK and hand it to Android's installer. */
    private java.io.File readyApk;   // downloaded and checked, waiting for the installer
    private String readyFor;

    private void install(Updates.Result r) {
        if (readyApk != null && readyApk.exists() && r.latest.equals(readyFor)) { openInstaller(r, readyApk); return; }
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
                readyApk = apk; readyFor = r.latest;
                installButton.setText("Install " + r.latest);
                openInstaller(r, apk);
            });
        }, "arcade-update-dl").start();
    }

    private void openInstaller(Updates.Result r, java.io.File apk) {
        {
            {
                if (android.os.Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                    // Android asks once per app: let Arcade TV install its own updates, then come back
                    updateStatus.setText("Checked and ready. Allow Arcade TV to install apps on the next screen, "
                            + "then press Back and choose Install " + r.latest + ".");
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
            }
        }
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
