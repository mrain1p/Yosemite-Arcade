package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * SaveVersions: the game page's in-game saves and what Tidy up removes, with RetroArch's bare battery saves.
 * Incident (0.27.21, 2026-12-07): since RomM's update a RetroArch game with one battery save has it filed bare
 * ("<rom> [2026-12-07_10-05-18-707].srm" under the core's name), only when it changed, and no archive. The game page
 * listed archives only, so NES Zelda's four saves on the test account showed nothing under "Your in-game saves".
 */
public final class ABareBatterySaveIsAnInGameSaveOfItsOwn {

    private static final long MIN = 60_000;

    /** A bare save filed at minute t with this content_hash. */
    private static SaveVersions.Copy bare(int id, long t, String hash) {
        SaveVersions.Copy c = new SaveVersions.Copy();
        c.id = id;
        c.created = c.updated = t * MIN;
        c.bare = true;
        c.emulator = "mesen";
        c.content = hash;
        return c;
    }

    /** A save archive filed at minute t with this card ("" none, null unreadable). */
    private static SaveVersions.Copy archive(int id, long t, String card) {
        SaveVersions.Copy c = new SaveVersions.Copy();
        c.id = id;
        c.created = c.updated = t * MIN;
        c.emulator = "retroarch";
        c.content = card;
        return c;
    }

    private static SaveVersions.Copy pictured(SaveVersions.Copy c) { c.picture = true; return c; }

    private static List<Integer> ids(List<SaveVersions.Copy> copies) {
        List<Integer> out = new ArrayList<>();
        for (SaveVersions.Copy c : copies) out.add(c.id);
        java.util.Collections.sort(out);
        return out;
    }

    private static List<Integer> newest(SaveVersions.Plan p) {
        List<Integer> out = new ArrayList<>();
        for (SaveVersions.Version v : p.versions) out.add(v.newest().id);
        return out;
    }

    // ---- grouping ---------------------------------------------------------------------------------------------

    /** Zelda on the test account: four .srm, each different (RomM files one only when it changed). */
    public static void testEachDifferentBareSaveIsOneInGameSaveNewestFirst() {
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(bare(423, 1, "906805"), bare(426, 47, "dc5a01"),
                bare(424, 9, "b7bc56"), bare(425, 43, "f374ef")), 0, 5);
        T.eq(Arrays.asList(426, 425, 424, 423), newest(p), "one tile each, newest first");
        T.eq(0, p.spare.size(), "nothing to tidy");
        T.yes(p.versions.get(0).bare, "a bare save");
    }

    public static void testTheSameContentFiledAgainIsOneSaveWithCopies() {
        // saved A, then B, then back to A: RomM compares with the newest only, so A is filed twice
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(bare(1, 1, "A"), bare(2, 2, "B"), bare(3, 3, "A")), 0, 5);
        T.eq(Arrays.asList(3, 2), newest(p), "A (newest copy 3), then B");
        T.eq(2, p.versions.get(0).copies.size(), "A's two copies");
    }

    public static void testBareSavesAndArchivesShareOneNewestFirstList() {
        // a RetroArch game filed archives before RomM's update, then bare saves
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(archive(10, 1, "saves/Game.srm:1;"), archive(11, 2, "saves/Game.srm:2;"),
                bare(12, 3, "C"), archive(13, 4, "saves/Game.srm:2;"), bare(14, 5, "D")), 0, 5);
        T.eq(Arrays.asList(14, 13, 12, 10), newest(p), "both kinds by time; archive 13 and 11 are one save");
        T.no(p.versions.get(1).bare, "13 is an archive");
    }

    /**
     * Review of save-shots: RomM restores the .srm written last (updated_at), and the in-browser player writes into its
     * own row, so that row's created_at is its first save. Zelda.srm made in the browser Oct 1 and saved again Dec 6,
     * a stream's stamped save from Dec 1: the browser's is the newest, dated Dec 6 (the start screen offers it first).
     */
    public static void testTheBrowserPlayersRowIsDatedByItsLastWrite() {
        SaveVersions.Copy web = bare(1, 1, "W");
        web.emulator = "fceumm";
        web.updated = 100 * MIN;
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(web, bare(2, 50, "S")), 0, 5);
        T.eq(Arrays.asList(1, 2), newest(p), "the browser's save first");
        T.eq(100 * MIN, SaveVersions.written(p.versions.get(0).newest()), "dated by its last write");
        T.eq(SaveVersions.restoredBare(Arrays.asList(web, bare(2, 50, "S"))).id, p.versions.get(0).newest().id, "the one RomM restores");
        SaveVersions.Copy rewritten = archive(3, 2, "saves/G.srm:1;");
        rewritten.updated = 200 * MIN; // made the one RomM restores (StreamActivity.makeRestored): still its quit
        T.eq(2 * MIN, SaveVersions.written(rewritten), "an archive is dated by its quit");
    }

    /**
     * Review of save-shots: the start screen read up to 12 archive cards before every start on a save-picker console
     * (Dreamcast, PSP: an archive at every quit) to offer one card. It reads newest first and stops at the first save,
     * and that is the game page's first tile.
     */
    public static void testTheStartScreenReadsOnlyUntilTheFirstSave() {
        List<SaveVersions.Copy> all = new ArrayList<>();
        for (int i = 1; i <= 10; i++) all.add(archive(i, i, i <= 7 ? "saves/G.vmu:" + i + ";" : ""));
        final List<Integer> read = new ArrayList<>();
        SaveVersions.Copy c = SaveVersions.firstSave(all, 12, x -> { read.add(x.id); return !x.content.isEmpty(); });
        T.eq(7, c.id, "archives 10, 9, 8 hold only a state's copy");
        T.eq(Arrays.asList(10, 9, 8, 7), read, "four cards read, not ten");
        T.eq(SaveVersions.plan(all, 0, 5).versions.get(0).newest().id, c.id, "the game page's first tile");
        T.eq(null, SaveVersions.firstSave(all, 3, x -> !x.content.isEmpty()), "past maxRead nothing more is read");
    }

    public static void testTheStartScreenSkipsACoresEmptyFirstSave() {
        final List<Integer> read = new ArrayList<>();
        SaveVersions.Reads r = x -> { read.add(x.id); return !"E".equals(x.content); };
        T.eq(null, SaveVersions.firstSave(Arrays.asList(bare(1, 1, "E")), 12, r), "Crash Bandicoot: only the empty card");
        T.eq(3, SaveVersions.firstSave(Arrays.asList(bare(1, 1, "E"), bare(3, 3, "B")), 12, r).id, "a later one is a save, unread");
        T.eq(Arrays.asList(1), read, "only the first one filed was read");
    }

    public static void testABareSaveWithoutAHashIsASaveOfItsOwn() {
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(bare(1, 1, ""), bare(2, 2, ""), bare(3, 3, null)), 0, 5);
        T.eq(3, p.versions.size(), "nothing says they are the same");
        T.eq(0, p.spare.size(), "and none is spare");
    }

    public static void testABareSaveShowsItsOwnPictureNeverAStates() {
        SaveVersions.Copy filedWithState = bare(2, 2, "A");
        filedWithState.withState = true;
        filedWithState.statePicture = true;
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(pictured(bare(1, 1, "A")), filedWithState), 0, 5);
        SaveVersions.Version v = p.versions.get(0);
        T.eq(null, v.state, "no state goes with a bare save on the page");
        T.eq(1, SaveVersions.picturedCopy(v).id, "the copy with the game's last picture");
    }

    // ---- tidy up ------------------------------------------------------------------------------------------------

    public static void testACopyOfTheSameContentIsSpare() {
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(bare(1, 1, "A"), bare(2, 2, "B"), bare(3, 3, "A"), bare(4, 4, "B")), 0, 5);
        T.eq(Arrays.asList(1, 2), ids(p.spare), "the older copy of A and of B go; the newest of each stays");
    }

    /**
     * Review of save-shots: a stream started with nothing picked restores the in-browser player's Zelda.srm; quit without
     * saving, and RomM compares only with the seat core's own folder, so it files a stamped copy of the same content.
     * Tidy up must not take the browser player's row as a spare copy of it.
     */
    public static void testTheBrowserPlayersOwnRowIsNeverASpareCopy() {
        SaveVersions.Copy web = bare(1, 1, "H");
        web.emulator = "fceumm";
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(web, bare(2, 2, "H"), bare(3, 3, "H")), 0, 5);
        T.eq(1, p.versions.size(), "one in-game save");
        T.eq(Arrays.asList(2), ids(p.spare), "only the seat's older copy in its own folder");
        SaveVersions.Plan q = SaveVersions.plan(Arrays.asList(web, pictured(bare(2, 2, "H")), bare(3, 3, "H"), bare(4, 4, "H")), 0, 5);
        T.eq(Arrays.asList(3), ids(q.spare), "the pictured copy stands for the seat's folder; 4 is the one RomM restores");
    }

    public static void testTheCopyHoldingThePictureStays() {
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(pictured(bare(1, 1, "A")), bare(2, 2, "A"), bare(3, 3, "A"), bare(4, 4, "B")), 0, 5);
        // 4 (B) is the one RomM restores; of A the pictured copy 1 stays, not the newest
        T.eq(Arrays.asList(2, 3), ids(p.spare), "A's copies without the picture");
    }

    public static void testTheBareSaveRomMRestoresStays() {
        // A filed last (3) but copy 1 rewritten later: RomM restores by updated_at, then the higher id
        SaveVersions.Copy rewritten = bare(1, 1, "A");
        rewritten.updated = 10 * MIN;
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(rewritten, bare(2, 2, "B"), pictured(bare(3, 3, "A"))), 0, 5);
        T.eq(1, SaveVersions.restoredBare(Arrays.asList(rewritten, bare(2, 2, "B"))).id, "written last");
        T.eq(0, p.spare.size(), "1: RomM restores it; 3: it holds the picture");
    }

    public static void testSameUpdatedTimeTheHigherIdIsRestored() {
        T.eq(7, SaveVersions.restoredBare(Arrays.asList(bare(5, 3, "A"), bare(7, 3, "B"), bare(6, 3, "C"))).id, "same second");
        T.eq(null, SaveVersions.restoredBare(Arrays.asList(archive(1, 1, "x"))), "archives are not bare saves");
    }

    public static void testACopyFiledWithAStateStays() {
        SaveVersions.Copy withState = bare(1, 1, "A");
        withState.withState = true; // a state started from it names it as the save (StreamActivity.pairedSave)
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(withState, bare(2, 2, "A"), bare(3, 3, "B")), 0, 5);
        T.eq(0, p.spare.size(), "1 goes with its state, 2 is A's newest, 3 is restored");
    }

    public static void testADifferentBareSaveIsNeverRemovedWhole() {
        List<SaveVersions.Copy> all = new ArrayList<>();
        for (int i = 1; i <= 8; i++) all.add(bare(i, i, "S" + i));
        SaveVersions.Plan p = SaveVersions.plan(all, 0, 5);
        T.eq(8, p.versions.size(), "eight saves");
        T.eq(0, p.spare.size(), "past the newest five too: RomM keeps its own count of them");
    }

    /** Archives keep their rules: past the newest few an in-game save goes whole, and they count bare saves too. */
    public static void testOlderArchivesPastTheNewestGoAndBareSavesCountAmongThem() {
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(archive(1, 1, "saves/G.srm:1;"), archive(2, 2, "saves/G.srm:2;"),
                bare(3, 3, "C"), bare(4, 4, "D")), 0, 2);
        T.eq(Arrays.asList(1, 2), ids(p.spare), "the two bare saves are the newest two");
    }

    public static void testArchiveRulesStayAsTheyWere() {
        SaveVersions.Copy stateCopy = archive(3, 3, "");
        stateCopy.withState = true;
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(archive(1, 1, ""), archive(2, 2, null), stateCopy,
                archive(4, 4, "saves/G.srm:1;"), archive(5, 5, "saves/G.srm:1;"), archive(6, 6, "")), 6, 5);
        T.eq(1, p.unread, "2 couldn't be read");
        T.eq(Arrays.asList(1, 4), ids(p.spare), "1: only a state's copy, no state; 4: an older copy of 5. Kept: 2 unread, 3 with its state, 6 restored");
    }
}
