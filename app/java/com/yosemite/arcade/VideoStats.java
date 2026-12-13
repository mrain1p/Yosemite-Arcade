package com.yosemite.arcade;

/**
 * The stream picture's counters (plain Java): written by the picture's threads (VideoPipe on the network thread,
 * VideoDecoder's feed and output threads, FrameShow at each refresh), read by the screen for the stats, the end line
 * and the picture watch. A VideoPipe is one, so the screen reads them off the pipe.
 */
class VideoStats {
    /** Frames that arrived, their bytes, and the keyframes among them. Network thread. */
    volatile long framesIn, bytesIn, keyframes;
    /** Frames let go (the gate or a loss), and frames built on an older frame than the last (normal). Network thread. */
    volatile long framesLost, olderRefs;
    /** Of the lost: let go by the gate; keyframes that flushed a decoder behind. Network thread. */
    volatile long gateDrops, flushes;
    /** Seconds the server was asked for fewer frames, and the lowest pace asked (0: never). Picture thread. */
    volatile long pacedSeconds;
    volatile int lowestPace;
    /**
     * A 30 fps game streamed at 30 (GamePace): seconds the seat did, checks for 60 made, checks that found it, and
     * whether the seat kept 60 when asked. Picture thread.
     */
    volatile long gamePacedSeconds;
    volatile int gamePaceChecks, gamePaceBackTo60;
    volatile boolean gamePaceRefused;
    /** Frames that waited for a decoder input buffer. Feed thread. */
    volatile long inputWaits;
    /** Time from the decoder's input to its output, in microseconds. Output thread. */
    volatile long decodeUsSum, decodeCount, decodeUsMax;
    /** Handed to the screen; dropped decoded (a newer one came first); a 30 fps game's copies left out. */
    volatile long framesReleased, framesDropped, repeatsSkipped;
    /** Lowest delay: frames held a refresh (two came for one), and of those the ones Android reported shown. */
    volatile long framesHeld, heldShown;
    /** What Android reports as really rendered (OnFrameRenderedListener). */
    volatile long framesShown;
}
