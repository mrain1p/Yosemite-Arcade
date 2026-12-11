package com.yosemite.arcade;

/**
 * Removing one of your save states on RomM (the game page's "Delete this save state"). Worker thread.
 * RomM answers 409 for a state its own in-browser player keeps in a save line (a sync channel): that one is not
 * touched here (deleting the line is a bigger change, and RomM keeps the line's newest state as a copy anyway).
 */
final class SaveStates {

    static final int GONE = 0, SIGN_IN = 1, HELD = 2, FAILED = 3;

    private SaveStates() { }

    /** GONE (also when RomM no longer has it), SIGN_IN (this sign-in may not), HELD (in a save line), FAILED. */
    static int delete(String base, int id) {
        RommApi.Reply r = RommApi.call("POST", base + "/api/states/delete", "{\"states\":[" + id + "]}", 30_000);
        if (r.ok() || r.code == 404) return GONE; // (not found: an earlier ask did remove it, only its answer was lost)
        if (r.code == 401 || r.code == 403) return SIGN_IN;
        if (r.code == 409) return HELD;
        return FAILED;
    }

    /** For the event log. */
    static String word(int done) {
        return done == GONE ? "gone" : done == SIGN_IN ? "sign-in refused" : done == HELD ? "kept by a save line" : "failed";
    }
}
