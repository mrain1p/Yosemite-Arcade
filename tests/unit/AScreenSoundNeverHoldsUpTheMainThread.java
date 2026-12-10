package com.yosemite.arcade;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * UiSounds through SoundHandOff: a screen sound is handed to a thread of its own and the caller goes on at once. On
 * 0.27.49 the TV froze and Android closed it: a toast's chime at Save and quit sat in SoundPool.play (Android making
 * a new AudioTrack while the game's sound output closed) on the main thread for over five seconds.
 */
public final class AScreenSoundNeverHoldsUpTheMainThread {

    public static void testTheCallerGoesOnWhileTheSoundIsHeldUp() throws Exception {
        ExecutorService one = Work.pool("test-sounds", 1);
        SoundHandOff hand = new SoundHandOff(one);
        final CountDownLatch release = new CountDownLatch(1), started = new CountDownLatch(1);
        long t0 = System.nanoTime();
        T.yes(hand.offer(() -> {
            started.countDown();
            try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        }), "the first sound is taken");
        long tookMs = (System.nanoTime() - t0) / 1_000_000;
        T.yes(tookMs < 500, "the caller is back at once, not after the sound (" + tookMs + " ms)");
        T.yes(started.await(5, TimeUnit.SECONDS), "the sound runs on its own thread");
        release.countDown();
        one.shutdown();
    }

    public static void testASoundAskedForWhileOneIsHeldUpIsDroppedNotQueued() throws Exception {
        ExecutorService one = Work.pool("test-sounds", 1);
        SoundHandOff hand = new SoundHandOff(one);
        final CountDownLatch release = new CountDownLatch(1), started = new CountDownLatch(1);
        final AtomicInteger played = new AtomicInteger();
        hand.offer(() -> {
            started.countDown();
            try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            played.incrementAndGet();
        });
        T.yes(started.await(5, TimeUnit.SECONDS), "the first sound is with the sound thread");
        for (int i = 0; i < 20; i++) T.no(hand.offer(played::incrementAndGet), "a sound while the output is held up is dropped");
        T.yes(hand.busy(), "still busy");
        release.countDown();
        for (int i = 0; i < 200 && hand.busy(); i++) Thread.sleep(5);
        T.no(hand.busy(), "free again once the held sound is done");
        T.eq(1, played.get(), "nothing piled up behind the held sound");
        final CountDownLatch next = new CountDownLatch(1);
        T.yes(hand.offer(next::countDown), "the next sound after it is played");
        T.yes(next.await(5, TimeUnit.SECONDS), "and it runs");
        one.shutdown();
    }

    public static void testASoundThatFailsLetsTheNextOnePlay() throws Exception {
        ExecutorService one = Work.pool("test-sounds", 1);
        SoundHandOff hand = new SoundHandOff(one);
        T.yes(hand.offer(() -> { throw new IllegalStateException("the pool was released"); }), "taken");
        for (int i = 0; i < 200 && hand.busy(); i++) Thread.sleep(5);
        final CountDownLatch next = new CountDownLatch(1);
        T.yes(hand.offer(next::countDown), "a failed sound doesn't leave the hand-off busy");
        T.yes(next.await(5, TimeUnit.SECONDS), "the next one runs");
        one.shutdown();
    }

    public static void testARefusedHandOffIsNotLeftBusy() {
        SoundHandOff hand = new SoundHandOff(r -> { throw new java.util.concurrent.RejectedExecutionException(); });
        T.no(hand.offer(() -> { }), "a refused sound says so");
        T.no(hand.busy(), "and the next one may try");
    }
}
