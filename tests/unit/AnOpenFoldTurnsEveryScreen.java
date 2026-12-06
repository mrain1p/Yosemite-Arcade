package com.yosemite.arcade;

import android.content.pm.ActivityInfo;

/**
 * Phone mode, tablets: on a near-square window (an open folding phone) every screen turns freely, one without an
 * upright layout too (Device.nearSquare, Device.orientationFor). Phones, a closed Fold and tablets that are not near
 * square keep such a screen sideways.
 */
public class AnOpenFoldTurnsEveryScreen {

    public static void testOpenFoldsAreNearSquareEitherWayUp() {
        T.yes(Device.nearSquare(1968, 2184), "an open Fold 5/6 inner screen, upright");
        T.yes(Device.nearSquare(2184, 1968), "the same, sideways");
        T.yes(Device.nearSquare(1768, 2208), "an open Fold 3/4 inner screen (1.249)");
        T.yes(Device.nearSquare(2208, 1840), "an open Pixel Fold, sideways (1.2)");
        T.yes(Device.nearSquare(1000, 1000), "a square window");
    }

    public static void testPhonesAndOtherTabletsAreNot() {
        T.no(Device.nearSquare(1080, 2400), "a phone upright");
        T.no(Device.nearSquare(2400, 1080), "a phone sideways");
        T.no(Device.nearSquare(904, 2316), "a closed Fold's cover screen");
        T.no(Device.nearSquare(1536, 2048), "a 4:3 tablet (1.33)");
        T.no(Device.nearSquare(2560, 1600), "a 16:10 tablet");
        T.no(Device.nearSquare(0, 0), "not measured yet");
    }

    public static void testANearSquareWindowLetsEveryScreenTurn() {
        T.eq(ActivityInfo.SCREEN_ORIENTATION_FULL_USER, Device.orientationFor(false, false, true), "no upright layout, open Fold: free");
        T.eq(ActivityInfo.SCREEN_ORIENTATION_FULL_USER, Device.orientationFor(false, true, false), "an upright layout: free anywhere");
        T.eq(ActivityInfo.SCREEN_ORIENTATION_FULL_USER, Device.orientationFor(false, true, true), "both");
        T.eq(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Device.orientationFor(false, false, false), "no upright layout on a phone: sideways");
    }
}
