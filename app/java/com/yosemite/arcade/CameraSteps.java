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
