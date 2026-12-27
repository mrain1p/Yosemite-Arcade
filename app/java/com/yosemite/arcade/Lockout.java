package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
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
    static int ownState(int code, String status, boolean ready) { return ownState(code, status, ready, true); }

    /**
     * romms404: a 404 that is RomM's own (its error names a "detail"). Any other 404 (a proxy that doesn't know the
     * path, another program at that address) says nothing about the game: it was read as "over", which dropped the
     * note of a game that still ran (review 2026-12-26, 11).
     */
    static int ownState(int code, String status, boolean ready, boolean romms404) {
        if (code == 404) return romms404 ? ENDED : NO_ANSWER; // RomM's: no game of yours with that claim
        if (code < 200 || code >= 300 || status == null || status.isEmpty()) return NO_ANSWER;
        if (!"active".equals(status)) return ENDED;
        return ready ? MINE : STARTING;
    }

    /**
     * A word from another of my devices about the game on this screen ("game-moved": I went back into it there;
     * "game-ended": I saved and quit it there) is heeded only by the screen that holds that very claim as its own
     * game (guest: joined or in by a friend's invite, never), and only from my own name.
     */
    static boolean aboutMyGame(boolean guest, String myClaim, String theirClaim, String from, String me) {
        return !guest && myClaim != null && !myClaim.isEmpty() && myClaim.equals(theirClaim)
                && from != null && me != null && !me.isEmpty() && from.equalsIgnoreCase(me);
    }

    /**
     * "game-ended" about this screen's own game (aboutMyGame) is heeded unless this screen is ending the game itself.
     * A screen that found the game over first (a heartbeat's 404 or a drop, RomM's status calling it over: serverEnded),
     * even with its "Session ended" up already (ending), still hears it and says what really happened.
     */
    static boolean heedEnded(boolean ending, boolean foundOver) { return !ending || foundOver; }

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

    /** A game of this device is still being ended (saved, then released): who or where the device is must not change under it. */
    static synchronized boolean anyEnding() { return !ending.isEmpty(); }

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

    // ---- ends just over ---------------------------------------------------------------------------
    // RomM answers a save and quit (or a release) before its stream seat has quite let the game go. A claim on that
    // console a moment later can still find it there: a 409 that says the seat is draining, or one that still counts
    // the game just ended as yours. The ends this run made, so a new claim can tell that from a console in use.

    /** An end RomM answered: which claim, on which console, the game's name, when (the caller's clock, ms). */
    static final class Over {
        final String claimedAt, platform, name;
        final long at;
        Over(String claimedAt, String platform, String name, long at) {
            this.claimedAt = claimedAt; this.platform = platform; this.name = name; this.at = at;
        }
    }

    /** How long an end is kept: the longest anything looks back. */
    static final long KEPT_MS = 60_000;

    private static final Map<String, Over> over = new HashMap<>(); // claimed_at -> its end

    /** RomM answered the end of that claim (saved and quit, or released): the console is letting it go. */
    static synchronized void over(String claimedAt, String platform, String name, long now) {
        if (claimedAt == null || claimedAt.isEmpty()) return;
        for (Iterator<Over> i = over.values().iterator(); i.hasNext(); ) if (now - i.next().at > KEPT_MS) i.remove();
        over.put(claimedAt, new Over(claimedAt, platform == null ? "" : platform, name == null ? "" : name, now));
    }

    /** An end on that console is under way, or RomM answered one within ms: its new save state may not be listed yet. */
    static synchronized boolean justEnded(String platform, long now, long ms) {
        String p = platform == null ? "" : platform, claim = ALIAS.get(p);
        return ending.containsValue(p) || recent(p, now, ms) != null
                || claim != null && (ending.containsValue(claim) || recent(claim, now, ms) != null);
    }

    /**
     * A game's console (its platform_slug, what a game page knows) whose claim RomM filed under another name (the
     * stream config's, StreamSession.claim): ends are filed under the claim's, so justEnded looks there too. Review
     * S23: "Resume right after Save and quit" would otherwise not wait for the new state on such a console.
     */
    private static final Map<String, String> ALIAS = new HashMap<>();
    static synchronized void alias(String gameSlug, String claimPlatform) {
        if (gameSlug == null || gameSlug.isEmpty() || claimPlatform == null || claimPlatform.isEmpty() || gameSlug.equals(claimPlatform)) return;
        ALIAS.put(gameSlug, claimPlatform);
    }

    /** The newest end this run made on that console within ms before now, or null. */
    static synchronized Over recent(String platform, long now, long ms) {
        String p = platform == null ? "" : platform;
        Over best = null;
        for (Over o : over.values()) {
            if (o.platform.equals(p) && now - o.at <= ms && (best == null || o.at > best.at)) best = o;
        }
        return best;
    }

    /** How long after an end on that console a launch RomM aborts is put down to that end: tried once more. */
    static final long ABORT_AFTER_END_MS = 60_000;

    /**
     * RomM gave up on a launch before the game ran (status "ended" or a 404) while lastEnd, this run's newest end on
     * that console, was at most ABORT_AFTER_END_MS old (recent()): the seat was likely still closing that game, so
     * the game is claimed once more (never twice: tried), unless its file is missing from the library.
     */
    static boolean claimOnceMore(boolean tried, Over lastEnd, boolean missing) {
        return !tried && lastEnd != null && !missing;
    }

    /** This run ended that claim within ms before now. */
    static synchronized boolean endedRecently(String claimedAt, long now, long ms) {
        Over o = claimedAt == null ? null : over.get(claimedAt);
        return o != null && now - o.at <= ms;
    }

    /**
     * A 409 at the claim that only says the console is still letting a game go, so the claim waits and is made
     * again instead of calling the console in use. draining: RomM says the seat is still shutting its last game
     * down. heldAt: the claim the 409 names (empty: none). own: what RomM's status says of that claim as your game
     * (NO_ANSWER when not asked). ours: the 409 says it is a game of yours ("You already have a session"); someone
     * else's claim is never yours to the status route, so its ENDED says nothing. justEnded: this run ended that
     * very claim a moment ago (RomM answered the end), whatever the status still says.
     */
    static boolean transitional(boolean draining, String heldAt, int own, boolean ours, boolean justEnded) {
        if (draining) return true;
        if (heldAt == null || heldAt.isEmpty()) return false;
        if (justEnded) return true;
        return ours && own == ENDED;
    }
}
