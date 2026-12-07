package com.yosemite.arcade;

/**
 * "Fade quiet cameras": a person is quiet when they say nothing, not only when their mic is off. A mic left on keeps
 * sending voice bits through silence (seen: a tile with an open, silent mic stayed at full opacity), so a bit counts
 * as talking only when it carries sound: an Opus bit by its size (variable-rate silence is a few bytes), a PCM bit
 * by its level.
 */
public class AnOpenMicThatSaysNothingIsQuiet {

    private static byte[] pcm(int amplitude, int samples) {
        byte[] b = new byte[9 + samples * 2];
        for (int i = 0; i < samples; i++) {
            int v = i % 2 == 0 ? amplitude : -amplitude;
            b[9 + 2 * i] = (byte) v;
            b[9 + 2 * i + 1] = (byte) (v >> 8);
        }
        return b;
    }

    public static void testOpusSilenceIsQuietSpeechIsNot() {
        byte[] f = new byte[200];
        T.no(CameraPlace.talking(2, f, 10, 3), "a 3-byte Opus bit: silence");
        T.no(CameraPlace.talking(2, f, 10, CameraPlace.OPUS_QUIET_BYTES), "at the limit: still quiet");
        T.yes(CameraPlace.talking(2, f, 10, 80), "an 80-byte bit (32 kbps, 20 ms): talking");
    }

    public static void testPcmByItsLevel() {
        T.no(CameraPlace.talking(4, pcm(0, 160), 9, 320), "zeros");
        T.no(CameraPlace.talking(4, pcm(60, 160), 9, 320), "a quiet room's hiss");
        T.yes(CameraPlace.talking(4, pcm(3000, 160), 9, 320), "a voice");
    }

    public static void testNothingOddCountsAsTalking() {
        T.no(CameraPlace.talking(1, new byte[100], 10, 90), "a camera frame is no voice");
        T.no(CameraPlace.talking(2, new byte[20], 10, 40), "a length past the buffer");
        T.no(CameraPlace.talking(4, null, 9, 10), "nothing at all");
    }
}
