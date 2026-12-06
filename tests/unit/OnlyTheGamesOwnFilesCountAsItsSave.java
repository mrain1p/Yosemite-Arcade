package com.yosemite.arcade;

/**
 * SaveArchives.isGameFile: which files of a stream save archive are the game's own save (memory card, battery
 * save), and which are there on every run whatever the player did.
 * Incident (0.26.7, 2026-12-04): counting the per-run files made every quit look like a new in-game save.
 */
public final class OnlyTheGamesOwnFilesCountAsItsSave {

    private static void game(String... names) { for (String n : names) T.yes(SaveArchives.isGameFile(n), "the game's own save: " + n); }

    private static void noise(String... names) { for (String n : names) T.no(SaveArchives.isGameFile(n), "not a game save: " + n); }

    public static void testMemoryCardsAndBatterySavesCount() {
        game("GC/USA/Card A/01-GP2E-PIKMIN2_SAVEDATA.gci",
                "saves/Super Mario 64 (USA).srm",
                "saves/mGBA/Mario Kart - Super Circuit.sav",
                "memcards/Mcd001.ps2",
                "Wii/title/00010000/52534245/data/savegame.dat",
                "usr/save/00050000/101c9400/user/80000001/game.sav",
                "Pokemon.sav");
    }

    public static void testSaveStateCopiesDoNot() {
        noise("StateSaves/GP2E01.s01",                       // Dolphin
                "states/Battle City.state",                   // RetroArch
                "sstates/SLUS-20062 (5E0F3D2A).00.p2s",        // PCSX2
                "savestates/anything.bin",
                "GC/StateSaves/GP2E01.s02",                   // the same folders further down
                "retroarch/states/Game.state1",
                "pcsx2/sstates/x.p2s",
                "Game.state", "Game.state12", "Game.state.auto", "GP2E01.s03", "slot.p2s");
    }

    public static void testFilesThatChangeOnEveryRunDoNot() {
        noise(".broker-manifest.json",                       // the archive's own list
                "GC/SRAM.raw",                                // the GameCube's clock and settings
                "saves/Pokemon Crystal.rtc",                  // a cartridge clock
                "Wii/fst.bin",
                "Wii/shared2/sys/SYSCONF",
                "usr/save/system/act/80000001/account.dat",   // Wii U system saves
                "nand/data/00000000000000000000000000000000/sysdata/00010011/00000000"); // 3DS system saves
        noise("hatari.nvram", "saves/hatari.nvram", "saves/hatari/hatari.nvram", // Atari ST: the emulator's settings
                "HATARI\\HATARI.NVRAM");                                          // (saves/hatari/: as the seat files it)
    }

    public static void testFoldersAndEmptyNamesDoNot() {
        noise("", "GC/", "saves/");
    }

    public static void testCaseAndBackslashesDoNotMatter() {
        noise("gc\\sram.raw", "GC\\SRAM.RAW", "STATESAVES\\GP2E01.S01", "Saves\\Game.RTC");
        game("GC\\USA\\Card A\\save.gci");
    }

    /** Names that only look like the per-run files stay game saves. */
    public static void testLookAlikesStillCount() {
        game("GC/SRAM.raw.gci",              // not the SRAM file itself
                "saves/United States.srm",    // "states" inside a word
                "saves/estates/house.sav",    // ...or inside a folder's name
                "saves/manifest.json",        // only the archive's own manifest at the top is dropped
                "saves/Game.nvram",           // only Hatari's own nvram is dropped, not every .nvram
                "nvram/sf2/eeprom",           // MAME / FBNeo nvram holds real high scores
                "saves/myhatari.nvram");      // a name that only ends like Hatari's
    }
}
