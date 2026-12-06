package com.yosemite.arcade;

/**
 * Phone mode, tablets: on an open Fold the game's controller sits under the picture either way up
 * (StreamTouchPad.stacked) and takes at most TouchFace.PAD_SHARE of the height, but its buttons are never smaller
 * than on a phone (scale 1). A phone's sizes are what they were (no cap). Density 2.625, as on the emulator and a Fold.
 */
public class AnOpenFoldsControllerLeavesThePictureMostOfTheScreen {
    private static final float D = 2.625f;

    public static void testAPhoneKeepsItsSizes() {
        float s = Math.min(1080 / D / 390f, TouchFace.MAX);
        T.eq(s, TouchFace.stackedScale(D, 1080, 2400, 272, false), "a phone upright: as drawn for its width");
        T.eq(Math.round((TouchFace.BAR_DP + 460 * s) * D), TouchFace.stackedHeight(D, 1080, 2400, 460, false),
                "a tall face on a phone is not capped");
    }

    public static void testAnOpenFoldSidewaysKeepsTheControllerToItsShare() {
        int h = TouchFace.stackedHeight(D, 2184, 1968, 272, true);
        T.yes(h <= Math.round(TouchFace.PAD_SHARE * 1968) + 1, "a common face sideways: at most 45% of the height, got " + h);
        T.yes(TouchFace.stackedScale(D, 2184, 1968, 272, true) >= 1f, "and no smaller than on a phone");
    }

    public static void testATallFaceIsNeverSmallerThanOnAPhone() {
        T.eq(1f, TouchFace.stackedScale(D, 2184, 1968, 460, true), "Amiga's tall face sideways: the floor, a phone's size");
        T.eq(TouchFace.MAX, TouchFace.stackedScale(D, 1968, 2184, 272, true), "upright there is room: the most a face gets");
    }

    public static void testOnlyUprightOrNearSquareWindowsStack() {
        T.yes(Device.nearSquare(2184, 1968), "an open Fold sideways stacks");
        T.no(Device.nearSquare(2400, 1080), "a phone sideways keeps the see-through face");
    }
}
