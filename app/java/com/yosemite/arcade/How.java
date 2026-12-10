package com.yosemite.arcade;

/**
 * How a game (its console) plays here: one decision (Library.how) and its words, one table. Each column is a place
 * that says it its own way on purpose: a cover's line is short and leaves "can't" to the cover's veil, a console's
 * tile says "can't" itself, a line or a strip says where from, the hold-OK menu has a button. Plain Java (tests):
 * the caller passes "this TV" / "this phone" (Device.here) and the server "in a sentence" (Store.Server.inSentence).
 */
enum How {
    /** The server streams it: Yosemite Arcade's own stream player. */
    STREAMED,
    /** RomM's in-browser player runs it on this device. */
    HERE,
    /** Neither, and the server's stream list has been read. */
    NOWHERE,
    /** Neither as far as is known, but the server's stream list isn't read yet: nothing is called unplayable. */
    UNKNOWN;

    /** The one rule: streamed first, then this device's own player; "can't" only once the stream list is known. */
    static How of(boolean streamed, boolean worksHere, boolean streamsKnown) {
        if (streamed) return STREAMED;
        if (worksHere) return HERE;
        return streamsKnown ? NOWHERE : UNKNOWN;
    }

    /** Play starts it (streamed or here). */
    boolean plays() { return this == STREAMED || this == HERE; }

    /** "🇺🇸 EN · Streamed" under a cover: "Streamed", "On this TV", else nothing (the cover's veil says "can't"). */
    String cover(String here) {
        switch (this) {
            case STREAMED: return "Streamed";
            case HERE: return "On " + here;
            default: return "";
        }
    }

    /** A console's tile and pill: the cover's words, and "Can't play here yet" once that is known. */
    String tag(String here) {
        return this == NOWHERE ? "Can't play here yet" : cover(here);
    }

    /**
     * A console's strip in two parts, bold first ({"Streams", "from your server with Dolphin"}, {"Plays", "on this
     * TV"}, {"Can't play", "here yet"}); null when not known. emu: the stream's emulator, "" none.
     */
    String[] parts(String here, String server, String emu) {
        switch (this) {
            case STREAMED: return new String[]{"Streams", "from " + server + (emu == null || emu.isEmpty() ? "" : " with " + emu)};
            case HERE: return new String[]{"Plays", "on " + here};
            case NOWHERE: return new String[]{"Can't play", "here yet"};
            default: return null;
        }
    }

    /**
     * Said after "can't play" when the server streams no console at all: that's set up on the server, not in this app.
     * Points at RomM's own documentation, the one place that explains its streaming.
     */
    static String noStreamsHint(String server) {
        return " " + Character.toUpperCase(server.charAt(0)) + server.substring(1)
                + " doesn't stream any consoles yet. Streaming is set up on the server, with RomM's game streaming"
                + " (docs.romm.app); then the bigger consoles play here too.";
    }

    /** The same as one line ("Streams from your server with Dolphin", "Plays on this TV"); null when not known. */
    String line(String here, String server, String emu) {
        String[] p = parts(here, server, emu);
        return p == null ? null : p[0] + " " + p[1];
    }

    /** The hold-OK menu's play button: "Play", "Play on this TV", null when nothing here plays it. */
    String action(String here) {
        switch (this) {
            case STREAMED: return "Play";
            case HERE: return "Play on " + here;
            default: return null;
        }
    }
}
