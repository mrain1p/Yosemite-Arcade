package com.yosemite.arcade;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;

/**
 * CoreCache: the app keeps EmulatorJS's emulator cores, and only those. On the http home address EmulatorJS has no
 * Cache API, so the 0.8.2 profile on a real TV saw every core fetched again at every in-browser game start.
 * A game, a picture or RomM's API is never taken (streaming-only).
 */
public final class EmulatorCoresAreKeptNeverGames {

    private static final byte[] CORE = new byte[200_000];
    static { for (int i = 0; i < CORE.length; i++) CORE[i] = (byte) (i * 31); }
    private static final String VERSIONED = "/4.2.3/data/cores/mgba-wasm.data";
    private static final String STABLE = "/stable/data/cores/mgba-wasm.data";

    private static File dir() throws Exception { return Files.createTempDirectory("cores").toFile(); }

    private static void wipe(File dir) {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) f.delete();
        dir.delete();
    }

    private static byte[] bytes(CoreCache.Hit h) throws Exception {
        try (InputStream in = h.body) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[7000];
            for (int n; (n = in.read(buf)) >= 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static int kept(File dir) {
        int n = 0;
        for (File f : dir.listFiles()) if (!f.getName().contains(".")) n++;
        return n;
    }

    public static void testOnlyCoresAreTaken() {
        T.yes(CoreCache.handles("GET", "cdn.emulatorjs.org", "/stable/data/cores/mgba-wasm.data", false), "a core from the CDN");
        T.yes(CoreCache.handles("GET", "cdn.emulatorjs.org", "/4.2.3/data/cores/snes9x-legacy-wasm.data", false), "a legacy core");
        T.yes(CoreCache.handles("GET", "192.168.0.10", "/assets/emulatorjs/data/cores/mgba-wasm.data", true), "the server's own copy");
        T.no(CoreCache.handles("HEAD", "cdn.emulatorjs.org", STABLE, false), "only GET");
        T.no(CoreCache.handles("GET", "cdn.emulatorjs.org", "/stable/data/cores/reports/mgba.json", false), "a core's report");
        T.no(CoreCache.handles("GET", "cdn.emulatorjs.org", "/stable/data/loader.js", false), "the loader");
        T.no(CoreCache.handles("GET", "192.168.0.10", "/api/roms/5/content/cores/game.data", true), "a game, even named like a core");
        T.no(CoreCache.handles("GET", "192.168.0.10", "/assets/romm/resources/roms/7/cover/big.png", true), "a picture");
        T.no(CoreCache.handles("GET", "romm.example.com", "/assets/emulatorjs/data/cores/mgba-wasm.data", false),
                "another server's copy");
    }

    public static void testAVersionedCoreIsFetchedOnce() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "application/octet-stream", CORE))) {
            CoreCache cache = new CoreCache(dir, 1 << 22);
            CoreCache.Hit first = cache.get(web.base + VERSIONED, false);
            T.no(first.fromCopy, "the first start fetches it");
            T.eq(CORE, bytes(first), "the core as fetched");
            CoreCache.Hit again = cache.get(web.base + VERSIONED, false);
            T.yes(again.fromCopy, "the next start uses the copy");
            T.eq((long) CORE.length, again.length, "its size is known");
            T.eq(CORE, bytes(again), "the same core");
            T.eq(1, web.asked.size(), "asked for once");
        } finally { wipe(dir); }
    }

    public static void testAnUnversionedCoreIsAskedAboutNotFetched() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> {
            if ("\"v1\"".equals(x.getRequestHeaders().getFirst("If-None-Match"))) { Web.send(x, 304, null, new byte[0]); return; }
            x.getResponseHeaders().set("ETag", "\"v1\"");
            Web.send(x, 200, "application/octet-stream", CORE);
        })) {
            CoreCache cache = new CoreCache(dir, 1 << 22);
            bytes(cache.get(web.base + STABLE, false));
            CoreCache.Hit again = cache.get(web.base + STABLE, false);
            T.yes(again.fromCopy, "a 304: the copy");
            T.eq(CORE, bytes(again), "the same core");
            T.eq(2, web.asked.size(), "asked each start (a few bytes), fetched once");
        } finally { wipe(dir); }
    }

    public static void testTheCopyIsUsedWhenTheCdnCantBeReached() throws Exception {
        File dir = dir();
        String base;
        CoreCache cache = new CoreCache(dir, 1 << 22);
        try {
            try (Web web = new Web(x -> Web.send(x, 200, "application/octet-stream", CORE))) {
                base = web.base;
                bytes(cache.get(base + STABLE, false));
            }
            CoreCache.Hit h = cache.get(base + STABLE, false);
            T.yes(h != null && h.fromCopy, "no answer: the copy");
            T.eq(CORE, bytes(h), "the core");
        } finally { wipe(dir); }
    }

    public static void testAHalfReadCoreIsNotKept() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "application/octet-stream", CORE))) {
            CoreCache cache = new CoreCache(dir, 1 << 22);
            CoreCache.Hit h = cache.get(web.base + VERSIONED, false);
            h.body.read(new byte[1000]);
            h.body.close(); // the page went away mid-way
            T.eq(0, kept(dir), "nothing kept");
            T.eq(0, dir.listFiles().length, "no side file left");
            T.no(cache.get(web.base + VERSIONED, false).fromCopy, "fetched again next time");
        } finally { wipe(dir); }
    }

    public static void testTheOldestCoreGoesFirstAboveTheLimit() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "application/octet-stream", CORE))) {
            CoreCache cache = new CoreCache(dir, CORE.length * 2 + 1000);
            bytes(cache.get(web.base + "/4.2.3/data/cores/a-wasm.data", false));
            for (File f : dir.listFiles()) f.setLastModified(System.currentTimeMillis() - 60_000);
            bytes(cache.get(web.base + "/4.2.3/data/cores/b-wasm.data", false));
            bytes(cache.get(web.base + "/4.2.3/data/cores/c-wasm.data", false));
            T.yes(cache.usedBytes() <= CORE.length * 2 + 1000, "under the limit");
            T.no(cache.get(web.base + "/4.2.3/data/cores/a-wasm.data", false).fromCopy, "the oldest went");
        } finally { wipe(dir); }
    }

    public static void testOffKeepsNothing() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "application/octet-stream", CORE))) {
            CoreCache cache = new CoreCache(dir, 1 << 22);
            bytes(cache.get(web.base + VERSIONED, false));
            cache.setMaxBytes(0);
            T.eq(0, kept(dir), "turning it off drops what was kept");
            T.eq(null, cache.get(web.base + VERSIONED, false), "off: the web view loads it itself");
        } finally { wipe(dir); }
    }

    public static void testAnotherOriginMayReadIt() {
        CoreCache.Hit h = new CoreCache.Hit("application/octet-stream", null, 5, true);
        T.eq("http://192.168.0.10:8080", CoreCache.headers(h, "http://192.168.0.10:8080").get("Access-Control-Allow-Origin"), "the page's origin");
        T.eq("*", CoreCache.headers(h, null).get("Access-Control-Allow-Origin"), "no origin sent");
        T.eq("5", CoreCache.headers(h, null).get("Content-Length"), "its size");
    }
}
