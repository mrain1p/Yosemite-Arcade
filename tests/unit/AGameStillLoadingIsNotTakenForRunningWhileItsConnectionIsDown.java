package com.yosemite.arcade;

/**
 * GameShows (StreamActivity.waitForGame): a quiet start shows after 15 s of connected time, never while the stream is
 * reconnecting and never once RomM ended the game (review 2026-12-12 S1). It counted 15 s from the first picture
 * whatever happened: a drop in those seconds hid "Connection lost, reconnecting..." over a dead picture, told the
 * party the game started, and Home then saved and quit a game still loading (architecture rule 8).
 */
public final class AGameStillLoadingIsNotTakenForRunningWhileItsConnectionIsDown {

    /** Looks every 200 ms from..to (ms), all with the same facts; true when one of them says it runs. */
    private static boolean looks(GameShows g, long from, long to, boolean up, boolean ended) {
        boolean runs = false;
        for (long t = from; t <= to; t += 200) runs |= g.look(t, false, false, up, ended);
        return runs;
    }

    public static void testAQuietGameShowsAfterFifteenConnectedSeconds() {
        GameShows g = new GameShows();
        T.no(looks(g, 1000, 1000 + GameShows.QUIET_MS, true, false), "quiet, connected, 15 s: not yet");
        T.yes(g.look(1000 + GameShows.QUIET_MS + 200, false, false, true, false), "just past 15 s connected: it shows");
    }

    public static void testSoundOrAMovingPictureShowAtOnce() {
        GameShows g = new GameShows();
        T.yes(g.look(1000, true, false, true, false), "its first sound");
        T.yes(new GameShows().look(1000, false, true, true, false), "its picture moves");
    }

    public static void testTimeWithTheConnectionDownDoesNotCount() {
        GameShows g = new GameShows();
        T.no(looks(g, 1000, 6000, true, false), "5 s connected");
        T.no(looks(g, 6200, 30_000, false, false), "then 24 s reconnecting: never shows, though 29 s passed since the picture");
        T.no(looks(g, 30_200, 36_000, true, false), "back: 5.8 s more connected, 10.8 s in all");
        T.yes(looks(g, 36_200, 41_000, true, false), "15 s connected in all: it shows");
    }

    public static void testNeverOnceRommEndedTheGame() {
        GameShows g = new GameShows();
        T.no(looks(g, 1000, 40_000, true, true), "RomM ended it: the quiet wait never shows it");
        T.no(g.look(40_200, true, true, true, true), "nor sound or a moving picture");
    }
}
