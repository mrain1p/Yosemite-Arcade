package com.yosemite.arcade;

/** Review S23: an end filed under the claim's console name counts when the game page asks by the game's own. */
public final class AnEndUnderTheStreamsConsoleNameCountsForTheGamesOwn {
    public static void testTheGamesSlugFindsTheClaimsEnd() {
        long now = 1_000_000_000L;
        Lockout.alias("test-gc-game", "test-gc-stream");
        Lockout.over("s23-claim", "test-gc-stream", "A Game", now);
        T.yes(Lockout.justEnded("test-gc-stream", now + 1000, 10_000), "by the claim's name");
        T.yes(Lockout.justEnded("test-gc-game", now + 1000, 10_000), "by the game's own name too");
        T.no(Lockout.justEnded("test-other", now + 1000, 10_000), "another console");
        T.no(Lockout.justEnded("test-gc-game", now + 20_000, 10_000), "long ago");
    }
}
