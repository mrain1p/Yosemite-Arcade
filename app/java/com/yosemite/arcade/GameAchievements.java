package com.yosemite.arcade;

import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.List;

/**
 * The game page's Achievements: RetroAchievements' badges for the game in a row (the ones you earned first, in
 * colour), and one opened shows what it asks for. Shown only for a game RomM lists achievements for. Main thread.
 */
final class GameAchievements {

    private static final float BADGE = 150;

    private final GameActivity a;

    GameAchievements(GameActivity a) { this.a = a; }

    void add() {
        if (a.rom == null || a.data == null) return;
        List<Achievements.Item> items = Achievements.ordered(Achievements.of(a.rom), Achievements.earned(a.data.raProgress));
        if (items.isEmpty()) return;
        String hint = Achievements.summary(items);
        LinearLayout sec = a.section(Icons.I.STAR, Look.AMBER, "Achievements", hint, true);
        LinearLayout row = a.strip(sec);
        for (int i = 0; i < items.size(); i++) {
            final Achievements.Item it = items.get(i);
            FrameLayout box = a.picture(BADGE, BADGE, it.picture());
            if (!it.isEarned()) { // RetroAchievements' grey badge, dimmed a little more so the earned ones lead
                View pic = box.getChildAt(0);
                if (pic instanceof ImageView) pic.setAlpha(0.75f);
            }
            a.ui.clickable(box, () -> open(it));
            a.holdForMore(box);
            a.name(box, "ach" + i);
            a.add(row, a.tile(box, it.title, Achievements.line(it), BADGE, false), 24);
        }
        a.page.addView(sec);
    }

    /** One achievement: what it asks for, its points, how many players have it, and when you earned it. */
    private void open(Achievements.Item it) {
        String pts = it.points + (it.points == 1 ? " point" : " points");
        long t = it.isEarned() ? when(it.earned) : 0;
        StringBuilder sub = new StringBuilder(!it.isEarned() ? pts : t > 0 ? "Earned " + GameFacts.friendly(t, false) + " · " + pts : "Earned · " + pts);
        if (it.hardcore) sub.append(" · hardcore");
        sub.append(" · ").append(Achievements.players(it.players));
        Ui.dialog(a, it.title)
                .setSubtitle(sub.toString())
                .setMessage(it.description.isEmpty() ? "RetroAchievements gives no description for this one." : it.description)
                .setPositiveButton("OK", null)
                .show();
    }

    /** RetroAchievements' date ("2024-03-05 18:22:10", UTC) in milliseconds, 0 when it reads otherwise. */
    private static long when(String s) {
        try {
            return GameFacts.utc("yyyy-MM-dd HH:mm:ss").parse(s.replace('T', ' ')).getTime();
        } catch (Exception e) {
            return 0;
        }
    }
}
