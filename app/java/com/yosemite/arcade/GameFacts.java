package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * A game's facts in the app's words, from RomM's game (the game page's banner and About, Home's extras): when it came
 * out, how many play it, its ratings, files and size, where it is from. The JSON is read in thin readers; the wording
 * is plain Java below them (tests). No views.
 */
final class GameFacts {

    private GameFacts() { }

    // ---- read from RomM's game ----------------------------------------------------------------------------

    /** A JSON list's texts, trimmed: empty ones and JSON's null left out. */
    static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i, "");
            if (!s.trim().isEmpty() && !"null".equals(s)) out.add(s.trim());
        }
        return out;
    }

    /** One of RomM's metadatum lists (genres, franchises, developers, ...), each name once. */
    static List<String> meta(JSONObject rom, String key) {
        JSONObject m = rom == null ? null : rom.optJSONObject("metadatum");
        return new ArrayList<>(new LinkedHashSet<>(strings(m == null ? null : m.optJSONArray(key))));
    }

    /** When it first came out (ms, 0: not known). */
    static long released(JSONObject rom) {
        JSONObject m = rom == null ? null : rom.optJSONObject("metadatum");
        JSONObject igdb = rom == null ? null : rom.optJSONObject("igdb_metadata");
        return released(m == null ? 0 : m.optLong("first_release_date"), igdb == null ? 0 : igdb.optLong("first_release_date"));
    }

    /** RomM's player count as written ("1", "1-4", ""). */
    static String playerCount(JSONObject rom) {
        String pc = RommApi.str(rom == null ? null : rom.optJSONObject("metadatum"), "player_count");
        return "null".equals(pc) ? "" : pc;
    }

    private static int launchboxMax(JSONObject rom) {
        JSONObject lb = rom == null ? null : rom.optJSONObject("launchbox_metadata");
        return lb == null ? 0 : lb.optInt("max_players");
    }

    /** The most players at once (0: not known). */
    static int maxPlayers(JSONObject rom) { return maxPlayers(launchboxMax(rom), playerCount(rom)); }

    /** "Up to 4 players", "1 player", "1-2 players" or "". */
    static String players(JSONObject rom) { return players(launchboxMax(rom), playerCount(rom)); }

    /** "ESRB E", "PEGI 3": IGDB's age ratings of those two boards. */
    static List<String> ages(JSONObject rom) {
        List<String> out = new ArrayList<>();
        JSONObject igdb = rom == null ? null : rom.optJSONObject("igdb_metadata");
        JSONArray a = igdb == null ? null : igdb.optJSONArray("age_ratings");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String cat = RommApi.str(o, "category"), r = RommApi.str(o, "rating");
            if (!r.isEmpty() && (cat.equalsIgnoreCase("ESRB") || cat.equalsIgnoreCase("PEGI"))) out.add(cat.toUpperCase(Locale.US) + " " + r);
        }
        return out;
    }

    /** "1 file · 1.35 GB · .rvz" */
    static String files(JSONObject rom) {
        JSONArray f = rom == null ? null : rom.optJSONArray("files");
        return files(f == null ? 0 : f.length(), rom == null ? 0 : rom.optLong("fs_size_bytes"), RommApi.str(rom, "fs_extension"));
    }

    /** "🇺🇸 USA · EN": the first region (its flag as the setting shows flags) and the first language. mode: UiPrefs.LANG_*. */
    static String place(JSONObject rom, int mode) {
        return place(strings(rom == null ? null : rom.optJSONArray("regions")), strings(rom == null ? null : rom.optJSONArray("languages")), mode);
    }

    // ---- the words ---------------------------------------------------------------------------------------

    /**
     * When it first came out, in ms (0: not known): RomM's metadatum date (seconds or ms, as RomM wrote it), else
     * IGDB's (seconds).
     */
    static long released(long metadatum, long igdbSeconds) {
        long t = metadatum;
        if (t > 0 && t < 100_000_000_000L) t *= 1000; // seconds
        if (t <= 0) t = igdbSeconds * 1000;
        return Math.max(0, t);
    }

    /** The most players at once: LaunchBox's number, else the top of RomM's count ("1-4" -> 4); 0 when not known. */
    static int maxPlayers(int launchboxMax, String playerCount) {
        if (launchboxMax > 0) return launchboxMax;
        String pc = playerCount == null ? "" : playerCount.replaceAll("[^0-9-]", "");
        try { return pc.contains("-") ? Integer.parseInt(pc.substring(pc.lastIndexOf('-') + 1)) : pc.isEmpty() ? 0 : Integer.parseInt(pc); }
        catch (Exception e) { return 0; }
    }

    /** "Up to 4 players" (LaunchBox's number), "1 player", RomM's own count ("1-2 players"), or "". */
    static String players(int launchboxMax, String playerCount) {
        String pc = playerCount == null ? "" : playerCount;
        if (launchboxMax > 1) return "Up to " + launchboxMax + " players";
        if (launchboxMax == 1 || "1".equals(pc)) return "1 player";
        if (!pc.isEmpty()) return pc + " players";
        return "";
    }

    /** "1.35 GB", "512 MB" (never under 1 MB), "" for nothing. */
    static String size(long bytes) {
        if (bytes <= 0) return "";
        return bytes >= 1L << 30 ? String.format(Locale.US, "%.2f GB", bytes / (double) (1L << 30))
                : String.format(Locale.US, "%d MB", Math.max(1, bytes >> 20));
    }

    /** "1 file · 1.35 GB · .rvz", each part only when known. */
    static String files(int count, long bytes, String extension) {
        List<String> out = new ArrayList<>();
        if (count > 0) out.add(count > 1 ? count + " files" : "1 file");
        String s = size(bytes);
        if (!s.isEmpty()) out.add(s);
        if (extension != null && !extension.isEmpty()) out.add("." + extension.toLowerCase(Locale.US));
        return join(" · ", out);
    }

    /**
     * "🇺🇸 USA · EN": the first region, its flag before it when the setting shows flags and it has one (Marks), then
     * the first language as two capitals.
     */
    static String place(List<String> regions, List<String> langs, int mode) {
        if (regions.isEmpty() && langs.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        if (!regions.isEmpty()) {
            String region = regions.get(0);
            List<String> one = new ArrayList<>();
            one.add(region);
            String flag = Marks.page(Marks.of(one, null), mode);
            if (!flag.isEmpty() && !flag.equalsIgnoreCase(region) && !flag.equalsIgnoreCase(region.substring(0, Math.min(3, region.length()))))
                sb.append(flag).append(' ');
            sb.append(region);
        }
        if (!langs.isEmpty()) {
            String l = langs.get(0);
            sb.append(sb.length() > 0 ? " · " : "").append(l.length() > 2 ? l.substring(0, 2).toUpperCase(Locale.US) : l.toUpperCase(Locale.US));
        }
        return sb.toString();
    }

    /** A time to beat: "12 h", "< 1 h". */
    static String hours(long seconds) {
        long h = Math.round(seconds / 3600.0);
        return h < 1 ? "< 1 h" : h + " h";
    }

    /** A number RomM wrote as text (0 when it isn't one). */
    static double number(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    /** Release dates are calendar days (UTC midnight): don't shift them into the device's time zone. */
    static java.text.SimpleDateFormat utc(String pattern) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f;
    }

    /** "tonight, 8:40 PM" / "yesterday, 11:46 PM" / "Nov 29, 11:46 PM" (capital: as a tile's first line). */
    static String friendly(long t, boolean capital) { return friendly(t, capital, System.currentTimeMillis()); }

    /** The same, counted from now (the device's time zone). */
    static String friendly(long t, boolean capital, long now) {
        if (t <= 0) return "";
        Calendar today = Calendar.getInstance(), c = Calendar.getInstance();
        today.setTimeInMillis(now);
        c.setTimeInMillis(t);
        String time = new java.text.SimpleDateFormat("h:mm a", Locale.US).format(new java.util.Date(t));
        String day;
        if (today.get(Calendar.YEAR) == c.get(Calendar.YEAR) && today.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) {
            day = c.get(Calendar.HOUR_OF_DAY) >= 17 ? "tonight" : "today";
        } else {
            Calendar y = Calendar.getInstance();
            y.setTimeInMillis(now);
            y.add(Calendar.DAY_OF_YEAR, -1);
            if (y.get(Calendar.YEAR) == c.get(Calendar.YEAR) && y.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) day = "yesterday";
            else day = new java.text.SimpleDateFormat(today.get(Calendar.YEAR) == c.get(Calendar.YEAR) ? "MMM d" : "MMM d, yyyy", Locale.US)
                    .format(new java.util.Date(t));
        }
        String s = day + ", " + time;
        return capital ? Character.toUpperCase(s.charAt(0)) + s.substring(1) : s;
    }

    private static String join(String sep, List<String> parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) b.append(b.length() > 0 ? sep : "").append(p);
        return b.toString();
    }
}
