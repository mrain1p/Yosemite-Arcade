package com.yosemite.arcade;

/**
 * Background music on the website view. Review 2026-12-08 (WL-D3): an address that couldn't be played failed
 * silently and was tried again every time the screen came back. Now it is said once and left for a while.
 */
public final class ABadMusicAddressIsNotTriedAtEveryReturn {

    private static final String RADIO = "https://radio.example.com/stream";

    public static void testAFailedAddressRestsAWhile() {
        T.yes(BackgroundMusic.worthTrying(RADIO, null, 0, 1_000), "never failed: tried");
        T.no(BackgroundMusic.worthTrying(RADIO, RADIO, 1_000, 61_000), "failed a minute ago: not again yet");
        T.yes(BackgroundMusic.worthTrying(RADIO, RADIO, 1_000, 1_000 + BackgroundMusic.RETRY_MS), "tried again after a while");
    }

    public static void testAChangedAddressIsTriedAtOnce() {
        T.yes(BackgroundMusic.worthTrying("https://other.example.com/live", RADIO, 1_000, 2_000), "another address");
    }

    public static void testNoAddressIsNoMusic() {
        T.no(BackgroundMusic.worthTrying("", null, 0, 1_000), "empty");
        T.no(BackgroundMusic.worthTrying(null, null, 0, 1_000), "none");
    }
}
