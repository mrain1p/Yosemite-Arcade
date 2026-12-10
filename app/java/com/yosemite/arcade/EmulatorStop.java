package com.yosemite.arcade;

/**
 * Has the game's emulator stopped on the seat? Plain Java, main thread (the stats tick). The seat's broker sees it go
 * ("emulator watch: ... exited while the session was open" in its log) but tells nobody in the game, and RomM goes on
 * calling the game active. What is left on the seat is its empty desktop, which sends nothing: no frame and no sound,
 * while the connection stays up (the server keeps talking, so the socket's 15 s of silence never comes).
 * A running emulator draws its window every frame, so a still picture (a pause, a menu, a loading screen) keeps
 * frames coming: copies of the last one ("frames in 60 · new 0" in the start log), with or without sound.
 * Measured 2026-12-09 (Dolphin aborting on seat 1, Pikmin 2): after the desktop's first frame, 0 frames and 0 sound
 * packets for 115 s, the socket open throughout.
 * So: nothing at all for {@link #PLAYING_MS} once the game's own picture moved or it made a sound, or for
 * {@link #STARTING_MS} when it never did (an emulator can open its window late, over a still desktop). Never for an
 * emulator that draws only when its picture changes (ScummVM: a still scene sends nothing), never away, for a guest
 * (the host's app ends it, and the guests follow), or between connections (a drop is the reconnect path's).
 */
final class EmulatorStop {

    /** Nothing at all for this long, after the game's picture moved or it made a sound: it stopped. */
    static final long PLAYING_MS = 20_000;
    /** Nothing at all for this long since the first picture, when the game never moved: it stopped (or never started). */
    static final long STARTING_MS = 60_000;
    /** New frames in one tick that are the game's own picture moving (the seat's desktop sends copies: new 0). */
    static final int MOVING_NEW = 20;

    private long framesIn = -1, framesNew = -1, soundIn = -1, quietSince;
    private boolean moved, connected, said;

    /** A connection opened (each one): its counters start again, and so does the quiet. */
    void connected(long now) {
        connected = true;
        quietSince = now;
        framesIn = framesNew = soundIn = -1;
    }

    /** The connection dropped: nothing is judged until the next one opens. */
    void dropped() { connected = false; }

    /** The game's own picture moved, or it made a sound, at some point. */
    boolean moved() { return moved; }

    /** How long nothing at all has arrived (ms). */
    long quietMs(long now) { return now - quietSince; }

    /**
     * Each stats tick, with this connection's counters: frames arriving (copies included), new frames, sound packets.
     * watching: this device's own game, its picture up, in front (not away, not ending, no problem page). True once:
     * the emulator stopped.
     */
    boolean tick(long now, long frames, long fresh, long sound, boolean watching, String emulator) {
        if (framesNew >= 0 && fresh - framesNew >= MOVING_NEW || soundIn >= 0 && sound > soundIn) moved = true;
        boolean arrived = frames != framesIn || sound != soundIn;
        framesIn = frames;
        framesNew = fresh;
        soundIn = sound;
        if (arrived || !watching || !connected) {
            quietSince = now;
            return false;
        }
        if (said || !drawsEveryFrame(emulator)) return false;
        if (now - quietSince < (moved ? PLAYING_MS : STARTING_MS)) return false;
        said = true;
        return true;
    }

    /** Whether this emulator draws its window every frame while it runs (a still picture still sends frames). */
    static boolean drawsEveryFrame(String emulator) {
        return !"scummvm".equalsIgnoreCase(emulator == null ? "" : emulator.trim());
    }
}
