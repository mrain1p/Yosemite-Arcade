package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A game's achievements as RomM serves them: RetroAchievements' list on the game (merged_ra_metadata.achievements,
 * RomM 5.5+) and, for the signed-in person, which of them they earned (ra_progression on /api/users/me, filled by
 * RomM's nightly sync for a person who set a RetroAchievements username in RomM). The reading and the order; the
 * game page draws them (GameAchievements).
 */
final class Achievements {

    /** One achievement. earned: the date RetroAchievements gave (RomM's text), null when not earned. */
    static final class Item {
        final int raId;
        final String badgeId, title, description, badge, badgeLocked, type;
        final int points, players, order;
        String earned;
        boolean hardcore;

        Item(int raId, String badgeId, String title, String description, int points, int players, int order,
             String badge, String badgeLocked, String type) {
            this.raId = raId; this.badgeId = badgeId == null ? "" : badgeId; this.title = title == null ? "" : title;
            this.description = description == null ? "" : description; this.points = points; this.players = players;
            this.order = order; this.badge = badge == null ? "" : badge; this.badgeLocked = badgeLocked == null ? "" : badgeLocked;
            this.type = type == null ? "" : type;
        }

        boolean isEarned() { return earned != null; }

        /** The picture to show: the coloured badge when earned, else RetroAchievements' grey one. */
        String picture() { return isEarned() || badgeLocked.isEmpty() ? badge : badgeLocked; }
    }

    /** What one earned entry names: RomM's ra_id (5.5+), else the badge id (older entries carry only that). */
    static final class Earned {
        final int raId;
        final String badgeId, date, dateHardcore;
        Earned(int raId, String badgeId, String date, String dateHardcore) {
            this.raId = raId; this.badgeId = badgeId == null ? "" : badgeId; this.date = date; this.dateHardcore = dateHardcore;
        }
    }

    private Achievements() { }

    // ---- reading RomM's answers (org.json) ---------------------------------------------------------------

    /** The game's achievements from its RomM detail, in RomM's order; empty when it has none. */
    static List<Item> of(JSONObject rom) {
        List<Item> out = new ArrayList<>();
        JSONObject m = rom == null ? null : rom.optJSONObject("merged_ra_metadata");
        JSONArray a = m == null ? null : m.optJSONArray("achievements");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            out.add(new Item(o.optInt("ra_id"), RommApi.str(o, "badge_id"), RommApi.str(o, "title"), RommApi.str(o, "description"),
                    o.optInt("points"), o.optInt("num_awarded"), o.optInt("display_order", i),
                    RommApi.str(o, "badge_path"), RommApi.str(o, "badge_path_lock"), RommApi.str(o, "type")));
        }
        return out;
    }

    /** True when the game's detail lists any achievement (no extra request is worth making otherwise). */
    static boolean any(JSONObject rom) {
        JSONObject m = rom == null ? null : rom.optJSONObject("merged_ra_metadata");
        JSONArray a = m == null ? null : m.optJSONArray("achievements");
        return a != null && a.length() > 0;
    }

    /** The person's progress entry for this game (rom's ra_id) out of /api/users/me, or null (none, not linked). */
    static JSONObject progressFor(JSONObject me, JSONObject rom) {
        int raId = rom == null ? 0 : rom.optInt("ra_id");
        JSONObject p = me == null ? null : me.optJSONObject("ra_progression");
        JSONArray r = p == null ? null : p.optJSONArray("results");
        for (int i = 0; raId > 0 && r != null && i < r.length(); i++) {
            JSONObject g = r.optJSONObject(i);
            if (g != null && g.optInt("rom_ra_id") == raId) return g;
        }
        return null;
    }

    /** Has the person a RetroAchievements username set in RomM (their progress can come in)? */
    static boolean linked(JSONObject me) {
        return me != null && !RommApi.str(me, "ra_username").isEmpty();
    }

    /** The earned entries of a progress entry (null: none). */
    static List<Earned> earned(JSONObject progress) {
        List<Earned> out = new ArrayList<>();
        JSONArray a = progress == null ? null : progress.optJSONArray("earned_achievements");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e == null) continue;
            String hc = RommApi.str(e, "date_hardcore");
            out.add(new Earned(e.optInt("ra_id"), RommApi.str(e, "id"), RommApi.str(e, "date"), hc.isEmpty() ? null : hc));
        }
        return out;
    }

    // ---- plain logic (unit tested) -------------------------------------------------------------------------

    /**
     * Marks what the person earned and puts the list in the order the page shows: earned first, newest first, then
     * the rest in RomM's own order. An entry is matched by ra_id; one without (RomM before 5.5) by its badge id, and
     * only when no achievement of the game is matched by ra_id (several achievements can share one badge).
     */
    static List<Item> ordered(List<Item> items, List<Earned> earned) {
        Map<Integer, Earned> byId = new HashMap<>();
        Map<String, Earned> byBadge = new HashMap<>();
        for (Earned e : earned) {
            if (e.raId > 0) byId.put(e.raId, e);
            else if (!e.badgeId.isEmpty()) byBadge.put(e.badgeId, e);
        }
        Map<String, Integer> badgeUses = new HashMap<>();
        for (Item it : items) badgeUses.put(it.badgeId, badgeUses.containsKey(it.badgeId) ? badgeUses.get(it.badgeId) + 1 : 1);
        for (Item it : items) {
            Earned e = byId.get(it.raId);
            if (e == null && badgeUses.get(it.badgeId) == 1) e = byBadge.get(it.badgeId);
            it.earned = e == null ? null : (e.date == null || e.date.isEmpty() ? (e.dateHardcore == null ? "" : e.dateHardcore) : e.date);
            it.hardcore = e != null && e.dateHardcore != null;
        }
        List<Item> out = new ArrayList<>(items);
        Collections.sort(out, (x, y) -> {
            if (x.isEarned() != y.isEarned()) return x.isEarned() ? -1 : 1;
            if (x.isEarned()) { int c = y.earned.compareTo(x.earned); if (c != 0) return c; } // ISO dates: newest first
            return Integer.compare(x.order, y.order);
        });
        return out;
    }

    /** The section's hint: "16 to earn · 160 points", or with some earned "You have 3 of 16 · 30 of 160 points". */
    static String summary(List<Item> items) {
        int n = items.size(), pts = 0, got = 0, gotPts = 0;
        for (Item it : items) { pts += it.points; if (it.isEarned()) { got++; gotPts += it.points; } }
        String points = pts == 1 ? "point" : "points";
        if (got == 0) return n + " to earn · " + pts + " " + points;
        if (got == n) return "All " + n + " earned · " + pts + " " + points;
        return "You have " + got + " of " + n + " · " + gotPts + " of " + pts + " " + points;
    }

    /** The line under a badge: "10 points", "1 point", and "Earned" for one you have. */
    static String line(Item it) {
        String p = it.points + (it.points == 1 ? " point" : " points");
        return it.isEarned() ? "Earned · " + p : p;
    }

    /** How many players have it, as RetroAchievements counts them: "Earned by 18 players", "Nobody has it yet". */
    static String players(int n) {
        if (n <= 0) return "Nobody has it yet";
        return "Earned by " + String.format(java.util.Locale.US, "%,d", n) + (n == 1 ? " player" : " players");
    }
}
