package com.yosemite.arcade;

/**
 * The game's own frame rate, told from the stream's frame sizes alone (plain Java; VideoPipe's network thread counts
 * every frame here). The server always streams 60; a 30 fps game sends every frame twice. Two ways to see it, each
 * only after two seconds agree: the copies are tiny (nothing changed), or, on a constant-bitrate encoder that still
 * spends bits on a copy (it sharpens the same picture), a steady small/big/small/big rhythm a 60 fps game doesn't
 * have. A still screen (a menu, a pause: under 24 new pictures a second) votes for neither.
 * In Auto under Smooth, a 30 fps game whose copies are tiny has them left out, so each game frame stays exactly two
 * refreshes.
 * While the seat streams 30 for us ({@link #held}, GamePace) the votes keep what they said; each window of 60 frames
 * is still counted by kind (still, tiny-copy 30, costly-copy 30, 60), and GamePace reads those counts' changes.
 */
final class FrameRate {

    /** Frames that carry a picture change (not a tiny copy). */
    volatile long framesNew;
    /** The seat streams 30 for us (VideoPipe, under its pace lock): no votes, game30 and copiesTiny30 keep their values. */
    volatile boolean held;
    /**
     * Windows of 60 frames by kind since the stream began: a still screen; 30 new pictures (tiny copies); every frame
     * new with sizes alternating (a 30 fps game whose copies cost bits); every frame new, no rhythm (60). Network thread.
     */
    volatile long stillWindows, tiny30Windows, costly30Windows, sixtyWindows;
    /** While held: a small frame between two big ones (the capture caught one game frame twice). Network thread. */
    volatile long twiceAt30;
    private volatile boolean game30, copiesTiny30;
    private double bigAvg = 20_000;
    private int winFrames, winNew, votes30, votes60, winAlt, altVotes30, altVotes60, prevLen, prevLen2;

    /** The game runs at about 30 fps (either way of telling). */
    boolean game30() { return game30; }

    /** ... and its copies are tiny, so they can be left out (even pacing). */
    boolean copiesTiny30() { return copiesTiny30; }

    /** One frame of this many bytes: is it a copy of the last one (tiny)? Also votes on the game's rate. One thread. */
    boolean count(int len) {
        boolean repeat = len < 1500 && len < bigAvg / 8;
        if (!repeat) { framesNew++; winNew++; bigAvg += (len - bigAvg) * 0.02; }
        // A constant-bitrate encoder still spends bits on a copy (it sharpens the same picture), so copies
        // aren't tiny there; but a 30 fps game then gives a steady small/big/small/big rhythm a 60 fps game doesn't.
        if (prevLen2 > 0 && ((prevLen < prevLen2) != (len < prevLen))
                && Math.min(len, prevLen) < 0.85 * Math.max(len, prevLen)) winAlt++;
        if (held && prevLen2 > 0 && prevLen < 0.7 * prevLen2 && prevLen < 0.7 * len) twiceAt30++;
        prevLen2 = prevLen; prevLen = len;
        if (++winFrames >= 60) { // about a second (two at a capture of 30)
            if (winNew < 24) stillWindows++;
            else if (winNew <= 36) tiny30Windows++;
            else if (winNew > 45 && winAlt >= 48) costly30Windows++;
            else if (winNew > 45 && winAlt <= 30) sixtyWindows++;
            if (!held) {
                if (winNew >= 24 && winNew <= 36) { votes30++; votes60 = 0; }
                else if (winNew > 45) { votes60++; votes30 = 0; }
                // fewer than 24: a still screen (menu, pause): no vote
                if (votes30 >= 2) copiesTiny30 = true;
                if (votes60 >= 2) copiesTiny30 = false;
                if (winNew >= 24) { // not a still screen
                    if (winAlt >= 48) { altVotes30++; altVotes60 = 0; }
                    else if (winAlt <= 30) { altVotes60++; altVotes30 = 0; }
                }
                boolean alt30 = altVotes30 >= 2 ? true : altVotes60 >= 2 ? false : game30 && !copiesTiny30;
                game30 = copiesTiny30 || alt30;
            }
            winFrames = 0; winNew = 0; winAlt = 0;
        }
        return repeat;
    }
}
