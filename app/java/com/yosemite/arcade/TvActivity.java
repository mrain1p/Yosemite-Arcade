package com.yosemite.arcade;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;

/**
 * Base for Yosemite Arcade's own screens: a controller works like the remote.
 * A presses the selected item, B goes back; the D-pad and sticks move focus
 * (Android does that natively).
 */
public class TvActivity extends Activity {
    @Override
    protected void onCreate(android.os.Bundle b) {
        Look.applyAccent(this); // before the screen builds its views
        super.onCreate(b);
    }

    /** The screen of ours in front now (resumed), or null: phones between games work its menus. Main thread. */
    private static java.lang.ref.WeakReference<TvActivity> front = new java.lang.ref.WeakReference<>(null);

    static TvActivity front() { return front.get(); }

    @Override
    protected void onResume() {
        super.onResume();
        front = new java.lang.ref.WeakReference<>(this);
        Look.applyAccent(this);
        IdleScreen.resume(this);
        UiSounds.warm(this);
        Auth.load(this); // this TV's own sign-in token for the active server
        Ui.applyDisplayMode(this); // same picture mode on every Yosemite Arcade screen: no switching between them
        Toasts.reattach(this); // a toast shown just before the screen changed stays up here
        SetupTips.show(this);  // a setup tip picked when the last stream ended (2.4 GHz Wi-Fi, surround sound, game mode)
        // someone on the server opened a game to others: offered here, wherever you are in the app
        if (!(this instanceof HomeActivity)) PlayingWatch.resume(this, this instanceof PlayingWatch.Listener ? (PlayingWatch.Listener) this : null);
        // a controller turning on is said here (the Players screens show it themselves)
        if (padNotice == null && !(this instanceof SettingsActivity)) {
            padNotice = PadNotice.forScreen(this);
            ((android.hardware.input.InputManager) getSystemService(INPUT_SERVICE)).registerInputDeviceListener(padNotice, null);
        }
    }

    private android.hardware.input.InputManager.InputDeviceListener padNotice;

    @Override
    protected void onPause() {
        if (front.get() == this) front = new java.lang.ref.WeakReference<>(null);
        PlayingWatch.pause(this);
        IdleScreen.pause(this);
        if (padNotice != null) {
            ((android.hardware.input.InputManager) getSystemService(INPUT_SERVICE)).unregisterInputDeviceListener(padNotice);
            padNotice = null;
        }
        super.onPause();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (IdleScreen.key(e)) return true; // the idle screen was up: this press only takes it away
        UiSounds.key(this, getWindow(), e);
        // a card in the corner offers something (join a game): holding OK or Select takes it; a short OK stays an OK
        if (PlayingWatch.key(this, e, k -> {
            long t = android.os.SystemClock.uptimeMillis();
            keys(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0));
            keys(new KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0));
        })) return true;
        if (keys(e)) return true;
        // Remotes with media keys (Fire TV: ⏪ ⏯ ⏩ and ≡): a screen that didn't use one gets it as the controller
        // button it stands for, so LB / RB (tabs), Y (Play now) and "More" work without a controller. Sent through
        // dispatchKeyEvent: some screens look for those buttons there, before handing keys on to this class
        int as = remoteAlias(e);
        return as != 0 && dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), as, e.getRepeatCount(), e.getMetaState()));
    }

    /** The controller button a remote's media / menu key stands for on our screens, or 0. */
    static int remoteAlias(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_MEDIA_REWIND: return KeyEvent.KEYCODE_BUTTON_L1;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return KeyEvent.KEYCODE_BUTTON_R1;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: return KeyEvent.KEYCODE_BUTTON_Y;
            case KeyEvent.KEYCODE_MENU: return KeyEvent.KEYCODE_BUTTON_X;
            default: return 0;
        }
    }

    /** The screen's own key handling (subclasses' included). */
    protected boolean keys(KeyEvent e) {
        if (PadBridge.isFromController(e.getDevice(), e.getSource())) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_BUTTON_A) {
                // A = the remote's OK, delivered as OK: works on buttons, grids (opens the highlighted game,
                // which a plain click on the grid didn't) and anything else that takes OK
                View f = getCurrentFocus();
                if (f instanceof android.widget.EditText) {
                    if (e.getAction() == KeyEvent.ACTION_UP) Ui.press(f);
                    return true;
                }
                if (e.getRepeatCount() > 0) return true;
                return super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(),
                        KeyEvent.KEYCODE_DPAD_CENTER, 0, e.getMetaState()));
            }
            if (k == KeyEvent.KEYCODE_BUTTON_B) {
                if (e.getAction() == KeyEvent.ACTION_UP) onBackPressed();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }
}
