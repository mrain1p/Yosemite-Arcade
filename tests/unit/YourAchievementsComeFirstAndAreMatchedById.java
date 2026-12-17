package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Achievements.ordered / summary / line / players: the game page's Achievements row (0.27.90). What you earned is
 * found by RomM's ra_id, and by badge id only for an old entry when that badge is the game's only one with it;
 * earned ones come first, newest first, then RomM's order. Reading RomM's JSON needs org.json and isn't run here.
 */
public final class YourAchievementsComeFirstAndAreMatchedById {

    private static Achievements.Item item(int raId, String badge, int points, int order) {
        return new Achievements.Item(raId, badge, "A" + raId, "", points, 3, order, "/b/" + badge + ".png", "/b/" + badge + "_lock.png", "");
    }

    private static List<Achievements.Item> game() {
        return new ArrayList<>(Arrays.asList(item(1, "100", 5, 1), item(2, "200", 10, 2), item(3, "300", 25, 3), item(4, "300", 10, 4)));
    }

    private static List<Integer> ids(List<Achievements.Item> l) {
        List<Integer> out = new ArrayList<>();
        for (Achievements.Item it : l) out.add(it.raId);
        return out;
    }

    public static void testNothingEarnedKeepsRommsOrder() {
        List<Achievements.Item> l = Achievements.ordered(game(), new ArrayList<>());
        T.eq(Arrays.asList(1, 2, 3, 4), ids(l), "RomM's order");
        T.eq("4 to earn · 50 points", Achievements.summary(l), "the hint");
        T.eq("/b/100_lock.png", l.get(0).picture(), "the grey badge");
    }

    public static void testEarnedComeFirstNewestFirst() {
        List<Achievements.Earned> e = Arrays.asList(
                new Achievements.Earned(2, "200", "2024-01-05 10:00:00", null),
                new Achievements.Earned(3, "300", "2024-03-01 10:00:00", "2024-03-01 10:00:00"));
        List<Achievements.Item> l = Achievements.ordered(game(), e);
        T.eq(Arrays.asList(3, 2, 1, 4), ids(l), "newest earned, then the rest in order");
        T.yes(l.get(0).hardcore, "earned in hardcore");
        T.no(l.get(1).hardcore, "earned in softcore");
        T.eq("/b/300.png", l.get(0).picture(), "an earned one in colour");
        T.eq("You have 2 of 4 · 35 of 50 points", Achievements.summary(l), "the hint");
        T.eq("Earned · 25 points", Achievements.line(l.get(0)), "the line under it");
    }

    public static void testAnOldEntryIsMatchedByAnUnsharedBadgeOnly() {
        // RomM before 5.5 named the badge only; badge 300 is on two achievements, so it can't say which
        List<Achievements.Earned> e = Arrays.asList(
                new Achievements.Earned(0, "100", "2024-01-05 10:00:00", null),
                new Achievements.Earned(0, "300", "2024-01-06 10:00:00", null));
        List<Achievements.Item> l = Achievements.ordered(game(), e);
        T.eq(Arrays.asList(1, 2, 3, 4), ids(l), "only the first is earned");
        T.yes(l.get(0).isEarned(), "badge 100 is the game's only one");
        T.no(l.get(2).isEarned(), "a shared badge marks nothing");
        T.no(l.get(3).isEarned(), "a shared badge marks nothing");
    }

    public static void testAllEarnedAndWords() {
        List<Achievements.Earned> e = new ArrayList<>();
        for (int i = 1; i <= 4; i++) e.add(new Achievements.Earned(i, "", "2024-01-0" + i + " 10:00:00", null));
        T.eq("All 4 earned · 50 points", Achievements.summary(Achievements.ordered(game(), e)), "all of them");
        T.eq("1 point", Achievements.line(item(9, "9", 1, 1)), "one point");
        T.eq("Nobody has it yet", Achievements.players(0), "none");
        T.eq("Earned by 1 player", Achievements.players(1), "one");
        T.eq("Earned by 12,345 players", Achievements.players(12345), "many");
    }
}
