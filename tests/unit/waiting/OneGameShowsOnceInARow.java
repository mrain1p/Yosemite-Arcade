package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Library.oneEach: in rows RomM can't fold itself (Recently played), a second copy of the same game on the same
 * console (another disc, region or revision) is left out; the same name on another console stays.
 * The owner asked why a game showed "20 versions" (0.16.0, 2026-12-01): Amiga games are one file per disk.
 * WAITING (not compiled, see ../README.md): Library can't be loaded on the PC (its static cover cache needs
 * android.util.LruCache and Build.SUPPORTED_64_BIT_ABIS). Move oneEach to a plain class, then move this file up.
 */
public final class OneGameShowsOnceInARow {

    private static Library.Game game(int id, String name, String platform, int... others) {
        Library.Game g = new Library.Game();
        g.id = id;
        g.name = name;
        g.platform = platform;
        g.others = others;
        return g;
    }

    private static List<Integer> ids(List<Library.Game> games) {
        List<Integer> out = new ArrayList<>();
        for (Library.Game g : games) out.add(g.id);
        return out;
    }

    public static void testAnotherCopyOnTheSameConsoleIsLeftOut() {
        List<Library.Game> row = Arrays.asList(game(1, "Pikmin 2", "ngc"), game(2, "pikmin 2", "ngc"), game(3, "Pikmin", "ngc"));
        T.eq(Arrays.asList(1, 3), ids(Library.oneEach(row)), "the first copy stays (the row's order is most recent first)");
    }

    public static void testTheSameNameOnAnotherConsoleStays() {
        List<Library.Game> row = Arrays.asList(game(1, "Tetris", "gb"), game(2, "Tetris", "nes"));
        T.eq(Arrays.asList(1, 2), ids(Library.oneEach(row)), "two consoles, two games");
    }

    /** Versions RomM lists under a game (its sibling ids) are that game, whatever they're called. */
    public static void testAListedVersionIsLeftOutEvenWithAnotherName() {
        List<Library.Game> row = Arrays.asList(game(10, "Monkey Island 2 (Disk 1)", "amiga", 11, 12), game(11, "Monkey Island 2 (Disk 2)", "amiga", 10, 12),
                game(20, "Lemmings", "amiga"), game(12, "Monkey Island 2 (Disk 3)", "amiga", 10, 11));
        T.eq(Arrays.asList(10, 20), ids(Library.oneEach(row)), "one tile for the three disks");
    }

    public static void testAnEmptyRowStaysEmpty() {
        T.eq(new ArrayList<Integer>(), ids(Library.oneEach(new ArrayList<Library.Game>())), "nothing in, nothing out");
    }
}
