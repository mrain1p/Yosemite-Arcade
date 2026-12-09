package com.yosemite.arcade;

import android.app.Activity;
import android.os.Handler;
import android.view.KeyEvent;
import android.webkit.WebView;

/**
 * The website view's own keys, apart from what goes to the page as it is: the remote's OK held back to tell a long
 * press (a game card's actions, tv.js) from a short one; Back tracked so a hold opens the menu and a press goes back;
 * Menu and Settings; a controller's A and B in the app's menus. Its owner (MainActivity) hands each key here from
 * its key methods. Main thread. Review 2026-12-08, WL-C2 seam 6.
 */
final class PageKeys {

    /** What the keys need from the screen. */
    interface Host {
        /** The page's view now (null: none). */
        WebView web();
        /** The page's address now. */
        String url();
        /** A full-screen view (an in-browser game) is up. */
        boolean fullScreen();
        /** A menu is open over the page. */
        boolean menuOpen();
        /** The "can't reach" card is up (PageBanner). */
        boolean cardUp();
        /** Back / B in a menu: its panel on top closes first, then the menu. */
        void menuBack();
        /** Menu or hold Back with no menu open: the game menu in a game, else the quick menu. */
        void openMenu();
        /** The Settings key. */
        void settings();
        /** A plain Back (onBackPressed). */
        void back();
    }

    private static final long LONG_PRESS_MS = 450;

    private final Activity a;
    private final Handler main;
    private final Host h;

    private KeyEvent heldOk;
    private boolean okLongFired, okSentToPage;
    private final Runnable okLongPress = this::okLongPress;
    private boolean backLongPressed;

    PageKeys(Activity a, Handler main, Host h) {
        this.a = a;
        this.main = main;
        this.h = h;
    }

    // ---- remote OK: short press = RomM's normal Enter, long press = card actions -----

    /** The remote's OK (no menu, no card up): held back to tell a long press from a short one. True when taken. */
    boolean remoteOk(KeyEvent e) { return isRemoteOk(e) && handleRemoteOk(e); }

    /**
     * The remote's OK, held back to tell a long press (a game card's actions) from a short one. Not on the in-browser
     * player's page: no card is there, and a held-back press reached the game as one of no length (down and up
     * together, WL-D12), so the game gets OK as it is pressed.
     */
    private boolean isRemoteOk(KeyEvent e) {
        int k = e.getKeyCode();
        WebView web = h.web();
        return (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)
                && web != null && !h.fullScreen() && web.hasFocus()
                && (!PageRoutes.isPlayer(h.url()) || heldOk != null) // (the release of a press held back before the game opened)
                && !PadBridge.isFromController(e.getDevice(), e.getSource());
    }

    private boolean handleRemoteOk(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) {
                heldOk = KeyEvent.changeTimeRepeat(e, e.getEventTime(), 0);
                okLongFired = false;
                okSentToPage = false;
                main.postDelayed(okLongPress, LONG_PRESS_MS);
            }
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_UP && heldOk != null) {
            main.removeCallbacks(okLongPress);
            KeyEvent down = heldOk;
            heldOk = null;
            WebView web = h.web();
            if (web == null) return true;
            if (!okLongFired) {
                web.dispatchKeyEvent(down);
                web.dispatchKeyEvent(e);
            } else if (okSentToPage) {
                web.dispatchKeyEvent(e);
            }
            return true;
        }
        return false;
    }

    private void okLongPress() {
        WebView web = h.web();
        if (heldOk == null || web == null) return;
        okLongFired = true;
        final KeyEvent down = heldOk;
        web.evaluateJavascript("window.__arcadeCardActions?__arcadeCardActions():'none'", r -> {
            if (r != null && r.contains("opened")) return;
            okSentToPage = true;
            WebView now = h.web();
            if (now == null) return;
            now.dispatchKeyEvent(down);
            if (heldOk == null) now.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP));
        });
    }

    // ---- a controller in the app's menus ---------------------------------------------

    /** In the app's own menus (or the card), A presses and B goes back; the D-pad and sticks move focus natively. */
    boolean padInMenu(KeyEvent e) {
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_BUTTON_A && k != KeyEvent.KEYCODE_BUTTON_B) return false;
        if (!h.menuOpen() && !h.cardUp()) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) {
            if (k == KeyEvent.KEYCODE_BUTTON_A) {
                Ui.press(a.getCurrentFocus());
            } else if (h.menuOpen()) {
                h.menuBack();
            }
        }
        return true;
    }

    // ---- remote: Menu, Settings, Back held or pressed --------------------------------

    /**
     * Menu, or holding Back (Google TV remotes have no Menu button), opens the in-game menu during a game and the
     * Yosemite Arcade menu elsewhere; with one open, it steps back. True when taken (onKeyDown).
     */
    boolean down(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            menuKey();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_SETTINGS) { h.settings(); return true; }
        if (keyCode == KeyEvent.KEYCODE_BACK && !PadBridge.isFromController(e.getDevice(), e.getSource())) {
            if (e.getRepeatCount() == 0) { backLongPressed = false; e.startTracking(); }
            return true;
        }
        return false;
    }

    /** Back held (onKeyLongPress). */
    boolean longPress(int keyCode) {
        if (keyCode != KeyEvent.KEYCODE_BACK) return false;
        backLongPressed = true;
        menuKey();
        return true;
    }

    /** Back let go: a press that wasn't held goes back (onKeyUp). */
    boolean up(int keyCode, KeyEvent e) {
        if (keyCode != KeyEvent.KEYCODE_BACK || !e.isTracking() || e.isCanceled()
                || PadBridge.isFromController(e.getDevice(), e.getSource())) return false;
        if (!backLongPressed) h.back();
        backLongPressed = false;
        return true;
    }

    private void menuKey() {
        if (h.menuOpen()) h.menuBack(); else h.openMenu();
    }
}
