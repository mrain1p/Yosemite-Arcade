package com.yosemite.arcade;

/**
 * Whose game the stream screen is in, set once it is known (review 2026-12-08, SM-K3): HOST until a RomM Join or a
 * friend's invite link says otherwise. Rule 10 is its question guest(): only the host sends the messages that steer
 * the shared picture (frame acks, lost frames, the decode pace, the picture size, the absolute mouse); a guest claims,
 * saves and ends nothing on the server.
 */
enum StreamRole {
    /** Your own game: claimed, saved and ended from here. */
    HOST,
    /** Someone's game on this server (RomM's Join). */
    JOINED,
    /** A friend's game from their invite link: no RomM here at all. */
    INVITE,
    /** A friend's watcher link: as INVITE, and no player seat ever comes. */
    INVITE_WATCHING;

    /** In someone else's game (joined, or in by an invite link): sends none of the host-only messages (rule 10). */
    boolean guest() { return this != HOST; }

    /** In by a friend's invite link: their server, not ours. */
    boolean byInvite() { return this == INVITE || this == INVITE_WATCHING; }

    /** A watcher's link: no player seat comes. */
    boolean watchesOnly() { return this == INVITE_WATCHING; }
}
