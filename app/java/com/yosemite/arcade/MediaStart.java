package com.yosemite.arcade;

/**
 * Whether your mic and camera start on, what a switch of them leaves remembered, and the one notice that they started
 * (plain Java; Store keeps the choice, the screens ask Android).
 *
 * They start off in every new party and every new game, on every device, until the person turns one on there (the
 * owner's rule, 2026-12-23: nobody is heard or seen without having switched it on for this party or this game). What
 * was switched carries only between a party and a game: a party's call and its games keep one state, a game played
 * while in a party too, and a party made or joined from a game (its end card, an invite taken while playing). So a
 * new party forgets it unless a game screen is up (newParty), and a new game forgets it unless a party is on or the
 * screen is the same game started again (newGame). Store.mediaOff is the forgetting. A phone's mic by the TV (a
 * controller that scanned the TV's own code) keeps a choice of its own: an On chosen elsewhere never starts it there.
 * A start that failed is not a choice: nothing is remembered for it.
 */
final class MediaStart {
    private MediaStart() { }

    /** What the person last chose on this device: never, off, on. */
    static final int UNSET = -1, OFF = 0, ON = 1;
    /** remember(): leave what is remembered as it is. */
    static final int KEEP = -2;

    /** Where the notice says to turn them off: the controller's bar, the game menu, your own tile on the party screen. */
    static final int BAR = 0, MENU = 1, TILE = 2;

    /** chosen: what the person last chose for this party or game (UNSET: never). Only a chosen On starts on. */
    static boolean on(int chosen) { return chosen == ON; }

    /** A party made or joined: a new one (forget what was switched) unless a game screen is up, which it follows. */
    static boolean newParty(boolean gameUp) { return !gameUp; }

    /**
     * A game screen opened: a new game (forget what was switched) unless a party is on, whose state it keeps, or it
     * is the same game's screen again (opened or closed to others, tried again, gone back into).
     */
    static boolean newGame(boolean inParty, boolean sameGame) { return !inParty && !sameGame; }

    private static int games; // game screens up now (the game screen, a phone's controller screen)

    /** A game screen came up or went (each once). */
    static synchronized void game(boolean up) { games = Math.max(0, games + (up ? 1 : -1)); }

    /** A game screen is up: a party made now follows that game. */
    static synchronized boolean gameUp() { return games > 0; }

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
