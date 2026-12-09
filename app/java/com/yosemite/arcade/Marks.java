package com.yosemite.arcade;

import java.util.List;
import java.util.Locale;

/**
 * A game's regions and languages in the app's words, one way on every screen: a region's flag (Home's tiles, the
 * library's hero, the marks on covers, the game page), the marks a game from RomM's lists carries
 * ("🇺🇸 🇪🇺 · En Fr", Library.Game.marks), the short line under a cover ("🇺🇸 EN +1") and the game page's marks, each
 * as the cover-language setting (UiPrefs.LANG_*) wants them. Plain Java (tests).
 */
final class Marks {

    private Marks() { }

    /** A region as RomM writes it (or its code) and its country's two letters. */
    private static final String[][] FLAGS = {
            {"usa", "US"}, {"us", "US"}, {"europe", "EU"}, {"eu", "EU"}, {"japan", "JP"}, {"jp", "JP"}, {"australia", "AU"},
            {"brazil", "BR"}, {"canada", "CA"}, {"china", "CN"}, {"france", "FR"}, {"germany", "DE"}, {"italy", "IT"},
            {"korea", "KR"}, {"netherlands", "NL"}, {"spain", "ES"}, {"sweden", "SE"}, {"uk", "GB"}, {"united kingdom", "GB"},
            {"russia", "RU"}, {"taiwan", "TW"}, {"hong kong", "HK"}, {"mexico", "MX"}, {"poland", "PL"}, {"portugal", "PT"},
            {"denmark", "DK"}, {"norway", "NO"}, {"finland", "FI"}, {"greece", "GR"}, {"india", "IN"}, {"belgium", "BE"},
            {"austria", "AT"}, {"switzerland", "CH"},
    };

    /** A region's flag: its country in regional indicator letters, a globe for World, Asia or Latin America, "" for none. */
    static String flag(String region) {
        String low = region == null ? "" : region.trim().toLowerCase(Locale.ROOT);
        if (low.isEmpty()) return "";
        if (low.equals("world")) return "🌍";
        if (low.equals("asia")) return "🌏";
        if (low.contains("latin")) return "🌎";
        for (String[] f : FLAGS) if (f[0].equals(low)) {
            return new String(Character.toChars(0x1F1E6 + f[1].charAt(0) - 'A')) + new String(Character.toChars(0x1F1E6 + f[1].charAt(1) - 'A'));
        }
        return "";
    }

    /** "English" or "En" or "en" -> "EN" ("" for nothing, or JSON's null as text). */
    static String langCode(String v) {
        v = v == null ? "" : v.trim();
        if (v.isEmpty() || "null".equals(v)) return "";
        return (v.length() >= 2 ? v.substring(0, 2) : v).toUpperCase(Locale.ROOT);
    }

    /**
     * A game's marks from RomM's regions and languages: "🇺🇸 🇪🇺 · En Fr". Up to three regions (a flag, else the name's
     * first three letters), " · ", up to three languages as two letters ("English" -> "En") and "+N" for the rest.
     */
    static String of(List<String> regions, List<String> languages) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; regions != null && i < regions.size() && i < 3; i++) {
            String r = regions.get(i) == null ? "" : regions.get(i).trim();
            if (r.isEmpty()) continue;
            String mark = flag(r);
            if (sb.length() > 0) sb.append(' ');
            sb.append(!mark.isEmpty() ? mark : r.length() > 3 ? r.substring(0, 3) : r);
        }
        StringBuilder l = new StringBuilder();
        for (int i = 0; languages != null && i < languages.size() && i < 3; i++) {
            String v = languages.get(i) == null ? "" : languages.get(i).trim();
            if (v.length() > 2) v = v.substring(0, 1).toUpperCase(Locale.ROOT) + v.substring(1, 2).toLowerCase(Locale.ROOT); // English -> En
            if (!v.isEmpty()) l.append(l.length() > 0 ? " " : "").append(v);
        }
        if (languages != null && languages.size() > 3) l.append(" +").append(languages.size() - 3);
        if (l.length() > 0) sb.append(sb.length() > 0 ? " · " : "").append(l);
        return sb.toString();
    }

    /**
     * The line under a cover from a game's marks: the first flag and the first language, "+N" for the others
     * ("🇺🇸 EN +1"); language only, or nothing, as the setting says (mode: UiPrefs.LANG_*).
     */
    static String cover(String marks, int mode) {
        if (marks == null || marks.isEmpty() || mode == UiPrefs.LANG_OFF) return "";
        String regions = "", langs = "";
        int dot = marks.indexOf(" · ");
        if (dot >= 0) { regions = marks.substring(0, dot); langs = marks.substring(dot + 3); }
        else if (isLanguages(marks)) langs = marks;
        else regions = marks;
        String flag = regions.trim().isEmpty() ? "" : regions.trim().split(" ")[0];
        String lang = "";
        int more = 0;
        for (String t : langs.trim().split(" ")) {
            if (t.isEmpty()) continue;
            if (t.startsWith("+")) { try { more += Integer.parseInt(t.substring(1)); } catch (NumberFormatException ignored) { } continue; }
            if (lang.isEmpty()) lang = t.toUpperCase(Locale.ROOT);
            else more++;
        }
        if (more > 0 && !lang.isEmpty()) lang += " +" + more;
        if (mode != UiPrefs.LANG_FLAG) return lang;
        return (flag + " " + lang).trim();
    }

    /**
     * Marks without " · " are languages when every word is a code of up to two letters ("En Fr +2"); regions are
     * flags or names cut to three letters ("Sca").
     */
    static boolean isLanguages(String s) {
        boolean any = false;
        for (String w : s.trim().split(" ")) {
            if (w.isEmpty() || w.startsWith("+")) continue;
            for (int i = 0; i < w.length(); i++) if (Character.isSurrogate(w.charAt(i))) return false;
            if (w.length() > 2) return false;
            any = true;
        }
        return any;
    }

    /** The game page's marks: whole, without the flags (language only), or nothing, as the setting says. */
    static String page(String marks, int mode) {
        if (marks == null || mode == UiPrefs.LANG_OFF) return "";
        if (mode == UiPrefs.LANG_ONLY) {
            String s = marks.replaceAll("[\\x{1F1E6}-\\x{1F1FF}\\x{1F30D}-\\x{1F30F}]", "").trim();
            return s.replaceFirst("^·\\s*", "").trim();
        }
        return marks;
    }
}
