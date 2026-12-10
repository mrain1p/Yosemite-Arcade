package com.yosemite.arcade;

import android.content.Intent;

/**
 * 0.27.51 on the Google TV (2026-12-09): the first "Download and install" said "Opening the installer…" and nothing
 * opened. The update file has the same name every time, so the installer's intent was the same as the one before; with
 * FLAG_ACTIVITY_NEW_TASK Android only brought that update's leftover installer task to the front, and it closed.
 */
public class OnePressOpensTheInstaller {

    public static void testTheInstallerOpensInOurOwnTask() {
        T.eq(0, UpdateFlow.INSTALLER_FLAGS & Intent.FLAG_ACTIVITY_NEW_TASK, "never a new task: a leftover one would be brought up instead");
        T.eq(0, UpdateFlow.INSTALLER_FLAGS & Intent.FLAG_ACTIVITY_MULTIPLE_TASK, "nor several");
        T.yes((UpdateFlow.INSTALLER_FLAGS & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0, "the installer may read the file");
    }
}
