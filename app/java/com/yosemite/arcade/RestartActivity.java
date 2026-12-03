package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Starts Yosemite Arcade again from scratch (after switching profiles): runs in a process of its own, ends the app's
 * main process, opens the library in a new one and ends itself. Nothing of the last person stays in memory.
 */
public class RestartActivity extends Activity {
    static final String EXTRA_PID = "pid";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pid = getIntent().getIntExtra(EXTRA_PID, -1);
        if (pid > 0 && pid != android.os.Process.myPid()) android.os.Process.killProcess(pid);
        startActivity(new Intent(this, LibraryActivity.class)
                .putExtra(LibraryActivity.EXTRA_SWITCHED, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        overridePendingTransition(0, 0);
        finish();
        Runtime.getRuntime().exit(0);
    }
}
