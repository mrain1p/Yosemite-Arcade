package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Play together: everything about playing with other people in one place (the library's top bar opens it).
 * Who on your server is playing right now and which of their games you can join, what others may see and join of
 * yours, joining a friend on another server with a link, and who is which player on this TV.
 */
public class TogetherActivity extends TvActivity implements PlayingWatch.Listener {

    private Store store;
    private LinearLayout col;
    private final List<LibraryActivity.Playing> playing = new ArrayList<>();
    private boolean asked;
    private String base;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        Ui.immersive(this);
        col = Ui.page(this);
        LibraryActivity.Data d = LibraryActivity.lastData();
        if (d != null) { playing.addAll(d.playing); base = d.base; asked = true; }
        render(true);
        final Store.Server s = store.active();
        Library.WORK.execute(() -> { // fresh, in case the library's copy is a while old
            final String b0 = s == null ? null : Library.base(s);
            final List<LibraryActivity.Playing> now = b0 == null ? null : Presence.everyone(b0);
            if (b0 != null) Presence.notifications(b0); // learns whether this server has messages (for the section below)
            runOnUiThread(() -> {
                if (isFinishing()) return;
                asked = true;
                if (b0 != null) base = b0;
                if (now != null) { playing.clear(); playing.addAll(now); }
                render(false);
            });
        });
    }

    /** PlayingWatch: someone started, stopped, or opened their game. */
    @Override
    public void playing(List<LibraryActivity.Playing> now) {
        playing.clear();
        playing.addAll(now);
        asked = true;
        render(false);
    }

    private void render(boolean first) {
        View had = getCurrentFocus();
        Object hadTag = had == null ? null : had.getTag();
        col.removeAllViews();
        col.addView(Ui.title(this, "Play together"));
        col.addView(Ui.text(this, "Playing with other people: on your server, on other servers, and on this TV.", 16, Ui.MUTED));

        // ---- who is playing
        col.addView(Ui.heading(this, "Playing now on your server"));
        if (playing.isEmpty()) {
            col.addView(Ui.note(this, asked ? "Nobody else is playing right now. When someone is, they show up here and on Home, "
                    + "and a game they opened to others can be joined from either place."
                    : "Looking…"));
        }
        for (final LibraryActivity.Playing p : playing) {
            String who = p.host.isEmpty() ? "Someone" : p.host;
            String game = p.game.isEmpty() ? "a game" : p.game;
            View v = p.joinable
                    ? Ui.button(this, "Join " + who + "  ·  " + game, x -> PlayingWatch.join(this, p, base))
                    : Ui.button(this, who + " is playing " + game + "   (not open to others)", x -> Library.openPage(this, p.romId));
            v.setTag("p" + p.key());
            col.addView(v);
        }
        if (!playing.isEmpty()) {
            col.addView(Ui.note(this, "Join: you play along in their game with your own controller. A game that isn't open to "
                    + "others shows its game page; ask them to pick \"Open to others\" in their game menu."));
        }

        // ---- your games
        col.addView(Ui.heading(this, "Your games"));
        View join = Ui.toggle(this, "People on your server can join your games", store.playWithOthers(), store::setPlayWithOthers);
        join.setTag("join");
        col.addView(join);
        col.addView(Ui.note(this, "On: a game you start shows up on their Arcade TV and they can join as another player. "
                + "Off: you can still open one running game to others from its menu (\"Open to others\")."));
        View show = Ui.toggle(this, "Show games played on this TV to others", store.shareActivity(), store::setShareActivity);
        show.setTag("show");
        col.addView(show);
        col.addView(Ui.note(this, "For games that run on this TV itself. Streamed games are always shown to the people on "
                + "your server: RomM announces those itself and has no setting to hide them."));

        // ---- messages (RomM 5.5+; RomM lets only an administrator write to other people)
        if (Presence.canSend(base)) {
            col.addView(Ui.heading(this, "Message someone on your server"));
            View msg = Ui.button(this, "Send a message\u2026", x -> Messages.compose(this, base, null));
            msg.setTag("msg");
            col.addView(msg);
            col.addView(Ui.note(this, "Pick people and a message. They get it in RomM, on any notification channel they set up "
                    + "there (phone, e-mail), and as a prompt on their Arcade TV. To invite people into a game you're playing: "
                    + "its menu, Invite people."));
        }

        // ---- friends elsewhere
        col.addView(Ui.heading(this, "Friends on another server, or on a phone"));
        View link = Ui.button(this, "Join a friend's game with a link", x -> startActivity(new Intent(this, JoinActivity.class)));
        link.setTag("link");
        col.addView(link);
        col.addView(Ui.note(this, "To invite someone yourself: start a game, open its menu and pick Players & invites. "
                + "It shows a code for phones in the room and links to send to friends elsewhere."));

        // ---- this TV
        col.addView(Ui.heading(this, "On this TV"));
        View players = Ui.button(this, "Players and controllers", x -> startActivity(new Intent(this, PlayersActivity.class)));
        players.setTag("players");
        col.addView(players);
        col.addView(Ui.note(this, "Who is player 1 to 4, and each controller's options.\nB or Back: your library"));

        View again = hadTag == null ? null : col.findViewWithTag(hadTag);
        if (again != null) again.requestFocus();
        else if (first || had == null) {
            for (int i = 0; i < col.getChildCount(); i++) {
                View c = col.getChildAt(i);
                if (c.isFocusable()) { c.requestFocus(); break; }
            }
        }
    }
}
