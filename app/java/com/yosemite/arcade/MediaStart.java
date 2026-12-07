package com.yosemite.arcade;

/**
 * Whether your mic and camera start on, what a switch of them leaves remembered, and the one notice that they started
 * (plain Java; Store keeps the choice, the screens ask Android).
 *
 * A TV starts them off until someone turns them on: its mic would carry the game's sound from its own speakers. A phone
 * or tablet starts them on until the person turns one off, and what they last chose wins next time, in games and
 * parties alike, so a party's call and its games keep one state. A phone's mic by the TV (a controller that scanned the
 * TV's own code) stays off until chosen: it would carry the TV's sound to the others. A start that failed is not a
 * choice: nothing is remembered for it.
 */
final class MediaStart {
    private MediaStart() { }

    /** What the person last chose on this device: never, off, on. */
    static final int UNSET = -1, OFF = 0, ON = 1;
    /** remember(): leave what is remembered as it is. */
    static final int KEEP = -2;

    /** Where the notice says to turn them off: the controller's bar, the game menu, your own tile on the party screen. */
    static final int BAR = 0, MENU = 1, TILE = 2;

    /** chosen: what the person last chose here (UNSET: never); hand: a phone or tablet; echoes: a mic by the TV. */
    static boolean on(int chosen, boolean hand, boolean echoes) {
        if (chosen != UNSET) return chosen == ON;
        return hand && !echoes;
    }

    /**
     * What an earlier version kept (its sendMic / sendCam switch, written only when the person switched it or it
     * failed to start) as a choice: kept: it was written at all; on: what it says. Never written: never chosen.
     */
    static int earlier(boolean kept, boolean on) {
        if (!kept) return UNSET;
        return on ? ON : OFF;
    }

    /** Android's question comes as a game or party starts: never chosen, on by default here, and not allowed yet. */
    static boolean ask(int chosen, boolean hand, boolean echoes, boolean allowed) {
        return !allowed && chosen == UNSET && on(chosen, hand, echoes);
    }

    /**
     * What a switch leaves remembered: on as asked, ok: it really started. A TV keeps what it always kept (on only when
     * it started); a phone keeps the person's choice, and nothing for a start that failed (KEEP).
     */
    static int remember(boolean hand, boolean on, boolean ok) {
        if (!hand) return on && ok ? ON : OFF;
        if (on && !ok) return KEEP;
        return on ? ON : OFF;
    }

    /**
     * In a game on a phone or tablet: where the notice sends you, by what will be on screen, not by what is there at
     * the moment it is said (the room often opens before the game runs, so before the controller is up). The touch
     * controller, with Mic and Camera in its bar, comes up by itself once the game runs unless a real controller is
     * here; after that it is there while shown. started: the touch controller started; shown: it is shown now;
     * controller: a real controller is here.
     */
    static int where(boolean started, boolean shown, boolean controller) {
        return (started ? shown : !controller) ? BAR : MENU;
    }

    /** The notice once they started on (where: BAR, MENU or TILE); null when neither is on. */
    static String notice(boolean mic, boolean cam, int where) {
        if (!mic && !cam) return null;
        String what = mic && cam ? "Your mic and camera are on" : mic ? "Your mic is on" : "Your camera is on";
        String them = mic && cam ? "them" : "it";
        switch (where) {
            case BAR: return what + ": tap " + (mic && cam ? "Mic or Camera" : mic ? "Mic" : "Camera") + " to turn " + them + " off";
            case TILE: return what + ": tap your tile to turn " + them + " off";
            default: return what + ": the game menu's Party tab turns " + them + " off";
        }
    }

    private static final java.util.Set<String> NOTICED = new java.util.HashSet<>();

    /**
     * True the first time for this key: one notice a game ("game:..."), and one for a whole party, its games
     * included ("party:<id>"), not one on every screen.
     */
    static synchronized boolean first(String key) {
        return key != null && NOTICED.add(key);
    }
}
