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

    static final int FOLLOW = 0, OFF = 1;

    /**
     * A start failed (it is closed already). on / stopped: the switch now; wish / startWish: the switch's change count
     * now and when the start began. FOLLOW: it was switched meanwhile (or is off): do as the switch says now. OFF: the
     * switch goes off and the others are told.
     */
    static int afterFailure(boolean on, boolean stopped, int wish, int startWish) {
        if (!on || stopped || wish != startWish) return FOLLOW;
        return OFF;
    }
}
