package com.yosemite.arcade;

import java.io.File;
import java.nio.file.Files;

/**
 * ImageCache sends a picture address with its spaces encoded.
 * Incident (0.21.3, 2026-12-02): RomM's cover addresses carry a date with a space (?ts=2026-09-21 23:11:12). Sent
 * as it is, RomM's nginx answers 400 and the cover stays blank.
 */
public final class ASpaceInAPictureAddressIsSentEncoded {

    public static void testTheCoverDateGoesOutAsPercent20() throws Exception {
        File dir = Files.createTempDirectory("pictures").toFile();
        String path = "/assets/romm/resources/roms/7/1234/cover/big.png", query = "ts=2026-09-21 23:11:12";
        try (Web web = new Web(x -> Web.send(x, 200, "image/png", new byte[]{1, 2, 3}))) {
            ImageCache.Hit hit = new ImageCache(dir, 1 << 20).get(web.base + path + "?" + query, path, query);
            T.eq(1, web.asked.size(), "one request");
            T.eq("GET " + path + "?ts=2026-09-21%2023:11:12", web.asked.get(0), "what the server got");
            T.yes(hit != null, "and the picture came back");
            hit.body.close();
        } finally {
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
    }

    /** Every download goes through RommApi.open, which does the encoding (a manual's file name can have a space). */
    public static void testADownloadAddressGoesOutEncodedToo() throws Exception {
        File to = File.createTempFile("manual", ".pdf");
        String path = "/assets/romm/resources/roms/7/1234/manual/Some Game.pdf";
        try (Web web = new Web(x -> Web.send(x, 200, "application/pdf", new byte[]{1, 2, 3}))) {
            T.yes(RommApi.download(web.base + path, to, 5000), "the download worked");
            T.eq("GET /assets/romm/resources/roms/7/1234/manual/Some%20Game.pdf", web.asked.get(0), "what the server got");
            T.eq(3L, to.length(), "the whole body was written");
        } finally {
            to.delete();
        }
    }
}
