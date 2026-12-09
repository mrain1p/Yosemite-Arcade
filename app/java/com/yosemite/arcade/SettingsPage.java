package com.yosemite.arcade;

import android.view.View;

/**
 * A page of Settings, the part beside the rail (SettingsActivity is the frame: rail, keys, focus, rebuilds). Made
 * once per screen and built again from what is stored whenever the frame redraws it; it builds its rows with the
 * kit and keys each focusable one, so a rebuild puts focus back. SettingsPlayers is the same shape with its own life
 * (controllers watched while it shows).
 */
abstract class SettingsPage {

    final SettingsActivity a;
    final SettingsKit kit;
    final LibraryUi ui;
    final Store store;

    SettingsPage(SettingsActivity a) {
        this.a = a;
        kit = a.kit;
        ui = kit.ui;
        store = a.store;
    }

    /** Builds the page into col; returns the key of the item focus starts on (null: the first one keyed). */
    abstract String build(SettingsKit.Col col);

    /** The screen came to the front (onResume), before the page is drawn again. */
    void resumed() { }

    <T extends View> T key(String k, T v) { return a.key(k, v); }

    int px(float v) { return kit.px(v); }
}
