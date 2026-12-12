package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * This phone's player seat in a TV's game, as the controller screen (PadActivity) uses it: either a seat of its own
 * on the stream server ({@link PadSeat}, the TV's https code or a player link) or one of the TV's own phones on its
 * Wi-Fi ({@link PadLan}, the TV's local code). Both tell the screen what happens through {@link PadSeat.Listener}.
 * Presses may come from any thread.
 */
interface PadConn {
    /** Takes the seat and connects. Network: off the main thread. */
    void open();

    /** A button or stick to the game, as this seat's player. */
    void press(boolean button, int i, float v);

    /**
     * Home (v 1 pressed, 0 let go): the TV's game menu opens or closes. False when this seat can't reach the TV's
     * menu (a code without the TV's number): the screen's own menu then.
     */
    boolean home(float v);

    /** Keys and mouse; false when they aren't this phone's (yet). */
    boolean key(String k, boolean down);

    boolean mouse(int dx, int dy);

    boolean mouseButtons(int mask);

    /**
     * Touch on, a console the TV touches with its own mouse (TouchFace.touchKind "mouse"): the finger moved dx, dy and
     * mask 1 is held. The TV moves its ring and touches (StreamParty). False when there is no way to send it.
     */
    boolean touch(int dx, int dy, int mask);

    /**
     * This seat can show the game's picture on this phone (a stream connection of its own: PadSeat; never the TV's
     * Wi-Fi page, which has none).
     */
    default boolean canShow() { return false; }

    /**
     * The TV whose code this was said it touches for this phone (FRAME_SCREEN): it started the game, on a console
     * with a touch screen. Only then is touchAt heard.
     */
    default boolean tvTouches() { return false; }

    /** The game's picture comes to this phone (its frames to `to`) or stops (null). Main thread. */
    default void picture(PadSeat.Picture to) { }

    /** The picture can't go on without a full frame (PadScreen's decoder). Any thread. */
    default void wantKeyframe() { }

    /**
     * A finger on the console's touch screen as this phone shows it (PadScreen): at u, v across that screen (0..1),
     * held or let go. The TV touches there with its own mouse (StreamParty). False when there is no way to send it.
     */
    default boolean touchAt(float u, float v, boolean held) { return false; }

    /** A press for the TV's open menu instead of the game (PadRoute); false when there is no way to send it. */
    boolean padFrame(int kind, int i, float v);

    /** A chat line to everyone in this game. */
    void chat(String text);

    /** True when the seat has the room's voices and cameras (mic and camera work). */
    boolean media();

    /** A room action (mic and camera state); nothing without media(). */
    void action(JSONObject m);

    /** Our own voice or camera frame; false without media(). */
    boolean sendMedia(byte[] frame);

    /** The room that carries sendMedia is connected now (not joining, nor coming back after a drop). */
    default boolean mediaUp() { return true; }

    /** Ask a friend's camera (by media id) for a full picture now; nothing without media(). */
    default void wantKey(String mediaId) { }

    /** The player leaves: the seat is given back. */
    void stop();

    /** Bytes received so far on the seat's connection (Debug mode's per-minute line). */
    long bytesIn();

    /** The game's name ("" while not known), the host's name ("" when not said), the host's device word ("TV"...). */
    String game();

    String host();

    String dev();
}
