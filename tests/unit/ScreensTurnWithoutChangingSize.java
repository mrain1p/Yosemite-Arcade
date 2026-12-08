package com.yosemite.arcade;

/**
 * Phone mode, upright screens: a screen that turns with the phone keeps its design pixel the same size on the glass
 * (Device.kFor), so turning only changes how many design px wide it is and which form it takes. A TV and a screen
 * that stays sideways keep the old rule (width / 1920). The phones here: the 1080x2400 emulator at density 2.625,
 * a closed Fold's cover screen (904x2316 at 2.625), an open Fold (1968x2184 at 2.625).
 */
public class ScreensTurnWithoutChangingSize {
    private static final float D = 2.625f;

    private static float k(int w, int h) { return Device.kFor(false, true, w, h, D); }

    public static void testATvAndASidewaysScreenCountFromTheirWidth() {
        T.eq(1f, Device.kFor(true, true, 1920, 1080, 1f), "a TV: width / 1920, turning or not");
        T.eq(2f, Device.kFor(true, false, 3840, 2160, 2f), "a 4K TV");
        T.eq(1.25f, Device.kFor(false, false, 2400, 1080, D), "a phone screen that stays sideways");
    }

    public static void testATurningScreenIsTheSameSizeEitherWayUp() {
        T.eq(k(2400, 1080), k(1080, 2400), "the emulator turned");
        T.eq(k(1968, 2184), k(2184, 1968), "the open Fold turned");
        T.eq(D * Device.HAND_DP, k(1080, 2400), "a phone: density x HAND_DP");
    }

    public static void testABigTabletNeverHoldsMoreThan1920AcrossItsLongSide() {
        float k = Device.kFor(false, true, 2560, 1600, 1.5f);
        T.yes(2560 / k <= 1920.01f, "long side at most 1920 design px, got " + 2560 / k);
    }

    public static void testUprightOnAPhoneIsNarrowAndSidewaysIsWide() {
        T.eq(Device.NARROW, Device.formFor(1080 / k(1080, 2400)), "emulator upright, about 823");
        T.eq(Device.WIDE, Device.formFor(2400 / k(2400, 1080)), "emulator sideways, about 1828");
        T.eq(Device.NARROW, Device.formFor(904 / k(904, 2316)), "closed Fold upright, about 689");
        T.eq(Device.WIDE, Device.formFor(1968 / k(1968, 2184)), "open Fold upright, about 1500: wide by its width alone (a dialog there is a card)");
    }

    public static void testAWindowThatIsTallAsWellAsWideTakesTheUprightLayouts() {
        float f = k(1968, 2184);
        T.eq(Device.NARROW, Device.formFor(1968 / f, 2184 / f), "open Fold upright: the phone layouts, more tiles to a line");
        T.eq(Device.NARROW, Device.formFor(2184 / f, 1968 / f), "open Fold on its side: the same");
        float p = k(2400, 1080);
        T.eq(Device.WIDE, Device.formFor(2400 / p, 1080 / p), "a phone held sideways is wide but short: the TV's layout");
        T.eq(Device.NARROW, Device.formFor(1080 / p, 2400 / p), "a phone upright");
        float t = Device.kFor(false, true, 2560, 1600, 1.5f);
        T.eq(Device.WIDE, Device.formFor(2560 / t, 1600 / t), "a big tablet on its side holds 1920 across: the TV's layout");
        T.eq(Device.NARROW, Device.formFor(1600 / t, 2560 / t), "the same tablet upright: the phone layouts");
    }

    public static void testAWideScreenIsLaidOut1920DesignPxAcross() {
        float k = k(2400, 1080);
        T.eq(Math.round(1920 * k), Device.layoutWidth(Device.WIDE, 2400, k), "sideways phone: 1920 design px, shown scaled");
        T.eq(1080, Device.layoutWidth(Device.NARROW, 1080, k), "upright: the window as it is");
        T.yes(Device.layoutWidth(Device.WIDE, 2400, k) >= 2400, "never scaled up on a phone");
    }

    public static void testColumnsCountWhatFits() {
        T.eq(2, Device.grid(823 - 80, Device.CARD, 1f)[0], "upright emulator, console cards");
        T.eq(2, Device.grid(720 - 80, Device.CARD, 1f)[0], "a 360 dp phone, console cards: two, not one big banner");
        T.eq(1, Device.grid(100, 320, 32, 1)[0], "never none");
    }

    public static void testATurnKeepsTheFirstMarkedViewStillInSight() {
        int[] tops = {0, 400, 900, 1500}, bottoms = {380, 880, 1480, 2000};
        T.eq(-1, Device.anchorOf(tops, bottoms, 0), "at the very top: the page stays at its top");
        T.eq(0, Device.anchorOf(tops, bottoms, 1), "just under the top");
        T.eq(1, Device.anchorOf(tops, bottoms, 500), "half way into the second");
        T.eq(2, Device.anchorOf(tops, bottoms, 880), "the second just gone");
        T.eq(-1, Device.anchorOf(tops, bottoms, 2100), "past them all");
    }
}
