package com.yosemite.arcade;

/**
 * KeyAsk: a keyframe comes from the seat's one shared encoder, so it reaches everyone in the game. Alone, the asks go
 * as they always did. With others in, every ask that mends a picture waits 3 s, then 6, then 8; asks that start one
 * stay quick.
 * Seen 2026-12-13: a guest of a host on a software decoder got 38 keyframes in 186 s, each a burst on its connection:
 * the host's "frame let go" went at the 0.5 s base, and every wait for a keyframe asked again each second ("no
 * keyframe yet"), so even the asks that waited longer never really did.
 */
public final class AKeyframeAskWaitsLongerWhenOthersShareThePicture {
    private static final String LET_GO = "frame let go (software decoder)";

    public static void testAloneAHostAsksAsItAlwaysDid() {
        KeyAsk k = new KeyAsk();
        T.eq(0, k.ask(LET_GO, KeyAsk.HOST_MS, false, 0), "a frame let go: asked at once");
        T.eq(0, k.ask(LET_GO, KeyAsk.HOST_MS, false, 500), "again half a second on");
        T.eq(0, k.ask(LET_GO, KeyAsk.HOST_MS, false, 1000), "and again");
        k = new KeyAsk();
        T.eq(0, k.ask("decoder behind", KeyAsk.HOST_MS, false, 0), "behind: asked");
        T.eq(-1, k.ask("decoder behind", KeyAsk.HOST_MS, false, 999), "behind again: waits twice the base");
        T.eq(1, k.ask("no keyframe yet", KeyAsk.HOST_MS, false, 1000), "the follow-up waits only the base");
    }

    public static void testWithOthersInARepairWaitsThreeThenSixThenEightSeconds() {
        KeyAsk k = new KeyAsk();
        T.eq(0, k.ask(LET_GO, KeyAsk.HOST_MS, true, 0), "the first is asked at once");
        T.eq(3000L, k.gapMs(), "the next waits 3 s");
        T.eq(-1, k.ask(LET_GO, KeyAsk.HOST_MS, true, 2999), "a frame let go again");
        T.eq(-1, k.ask(KeyAsk.WAITING, KeyAsk.HOST_MS, true, 2999), "still no keyframe: held too");
        T.eq(2, k.ask(KeyAsk.WAITING, KeyAsk.HOST_MS, true, 3000), "3 s on: asked, two held back before it");
        T.eq(-1, k.ask(KeyAsk.WAITING, KeyAsk.HOST_MS, true, 8999), "then 6 s");
        T.eq(1, k.ask(KeyAsk.WAITING, KeyAsk.HOST_MS, true, 9000), "asked at 9 s");
        T.eq(-1, k.ask("decoder behind", KeyAsk.HOST_MS, true, 16_999), "then 8 s");
        T.eq(1, k.ask("decoder behind", KeyAsk.HOST_MS, true, 17_000), "asked at 17 s");
        T.eq(-1, k.ask(KeyAsk.WAITING, KeyAsk.HOST_MS, true, 24_999), "8 s stays the longest");
        T.eq(1, k.ask(KeyAsk.WAITING, KeyAsk.HOST_MS, true, 25_000), "asked at 25 s");
    }

    public static void testWithOthersInAnAskThatStartsAPictureStaysQuick() {
        KeyAsk k = new KeyAsk();
        T.eq(0, k.ask(LET_GO, KeyAsk.HOST_MS, true, 0), "a repair");
        T.eq(0, k.ask("surface ready", KeyAsk.HOST_MS, true, 500), "a new surface: half a second on");
        T.eq(0, k.ask("no keyframe yet", KeyAsk.HOST_MS, true, 1000), "and its follow-up");
        T.eq(-1, k.ask(KeyAsk.WAITING, KeyAsk.HOST_MS, true, 2999), "a repair still waits its 3 s");
    }

    public static void testWithOthersInTheWaitStartsOverAfterThirtyQuietSeconds() {
        KeyAsk k = new KeyAsk();
        k.ask(LET_GO, KeyAsk.HOST_MS, true, 0);
        k.ask(LET_GO, KeyAsk.HOST_MS, true, 3000);
        k.ask(LET_GO, KeyAsk.HOST_MS, true, 9000);
        T.eq(8000L, k.gapMs(), "the wait grew to 8 s");
        T.eq(0, k.ask(LET_GO, KeyAsk.HOST_MS, true, 39_001), "30 s with none: asked");
        T.eq(3000L, k.gapMs(), "and the next waits 3 s again");
        T.eq(-1, k.ask(LET_GO, KeyAsk.HOST_MS, true, 42_000), "held 2999 ms on");
        T.eq(1, k.ask(LET_GO, KeyAsk.HOST_MS, true, 42_001), "asked 3 s on");
    }

    public static void testAGuestsRepairWaitsThreeSeconds() {
        KeyAsk k = new KeyAsk();
        T.eq(0, k.ask("frame let go (guest)", KeyAsk.GUEST_MS, true, 0), "asked");
        T.eq(-1, k.ask("frame let go (guest)", KeyAsk.GUEST_MS, true, 2999), "held");
        T.eq(1, k.ask("frame let go (guest)", KeyAsk.GUEST_MS, true, 3000), "asked 3 s on");
    }

    public static void testTheRepairAsksAreTheOnesThatHadAPicture() {
        T.yes(KeyAsk.repair(LET_GO), "a frame let go");
        T.yes(KeyAsk.repair("frame let go (guest)"), "a guest's");
        T.yes(KeyAsk.repair(KeyAsk.WAITING), "the follow-up of a repair");
        T.yes(KeyAsk.repair(VideoPipe.OLDER_ASK), "built on an older frame");
        for (String start : new String[] { "surface ready", "no keyframe yet", "no picture yet", "decoder output stopped",
                "unknown codec 9", null }) {
            T.no(KeyAsk.repair(start), "starts a picture: " + start);
        }
    }
}
