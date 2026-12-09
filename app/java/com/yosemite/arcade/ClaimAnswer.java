package com.yosemite.arcade;

/**
 * RomM's answers to a stream start, each read one way (plain Java): the claim itself, a busy console (409), and the
 * status asked while the game's room starts. StreamActivity.claim asks these and shows what they say; the order the
 * answers are told apart in is the order here.
 */
final class ClaimAnswer {
    private ClaimAnswer() { }

    // ---- the claim's answer ----
    /** Claimed: the room starts. */
    static final int CLAIMED = 0;
    /** 409: the console is held (busy decides by whom). */
    static final int BUSY = 1;
    /** 428: a memory card from another game is on the console: keep it or start with a fresh one. */
    static final int MEMORY_CARD = 2;
    /** Refused at RomM's CSRF check (a 403 before the request was looked at). */
    static final int CSRF = 3;
    /** Signed in, but this account (or this sign-in's scopes) may not stream (any other 403). */
    static final int FORBIDDEN = 4;
    /** 401: signed out. */
    static final int SIGNED_OUT = 5;
    /** No answer at all: this device is offline, or the server is. */
    static final int NO_ANSWER = 6;
    /** Any other refusal or server error. */
    static final int FAILED = 7;

    /** The claim's answer: its HTTP code, and whether it was RomM's CSRF refusal (RommApi.Reply.csrf). */
    static int of(int code, boolean csrf) {
        if (code == 409) return BUSY;
        if (code == 428) return MEMORY_CARD;
        if (code == 403 && csrf) return CSRF;
        if (code == 403) return FORBIDDEN;
        if (code == 401) return SIGNED_OUT;
        if (code == 0) return NO_ANSWER;
        if (code < 200 || code >= 300) return FAILED;
        return CLAIMED;
    }

    static int of(RommApi.Reply r) { return of(r.code, r.csrf()); }

    /** "File is not a disc of this ROM": the game's files changed since the disc was picked or remembered. Claim without one. */
    static boolean withoutDisc(int code, int startDisc, String body) {
        return code == 400 && startDisc > 0 && body != null && body.contains("disc");
    }

    /** "This emulator always restores the newest save": a state with its in-game save refused. Claim from the state alone. */
    static boolean withoutSave(int code, boolean withSave, boolean withState) {
        return code == 400 && withSave && withState;
    }

    // ---- a busy console (409) ----
    /** A game of yours, still running: offered back (the busy screen for your own game). */
    static final int OFFER_BACK = 10;
    /** A game of yours being saved and quit right now: not one to offer back. */
    static final int STILL_SAVING = 11;
    /** A game of yours whose room isn't ready yet (or two of your claims at once). */
    static final int STILL_STARTING = 12;
    /** Someone else's game holds every console that runs this one ("No free spot right now"). */
    static final int NO_SPOT = 13;
    /** The 409 names a game: RomM's status of it decides (busyHeldBy). */
    static final int ASK_WHOSE = 14;

    /**
     * A 409 as RomM sent it (its detail's draining, claimed_at and message), before RomM's status is asked.
     * heldEnding: the game it names is one this app is saving and quitting right now (Lockout.isEnding).
     */
    static int busy(boolean draining, String heldAt, String message, boolean heldEnding) {
        if (!draining && !heldAt.isEmpty()) return heldEnding ? STILL_SAVING : ASK_WHOSE;
        if (!draining && message.startsWith("You already have")) return STILL_STARTING; // two of our claims at once
        return NO_SPOT;
    }

    /**
     * The 409's game, by RomM's status (Lockout.MINE, STARTING, ...): only a game the status calls ours is offered
     * back (never another player's, admin or not).
     */
    static int busyHeldBy(int own) {
        return own == Lockout.MINE ? OFFER_BACK : own == Lockout.STARTING ? STILL_STARTING : NO_SPOT;
    }

    // ---- RomM's status while the room starts ----
    /** No answer, a server error or not ready yet: keep waiting. */
    static final int WAIT = 20;
    /** Active with a stream token: connect. */
    static final int READY = 21;
    /** The server stopped it before it started (a termination: an administrator). */
    static final int STOPPED = 22;
    /** RomM gave up on the launch and let the console go ("ended", or a 404: no game of ours with this claim). */
    static final int GAVE_UP = 23;

    /**
     * One status answer while the room starts. answered: a status came (a 2xx); hasToken: its host carries a stream
     * token; terminated: it has a termination.
     */
    static int starting(int code, boolean answered, boolean hasToken, String status, boolean terminated) {
        if (code == 404) return GAVE_UP;
        if (!answered) return WAIT;
        if (hasToken && "active".equals(status)) return READY;
        if (terminated) return STOPPED;
        if ("ended".equals(status)) return GAVE_UP;
        return WAIT;
    }

    /** Beside the "Starting the emulator" step: what RomM says it is doing (its extraction_phase). */
    static String startingNote(String phase) {
        String p = phase == null ? "" : phase.toLowerCase(java.util.Locale.ROOT);
        return p.isEmpty() ? "Usually about 20 seconds"
                : p.contains("pkg") || p.contains("install") ? "Installing the game files…" : "Unpacking the game…";
    }
}
