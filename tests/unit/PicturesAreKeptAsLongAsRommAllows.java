package com.yosemite.arcade;

import java.io.File;
import java.nio.file.Files;

/**
 * ImageCache: the TV's own copies of RomM's library pictures follow RomM's rules. A versioned address (?ts= / ?v=)
 * never changes, so it is fetched once; anything else is asked for again after an hour; an older copy beats nothing
 * when the server can't be reached; and a server's home and away address share one copy.
 */
public final class PicturesAreKeptAsLongAsRommAllows {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4};
    private static final String COVER = "/assets/romm/resources/roms/7/1234/cover/big.png";

    private static File dir() throws Exception { return Files.createTempDirectory("pictures").toFile(); }

    private static void wipe(File dir) {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) f.delete();
        dir.delete();
    }

    private static byte[] bytes(ImageCache.Hit h) throws Exception {
        try (java.io.InputStream in = h.body) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            for (int b; (b = in.read()) >= 0; ) out.write(b);
            return out.toByteArray();
        }
    }

    /** Makes every stored picture look as if it was fetched this long ago. */
    private static void age(File dir, long ms) {
        for (File f : dir.listFiles()) f.setLastModified(System.currentTimeMillis() - ms);
    }

    public static void testAVersionedPictureIsFetchedOnce() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "image/png", PNG))) {
            ImageCache cache = new ImageCache(dir, 1 << 20, null);
            ImageCache.Hit first = cache.get(web.base + COVER + "?ts=20261203", COVER, "ts=20261203");
            T.eq("image/png", first.mime, "type");
            T.yes(first.immutable, "a versioned picture never changes");
            T.eq(PNG, bytes(first), "the picture");
            age(dir, 30L * 24 * 60 * 60 * 1000);
            ImageCache.Hit later = cache.get(web.base + COVER + "?ts=20261203", COVER, "ts=20261203");
            T.eq(PNG, bytes(later), "the same picture a month later");
            T.eq(1, web.asked.size(), "asked for once");
        } finally { wipe(dir); }
    }

    public static void testHomeAndAwayAddressShareOneCopy() throws Exception {
        File dir = dir();
        try (Web home = new Web(x -> Web.send(x, 200, "image/png", PNG)); Web away = new Web(x -> Web.send(x, 200, "image/png", PNG))) {
            ImageCache cache = new ImageCache(dir, 1 << 20, null);
            bytes(cache.get(home.base + COVER + "?ts=1", COVER, "ts=1"));
            T.eq(PNG, bytes(cache.get(away.base + COVER + "?ts=1", COVER, "ts=1")), "the picture, asked for at the other address");
            T.eq(0, away.asked.size(), "came from the copy fetched at home");
        } finally { wipe(dir); }
    }

    public static void testAnotherVersionIsAnotherPicture() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "image/png", PNG))) {
            ImageCache cache = new ImageCache(dir, 1 << 20, null);
            bytes(cache.get(web.base + COVER + "?ts=1", COVER, "ts=1"));
            bytes(cache.get(web.base + COVER + "?ts=2", COVER, "ts=2"));
            T.eq(2, web.asked.size(), "a new cover in RomM has a new ts and is fetched");
        } finally { wipe(dir); }
    }

    public static void testAnUnversionedPictureIsAskedForAgainAfterAnHour() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "image/png", PNG))) {
            ImageCache cache = new ImageCache(dir, 1 << 20, null);
            ImageCache.Hit h = cache.get(web.base + COVER, COVER, null);
            T.no(h.immutable, "no version tag: it may change");
            bytes(h);
            bytes(cache.get(web.base + COVER, COVER, null));
            T.eq(1, web.asked.size(), "within the hour: the copy");
            age(dir, 61 * 60 * 1000);
            bytes(cache.get(web.base + COVER, COVER, null));
            T.eq(2, web.asked.size(), "after an hour: asked again");
        } finally { wipe(dir); }
    }

    public static void testAnOlderCopyBeatsNothingWhenTheServerCannotAnswer() throws Exception {
        File dir = dir();
        final boolean[] down = {false};
        try (Web web = new Web(x -> { if (down[0]) Web.send(x, 503, "text/plain", new byte[0]); else Web.send(x, 200, "image/png", PNG); })) {
            ImageCache cache = new ImageCache(dir, 1 << 20, null);
            bytes(cache.get(web.base + COVER, COVER, null));
            down[0] = true;
            age(dir, 3 * 60 * 60 * 1000);
            ImageCache.Hit h = cache.get(web.base + COVER, COVER, null);
            T.eq(2, web.asked.size(), "it was asked for again (the copy is three hours old)");
            T.yes(h != null, "and the stale copy is used when that fails");
            T.eq(PNG, bytes(h), "the picture");
            String other = COVER.replace("big", "other");
            T.eq(null, cache.get(web.base + other, other, null), "nothing for a picture never fetched");
        } finally { wipe(dir); }
    }

    /** RomM's sign-in page or an error page must never be kept as a "picture". */
    public static void testWhatIsNotAPictureIsNotKept() throws Exception {
        File dir = dir();
        final String[] type = {"text/html"};
        final int[] code = {200};
        try (Web web = new Web(x -> Web.send(x, code[0], type[0], PNG))) {
            ImageCache cache = new ImageCache(dir, 1 << 20, null);
            T.eq(null, cache.get(web.base + COVER + "?ts=1", COVER, "ts=1"), "a web page instead of a picture");
            code[0] = 404; type[0] = "image/png";
            T.eq(null, cache.get(web.base + COVER + "?ts=1", COVER, "ts=1"), "not found");
            T.eq(0L, cache.usedBytes(), "nothing stored");
            code[0] = 200;
            T.eq(PNG, bytes(cache.get(web.base + COVER + "?ts=1", COVER, "ts=1")), "and it is fetched once it is a picture");
        } finally { wipe(dir); }
    }

    /** 0.21.3: a damaged copy of a versioned cover stayed blank for ever; forget() lets it be fetched again. */
    public static void testAForgottenPictureIsFetchedAgain() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "image/png", PNG))) {
            ImageCache cache = new ImageCache(dir, 1 << 20, null);
            bytes(cache.get(web.base + COVER + "?ts=1", COVER, "ts=1"));
            cache.forget(COVER, "ts=1");
            bytes(cache.get(web.base + COVER + "?ts=1", COVER, "ts=1"));
            T.eq(2, web.asked.size(), "fetched again");
        } finally { wipe(dir); }
    }

    public static void testTheLeastRecentlySeenPicturesGoFirst() throws Exception {
        File dir = dir();
        final byte[] big = new byte[10_000];
        System.arraycopy(PNG, 0, big, 0, PNG.length);
        try (Web web = new Web(x -> Web.send(x, 200, "image/png", big))) {
            ImageCache cache = new ImageCache(dir, 35_000, null); // room for three
            for (int i = 1; i <= 3; i++) {
                java.util.Set<File> before = new java.util.HashSet<>(java.util.Arrays.asList(dir.listFiles()));
                bytes(cache.get(web.base + COVER + "?ts=" + i, COVER, "ts=" + i));
                for (File f : dir.listFiles()) if (!before.contains(f)) f.setLastModified(System.currentTimeMillis() - (4 - i) * 60_000L); // 1 is the oldest
            }
            bytes(cache.get(web.base + COVER + "?ts=4", COVER, "ts=4"));
            T.yes(cache.usedBytes() <= 35_000, "back under the limit, uses " + cache.usedBytes());
            web.asked.clear();
            bytes(cache.get(web.base + COVER + "?ts=3", COVER, "ts=3"));
            T.eq(0, web.asked.size(), "the newest of the old ones is still there");
            bytes(cache.get(web.base + COVER + "?ts=1", COVER, "ts=1"));
            T.eq(1, web.asked.size(), "the oldest went and is fetched again");
        } finally { wipe(dir); }
    }

    public static void testACacheSizeOfZeroKeepsNothing() throws Exception {
        File dir = dir();
        try (Web web = new Web(x -> Web.send(x, 200, "image/png", PNG))) {
            T.eq(null, new ImageCache(dir, 0, null).get(web.base + COVER, COVER, null), "the picture cache is off");
            T.eq(0, web.asked.size(), "nothing is even asked for");
        } finally { wipe(dir); }
    }

    public static void testWhichAddressesAreLibraryPictures() {
        T.yes(ImageCache.handles("GET", COVER), "a cover");
        T.yes(ImageCache.handles("get", "/assets/romm/resources/roms/7/1/screenshots/0.JPG"), "any case");
        T.yes(ImageCache.handles("GET", "/assets/romm/resources/x.webp"), "webp");
        T.no(ImageCache.handles("POST", COVER), "not a GET");
        T.no(ImageCache.handles("GET", "/assets/romm/resources/roms/7/1/manual/1.pdf"), "a manual");
        T.no(ImageCache.handles("GET", "/assets/platforms/ngc.ico"), "not under resources");
        T.no(ImageCache.handles("GET", "/api/roms/1"), "the API");
        T.no(ImageCache.handles("GET", null), "no path");
    }

    public static void testWhichAddressesAreVersioned() {
        T.yes(ImageCache.isVersioned("ts=2026-09-21 23:11:12"), "RomM's cover date");
        T.yes(ImageCache.isVersioned("w=300&v=5"), "a v= among others");
        T.no(ImageCache.isVersioned("w=300"), "no version");
        T.no(ImageCache.isVersioned("hits=3&rev=2"), "names that only end like ts / v");
        T.no(ImageCache.isVersioned(""), "empty");
        T.no(ImageCache.isVersioned(null), "none");
    }
}
