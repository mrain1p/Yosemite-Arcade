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

    /**
     * The camera was switched off and on again before its thread closed it: the start running goes on (next says
     * NOTHING), but the switch-off told the others "camera off" and hid "You", and its first picture, which says "on",
     * is long past. So the camera thread says "on" again for it: want and a running start whose pictures come (live),
     * last said "on" for an older wish than the switch's now (saidFor: the wish its first picture or this said it for).
     */
    static boolean sayOnAgain(boolean want, boolean running, boolean live, int saidFor, int wish) {
        return want && running && live && saidFor != wish;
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

    // ---- pictures: a camera that is open but sends none is opened again ----

    /** The first encoded picture comes within this long of the capture being asked for (setRepeatingRequest). */
    static final long FIRST_MS = 4_000;
    /** Once pictures came, a gap this long means they stopped. */
    static final long GAP_MS = 3_000;
    /** Android hasn't even opened the camera and set up its capture this long after it was asked to. */
    static final long OPEN_MS = 10_000;

    static final int FINE = 0, NO_FIRST = 1, NO_MORE = 2;

    /**
     * Is a running start getting pictures? Asked often on the camera thread, the same whether the camera's picture
     * goes to the encoder as it comes or through the turn (CameraTurn): both are seen as encoded pictures. now, asked:
     * when the open was asked for; configured: when the capture was asked for (0: not yet); last: the last encoded
     * picture (0: none yet); all uptime ms. NO_FIRST: none came (or the camera never opened); NO_MORE: they stopped.
     * Either is a failure like any other (LocalMedia.failCamera): opened again once, then off with a notice.
     */
    static int picture(long now, long asked, long configured, long last) {
        if (last > 0) return now - last >= GAP_MS ? NO_MORE : FINE;
        if (configured > 0) return now - configured >= FIRST_MS ? NO_FIRST : FINE;
        return now - asked >= OPEN_MS ? NO_FIRST : FINE;
    }

    // ---- after a failure ----

    static final int FOLLOW = 0, OFF = 1, REOPEN = 2;

    /** A camera opened again after a failure that fails again within this long is not opened a third time. */
    static final long REOPEN_GAP_MS = 30_000;

    /**
     * Before opening again after a failure, Android is asked to say the camera is free again (its camera service can
     * take ~8 s to come back after a crash); after this long it is tried once all the same.
     */
    static final long AVAILABLE_CAP_MS = 10_000;

    /** Android says camera c is free: is that the one waited for (want; null: any camera, none was chosen yet)? */
    static boolean freeAgain(String want, String c) { return c != null && (want == null || want.equals(c)); }

    /**
     * A start failed (it is closed already): its capture session, the camera itself, the encoder, or no pictures
     * (picture). on / stopped: the switch now; wish / startWish: the switch's change count now and when the start began; lastReopen: when a failure
     * last opened it again (uptime ms, 0: never). FOLLOW: it was switched meanwhile (or is off): do as the switch says
     * now. REOPEN: opened once more (once the camera is free again), the switch staying on, so a failed restart never leaves the others without your
     * picture. OFF: it failed again right after that: the switch goes off, the others are told, and so are you.
     */
    static int afterFailure(boolean on, boolean stopped, int wish, int startWish, long now, long lastReopen) {
        if (!on || stopped || wish != startWish) return FOLLOW;
        return lastReopen == 0 || now - lastReopen >= REOPEN_GAP_MS ? REOPEN : OFF;
    }
}
