package com.yosemite.arcade;

/**
 * The stats' "sound N ms behind the picture" is our queue plus what the output reports it still holds. An output
 * whose timestamps are broken (the TV emulator's shared AAudio output said 215369 ms, then more) gives no figure ("?")
 * rather than an absurd one; a real output, Bluetooth included, stays under a second.
 */
public class AnUnbelievableSoundDelayIsUnknown {

    public static void testQueueAndOutputAddUp() {
        T.eq(60, AudioEngine.heardMs(48 * 40, 20_000), "40 ms queued + 20 ms in the output");
        T.eq(20, AudioEngine.heardMs(0, 20_000), "nothing queued");
        T.eq(20, AudioEngine.heardMs(-5, 20_000), "a queue count below zero counts as none");
    }

    public static void testABluetoothSpeakerIsBelieved() {
        T.eq(340, AudioEngine.heardMs(48 * 40, 300_000), "300 ms of output delay is real");
        T.eq(1000, AudioEngine.heardMs(0, AudioEngine.OUTPUT_BELIEVED_MS * 1000L), "the cap itself still counts");
    }

    public static void testABrokenTimestampIsUnknown() {
        T.eq(-1, AudioEngine.heardMs(48 * 40, 215_369_000L), "minutes behind: a broken timestamp");
        T.eq(-1, AudioEngine.heardMs(0, AudioEngine.OUTPUT_BELIEVED_MS * 1000L + 1), "just past the cap");
        T.eq(-1, AudioEngine.heardMs(48 * 40, -1), "no timestamp at all");
    }
}
