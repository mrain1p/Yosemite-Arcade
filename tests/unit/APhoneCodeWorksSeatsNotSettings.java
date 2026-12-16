package com.yosemite.arcade;

import android.view.KeyEvent;

/**
 * Phase 5 X11 (2026-12-16): a phone's controller code worked the TV's menus, Settings included (sign out, servers,
 * reset), and lasted until 3 hours with no phone. Now a phone works Settings only on Players & controllers (taking
 * its seat), elsewhere only Back; the code is replaced after 30 minutes with no phone.
 */
public final class APhoneCodeWorksSeatsNotSettings {

    public static void testOnPlayersAndControllersEverythingWorks() {
        for (int k : new int[]{KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BACK})
            T.yes(Phones.mayPressInSettings(true, k), "key " + k + " on Players & controllers");
    }

    public static void testElsewhereInSettingsOnlyBack() {
        T.yes(Phones.mayPressInSettings(false, KeyEvent.KEYCODE_BACK), "Back, to leave");
        for (int k : new int[]{KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BUTTON_R1,
                KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_Y})
            T.no(Phones.mayPressInSettings(false, k), "key " + k + " in another section");
    }

    public static void testTheCodeLastsHalfAnHourWithNoPhone() {
        T.eq(30 * 60_000L, Phones.IDLE_MS, "30 minutes");
    }
}
