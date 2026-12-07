package com.yosemite.arcade;

/**
 * The small native library (app/jni/arcadeaudio.c): AAudio low-latency output fed from a ring buffer.
 * Missing on Android 7 and older (AAudio is Android 8+) or when the build had no NDK: AVAILABLE is
 * false and AudioEngine uses AudioTrack instead.
 */
final class NativeAudio {
    static final boolean AVAILABLE;

    static {
        boolean ok = false;
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            try { System.loadLibrary("arcadeaudio"); ok = true; } catch (Throwable ignored) { }
        }
        AVAILABLE = ok;
    }

    private NativeAudio() { }

    /**
     * Opens and starts the output; 0 when AAudio can't give us a stream. fastOnly: 0 as well unless it is the fast
     * (exclusive) output; nothing is started or heard then.
     */
    static native long open(int rate, int channels, int targetFrames, int highFrames, boolean fastOnly);

    /** Test only (debug mode): a game's first output is the slow one, as when the fast one is taken. */
    static native void debugSlowFirst(boolean on);

    /** Queues interleaved 16-bit samples; returns the frames accepted. */
    static native int write(long h, short[] pcm, int frames);

    /** See arcadeaudio.c for the 12 fields. */
    static native void stats(long h, long[] out);

    static native void setLevels(long h, int targetFrames, int highFrames);

    static native void setGain(long h, int gainQ8);

    /** The server's silence gate closed: the queue running dry now isn't counted as a dropout. */
    static native void setQuiet(long h);

    static native void close(long h);
}
