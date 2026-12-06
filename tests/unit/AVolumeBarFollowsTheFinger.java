package com.yosemite.arcade;

/**
 * Phone mode, the game menu upright: a slider row's bar (the game's volume) is dragged by finger, and the level is
 * where the finger is, in steps of ten (Device.sliderTens), kept between 0 and 10 when the finger runs past an end.
 */
public class AVolumeBarFollowsTheFinger {
    public static void testTheEndsAreNothingAndAll() {
        T.eq(0, Device.sliderTens(0, 160), "the left end: muted");
        T.eq(10, Device.sliderTens(160, 160), "the right end: all the way up");
    }

    public static void testTheMiddleIsHalf() {
        T.eq(5, Device.sliderTens(80, 160), "half way along: 50%");
        T.eq(3, Device.sliderTens(50, 160), "a third of the way: 30%");
    }

    public static void testAFingerPastTheBarStaysAtItsEnd() {
        T.eq(0, Device.sliderTens(-40, 160), "left of the bar");
        T.eq(10, Device.sliderTens(400, 160), "right of the bar");
    }

    public static void testABarNotLaidOutYetGivesNothing() {
        T.eq(0, Device.sliderTens(50, 0), "no width: 0, never a division by zero");
    }
}
