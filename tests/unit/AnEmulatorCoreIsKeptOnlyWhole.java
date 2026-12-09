package com.yosemite.arcade;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;

/**
 * CoreCache keeps a versioned core for good (never asked for again), so what it keeps must be the whole, real file.
 * Review 2026-12-08: WL-D21, an answer with no length that ended early was kept as whole, and that console failed
 * at every start until the cache was cleared; WL-D17, a copy fetched over plain http (anyone on the Wi-Fi could have
 * changed it) was later served to the https page as the emulator's code.
 */
public final class AnEmulatorCoreIsKeptOnlyWhole {

    private static final String VERSIONED = "/4.2.3/data/cores/mgba-wasm.data";

    /** A 7z archive as EmulatorJS's cores are: its first 32 bytes say it is 32 + 1000 + 50 bytes long. */
    private static byte[] sevenZ() {
        byte[] b = new byte[32 + 1000 + 50];
        byte[] sig = {'7', 'z', (byte) 0xBC, (byte) 0xAF, 0x27, 0x1C, 0, 4};
        System.arraycopy(sig, 0, b, 0, sig.length);
        b[12] = (byte) 0xE8; b[13] = 0x03; // the next header's place: 1000, little-endian
        b[20] = 50;                        // and its size
        for (int i = 32; i < b.length; i++) b[i] = (byte) (i * 7);
        return b;
    }

    /** A WebAssembly file: its magic and version, then two sections that each say how long they are. */
    private static byte[] wasm() {
        byte[] b = new byte[8 + 2 + 3 + 3 + 200];
        byte[] head = {0, 'a', 's', 'm', 1, 0, 0, 0, 1, 3};
        System.arraycopy(head, 0, b, 0, head.length);
        b[13] = 10; b[14] = (byte) 0xC8; b[15] = 0x01; // section 10, 200 bytes (LEB128)
        return b;
    }

    private static File file(byte[] bytes) throws Exception {
        File f = File.createTempFile("core", ".tmp");
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(bytes); }
        return f;
    }

    private static boolean whole(byte[] bytes) throws Exception {
        File f = file(bytes);
        try { return CoreCache.whole(f); } finally { f.delete(); }
    }

    public static void testACoresOwnFormatSaysWhetherItIsWhole() throws Exception {
        byte[] z = sevenZ(), w = wasm();
        T.yes(whole(z), "a whole 7z core");
        T.no(whole(java.util.Arrays.copyOf(z, z.length - 1)), "a 7z core one byte short");
        T.no(whole(java.util.Arrays.copyOf(z, 600)), "a 7z core cut off in the middle");
        T.yes(whole(w), "a whole wasm file");
        T.no(whole(java.util.Arrays.copyOf(w, w.length - 1)), "a wasm file one byte short");
        T.no(whole(java.util.Arrays.copyOf(w, 14)), "a wasm file cut off in a section's length");
        T.no(whole(new byte[5000]), "anything else isn't known to be whole");
    }

    private static void drain(CoreCache.Hit h) throws Exception {
        try (InputStream in = h.body) { byte[] buf = new byte[4096]; while (in.read(buf) >= 0) { } }
    }

    private static void wipe(File dir) {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) f.delete();
        dir.delete();
    }

    /** No length (a chunked answer): kept only when the core's own format says it arrived whole. */
    public static void testAnAnswerWithNoLengthIsKeptOnlyWhole() throws Exception {
        File dir = Files.createTempDirectory("cores").toFile();
        final byte[] z = sevenZ();
        try (Web web = new Web(x -> {
            byte[] body = x.getRequestURI().getPath().startsWith("/short") ? java.util.Arrays.copyOf(z, 700) : z;
            x.sendResponseHeaders(200, 0); // no length: chunked
            x.getResponseBody().write(body);
        })) {
            CoreCache cache = new CoreCache(dir, 1 << 22);
            CoreCache.Hit h = cache.get(web.base + VERSIONED, false);
            T.eq(-1L, h.length, "no length came with it");
            drain(h);
            T.yes(cache.get(web.base + VERSIONED, false).fromCopy, "whole: kept");
            drain(cache.get(web.base + "/short" + VERSIONED, false));
            T.no(cache.get(web.base + "/short" + VERSIONED, false).fromCopy, "ended early: not kept, fetched again");
        } finally { wipe(dir); }
    }

    public static void testACoreFromTheCdnIsKeptOnlyOverHttps() throws Exception {
        File dir = Files.createTempDirectory("cores").toFile();
        try {
            CoreCache cache = new CoreCache(dir, 1 << 22);
            T.eq(null, cache.get("http://cdn.emulatorjs.org" + VERSIONED, false), "plain http: the web view loads it itself");
        } finally { wipe(dir); }
    }

    public static void testACopyIsNeverServedAcrossSchemes() throws Exception {
        T.no(CoreCache.key(new URL("http://cdn.emulatorjs.org" + VERSIONED), false)
                .equals(CoreCache.key(new URL("https://cdn.emulatorjs.org" + VERSIONED), false)), "the CDN over http and https");
        T.no(CoreCache.key(new URL("http://192.168.0.10:7777/assets/emulatorjs" + VERSIONED), true)
                .equals(CoreCache.key(new URL("https://romm.example.com/assets/emulatorjs" + VERSIONED), true)), "home over http, away over https");
        T.eq(CoreCache.key(new URL("https://192.168.0.10:8443/assets/emulatorjs" + VERSIONED), true),
                CoreCache.key(new URL("https://romm.example.com/assets/emulatorjs" + VERSIONED), true), "home and away over https share one copy");
        T.no(CoreCache.key(new URL("https://a.example.com" + VERSIONED), false)
                .equals(CoreCache.key(new URL("https://b.example.com" + VERSIONED), false)), "two other hosts don't");
    }
}
