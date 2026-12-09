package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * "No free spot right now" says what holds the consoles (ClaimAnswer.holders): the game RomM's 409 names, with whoever
 * RomM's activity says streams it, then the console's other streamed games. Nothing when the 409 names no game; a
 * person the app doesn't know of (hidden, or not listed) leaves the game alone; another console's games and games
 * not streamed are never counted.
 */
public class NoFreeSpotNamesOnlyWhatRommSaysHoldsTheConsoles {

    private static LibraryActivity.Playing p(String who, String game, String platform, boolean streamed) {
        LibraryActivity.Playing x = new LibraryActivity.Playing();
        x.host = who;
        x.game = game;
        x.platform = platform;
        x.streamed = streamed;
        return x;
    }

    private static List<LibraryActivity.Playing> list(LibraryActivity.Playing... ps) { return new ArrayList<>(Arrays.asList(ps)); }

    public static void testNoGameNamedSaysNothing() {
        T.eq("", ClaimAnswer.holders("", "atari2600", list(p("Dad", "Pitfall!", "atari2600", true))),
                "the 409 named no game: nothing extra, even with people listed");
        T.eq("", ClaimAnswer.holders(null, "atari2600", null), "nothing at all");
    }

    public static void testTheNamedGameAloneWhenNobodyIsKnown() {
        T.eq("Playing now: Pitfall!", ClaimAnswer.holders("Pitfall!", "atari2600", null), "RomM's activity not read");
        T.eq("Playing now: Pitfall!", ClaimAnswer.holders("Pitfall!", "atari2600", list()), "nobody listed (hidden, or us)");
    }

    public static void testTheNamedGameWithWhoPlaysIt() {
        T.eq("Playing now: Pitfall! (Dad)", ClaimAnswer.holders("Pitfall!", "atari2600",
                list(p("Dad", "Pitfall!", "atari2600", true))), "one person");
        T.eq("Playing now: Pitfall! (Dad)", ClaimAnswer.holders("Pitfall!", "atari2600",
                list(p("Dad", "pitfall!", "atari2600", true), p("dad", "Pitfall!", "atari2600", true))),
                "the same person and game twice: once, under the name RomM's 409 wrote");
        T.eq("Playing now: Pitfall! (Dad and Sam)", ClaimAnswer.holders("Pitfall!", "atari2600",
                list(p("Dad", "Pitfall!", "atari2600", true), p("Sam", "Pitfall!", "atari2600", true))), "two people, one game");
    }

    public static void testTheConsolesOtherStreamedGamesFollow() {
        T.eq("Playing now: Pitfall! (Dad) and Contra (michael)", ClaimAnswer.holders("Pitfall!", "atari2600",
                list(p("michael", "Contra", "atari2600", true), p("Dad", "Pitfall!", "atari2600", true))),
                "the named game first, then the other");
        T.eq("Playing now: Pitfall! and Contra (michael)", ClaimAnswer.holders("Pitfall!", "atari2600",
                list(p("michael", "Contra", "atari2600", true))), "the named game's player unknown: the game alone");
    }

    public static void testOnlyThisConsolesStreamedGamesCount() {
        T.eq("Playing now: Pitfall!", ClaimAnswer.holders("Pitfall!", "atari2600",
                list(p("Sam", "Zelda", "snes", true))), "another console's game holds none of these seats");
        T.eq("Playing now: Pitfall!", ClaimAnswer.holders("Pitfall!", "atari2600",
                list(p("Dad", "Pitfall!", "atari2600", false), p("Sam", "Contra", "atari2600", false))),
                "played in a browser, not on a console: not counted");
        T.eq("Playing now: Pitfall! (Dad)", ClaimAnswer.holders("Pitfall!", "atari2600",
                list(p("Dad", "Pitfall!", "", true))), "a listing without its console is taken at its game's word");
    }

    public static void testALongListIsCut() {
        T.eq("Playing now: A (w), B (x), C (y) and 1 more", ClaimAnswer.holders("A", "psx", list(
                p("w", "A", "psx", true), p("x", "B", "psx", true), p("y", "C", "psx", true), p("z", "D", "psx", true))),
                "three games named, the rest counted");
    }
}
