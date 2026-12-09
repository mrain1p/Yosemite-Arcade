package android.media;

/** Test stand-in: an AudioEngine keeps one for its AudioTrack path (the tests never play through it). */
public final class AudioTimestamp {
    public long framePosition, nanoTime;
}
