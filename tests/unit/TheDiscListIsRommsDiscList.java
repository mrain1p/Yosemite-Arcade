package com.yosemite.arcade;

import java.util.Arrays;
import java.util.List;

/**
 * Discs.order / number / tail: which files of a game folder are its discs and in what order. RomM refuses a start
 * disc or a swap that is not on its own list (utils/m3u.py, disc_files), so the app's list has to be that list.
 */
public final class TheDiscListIsRommsDiscList {

    private static List<Integer> order(String... names) { return Discs.order(Arrays.asList(names), null); }

    public static void testThePlaylistIsNotADisc() {
        T.eq(Arrays.asList(0, 1), order("Game (Disk 1).ipf", "Game (Disk 2).ipf", "Game.m3u"), "two disks, the .m3u left out");
    }

    public static void testNumberedDiscsComeInNumberOrderNotNameOrder() {
        T.eq(Arrays.asList(2, 0, 1), order("Game (Disc 10).chd", "Game (Disc 11).chd", "Game (Disc 2).chd"), "2 before 10");
        T.eq(Arrays.asList(1, 0), order("Game (Disk B).st", "Game (Disk A).st"), "letters count: A is 1");
        T.eq(Arrays.asList(1, 0), order("Game (Disk 2 of 2).dsk", "Game (Disk 1 of 2).dsk"), "\"of N\" is read");
    }

    public static void testANamedDiskComesAfterTheNumberedOnes() {
        // as RomM sorts them; a playlist can still start the game from the boot disk
        T.eq(Arrays.asList(1, 2, 0), order("Game (Boot Disk).ipf", "Game (Disk 1).ipf", "Game (Disk 2).ipf"), "numbered first");
    }

    public static void testTracksBesideASheetAreNotDiscs() {
        T.eq(Arrays.asList(0, 2), order("Game (Disc 1).cue", "Game (Disc 1).bin", "Game (Disc 2).cue", "Game (Disc 2).bin"),
                "with .cue sheets the .bin tracks are data");
        T.eq(Arrays.asList(0, 1), order("Game (Disc 1).bin", "Game (Disc 2).bin"), "without a sheet a .bin is a disc");
        T.eq(Arrays.asList(1, 0), order("Game (Disc 2).chd", "Game (Disc 1).gdi", "track01.bin", "track03.raw"),
                "a disc that stands on its own beside a sheet stays");
    }

    public static void testManualsPatchesAndNotesAreNotDiscs() {
        T.eq(Arrays.asList(0), Discs.order(Arrays.asList("Game (Disc 1).chd", "Game.pdf", "Fix.ips", "readme.txt"),
                Arrays.asList("game", "manual", null, null)), "only the disc");
    }

    public static void testWhatAFileNameClaims() {
        T.eq(2, Discs.number("Game (USA) (Disc 2).chd"), "Disc 2");
        T.eq(3, Discs.number("Game (CD3).cue"), "CD3");
        T.eq(2, Discs.number("Game (Disc 2A).chd"), "a split disc 2A is disc 2");
        T.eq(0, Discs.number("Game (CDi).chd"), "CDi is not disc 9");
        T.eq(0, Discs.number("Game (Boot Disk).ipf"), "a named disk claims no number");
    }

    public static void testNoStartOnALaterDiscWhereTheCardBelongsToTheFile() {
        T.eq(false, Discs.startsOnAnyDisc("psx"), "PlayStation: disc 2 on its own gets an empty memory card");
        T.eq(true, Discs.startsOnAnyDisc("amiga"), "Amiga: saves are on the disks");
        T.eq(true, Discs.startsOnAnyDisc("dc"), "Dreamcast: RomM starts the playlist on that disc");
    }

    public static void testTheListShowsWhatTellsDiscsApart() {
        T.eq("Disk 02", Discs.tail("Game (Europe) (Disk 02).ipf", "Game (Europe)"), "the part after the game's folder name");
        T.eq("Boot Disk", Discs.tail("Game (Europe) (Boot Disk).ipf", "Game (Europe)"), "a named disk");
        T.eq("(v1.1) (Disc 2)", Discs.tail("Game (USA) (v1.1) (Disc 2).chd", "Game (USA)"), "two tags stay as written");
        T.eq("Other Name (Disc 1).chd", Discs.tail("Other Name (Disc 1).chd", "Game (USA)"), "another name: the whole file name");
    }
}
