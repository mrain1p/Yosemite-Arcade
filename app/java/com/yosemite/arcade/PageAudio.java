package com.yosemite.arcade;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Sound of in-browser games (EmulatorJS), played by Arcade TV instead of the web view.
 *
 * A TV's web view plays sound through Android's slow "deep buffer" output: on the Google TV Streamer the
 * page reported its sound 0.74 s behind the picture, with chunks arriving late (crackle). The emulator
 * hands the browser tidy 10 ms chunks of 48 kHz stereo; tv.js taps each one as it's queued, mutes the
 * page, and posts the samples here. They go into the same low-delay output the stream player uses
 * (NativeAudio: AAudio, a small ring that keeps itself near a target).
 *
 * Message (an ArrayBuffer): 'A' 'U', channels, 0, sample rate (uint32 LE), then interleaved 16-bit samples.
 * All calls on the main thread (that's where the web view delivers messages).
 */
final class PageAudio {

    static boolean supported() {
        return NativeAudio.AVAILABLE && androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER);
    }

    private static final int START_MS = 60, MAX_MS = 140; // chunks come in small bursts from the page's thread

    private long out;
    private int rate, channels, targetMs = START_MS;
    private short[] pcm = new short[0];
    private final long[] st = new long[12];
    private long lastUnderruns, lastCheck, chunks;
    private long lastAt, gapMax, gaps30; // how evenly the page hands chunks over (for the event log)

    /** One chunk from the page. Opens the output on the first one (and again if the format changes). False: can't play here. */
    boolean write(byte[] m) {
        if (m == null || m.length < 12 || m[0] != 'A' || m[1] != 'U') return true;
        int ch = m[2] & 0xFF;
        int r = ByteBuffer.wrap(m, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        if (ch < 1 || ch > 2 || r < 8000 || r > 192000) return true;
        if (out == 0 || r != rate || ch != channels) {
            close();
            rate = r; channels = ch; targetMs = START_MS;
            out = NativeAudio.open(rate, channels, rate * targetMs / 1000, rate * (targetMs + 80) / 1000);
            if (out == 0) return false; // no low-delay output on this TV: the page plays its own sound again
            lastUnderruns = 0;
            lastCheck = android.os.SystemClock.uptimeMillis();
        }
        long t = android.os.SystemClock.uptimeMillis();
        if (lastAt != 0) { long g = t - lastAt; if (g > gapMax) gapMax = g; if (g > 30) gaps30++; }
        lastAt = t;
        int samples = (m.length - 8) / 2;

        if (pcm.length < samples) pcm = new short[samples];
        ByteBuffer.wrap(m, 8, samples * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm, 0, samples);
        NativeAudio.write(out, pcm, samples / channels);
        chunks++;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastCheck > 2000) { // a dropout is heard, a little more delay isn't: more cushion when it ran dry
            lastCheck = now;
            NativeAudio.stats(out, st);
            if (st[11] == 1) { close(); return true; } // the output device changed: the next chunk opens a new one
            if (st[1] - lastUnderruns > 1 && targetMs < MAX_MS) {
                targetMs += 10;
                NativeAudio.setLevels(out, rate * targetMs / 1000, rate * (targetMs + 80) / 1000);
            }
            lastUnderruns = st[1];
        }
        return true;
    }

    boolean playing() { return out != 0; }

    /** "sound 62 ms, 3 dropouts" for the event log, or null when nothing played. */
    String summary() {
        if (out == 0 || chunks == 0) return null;
        NativeAudio.stats(out, st);
        long queueMs = st[0] * 1000 / Math.max(1, rate), outMs = st[3] < 0 ? 0 : st[3] / 1000;
        return "sound " + (queueMs + outMs) + " ms behind (cushion " + targetMs + " ms), " + st[1] + " dropouts, "
                + chunks + " chunks, " + gaps30 + " late (worst " + gapMax + " ms), " + rate + " Hz";
    }

    void close() {
        long h = out;
        out = 0;
        chunks = 0; lastAt = 0; gaps30 = 0; gapMax = 0;
        if (h != 0) NativeAudio.close(h);
    }
}
