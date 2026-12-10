package com.yosemite.arcade;

import java.util.HashSet;
import java.util.Set;

/**
 * Plain Java: whether a friend's camera with no tile yet asks the main thread for one (RoomMedia.tileFor). One ask at a
 * time per camera; and a camera the tiles had no room for (four shown, nobody gives way, RoomMedia.giveWay) asks again
 * only once something changed that could make room: a tile gone, the People setting, who is in the room. Until then its
 * frames are dropped where they arrive. Review 2026-12-08, RM-C14: a fifth camera posted to the main thread on every
 * frame (about 20 a second) for the whole game, each time for nothing. Any thread.
 */
final class TileAsks {

    private final Set<String> asking = new HashSet<>();
    private final Set<String> noRoom = new HashSet<>();
    private int round; // one more with each change

    /** A frame of this camera came and it has no tile: true when the main thread is to be asked now. */
    synchronized boolean ask(String id) {
        return !noRoom.contains(id) && asking.add(id);
    }

    /** It was turned away and nothing has changed since: its frames are dropped without a word. */
    synchronized boolean noRoomFor(String id) { return noRoom.contains(id); }

    /** The round now: the main thread takes it before it decides (answered). */
    synchronized int round() { return round; }

    /**
     * The main thread answered the ask, deciding in round `in`: made (or already there) is a tile; else it is turned
     * away until something changes, unless something changed while it decided.
     */
    synchronized void answered(String id, boolean made, int in) {
        asking.remove(id);
        if (made || in != round) noRoom.remove(id); else noRoom.add(id);
    }

    /** A tile went, the People setting changed, or who is in the room: those turned away may ask once more. */
    synchronized void changed() {
        round++;
        noRoom.clear();
    }
}
