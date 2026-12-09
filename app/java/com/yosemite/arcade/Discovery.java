package com.yosemite.arcade;

import android.os.Handler;
import android.os.Looper;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Finds RomM servers on the home network. RomM doesn't announce itself, so
 * this sweeps the TV's own /24 subnet on the ports RomM is commonly published
 * on: a quick TCP check first, and RomM's public heartbeat only where a port is
 * open. Results arrive on the main thread as they're found. The search has one deadline (DEADLINE_MS): a device that
 * answers slowly or never stops answering can't keep it going; it ends with what it found by then.
 */
final class Discovery {

    interface Listener {
        void onFound(Romm.Probe p);
        void onProgress(int percent);
        void onDone(int found, String note);
    }

    /** RomM's own port first, then ports people commonly map it to. */
    static final int[] PORTS = {8080, 80, 7777, 8081, 8082, 8085, 8088, 8090, 8000, 8001, 3000, 5000, 9000, 8888};

    /** The whole search ends by then (a quiet /24 takes about 25 s: 300 ms per silent address, 48 at a time). */
    static final long DEADLINE_MS = 45_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final android.content.Context context;
    private ExecutorService pool;
    private volatile boolean cancelled;
    private Runnable deadline;

    Discovery(android.content.Context c) {
        context = c.getApplicationContext();
    }

    void start(final Listener l) {
        cancel();
        cancelled = false;
        final String me = Lan.address(context);
        if (me == null || !Romm.isLocalHost(me)) {
            main.post(() -> l.onDone(0, (Device.tv(context) ? "The TV" : Device.hereCap(context)) + " doesn't seem to be on a home network."));
            return;
        }
        final String prefix = me.substring(0, me.lastIndexOf('.') + 1);
        pool = Executors.newFixedThreadPool(48);
        final int total = 254 * PORTS.length;
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger found = new AtomicInteger();
        final Set<String> seen = Collections.synchronizedSet(new HashSet<String>());
        final AtomicBoolean ended = new AtomicBoolean();
        final ExecutorService mine = pool;
        // on the main thread: the last check done, or the deadline, whichever comes first; once
        final Runnable finish = new Runnable() {
            @Override public void run() {
                if (cancelled || !ended.compareAndSet(false, true)) return;
                main.removeCallbacks(this);
                mine.shutdownNow(); // what is still being asked is dropped
                l.onDone(found.get(), null);
            }
        };
        deadline = finish;
        main.postDelayed(finish, DEADLINE_MS);
        for (final int port : PORTS) {
            for (int i = 1; i <= 254; i++) {
                final String host = prefix + i;
                pool.execute(() -> {
                    if (!cancelled && !ended.get() && open(host, port)) {
                        String base = "http://" + host + (port == 80 ? "" : ":" + port);
                        Romm.Probe p = Romm.scanProbe(base, 2500);
                        if (p.isRomm && seen.add(p.base)) {
                            main.post(() -> { if (!cancelled && !ended.get()) { found.incrementAndGet(); l.onFound(p); } });
                        }
                    }
                    int d = done.incrementAndGet();
                    if (d % 127 == 0) main.post(() -> { if (!cancelled && !ended.get()) l.onProgress(d * 100 / total); });
                    if (d == total) main.post(finish);
                });
            }
        }
        pool.shutdown();
    }

    void cancel() {
        cancelled = true;
        if (deadline != null) main.removeCallbacks(deadline);
        deadline = null;
        if (pool != null) pool.shutdownNow();
        pool = null;
    }

    private static boolean open(String host, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 300);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
