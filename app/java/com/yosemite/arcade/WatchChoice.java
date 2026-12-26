package com.yosemite.arcade;

/**
 * This device's choice to watch a game or to play in it. Watching is for the whole device: its controllers and the
 * finger controller send nothing to the game and it holds no player seat (StreamInput.sitOut), until someone here
 * takes a seat again. One game screen holds one of these.
 *
 * The choice sticks within a party: made in one of the party's games, the party's next game starts the same way
 * (the host's pick doesn't put a watcher back on a seat). Outside a party every game starts as a player, unless it
 * was joined with "Watch".
 */
final class WatchChoice {

    /** The party the last choice to watch was made in ("": none). A new party, or none, starts as a player. */
    private static volatile String watchedParty = "";

    private boolean watching, chosen;

    /** How a game starts: asked to watch (the join choice), or the party this game belongs to was being watched. */
    WatchChoice(boolean askedToWatch, String party) {
        boolean kept = party != null && !party.isEmpty() && party.equals(watchedParty);
        watching = askedToWatch || kept;
        chosen = watching;
        if (askedToWatch) remember(party);
    }

    /** This device watches now. */
    boolean watching() { return watching; }

    /** A choice was made in this game (watch, or back to playing): the host is told which on every room connect. */
    boolean chosen() { return chosen; }

    /** Watch or play from now on. party: the party this game belongs to (null or "": none). False: nothing changed. */
    boolean set(boolean watch, String party) {
        if (watching == watch) return false;
        watching = watch;
        chosen = true;
        if (watch) remember(party);
        else if (party != null && party.equals(watchedParty)) watchedParty = "";
        return true;
    }

    /** The kind this device says to the host's room: RoomLink.WATCHES or RoomLink.PLAYS. */
    int kind() { return watching ? RoomLink.WATCHES : RoomLink.PLAYS; }

    private static void remember(String party) { watchedParty = party == null ? "" : party; }

    /** Nothing kept (tests). */
    static void forget() { watchedParty = ""; }
}
