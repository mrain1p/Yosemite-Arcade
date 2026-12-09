package com.yosemite.arcade;

import android.view.KeyEvent;

/**
 * The controller's buttons in the W3C "standard gamepad" order that RomM's pages, EmulatorJS, the stream server and
 * every phone face use (plain Java): one table for Android's key of each, its label, and what it does on our menus.
 *   0 A, 1 B, 2 X, 3 Y, 4 LB, 5 RB, 6 LT, 7 RT, 8 Select, 9 Start, 10 L3, 11 R3, 12-15 D-pad up/down/left/right, 16 Home
 * phone.html keeps its own list of the buttons that work a TV's menu (MENU_BUTTONS); a unit test holds it to this one.
 */
final class Buttons {
    private Buttons() { }

    static final int A = 0, B = 1, X = 2, Y = 3, LB = 4, RB = 5, LT = 6, RT = 7, SELECT = 8, START = 9, L3 = 10, R3 = 11,
            UP = 12, DOWN = 13, LEFT = 14, RIGHT = 15, HOME = 16;
    /** How many there are (17). */
    static final int COUNT = 17;

    /** Android's key for each, in order. */
    private static final int[] KEY = {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_MODE};

    /** What each is called on screen (the controller test). A to Y are the face's own letters there. */
    private static final String[] LABEL = {"A", "B", "X", "Y", "LB", "RB", "LT", "RT", "Select", "Start", "L3", "R3",
            "↑", "↓", "←", "→", "Home"};

    /** The standard button for an Android controller key, -1 for a key that is none (the remote's OK, a keyboard's). */
    static int index(int keyCode) {
        for (int i = 0; i < KEY.length; i++) if (KEY[i] == keyCode) return i;
        return -1;
    }

    /** A button's label; past the last one, Home's. */
    static String label(int i) { return LABEL[Math.max(0, Math.min(LABEL.length - 1, i))]; }

    /**
     * The remote key a phone's button is on our screens and a game's menu, 0 for none: A is A (OK where nothing takes
     * it), B is Back, X, Y, LB, RB as on a controller, the D-pad moves. Home has its own way (the game menu).
     */
    static int menuKey(int i) {
        switch (i) {
            case B: return KeyEvent.KEYCODE_BACK;
            case A: case X: case Y: case LB: case RB: case UP: case DOWN: case LEFT: case RIGHT: return KEY[i];
            default: return 0;
        }
    }
}
