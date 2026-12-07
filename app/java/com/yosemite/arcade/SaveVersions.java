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
 * only when it changed; its content is RomM's content_hash, known without a read. Copies with the same content are one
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
    }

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
     * as one that stays (RomM keeps its own count of them).
     */
    static Plan plan(List<Copy> copies, int restoredArchive, int keepNewest) {
        Plan p = new Plan();
        List<Copy> list = new ArrayList<>(copies);
        Collections.sort(list, (x, y) -> x.created != y.created ? Long.compare(y.created, x.created) : Integer.compare(y.id, x.id));
        Set<Integer> keep = new HashSet<>();
        if (restoredArchive > 0) keep.add(restoredArchive);
        Copy bareNow = restoredBare(list);
        if (bareNow != null) keep.add(bareNow.id);
        Map<String, Version> byContent = new HashMap<>();
        for (Copy c : list) { // newest first
            if (!c.bare) {
                if (c.content == null) { keep.add(c.id); p.unread++; continue; } // unreadable: left alone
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
            if (i < keepNewest || v.bare) keep.add((pictured != null ? pictured : v.newest()).id);
            else if (pictured != null) for (Copy c : v.copies) if (keep.contains(c.id)) { keep.add(pictured.id); break; }
        }
        for (Version v : p.versions) for (Copy c : v.copies) if (!keep.contains(c.id)) p.spare.add(c);
        return p;
    }
}
