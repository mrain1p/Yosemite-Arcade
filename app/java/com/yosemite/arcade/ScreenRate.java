package com.yosemite.arcade;

/**
 * The refresh rate the game's picture asks of the screen (plain Java; StreamActivity asks it for its surface).
 * The stream is 60 frames a second. A screen that can run faster shows a frame sooner: a decoded frame waits for the
 * next refresh, and a phone's 60 Hz path adds about a refresh more. Measured on a Galaxy Z Fold, home Wi-Fi,
 * 2026-12-23: press to picture 104 / 104 ms at 60 Hz, 90 / 84 ms at 120 Hz.
 * So under Lowest delay a phone or tablet is asked for its fastest rate that is a whole multiple of 60 (120, 240):
 * every frame then stays on screen equally long. A 90 or 144 Hz screen stays at 60 (uneven steps). Smooth keeps 60,
 * its pacing hands over one frame per refresh. A TV keeps 60: a faster rate there is another HDMI mode, not tried.
 */
final class ScreenRate {

    static final float STREAM = 60f;

    private ScreenRate() { }

    /** The rate to ask for, of those the screen offers ({@code offered}; null or empty: 60). */
    static float ask(boolean lowestDelay, boolean tv, float[] offered) {
        float best = STREAM;
        if (!lowestDelay || tv || offered == null) return best;
        for (float r : offered) {
            float times = r / STREAM;
            int whole = Math.round(times);
            if (whole >= 2 && Math.abs(times - whole) < 0.01f && r > best) best = whole * STREAM;
        }
        return best;
    }
}
