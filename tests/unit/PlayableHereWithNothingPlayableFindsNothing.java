package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;

/**
 * Search's "Playable here" filter names the consoles that play on this device. Up to 0.27.65 a library where none
 * did (a server that streams nothing, on a device that plays nothing itself) sent no console at all, which RomM
 * reads as "every console": the results were every game, shown under "playable here". Now no console's id is sent
 * (platform_ids=0), which RomM answers with no games (asked of the real server on 2026-12-10: total 0).
 */
public final class PlayableHereWithNothingPlayableFindsNothing {

    public static void testNothingPlayableAsksForNoConsole() {
        T.eq("&platform_ids=0", SearchFilters.playableParam(Collections.<Integer>emptyList()), "no console plays here");
    }

    public static void testPlayableConsolesAreNamedEachOnce() {
        T.eq("&platform_ids=5", SearchFilters.playableParam(Arrays.asList(5)), "one console");
        T.eq("&platform_ids=5&platform_ids=9", SearchFilters.playableParam(Arrays.asList(5, 9)), "two consoles");
    }

    public static void testOneConsolePickedIsThatConsole() {
        T.eq("&platform_ids=9", new SearchFilters().platformParam(9, null), "a picked console needs no list");
    }
}
