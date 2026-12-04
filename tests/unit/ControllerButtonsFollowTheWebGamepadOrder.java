package com.yosemite.arcade;

import android.view.KeyEvent;

/**
 * PadBridge.buttonIndex: Android's controller keys become the W3C "standard gamepad" button numbers that RomM's
 * pages, EmulatorJS and the stream server all expect (0 A, 1 B, 2 X, 3 Y, 4 LB, 5 RB, 6 LT, 7 RT, 8 Select,
 * 9 Start, 10 L3, 11 R3, 12-15 D-pad up/down/left/right, 16 Home).
 */
public final class ControllerButtonsFollowTheWebGamepadOrder {

    public static void testEveryButtonHasItsStandardNumber() {
        int[] keys = {KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
                KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
                KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_BUTTON_MODE};
        for (int i = 0; i < keys.length; i++) T.eq(i, PadBridge.buttonIndex(keys[i]), "standard button " + i);
    }

    /** Remote and keyboard keys are not controller buttons (the remote's OK is handled on its own). */
    public static void testOtherKeysAreNoButton() {
        for (int k : new int[]{KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_C,
                KeyEvent.KEYCODE_BUTTON_Z, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_A, 0, -1}) {
            T.eq(-1, PadBridge.buttonIndex(k), "key " + k);
        }
    }
}
