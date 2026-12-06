package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A console still running one of your own games (the app closed hard, or another of your devices started it):
 * what the player may do about it, and which ends are under way right now. Plain logic, no Android.
 *
 * RomM runs one game per person per console and keeps a game whose heartbeats stopped for about 3 minutes
 * (then it saves and frees the console). Until then a new claim gets 409. Only a game RomM's status route calls
 * yours (it matches the signed-in user, never an admin's reach) is ever offered back or ended: StreamActivity.
 */
final class Lockout {

    private Lockout() { }

    /** The busy screen's choices. */
    static final int GO_BACK = 0, SAVE_QUIT = 1, BACK = 2;

    /**
     * The busy screen's buttons in order; the first is the main one and has the focus.
     * same: the running game is this game. here: this device started it (its note says so); elsewhere, Back comes
     * first, because going back in takes the game away from the other device. party: a party launch never goes
     * back into a running game. otherKnown: for another game, which game it is (to reopen it) is known.
     */
    static int[] choices(boolean same, boolean here, boolean party, boolean otherKnown) {
        List<Integer> l = new ArrayList<>();
        if (!party && (same || otherKnown)) l.add(GO_BACK);
        l.add(SAVE_QUIT);
        if (here) l.add(BACK); else l.add(0, BACK);
        int[] out = new int[l.size()];
        for (int i = 0; i < out.length; i++) out[i] = l.get(i);
        return out;
    }

    /** A choice's words. Never a game's name: names go in the message, where long ones fit. */
    static String label(int choice, boolean same) {
        switch (choice) {
            case GO_BACK: return same ? "Go back in" : "Go back to that game";
            case SAVE_QUIT: return same ? "Save and quit it" : "Save and quit it, then start this one";
            default: return "Back";
        }
    }

    // ---- what RomM's status route says about a game of yours -------------------------------------

    /**
     * MINE: yours, running, its room ready (the one proof to offer it back or end it). STARTING: yours, its room
     * not ready yet. ENDED: RomM says it is over. NO_ANSWER: nothing known (no answer, signed out, the server in
     * trouble, an answer that isn't one): a note about it is kept, and nothing is offered or ended on it.
     */
    static final int MINE = 0, STARTING = 1, ENDED = 2, NO_ANSWER = 3;

    /** code: the status call's HTTP code (0: no answer); status: its "status" (null: none); ready: its host holds a room. */
    static int ownState(int code, String status, boolean ready) {
        if (code == 404) return ENDED; // no game of yours with that claim
        if (code < 200 || code >= 300 || status == null || status.isEmpty()) return NO_ANSWER;
        if (!"active".equals(status)) return ENDED;
        return ready ? MINE : STARTING;
    }

    // ---- ends under way ---------------------------------------------------------------------------
    // A save and quit can take up to half a minute, in the background after the game screen is gone. A screen
    // opened meanwhile must not take that game for one left running (and offer to go back into it): it waits.

    private static final Map<String, String> ending = new HashMap<>(); // claimed_at -> console

    /** An end of that claim starts (before its thread does). */
    static synchronized void ending(String claimedAt, String platform) {
        if (claimedAt != null) ending.put(claimedAt, platform == null ? "" : platform);
    }

    /** That end is over, however it went. */
    static synchronized void ended(String claimedAt) {
        if (claimedAt != null && ending.remove(claimedAt) != null) Lockout.class.notifyAll();
    }

    static synchronized boolean isEnding(String claimedAt) { return claimedAt != null && ending.containsKey(claimedAt); }

    /** Blocks until no end on that console is under way, at most ms. True when one still is. Not on the main thread. */
    static synchronized boolean waitFor(String platform, long ms) {
        long until = System.currentTimeMillis() + ms;
        while (ending.containsValue(platform == null ? "" : platform)) {
            long left = until - System.currentTimeMillis();
            if (left <= 0) return true;
            try { Lockout.class.wait(left); } catch (InterruptedException e) { return true; }
        }
        return false;
    }
}
