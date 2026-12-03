package com.yosemite.arcade;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * How many games a console has, the way the library shows them: one per game, versions and disks counted once
 * (RomM's own platform list only gives its number of files: 616 files are 592 games on GameCube). RomM answers
 * that per console (~1 s each), so the numbers are kept on the TV and asked again when the console's file count
 * changes or after a day. Until a console's number is known, its file count stands in.
 */
final class GameCounts {
    private GameCounts() { }

    private static final long FRESH_MS = 24L * 60 * 60 * 1000;
    private static final ExecutorService ASK = Executors.newFixedThreadPool(2);
    private static final Object LOCK = new Object();
    private static final java.util.Set<String> asking = new java.util.HashSet<>();

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("game_counts", Context.MODE_PRIVATE);
    }

    private static String key(String serverId, int platformId) { return serverId + ":" + platformId; }

    /** The kept number of games, or -1 when it isn't known for this many files. */
    static int known(Context c, String serverId, int platformId, int files) {
        long[] v = read(c, serverId, platformId);
        return v != null && v[0] == files && v[1] > 0 ? (int) v[1] : -1;
    }

    private static boolean fresh(Context c, String serverId, int platformId, int files) {
        long[] v = read(c, serverId, platformId);
        return v != null && v[0] == files && v[1] > 0 && System.currentTimeMillis() - v[2] < FRESH_MS;
    }

    private static long[] read(Context c, String serverId, int platformId) {
        String s = prefs(c).getString(key(serverId, platformId), null);
        if (s == null) return null;
        String[] p = s.split(",");
        if (p.length != 3) return null;
        try { return new long[]{Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2])}; }
        catch (NumberFormatException e) { return null; }
    }

    /** Blocking: RomM's grouped total for one console (kept), or -1. */
    static int ask(Context c, String serverId, String base, int platformId, int files) {
        JSONObject o = Library.json(base + "/api/roms?platform_ids=" + platformId + "&limit=1&" + Library.GROUPED);
        int n = o == null ? -1 : o.optInt("total", -1);
        if (n > 0) prefs(c).edit().putString(key(serverId, platformId), files + "," + n + "," + System.currentTimeMillis()).apply();
        return n;
    }

    interface Changed { void got(Map<Integer, Integer> games); }

    /**
     * The library's consoles with their kept numbers in place of file counts (k.count must hold the file count when
     * called). The ones not known (or a day old) are asked for on the side; `changed` runs once on the main thread
     * with every new number (platform id -> games).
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
        synchronized (LOCK) {
            if (!asking.add(serverId)) return; // one round per server at a time
        }
        final Map<Integer, Integer> got = new HashMap<>();
        final java.util.concurrent.atomic.AtomicInteger left = new java.util.concurrent.atomic.AtomicInteger(todo.size());
        for (final Map.Entry<Integer, Integer> e : todo.entrySet()) {
            ASK.execute(() -> {
                int n = -1;
                try { n = ask(c, serverId, base, e.getKey(), e.getValue()); } catch (Throwable ignored) { }
                synchronized (got) { if (n > 0) got.put(e.getKey(), n); }
                if (left.decrementAndGet() > 0) return;
                synchronized (LOCK) { asking.remove(serverId); }
                if (!got.isEmpty()) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> changed.got(got));
            });
        }
    }
}
