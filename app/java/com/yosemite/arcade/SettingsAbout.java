package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Settings › Updates & about (board SettingsUpdates): the update card (this screen's check, UpdateFlow's download),
 * this device, the event log, Debug mode, the third-party licences (LicencesActivity), the picture cache.
 */
final class SettingsAbout extends SettingsPage implements UpdateFlow.Screen {

    private Updates.Result upd;     // the last check made on this screen (null: none yet, or it failed)
    private String updError;        // that check failed: why
    private boolean checking;
    private boolean quiet;          // this check was started by opening the screen: no "newest version" toast
    private String updStatus = "";
    private TextView updStatusView, cacheSub;
    private View cacheBar;
    private TextView installButton;
    private TextView notesButton; // "Read the full notes" (null: none on the card)
    private boolean notesOpen; // the update's notes in full (else one line per change)

    SettingsAbout(SettingsActivity a) { super(a); }

    @Override
    void resumed() {
        UpdateFlow.showing(this); // (an update download under way tells this screen)
        String s = UpdateFlow.running();
        if (s != null) updStatus = s;
    }

    // ---- UpdateFlow.Screen ---------------------------------------------------------------------------------

    @Override public Activity activity() { return a; }

    @Override
    public void say(String s) {
        updStatus = s == null ? "" : s;
        if (updStatusView != null) updStatusView.setText(updStatus);
    }

    @Override
    public void button(String words, boolean enabled) {
        if (installButton == null) return;
        dim(installButton, !enabled);
        installButton.setText(words);
    }

    /** While it downloads: dimmed, never disabled (a disabled view loses the highlight to the list). UpdateFlow.install ignores a press then. */
    private static void dim(View button, boolean busy) { button.setAlpha(busy ? .6f : 1f); }

    // ---- the page --------------------------------------------------------------------------------------------

    @Override
    String build(SettingsKit.Col col) {
        String start = null;
        Store.Server active = store.active();
        // an update is known from this screen's check, or from the daily check (the library's Update chip)
        boolean own = Updates.own(a); // false in a store's copy: the store updates it
        String found = own ? store.updateFound() : "";
        boolean knownNewer = upd == null && Updates.newer(found);
        // Opening this screen asks GitHub itself, once per visit: it never says "newest" from an older check
        // (the background one runs only every few hours, and releases can come several a day).
        if (own && upd == null && !checking && updError == null)
            a.getWindow().getDecorView().post(() -> { if (a.section == SettingsActivity.ABOUT && Ui.alive(a)) checkUpdates(true); });
        if (!own) {
            LinearLayout c = kit.card(28, 30, null);
            c.addView(kit.title("Yosemite Arcade " + BuildInfo.VERSION, 26));
            LinearLayout.LayoutParams l2 = LibraryUi.wrap();
            l2.topMargin = px(6);
            c.addView(kit.sub("Updates come from the app store on this " + (DeviceCheckActivity.isFireTv(a) ? "Fire TV" : "device") + ".", 18), l2);
            kit.add(col, c, false);
        } else if (upd != null && upd.newer || knownNewer) {
            String latest = upd != null ? upd.latest : found;
            LinearLayout c = kit.card(28, 30, null);
            c.setBackground(kit.striped(Look.GREEN, 6, 24));
            c.setPadding(px(36), px(28), px(30), px(28));
            boolean n = Look.narrow(a); // upright: the button (or code) under the notes
            LinearLayout left = kit.vcol();
            TextView eye = ui.eyebrow((upd != null && upd.early ? "Early version ready · " : "Update ready · ") + latest);
            eye.setTextColor(Look.GREEN);
            left.addView(eye);
            String[] notes = splitNotes(upd != null ? upd.notes : null);
            TextView t = ui.text(notes[0].isEmpty() ? "Yosemite Arcade " + latest + " is ready" : notes[0], 26, Look.TEXT, 700);
            Look.lineHeight(t, 1.25f);
            LinearLayout.LayoutParams l1 = LibraryUi.wrap();
            l1.topMargin = px(6);
            left.addView(t, l1);
            // (the release doesn't say the download's size, so the board's "9 MB · about 20 seconds" is left out)
            String plain = upd != null ? "You have " + BuildInfo.VERSION + (Device.tv(a) ? " · the TV asks once to allow it" : " · " + Device.here(a) + " asks once to allow it")
                    : updError != null ? updError : "You have " + BuildInfo.VERSION + " · getting the download…";
            updStatusView = kit.sub(updStatus.isEmpty() ? plain : updStatus, 18);
            LinearLayout.LayoutParams l2 = LibraryUi.wrap();
            l2.topMargin = px(6);
            left.addView(updStatusView, l2);
            notesButton = null;
            if (!notes[1].isEmpty()) {
                // short at first: one line per change (its bold heading); "Read the full notes" opens every item in full
                LinearLayout list = kit.vcol();
                int items = 0;
                for (String item : noteItems(notes[1])) {
                    if (item.startsWith("Version ")) { // a skipped version's own notes follow
                        TextView v = ui.text(item, 17, Look.TEXT, 700);
                        LinearLayout.LayoutParams vl = LibraryUi.wrap();
                        vl.topMargin = px(list.getChildCount() == 0 ? 0 : 14);
                        list.addView(v, vl);
                        continue;
                    }
                    items++;
                    LinearLayout row = kit.hrow();
                    row.setGravity(Gravity.TOP);
                    TextView dot = ui.text("•", 17, Look.GREEN, 700);
                    Look.lineHeight(dot, 1.4f);
                    row.addView(dot, new LinearLayout.LayoutParams(px(20), ViewGroup.LayoutParams.WRAP_CONTENT));
                    TextView it = ui.text("", 17, notesOpen ? Look.MUTED : Look.TEXT, notesOpen ? 400 : 500);
                    if (notesOpen) it.setText(boldLead(item));
                    else { it.setText(heading(item)); it.setSingleLine(true); it.setEllipsize(TextUtils.TruncateAt.END); }
                    Look.lineHeight(it, 1.4f);
                    row.addView(it, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                    LinearLayout.LayoutParams rl = LibraryUi.wrap();
                    rl.topMargin = px(list.getChildCount() == 0 ? 0 : notesOpen ? 10 : 4);
                    list.addView(row, rl);
                }
                LinearLayout.LayoutParams l3 = LibraryUi.wrap();
                l3.topMargin = px(14);
                left.addView(list, l3);
                if (items > 0) {
                    TextView more = key("notes", ui.button(LibraryUi.SECONDARY, notesOpen ? "Show less" : "Read the full notes", null, LibraryUi.S_56, () -> {
                        notesOpen = !notesOpen;
                        a.renderBody("notes", false);
                    }));
                    // (its own height, set by ui.button; the pill's ring inset kept in line with the words above)
                    LinearLayout.LayoutParams ml = (LinearLayout.LayoutParams) more.getLayoutParams();
                    ml.leftMargin = -kit.in;
                    ml.topMargin = px(14) - kit.in;
                    left.addView(more, ml);
                    notesButton = more;
                }
            }
            if (upd == null) {
                // known from the daily check: this screen asks GitHub for the notes and the download by itself
                installButton = null;
                TextView again = updError == null ? null : key("install", ui.button(LibraryUi.PRIMARY, "Try again", null, this::checkUpdates));
                kit.lineUp(c, left, again, 28, 16);
                if (again != null) start = "install";
            } else if (upd.apkUrl != null) {
                final Updates.Result r = upd;
                installButton = key("install", ui.button(LibraryUi.PRIMARY, UpdateFlow.buttonWords(upd), null, () -> UpdateFlow.install(this, r)));
                dim(installButton, UpdateFlow.downloading());
                if (notesButton != null) { // Left from the install button: the notes' button beside it (it went to the list)
                    if (notesButton.getId() == View.NO_ID) notesButton.setId(View.generateViewId());
                    if (installButton.getId() == View.NO_ID) installButton.setId(View.generateViewId());
                    installButton.setNextFocusLeftId(notesButton.getId());
                    notesButton.setNextFocusRightId(installButton.getId());
                }
                kit.lineUp(c, left, installButton, 28, 16);
                start = "install";
            } else {
                kit.lineUp(c, left, null, 28, 16);
                String url = upd.pageUrl;
                ImageView qr = new ImageView(a);
                qr.setImageBitmap(Ui.qr(url, px(200)));
                LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(px(200), px(200));
                if (n) ql.topMargin = px(16);
                else ql.leftMargin = px(28);
                c.addView(qr, ql);
                if (updStatus.isEmpty()) updStatusView.setText("Scan to download it, or open " + url + " in the Downloader app.");
            }
            kit.add(col, c, false);
        } else {
            LinearLayout c = kit.card(28, 30, null);
            long last = store.lastUpdateCheck();
            // "newest" only from this visit's own check that worked; until it answers: "Checking…"
            boolean failed = updError != null;
            boolean newest = !failed && upd != null && !upd.newer;
            c.addView(kit.title(failed ? "Couldn't check for updates" : newest ? "You have the newest version" : "Yosemite Arcade " + BuildInfo.VERSION, 26));
            String sub = !updStatus.isEmpty() ? updStatus : failed ? updError
                    : newest ? "Yosemite Arcade " + BuildInfo.VERSION + (last > 0 ? " · checked " + SettingsKit.time(a, last) : "")
                    : checking || upd == null ? "Checking for a newer version…"
                    : "Not checked yet: Check for updates asks GitHub for a newer version";
            updStatusView = kit.sub(sub, 18);
            LinearLayout.LayoutParams l2 = LibraryUi.wrap();
            l2.topMargin = px(6);
            c.addView(updStatusView, l2);
            kit.add(col, c, false);
        }

        long last = store.lastUpdateCheck();
        String wv = webViewVersion();
        String tv = Build.MODEL + " · " + (Build.SUPPORTED_64_BIT_ABIS.length > 0 ? "64-bit" : "32-bit") + (wv.isEmpty() ? "" : " · Chrome " + wv);
        int errors = DebugLog.errorCount(a);
        View check = !own ? null : key("check", kit.link("Check for updates", last > 0 ? "Last checked " + SettingsKit.time(a, last) : "Not checked yet",
                null, 84, this::checkUpdates));
        if (start == null) start = own ? "check" : "thistv";
        View thisTv = key("thistv", kit.link(Device.hereCap(a), tv, null, 84, () -> a.startActivity(new Intent(a, DeviceCheckActivity.class))));
        View errorsLink = key("errors", kit.link("Recent errors & events", errors == 0 ? "No errors" : errors + (errors == 1 ? " error" : " errors"), null, 84,
                () -> a.startActivity(new Intent(a, DebugActivity.class))));
        View debug = key("debug", kit.tog("Debug mode", "Logs presses and page changes", store.debug(), 84, on -> {
            store.setDebug(on);
            DebugLog.shareCopy(a, on); // the adb-readable copy of the event log follows Debug mode
            a.renderBody("debug", false);
        }));
        // off: only full releases. On: each new version as soon as it is published, before it is promoted
        View early = !own ? null : key("early", kit.tog("Early versions", "Get each new version first, before it is fully tested", store.earlyUpdates(), 84, on -> {
            store.setEarlyUpdates(on);
            // what was found under the other choice may not be for this one: forget it and ask again
            store.setUpdateFound("");
            upd = null;
            updError = null;
            updStatus = "";
            a.renderBody("early", false); // (builds the page, which asks GitHub again: nothing is known now)
        }));
        View licences = key("licences", kit.link("Third-party licenses", "The libraries inside the app", null, 84,
                () -> a.startActivity(new Intent(a, LicencesActivity.class))));
        kit.add(col, own ? kit.grid(16, 2, check, early, thisTv, errorsLink, debug, licences)
                : kit.grid(16, 2, thisTv, errorsLink, debug, licences), true);

        if (store.debug()) kit.add(col, debugHelp(), false);

        kit.add(col, cacheCard(), false);
        showCacheUse();

        ServerCheck.Status st = ServerCheck.status(active);
        String romm = st != null && !st.version.isEmpty() ? " · RomM " + st.version + " on your server" : "";
        TextView foot = ui.text("Yosemite Arcade " + BuildInfo.VERSION + " · unofficial community player for RomM" + romm
                + " · Reset lives under Server & sign-in.", 17, Look.DIM, 400);
        Look.lineHeight(foot, 1.5f);
        kit.add(col, foot, false);
        return start;
    }

    /** How a computer reaches the app while Debug mode is on. */
    private View debugHelp() {
        boolean fire = DeviceCheckActivity.isFireTv(a);
        LinearLayout help = kit.card(24, 30, null);
        help.addView(kit.title("Debug mode is on", 22));
        TextView ht = kit.sub("Records every press and page change in Recent errors & events, and lets a computer on your network "
                + "inspect RomM running on " + Device.here(a) + ". Slows things a little: turn it off when you're done.\n"
                + (!Device.tv(a)
                ? "1. On the " + Device.kind(a) + ": Settings › About " + Device.kind(a) + ", tap Build number 7 times; then "
                + "Settings › System › Developer options › Wireless debugging: On (or USB debugging).\n"
                + "2. On the computer: adb pair / adb connect with the address shown there, and allow it on the " + Device.kind(a) + ".\n"
                : fire
                ? "1. On the Fire TV: Settings › My Fire TV › About, press OK on the device name 7 times; then "
                + "Settings › My Fire TV › Developer options › ADB debugging: On.\n"
                + "2. On the computer: adb connect <Fire TV address>:5555 (Settings › My Fire TV › About › Network "
                + "shows the address), and allow it on the TV.\n"
                : "1. On the TV: Settings › System › About, press OK on \"Android TV OS build\" 7 times; then "
                + "Settings › System › Developer options › Wireless debugging: On (or USB debugging).\n"
                + "2. On the computer: adb pair / adb connect with the address shown there, and allow it on the TV.\n")
                + "3. Open chrome://inspect in Chrome: Yosemite Arcade's page appears under the " + Device.kind(a) + ".\n"
                + "Controller buttons sent from the computer (adb shell input gamepad keyevent) count as a controller's.", 18);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = px(8);
        help.addView(ht, hl);
        return help;
    }

    // ---- picture cache: how full, a size choice, Clear ------------------------------------------------------

    /** What the picture cache holds, where: the card's line ("... · 120 MB of 500 MB" once counted). */
    private String keptOn() {
        return "Box art and screenshots kept on " + (Device.tv(a) ? "the TV" : Device.here(a));
    }

    private View cacheCard() {
        LinearLayout cache = kit.card(28, 30, null);
        LinearLayout top = kit.hrow();
        LinearLayout ct = kit.titled("Picture cache", 24, keptOn() + ", shared by your home and away addresses", 18, 4);
        cacheSub = (TextView) ct.getChildAt(1);
        top.addView(ct, SettingsKit.weight());
        TextView clear = key("clear", ui.button(LibraryUi.SECONDARY, "Clear", null, LibraryUi.S_56, this::clearCache));
        LinearLayout.LayoutParams cbl = (LinearLayout.LayoutParams) clear.getLayoutParams();
        cbl.rightMargin = -kit.in;
        top.addView(clear, cbl);
        cache.addView(top);
        cacheBar = kit.bar(0, 12, Look.RAISED, Look.ACCENT, 0);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(12));
        bl.topMargin = px(18);
        cache.addView(cacheBar, bl);
        LinearLayout sizeRow = kit.hrow();
        if (Look.narrow(a)) { // upright: the sizes under "Keep up to"
            sizeRow.setOrientation(LinearLayout.VERTICAL);
            sizeRow.setGravity(Gravity.START);
        }
        sizeRow.addView(ui.text("Keep up to", 19, Look.MUTED, 400));
        LinearLayout sizes = ui.seg(Store.PICTURE_CACHE_NAMES, Store.indexOf(Store.PICTURE_CACHE, store.pictureCacheMb(), 3), i -> {
            store.setPictureCacheMb(Store.PICTURE_CACHE[i]);
            // a smaller size deletes the oldest pictures now: thousands of files on a slow TV, so on a worker (ST-D5)
            Work.SOON.execute(() -> {
                ImageCache.limitChanged(a);
                CoreCache.shared(a); // Off keeps no emulator files either
                a.runOnUiThread(() -> { if (Ui.alive(a)) showCacheUse(); });
            });
        });
        kit.keySeg("cache", sizes);
        sizeRow.addView(sizes, kit.follows(sizes, 16, 10));
        LinearLayout.LayoutParams srl = LibraryUi.wrap();
        srl.topMargin = px(16);
        cache.addView(sizeRow, srl);
        return cache;
    }

    private void showCacheUse() {
        if (cacheSub == null) return;
        final TextView sub = cacheSub;
        final View bar = cacheBar;
        final int maxMb = store.pictureCacheMb();
        Work.SOON.execute(() -> {
            final long mb = ImageCache.shared(a).usedBytes() / (1024 * 1024);
            a.runOnUiThread(() -> {
                String max = maxMb == 0 ? "off" : Store.PICTURE_CACHE_NAMES[Store.indexOf(Store.PICTURE_CACHE, maxMb, 3)];
                sub.setText(keptOn() + " · " + mb + " MB of " + max);
                SettingsKit.setBar(bar, maxMb <= 0 ? 0 : mb / (float) maxMb);
            });
        });
    }

    private void clearCache() {
        Work.SOON.execute(() -> {
            final long mb = ImageCache.shared(a).usedBytes() / (1024 * 1024);
            // the emulator cores in-browser games start with (CoreCache) go with it
            final long coreMb = CoreCache.shared(a).usedBytes() / (1024 * 1024);
            String what = mb + " MB of box art and screenshots" + (coreMb > 0 ? ", and " + coreMb
                    + " MB of emulator files for in-browser games" : "") + ". They load again as you browse.";
            a.runOnUiThread(() -> Dlg.confirm(a, "Clear the picture cache?", what,
                    "Cancel", "Clear", false, () -> Work.SOON.execute(() -> {
                        ImageCache.shared(a).clear();
                        CoreCache.shared(a).clear();
                        a.runOnUiThread(() -> { Toasts.show(a, "Picture cache cleared", Toasts.OK); showCacheUse(); });
                    })));
        });
    }

    // ---- the check for a newer version (this screen's own; the download is UpdateFlow's) ------------------------

    /** Asks GitHub for a newer version, and shows what it found here. */
    void checkUpdates() { checkUpdates(false); }

    /** auto: started by opening the screen, so "You have the newest version" stays on the card, not in a toast. */
    private void checkUpdates(boolean auto) {
        if (!Updates.own(a)) return;
        if (a.section != SettingsActivity.ABOUT) a.show(SettingsActivity.ABOUT, false);
        if (checking) return;
        checking = true;
        quiet = auto;
        say("Checking…");
        Work.SOON.execute(() -> { // (a press, or opening the screen)
            Updates.Result r = Updates.check(store.earlyUpdates());
            if (r.error == null) store.setLastUpdateCheck(System.currentTimeMillis()); // (a check that failed is not a check)
            a.runOnUiThread(() -> {
                checking = false;
                if (r.error != null) {
                    upd = null;
                    updError = r.error;
                    updStatus = "";
                    if (a.section == SettingsActivity.ABOUT) a.renderBody(a.focusedKey(), false);
                    return;
                }
                updError = null;
                upd = r;
                if (!r.newer) {
                    store.setUpdateFound("");
                    updStatus = "";
                    if (a.section == SettingsActivity.ABOUT) a.renderBody(a.focusedKey(), false);
                    if (!quiet) Toasts.show(a, "You have the newest version (" + BuildInfo.VERSION + ")", Toasts.OK);
                    return;
                }
                store.setUpdateFound(r.latest);
                updStatus = "";
                if (a.section == SettingsActivity.ABOUT) a.renderBody(r.apkUrl != null ? "install" : a.focusedKey(), false);
            });
        });
    }

    /** First line of the release notes as the title, the rest under it. */
    private static String[] splitNotes(String notes) {
        if (notes == null) return new String[]{"", ""};
        String[] lines = notes.trim().split("\n");
        String first = "";
        StringBuilder rest = new StringBuilder();
        for (String l : lines) {
            String t = l.trim().replaceFirst("^#+\\s*", "").replaceFirst("^[-•]\\s*", "").replaceFirst("^\\*\\s+", "");
            if (first.isEmpty()) t = t.replace("**", ""); // the title has no bold mark of its own
            if (t.isEmpty()) continue;
            if (first.isEmpty()) { first = t; continue; }
            if (rest.length() > 0) rest.append('\n');
            rest.append(t);
        }
        return new String[]{first, rest.toString()};
    }

    /** The notes under the title as items: one per line ("Version …" lines head a skipped version's own). */
    static java.util.List<String> noteItems(String rest) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (rest == null) return out;
        for (String l : rest.split("\n")) if (!l.trim().isEmpty()) out.add(l.trim());
        return out;
    }

    /** One line for a change: its bold heading, or (none) the item itself (cut to the line). */
    static String heading(String item) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\*\\*(.+?)\\*\\*").matcher(item);
        return m.find() ? m.group(1) : item.replace("**", "");
    }

    /** "**Lead.** the rest" as the lead in bold white, the rest as it is. */
    static CharSequence boldLead(String item) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\*\\*(.+?)\\*\\*\\s*(.*)$").matcher(item);
        if (!m.matches()) return item.replace("**", "");
        String lead = m.group(1), rest = m.group(2);
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(lead);
        b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, lead.length(), 0);
        b.setSpan(new android.text.style.ForegroundColorSpan(Look.TEXT), 0, lead.length(), 0);
        if (!rest.isEmpty()) b.append(' ').append(rest);
        return b;
    }

    private static String webViewVersion() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                android.content.pm.PackageInfo p = android.webkit.WebView.getCurrentWebViewPackage();
                if (p != null && p.versionName != null) return p.versionName.split("\\.")[0];
            }
        } catch (Exception ignored) { }
        return "";
    }
}
