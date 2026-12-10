package com.yosemite.arcade;

/**
 * No picture yet after connecting: wait, ask for a keyframe, or give up, and with which words (plain Java).
 * Asked first {@link #FIRST_MS} after the connection opened, then again when {@link #next} says.
 * <ul>
 * <li>Frames arriving but none shown (a software decoder holding back the first ones, a lost keyframe): ask for a
 *     keyframe every {@link #ASK_EVERY_MS}, up to {@link #FRAMES_MS}; then the picture came but couldn't be shown.</li>
 * <li>Sound arriving but no frame at all: the game runs and the network carries it, but the server sends no picture
 *     (seen: the server's graphics chip or its encoder broken after a crash; sound flowed, 0 frames). Wait up to
 *     {@link #SOUND_MS} in case the picture is only late, then say it is the server's.</li>
 * <li>Nothing at all: the network's (the only case that says so).</li>
 * </ul>
 */
final class PictureWait {

    private PictureWait() { }

    static final long FIRST_MS = 10_000, ASK_EVERY_MS = 2_000, SOUND_MS = 20_000, FRAMES_MS = 30_000;

    /** What to do now. */
    static final int ASK_KEYFRAME = 1, WAIT = 2, NOTHING_ARRIVED = 3, SERVER_SENDS_NO_PICTURE = 4, NOT_SHOWN = 5;

    static int decide(long waitedMs, long framesIn, long soundIn) {
        if (framesIn > 0) return waitedMs < FRAMES_MS ? ASK_KEYFRAME : NOT_SHOWN;
        if (soundIn > 0) return waitedMs < SOUND_MS ? WAIT : SERVER_SENDS_NO_PICTURE;
        return NOTHING_ARRIVED;
    }

    /** When to ask again after ASK_KEYFRAME or WAIT. */
    static long next(int step, long waitedMs) {
        if (step == ASK_KEYFRAME) return ASK_EVERY_MS;
        // waiting on sound: look again every 2 s (frames that start meanwhile move it to the keyframe path), no later
        // than the end of the wait
        return Math.max(1, Math.min(ASK_EVERY_MS, SOUND_MS - waitedMs));
    }

    /** The wait is over: "No picture" with words(step). Every step but ASK_KEYFRAME and WAIT. */
    static boolean givesUp(int step) {
        return step == NOTHING_ARRIVED || step == SERVER_SENDS_NO_PICTURE || step == NOT_SHOWN;
    }

    /**
     * The words under "No picture". {@code guest}: someone else's game (joined, or from an invite link); {@code tv}:
     * this device is a TV; {@code here}: how this device calls itself ({@link Device#here}).
     */
    static String words(int step, boolean guest, boolean tv, String here) {
        if (step == SERVER_SENDS_NO_PICTURE) return guest
                ? "The game is running, but the server isn't sending its picture. Try again in a minute."
                : "The game is running on your server, but the server isn't sending its picture. Try again in a minute.";
        if (step == NOT_SHOWN) return guest
                ? "The picture from the other player's game arrived, but it couldn't be shown. Try again."
                : "The game's picture reached " + here + ", but it couldn't be shown. Try again.";
        if (guest) return "The picture from the other player's game didn't arrive.";
        return "The game started on your server, but its picture didn't reach " + here + ". Check "
                + (tv ? "the TV's" : "its") + " network and try again.";
    }
}
