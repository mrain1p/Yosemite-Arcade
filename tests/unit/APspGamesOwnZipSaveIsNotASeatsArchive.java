package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * RomM 5.6's in-browser PSP emulator keeps real saves, as a zip of the game's save folders ("<rom>.zip", filed under
 * the emulator "ppsspp"; read in its source, 5.6.0-alpha.1, 2027-01-02). The game's page (tv.js) kept every .zip save
 * out of an in-browser game as a stream seat's archive, so a PSP game could never start from its own save. Where the
 * rule stands, read from the source here; the rule itself is run by tests/browser/pspsaves.mjs (node).
 */
public class APspGamesOwnZipSaveIsNotASeatsArchive {
    private static String js() throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/tv.js").toPath()), StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testASeatsArchiveIsKnownByRommsOwnMark() throws Exception {
        String js = js();
        T.yes(js.contains("var ZIP = /\\.zip$/i, SEAT_ARCHIVE = /\\.saves\\.zip$/i, BROWSER_ZIPS = { ppsspp: true };"), "the two names, and the one emulator whose zips load in the browser");
        T.yes(js.contains("return SEAT_ARCHIVE.test(name) || BROWSER_ZIPS[String(madeBy || '').toLowerCase()] !== true;"), "a zip is usable only with both: no seat mark, and made by that emulator");
    }

    public static void testBothPlacesAskTheSameRule() throws Exception {
        String pick = Src.part(js(), "  function pickUsable(cb) {", "\n  }\n  ");
        T.yes(Src.before(pick, "if (k[0] === 'save') madeBy[a.file_name] = a.emulator;", "if (!archiveSave(archive, madeBy[archive])) { finish(); return; }"),
                "RomM's pick is judged once its list of saves says who made it");
        T.yes(pick.contains("if (t && !archiveSave(r.name, madeBy[r.name]) && (!best || t > best.t))"), "and so is the save picked in place of a seat's archive");
        T.no(pick.contains("ZIP.test(r.name)"), "no zip is left out by its ending alone");
    }

    public static void testNothingIsClickedForAZipThatIsUsable() throws Exception {
        String pick = Src.part(js(), "  function pickUsable(cb) {", "\n  }\n  ");
        T.yes(Src.before(pick, "if (!archiveSave(archive, madeBy[archive])) { finish(); return; }", "u.folds[i].click();"), "RomM's own pick stands: the screen is left alone");
    }
}
