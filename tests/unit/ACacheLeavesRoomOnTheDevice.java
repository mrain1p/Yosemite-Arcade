package com.yosemite.arcade;

/** Review L21: the caches keep what the player chose, but never more than a third of the space left. */
public final class ACacheLeavesRoomOnTheDevice {
    private static final long MB = 1024L * 1024L;

    public static void testPlentyOfSpaceKeepsTheChoice() {
        T.eq(1024 * MB, ImageCache.room(1024 * MB, 20_000 * MB, 0), "20 GB free: 1 GB as chosen");
    }

    public static void testLittleSpaceKeepsLess() {
        T.eq(300 * MB, ImageCache.room(1024 * MB, 600 * MB, 300 * MB), "600 MB free plus 300 kept: a third of 900");
        T.eq(32 * MB, ImageCache.room(1024 * MB, 30 * MB, 0), "almost full: still 32 MB");
        T.eq(0L, ImageCache.room(0, 20_000 * MB, 0), "Off stays off");
    }
}
