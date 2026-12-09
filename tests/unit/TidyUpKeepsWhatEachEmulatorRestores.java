package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * SaveVersions.plan with one restore target per emulator (SP-D4, review 2026-12-08). RomM restores the newest archive
 * the console's own emulator wrote (handler/streaming/saves.py newest_restorable), so a game played on two emulators
 * (the console's emulator changed in RomM's streaming config) has two. Tidy up protected only the newest of any
 * emulator: the other one's target could go, and the next start on that emulator restored an older save.
 */
public final class TidyUpKeepsWhatEachEmulatorRestores {

    private static SaveVersions.Copy archive(int id, long minute, String emulator, String card) {
        SaveVersions.Copy c = new SaveVersions.Copy();
        c.id = id;
        c.created = c.updated = minute * 60_000;
        c.emulator = emulator;
        c.content = card;
        return c;
    }

    private static List<Integer> spare(SaveVersions.Plan p) {
        List<Integer> out = new ArrayList<>();
        for (SaveVersions.Copy c : p.spare) out.add(c.id);
        return out;
    }

    /** Six newer RetroArch saves push Dolphin's only one out of the newest five: it is still what Dolphin restores. */
    public static void testTheOtherEmulatorsRestoreTargetIsKept() {
        List<SaveVersions.Copy> all = new ArrayList<>(Arrays.asList(archive(1, 1, "dolphin", "saves/G.gci:d;")));
        for (int i = 0; i < 6; i++) all.add(archive(10 + i, 10 + i, "retroarch", "saves/G.srm:" + i + ";"));
        SaveVersions.Plan p = SaveVersions.plan(all, new HashSet<>(Arrays.asList(1, 15)), 5);
        T.yes(!spare(p).contains(1), "Dolphin's restore target stays: " + spare(p));
        T.yes(!spare(p).contains(15), "RetroArch's newest stays");
    }

    /** The old one-target form still keeps only that one (an older RetroArch save beyond the newest five goes). */
    public static void testOneTargetKeepsOnlyThatOne() {
        List<SaveVersions.Copy> all = new ArrayList<>(Arrays.asList(archive(1, 1, "dolphin", "saves/G.gci:d;")));
        for (int i = 0; i < 6; i++) all.add(archive(10 + i, 10 + i, "retroarch", "saves/G.srm:" + i + ";"));
        SaveVersions.Plan p = SaveVersions.plan(all, 15, 5);
        T.yes(spare(p).contains(1), "without its emulator named, Dolphin's old one is spare: " + spare(p));
    }
}
