package com.yosemite.arcade;

/**
 * Item 19a (2026-12-07): after a crash broke the server's graphics chip, a game's sound came through but not one
 * picture frame, and the app said "Check the TV's network". Sound arriving proves the network carries the game: wait
 * a little longer, then say the server isn't sending its picture. The network is blamed only when nothing arrived.
 */
public class ASoundWithoutPictureBlamesTheServerNotTheNetwork {

    public static void testNothingAtAllIsTheNetworkAtTheFirstLook() {
        int s = PictureWait.decide(PictureWait.FIRST_MS, 0, 0);
        T.eq(PictureWait.NOTHING_ARRIVED, s, "no frame and no sound");
        T.yes(PictureWait.givesUp(s), "gives up at once, as before");
        T.yes(PictureWait.words(s, false, true, "this TV").contains("Check the TV's network"), "the TV's network");
        T.yes(PictureWait.words(s, false, false, "this phone").contains("reach this phone. Check its network"), "a phone's network");
    }

    public static void testSoundOnlyWaitsTenSecondsMoreThenBlamesTheServer() {
        int s = PictureWait.decide(PictureWait.FIRST_MS, 0, 250);
        T.eq(PictureWait.WAIT, s, "sound but no frame at 10 s: wait");
        T.no(PictureWait.givesUp(s), "not yet");
        T.yes(PictureWait.next(s, PictureWait.FIRST_MS) > 0, "looks again");
        T.eq(PictureWait.WAIT, PictureWait.decide(19_900, 0, 500), "still within the wait");
        int end = PictureWait.decide(PictureWait.SOUND_MS, 0, 600);
        T.eq(PictureWait.SERVER_SENDS_NO_PICTURE, end, "20 s with sound only");
        T.yes(PictureWait.givesUp(end), "gives up then");
        T.eq("The game is running on your server, but the server isn't sending its picture. Try again in a minute.",
                PictureWait.words(end, false, true, "this TV"), "the agreed words");
        T.no(PictureWait.words(end, false, false, "this phone").contains("network"), "never the network");
        T.no(PictureWait.words(end, true, true, "this TV").contains("network"), "a guest: never the network either");
    }

    public static void testTheWaitNeverRunsPastItsEnd() {
        T.eq(1_000L, PictureWait.next(PictureWait.WAIT, 19_000), "the last look lands on 20 s");
        T.eq(PictureWait.ASK_EVERY_MS, PictureWait.next(PictureWait.WAIT, PictureWait.FIRST_MS), "every 2 s before that");
    }

    public static void testFramesStartingDuringTheWaitAskForAKeyframe() {
        T.eq(PictureWait.ASK_KEYFRAME, PictureWait.decide(14_000, 3, 400), "frames came: the keyframe path");
        T.eq(PictureWait.ASK_KEYFRAME, PictureWait.decide(PictureWait.FIRST_MS, 40, 0), "frames without sound: same");
        T.eq(PictureWait.ASK_KEYFRAME, PictureWait.decide(29_999, 40, 0), "up to 30 s");
        int s = PictureWait.decide(PictureWait.FRAMES_MS, 40, 900);
        T.eq(PictureWait.NOT_SHOWN, s, "30 s of frames and none shown");
        T.no(PictureWait.words(s, false, true, "this TV").contains("network"), "the picture came: not the network");
    }
}
