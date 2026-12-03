package com.yosemite.arcade;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;

/**
 * Base for Arcade TV's own screens: a controller works like the remote.
 * A presses the selected item, B goes back; the D-pad and sticks move focus
 * (Android does that natively).
 */
public class TvActivity extends Activity {
    @Override
    protected void onCreate(android.os.Bundle b) {
        Look.applyAccent(this); // before the screen builds its views
        super.onCreate(b);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Look.applyAccent(this);
        IdleScreen.resume(this);
        Auth.load(this); // this TV's own sign-in token for the active server
        Ui.applyDisplayMode(this); // same picture mode on every Arcade TV screen: no switching between them
        Toasts.reattach(this); // a toast shown just before the screen changed stays up here
        // someone on the server opened a game to others: offered here, wherever you are in the app
        if (!(this instanceof HomeActivity)) PlayingWatch.resume(this, this instanceof PlayingWatch.Listener ? (PlayingWatch.Listener) this : null);
    }

    @Override
    protected void onPause() {
        PlayingWatch.pause(this);
        IdleScreen.pause(this);
        super.onPause();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (IdleScreen.key(e)) return true; // the idle screen was up: this press only takes it away
        // a card in the corner offers something (join a game): holding OK or Select takes it; a short OK stays an OK
        if (PlayingWatch.key(this, e, k -> {
            long t = android.os.SystemClock.uptimeMillis();
            keys(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0));
            keys(new KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0));
        })) return true;
        return keys(e);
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
