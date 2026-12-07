package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * Which in-game save gets the game's last picture after a streamed game, and whether it gets one (plain Java,
 * unit-tested; SavePictureUpload asks RomM and uploads, FrameGrab keeps the picture).
 *
 * What a game's end files: a save archive at every quit (Quit without saving too), or, for a RetroArch game with one
 * battery save, that save bare: "<game> [2026-12-07_09-18-28-149].srm" under the core's name (emulator "mesen"), only
 * when it differs from the last one RomM serves. RomM gives neither a picture: only save states get one. RomM shows a
 * screenshot with a save when the screenshot is the same game's and person's and is named like the save without its
 * extension (Save.screenshot: rom_id, user_id, file_name_no_ext). So the save this game filed gets the picture under
 * that name, and only when the game really saved something new in it (the game's own save files, or the bare save's
 * content_hash, differ from every save it may have started with), it has no picture yet and, for an archive, no save
 * state with a picture was made with it (Save and quit's state has its own, and the game page shows the archive with
 * it). A bare save is never shown with a state, so it gets the picture all the same.
 */
final class SavePicture {

    private SavePicture() { }

    /** One of RomM's saves, as far as this needs it (SavePictureUpload reads it from RomM's answer). */
    static final class Save {
        int id, rom, user;
        String name = "", stem = "", emulator = "", hash = "";
        long created, updated;   // server times, ms
        boolean archive;         // a stream save archive (.saves.zip, on disk), not an in-browser game's save
        boolean bare;            // a bare .srm (on disk): the one battery save a RetroArch game's end filed (or an in-browser one)
        boolean picture;         // RomM lists a screenshot with it
        String card;             // the game's own save files in it (SaveArchives.card, bareCard): "" none, null not read or unreadable
        String crc;              // a bare save's CRC-32 (hex, as in an archive's card), to compare it with an archive; null not read
    }

    /** RetroArch: its bare saves are filed under the core's name, not the emulator's. */
    static final String RETROARCH = "retroarch";

    /** A bare save's card: its content (RomM's content_hash); null when RomM gave none. */
    static String bareCard(Save s) { return s == null || s.hash == null || s.hash.isEmpty() ? null : "srm:" + s.hash; }

    /** One of RomM's save states: when it was made, by which emulator, and whether it has its picture. */
    static final class State {
        long created;
        String emulator = "";
        boolean picture;
    }

    /** A save state belongs to the archive filed this long before or after it (as SaveArchives.pairedWith). */
    static final long PAIR_BEFORE_MS = 5_000, PAIR_AFTER_MS = 60_000;

    /** Characters RomM takes out of an uploaded file's name (utils.filesystem.sanitize_filename). */
    private static final String RENAMED = "\\/:|*?\"<>";

    /**
     * The save this game's end filed: a save of this game, this person's, of the game's emulator, filed at or after the
     * claim and before the next claim of the same game (until; 0 none known: that one's end files its own), RomM's own
     * clock on all three; the newest such. null: none (yet).
     */
    static Save filed(List<Save> saves, int rom, int me, long claimed, long until, String emulator) {
        if (claimed <= 0) return null;
        Save best = null;
        for (Save s : saves) {
            if (!mine(s, rom, me, emulator) || s.created < claimed || until > claimed && s.created >= until) continue;
            if (best == null || s.created > best.created || s.created == best.created && s.id > best.id) best = s;
        }
        return best;
    }

    /** The save a game started with isn't known (a game gone back into that another device started): StreamSession.startSave. */
    static final int START_UNKNOWN = -1;

    /**
     * The saves the game may have started with, of the archives filed before the claim: the one picked for it (any
     * time), the one RomM restores when nothing is picked (written last, then the higher id: SaveArchives.restored)
     * and the one filed last. The same save once. null: picked is START_UNKNOWN, so they aren't known.
     */
    static List<Save> before(List<Save> saves, int rom, int me, int picked, long claimed, String emulator) {
        if (picked == START_UNKNOWN) return null;
        Save chosen = null, restored = null, latest = null;
        for (Save s : saves) {
            if (!mine(s, rom, me, emulator)) continue;
            if (picked > 0 && s.id == picked) chosen = s;
            if (claimed <= 0 || s.created >= claimed) continue;
            if (restored == null || s.updated > restored.updated || s.updated == restored.updated && s.id > restored.id) restored = s;
            if (latest == null || s.created > latest.created || s.created == latest.created && s.id > latest.id) latest = s;
        }
        List<Save> out = new ArrayList<>();
        for (Save s : new Save[]{chosen, restored, latest}) if (s != null && !out.contains(s)) out.add(s);
        return out;
    }

    /**
     * A save state with its picture was made at the same quit as this archive (Save and quit), so the game page shows
     * the archive with that picture (SaveArchives.picture). Never for a bare save: the game page shows one with its own
     * picture, never a state's (SaveVersions), and RomM matches a save's picture by name only.
     */
    static boolean pictureStateWith(Save filed, List<State> states) {
        if (filed == null || filed.bare || filed.created <= 0) return false;
        String emu = filed.emulator;
        for (State st : states) {
            if (st == null || !st.picture || st.created <= 0) continue;
            if (!emu.isEmpty() && !st.emulator.isEmpty() && !emu.equalsIgnoreCase(st.emulator)) continue;
            long gap = filed.created - st.created;
            if (gap >= -PAIR_BEFORE_MS && gap <= PAIR_AFTER_MS) return true;
        }
        return false;
    }

    /**
     * What is known before the save's files are read: why the archive this game filed gets no picture, in plain words
     * for the event log; null when it may (whyNot decides).
     */
    static String whyNotSave(Save filed, int rom, int me, boolean pictureState) {
        if (filed == null) return "no save came from this game";
        if (filed.user != me) return "it is someone else's save";
        if (filed.rom != rom) return "it is another game's save";
        if (!filed.archive && !filed.bare) return "it is not a save the stream server filed";
        if (filed.picture) return "it has a picture already";
        if (pictureState) return "the save state made with it has its picture";
        if (filed.stem.isEmpty()) return "RomM gave it no name a picture can match";
        for (int i = 0; i < filed.stem.length(); i++)
            if (RENAMED.indexOf(filed.stem.charAt(i)) >= 0) return "RomM would rename its picture, so the two wouldn't match";
        return null;
    }

    /**
     * Why the archive this game filed gets no picture; null: it gets this game's picture. before: the saves the game
     * may have started with (before()), their cards read; null not known. A card equal to one of theirs: the game saved
     * nothing new.
     */
    static String whyNot(Save filed, int rom, int me, boolean pictureState, List<Save> before) {
        String why = whyNotSave(filed, rom, me, pictureState);
        if (why != null) return why;
        if (before == null) return "the game was started on another device, so the save it started with isn't known";
        if (filed.card == null) return "its files couldn't be read";
        if (filed.card.isEmpty()) return "the game's own save isn't in it";
        for (Save b : before) {
            if (b.card == null) return "the save the game started with couldn't be read, so it isn't known whether the game saved";
            Boolean same = same(filed, b);
            if (same == null) return "the save the game started with can't be compared with it, so it isn't known whether the game saved";
            if (same) return "nothing was saved in the game";
        }
        return null;
    }

    /**
     * Whether two saves, their cards read, hold the same game save: TRUE, FALSE, or null not known. Two archives or two
     * bare saves compare their cards. An archive (a RetroArch game's, filed before RomM filed bare saves) and a bare
     * save compare the archive's one battery save (.srm) with the bare save's CRC-32; an archive with no game save in
     * it is another save than any bare one, and one with other game files is not comparable.
     */
    static Boolean same(Save a, Save b) {
        if (a.card == null || b.card == null) return null;
        if (a.bare == b.bare) return a.card.equals(b.card);
        Save archive = a.bare ? b : a, bare = a.bare ? a : b;
        if (archive.card.isEmpty()) return false;
        String srm = soleSrm(archive.card);
        if (srm == null || bare.crc == null) return null;
        return srm.equalsIgnoreCase(bare.crc);
    }

    /** An archive's card that is one battery save ("saves/Game.srm:1a2b3c;"): its CRC-32 (hex); else null. */
    static String soleSrm(String card) {
        String[] files = card.split(";");
        if (files.length != 1) return null;
        int colon = files[0].lastIndexOf(':');
        if (colon <= 0 || !files[0].substring(0, colon).toLowerCase(java.util.Locale.ROOT).endsWith(".srm")) return null;
        return files[0].substring(colon + 1);
    }

    /** The picture's file name: the save's own name without its extension, so RomM shows the two together. */
    static String pictureName(Save s) { return s.stem + ".jpg"; }

    /**
     * A save a game's end files, of this game, this person's: an archive of that emulator, or a bare save of a
     * RetroArch game (any core). "" or unknown emulator on either side: any.
     */
    private static boolean mine(Save s, int rom, int me, String emulator) {
        if (s == null || s.rom != rom || s.user != me) return false;
        boolean any = emulator == null || emulator.isEmpty();
        if (s.bare) return any || RETROARCH.equalsIgnoreCase(emulator);
        return s.archive && (any || s.emulator.isEmpty() || emulator.equals(s.emulator));
    }
}
