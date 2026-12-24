package com.yosemite.arcade;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * The app's own copy of EmulatorJS's emulator cores (the "-wasm.data" files an in-browser game starts with).
 *
 * On the plain-http home address RomM's page is not a secure context, so EmulatorJS has no Cache API ("Cache API
 * not supported") and fetched every core again at every start (several MB from cdn.emulatorjs.org). These are the
 * emulator's own program files, never a game: {@link #handles} takes only files under a cores folder, from the
 * EmulatorJS CDN or the server's own EmulatorJS copy.
 *
 * - A core under a version folder ("/4.2.3/data/cores/...") never changes: fetched once. Any other is asked for
 *   again with its ETag / date each start (a 304 is a few bytes), and the copy is used when the answer can't come.
 * - A file is stored as the web view reads it (the game's loading bar keeps moving), and kept only when it arrived
 *   whole.
 * - Least-recently-used files go first above a fixed size. Off when the picture cache is Off (nothing kept).
 *
 * Plain Java (no Android types), so it can be tested off-device; MainActivity wraps a hit in a
 * WebResourceResponse. Blocking: called on WebView's IO threads.
 */
final class CoreCache {

    static final String CDN = "cdn.emulatorjs.org";
    static final long MAX_BYTES = 300L * 1024 * 1024;
    private static final long MAX_FILE = 150L * 1024 * 1024;
    private static final Pattern VERSIONED = Pattern.compile("/v?\\d+\\.\\d+[0-9A-Za-z.\\-]*/");

    static final class Hit {
        final String mime;
        final InputStream body;
        final long length;      // -1: not known
        final boolean fromCopy; // the stored copy, not the network
        Hit(String mime, InputStream body, long length, boolean fromCopy) {
            this.mime = mime; this.body = body; this.length = length; this.fromCopy = fromCopy;
        }
    }

    private final File dir;
    private volatile long maxBytes;
    private final AtomicLong used = new AtomicLong(-1);

    CoreCache(File dir, long maxBytes) {
        this.dir = dir;
        this.maxBytes = maxBytes;
        dir.mkdirs();
    }

    void setMaxBytes(long b) { maxBytes = b; trim(); }

    /**
     * Is this an EmulatorJS core we keep? A GET of a .data / .wasm file under a cores folder, from the EmulatorJS
     * CDN, or from the server's own EmulatorJS copy (serverHost: the request goes to the RomM server). A game, a
     * picture or anything from RomM's API never is.
     */
    static boolean handles(String method, String host, String path, boolean serverHost) {
        if (!"GET".equalsIgnoreCase(method) || host == null || path == null) return false;
        String p = path.toLowerCase(Locale.US);
        if (!p.contains("/cores/") || !(p.endsWith(".data") || p.endsWith(".wasm"))) return false;
        if (CDN.equalsIgnoreCase(host)) return true;
        return serverHost && p.contains("/emulatorjs/") && !p.startsWith("/api/");
    }

    /** Under a version folder: the file at that address never changes. */
    static boolean versioned(String path) { return path != null && VERSIONED.matcher(path).find(); }

    /**
     * The core at url: the stored copy, or the network's answer stored as it is read. ours: the server's own
     * address (sent with the sign-in; its home and away addresses share one copy when they share a scheme). Null: let
     * the web view load it.
     */
    Hit get(String url, String server) {
        boolean ours = server != null;
        if (maxBytes <= 0) return null;
        URL u;
        try { u = new URL(url); } catch (Exception e) { return null; }
        String path = u.getPath();
        if (!ours && CDN.equalsIgnoreCase(u.getHost()) && !"https".equalsIgnoreCase(u.getProtocol())) return null; // never kept from plain http
        String key = key(u, server);
        File body = new File(dir, key);
        File meta = new File(dir, key + ".meta");
        String[] m = readMeta(meta);
        boolean have = m != null && body.isFile();
        if (have && versioned(path)) return open(body, m);

        HttpURLConnection c = null;
        try {
            final boolean cond = have;
            final String[] mm = m;
            RommApi.Prep prep = x -> {
                if (cond && !mm[1].isEmpty()) x.setRequestProperty("If-None-Match", mm[1]);
                if (cond && !mm[2].isEmpty()) x.setRequestProperty("If-Modified-Since", mm[2]);
            };
            if (ours) c = RommApi.get(url, 8000, 30000, prep);
            else { c = plain(url); prep.on(c); }
            int code = c.getResponseCode();
            if (code == 304 && have) return open(body, m);
            if (code != 200) return have ? open(body, m) : null;
            long len = c.getContentLengthLong();
            if (len > MAX_FILE) return null;
            String type = c.getContentType();
            String mime = type == null || type.trim().isEmpty() ? "application/octet-stream" : type.split(";")[0].trim();
            String etag = c.getHeaderField("ETag"), date = c.getHeaderField("Last-Modified");
            String metaText = mime + "\n" + (etag == null ? "" : etag) + "\n" + (date == null ? "" : date) + "\n";
            Tee t = new Tee(c, body, meta, metaText, len);
            c = null; // the stream owns the connection now
            return new Hit(mime, t, len, false);
        } catch (Exception e) {
            android.util.Log.w("ArcadeTV", "emulator core: " + e + " for " + path);
            return have ? open(body, m) : null; // no answer: the copy beats nothing
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /**
     * Which stored copy an address is: its scheme always (a copy fetched over plain http, where anyone on the Wi-Fi
     * could have changed it, is never served to an https page as the emulator's code: WL-D17), the host and port for
     * the CDN, and for a server its id instead (home and away share a copy; two servers never do: Phase 5 X14), then
     * the path and query. server: the saved server's id, or null for the CDN.
     */
    static String key(URL u, String server) {
        String where = u.getProtocol().toLowerCase(Locale.US) + "://"
                + (server != null ? "server:" + server + "/" : u.getAuthority().toLowerCase(Locale.US));
        return ImageCache.sha1(where + u.getPath() + (u.getQuery() == null ? "" : "?" + u.getQuery()));
    }

    long usedBytes() {
        long u = used.get();
        if (u >= 0) return u;
        long sum = 0;
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) if (!f.getName().endsWith(".tmp")) sum += f.length();
        used.set(sum);
        return sum;
    }

    void clear() {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) f.delete();
        used.set(0);
    }

    /** Response headers for a hit: EmulatorJS fetches cores from another origin, so it is allowed to read this one. */
    static Map<String, String> headers(Hit h, String origin) {
        Map<String, String> m = new HashMap<>();
        if (origin != null && !origin.isEmpty() && !"null".equals(origin)) {
            m.put("Access-Control-Allow-Origin", origin);
            m.put("Access-Control-Allow-Credentials", "true");
            m.put("Vary", "Origin");
        } else {
            m.put("Access-Control-Allow-Origin", "*");
        }
        m.put("Cross-Origin-Resource-Policy", "cross-origin");
        m.put("Cache-Control", "no-store"); // kept here; the web view's own cache needn't hold a second copy
        if (h.length >= 0) m.put("Content-Length", String.valueOf(h.length));
        return m;
    }

    // ---- internals ------------------------------------------------------------------

    private static HttpURLConnection plain(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(30000);
        return c;
    }

    /** mime, ETag, Last-Modified; null when there is no stored copy. */
    private static String[] readMeta(File meta) {
        if (!meta.isFile()) return null;
        try {
            String[] l = (new String(ImageCache.readFile(meta), "UTF-8") + "\n\n\n").split("\n", -1);
            return l[0].isEmpty() ? null : new String[]{l[0], l[1], l[2]};
        } catch (Exception e) {
            return null;
        }
    }

    private Hit open(File body, String[] m) {
        try {
            body.setLastModified(System.currentTimeMillis()); // LRU: a core in use stays
            return new Hit(m[0], new FileInputStream(body), body.length(), true);
        } catch (Exception e) {
            return null;
        }
    }

    private synchronized void commit(File tmp, File body, File meta, String metaText) {
        try {
            long before = body.length() + meta.length();
            if (!tmp.renameTo(body)) { body.delete(); if (!tmp.renameTo(body)) { tmp.delete(); return; } }
            try (FileOutputStream o = new FileOutputStream(meta)) { o.write(metaText.getBytes("UTF-8")); }
            usedBytes();
            if (used.addAndGet(body.length() + meta.length() - before) > maxBytes) trim();
        } catch (Exception e) {
            tmp.delete();
        }
    }

    /** Drop least-recently-used cores until under 90% of the limit. */
    private synchronized void trim() {
        if (usedBytes() <= maxBytes) return;
        File[] bodies = dir.listFiles((d, n) -> !n.endsWith(".meta") && !n.endsWith(".tmp"));
        if (bodies == null) return;
        Arrays.sort(bodies, Comparator.comparingLong(File::lastModified));
        long target = (long) (maxBytes * 0.9);
        long total = usedBytes();
        for (File b : bodies) {
            if (total <= target) break;
            File m = new File(dir, b.getName() + ".meta");
            total -= b.length() + m.length();
            b.delete();
            m.delete();
        }
        used.set(Math.max(0, total));
    }

    /** The network's answer as the web view reads it, written to a side file kept once it arrived whole. */
    private final class Tee extends FilterInputStream {
        private final HttpURLConnection c;
        private final File tmp, body, meta;
        private final String metaText;
        private final long expect;
        private OutputStream out;
        private long n;
        private boolean done;

        Tee(HttpURLConnection c, File body, File meta, String metaText, long expect) throws IOException {
            super(c.getInputStream());
            this.c = c;
            this.body = body;
            this.meta = meta;
            this.metaText = metaText;
            this.expect = expect;
            tmp = new File(dir, body.getName() + "." + Thread.currentThread().getId() + "." + System.nanoTime() + ".tmp");
            try { out = new FileOutputStream(tmp); } catch (IOException e) { out = null; }
        }

        @Override public int read() throws IOException {
            int b = super.read();
            if (b < 0) finish(); else keep(new byte[]{(byte) b}, 0, 1);
            return b;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            int r = super.read(b, off, len);
            if (r < 0) finish(); else if (r > 0) keep(b, off, r);
            return r;
        }

        @Override public long skip(long k) throws IOException { drop(); return super.skip(k); } // a gap: not a whole copy

        @Override public void close() throws IOException {
            if (!done) drop();
            try { super.close(); } finally { c.disconnect(); }
        }

        private void keep(byte[] b, int off, int len) {
            if (out == null) return;
            n += len;
            if (n > MAX_FILE) { drop(); return; }
            try { out.write(b, off, len); } catch (IOException e) { drop(); } // disk full: the game still gets its bytes
        }

        private void finish() {
            if (done) return;
            done = true;
            if (out == null) return;
            try { out.close(); } catch (IOException e) { drop(); return; }
            out = null;
            // with no length to check, an answer that ended early looks the same as a whole one; a versioned core
            // kept cut short would fail that console at every start: kept only when its own format says it's whole
            if (expect >= 0 ? n != expect : !whole(tmp)) { tmp.delete(); return; }
            commit(tmp, body, meta, metaText);
        }

        private void drop() {
            done = true;
            if (out != null) { try { out.close(); } catch (IOException ignored) { } out = null; }
            tmp.delete();
        }
    }

    private static final byte[] SEVEN_Z = {'7', 'z', (byte) 0xBC, (byte) 0xAF, 0x27, 0x1C};
    private static final byte[] WASM = {0, 'a', 's', 'm'};

    /**
     * Whether a file is whole by its own format, for an answer that came with no length (WL-D21). EmulatorJS's
     * "-wasm.data" cores are 7z archives: their first 32 bytes say how long the archive is. A ".wasm" is a run of
     * sections, each saying its own length: whole when they end exactly at the file's end. Anything else: not known
     * whole, so not kept (the web view still got every byte; it is fetched again next time).
     */
    static boolean whole(File f) {
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
            long size = r.length();
            if (size < 8) return false;
            byte[] head = new byte[(int) Math.min(32, size)];
            r.readFully(head);
            if (starts(head, SEVEN_Z)) {
                if (head.length < 32) return false;
                long next = le64(head, 12), nextSize = le64(head, 20);
                return next >= 0 && nextSize >= 0 && 32 + next + nextSize == size;
            }
            if (starts(head, WASM)) {
                long at = 8; // magic and version
                while (at < size) {
                    r.seek(at + 1); // the section's id
                    long len = 0;
                    int shift = 0, b;
                    do { // its length: unsigned LEB128, at most 5 bytes
                        if ((b = r.read()) < 0 || shift > 28) return false;
                        len |= (long) (b & 0x7F) << shift;
                        shift += 7;
                    } while ((b & 0x80) != 0);
                    at = r.getFilePointer() + len;
                }
                return at == size;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean starts(byte[] b, byte[] with) {
        if (b.length < with.length) return false;
        for (int i = 0; i < with.length; i++) if (b[i] != with[i]) return false;
        return true;
    }

    private static long le64(byte[] b, int at) {
        long v = 0;
        for (int i = 7; i >= 0; i--) v = (v << 8) | (b[at + i] & 0xFF);
        return v;
    }

    private static CoreCache shared;

    /**
     * One for the whole app. Off while the picture cache is Off: the player chose to keep nothing. Never on the main
     * thread: it reads the settings and may list and delete files (MainActivity.keepCores).
     */
    static synchronized CoreCache shared(android.content.Context c) {
        File dir = c.getApplicationContext().getCacheDir();
        long max = new Store(c).pictureCacheMb() <= 0 ? 0
                : ImageCache.room(MAX_BYTES, dir.getUsableSpace(), shared == null ? 0 : Math.max(0, shared.used.get())); // (L21)
        if (shared == null) shared = new CoreCache(new File(c.getApplicationContext().getCacheDir(), "cores"), max);
        shared.setMaxBytes(max); // Off: the copies already kept go too
        return shared;
    }
}
