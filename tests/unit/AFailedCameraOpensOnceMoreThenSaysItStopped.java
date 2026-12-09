package com.yosemite.arcade;

/**
 * CameraState.afterFailure: a camera whose capture session, device or encoder fails is opened once more with the
 * switch still on, so a failed restart never leaves the others without your picture. Failing again right after, the
 * switch goes off and LocalMedia says so (Sink.camStopped). Switched meanwhile, it does as the switch says now.
 */
public final class AFailedCameraOpensOnceMoreThenSaysItStopped {

    public static void testAFailedCaptureOpensTheCameraOnceMoreThenTurnsItOff() {
        T.eq(CameraState.REOPEN, CameraState.afterFailure(true, false, 3, 3, 50_000, 0), "the first failure: opened again, still on");
        T.eq(CameraState.OFF, CameraState.afterFailure(true, false, 3, 3, 52_000, 50_000), "failing again right after: off, and told");
        T.eq(CameraState.REOPEN, CameraState.afterFailure(true, false, 3, 3, 50_000 + CameraState.REOPEN_GAP_MS, 50_000),
                "a failure long after the last one is a new one: opened again");
    }

    public static void testAFailureFollowsTheSwitchWhenItChangedSince() {
        T.eq(CameraState.FOLLOW, CameraState.afterFailure(true, false, 5, 3, 9_000, 0), "switched off and on since: started again");
        T.eq(CameraState.FOLLOW, CameraState.afterFailure(false, false, 4, 3, 9_000, 0), "already off: nothing to tell");
        T.eq(CameraState.FOLLOW, CameraState.afterFailure(true, true, 3, 3, 9_000, 0), "stopped: nothing to tell");
    }
}
