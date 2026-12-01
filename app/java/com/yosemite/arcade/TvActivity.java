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
    protected void onResume() {
        super.onResume();
        Auth.load(this); // this TV's own sign-in token for the active server
        Ui.applyDisplayMode(this); // same picture mode on every Arcade TV screen: no switching between them
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (PadBridge.isFromController(e.getDevice(), e.getSource())) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_BUTTON_A || k == KeyEvent.KEYCODE_BUTTON_B) {
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    if (k == KeyEvent.KEYCODE_BUTTON_A) {
                        Ui.press(getCurrentFocus());
                    } else {
                        onBackPressed();
                    }
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }
}
