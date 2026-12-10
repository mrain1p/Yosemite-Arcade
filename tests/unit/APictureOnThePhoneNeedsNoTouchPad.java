package com.yosemite.arcade;

/**
 * When the game's picture is on the phone, a touch-screen console's screen is touched on the picture (the bar's Touch,
 * off until tapped), so the face's touch pad and Touch key are left out and the upright face ends under its last
 * control (Michael, 2026-12-10: "why do I need a touchpad on the controller").
 */
public final class APictureOnThePhoneNeedsNoTouchPad {

    public static void testOnlyTheTouchPadAndTouchKeyAreLeftOut() {
        T.eq(true, TouchFace.screenPad("trackpad", "pointer"), "the Switch / 3DS touch pad");
        T.eq(true, TouchFace.screenPad("key", "mouse:1"), "its Touch key");
        T.eq(false, TouchFace.screenPad("trackpad", "mouse"), "a computer's mouse pad stays");
        T.eq(false, TouchFace.screenPad("key", "7"), "a DS key stays");
        T.eq(false, TouchFace.screenPad("btn", "pointer"), "a button stays");
    }

    public static void testTheSwitchFaceIsAsTallAsBeforeItHadATouchRow() {
        // pad_Switch_tall: 460 with the touch row; its other controls end at 355 (the D-pad); 398 before 0.27.64
        T.eq(398, TouchFace.withoutScreenPad(460, java.util.Arrays.asList(50, 208, 355, 346)), "Switch");
    }

    public static void testAFaceNeverGrows() {
        T.eq(300, TouchFace.withoutScreenPad(300, java.util.Arrays.asList(290)), "already tight");
        T.eq(300, TouchFace.withoutScreenPad(300, java.util.Collections.<Integer>emptyList()), "nothing left");
    }
}
