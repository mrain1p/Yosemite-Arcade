package com.yosemite.arcade;

/**
 * Where a press on the controller screen (PadActivity) goes: to the game, or to the TV while the TV's game menu is
 * open. The TV says its menu is open every second (frame 0x50); 2.5 s without a word and it counts as closed. A
 * press that went to the TV ends there (its release goes to the TV too), so nothing is left held on either side.
 * Buttons and the left stick only, as the phone page's directOut does. Plain Java (the unit tests read it): presses
 * come on the face page's thread, the menu's word on the main thread.
 */
final class PadRoute {

    /** How long one "the menu is open" word counts. */
    static final long MENU_MS = 2500;

    private long menuUntil;
    private final boolean[] toTv = new boolean[32];
    private final boolean[] axTv = new boolean[2];

    /** The TV's menu word (open or closed). True when the menu just opened: everything held should be let go. */
    synchronized boolean menu(boolean open, long now) {
        boolean was = now < menuUntil;
        menuUntil = open ? now + MENU_MS : 0;
        return open && !was;
    }

    synchronized boolean menuOpen(long now) { return now < menuUntil; }

    /** True when this button press (v > 0) or release goes to the TV's menu instead of the game. */
    synchronized boolean button(int i, float v, long now) {
        if (i < 0 || i >= toTv.length) return false;
        boolean tv = v > 0 ? now < menuUntil : toTv[i];
        if (tv) toTv[i] = v > 0;
        return tv;
    }

    /**
     * The same for a stick axis: the left stick (axes 0 and 1) moves the menu; the others always go to the game.
     * A stick still pushed when the menu closes goes to the game with its next move, and its return to the middle
     * then goes there too (a stick has no single press to follow, as a button has).
     */
    synchronized boolean axis(int i, float v, long now) {
        if (i < 0 || i >= axTv.length) return false;
        boolean tv = v != 0 ? now < menuUntil : axTv[i];
        axTv[i] = tv && v != 0;
        return tv;
    }

    /** "on Sam's TV", or "on the TV" when the host's name isn't known: the header's line under the game. */
    static String on(String host, String dev) {
        String h = host == null ? "" : host.trim();
        return h.isEmpty() ? "on the " + dev : "on " + h + "'s " + dev;
    }
}
