package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * Review of save-shots (2026-12-07): RomM files a RetroArch game's battery save bare only when it differs from the one it
 * served at that start (handler/streaming/saves.py, _store_save_file with served_head), but a core's first quit of a game
 * had nothing served, so it is filed also when the game never saved. On the test account Crash Bandicoot, 2Xtreme and
 * Air Hockey each had one swanstation .srm, the same empty memory card ("MC", every directory frame 0xA0), and their
 * pages and Home said Resume, with a "Your in-game saves" tile for an empty card. Measured that day on its other .srm:
 * Virtual Jaguar's and mgba's empty ones are one byte throughout, mupen64plus's (40 Winks) has formatted paks and no
 * note, mednafen_pce's is "HUBM" and nothing else; Zelda's, Mario 64's and Yoshi's Island's hold saves.
 */
public final class TheEmptySaveACoreFilesAtItsFirstQuitIsNoSave {

    private static SaveVersions.Copy bare(int id, long t, String emulator, String hash) {
        SaveVersions.Copy c = new SaveVersions.Copy();
        c.id = id;
        c.created = c.updated = t * 60_000;
        c.bare = true;
        c.emulator = emulator;
        c.content = hash;
        return c;
    }

    // ---- what an empty one looks like -------------------------------------------------------------------------

    public static void testOneByteThroughoutIsEmpty() {
        T.yes(SaveVersions.blank(new byte[8192]), "zeros (Virtual Jaguar, mupen's pak-less cores)");
        byte[] ff = new byte[131072];
        Arrays.fill(ff, (byte) 0xFF);
        T.yes(SaveVersions.blank(ff), "0xFF (mgba)");
        T.yes(SaveVersions.blank(new byte[0]), "an empty file");
        ff[5000] = 1;
        T.no(SaveVersions.blank(ff), "one byte written");
        T.no(SaveVersions.blank(null), "nothing read");
    }

    private static byte[] psCard() {
        byte[] b = new byte[0x20000];
        Arrays.fill(b, (byte) 0xFF);
        b[0] = 'M';
        b[1] = 'C';
        for (int i = 1; i < 16; i++) b[i * 0x80] = (byte) 0xA0; // free
        return b;
    }

    public static void testAPlayStationCardWithNoSaveIsEmpty() {
        byte[] b = psCard();
        T.yes(SaveVersions.blank(b), "every frame free");
        b[3 * 0x80] = (byte) 0xA1;
        T.yes(SaveVersions.blank(b), "a deleted save is no save");
        b[3 * 0x80] = (byte) 0x51;
        T.no(SaveVersions.blank(b), "a save in block 3");
    }

    private static byte[] n64() {
        byte[] b = new byte[0x48800];
        Arrays.fill(b, 0, 0x800, (byte) 0xFF);
        for (int p = 0; p < 4; p++) {
            int at = 0x800 + p * 0x8000;
            for (int i = 0; i < 0x100; i++) b[at + 0x100 + i] = 3; // the pak's index table, formatted
            b[at + 0x20] = (byte) 0xFE;
        }
        Arrays.fill(b, 0x20800, 0x48800, (byte) 0xFF);
        return b;
    }

    public static void testAnN64FileWithNothingSavedIsEmpty() {
        T.yes(SaveVersions.blank(n64()), "40 Winks: formatted paks, no note, EEPROM / SRAM / flash untouched");
        byte[] eeprom = n64();
        eeprom[0x10] = 0x41;
        T.no(SaveVersions.blank(eeprom), "Mario 64 wrote its EEPROM");
        byte[] note = n64();
        note[0x800 + 2 * 0x8000 + 0x300] = 0x4E;
        T.no(SaveVersions.blank(note), "a note in pak 3");
        byte[] sram = n64();
        sram[0x21000] = 0;
        T.no(SaveVersions.blank(sram), "SRAM written");
    }

    public static void testPcEngineBackupRamWithNoFileIsEmpty() {
        byte[] b = new byte[2048];
        b[0] = 'H'; b[1] = 'U'; b[2] = 'B'; b[3] = 'M'; b[5] = (byte) 0x88; b[6] = 0x10; b[7] = (byte) 0x80;
        T.yes(SaveVersions.blank(b), "21 Emon: the header alone");
        b[0x10] = 0x20;
        T.no(SaveVersions.blank(b), "a file in it");
    }

    public static void testAGameThatWritesOnItsFirstBootCountsAsASave() {
        byte[] b = new byte[8192];
        b[1] = 'Z'; // Zelda's file header
        T.no(SaveVersions.blank(b), "can't be told from a save");
    }

    // ---- which ones may be empty, and the page --------------------------------------------------------------------

    public static void testOnlyTheFirstEachCoreFiledMayBeEmpty() {
        List<SaveVersions.Copy> l = Arrays.asList(bare(5, 5, "mesen", "C"), bare(3, 3, "mesen", "B"), bare(1, 1, "mesen", "A"),
                bare(4, 4, "fceumm", "D"), bare(9, 9, "fceumm", "E"));
        T.eq(new HashSet<>(Arrays.asList(1, 4)), SaveVersions.firstFiled(l), "mesen's 1 and fceumm's 4");
    }

    public static void testTwoDifferentOnesOfACoreHoldASaveWithoutARead() {
        T.no(SaveVersions.changedOnce(Arrays.asList(bare(1, 1, "swanstation", "8a250f"))), "one alone: read it");
        T.no(SaveVersions.changedOnce(Arrays.asList(bare(1, 1, "mesen", "A"), bare(2, 2, "mesen", "A"))), "the same twice");
        T.no(SaveVersions.changedOnce(Arrays.asList(bare(1, 1, "mesen", "A"), bare(2, 2, "fceumm", "B"))), "two cores' first ones");
        T.yes(SaveVersions.changedOnce(Arrays.asList(bare(1, 1, "mesen", "A"), bare(2, 2, "mesen", "B"))), "changed once");
        T.no(SaveVersions.changedOnce(Arrays.asList(bare(1, 1, "mesen", ""), bare(2, 2, "mesen", null))), "no hash: nothing known");
    }

    public static void testAnEmptyOneIsNeitherShownNorRemoved() {
        SaveVersions.Copy empty = bare(319, 1, "swanstation", "8a250f");
        empty.blank = true;
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(empty), 0, 5);
        T.eq(0, p.versions.size(), "Crash Bandicoot: no in-game save");
        T.eq(0, p.spare.size(), "and nothing to tidy: RomM restores it, and keeps its own count");
        SaveVersions.Copy first = bare(1, 1, "mesen", "E");
        first.blank = true;
        p = SaveVersions.plan(Arrays.asList(first, bare(2, 2, "mesen", "S")), 0, 5);
        T.eq(1, p.versions.size(), "the save made after it");
        T.eq(2, p.versions.get(0).newest().id, "2");
    }
}
