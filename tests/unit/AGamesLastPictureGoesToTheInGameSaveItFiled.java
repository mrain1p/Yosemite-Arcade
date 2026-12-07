package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * SavePicture: after a streamed game, the game's last picture goes to the in-game save that game filed, and only when
 * the game really saved something new in it, nobody's picture is there yet, and no save state with a picture was made
 * with it. Measured on the server 2026-12-07: in-game saves the stream seats pull after a game never had a picture
 * (Eden 0/34, RetroArch GBA 0/87, Dolphin 0/68), so their tiles on the game page were a grey floppy.
 */
public class AGamesLastPictureGoesToTheInGameSaveItFiled {

    static final int ROM = 501, ME = 7, OTHER = 9;
    static final long CLAIM = 1_000_000_000L;   // RomM's claim time of the game (ms)

    static SavePicture.Save save(int id, int rom, int user, long created, String card) {
        SavePicture.Save s = new SavePicture.Save();
        s.id = id;
        s.rom = rom;
        s.user = user;
        s.created = created;
        s.updated = created;
        s.emulator = "retroarch";
        s.name = "Game [retroarch " + id + "].saves.zip";
        s.stem = "Game [retroarch " + id + "]";
        s.archive = true;
        s.card = card;
        return s;
    }

    static SavePicture.State state(long created, boolean picture) {
        SavePicture.State st = new SavePicture.State();
        st.created = created;
        st.emulator = "retroarch";
        st.picture = picture;
        return st;
    }

    // ---- which save ------------------------------------------------------------------------------

    public static void testTheArchiveFiledAfterTheClaimIsTheOne() {
        SavePicture.Save old = save(1, ROM, ME, CLAIM - 3_600_000, "a"), mine = save(2, ROM, ME, CLAIM + 600_000, "b");
        T.eq(2, SavePicture.filed(Arrays.asList(old, mine), ROM, ME, CLAIM, 0, "retroarch").id, "the quit's archive, not the one before");
    }

    public static void testNothingFiledYetIsNone() {
        SavePicture.Save old = save(1, ROM, ME, CLAIM - 60_000, "a");
        T.eq(null, SavePicture.filed(Collections.singletonList(old), ROM, ME, CLAIM, 0, "retroarch"), "only an archive from before the game");
    }

    public static void testAnotherPersonsSaveIsNeverTheOne() {
        SavePicture.Save theirs = save(3, ROM, OTHER, CLAIM + 60_000, "b");
        T.eq(null, SavePicture.filed(Collections.singletonList(theirs), ROM, ME, CLAIM, 0, "retroarch"), "someone else's save");
        T.yes(SavePicture.whyNotSave(theirs, ROM, ME, false) != null, "and never decided for, either");
    }

    public static void testAnotherGamesOrAnInBrowserSaveIsNeverTheOne() {
        SavePicture.Save other = save(4, ROM + 1, ME, CLAIM + 60_000, "b");
        SavePicture.Save srm = save(5, ROM, ME, CLAIM + 60_000, "b");
        srm.archive = false;
        T.eq(null, SavePicture.filed(Arrays.asList(other, srm), ROM, ME, CLAIM, 0, "retroarch"), "another game's, an in-browser .srm");
    }

    public static void testAnotherEmulatorsArchiveIsNotThisGames() {
        SavePicture.Save dolphin = save(6, ROM, ME, CLAIM + 60_000, "b");
        dolphin.emulator = "dolphin";
        T.eq(null, SavePicture.filed(Collections.singletonList(dolphin), ROM, ME, CLAIM, 0, "retroarch"), "another emulator");
        T.eq(6, SavePicture.filed(Collections.singletonList(dolphin), ROM, ME, CLAIM, 0, "").id, "emulator not known: any");
    }

    public static void testTheNewestOfTwoFiledAfterTheClaim() {
        SavePicture.Save a = save(7, ROM, ME, CLAIM + 60_000, "b"), b = save(8, ROM, ME, CLAIM + 61_000, "c");
        T.eq(8, SavePicture.filed(Arrays.asList(b, a), ROM, ME, CLAIM, 0, "retroarch").id, "the newest");
    }

    /**
     * The player quits, starts the game again at once and quits that within a minute: the first end's job, still
     * looking, never takes the second game's save for its own (review of save-shots, 2026-12-07).
     */
    public static void testASaveFiledAfterTheNextClaimIsThatGamesNotThisOnes() {
        long again = CLAIM + 700_000;
        SavePicture.Save mine = save(15, ROM, ME, CLAIM + 650_000, "b"), next = save(16, ROM, ME, again + 40_000, "c");
        T.eq(15, SavePicture.filed(Arrays.asList(mine, next), ROM, ME, CLAIM, again, "retroarch").id, "this game's, not the next one's");
        T.eq(null, SavePicture.filed(Collections.singletonList(next), ROM, ME, CLAIM, again, "retroarch"), "only the next game's: none");
        T.eq(16, SavePicture.filed(Collections.singletonList(next), ROM, ME, again, 0, "retroarch").id, "it is the next game's own");
    }

    public static void testTheNextClaimOfTheSameGameIsRemembered() {
        int rom = 90_501;
        SavePictureUpload.claimed(rom, CLAIM);
        SavePictureUpload.claimed(rom, CLAIM + 300_000);
        SavePictureUpload.claimed(rom + 1, CLAIM + 120_000);
        T.eq(CLAIM + 300_000, SavePictureUpload.nextClaim(rom, CLAIM), "the same game's next claim, not another game's");
        T.eq(0L, SavePictureUpload.nextClaim(rom, CLAIM + 300_000), "none after the last");
    }

    public static void testAnUnknownClaimFindsNothing() {
        SavePicture.Save s = save(9, ROM, ME, CLAIM + 60_000, "b");
        T.eq(null, SavePicture.filed(Collections.singletonList(s), ROM, ME, 0, 0, "retroarch"), "no claim time: nothing is taken for the game's");
    }

    public static void testTheGameStartedWithThePickedTheRestoredOrTheLatest() {
        SavePicture.Save picked = save(10, ROM, ME, CLAIM - 9_000_000, "p");
        SavePicture.Save rewritten = save(11, ROM, ME, CLAIM - 8_000_000, "r");
        rewritten.updated = CLAIM - 10_000;                   // written last: what RomM restores
        SavePicture.Save last = save(12, ROM, ME, CLAIM - 3_000_000, "l");
        SavePicture.Save filed = save(13, ROM, ME, CLAIM + 60_000, "n");
        List<SavePicture.Save> all = Arrays.asList(picked, rewritten, last, filed);
        List<Integer> ids = new ArrayList<>();
        for (SavePicture.Save s : SavePicture.before(all, ROM, ME, 10, CLAIM, "retroarch")) ids.add(s.id);
        T.eq(Arrays.asList(10, 11, 12), ids, "picked, restored, latest: the new one never among them");
        ids.clear();
        for (SavePicture.Save s : SavePicture.before(all, ROM, ME, 0, CLAIM, "retroarch")) ids.add(s.id);
        T.eq(Arrays.asList(11, 12), ids, "nothing picked");
    }

    /**
     * Gone back into a game another device started from an older in-game save X: which save it started with isn't
     * known here, and the restored and latest ones may not be X, so a quit without saving would look like a new save
     * (review of save-shots, 2026-12-07). Nothing is decided: no picture.
     */
    public static void testAGameStartedElsewhereGetsNoPictureSinceItsStartIsntKnown() {
        SavePicture.Save x = save(17, ROM, ME, CLAIM - 9_000_000, "x"), last = save(18, ROM, ME, CLAIM - 60_000, "l");
        SavePicture.Save filed = save(19, ROM, ME, CLAIM + 600_000, "x");
        List<SavePicture.Save> all = Arrays.asList(x, last, filed);
        T.eq(null, SavePicture.before(all, ROM, ME, SavePicture.START_UNKNOWN, CLAIM, "retroarch"), "not known");
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, null) != null, "so no picture");
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, SavePicture.before(all, ROM, ME, 17, CLAIM, "retroarch")) != null,
                "with the start known (this device's note), the same files as X: nothing saved");
    }

    public static void testTheSameSaveIsListedOnce() {
        SavePicture.Save only = save(14, ROM, ME, CLAIM - 60_000, "a");
        T.eq(1, SavePicture.before(Collections.singletonList(only), ROM, ME, 14, CLAIM, "retroarch").size(), "picked, restored and latest at once");
    }

    // ---- whether it gets the picture ------------------------------------------------------------------

    public static void testANewInGameSaveGetsThePicture() {
        SavePicture.Save start = save(20, ROM, ME, CLAIM - 60_000, "card:1");
        SavePicture.Save filed = save(21, ROM, ME, CLAIM + 600_000, "card:2");
        T.eq(null, SavePicture.whyNot(filed, ROM, ME, false, Collections.singletonList(start)), "the game's own save files changed");
        T.eq("Game [retroarch 21].jpg", SavePicture.pictureName(filed), "named like the save, so RomM shows them together");
    }

    public static void testTheFirstSaveEverGetsThePicture() {
        SavePicture.Save filed = save(22, ROM, ME, CLAIM + 600_000, "card:1");
        T.eq(null, SavePicture.whyNot(filed, ROM, ME, false, new ArrayList<>()), "nothing before it");
    }

    public static void testQuitWithoutSavingInTheGameGetsNone() {
        SavePicture.Save start = save(23, ROM, ME, CLAIM - 60_000, "card:1");
        SavePicture.Save filed = save(24, ROM, ME, CLAIM + 600_000, "card:1");
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, Collections.singletonList(start)) != null,
                "the archive every quit files, with the same game save as the start");
    }

    public static void testAnArchiveWithoutTheGamesOwnSaveGetsNone() {
        SavePicture.Save filed = save(25, ROM, ME, CLAIM + 600_000, "");
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, new ArrayList<>()) != null, "a state copy and settings only");
    }

    public static void testAnythingUnreadableGetsNone() {
        SavePicture.Save filed = save(26, ROM, ME, CLAIM + 600_000, null);
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, new ArrayList<>()) != null, "its own files unread");
        SavePicture.Save start = save(27, ROM, ME, CLAIM - 60_000, null);
        SavePicture.Save filed2 = save(28, ROM, ME, CLAIM + 600_000, "card:2");
        T.yes(SavePicture.whyNot(filed2, ROM, ME, false, Collections.singletonList(start)) != null, "the start unread: not known it saved");
    }

    public static void testAnExistingPictureIsNeverReplaced() {
        SavePicture.Save filed = save(29, ROM, ME, CLAIM + 600_000, "card:2");
        filed.picture = true;
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, new ArrayList<>()) != null, "it has one");
    }

    public static void testSaveAndQuitsStateKeepsThePicture() {
        SavePicture.Save filed = save(30, ROM, ME, CLAIM + 600_000, "card:2");
        List<SavePicture.State> states = Arrays.asList(state(CLAIM + 598_000, true));
        T.yes(SavePicture.pictureStateWith(filed, states), "a state with its picture made at the same quit");
        T.yes(SavePicture.whyNot(filed, ROM, ME, true, new ArrayList<>()) != null, "so the archive is left alone");
    }

    public static void testAStateWithoutAPictureOrFromAnotherQuitDoesntCount() {
        SavePicture.Save filed = save(31, ROM, ME, CLAIM + 600_000, "card:2");
        T.no(SavePicture.pictureStateWith(filed, Arrays.asList(state(CLAIM + 598_000, false))), "the state has no picture");
        T.no(SavePicture.pictureStateWith(filed, Arrays.asList(state(CLAIM - 3_600_000, true))), "a state of another quit");
        T.no(SavePicture.pictureStateWith(filed, Arrays.asList(state(CLAIM + 600_000 + 10_000, true))), "made well after this archive");
    }

    public static void testANameRomMWouldChangeGetsNone() {
        SavePicture.Save filed = save(32, ROM, ME, CLAIM + 600_000, "card:2");
        filed.stem = "Zelda: A Link [retroarch 32]";
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, new ArrayList<>()) != null, "RomM turns ':' into '-' in the picture's name");
        filed.stem = "";
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, new ArrayList<>()) != null, "no name to match");
    }

    // ---- a RetroArch game's bare battery save (RomM files it as "<game> [stamp].srm" under the core) ------------

    static SavePicture.Save bare(int id, int user, long created, String hash) {
        SavePicture.Save s = save(id, ROM, user, created, null);
        s.archive = false;
        s.bare = true;
        s.emulator = "mesen";
        s.name = "Legend of Zelda, The (USA) [2026-12-07_09-18-28-" + id + "].srm";
        s.stem = "Legend of Zelda, The (USA) [2026-12-07_09-18-28-" + id + "]";
        s.hash = hash;
        s.card = SavePicture.bareCard(s);
        return s;
    }

    public static void testARetroArchGamesBareSaveIsTheOne() {
        SavePicture.Save old = bare(40, ME, CLAIM - 3_600_000, "h1"), mine = bare(41, ME, CLAIM + 30_000, "h2");
        T.eq(41, SavePicture.filed(Arrays.asList(old, mine), ROM, ME, CLAIM, 0, "retroarch").id, "filed under the core's name, still the game's");
        T.eq(null, SavePicture.filed(Arrays.asList(old, mine), ROM, ME, CLAIM, 0, "dolphin"), "only RetroArch files bare saves");
        T.eq(null, SavePicture.filed(Collections.singletonList(bare(42, OTHER, CLAIM + 30_000, "h2")), ROM, ME, CLAIM, 0, "retroarch"),
                "never someone else's");
    }

    public static void testANewBareSaveGetsThePictureNamedLikeIt() {
        SavePicture.Save start = bare(43, ME, CLAIM - 60_000, "h1"), filed = bare(44, ME, CLAIM + 30_000, "h2");
        T.eq(null, SavePicture.whyNot(filed, ROM, ME, false, Collections.singletonList(start)), "its content differs from the start's");
        T.eq("Legend of Zelda, The (USA) [2026-12-07_09-18-28-44].jpg", SavePicture.pictureName(filed), "RomM's file_name_no_ext + .jpg");
    }

    public static void testABareSaveLikeTheStartGetsNone() {
        SavePicture.Save start = bare(45, ME, CLAIM - 60_000, "h1"), filed = bare(46, ME, CLAIM + 30_000, "h1");
        T.yes(SavePicture.whyNot(filed, ROM, ME, false, Collections.singletonList(start)) != null, "the same battery save as the start");
        SavePicture.Save noHash = bare(47, ME, CLAIM + 30_000, "");
        T.yes(SavePicture.whyNot(noHash, ROM, ME, false, new ArrayList<>()) != null, "RomM gave no content hash: not known");
    }

    /**
     * Save and quit of a RetroArch game files the changed .srm bare plus a state with its picture. Nothing shows the
     * .srm with that state (the game page pairs archives only, RomM matches a save's picture by name), so the .srm
     * gets the picture too (review of save-shots, 2026-12-07: it was left without one).
     */
    public static void testABareSaveGetsThePictureEvenWithSaveAndQuitsState() {
        SavePicture.Save start = bare(49, ME, CLAIM - 60_000, "h1"), filed = bare(48, ME, CLAIM + 30_000, "h2");
        boolean paired = SavePicture.pictureStateWith(filed, Arrays.asList(state(CLAIM + 29_000, true)));
        T.no(paired, "a bare save is never paired with a state");
        T.eq(null, SavePicture.whyNot(filed, ROM, ME, paired, Collections.singletonList(start)), "so it gets the picture");
    }

    public static void testNoSaveFromThisGameGetsNone() {
        T.yes(SavePicture.whyNot(null, ROM, ME, false, new ArrayList<>()) != null, "nothing filed");
    }
}
