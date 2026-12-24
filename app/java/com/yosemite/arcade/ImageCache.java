package com.yosemite.arcade;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Yosemite Arcade's picture cache for RomM library images (covers, screenshots,
 * manual thumbnails, badges) under /assets/romm/resources/.
 *
 * - Keyed by path + query, not by address, so the home and away addresses of a
 *   server share one copy.
 * - Follows RomM's own rules (docker/nginx default.conf): files with a version
 *   tag (?ts= or ?v=) never change, so they're kept until evicted; everything
 *   else is refreshed after an hour, and an older copy is used if the server
 *   can't be reached.
 * - Least-recently-used eviction to stay under the size the user picked.
 *
 * Plain Java apart from shared() (which reads the size setting from a Context) and logcat lines, so it can be
 * tested off-device; MainActivity wraps hits in a WebResourceResponse. Blocking: called on WebView's IO threads.
 */
final class ImageCache {

    static final String RESOURCES = "/assets/romm/resources/";
    private static final long REVALIDATE_MS = 60 * 60 * 1000L; // RomM: max-age=3600 for unversioned files
    private static final String[] IMAGE_EXT = {".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif", ".bmp", ".svg"};

    static final class Hit {
        final String mime;
        final InputStream body;
        final boolean immutable;
        Hit(String mime, InputStream body, boolean immutable) { this.mime = mime; this.body = body; this.immutable = immutable; }
    }

    private final File dir;
    private volatile long maxBytes;
    private final AtomicLong used = new AtomicLong(-1);

    ImageCache(File dir, long maxBytes) {
        this.dir = dir;
        this.maxBytes = maxBytes;
        dir.mkdirs();
    }

    void setMaxBytes(long b) { maxBytes = b; trim(); }

    /** Is this a library image we cache? (path under resources with an image extension) */
    static boolean handles(String method, String path) {
        if (!"GET".equalsIgnoreCase(method) || path == null || !path.startsWith(RESOURCES)) return false;
        String p = path.toLowerCase(Locale.US);
        for (String e : IMAGE_EXT) if (p.endsWith(e)) return true;
        return false;
    }

    static boolean isVersioned(String query) {
        if (query == null) return false;
        for (String part : query.split("&")) if (part.startsWith("ts=") || part.startsWith("v=")) return true;
        return false;
    }

    /**
     * The image for url, from disk or fetched from the server (and stored).
     * Null means "let the WebView load it normally" (e.g. not an image, or an error).
     */
    Hit get(String url, String path, String query) {
        if (maxBytes <= 0) return null;
        boolean immutable = isVersioned(query);
        String key = key(path, query);
        File body = new File(dir, key);
        File meta = new File(dir, key + ".type");
        boolean have = body.isFile() && meta.isFile();
        boolean fresh = have && (immutable || System.currentTimeMillis() - meta.lastModified() < REVALIDATE_MS);
        if (fresh) return open(body, meta, immutable);

        Fetched f = fetch(url);
        if (f == null) return have ? open(body, meta, immutable) : null; // offline: older copy beats nothing
        store(body, meta, f);
        return new Hit(f.mime, new java.io.ByteArrayInputStream(f.bytes), immutable);
    }

    /** Picture cache "Off": nothing is kept on the TV. The native screens then fetch each picture as they show it. */
    boolean off() { return maxBytes <= 0; }

    /** The picture straight from the server, not stored. Null when it can't be fetched. */
    Hit direct(String url) {
        Fetched f = fetch(url);
        return f == null ? null : new Hit(f.mime, new java.io.ByteArrayInputStream(f.bytes), false);
    }

    /** One picture's file name: the server in use is part of it (two servers number their games alike; home and away share a copy). */
    private static String key(String path, String query) {
        String server = Auth.serverId();
        return sha1((server == null ? "" : server + "|") + path + (query == null ? "" : "?" + query));
    }

    /** Drops the stored copy of one picture (it turned out not to be readable). */
    void forget(String path, String query) {
        String key = key(path, query);
        new File(dir, key).delete();
        new File(dir, key + ".type").delete();
        used.set(-1);
    }

    long usedBytes() {
        long u = used.get();
        if (u >= 0) return u;
        long sum = 0;
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) sum += f.length();
        used.set(sum);
        return sum;
    }

    void clear() {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) f.delete();
        used.set(0);
    }

    // ---- internals ------------------------------------------------------------------

    private static final class Fetched { String mime; byte[] bytes; }

    private Fetched fetch(String url) {
        HttpURLConnection c = null;
        try {
            // the sign-in (cookies, or a code sign-in's token) and the encoded spaces of a cover's ?ts= date
            c = RommApi.get(url, 8000, 15000, null); // (a forward is followed by hand, signed only for our own addresses)
            if (c.getResponseCode() != 200) { android.util.Log.w("ArcadeTV", "picture: " + c.getResponseCode() + " for " + url); return null; }
            String type = c.getContentType();
            if (type == null || !type.toLowerCase(Locale.US).startsWith("image/")) return null;
            long len = c.getContentLengthLong();
            if (len > 25_000_000) return null; // not a picture we want on disk
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(len > 0 ? (int) len : 65536);
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 25_000_000) return null;
                }
            }
            Fetched f = new Fetched();
            f.mime = type.split(";")[0].trim();
            f.bytes = out.toByteArray();
            return f;
        } catch (Exception | OutOfMemoryError e) { // (S11: a picture of several MB on a 32-bit TV: skipped, never a crash)
            android.util.Log.w("ArcadeTV", "picture: " + e + " for " + url);
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void store(File body, File meta, Fetched f) {
        try {
            long before = body.length() + meta.length();
            File tmp = new File(dir, body.getName() + "." + Thread.currentThread().getId() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(f.bytes); }
            if (!tmp.renameTo(body)) { body.delete(); if (!tmp.renameTo(body)) { tmp.delete(); return; } }
            try (FileOutputStream o = new FileOutputStream(meta)) { o.write(f.mime.getBytes("UTF-8")); }
            usedBytes();
            if (used.addAndGet(body.length() + meta.length() - before) > maxBytes) trim();
        } catch (Exception e) {
            android.util.Log.w("ArcadeTV", "picture: not kept (" + e + ") " + body.getName());
        }
    }

    private Hit open(File body, File meta, boolean immutable) {
        try {
            body.setLastModified(System.currentTimeMillis()); // LRU: recently seen stays
            if (!immutable) { /* meta's timestamp is the freshness clock: leave it */ }
            byte[] m = readFile(meta);
            return new Hit(new String(m, "UTF-8"), new FileInputStream(body), immutable);
        } catch (Exception e) {
            return null;
        }
    }

    /** A whole file (java.nio.file is Android 8+: Fire OS 6 is Android 7.1). */
    static byte[] readFile(File f) throws java.io.IOException {
        byte[] b = new byte[(int) f.length()];
        try (java.io.DataInputStream in = new java.io.DataInputStream(new FileInputStream(f))) { in.readFully(b); }
        return b;
    }

    /** Drop least-recently-used pictures until under 90% of the limit. */
    private synchronized void trim() {
        if (usedBytes() <= maxBytes) return;
        File[] bodies = dir.listFiles((d, n) -> !n.endsWith(".type") && !n.endsWith(".tmp"));
        if (bodies == null) return;
        Arrays.sort(bodies, Comparator.comparingLong(File::lastModified));
        long target = (long) (maxBytes * 0.9);
        long total = usedBytes();
        for (File b : bodies) {
            if (total <= target) break;
            File m = new File(dir, b.getName() + ".type");
            total -= b.length() + m.length();
            b.delete();
            m.delete();
        }
        used.set(Math.max(0, total));
    }

    /** A file name for a key: its SHA-1 in hex (CoreCache's too). */
    static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    private static ImageCache shared;

    /** One cache for the whole app (player and settings share it), made with the size setting's limit. */
    static synchronized ImageCache shared(android.content.Context c) {
        if (shared == null) shared = new ImageCache(new File(c.getApplicationContext().getCacheDir(), "pictures"), limit(c));
        return shared;
    }

    /**
     * The size setting changed (Settings, "Keep up to"): the cache takes the new limit now, and a smaller one deletes
     * the oldest pictures (thousands of files on a slow TV: not on the main thread). The one place the setting is read
     * again; a Reset or a profile switch starts a new process.
     */
    static void limitChanged(android.content.Context c) { shared(c).setMaxBytes(limit(c)); }

    private static long limit(android.content.Context c) {
        File dir = new File(c.getApplicationContext().getCacheDir(), "pictures");
        long kept = shared == null ? 0 : Math.max(0, shared.used.get());
        return room(new Store(c).pictureCacheMb() * 1024L * 1024L, dir.getParentFile().getUsableSpace(), kept);
    }

    /**
     * How much a cache keeps: what the player chose, but never more than a third of the space left on the device with
     * what it keeps already (review L21: 1 GB of pictures and 300 MB of cores by default, whatever the free space), and
     * never under 32 MB unless it is Off. Plain logic, for the tests.
     */
    static long room(long wanted, long free, long kept) {
        if (wanted <= 0) return 0;
        long share = (Math.max(0, free) + Math.max(0, kept)) / 3;
        return Math.max(Math.min(wanted, 32L << 20), Math.min(wanted, share));
    }

    /** Response headers for a hit: same caching RomM gives, so the WebView's own cache agrees. */
    static Map<String, String> headers(Hit h) {
        Map<String, String> m = new HashMap<>();
        m.put("Cache-Control", h.immutable ? "public, max-age=31536000, immutable" : "public, max-age=3600, must-revalidate");
        m.put("X-Content-Type-Options", "nosniff");
        m.put("Cross-Origin-Resource-Policy", "cross-origin");
        return m;
    }
}
