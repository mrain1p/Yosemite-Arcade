package com.yosemite.arcade;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.widget.AdapterView;

/**
 * Sounds on Yosemite Arcade's own screens, dialogs and menus (Settings > RomM website > "Sounds", on by default):
 * a tick when focus moves (rows, grids, lists), a click when something is pressed, a softer click for Back,
 * and a chime when a pop-up appears (corner cards louder than toasts). Not during play: the game menu and the
 * start screens use it, the running game doesn't.
 */
final class UiSounds {
    private UiSounds() { }

    private static SoundPool pool;
    private static int move, select, popup;
    private static long lastMove, lastPress, lastPopup;

    private static boolean on(Context c) { return new Store(c).sounds(); }

    private static SoundPool pool(Context c) {
        if (pool == null) {
            Context app = c.getApplicationContext();
            pool = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            move = pool.load(app, R.raw.nav_move, 1);
            select = pool.load(app, R.raw.nav_select, 1);
            popup = pool.load(app, R.raw.nav_popup, 1);
        }
        return pool;
    }

    /** Loads the sounds ahead of the first press (a sound played before it is loaded is silent). */
    static void warm(Context c) { if (on(c)) pool(c); }

    static void move(Context c) {
        long t = SystemClock.uptimeMillis();
        if (t - lastMove < 40 || !on(c)) return;
        lastMove = t;
        pool(c).play(move, .35f, .35f, 1, 0, 1f);
    }

    static void select(Context c) {
        long t = SystemClock.uptimeMillis();
        if (t - lastPress < 60 || !on(c)) return;
        lastPress = t;
        pool(c).play(select, .45f, .45f, 2, 0, 1f);
    }

    static void back(Context c) {
        long t = SystemClock.uptimeMillis();
        if (t - lastPress < 60 || !on(c)) return;
        lastPress = t;
        pool(c).play(select, .3f, .3f, 2, 0, .8f);
    }

    /** A pop-up appeared: a corner card (big) or a toast. */
    static void popup(Context c, boolean big) {
        long t = SystemClock.uptimeMillis();
        if (t - lastPopup < 500 || c == null || !on(c)) return;
        lastPopup = t;
        float v = big ? .55f : .3f;
        pool(c).play(popup, v, v, 3, 0, 1f);
    }

    /**
     * Every key on a screen, before it is handled: OK / A clicks, Back / B a softer click, and a D-pad press
     * ticks once the focus (or a grid's highlighted item) has actually moved.
     */
    static void key(final Context c, final Window w, KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0 && !isMove(e.getKeyCode())) return;
        int k = e.getKeyCode();
        if (isMove(k)) {
            final View before = w.getCurrentFocus();
            final int sel = selected(before);
            w.getDecorView().post(() -> {
                View now = w.getCurrentFocus();
                if (now != before || selected(now) != sel) move(c);
            });
        } else if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
                || k == KeyEvent.KEYCODE_BUTTON_A) {
            View f = w.getCurrentFocus();
            if (f != null && f.isEnabled()) select(c);
        } else if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) {
            back(c);
        }
    }

    private static boolean isMove(int k) {
        return k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT
                || k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1;
    }

    private static int selected(View v) {
        return v instanceof AdapterView ? ((AdapterView<?>) v).getSelectedItemPosition() : -2;
    }
}
