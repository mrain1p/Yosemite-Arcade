package com.yosemite.arcade;

/**
 * Play together's "Open · 3 min" on a friend's game is how long this run has gone. The start time was asked once per
 * person and game and kept (TogetherData's SINCE), and asked again only for someone with no time yet: a friend who
 * quit a game and started the same one again kept the first start. Seen 2026-12-11 (Fire TV hosts, the Streamer
 * looks): "Open · 15 min" three minutes after the start; 15 minutes was their earlier run of the same game.
 * Now the list of who plays what brings each game's start with every answer (Presence.everyone, Playing.since) and
 * the card reads that; what was asked before is only the fallback for a game the list has no start for.
 */
public final class AFriendsGameSaysHowLongThisRunHasGone {

    private static LibraryActivity.Playing game(long since) {
        LibraryActivity.Playing p = new LibraryActivity.Playing();
        p.host = "sam-nobody-asked-about";
        p.romId = 987_654;
        p.since = since;
        return p;
    }

    public static void testTheCardReadsTheStartTheListBrought() {
        long now = System.currentTimeMillis();
        T.eq("3 min", TogetherData.running(game(now - 3 * 60_000L - 5_000)), "started three minutes ago: 3 min");
        T.eq("1 h 5 min", TogetherData.running(game(now - 65 * 60_000L - 5_000)), "an hour and five minutes");
        T.eq("1 min", TogetherData.running(game(now - 10_000)), "just started: 1 min, never 0");
    }

    public static void testAGameWithNoStartFallsBackToWhatWasAskedBefore() {
        T.eq("", TogetherData.running(game(0)), "no start from the list and none asked for this person and game: nothing shown");
        T.eq(TogetherData.running("sam-nobody-asked-about", 987_654), TogetherData.running(game(0)), "the same answer as before the change");
    }
}
