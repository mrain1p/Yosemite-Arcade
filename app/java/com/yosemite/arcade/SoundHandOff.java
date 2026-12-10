package com.yosemite.arcade;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plain Java: hands a screen sound to a thread of its own, so the main thread never waits on Android's audio.
 * SoundPool.play can block for seconds inside Android (a new AudioTrack while the sound output is switching, as when
 * a game's own sound closes): on 0.27.49 a toast's chime at Save and quit froze the TV until Android closed the app.
 *
 * One sound at a time: while the last one is still being handed to Android, a new one is dropped, never queued (a
 * tick heard seconds late is worse than none, and a blocked output must not pile up work behind it).
 */
final class SoundHandOff {
    private final Executor on;
    private final AtomicBoolean busy = new AtomicBoolean();

    SoundHandOff(Executor on) { this.on = on; }

    /** Runs job on the sound thread; false when it was dropped because the last one hasn't finished. */
    boolean offer(final Runnable job) {
        if (job == null || !busy.compareAndSet(false, true)) return false;
        try {
            on.execute(() -> {
                try {
                    job.run();
                } catch (RuntimeException ignored) { // (a sound that fails is no reason to lose the next one)
                } finally {
                    busy.set(false);
                }
            });
            return true;
        } catch (RuntimeException e) { // (the executor refused it)
            busy.set(false);
            return false;
        }
    }

    /** True while a sound is with the sound thread. */
    boolean busy() { return busy.get(); }
}
