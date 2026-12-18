package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Checks GitHub releases for a newer Yosemite Arcade. Sideloaded TVs have no store
 * to update them, so the app tells the user and shows where to get it.
 * Blocking: run off the main thread.
 *
 * A copy from an app store never does any of this: the store updates it, and stores don't allow an app to
 * update itself. The store build (build.ps1 -Store) is the same code with one line less in its manifest, the
 * permission to hand a download to Android's installer, and {@link #own} reads that.
 */
final class Updates {

    private static Boolean own;

    /** Whether this copy looks after its own updates (the GitHub build): it may ask Android to install a download. */
    static synchronized boolean own(android.content.Context c) {
        if (own == null) {
            boolean has = false;
            try {
                String[] asked = c.getPackageManager().getPackageInfo(c.getPackageName(),
                        android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions;
                if (asked != null) for (String p : asked) has |= android.Manifest.permission.REQUEST_INSTALL_PACKAGES.equals(p);
            } catch (Exception e) { has = false; }
            own = has;
        }
        return own;
    }

    // Every few hours, not once a day: releases come often, and a day-old "nothing newer" left people a few versions
    // behind with no sign of it. One small request to GitHub each time.
    private static final long CHECK_EVERY_MS = 6L * 60 * 60 * 1000;

    /**
     * Every few hours, from the library (each time it comes back to the front) and the RomM website: says when a
     * newer Yosemite Arcade is out.
     * (It used to run only from the RomM web view, which library-only users never open.)
     */
    static void autoCheck(final android.app.Activity a) { autoCheck(a, null); }

    /**
     * At most every CHECK_EVERY_MS, in the background, and quiet when there's no connection (then it tries again in a
     * couple of hours, not on every screen). What it finds is remembered (Store.updateFound), so the library
     * can show an "Update" chip until the new version is installed; found: run on the main thread when a newer
     * version turns up during this visit.
     */
    static void autoCheck(final android.app.Activity a, final Runnable found) {
        final Store store = new Store(a);
        if (!own(a)) { // a store's copy: nothing to look for, and nothing left over from a sideloaded copy to show
            if (!store.updateFound().isEmpty()) store.setUpdateFound("");
            return;
        }
        if (!store.updateFound().isEmpty() && !newer(store.updateFound())) store.setUpdateFound(""); // installed since
        tidy(a);
        long now = System.currentTimeMillis();
        if (now - store.lastUpdateCheck() < CHECK_EVERY_MS || now < store.updateRetryAt()) return;
        // (the time of the next try, not of a check: "last checked" only ever names a check that got an answer)
        store.setUpdateRetryAt(now + 2 * 60 * 60 * 1000L); // also keeps two screens from both asking
        Work.NET.execute(() -> {
            Result r = check(store.earlyUpdates());
            if (r.error != null) return; // offline or GitHub unreachable: no message, ask again in two hours
            store.setLastUpdateCheck(System.currentTimeMillis());
            String was = store.updateFound();
            store.setUpdateFound(r.newer ? r.latest : "");
            if (r.newer && !r.latest.equals(was)) a.runOnUiThread(() -> {
                if (!Ui.alive(a)) return;
                // once per new version: the chip alone was easy to miss
                PlayingWatch.update(a, r.latest);
                if (found != null) found.run();
            });
        });
    }

    static final String REPO = "mrain1p/Yosemite-Arcade";

    /** The latest release's APK, straight to the file (GitHub redirects it; the README links the same): the Tour's QR. */
    static final String INSTALL_URL = "https://github.com/" + REPO + "/releases/latest/download/YosemiteArcade.apk";

    static final class Result {
        boolean newer;
        String latest;      // e.g. "0.5.0"
        String pageUrl;     // release page
        String apkUrl;      // direct APK download, if attached
        String sumUrl;      // its SHA-256 file (YosemiteArcade.apk.sha256), if attached
        boolean early;      // the one offered is a pre-release (only ever with Early versions on)
        String notes;       // what's new since the installed version, plain text ("" when the releases say nothing)
        String error;       // plain words, when the check couldn't complete
    }

    private static volatile boolean downloading;

    /**
     * Nothing is kept after an update: the downloaded installer is removed once it has been installed (it's no
     * longer newer than the app) or after a day of sitting unused. Android replaces the old app itself.
     */
    static void tidy(final android.content.Context c) {
        final java.io.File dir = new java.io.File(c.getCacheDir(), "updates");
        if (downloading || !dir.exists()) return;
        Work.DISK.execute(() -> {
            java.io.File[] files = dir.listFiles();
            if (files != null) for (java.io.File f : files) {
                boolean stale = System.currentTimeMillis() - f.lastModified() > CHECK_EVERY_MS;
                if (!stale && f.getName().endsWith(".apk")) {
                    try {
                        android.content.pm.PackageManager pm = c.getPackageManager();
                        android.content.pm.PackageInfo got = pm.getPackageArchiveInfo(f.getPath(), 0);
                        android.content.pm.PackageInfo mine = pm.getPackageInfo(c.getPackageName(), 0);
                        stale = got == null || androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(got)
                                <= androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(mine);
                    } catch (Exception e) { stale = true; }
                }
                if (stale && !downloading) f.delete();
            }
        });
    }

    /** A release's notes as plain lines: no markdown marks, no checksum line. */
    private static String plain(String body) {
        StringBuilder sb = new StringBuilder();
        boolean blank = true;
        for (String line : body.replace("\r", "").split("\n")) {
            String t = line.trim();
            if (t.toLowerCase().contains("sha-256")) continue;
            t = t.replaceFirst("^#+\\s*", "").replaceFirst("^[-*]\\s+", "• ").replace("`", "");
            // a bold lead-in at the start stays marked (the card shows it in bold); every other ** goes
            java.util.regex.Matcher lead = java.util.regex.Pattern.compile("^(• )?\\*\\*(.+?)\\*\\*\\s*(.*)$").matcher(t);
            t = lead.matches() ? (lead.group(1) == null ? "" : lead.group(1)) + "**" + lead.group(2) + "** " + lead.group(3).replace("**", "")
                    : t.replace("**", "");
            t = t.trim();
            if (t.isEmpty() && blank) continue;
            blank = t.isEmpty();
            sb.append(t).append('\n');
        }
        return sb.toString().trim();
    }

    private Updates() { }

    /**
     * How many releases one check reads. Copies up to 0.27.89 read 8 and offer no pre-release, so more than 7
     * pre-releases in a row above the newest full release hid it from them ("No releases published yet");
     * release.ps1 refuses to publish that many (its $MaxEarly), and this copy reads further all the same.
     */
    private static final int LIST = 30;

    /** early: pre-releases count too (Settings, Updates & about, Early versions). */
    static Result check(boolean early) {
        Result r = new Result();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/releases?per_page=" + LIST + "").openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            int code = c.getResponseCode();
            if (code == 404) { r.error = "No releases published yet."; return r; }
            if (code != 200) { r.error = "GitHub answered " + code + "."; return r; }
            return pick(new JSONArray(Romm.read(c.getInputStream())), BuildInfo.VERSION, early);
        } catch (Exception e) {
            r.error = "Couldn't reach GitHub.";
        } finally {
            if (c != null) c.disconnect();
        }
        return r;
    }

    /**
     * Which release to offer, from GitHub's list (newest first), to a copy at version installed. The newest one
     * that is no draft and, unless early, no pre-release; newer: it is above installed. The notes are those of every
     * version the user skipped, newest first: from the one offered down, pre-releases too (a release is published as
     * a pre-release first and the one promoted holds all that the ones before it brought). No network: the tests
     * read it (WhichReleaseIsOffered).
     */
    static Result pick(JSONArray all, String installed, boolean early) throws org.json.JSONException {
        Result r = new Result();
        JSONObject o = null;
        StringBuilder notes = new StringBuilder(); // every version the user skipped, newest first
        for (int i = 0; i < all.length(); i++) {
            JSONObject rel = all.getJSONObject(i);
            if (rel.optBoolean("draft")) continue;
            if (o == null) {
                if (rel.optBoolean("prerelease") && !early) continue;
                o = rel;
            }
            String v = RommApi.str(rel, "tag_name").replaceFirst("^[vV]", "");
            if (compare(v, installed) <= 0) break;
            String body = plain(RommApi.str(rel, "body"));
            if (body.isEmpty() || notes.length() > 6000) continue;
            if (notes.length() > 0) notes.append("\n\n");
            notes.append("Version ").append(v).append('\n').append(body);
        }
        if (o == null) { r.error = "No releases published yet."; return r; }
        r.notes = notes.toString();
        r.early = o.optBoolean("prerelease");
        r.latest = RommApi.str(o, "tag_name").replaceFirst("^[vV]", "");
        r.pageUrl = RommApi.str(o, "html_url");
        JSONArray assets = o.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String n = RommApi.str(a, "name").toLowerCase(java.util.Locale.ROOT);
                if (n.endsWith(".apk") && r.apkUrl == null) r.apkUrl = RommApi.str(a, "browser_download_url");
                else if (n.endsWith(".apk.sha256") && r.sumUrl == null) r.sumUrl = RommApi.str(a, "browser_download_url");
            }
        }
        r.newer = compare(r.latest, installed) > 0;
        return r;
    }

    interface Progress { void onProgress(int percent); }

    /** Download an APK into dir; returns the file, or null on failure. Blocking. */
    static java.io.File download(String url, java.io.File dir, Progress progress) {
        HttpURLConnection c = null;
        try {
            downloading = true;
            dir.mkdirs();
            java.io.File out = new java.io.File(dir, "YosemiteArcade-update.apk");
            java.io.File part = new java.io.File(dir, "YosemiteArcade-update.apk.part");
            URL u = new URL(url);
            for (int hop = 0; hop < 5; hop++) { // GitHub redirects to its file host
                if (!fromGitHub(u)) return null; // (Phase 5 X18: GitHub's own hosts, https only, at every hop)
                c = (HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(10000);
                c.setReadTimeout(20000);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) { u = new URL(u, c.getHeaderField("Location")); c.disconnect(); continue; }
                if (code != 200) return null;
                long total = c.getContentLengthLong(), got = 0;
                int lastPct = -1;
                try (java.io.InputStream in = c.getInputStream(); java.io.FileOutputStream fo = new java.io.FileOutputStream(part)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fo.write(buf, 0, n);
                        got += n;
                        int pct = total > 0 ? (int) (got * 100 / total) : -1;
                        if (pct != lastPct && pct >= 0) { lastPct = pct; progress.onProgress(pct); }
                    }
                }
                if (total > 0 && got != total) return null;
                out.delete();
                return part.renameTo(out) ? out : null;
            }
            return null;
        } catch (Exception e) {
            return null;
        } finally {
            downloading = false;
            if (c != null) c.disconnect();
        }
    }

    /**
     * Safety check before anything reaches Android's installer. The download must be Yosemite Arcade
     * (same package), newer than what's installed, signed with the same key as the installed app
     * (so only builds from the same signer can ever update it), and match the release's published
     * SHA-256 checksum. A release without one is refused (release.ps1 always attaches it; SECURITY.md says so).
     * Returns null when it's fine, else plain words.
     */
    static String verify(android.content.Context c, java.io.File apk, String checksumUrl) {
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            // Both on Android 9+: for a file that isn't installed, Android 9 and 10 fill in only the old
            // "signatures" and leave signingInfo empty, so asking for the new one alone finds no signer
            // there and every update would be refused. signers() reads whichever one came back.
            int flags = android.content.pm.PackageManager.GET_SIGNATURES
                    | (android.os.Build.VERSION.SDK_INT >= 28 ? android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES : 0);
            android.content.pm.PackageInfo got = pm.getPackageArchiveInfo(apk.getPath(), flags);
            if (got == null) return "The download isn't a valid app.";
            if (!c.getPackageName().equals(got.packageName)) return "The download isn't Yosemite Arcade.";
            android.content.pm.PackageInfo mine = pm.getPackageInfo(c.getPackageName(), flags);
            if (androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(got)
                    <= androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(mine)) {
                return "The download isn't newer than this version.";
            }
            if (!sameSigner(signers(got), signers(mine))) {
                return "The download isn't signed by the same developer as this app, so it wasn't installed.";
            }
            if (checksumUrl == null) return "This release has no checksum to check the download against, so it wasn't installed.";
            String want = fetchText(checksumUrl);
            if (want == null) return "Couldn't fetch the release's checksum to check the download.";
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("[0-9a-fA-F]{64}").matcher(want);
            if (!m.find()) return "The release's checksum file is unreadable.";
            if (!m.group().equalsIgnoreCase(sha256(apk))) return "The download is damaged (checksum mismatch). Try again.";
            return null;
        } catch (Exception e) {
            return "Couldn't check the download (" + e.getClass().getSimpleName() + ").";
        }
    }

    @SuppressWarnings("deprecation")
    private static android.content.pm.Signature[] signers(android.content.pm.PackageInfo p) {
        if (android.os.Build.VERSION.SDK_INT >= 28 && p.signingInfo != null) {
            return p.signingInfo.hasMultipleSigners() ? p.signingInfo.getApkContentsSigners()
                    : p.signingInfo.getSigningCertificateHistory();
        }
        return p.signatures;
    }

    private static boolean sameSigner(android.content.pm.Signature[] a, android.content.pm.Signature[] b) {
        if (a == null || b == null || a.length == 0 || b.length == 0) return false;
        java.util.Set<String> x = new java.util.HashSet<>(), y = new java.util.HashSet<>();
        for (android.content.pm.Signature s : a) x.add(s.toCharsString());
        for (android.content.pm.Signature s : b) y.add(s.toCharsString());
        for (String s : x) if (y.contains(s)) return true; // history may include a rotated key
        return false;
    }

    static String sha256(java.io.File f) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** An update's file or checksum comes from GitHub only: https, github.com or its file hosts. */
    static boolean fromGitHub(URL u) {
        if (u == null || !"https".equalsIgnoreCase(u.getProtocol()) || u.getHost() == null) return false;
        String h = u.getHost().toLowerCase(java.util.Locale.US);
        return h.equals("github.com") || h.endsWith(".github.com") || h.endsWith(".githubusercontent.com");
    }

    private static String fetchText(String url) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(url);
            for (int hop = 0; hop < 5; hop++) {
                if (!fromGitHub(u)) return null;
                c = (HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) { u = new URL(u, c.getHeaderField("Location")); c.disconnect(); continue; }
                if (code != 200) return null;
                return Romm.read(c.getInputStream());
            }
            return null;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /**
     * A version heard of (Store.updateFound: the daily check's, or Settings'), newer than this copy: "is an update
     * known". The one test for it (Settings, the library's and Search's Update chip, forgetting one installed since).
     */
    static boolean newer(String found) {
        return found != null && !found.isEmpty() && compare(found, BuildInfo.VERSION) > 0;
    }

    /** Numeric compare of dotted versions: 0.10.0 > 0.9.3. */
    static int compare(String a, String b) {
        String[] x = a.split("[.-]"), y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("\\D.*", "")); } catch (Exception e) { return 0; }
    }
}
