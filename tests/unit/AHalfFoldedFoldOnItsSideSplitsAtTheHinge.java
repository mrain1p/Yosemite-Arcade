package com.yosemite.arcade;

import android.view.Surface;

/**
 * Phone mode, tablets: an open Fold half folded on its side, like a laptop, puts the picture above the fold and the
 * controller below it (Hinge.tableTop). Only a tablet-sized window, full screen, turned 90 or 270, with the hinge
 * between 45 and 135 degrees; once on it stays on between 30 and 150, so a hand's wobble doesn't flick it.
 */
public class AHalfFoldedFoldOnItsSideSplitsAtTheHinge {
    private static boolean on(float angle, int rotation) {
        return Hinge.tableTop(angle, false, rotation, true, false);
    }

    public static void testHalfFoldedOnItsSideIsTheLaptop() {
        T.yes(on(90, Surface.ROTATION_90), "90 degrees, turned 90");
        T.yes(on(90, Surface.ROTATION_270), "90 degrees, turned 270");
    }

    public static void testFlatOrClosedIsNot() {
        T.no(on(170, Surface.ROTATION_90), "nearly flat open");
        T.no(on(10, Surface.ROTATION_90), "nearly closed");
        T.no(on(180, Surface.ROTATION_270), "flat open");
    }

    public static void testHeldTheNaturalWayIsABookNotALaptop() {
        T.no(on(90, Surface.ROTATION_0), "half open like a book: the fold runs top to bottom");
        T.no(on(90, Surface.ROTATION_180), "upside down: the same");
    }

    public static void testOnlyAFullScreenTabletSizedWindow() {
        T.no(Hinge.tableTop(90, false, Surface.ROTATION_90, true, true), "split screen");
        T.no(Hinge.tableTop(90, false, Surface.ROTATION_90, false, false), "not tablet-sized (a Flip, a closed Fold)");
    }

    public static void testTheMarginsKeepItSteady() {
        T.no(on(40, Surface.ROTATION_90), "40 degrees: not yet on");
        T.yes(Hinge.tableTop(40, true, Surface.ROTATION_90, true, false), "40 degrees: stays on once on");
        T.no(on(140, Surface.ROTATION_90), "140 degrees: not yet on");
        T.yes(Hinge.tableTop(140, true, Surface.ROTATION_90, true, false), "140 degrees: stays on once on");
        T.no(Hinge.tableTop(25, true, Surface.ROTATION_90, true, false), "below 30: off");
        T.no(Hinge.tableTop(155, true, Surface.ROTATION_90, true, false), "above 150: off");
        T.yes(on(45, Surface.ROTATION_90) && on(135, Surface.ROTATION_90), "the band's ends count");
    }
}
