package com.yosemite.arcade;

/**
 * CameraState.gate: each game makes its own LocalMedia, and the last game's camera closes on its own thread after that
 * game has gone. A new game's camera waits for that close, at most GATE_CAP_MS, so a close that hangs can't keep it
 * off for good.
 * 0.27.20 self-view check (2026-12-07): the camera already on at a game's start opened while the last game's camera
 * was still closing (6-13 s on an emulator) and never sent a picture: "You" stayed black for 20 minutes.
 */
public final class ANewGamesCameraWaitsForTheLastOneToClose {

    public static void testNobodyElseHoldsACameraItOpensAtOnce() {
        T.eq(CameraState.GO, CameraState.gate(false, 0), "no other camera: opened now");
        T.eq(CameraState.GO, CameraState.gate(false, 9_000), "the other one closed after a wait: opened then");
    }

    public static void testItWaitsWhileTheLastGamesCameraIsStillClosing() {
        T.eq(CameraState.WAIT, CameraState.gate(true, 0), "the last game's camera still closing: wait");
        T.eq(CameraState.WAIT, CameraState.gate(true, 13_000), "an emulator's 13 s close: still waited for");
    }

    public static void testACloseThatHangsDoesNotKeepTheCameraOffForGood() {
        T.eq(CameraState.GO_LATE, CameraState.gate(true, CameraState.GATE_CAP_MS), "past the cap: opened anyway (and logged)");
        T.yes(CameraState.GATE_CAP_MS >= 13_000 && CameraState.GATE_CAP_MS <= 20_000, "longer than the slowest close seen, not much more");
    }
}
