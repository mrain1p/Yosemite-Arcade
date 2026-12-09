package com.yosemite.arcade;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * How many games a console has, the way the library shows them: one per game, versions and disks counted once
 * (RomM's own platform list only gives its number of files: 616 files are 592 games on GameCube). RomM answers
 * that per console (~1 s each), so the numbers are kept on the TV and asked again when the console's file count
 * changes or after a day. Until a console's number is known, its file count stands in.
 */
final class GameCounts {
    private GameCounts() { }

    private static final long FRESH_MS = 24L * 60 * 60 * 1000;
    /** An answer this new is the answer: a page opened just after the library's round (or the other way) asks nothing. */
    private static final long AGAIN_MS = 30_000;
    private static final Executor ASK = Work.lane("arcade-counts", Work.SLOW, 2); // the library's round, two at a time
    private static final Executor FIRST = Work.SOON;                             // a console's page: never behind the round
    private static final OneAsk<String> ONCE = new OneAsk<>((what, t) ->          // one question per console at a time
            Auth.note(DebugLog.ERROR, "Game counts: " + what + " failed: " + t));
    private static final Object LOCK = new Object();
    /** The round running per server, with who wants its numbers (guarded by LOCK). */
    private static final Map<String, List<Changed>> rounds = new HashMap<>();

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(Prefs.GAME_COUNTS, Context.MODE_PRIVATE);
    }

    private static String key(String serverId, int platformId) { return serverId + ":" + platformId; }

    /** The kept number of games, or -1 when it isn't known for this many files. */
    static int known(Context c, String serverId, int platformId, int files) {
        long[] v = read(c, serverId, platformId);
        return v != null && v[0] == files && v[1] > 0 ? (int) v[1] : -1;
    }

    /** Asked within the day for this many files. A kept 0 (RomM counts no games there) is fresh too: not asked each time. */
    private static boolean fresh(Context c, String serverId, int platformId, int files) {
        long[] v = read(c, serverId, platformId);
        return v != null && v[0] == files && v[1] >= 0 && System.currentTimeMillis() - v[2] < FRESH_MS;
    }

    private static long[] read(Context c, String serverId, int platformId) {
        String s = prefs(c).getString(key(serverId, platformId), null);
        if (s == null) return null;
        String[] p = s.split(",");
        if (p.length != 3) return null;
        try { return new long[]{Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2])}; }
        catch (NumberFormatException e) { return null; }
    }

    /** Blocking: RomM's grouped total for one console (kept, 0 too), or -1. */
    static int ask(Context c, String serverId, String base, int platformId, int files) {
        JSONObject o = Library.json(base + "/api/roms?platform_ids=" + platformId + "&limit=1&" + Library.GROUPED);
        int n = o == null ? -1 : o.optInt("total", -1);
        if (n >= 0) prefs(c).edit().putString(key(serverId, platformId), files + "," + n + "," + System.currentTimeMillis()).apply();
        return n;
    }

    interface Got { void got(int games); }

    /**
     * ask(), unless the same console is on its way already (then `got` has that answer when it lands) or was answered
     * within AGAIN_MS (then that one). `got` gets -1 when RomM didn't answer.
     */
    private static void askOnce(final Context c, final String serverId, final String base, final int platformId, final int files,
                                final Got got) {
        long[] v = read(c, serverId, platformId);
        if (v != null && v[0] == files && v[1] >= 0 && System.currentTimeMillis() - v[2] < AGAIN_MS) { got.got((int) v[1]); return; }
        ONCE.ask(key(serverId, platformId), () -> ask(c, serverId, base, platformId, files), got::got);
    }

    /**
     * A console's page's own number, on the side (its own threads, not behind the library's round of every console),
     * so the page's other loading never waits on it; `got` runs there. Asked while the round is asking the same
     * console: the round's answer, once.
     */
    static void askAside(final Context c, final String serverId, final String base, final int platformId, final int files,
                         final Got got) {
        FIRST.execute(() -> askOnce(c, serverId, base, platformId, files, n -> { if (n > 0) got.got(n); }));
    }

    interface Changed { void got(Map<Integer, Integer> games); }

    /** New numbers are handed over in batches this far apart at most: each hand-over redraws the library. */
    private static final long BATCH_MS = 300;

    /**
     * The library's consoles with their kept numbers in place of file counts (k.count must hold the file count when
     * called). The ones not known (or a day old) are asked for on the side; `changed` runs on the main thread as
     * numbers arrive, possibly several times, each time with the new ones only (platform id -> games). Every number
     * is kept before it is handed over, so known() has it from then on. Called while this server's round is still
     * out (the screen was made again: a turn, a new theme), `changed` gets the rest of that round's numbers too;
     * the ones it already has are kept, and known() gave them.
     */
    static void fill(final Context c, final String serverId, final String base, List<LibraryActivity.Console> consoles,
                     final Changed changed) {
        final Map<Integer, Integer> todo = new HashMap<>();
        for (LibraryActivity.Console k : consoles) {
            int f = k.count;
            int n = known(c, serverId, k.id, f);
            if (!fresh(c, serverId, k.id, f)) todo.put(k.id, f);
            if (n > 0) k.count = n;
        }
        if (todo.isEmpty() || changed == null) return;
        final List<Changed> told;
        synchronized (LOCK) {
            List<Changed> running = rounds.get(serverId);
            if (running != null) { running.add(changed); return; } // one round per server at a time: its numbers come here too
            told = new java.util.concurrent.CopyOnWriteArrayList<>();
            told.add(changed);
            rounds.put(serverId, told);
        }
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final Map<Integer, Integer> pending = new HashMap<>(); // asked, not handed over yet (guarded by itself)
        final boolean[] queued = {false};                      // a hand-over is waiting on the main thread
        final Runnable handOver = () -> {
            Map<Integer, Integer> batch;
            synchronized (pending) {
                queued[0] = false;
                if (pending.isEmpty()) return;
                batch = new HashMap<>(pending);
                pending.clear();
            }
            for (Changed ch : told) ch.got(new HashMap<>(batch));
        };
        final java.util.concurrent.atomic.AtomicInteger left = new java.util.concurrent.atomic.AtomicInteger(todo.size());
        for (final Map.Entry<Integer, Integer> e : todo.entrySet()) {
            // a console's page that asked first (askAside) answers this one too: RomM is asked once
            ASK.execute(() -> askOnce(c, serverId, base, e.getKey(), e.getValue(), n -> {
                boolean last = left.decrementAndGet() == 0;
                if (last) synchronized (LOCK) { if (rounds.get(serverId) == told) rounds.remove(serverId); }
                synchronized (pending) {
                    if (n > 0) pending.put(e.getKey(), n);
                    if (last) { if (!pending.isEmpty()) main.post(handOver); } // the rest at once
                    else if (n > 0 && !queued[0]) { queued[0] = true; main.postDelayed(handOver, BATCH_MS); }
                }
            }));
        }
    }
}
