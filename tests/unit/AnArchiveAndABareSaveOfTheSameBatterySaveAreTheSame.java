package com.yosemite.arcade;

import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * SavePicture.same: a RetroArch game started from a save archive filed before RomM filed battery saves bare, quit
 * without saving in the game, files its unchanged .srm bare. Its card ("srm:<content_hash>") never equalled the
 * archive's ("saves/Game.srm:<crc>;"), so the picture went on a save that held nothing new (review of save-shots,
 * 2026-12-07). The two are now compared by the battery save's CRC-32.
 */
public class AnArchiveAndABareSaveOfTheSameBatterySaveAreTheSame {

    static final int ROM = 501, ME = 7;
    static final long CLAIM = 1_000_000_000L;
    static final byte[] BATTERY = "the game's battery save, day 4".getBytes();

    static byte[] zip(String name, byte[] content) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry(".broker-manifest.json"));
            z.write("{}".getBytes());
            z.closeEntry();
            z.putNextEntry(new ZipEntry("states/Game.state"));
            z.write("state".getBytes());
            z.closeEntry();
            z.putNextEntry(new ZipEntry(name));
            z.write(content);
            z.closeEntry();
        }
        return out.toByteArray();
    }

    static SavePicture.Save archive(int id, long created, String card) {
        SavePicture.Save s = AGamesLastPictureGoesToTheInGameSaveItFiled.save(id, ROM, ME, created, card);
        return s;
    }

    static SavePicture.Save bare(int id, long created, String crc) {
        SavePicture.Save s = AGamesLastPictureGoesToTheInGameSaveItFiled.bare(id, ME, created, "md5-" + id);
        s.crc = crc;
        return s;
    }

    /** What RomM serves: the old archive (id 1) and the bare battery save (id 2). */
    static String[] read(byte[] bareContent) throws Exception {
        byte[] archive = zip("saves/Game.srm", BATTERY);
        try (Web web = new Web(x -> Web.file(x, x.getRequestURI().getPath().contains("/saves/1/") ? archive : bareContent,
                "application/octet-stream", true))) {
            return new String[]{SaveArchives.card(web.base, 1), SavePictureUpload.crcOf(web.base, 2)};
        }
    }

    public static void testTheSameBatterySaveInAnArchiveAndBareIsNothingNew() throws Exception {
        String[] r = read(BATTERY);
        T.yes(r[0] != null && r[1] != null, "both read");
        SavePicture.Save start = archive(1, CLAIM - 60_000, r[0]), filed = bare(2, CLAIM + 30_000, r[1]);
        T.eq(Boolean.TRUE, SavePicture.same(filed, start), "the archive's .srm CRC is the bare save's");
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, Collections.singletonList(start)) != null, "so no picture");
    }

    public static void testAChangedBatterySaveIsANewSave() throws Exception {
        String[] r = read("the game's battery save, day 5".getBytes());
        SavePicture.Save start = archive(1, CLAIM - 60_000, r[0]), filed = bare(2, CLAIM + 30_000, r[1]);
        T.eq(Boolean.FALSE, SavePicture.same(filed, start), "the game saved");
        T.eq(null, SavePicture.whyNot(filed, ROM, ME, false, Collections.singletonList(start)), "so it gets the picture");
    }

    public static void testAnArchiveWithoutAGameSaveIsAnotherSave() {
        SavePicture.Save start = archive(1, CLAIM - 60_000, ""), filed = bare(2, CLAIM + 30_000, "1a2b");
        T.eq(Boolean.FALSE, SavePicture.same(filed, start), "nothing saved before, a battery save now");
    }

    public static void testWhatCantBeComparedGetsNoPicture() {
        SavePicture.Save two = archive(1, CLAIM - 60_000, "saves/Game.srm:1a2b;saves/Game.rtc2:3c;");
        SavePicture.Save filed = bare(2, CLAIM + 30_000, "1a2b");
        T.eq(null, SavePicture.same(filed, two), "an archive with more than the battery save");
        SavePicture.Save one = archive(3, CLAIM - 60_000, "saves/Game.srm:1a2b;");
        SavePicture.Save unread = bare(4, CLAIM + 30_000, null);
        T.eq(null, SavePicture.same(unread, one), "the bare save couldn't be read");
        T.yes(SavePicture.whyNot(unread, ROM, ME, false, Collections.singletonList(one)) != null, "not known: no picture");
    }

    public static void testTwoBareSavesStillCompareByRommsHash() {
        SavePicture.Save a = AGamesLastPictureGoesToTheInGameSaveItFiled.bare(5, ME, CLAIM - 60_000, "h1");
        SavePicture.Save b = AGamesLastPictureGoesToTheInGameSaveItFiled.bare(6, ME, CLAIM + 30_000, "h1");
        T.eq(Boolean.TRUE, SavePicture.same(b, a), "same content_hash");
    }
}
