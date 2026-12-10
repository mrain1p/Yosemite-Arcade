package com.yosemite.arcade;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Where background work runs: a few shared pools, each with a cap on its threads, named so a stack dump says whose
 * thread it is, and with threads that end after IDLE_S idle seconds (a TV doesn't keep a dozen sleeping threads).
 * Work past the cap waits its turn on that pool. Which job goes where:
 *
 *   NET   RomM's requests, the default for anything that asks the server.
 *   FEED  Home's side queries, run side by side; the one waiting for them runs on NET, so they are never on NET.
 *   PICS  covers and pictures, fetched and decoded.
 *   SOON  what a press or a page's first look asks: never waits behind NET's or SLOW's queue (a random pick, a
 *         console's own count, the Settings screens' checks, the player's changes in order).
 *   SLOW  what may take minutes: RomM's slow game rows and the one waiting for them, probes, slow lookups, counting.
 *   DISK  the app's own files.
 *
 * A job that must keep its order (or must not run beside its own kind) goes through a lane on one of them
 * ({@link #lane}): one at a time, in the order given, on whichever of the pool's threads is free.
 *
 * Not here, on purpose: the stream's real-time threads (video, sound, the camera, frame acks, the websocket readers
 * and writers), a game's session thread, the hangout's thread, the room media's decoders, a phone's key presses
 * (Phones: input, its own thread), the LAN server's sender, the event log's writer (DebugLog: delayed, low priority,
 * also written from a crash), the LAN search's own pool (Discovery, shut down with it), a manual's page drawer (one
 * per screen, shut down with it), the screen sounds' thread of one (UiSounds: Android may hold a sound for seconds,
 * and a sound waits for nothing else), and one-shot threads that wait on the main thread or outlive a screen.
 */
final class Work {
    private Work() { }

    /** An idle pool thread ends after this long. */
    static final int IDLE_S = 30;

    static final ExecutorService NET = pool("arcade-net", 3);
    static final ExecutorService FEED = pool("arcade-feed", 4);
    static final ExecutorService PICS = pool("arcade-pics", 4);
    static final ExecutorService SOON = pool("arcade-soon", 6);
    static final ExecutorService SLOW = pool("arcade-slow", 12); // (roomy: a slow RomM can hold several library loads' rows for minutes)
    static final ExecutorService DISK = pool("arcade-disk", 2);

    /** A pool of at most most threads named name-1, name-2, ...; the work past that waits in order. */
    static ExecutorService pool(final String name, int most) {
        final AtomicInteger n = new AtomicInteger();
        ThreadPoolExecutor p = new ThreadPoolExecutor(most, most, IDLE_S, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(), r -> {
            Thread t = new Thread(r, name + "-" + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY);
            return t;
        });
        p.allowCoreThreadTimeOut(true);
        return p;
    }

    /** A lane of one on a pool: its jobs run one at a time, in the order given. */
    static Executor lane(String name, Executor on) { return new Lane(name, on, 1); }

    /** A lane of width on a pool: at most width of its jobs at once, started in the order given. */
    static Executor lane(String name, Executor on, int width) { return new Lane(name, on, width); }

    /**
     * Jobs that take their turn on a shared pool. While one runs, its thread carries the lane's name. A job that
     * throws still lets the next one start (and the throw goes on to the pool's thread, as it did on a thread of
     * its own).
     */
    static final class Lane implements Executor {
        private final String name;
        private final Executor on;
        private final int width;
        private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();
        private int running;

        Lane(String name, Executor on, int width) {
            this.name = name;
            this.on = on;
            this.width = Math.max(1, width);
        }

        @Override public void execute(Runnable job) {
            if (job == null) throw new NullPointerException();
            synchronized (this) {
                if (running >= width) { waiting.add(job); return; }
                running++;
            }
            start(job);
        }

        private void start(final Runnable job) {
            try {
                on.execute(() -> run(job));
            } catch (RuntimeException e) { // (the pool refused it: shut down)
                synchronized (this) { running--; }
                throw e;
            }
        }

        private void run(Runnable job) {
            Thread t = Thread.currentThread();
            String was = t.getName();
            t.setName(name);
            try {
                job.run();
            } finally {
                t.setName(was);
                Runnable next;
                synchronized (this) {
                    next = waiting.poll();
                    if (next == null) running--;
                }
                if (next != null) start(next);
            }
        }
    }
}
