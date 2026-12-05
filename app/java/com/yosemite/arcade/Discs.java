package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which files of a game folder are its discs, and in what order: RomM's own rule (its utils/m3u.py,
 * disc_files), because RomM refuses a start disc or a swap that is not on its list. Plain strings in, positions
 * out, so it runs without a device.
 */
final class Discs {

    private Discs() { }

    /** "(Disc 2)", "(CD 2)", "(Disk 1 of 2)", "(Disc 2A)", "(Disc B)". A letter needs a space: "(CDi)" is no disc. */
    private static final Pattern TAG = Pattern.compile(
            "\\((?:disc|disk|cd|disque)(?:\\s*([0-9]+)[a-z]?|\\s+([a-z]))(?:\\s+of\\s+[0-9]+)?\\)", Pattern.CASE_INSENSITIVE);

    /** Sheets that describe a disc by pointing at track files. */
    private static final String SHEETS = " cue gdi ccd mds ";
    /** The tracks those sheets point at: with a sheet in the folder they are data, not discs. */
    private static final String TRACKS = " bin raw img sub mdf wav ogg flac mp3 ";
    /** Never a disc: the playlist itself, patches, and text that rides along. */
    private static final String NEVER = " m3u ips bps ups xdelta vcdiff ppf aps rup txt nfo ";
    private static final String NOT_GAME = " manual walkthrough screenshot soundtrack cheat patch ";

    /** Consoles whose emulator names the memory card after the file it started. */
    private static final String OWN_CARD = " psx ";

    /**
     * Whether a game of this console can be started on a later disc and still be the player's game. Not where
     * the memory card is named after the started file: a disc started on its own gets an empty card there
     * (PlayStation on a seat: "Game (Disc 2).srm" appears beside "Game.srm"). The way to another disc on such a
     * console is the emulator's own disc tray, which keeps the card and remembers the disc.
     */
    static boolean startsOnAnyDisc(String platformSlug) {
        return platformSlug == null || !in(OWN_CARD, platformSlug.toLowerCase(Locale.ROOT));
    }

    /** The disc number a file name claims (A counts as 1), or 0 when it claims none. */
    static int number(String fileName) {
        Matcher m = TAG.matcher(fileName == null ? "" : fileName);
        if (!m.find()) return 0;
        if (m.group(1) != null) {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { return 0; }
        }
        return Character.toLowerCase(m.group(2).charAt(0)) - 'a' + 1;
    }

    private static String ext(String fileName) {
        int dot = fileName == null ? -1 : fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean in(String list, String word) { return !word.isEmpty() && list.contains(" " + word + " "); }

    /**
     * The positions (in the lists given) of the files that start as a disc, in disc order: numbered discs first
     * by number, then the rest by name. categories: RomM's category per file ("game", "manual", ...), null or
     * shorter than names when unknown.
     */
    static List<Integer> order(List<String> names, List<String> categories) {
        boolean sheet = false;
        for (String n : names) if (in(SHEETS, ext(n))) sheet = true;
        final List<Integer> out = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i), e = ext(n);
            String cat = categories == null || i >= categories.size() || categories.get(i) == null ? ""
                    : categories.get(i).toLowerCase(Locale.ROOT);
            if (n == null || n.isEmpty() || in(NEVER, e) || in(NOT_GAME, cat)) continue;
            if (sheet && in(TRACKS, e)) continue;
            out.add(i);
        }
        java.util.Collections.sort(out, (a, b) -> {
            int na = number(names.get(a)), nb = number(names.get(b));
            if ((na == 0) != (nb == 0)) return na == 0 ? 1 : -1;
            if (na != nb) return na < nb ? -1 : 1;
            return names.get(a).compareTo(names.get(b));
        });
        return out;
    }

    /**
     * What tells one disc's file from the others, for a list: "Game (Europe) (Disk 02).ipf" in the folder
     * "Game (Europe)" reads "Disk 02"; "Game (Boot Disk).ipf" reads "Boot Disk". The whole file name when it
     * does not start with the game's folder name.
     */
    static String tail(String fileName, String folder) {
        if (fileName == null) return "";
        String s = fileName;
        int dot = s.lastIndexOf('.');
        if (dot > 0) s = s.substring(0, dot);
        if (folder == null || folder.isEmpty() || !s.startsWith(folder) || s.length() == folder.length()) return fileName;
        s = s.substring(folder.length()).trim();
        if (s.startsWith("(") && s.endsWith(")") && s.indexOf(')') == s.length() - 1) s = s.substring(1, s.length() - 1).trim();
        return s.isEmpty() ? fileName : s;
    }
}
