package com.yosemite.arcade;

/**
 * CameraState.picture: your camera counts as on only by the pictures that come out of its encoder. None within
 * FIRST_MS of the capture being asked for, none for GAP_MS once they came, or a camera Android never even opened
 * (OPEN_MS) is a failure like any other: opened again once (AFailedCameraOpensOnceMoreThenSaysItStopped), then off with
 * a notice. The same on a phone, whose camera goes through the turn (CameraTurn: the turn draws each camera picture
 * into the encoder, so no camera picture means no encoded one), as on a TV's plain camera.
 * 0.27.20 self-view check (2026-12-07): a camera session that never delivered one picture kept "You" black and the
 * switch on for 20 minutes; the app never noticed.
 */
public final class ACameraThatSendsNoPictureIsOpenedAgain {

    private static final long ASKED = 100_000;

    public static void testOpeningAndSettingUpTheCaptureIsGivenItsTime() {
        T.eq(CameraState.FINE, CameraState.picture(ASKED + 1_500, ASKED, 0, 0), "still opening: fine");
        T.eq(CameraState.FINE, CameraState.picture(ASKED + 9_000, ASKED, 0, 0), "a slow open (an emulator): still waited for");
        T.eq(CameraState.NO_FIRST, CameraState.picture(ASKED + CameraState.OPEN_MS, ASKED, 0, 0),
                "Android never opened it: no picture, opened again");
    }

    public static void testNoFirstPictureWithinFourSecondsOfTheCapture() {
        long cfg = ASKED + 800;
        T.eq(CameraState.FINE, CameraState.picture(cfg + 3_900, ASKED, cfg, 0), "just under four seconds: still waited for");
        T.eq(CameraState.NO_FIRST, CameraState.picture(cfg + CameraState.FIRST_MS, ASKED, cfg, 0), "four seconds and nothing: opened again");
        T.eq(4_000L, CameraState.FIRST_MS, "the event log's words say 4 s");
    }

    public static void testPicturesThatStopAreNoticedToo() {
        long cfg = ASKED + 800, last = cfg + 60_000;
        T.eq(CameraState.FINE, CameraState.picture(last + 50, ASKED, cfg, last), "pictures coming: fine, however long it runs");
        T.eq(CameraState.FINE, CameraState.picture(last + 2_900, ASKED, cfg, last), "a short gap: fine");
        T.eq(CameraState.NO_MORE, CameraState.picture(last + CameraState.GAP_MS, ASKED, cfg, last), "three seconds without one: stopped");
    }

    public static void testAFirstPictureEndsTheWaitForIt() {
        long cfg = ASKED + 800;
        T.eq(CameraState.FINE, CameraState.picture(cfg + 5_000, ASKED, cfg, cfg + 3_500),
                "it came: past four seconds from the capture is no longer a missing first picture");
    }
}
