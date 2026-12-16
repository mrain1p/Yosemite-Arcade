package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The updater's choice from GitHub's list of releases (Updates.pick): what every installed copy depends on to be
 * told of a new version, and to never be told of one that isn't for it. Until 2026-12-15 it lived inside the network
 * call and no test read it.
 */
public final class WhichReleaseIsOffered {

    /** One release as GitHub lists it: flags "d" draft, "p" pre-release, "n" no files attached. */
    private static JSONObject rel(String tag, String flags, String body) throws Exception {
        JSONObject o = new JSONObject().put("tag_name", tag).put("draft", flags.contains("d")).put("prerelease", flags.contains("p"))
                .put("html_url", "https://example.test/releases/" + tag).put("body", body);
        JSONArray assets = new JSONArray();
        if (!flags.contains("n")) {
            assets.put(new JSONObject().put("name", "YosemiteArcade.apk.sha256").put("browser_download_url", "https://example.test/" + tag + "/sum"));
            assets.put(new JSONObject().put("name", "YosemiteArcade.apk").put("browser_download_url", "https://example.test/" + tag + "/apk"));
        }
        return o.put("assets", assets);
    }

    private static JSONArray list(JSONObject... rels) {
        JSONArray a = new JSONArray();
        for (JSONObject r : rels) a.put(r);
        return a;
    }

    public static void testTheNewestReleaseIsOfferedWithItsFiles() throws Exception {
        Updates.Result r = Updates.pick(list(rel("v0.27.90", "", "New"), rel("v0.27.89", "", "Old")), "0.27.89", false);
        T.eq(null, r.error, "found one");
        T.yes(r.newer, "0.27.90 is above 0.27.89");
        T.eq("0.27.90", r.latest, "the tag without its v");
        T.eq("https://example.test/v0.27.90/apk", r.apkUrl, "the app's file");
        T.eq("https://example.test/v0.27.90/sum", r.sumUrl, "its checksum, not taken for the app's file");
        T.eq("https://example.test/releases/v0.27.90", r.pageUrl, "the release's page");
    }

    public static void testACopyAtTheNewestIsOfferedNothing() throws Exception {
        Updates.Result r = Updates.pick(list(rel("v0.27.90", "", "New"), rel("v0.27.89", "", "Old")), "0.27.90", false);
        T.eq(null, r.error, "the check itself worked");
        T.no(r.newer, "nothing above it");
        T.eq("", r.notes, "and nothing new to read");
        // a copy built ahead of the newest release (a test build): not offered an older version
        T.no(Updates.pick(list(rel("v0.27.90", "", "New")), "0.27.91", false).newer, "never back to an older one");
    }

    public static void testADraftAndAPreReleaseAreNotOffered() throws Exception {
        Updates.Result r = Updates.pick(list(rel("v0.27.92", "d", "Draft"), rel("v0.27.91", "p", "Early"), rel("v0.27.90", "", "New"),
                rel("v0.27.89", "", "Old")), "0.27.89", false);
        T.eq("0.27.90", r.latest, "the newest that is neither");
        T.eq("Version 0.27.90\nNew", r.notes, "and only its notes");
        T.no(Updates.pick(list(rel("v0.27.91", "p", "Early"), rel("v0.27.90", "", "New")), "0.27.90", false).newer,
                "a copy at the newest full release hears nothing of a pre-release");
    }

    public static void testAListOfOnlyPreReleasesReadsAsNoReleases() throws Exception {
        // what a row of pre-releases longer than the list looks like to an installed copy (release.ps1 keeps that
        // from happening: it counts them before it publishes another)
        T.eq("No releases published yet.", Updates.pick(list(rel("v0.27.91", "p", "A"), rel("v0.27.90", "p", "B")), "0.27.89", false).error, "none for it");
        T.eq("No releases published yet.", Updates.pick(new JSONArray(), "0.27.89", false).error, "an empty list");
    }

    public static void testTheNotesAreThoseOfEveryVersionSkipped() throws Exception {
        Updates.Result r = Updates.pick(list(rel("v0.27.92", "", "## Third\n- **Bold** thing"), rel("v0.27.91", "", ""), rel("v0.27.90", "", "Second"),
                rel("v0.27.89", "", "Has it"), rel("v0.27.88", "", "Older")), "0.27.89", false);
        T.eq("0.27.92", r.latest, "the newest");
        T.eq("Version 0.27.92\nThird\n• **Bold** thing\n\nVersion 0.27.90\nSecond", r.notes,
                "newest first, as plain lines, a version that says nothing left out, and nothing from the installed one down");
    }

    public static void testAReleaseWithoutItsFilesIsStillNamed() throws Exception {
        Updates.Result r = Updates.pick(list(rel("0.27.90", "n", "New")), "0.27.89", false);
        T.yes(r.newer, "a tag without a v reads the same");
        T.eq(null, r.apkUrl, "no file: the card shows where to get it");
        T.eq(null, r.sumUrl, "no checksum");
    }

    // ---- Early versions on (Settings, Updates & about): pre-releases count too ---------------------------------

    public static void testWithEarlyVersionsOnAPreReleaseIsOffered() throws Exception {
        JSONArray all = list(rel("v0.27.92", "d", "Draft"), rel("v0.27.91", "p", "Early"), rel("v0.27.90", "", "New"), rel("v0.27.89", "", "Old"));
        Updates.Result r = Updates.pick(all, "0.27.89", true);
        T.eq("0.27.91", r.latest, "the newest that is no draft");
        T.yes(r.early, "and the card says it is an early one");
        T.eq("https://example.test/v0.27.91/apk", r.apkUrl, "its own file");
        T.eq("Version 0.27.91\nEarly\n\nVersion 0.27.90\nNew", r.notes, "with what the full release under it brought");
        Updates.Result off = Updates.pick(all, "0.27.89", false);
        T.eq("0.27.90", off.latest, "off: the same list offers the full release");
        T.no(off.early, "which is no early one");
    }

    public static void testAPromotedReleaseTellsWhatThePreReleasesBeforeItBrought() throws Exception {
        // 0.27.90 and 0.27.91 went out as pre-releases, 0.27.92 was promoted: a copy at 0.27.89 with Early versions
        // off reads all three sets of notes, and nothing of the pre-release above the one it is offered
        Updates.Result r = Updates.pick(list(rel("v0.27.93", "p", "Not yet"), rel("v0.27.92", "", "Third"), rel("v0.27.91", "p", "Second"),
                rel("v0.27.90", "p", "First"), rel("v0.27.89", "", "Has it")), "0.27.89", false);
        T.eq("0.27.92", r.latest, "the promoted one");
        T.eq("Version 0.27.92\nThird\n\nVersion 0.27.91\nSecond\n\nVersion 0.27.90\nFirst", r.notes, "every version skipped");
    }

    public static void testSwitchingEarlyVersionsOffNeverOffersAnOlderOne() throws Exception {
        // a copy that took pre-release 0.27.91 and then switched it off: it waits for the next full release
        JSONArray all = list(rel("v0.27.91", "p", "Early"), rel("v0.27.90", "", "New"));
        Updates.Result r = Updates.pick(all, "0.27.91", false);
        T.eq(null, r.error, "the check works");
        T.no(r.newer, "0.27.90 is under what it has");
    }
}
