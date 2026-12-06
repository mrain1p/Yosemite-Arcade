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
        Device.enter(this); // on a phone or tablet: sideways, the whole display, measured before any view is sized
        builtW = Device.windowWidth(this);
        Look.applyAccent(this); // before the screen builds its views
        super.onCreate(b);
    }

    /**
     * The window width this screen was built for, for good: its sizes (and its LibraryUi's) come from it. On a
     * phone or tablet a later window of another width shows the screen scaled (fit), never built again.
     */
    private int builtW;

    int builtWidth() { return builtW; }

    /** A folding phone opened or closed, or split screen resized: the screen follows the new window (see fit). */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        Device.resized(this);
        fit(); // compared with what this screen was built for: another screen may have measured the new size first
    }

    /**
     * On a phone or tablet whose window changed width since this screen was built: the screen as built, scaled to
     * the new width. Every screen is 1920 design px wide, so that is the picture a fresh build would give, and
     * nothing in it starts again: what is typed, a sign-in code, a party, a search, a download all carry on.
     * A taller or shorter window gives the page more or less height (pages take the height there is). The whole
     * content area is scaled, so layers a screen adds beside its root (a trailer, the party's camera) come along.
     */
    private void fit() {
        if (!Device.touch(this) || builtW == 0) return;
        View content = findViewById(android.R.id.content);
        if (content == null || content.getLayoutParams() == null) return;
        int w = Device.windowWidth(this), h = Device.windowHeight(this);
        boolean same = w == builtW;
        float s = same ? 1f : w / (float) builtW;
        content.setPivotX(0);
        content.setPivotY(0);
        content.setScaleX(s);
        content.setScaleY(s);
        android.view.ViewGroup.LayoutParams lp = content.getLayoutParams();
        lp.width = same ? android.view.ViewGroup.LayoutParams.MATCH_PARENT : builtW;
        lp.height = same ? android.view.ViewGroup.LayoutParams.MATCH_PARENT : Math.round(h / s);
        content.setLayoutParams(lp);
        followKeyboard(content, !same);
    }

    /**
     * While the screen is scaled (fit), a text field being typed in is kept above the keyboard: Android's own pan
     * works from the field's unscaled place and misses (Device.keyboardPan). Watched before each frame, worked out
     * just after it, when Android's pan for that frame is in place; it never reacts to our move, so it settles.
     * Only the screen's own window: a dialog is a window of its own, not scaled, and pans by itself.
     */
    private android.view.ViewTreeObserver.OnPreDrawListener keyboardWatch;
    private boolean panQueued;
    private final Runnable panNow = () -> { panQueued = false; pan(); };

    private void followKeyboard(final View content, boolean scaled) {
        android.view.ViewTreeObserver vto = content.getViewTreeObserver();
        if (scaled && keyboardWatch == null) {
            keyboardWatch = () -> {
                if ((getCurrentFocus() instanceof android.widget.EditText || content.getTranslationY() != 0) && !panQueued) {
                    panQueued = true;
                    content.post(panNow);
                }
                return true;
            };
            vto.addOnPreDrawListener(keyboardWatch);
        } else if (!scaled && keyboardWatch != null) {
            if (vto.isAlive()) vto.removeOnPreDrawListener(keyboardWatch);
            keyboardWatch = null;
            content.setTranslationY(0);
        }
    }

    private void pan() {
        View content = findViewById(android.R.id.content);
        if (content == null || keyboardWatch == null) return;
        float was = content.getTranslationY(), t = 0;
        View f = getCurrentFocus();
        if (f instanceof android.widget.EditText && hasWindowFocus() && f.isAttachedToWindow()) {
            android.graphics.Rect vis = new android.graphics.Rect();
            content.getWindowVisibleDisplayFrame(vis);
            // the keyboard is up over this window: it leaves far less of it than a system bar coming back does
            if (vis.height() < Device.windowHeight(this) * 4 / 5) {
                int[] at = new int[2], top = new int[2];
                f.getLocationOnScreen(at);       // scale, our move and Android's pan all in it
                content.getLocationOnScreen(top);
                t = Device.keyboardPan(at[1] - was, f.getHeight() * Device.scale(this), top[1] - was,
                        vis.top, vis.bottom, Math.round(8 * getResources().getDisplayMetrics().density));
            }
        }
        if (Math.abs(t - was) >= 1) content.setTranslationY(t);
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) Device.edges(getWindow()); // the system bars came back with the keyboard or a dialog: away again
    }

    /** A finger counts as "someone is here" for the idle screen, and a tap takes it away like any press. */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (IdleScreen.touch(e)) return true;
        return super.dispatchTouchEvent(e);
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
        // just left the party screen, still in the party: Android 13+'s notifications question, once (phones only)
        if (!(this instanceof PartyActivity)) PartyService.afterPartyScreen(this); // (the party screen asks after its page is up)
        PartyService.sayEnded(this); // a phone's game that ended while its player was away says so here (never on a TV)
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
