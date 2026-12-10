package com.yosemite.arcade;

/**
 * The stats pill's verdict, the network and the sound apart: a TV that re-encodes to surround or isn't in Game mode
 * can put sound far behind on a perfect network, and that is no "Connection poor". Plain logic (unit-tested).
 */
final class StatsVerdict {
    private StatsVerdict() { }

    /**
     * Frames on screen this second of those that came to be shown: every frame that arrived (fpsIn), or with even
     * cadence the game's new frames only (its copies are left out on purpose, VideoDecoder). Not of a fixed 60 or 30:
     * a 30 fps game, a menu or a still picture makes the server send only 30 frames or fewer, all shown, and that
     * was "Connection poor" (Pikmin 2: "30 fps · Connection poor" with every frame shown and sound on time). Under
     * 5 to show (a still picture under even cadence): nothing to judge, 1. A starved network shows in the sound's
     * late packets (same connection) and the server's own "poor".
     */
    static double frameRatio(int shown, int toShow) {
        return toShow < 5 ? 1.0 : shown / (double) toShow;
    }

    /** The stream side, 0 good, 1 uneven, 2 poor: frames on screen of those expected, sound packets that came late. */
    static int netQuality(double frameRatio, long soundGaps) {
        return frameRatio >= 0.92 && soundGaps == 0 ? 0 : frameRatio < 0.75 || soundGaps > 3 ? 2 : 1;
    }

    /** How far sound runs behind the picture (ms, -1 unknown), queue and the device's own output together. */
    static int soundQuality(int soundMs) {
        return soundMs <= 100 ? 0 : soundMs > 150 ? 2 : 1;
    }

    /** The simple pill's word: "Sound delayed" when only the sound is behind. */
    static String verdict(int net, int sound) {
        if (net == 0 && sound > 0) return "Sound delayed";
        return net == 0 ? "Connection good" : net == 1 ? "Connection uneven" : "Connection poor";
    }

    /** The detailed overlay's heading. */
    static String heading(int net, int sound) {
        String h = "Stream " + (net == 0 ? "running well" : net == 1 ? "a little uneven" : "struggling");
        return net == 0 && sound > 0 ? h + ", sound delayed" : h;
    }
}
