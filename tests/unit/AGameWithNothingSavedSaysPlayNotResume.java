package com.yosemite.arcade;

/**
 * Item 19b (2026-12-07): a game's page said "Resume" for a game the player had only played before (Mario Bros on the
 * test account: no save state, nothing saved in the game), and Resume then started it from the title screen. Resume
 * means there is something to continue from: a save state the stream starts from, or an in-game save. The stream
 * server files an archive on every quit, also without saving, so an archive alone is not a save.
 */
public class AGameWithNothingSavedSaysPlayNotResume {

    private static SaveArchives.Overview read(int realSaves, int unread) {
        SaveArchives.Overview o = new SaveArchives.Overview();
        for (int i = 0; i < realSaves; i++) o.versions.add(new SaveArchives.Version());
        o.unread = unread;
        return o;
    }

    public static void testASaveStateIsAlwaysResume() {
        T.yes(GameData.resumes(true, false, false, null), "a state, no archive");
        T.yes(GameData.resumes(true, false, true, read(0, 0)), "a state and empty archives");
    }

    public static void testNeverPlayedOrNothingArchivedIsPlay() {
        T.no(GameData.resumes(false, false, false, null), "nothing at all");
        T.no(GameData.resumes(false, false, false, read(0, 0)), "nothing at all, read");
    }

    public static void testArchivesWithoutAGameSaveArePlay() {
        T.no(GameData.resumes(false, false, true, read(0, 0)), "played and quit without saving: only state copies and settings");
    }

    public static void testAnInGameSaveIsResume() {
        T.yes(GameData.resumes(false, false, true, read(1, 0)), "a battery save or memory card to continue");
    }

    public static void testAnArchiveThatCouldntBeReadMayBeASave() {
        T.yes(GameData.resumes(false, false, true, read(0, 1)), "unreadable: maybe a save");
    }

    public static void testNotReadYetSaysPlayUntilTheReadSaysOtherwise() {
        T.no(GameData.resumes(false, false, true, null), "drawn before the archives were read: Play, Resume once one holds a save");
    }

    /**
     * 0.27.22: RomM files a RetroArch game's one battery save bare (.srm) when it differs from the one it served, so a
     * core with two different ones has something to continue, with no read (NES Zelda on the test account: four .srm).
     */
    public static void testTwoDifferentBareSavesOfOneCoreAreResumeWithoutARead() {
        T.yes(GameData.resumes(false, true, true, null), "nothing read");
        T.yes(GameData.resumes(false, true, true, read(0, 0)), "beside archives with no game save in them");
    }

    /**
     * Review of save-shots: a core's first quit had nothing served to compare with, so RomM files its battery save also
     * when the game never saved (Crash Bandicoot, 2Xtreme, Air Hockey on the test account: one swanstation .srm each,
     * the same empty memory card). One bare save alone is read like an archive: Play until it holds a save.
     */
    public static void testOneBareSaveAloneWaitsForTheRead() {
        T.no(GameData.resumes(false, false, true, null), "not read yet: Play");
        T.no(GameData.resumes(false, false, true, read(0, 0)), "the core's empty memory card: Play");
        T.yes(GameData.resumes(false, false, true, read(1, 0)), "it holds a save: Resume");
    }
}
