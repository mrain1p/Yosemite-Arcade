package com.yosemite.arcade;

import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * SaveArchives.card: two stream save archives hold the same in-game save exactly when the game's own files in them
 * have the same names and checksums, whatever else differs.
 * Incident (0.26.7, 2026-12-04): RomM files an archive on EVERY quit and its content_hash differs every time
 * (GameCube SRAM.raw, the manifest and a state copy change per run), so the "newer in-game save" warning always
 * fired. Pikmin 2 had 26 archives that were 8 real saves.
 */
public final class SameSaveFilesMeanSameCard {

    /** A zip as the stream server makes them: name -> content. */
    private static byte[] zip(Map<String, String> files) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> f : files.entrySet()) {
                z.putNextEntry(new ZipEntry(f.getKey()));
                z.write(f.getValue().getBytes("UTF-8"));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /** One quit of a GameCube game: the memory card file, plus everything that changes on every run. */
    private static Map<String, String> quit(String memoryCard, String run) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put(".broker-manifest.json", "{\"exported\":\"" + run + "\"}");
        f.put("GC/SRAM.raw", "clock " + run);
        f.put("GC/USA/Card A/01-GP2E-PIKMIN2_SAVEDATA.gci", memoryCard);
        f.put("StateSaves/GP2E01.s01", "state " + run);
        return f;
    }

    /** card() for archive `id` when RomM serves these bytes for every save. */
    private static String cardOf(byte[] archive, int id, boolean ranges) throws Exception {
        try (Web web = new Web(x -> Web.file(x, archive, "application/zip", ranges))) {
            return SaveArchives.card(web.base, id);
        }
    }

    public static void testTwoQuitsWithoutSavingInTheGameAreTheSameCard() throws Exception {
        String monday = cardOf(zip(quit("day 4", "run 1")), 1, true);
        String tuesday = cardOf(zip(quit("day 4", "run 2")), 2, true);
        T.yes(monday != null && !monday.isEmpty(), "the card is read");
        T.eq(monday, tuesday, "only SRAM, the manifest and the state copy differ");
    }

    public static void testSavingInTheGameMakesAnotherCard() throws Exception {
        String before = cardOf(zip(quit("day 4", "run 1")), 3, true);
        String after = cardOf(zip(quit("day 5", "run 1")), 4, true);
        T.no(before.equals(after), "the memory card file changed, so it's another in-game save");
    }

    public static void testTheCardNamesTheGameFilesOnly() throws Exception {
        String card = cardOf(zip(quit("day 4", "run 1")), 5, true);
        T.yes(card.startsWith("GC/USA/Card A/01-GP2E-PIKMIN2_SAVEDATA.gci:") && card.endsWith(";"), "name:crc; of the memory card file, got " + card);
        T.eq(1, card.split(";").length, "one game file in this archive");
    }

    public static void testTheOrderOfFilesInTheArchiveDoesNotMatter() throws Exception {
        Map<String, String> ab = new LinkedHashMap<>(), ba = new LinkedHashMap<>();
        ab.put("saves/a.srm", "A"); ab.put("saves/b.srm", "B");
        ba.put("saves/b.srm", "B"); ba.put("saves/a.srm", "A");
        T.eq(cardOf(zip(ab), 6, true), cardOf(zip(ba), 7, true), "sorted by name");
    }

    public static void testAnArchiveWithOnlyAStateCopyHasAnEmptyCard() throws Exception {
        Map<String, String> f = new LinkedHashMap<>();
        f.put(".broker-manifest.json", "{}");
        f.put("states/Battle City.state", "state");
        T.eq("", cardOf(zip(f), 8, true), "no game save in it (the game page leaves such archives alone)");
    }

    public static void testAServerThatSendsTheWholeFileIsFineToo() throws Exception {
        byte[] archive = zip(quit("day 4", "run 1"));
        T.eq(cardOf(archive, 9, true), cardOf(archive, 10, false), "200 with everything instead of 206 with the end");
    }

    /** The file list of a big archive starts before the last 64 KB: it is fetched with a second, exact request. */
    public static void testAFileListLongerThanTheTailIsFetchedOnItsOwn() throws Exception {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("saves/Big Game.srm", "battery save");
        for (int i = 0; i < 1500; i++) f.put("states/slot-" + i + "-with-a-long-name-to-fill-the-list.state", "s" + i);
        byte[] archive = zip(f);
        Map<String, String> small = new LinkedHashMap<>();
        small.put("saves/Big Game.srm", "battery save");
        try (Web web = new Web(x -> Web.file(x, archive, "application/zip", true))) {
            String card = SaveArchives.card(web.base, 11);
            T.eq(cardOf(zip(small), 12, true), card, "same game file as the small archive");
            T.eq(2, web.asked.size(), "requests");
            T.yes(web.asked.get(0).endsWith("Range: bytes=-65536"), "first the last 64 KB, was " + web.asked.get(0));
            T.yes(web.asked.get(1).matches(".* Range: bytes=\\d+-\\d+"), "then exactly the file list, was " + web.asked.get(1));
        }
    }

    public static void testACardIsReadOncePerArchive() throws Exception {
        byte[] archive = zip(quit("day 4", "run 1"));
        try (Web web = new Web(x -> Web.file(x, archive, "application/zip", true))) {
            String first = SaveArchives.card(web.base, 13);
            String again = SaveArchives.card(web.base, 13);
            T.eq(first, again, "same answer");
            T.eq(1, web.asked.size(), "archives never change in place: one download");
            T.eq("GET /api/saves/13/content Range: bytes=-65536", web.asked.get(0), "what was asked");
        }
    }

    public static void testSomethingThatIsNotAnArchiveHasNoCard() throws Exception {
        T.eq(null, cardOf("<html>not a zip</html>".getBytes("UTF-8"), 14, true), "unreadable = null, never \"\"");
    }

    /** A failed read must not stick: null is not remembered, so the next try can succeed. */
    public static void testAFailedReadIsTriedAgain() throws Exception {
        byte[] archive = zip(quit("day 4", "run 1"));
        final boolean[] up = {false};
        try (Web web = new Web(x -> { if (up[0]) Web.file(x, archive, "application/zip", true); else Web.send(x, 503, "text/plain", "busy".getBytes()); })) {
            T.eq(null, SaveArchives.card(web.base, 15), "RomM was busy");
            up[0] = true;
            T.yes(SaveArchives.card(web.base, 15) != null, "read on the next try");
        }
    }
}
