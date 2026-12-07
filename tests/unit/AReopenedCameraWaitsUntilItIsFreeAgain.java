package com.yosemite.arcade;

/**
 * After a failure, your camera is opened once more only when Android says it is free again (LocalMedia.awaitFree,
 * CameraSteps.freeAgain), at most AVAILABLE_CAP_MS, then tried once all the same.
 * 0.27.20 self-view check (2026-12-07): the camera service crashed, the one more try came 12 ms later while it was
 * still down (it takes ~8 s to come back), and the camera went off for good.
 */
public final class AReopenedCameraWaitsUntilItIsFreeAgain {

    public static void testOnlyTheCameraItUsedCounts() {
        T.yes(CameraSteps.freeAgain("1", "1"), "the front camera it used is free again: open it");
        T.no(CameraSteps.freeAgain("1", "0"), "the back camera being free says nothing about the front one");
        T.yes(CameraSteps.freeAgain(null, "0"), "none chosen yet (the camera list itself failed): any camera free will do");
        T.no(CameraSteps.freeAgain("1", null), "no camera named: not free");
    }

    public static void testTheWaitOutlastsACameraServiceComingBack() {
        T.yes(CameraSteps.AVAILABLE_CAP_MS >= 8_000, "the camera service takes about 8 s to come back: waited for");
        T.yes(CameraSteps.AVAILABLE_CAP_MS <= 15_000, "but a camera never said free is still tried, soon");
    }

    public static void testTheOneMoreTryStaysTheOnlyOne() {
        // failed at 50 s: the wait, an open that never answers (OPEN_MS) and the next failure all fall within the gap,
        // so failing again turns the camera off with a notice rather than opening it a third time
        long failed = 50_000, again = failed + CameraSteps.AVAILABLE_CAP_MS + CameraSteps.OPEN_MS + CameraSteps.FIRST_MS;
        T.eq(CameraSteps.REOPEN, CameraSteps.afterFailure(true, false, 3, 3, failed, 0), "the first failure: opened once more");
        T.eq(CameraSteps.OFF, CameraSteps.afterFailure(true, false, 3, 3, again, failed), "failing again even after the longest wait: off");
    }
}
