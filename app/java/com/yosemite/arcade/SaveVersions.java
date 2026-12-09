package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which of a game's saves are the same in-game save, and which copies a tidy-up removes (plain Java, unit-tested;
 * SaveArchives.overview reads RomM's answer and the archives' cards into it).
 *
 * Two kinds of save hold a streamed game's in-game save. A save archive ("... [dolphin 2026-12-03 17-25-33].saves.zip")
 * is filed at every quit, also without saving, and its game files are read for its card (SaveArchives.card). A RetroArch
 * game with one battery save has it filed bare instead ("<rom> [2026-12-07_09-18-28-149].srm" under the core's name),
 * only when it differs from the one RomM served at the start; its content is RomM's content_hash, known without a read.
 * But a core's first quit of a game had nothing served to compare with, so it is filed also when the game never saved:
 * the core's empty battery save or memory card ({@link #blank}, read once). Copies with the same content are one
 * in-game save, shown once, newest first, both kinds in one list.
 */
final class SaveVersions {

    private SaveVersions() { }

    /** One of RomM's saves that may hold an in-game save. */
    static final class Copy {
        int id;
        long created, updated;   // server times, ms
        boolean bare;            // a bare .srm; else a stream save archive
        String emulator = "";
        /** An archive's card ("" no game save in it, null unreadable); a bare save's content_hash ("" or null: RomM gave none). */
        String content;
        boolean picture;         // RomM lists a picture of its own with it
        boolean withState;       // a save state was filed at the same quit (SaveArchives.pairedWith)
        boolean statePicture;    // ...and that state has its picture
        boolean blank;           // a bare save read and found to hold no game save ({@link #blank}): not shown
    }

    /** One in-game save: the copies that hold the same content, newest first. */
    static final class Version {
        final List<Copy> copies = new ArrayList<>();
        boolean bare;
        Copy state;              // an archive copy filed at the same quit as a save state (shown with its picture), or null

        Copy newest() { return copies.get(0); }
    }

    /** What the game page shows and what a tidy-up would remove. */
    static final class Plan {
        final List<Version> versions = new ArrayList<>(); // newest first
        final List<Copy> spare = new ArrayList<>();
        int unread;                                       // archives whose files couldn't be read (may hold a save)
        long unreadAt;                                    // when the newest of them was written (0 none)
    }

    /**
     * When a copy's in-game save was written, what the page dates and orders it by. An archive: its quit (created_at;
     * the app writes one back onto itself only to make it the one RomM restores, StreamActivity.makeRestored). A bare
     * save: updated_at, as RomM orders them for its restore (default_save, _newest): the in-browser player writes into
     * its own row, so that row's created_at is its first save; a seat's stamped ones never change.
     */
    static long written(Copy c) { return c.bare ? Math.max(c.updated, c.created) : c.created; }

    /** The order of the page's list: written last first, then the higher id. */
    static final java.util.Comparator<Copy> NEWEST_FIRST =
            (x, y) -> written(x) != written(y) ? Long.compare(written(y), written(x)) : Integer.compare(y.id, x.id);

    /**
     * The copy whose own picture the in-game save shows, or null: none has one, or its save state's picture is shown.
     * A tidy-up keeps it: deleting a save drops its picture, and the copies later quits file of the same save get none.
     */
    static Copy picturedCopy(Version v) {
        if (v.state != null && v.state.statePicture) return null;
        for (Copy c : v.copies) if (c.picture) return c; // (newest first)
        return null;
    }

    /**
     * The bare save RomM restores for a RetroArch game when nothing is picked (handler/streaming/saves.py,
     * default_save): of every .srm of this game and person, the one written last (updated_at), then the higher id;
     * it boots when it is newer than the newest archive. null: none.
     */
    static Copy restoredBare(List<Copy> copies) {
        Copy best = null;
        for (Copy c : copies) {
            if (!c.bare) continue;
            if (best == null || c.updated > best.updated || c.updated == best.updated && c.id > best.id) best = c;
        }
        return best;
    }

    /**
     * Groups the copies (any order) into in-game saves, newest first, and works out the spare ones. restoredArchive:
     * the archive RomM restores today (0 none). keepNewest: how many in-game saves a tidy-up keeps whole (each as one
     * copy: the one holding its picture, else the newest).
     * Always kept: copies filed with a save state, the archive and the bare save RomM restores, anything unreadable,
     * and the copy holding the picture of an in-game save one of its copies stays for. An archive with no game save in
     * it goes when no save state goes with it. A bare save is never removed whole, only as a copy of the same content
     * as one that stays in the same emulator's folder (RomM keeps its own count of them).
     */
    static Plan plan(List<Copy> copies, int restoredArchive, int keepNewest) {
        Set<Integer> r = new HashSet<>();
        if (restoredArchive > 0) r.add(restoredArchive);
        return plan(copies, r, keepNewest);
    }

    /** restoredArchives: what RomM restores at the next start, one per emulator (it restores each emulator's own newest). */
    static Plan plan(List<Copy> copies, Set<Integer> restoredArchives, int keepNewest) {
        Plan p = new Plan();
        List<Copy> list = new ArrayList<>(copies);
        Collections.sort(list, NEWEST_FIRST);
        Set<Integer> keep = new HashSet<>();
        for (int id : restoredArchives) if (id > 0) keep.add(id);
        Copy bareNow = restoredBare(list);
        if (bareNow != null) keep.add(bareNow.id);
        Map<String, Version> byContent = new HashMap<>();
        for (Copy c : list) { // newest first
            if (c.bare && c.blank) continue; // the core's empty save, filed at its first quit: no save, and RomM counts it
            if (!c.bare) {
                if (c.content == null) { // unreadable: left alone
                    keep.add(c.id);
                    p.unread++;
                    p.unreadAt = Math.max(p.unreadAt, written(c));
                    continue;
                }
                if (c.content.isEmpty()) {
                    // No game save in it, only the copy of a save state. RomM keeps every such archive for good while it
                    // prunes the states themselves: once no state goes with it and the game doesn't start from it, it is spare.
                    if (!c.withState && !keep.contains(c.id)) p.spare.add(c);
                    continue;
                }
            }
            String key = !c.bare ? "zip|" + c.emulator + "|" + c.content
                    : c.content == null || c.content.isEmpty() ? "srm#" + c.id : "srm|" + c.content;
            Version v = byContent.get(key);
            if (v == null) {
                v = new Version();
                v.bare = c.bare;
                byContent.put(key, v);
                p.versions.add(v);
            }
            v.copies.add(c);
            if (!c.bare && v.state == null && c.withState) v.state = c; // (a bare save is shown with its own picture)
            if (c.withState) keep.add(c.id);
        }
        for (int i = 0; i < p.versions.size(); i++) {
            Version v = p.versions.get(i);
            Copy pictured = picturedCopy(v);
            if (v.bare) {
                // one copy in each emulator's folder: the in-browser player's own row (written in place, RomM's web
                // player reads it back) is never a spare copy of the stamped one a seat filed with the same content
                Set<String> folders = new HashSet<>();
                if (pictured != null) { keep.add(pictured.id); folders.add(pictured.emulator); }
                for (Copy c : v.copies) if (folders.add(c.emulator)) keep.add(c.id); // (newest first)
            } else if (i < keepNewest) keep.add((pictured != null ? pictured : v.newest()).id);
            else if (pictured != null) for (Copy c : v.copies) if (keep.contains(c.id)) { keep.add(pictured.id); break; }
        }
        for (Version v : p.versions) for (Copy c : v.copies) if (!keep.contains(c.id)) p.spare.add(c);
        return p;
    }

    /**
     * An archive with this card may hold a game save: it has one, or it couldn't be read (null). Only "" (a state's
     * copy alone) holds none. As plan, which keeps an unreadable one and counts it (Plan.unread).
     */
    static boolean mayHoldSave(String card) { return card == null || !card.isEmpty(); }

    /** What firstSave can't tell without a read: an archive may hold a game save (mayHoldSave), a core's first bare save isn't empty. */
    interface Reads { boolean holdsSave(Copy c); }

    /**
     * plan's first in-game save's newest copy, reading only as far as needed: newest first, a copy that needs a read is
     * read until one holds a save; past maxRead archives the rest are not read (as SaveArchives.overview's cap). Null: none.
     */
    static Copy firstSave(List<Copy> copies, int maxRead, Reads reads) {
        Set<Integer> first = firstFiled(copies);
        List<Copy> list = new ArrayList<>(copies);
        Collections.sort(list, NEWEST_FIRST);
        int read = 0;
        for (Copy c : list) {
            if (c.bare ? first.contains(c.id) && !reads.holdsSave(c) : read++ >= maxRead || !reads.holdsSave(c)) continue;
            return c;
        }
        return null;
    }

    // ---- the core's empty save, filed at its first quit -----------------------------------------------------------

    /**
     * The bare saves that may be a core's empty one (ids): the first each core (emulator) filed of this game. RomM files
     * a later one only when it differs from the one it served at that start (handler/streaming/saves.py,
     * _store_save_file with served_head), but the first had nothing to compare with.
     */
    static Set<Integer> firstFiled(List<Copy> copies) {
        Map<String, Copy> first = new HashMap<>();
        for (Copy c : copies) {
            if (!c.bare) continue;
            Copy f = first.get(c.emulator);
            if (f == null || c.created < f.created || c.created == f.created && c.id < f.id) first.put(c.emulator, c);
        }
        Set<Integer> out = new HashSet<>();
        for (Copy c : first.values()) out.add(c.id);
        return out;
    }

    /**
     * A core filed two different bare saves of this game: the later one differs from the one that start was given, so
     * one of them holds a game save. Known without a read (the game page's and Home's Resume).
     */
    static boolean changedOnce(List<Copy> copies) {
        Map<String, String> seen = new HashMap<>();
        for (Copy c : copies) {
            if (!c.bare || c.content == null || c.content.isEmpty()) continue;
            String h = seen.get(c.emulator);
            if (h == null) seen.put(c.emulator, c.content);
            else if (!h.equals(c.content)) return true;
        }
        return false;
    }

    /**
     * A battery save or memory card with no game save in it: what a core writes at a quit when the game never saved.
     * Every byte the same (most cores' empty battery RAM); a PlayStation memory card ("MC", 128 KB) with no directory
     * frame in use (0x51..0x53); mupen64plus's N64 file (EEPROM 2 KB, four Controller Paks of 32 KB, SRAM 32 KB, flash
     * 128 KB) with EEPROM, SRAM and flash each one byte throughout and no note in any pak (0x300..0x4FF zero); PC Engine
     * backup RAM ("HUBM") with no file. Anything else counts as a save (a game that writes on its first boot too).
     */
    static boolean blank(byte[] b) {
        if (b == null) return false;
        if (same(b, 0, b.length)) return true;
        if (b.length == 0x20000 && b[0] == 'M' && b[1] == 'C') {
            for (int i = 1; i < 16; i++) {
                int s = b[i * 0x80] & 0xFF;
                if (s >= 0x51 && s <= 0x53) return false;
            }
            return true;
        }
        if (b.length == 0x48800) {
            if (!same(b, 0, 0x800) || !same(b, 0x20800, 0x8000) || !same(b, 0x28800, 0x20000)) return false;
            for (int p = 0; p < 4; p++) if (!zero(b, 0x800 + p * 0x8000 + 0x300, 0x200)) return false;
            return true;
        }
        if (b.length >= 16 && b[0] == 'H' && b[1] == 'U' && b[2] == 'B' && b[3] == 'M') return zero(b, 16, b.length - 16);
        return false;
    }

    private static boolean same(byte[] b, int at, int n) {
        for (int i = at + 1; i < at + n; i++) if (b[i] != b[at]) return false;
        return true;
    }

    private static boolean zero(byte[] b, int at, int n) {
        for (int i = at; i < at + n; i++) if (b[i] != 0) return false;
        return true;
    }
}
