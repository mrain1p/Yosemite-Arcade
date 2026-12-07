package com.yosemite.arcade;

import android.view.KeyEvent;

/**
 * While a game's trailer is up (TrailerPlayer.controlKey), a remote or a controller works only the trailer: a move or
 * OK while its controls are away (in the hand they hide after a few seconds) or while the focus is somewhere else
 * brings them back on Play instead of reaching the page behind (where A could press Play and start a game unseen);
 * every other button of ours is kept; the volume still works.
 */
public class ATrailerKeepsItsKeysFromThePageBehindIt {

    public static void testAPressWhileTheControlsAreAwayBringsThemBackInsteadOfPressingThePage() {
        for (int k : new int[]{KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_DOWN}) {
            T.eq(TrailerPlayer.WAKE, TrailerPlayer.controlKey(k, false, false), "hidden controls, key " + k);
            T.eq(TrailerPlayer.WAKE, TrailerPlayer.controlKey(k, true, false), "the focus on the page, key " + k);
        }
    }

    public static void testWithTheFocusOnThemTheyMoveAndPress() {
        T.eq(TrailerPlayer.MOVE, TrailerPlayer.controlKey(KeyEvent.KEYCODE_DPAD_RIGHT, true, true), "right moves");
        T.eq(TrailerPlayer.PRESS, TrailerPlayer.controlKey(KeyEvent.KEYCODE_BUTTON_A, true, true), "A presses");
        T.eq(TrailerPlayer.PRESS, TrailerPlayer.controlKey(KeyEvent.KEYCODE_DPAD_CENTER, true, true), "OK presses");
    }

    public static void testNoOtherButtonReachesThePage() {
        for (int k : new int[]{KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
                KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_THUMBL,
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_5})
            T.eq(TrailerPlayer.KEEP, TrailerPlayer.controlKey(k, true, true), "kept: " + k);
    }

    public static void testTheVolumeStillWorks() {
        for (int k : new int[]{KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE})
            T.eq(TrailerPlayer.PASS, TrailerPlayer.controlKey(k, false, false), "the system's: " + k);
    }
}
