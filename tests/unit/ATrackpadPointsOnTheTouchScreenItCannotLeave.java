package com.yosemite.arcade;

/**
 * A phone's trackpad on a console with a touch screen (3DS, Switch) moves a pointer the app keeps (SeatPointer.step):
 * it starts in the middle of the touch screen, one swipe of SeatPointer.ACROSS units crosses it whatever its size, and
 * it never leaves it (the seat would take a click outside as nothing, or as the other screen).
 */
public class ATrackpadPointsOnTheTouchScreenItCannotLeave {
    private static final int[] SWITCH = {0, 0, 1919, 1079}, LOWER3DS = {600, 540, 1320, 1079};

    private static int[] at(float[] p) { return new int[]{Math.round(p[0]), Math.round(p[1])}; }

    public static void testItStartsInTheMiddle() {
        T.eq(new int[]{960, 540}, at(SeatPointer.step(-1, -1, 0, 0, SWITCH)), "Switch: the picture's middle");
        T.eq(new int[]{960, 810}, at(SeatPointer.step(-1, -1, 0, 0, LOWER3DS)), "3DS: the lower screen's middle");
    }

    public static void testOneSwipeCrossesTheScreen() {
        float[] p = SeatPointer.step(0, 0, Math.round(SeatPointer.ACROSS), 0, SWITCH);
        T.eq(new int[]{1919, 0}, at(p), "Switch: left edge to right edge");
        p = SeatPointer.step(600, 540, Math.round(SeatPointer.ACROSS), 0, LOWER3DS);
        T.eq(new int[]{1320, 540}, at(p), "3DS: the same swipe crosses its smaller screen");
    }

    public static void testItStaysOnTheTouchScreen() {
        T.eq(new int[]{600, 1079}, at(SeatPointer.step(700, 1000, -900, 900, LOWER3DS)), "pushed past a corner, held in it");
        T.eq(new int[]{600, 540}, at(SeatPointer.step(610, 545, -50, -50, LOWER3DS)), "never up onto the top screen");
    }
}
