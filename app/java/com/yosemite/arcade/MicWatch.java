package com.yosemite.arcade;

/**
 * Plain Java: watches this device's own mic while it sends (LocalMedia's mic loop) and says, once each, what would
 * keep friends from hearing it: Android silencing it, nothing but zeros, voice bits that couldn't go out. Each answer
 * is a line for the event log, or null when there is nothing new to say.
 */
final class MicWatch {
    /** Zeros this long: Android gives the app no sound (another app holds the mic, a call, the mic switched off). */
    static final long QUIET_MS = 5000;
    /** Voice bits in a row refused by a connected room before it is said (about half a second of voice). */
    static final int DROPS = 25;
    /**
     * Voice bits in a row refused while the room isn't connected before it is said (5 s): joining takes a second or
     * two and coming back after a drop 1.5 to 15 s, so a short wait is normal; a long one means nobody hears you.
     */
    static final int AWAY = 250;

    private boolean sound, saidQuiet, saidHushed, saidDrops, saidAway;
    private int drops, away;

    /** failed(): read on; close the recorder and open it again; give up (the mic is off and the player told). */
    static final int READ_ON = 0, REOPEN = 1, GIVE_UP = 2;
    /** Reads in a row that gave nothing (about 0.1 s with the 5 ms pause between them) before the recorder is opened again. */
    static final int BAD_READS = 20;
    /** A recorder that fails again within this of being opened again is given up on (as the camera's REOPEN_GAP_MS). */
    static final long REOPEN_GAP_MS = 30_000;

    private int bad;
    private long reopenedAt = -1;

    /**
     * A read that gave nothing (an error, ms after the mic started). Android's recorder returns an error for good once
     * its audio server restarted or the recording was taken away: it was a loop every 5 ms for the rest of the game,
     * the switch still on, nobody hearing. dead: Android says the recorder is gone (no point in waiting). A few in a
     * row open it again once; failing again soon after, it is given up.
     */
    int failed(boolean dead, long ms) {
        if (!dead && ++bad < BAD_READS) return READ_ON;
        bad = 0;
        if (reopenedAt >= 0 && ms - reopenedAt < REOPEN_GAP_MS) return GIVE_UP;
        reopenedAt = ms;
        return REOPEN;
    }

    /**
     * One read of 16-bit PCM (n bytes), ms after the mic started; hushed: Android says it silences this recording
     * (Android 10+).
     */
    String read(byte[] b, int n, long ms, boolean hushed) {
        bad = 0;
        if (hushed && !saidHushed) {
            saidHushed = true;
            return "Android is silencing it (another app has the mic, or a call)";
        }
        if (sound || saidQuiet) return null;
        if (anySound(b, 0, n)) { sound = true; return null; }
        if (ms < QUIET_MS) return null;
        saidQuiet = true;
        return "only zeros for 5 s (Android gives the app no sound: another app or a call may have the mic)";
    }

    /**
     * Is there anything but zeros in these n bytes of 16-bit PCM (a real mic always hears a little)? Also how a
     * friend's voice is checked as it plays (RoomMedia).
     */
    static boolean anySound(byte[] b, int off, int n) {
        for (int i = off; i + 1 < off + n; i += 2) {
            int v = (short) ((b[i] & 0xFF) | (b[i + 1] << 8));
            if (v > 2 || v < -2) return true;
        }
        return false;
    }

    /**
     * One voice bit handed on: ok false when it couldn't go; up: the room is connected (refused while it isn't: still
     * joining or coming back, not backed up). Only refusals in a row count; each cause is said once.
     */
    String sent(boolean ok, boolean up) {
        if (ok) { drops = 0; away = 0; return null; }
        if (!up) {
            drops = 0;
            if (++away < AWAY || saidAway) return null;
            saidAway = true;
            return "voice not sent for " + AWAY / 50 + " s: the room isn't connected (joining, or coming back after a drop)";
        }
        away = 0;
        if (++drops < DROPS || saidDrops) return null;
        saidDrops = true;
        return DROPS + " voice bits in a row not sent (the connection is backed up)";
    }
}
