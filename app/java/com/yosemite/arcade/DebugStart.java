package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import java.security.SecureRandom;

/**
 * The door the debug test hooks come in by (`adb shell am start -n com.yosemite.arcade/.DebugStart --es token ...`):
 * the same extras as before, handed on to StartActivity with a key only this process knows (key). The manifest
 * guards this activity with android.permission.DUMP, which adb's shell holds and no app installed from outside
 * the system can: so another app on the device can't reach the hooks, even with Debug mode on.
 * Phase 5 X5 (2026-12-16): the hooks were read straight off StartActivity, which is exported for the launcher, so
 * with Debug mode on any app could sign the device in with a token of its choosing or open games and parties.
 * Debug mode is still needed as well (StartActivity.hooks).
 */
public final class DebugStart extends Activity {

    static final String EXTRA_KEY = "com.yosemite.arcade.HOOKS";

    /** Made once a process: an app outside it can't know it, so a key in an intent proves it came from here. */
    private static String key;

    static synchronized String key() {
        if (key == null) {
            byte[] b = new byte[16];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x & 0xff));
            key = sb.toString();
        }
        return key;
    }

    /** The start came through this door (adb), not from another app straight to StartActivity. */
    static boolean came(Intent i) {
        String k = i == null ? null : i.getStringExtra(EXTRA_KEY);
        return k != null && k.equals(key());
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent in = getIntent();
        Intent out = new Intent(this, StartActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (in != null && in.getExtras() != null) out.putExtras(in.getExtras());
        out.putExtra(EXTRA_KEY, key());
        startActivity(out);
        finish();
    }
}
