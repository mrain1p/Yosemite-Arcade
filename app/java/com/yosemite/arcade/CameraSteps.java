package com.yosemite.arcade;

/**
 * What LocalMedia's camera thread does next. The switch (setCam) only records a wish and returns at once; the camera
 * thread opens or closes the camera to match the latest wish, however quickly it changes, never two at a time. Plain
 * Java.
 */
final class CameraSteps {
    static final int NOTHING = 0, OPEN = 1, CLOSE = 2;

    /**
     * want: the switch says on (and not stopped); running: a start is under way or running; opening: an older start's
     * camera is still being opened by Android (it closes as it opens, then this is asked again).
     */
    static int next(boolean want, boolean running, boolean opening) {
        if (want && !running) return opening ? NOTHING : OPEN;
        if (!want && running) return CLOSE;
        return NOTHING;
    }

    // ---- one camera at a time in the app: a new game's camera waits for the last game's to be closed ----

    /**
     * Each game has a LocalMedia of its own, and the last one's camera closes on its own thread after the game has
     * gone (an emulator's camera takes 6-13 s to close). An open while that close still runs can get a camera that
     * never sends a picture, so a new open waits for it, at most this long (a close that hangs can't keep your camera
     * off for good).
     */
    static final long GATE_CAP_MS = 15_000;

    static final int GO = 0, WAIT = 1, GO_LATE = 2;

    /**
     * An open is due. others: another LocalMedia's camera is open, opening or closing now; waited: how long this open
     * has waited for it so far (ms). GO: open now; WAIT: ask again shortly; GO_LATE: open anyway, the other one hangs.
     */
    static int gate(boolean others, long waited) {
        if (!others) return GO;
        return waited < GATE_CAP_MS ? WAIT : GO_LATE;
    }

    // ---- after a failure ----

    static final int FOLLOW = 0, OFF = 1, REOPEN = 2;

    /** A camera opened again after a failure that fails again within this long is not opened a third time. */
    static final long REOPEN_GAP_MS = 30_000;

    /**
     * A start failed (it is closed already): its capture session, the camera itself or the encoder. on / stopped: the
     * switch now; wish / startWish: the switch's change count now and when the start began; lastReopen: when a failure
     * last opened it again (uptime ms, 0: never). FOLLOW: it was switched meanwhile (or is off): do as the switch says
     * now. REOPEN: opened once more, the switch staying on, so a failed restart never leaves the others without your
     * picture. OFF: it failed again right after that: the switch goes off, the others are told, and so are you.
     */
    static int afterFailure(boolean on, boolean stopped, int wish, int startWish, long now, long lastReopen) {
        if (!on || stopped || wish != startWish) return FOLLOW;
        return lastReopen == 0 || now - lastReopen >= REOPEN_GAP_MS ? REOPEN : OFF;
    }
}
