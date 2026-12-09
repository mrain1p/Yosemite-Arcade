package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Home's "Your consoles" row and the Consoles tab take their consoles from one list (LibraryActivity.shown): the tab's
 * Filter, most played first. Up to 0.27.17 Home's row took every console and ended "All 69" while the tab, filtered
 * to "On this phone", said "31 consoles", and a console the tab hid (Atari ST, streamed only) sat among Home's first.
 */
public final class HomesConsolesAreTheConsolesTabsConsoles {

    private static LibraryActivity.Console con(String slug, String name, int count, boolean streamed) {
        LibraryActivity.Console c = new LibraryActivity.Console();
        c.slug = slug;
        c.name = name;
        c.count = c.files = count;
        c.streamed = streamed;
        return c;
    }

    private static String slugs(List<LibraryActivity.Console> list) {
        StringBuilder sb = new StringBuilder();
        for (LibraryActivity.Console c : list) sb.append(sb.length() == 0 ? "" : ",").append(c.slug);
        return sb.toString();
    }

    // the library's order: the ones played most recently first, then by size
    private static final List<LibraryActivity.Console> ALL = Arrays.asList(
            con("atari-st", "Atari ST/STE", 308, true),      // streamed, nothing plays it here
            con("nes", "Nintendo Entertainment System", 1511, true),
            con("psx", "PlayStation", 1380, true),
            con("acpc", "Amstrad CPC", 1964, true),
            con("vectrex", "Vectrex", 30, false),            // neither streamed nor here
            con("gb", "Game Boy", 1017, false));             // here only (in-browser)
    private static final Set<String> HERE = new HashSet<>(Arrays.asList("nes", "psx", "acpc", "gb"));
    private static final Map<String, Integer> PLAYED = new HashMap<>();
    static {
        PLAYED.put("acpc", 246);
        PLAYED.put("psx", 6);
        PLAYED.put("atari-st", 6);
        PLAYED.put("nes", 3);
    }

    public static void testEachFilterKeepsItsOwnConsoles() {
        T.eq("acpc,atari-st,psx,nes,gb", slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_PLAYABLE, UiPrefs.CSORT_PLAYED, PLAYED, HERE)),
                "Playable: streamed or here, most played first, a tie (Atari ST, PlayStation) in the library's order");
        T.eq("acpc,psx,nes,gb", slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_TV, UiPrefs.CSORT_PLAYED, PLAYED, HERE)),
                "On this phone: no streamed-only console among them");
        T.eq("acpc,atari-st,psx,nes", slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_STREAMED, UiPrefs.CSORT_PLAYED, PLAYED, HERE)),
                "Streamed");
        T.eq("acpc,atari-st,psx,nes,gb,vectrex", slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_ALL, UiPrefs.CSORT_PLAYED, PLAYED, HERE)),
                "All: what plays here first, each part most played first");
    }

    public static void testBeforeThePlayedNumbersArriveTheLibrarysOrderStands() {
        T.eq("atari-st,nes,psx,acpc,gb", slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_PLAYABLE, UiPrefs.CSORT_PLAYED, null, HERE)),
                "the console played most recently first");
    }

    /**
     * 0.27.19 on a phone: a cold start drew Home's row in the library's order (Amstrad CPC, Game Boy, PlayStation) for
     * 2-3 s until RomM's played numbers came with Home's side rows. The numbers kept from the last time stand in.
     */
    public static void testTheFirstPictureUsesTheNumbersKeptFromLastTime() {
        String line = LibraryActivity.playedLine(PLAYED);
        T.eq("acpc=246,atari-st=6,nes=3,psx=6", line, "kept as one line, in a fixed order");
        Map<String, Integer> kept = LibraryActivity.playedFrom(line);
        T.eq(slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_PLAYABLE, UiPrefs.CSORT_PLAYED, PLAYED, HERE)),
                slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_PLAYABLE, UiPrefs.CSORT_PLAYED, kept, HERE)),
                "the first picture's order is the one RomM's answer settles to");
    }

    /**
     * The numbers are kept under the person the library was fetched as, and only while that person is still on:
     * Home's round takes up to 90 s, and a switch to someone else meanwhile stored the first person's order under the
     * second, whose next start then opened in it.
     */
    public static void testTheNumbersAreKeptUnderThePersonTheyCameFor() {
        T.eq("s1|anna", LibraryActivity.playedKey("s1", "anna"), "a server and a person");
        T.eq(null, LibraryActivity.playedKey("s1", null), "nobody known: nothing kept");
        T.eq(null, LibraryActivity.playedKey(null, "anna"), "no server: nothing kept");
        T.eq("s1|anna", LibraryActivity.playedKeyNow("s1", "anna", "anna"), "the same person still on: kept for them");
        T.eq(null, LibraryActivity.playedKeyNow("s1", "anna", "ben"), "switched to someone else meanwhile: not kept for anyone");
        T.eq(null, LibraryActivity.playedKeyNow("s1", "anna", null), "being added (nobody on): not kept");
        T.eq(null, LibraryActivity.playedKeyNow("s1", null, "ben"), "fetched as nobody known: not kept under who came after");
    }

    public static void testTheRoundsAnswerIsKeptUnderItsOwnPerson() throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/LibraryActivity.java");
        String src = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
        int at = src.indexOf("private void side(final Data d)");
        String side = src.substring(at, src.indexOf("\n    }\n", at));
        T.yes(side.contains("playedKeyNow(d.serverId, d.profile, Profiles.activeId(this, d.serverId))"), "the round keeps by who it was asked for");
        f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/LibraryFetch.java");
        src = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
        at = src.indexOf("LibraryActivity.Data fetch(Store.Server s)");
        String fetch = src.substring(at, src.indexOf("\n    }\n", at));
        T.yes(fetch.indexOf("Profiles.sync(a, s, base)") < fetch.indexOf("d.profile = Profiles.activeId(a, sid)"), "the person is read after the sync");
        T.yes(fetch.contains("playedKey(sid, d.profile)"), "and the kept numbers read for that person");
    }

    public static void testKeptNumbersThatDontReadAreLeftOut() {
        T.eq(null, LibraryActivity.playedFrom(null), "nothing kept yet: the library's order");
        Map<String, Integer> m = LibraryActivity.playedFrom("nes=3,bad,=4,psx=x,gb=1");
        T.eq(2, m.size(), "only the parts that read");
        T.eq(3, m.get("nes"), "nes");
        T.eq(1, m.get("gb"), "gb");
        T.eq("", LibraryActivity.playedLine(new HashMap<String, Integer>()), "none played: an empty line");
    }

    public static void testShownFallsBackToTheKeptNumbers() throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/LibraryConsoles.java");
        String src = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
        int at = src.indexOf("List<LibraryActivity.Console> shownConsoles(");
        String body = src.substring(at, src.indexOf("\n    }\n", at));
        T.yes(body.contains("data.playedKept"), "until RomM's numbers arrive the kept ones order the consoles");
    }

    public static void testTheOtherSorts() {
        T.eq("acpc,atari-st,gb,nes,psx", slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_PLAYABLE, UiPrefs.CSORT_AZ, PLAYED, HERE)), "A-Z");
        T.eq("acpc,nes,psx,gb,atari-st", slugs(LibraryActivity.shown(ALL, UiPrefs.CSHOW_PLAYABLE, UiPrefs.CSORT_GAMES, PLAYED, HERE)), "most games");
    }

    /** The list is a new one each time: sorting it never reorders the library's own. */
    public static void testTheLibrarysListIsLeftAlone() {
        List<LibraryActivity.Console> lib = new ArrayList<>(ALL);
        LibraryActivity.shown(lib, UiPrefs.CSHOW_ALL, UiPrefs.CSORT_AZ, PLAYED, HERE);
        T.eq(slugs(ALL), slugs(lib), "the library's order");
    }

    /** Home's row and its All tile come from that one list, never from every console. */
    public static void testHomeAsksTheSameList() throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/HomeRows.java");
        String src = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
        int at = src.indexOf("View consolesRow(");
        T.yes(at > 0, "Home's consoles row found");
        String row = src.substring(at, src.indexOf("\n    }\n", at));
        T.yes(row.contains("shownConsoles(UiPrefs.CSORT_PLAYED)"), "the row takes the tab's consoles, most played first");
        T.no(row.contains("data.consoles"), "the row counts or lists every console");
        T.yes(row.contains("cshowNames("), "the row's line names the Filter it follows");
        T.no(row.contains("if (list.isEmpty()) return null"), "a Filter that leaves none hides the row without a word");
    }
}
