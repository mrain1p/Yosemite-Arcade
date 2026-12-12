package com.yosemite.arcade;

/**
 * DecodeGate.chainOnly: Android's software decoder draws a frame built on an older one (what the seat's encoder sends
 * after someone's LOST_FRAME, often on the last keyframe) on the wrong frame, and the picture smears until the next
 * keyframe. Seen 2026-12-11: the phone emulator as the controller of a DS game showed a smeared lower screen while the
 * host TV let frames go; the same frames decoded clean on a PC. Such a frame is skipped and a keyframe asked for; a
 * hardware decoder decodes it as before.
 */
public final class ASoftwareDecoderSkipsAFrameBuiltOnAnOlderOne {

    private static DecodeGate started(boolean software) {
        DecodeGate g = new DecodeGate();
        g.chainOnly = software;
        T.eq(DecodeGate.DECODE, g.decide(true, 100, 100, 0, 1000), "the first keyframe is decoded");
        return g;
    }

    public static void testAFrameBuiltOnTheOneBeforeItIsDecoded() {
        DecodeGate g = started(true);
        T.eq(DecodeGate.DECODE, g.decide(false, 101, 100, 0, 1020), "built on the keyframe before it");
        T.eq(DecodeGate.DECODE, g.decide(false, 102, 101, 0, 1040), "built on the frame before it");
        // ids the seat never sent are no gap: the frame still builds on the last one that came
        T.eq(DecodeGate.DECODE, g.decide(false, 105, 102, 0, 1100), "ids skipped, built on the last one decoded");
    }

    public static void testAFrameBuiltOnAnOlderOneIsSkippedAndAKeyframeAsked() {
        DecodeGate g = started(true);
        g.decide(false, 101, 100, 0, 1020);
        g.decide(false, 102, 101, 0, 1040);
        T.eq(DecodeGate.OLDER, g.decide(false, 103, 100, 0, 1060), "built on the keyframe, two frames back");
        T.eq(DecodeGate.NO_KEY, g.decide(false, 104, 103, 0, 1080), "nothing more until a keyframe");
        T.eq(DecodeGate.DECODE, g.decide(true, 105, 105, 0, 1100), "the keyframe is decoded");
        T.eq(DecodeGate.DECODE, g.decide(false, 106, 105, 0, 1120), "and the frames after it");
    }

    public static void testAHardwareDecoderDecodesItAsBefore() {
        DecodeGate g = started(false);
        g.decide(false, 101, 100, 0, 1020);
        g.decide(false, 102, 101, 0, 1040);
        T.eq(DecodeGate.DECODE, g.decide(false, 103, 100, 0, 1060), "built on the keyframe: any reference it has");
        T.eq(DecodeGate.DECODE, g.decide(false, 104, 103, 0, 1080), "and on");
    }

    public static void testAnEncoderThatDoesNotSayWhatItBuildsOnIsLeftAlone() {
        DecodeGate g = started(true);
        T.eq(DecodeGate.DECODE, g.decide(false, 101, 101, 0, 1020), "names itself: not tracked, decoded");
        T.eq(DecodeGate.DECODE, g.decide(false, 102, 102, 0, 1040), "and the next");
    }
}
