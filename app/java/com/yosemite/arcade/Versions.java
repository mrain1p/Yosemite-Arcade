package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Which copy of a game a tile stands for when RomM groups several (regions, revisions) into one. RomM puts one of
 * them at the head of the group; Settings, "Preferred version" names a region, and a tile of a grouped list then
 * opens the copy of that region when the head is another one. Never moved: a group whose head has the region
 * already, one the person played (their saves are on it), one they made a favorite, one they marked as the main
 * version in RomM, and the disks of one game. Only lists asked for with Library.GROUPED come here
 * (Library.Game.listed), and not favorites or a collection of theirs (swaps): a list of single files (Continue
 * playing, a game page's "Other versions") shows each file as it is.
 */
final class Versions {
    private Versions() { }

    /** The preferred region word ("USA", "Europe", "Japan", "World"), or null for RomM's own pick. Set at start and by the setting. */
    static volatile String region;

    /** The copy to open for this entry of a grouped list: its sibling as RomM lists it, or null to keep the head. */
    static JSONObject pick(JSONObject head, String region) {
        if (head == null || region == null || region.isEmpty()) return null;
        JSONArray sib = head.optJSONArray("sibling_roms");
        if (sib == null || sib.length() == 0) return null;
        JSONObject mine = head.optJSONObject("rom_user");
        boolean kept = mine != null && (mine.optBoolean("is_main_sibling") || mine.optBoolean("is_favorite")
                || !mine.isNull("last_played") && !mine.optString("last_played").isEmpty());
        JSONArray rs = head.optJSONArray("regions");
        String[] regions = new String[rs == null ? 0 : rs.length()], files = new String[sib.length()];
        boolean[] main = new boolean[sib.length()];
        for (int i = 0; i < regions.length; i++) regions[i] = rs.optString(i);
        for (int i = 0; i < files.length; i++) {
            JSONObject s = sib.optJSONObject(i);
            files[i] = s == null || s.optInt("id") <= 0 ? "" : s.optString("fs_name_no_ext");
            main[i] = s != null && s.optBoolean("is_main_sibling");
        }
        int w = choose(region, kept, regions, head.optString("fs_name_no_ext"), files, main);
        return w < 0 ? null : sib.optJSONObject(w);
    }

    /**
     * Whether a games list at this address may stand a tile for another copy than the one RomM sent: it is grouped
     * (Library.GROUPED), and it is not a list of the copies a person picked (favorites, one of their collections),
     * where the copy listed is the member and another copy is not.
     */
    static boolean swaps(String url) {
        return url != null && url.contains(Library.GROUPED)
                && !java.util.regex.Pattern.compile("(^|[?&])(favorite=true|collection_id=|smart_collection_id=)").matcher(url).find();
    }

    /**
     * The rule itself: which of the other copies (by file name) stands for the group, or -1 for the head. {@code kept}:
     * the person played the head or marked it as the main version in RomM.
     */
    static int choose(String region, boolean kept, String[] headRegions, String headFile, String[] files, boolean[] main) {
        if (region == null || region.isEmpty() || kept || files == null || files.length == 0) return -1;
        for (int i = 0; headRegions != null && i < headRegions.length; i++) if (region.equalsIgnoreCase(headRegions[i])) return -1;
        if (tagged(headFile, region)) return -1;
        int found = -1;
        for (int i = 0; i < files.length; i++) {
            if (main != null && main[i] || files[i] != null && files[i].matches(DISK)) return -1; // their own pick, or one game's disks
            if (found < 0 && tagged(files[i], region) && !unfinished(files[i])) found = i;
        }
        return found;
    }

    /** A demo, a kiosk copy, a beta, a prototype or a sample: never the copy a tile opens by itself. */
    static boolean unfinished(String file) {
        return file != null && file.matches("(?i).*[(\\[](demo|kiosk|beta|proto|prototype|sample|preview|debug)\\b[^)\\]]*[)\\]].*");
    }

    /** A file name that is one disk of a game. */
    static final String DISK = "(?i).*[(](disk|disc|side|tape) ?[0-9a-z]+.*";

    /** Whether a file name carries the region in one of its (tags): "Game (USA, Europe) (Rev 1)" has USA and Europe. */
    static boolean tagged(String file, String region) {
        if (file == null || region == null) return false;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[(\\[]([^)\\]]*)[)\\]]").matcher(file);
        while (m.find()) for (String part : m.group(1).split(",")) if (part.trim().equalsIgnoreCase(region)) return true;
        return false;
    }
}
