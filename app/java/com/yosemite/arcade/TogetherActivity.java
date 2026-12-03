package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Play together: everything about playing with other people in one place (the library's top bar opens it).
 * Built like a console's friends screen: a card with box art for everyone playing on your server right now
 * (Join when their game is open), your own streamed games to start one for others, and tiles for what others
 * may see and join of yours, messages, joining with a link, and the players on this TV.
 */
public class TogetherActivity extends TvActivity implements PlayingWatch.Listener {

    private static final Map<Integer, Library.Game> GAMES = new ConcurrentHashMap<>(); // box art of what people play

    private Store store;
    private LibraryUi ui;
    private LinearLayout col;
    private ScrollView sc;
    private final List<LibraryActivity.Playing> playing = new ArrayList<>();
    private boolean asked;
    private String base;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
        Ui.immersive(this);
        sc = new ScrollView(this);
        sc.setBackgroundColor(LibraryUi.BG);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        sc.setFillViewport(true);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(ui.px(96), ui.px(56), ui.px(96), ui.px(72));
        col.setClipToPadding(false);
        col.setClipChildren(false);
        sc.addView(col);
        setContentView(sc);

        LibraryActivity.Data d = LibraryActivity.lastData();
        if (d != null) { playing.addAll(d.playing); base = d.base; asked = true; }
        render(true);
        art();
        final Store.Server s = store.active();
        Library.WORK.execute(() -> { // fresh, in case the library's copy is a while old
            final String b0 = s == null ? null : Library.base(s);
            final List<LibraryActivity.Playing> now = b0 == null ? null : Presence.everyone(b0);
            if (b0 != null) Presence.notifications(b0); // learns whether this server has messages (for the tile below)
            runOnUiThread(() -> {
                if (isFinishing()) return;
                asked = true;
                if (b0 != null) base = b0;
                if (now != null) { playing.clear(); playing.addAll(now); }
                render(false);
                art();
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
        art();
    }

    /** Box art and console name for the games people are playing (RomM's activity list has neither). */
    private void art() {
        final String b0 = base;
        if (b0 == null) return;
        final List<Integer> want = new ArrayList<>();
        for (LibraryActivity.Playing p : playing) if (p.romId > 0 && !GAMES.containsKey(p.romId) && !want.contains(p.romId)) want.add(p.romId);
        if (want.isEmpty()) return;
        Library.WORK.execute(() -> {
            boolean got = false;
            for (int id : want) {
                org.json.JSONObject o = Library.json(b0 + "/api/roms/" + id);
                if (o == null) continue;
                GAMES.put(id, Library.Game.from(o));
                got = true;
            }
            if (got) runOnUiThread(() -> { if (!isFinishing()) render(false); });
        });
    }

    private void render(boolean first) {
        View had = getCurrentFocus();
        Object hadTag = had == null ? null : ids.get(had);
        ids = new java.util.HashMap<>();
        col.removeAllViews();

        // ---- heading
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(Icons.line(Icons.GAMEPAD, 0xFFFFFFFF, 2f));
        logo.setBackground(ui.round(LibraryUi.ACCENT, 20));
        logo.setPadding(ui.px(16), ui.px(16), ui.px(16), ui.px(16));
        head.addView(logo, new LinearLayout.LayoutParams(ui.px(72), ui.px(72)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(ui.text("Play together", 44, LibraryUi.TEXT, true));
        int n = playing.size();
        TextView sub = ui.text(!asked ? "Looking who's on…" : n == 0 ? "Nobody else is playing right now"
                : n == 1 ? "1 person is playing on your server" : n + " people are playing on your server", 20, n > 0 ? LibraryUi.GREEN : LibraryUi.MUTED, false);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(6);
        names.addView(sub, sl);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        nl.leftMargin = ui.px(22);
        head.addView(names, nl);
        head.addView(ui.text("B or Back: your library", 17, LibraryUi.DIM, false));
        col.addView(head);

        // ---- who is playing
        LibraryUi.Row now = ui.row("Playing now", playing.isEmpty() ? "" : "OK joins a game that is open to others", 22);
        if (playing.isEmpty()) ui.add(now, nobody());
        for (LibraryActivity.Playing p : playing) ui.add(now, person(p));
        if (playing.isEmpty()) ((ViewGroup) now.items.getParent()).setFocusable(false); // nothing to pick in it
        section(now.section, 40);

        // ---- the others with Arcade TV open (the hangout) who aren't playing: message them, party with them
        List<String> idle = new ArrayList<>();
        for (String who : Hangout.names()) {
            boolean busy = false;
            for (LibraryActivity.Playing p : playing) busy |= p.host.equalsIgnoreCase(who);
            if (!busy) idle.add(who);
        }
        if (!idle.isEmpty()) {
            LibraryUi.Row on = ui.row("On Arcade TV now", "OK: message them or invite them to your party", 22);
            for (String who : idle) ui.add(on, online(who));
            section(on.section, 30);
        }

        // ---- open parties: anyone may join
        List<org.json.JSONObject> parties = Party.openList();
        if (!parties.isEmpty()) {
            LibraryUi.Row op = ui.row("Open parties", "OK joins the party", 22);
            for (org.json.JSONObject p : parties) ui.add(op, openParty(p));
            section(op.section, 30);
        }

        // ---- start one yourself: your streamed games
        LibraryActivity.Data d = LibraryActivity.lastData();
        if (d != null && d.streamed != null) {
            LibraryUi.Row mine = ui.row("Start a game for others", "pick one, then \"Others can join\" on its start screen", 22);
            int shown = 0;
            for (final Library.Game g : d.played) {
                if (!d.streamed.contains(g.platform) || shown >= 10) continue;
                View c = ui.cover(g, g.platformName, () -> Library.openPage(this, g.id), null);
                ids.put(((ViewGroup) c).getChildAt(0), "g" + g.id);
                ui.add(mine, c);
                shown++;
            }
            if (shown > 0) section(mine.section, 30);
        }

        // ---- settings and the other ways in, as tiles
        LibraryUi.Row more = ui.row("You and others", "", 20);
        final boolean join = store.playWithOthers(), show = !store.hidden();
        ui.add(more, tile("join", Icons.USER, "Others can join my games", join ? "On" : "Off", join,
                join ? "Every game you start is open to your server" : "Only games you open from their menu",
                () -> { store.setPlayWithOthers(!join); render(false); }));
        ui.add(more, tile("show", Icons.DISPLAY, "Visibility", show ? "Visible" : "Hidden", show,
                show ? "Others on Arcade TV see you and your games" : "Arcade TVs don't show you; RomM's website still lists your streams",
                () -> { store.setHidden(show); Hangout.visibilityChanged(); render(false); }));
        if (Hangout.needsWebSignIn()) {
            // RomM opens the rooms our messages and parties use only for its website sign-in, not a code sign-in
            ui.add(more, tile("web", Icons.USER, "Turn on messages and parties", null, false,
                    "Sign in once on RomM's website (scan with your phone); a code sign-in can't start them",
                    () -> startActivity(new Intent(this, MainActivity.class))));
        }
        int inParty = Party.in() ? Party.members.size() : 0;
        ui.add(more, tile("party", Icons.USER, Party.in() ? (Party.hosting ? "Your party" : Party.host + "'s party") : "Start a party",
                inParty > 0 ? inParty + " in it" : null, inParty > 0,
                Party.in() ? "Back to the party: chat, the game up next" : "Meet first, pick a game, start it for everyone",
                () -> startActivity(Party.screen(this))));
        if (Messages.canWrite(base)) {
            ui.add(more, tile("msg", "M4 5h16v11H10l-5 4v-4H4z", "Send a message", null, false,
                    "To people on your server. Invites: a game's menu",
                    () -> Messages.compose(this, base, null)));
        }
        ui.add(more, tile("link", "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1",
                "Join with a link", null, false, "A friend on another server sent you one",
                () -> startActivity(new Intent(this, JoinActivity.class))));
        ui.add(more, tile("players", Icons.GAMEPAD, "Players on this TV", null, false, "Who is player 1 to 4, controller options",
                () -> startActivity(new Intent(this, PlayersActivity.class))));
        section(more.section, 30);

        View again = hadTag == null ? null : find(col, hadTag);
        if (again != null) again.requestFocus();
        else if (first || had == null) {
            View f = firstItem(col);
            if (f != null) f.requestFocus();
        }
        // a refresh can arrive before the first layout: make sure something has the focus once it's laid out
        col.post(() -> {
            if (isFinishing() || ids.containsKey(getCurrentFocus())) return;
            View f = firstItem(col);
            if (f != null) f.requestFocus();
        });
    }

    private Map<View, Object> ids = new java.util.HashMap<>(); // which item a view is, so a refresh keeps the focus on it

    /** The first card / cover / tile on the page (a row's own scroller can take the focus too: never start there). */
    private View firstItem(View v) {
        if (ids.containsKey(v)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View hit = firstItem(g.getChildAt(i));
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private View find(View v, Object tag) {
        if (tag.equals(ids.get(v))) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View hit = find(g.getChildAt(i), tag);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private void section(View v, float top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.px(top);
        col.addView(v, lp);
    }

    private static final int[] FACES = {0xFF9205F2, 0xFF2F7BF6, 0xFFE0457B, 0xFF1FA97A, 0xFFE38B1E, 0xFF6C5CE7};

    /** Someone who is playing: their game's box art, who they are, and whether you can join. */
    private View person(final LibraryActivity.Playing p) {
        final String who = p.host.isEmpty() ? "Someone" : p.host;
        Library.Game g = GAMES.get(p.romId);
        String game = g != null && !g.name.isEmpty() ? g.name : p.game.isEmpty() ? "a game" : p.game;

        LinearLayout card = new LinearLayout(this);
        card.setBackground(ui.round(LibraryUi.CARD, 20));
        card.setForeground(ui.ring(20));
        card.setClipToOutline(true);
        card.setOutlineProvider(ui.outline(20));

        FrameLayout art = new FrameLayout(this);
        art.setBackgroundColor(LibraryUi.CHIP);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(iv, new FrameLayout.LayoutParams(ui.px(200), ui.px(280)));
        if (g != null && !g.cover.isEmpty()) Library.picture(this, iv, g.cover, ui.px(200), ui.px(280));
        else {
            ImageView pad = new ImageView(this);
            pad.setImageDrawable(Icons.line(Icons.GAMEPAD, LibraryUi.DIM, 1.6f));
            art.addView(pad, new FrameLayout.LayoutParams(ui.px(72), ui.px(72), Gravity.CENTER));
        }
        card.addView(art, new LinearLayout.LayoutParams(ui.px(200), ui.px(280)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(ui.px(26), ui.px(24), ui.px(26), ui.px(24));

        LinearLayout face = new LinearLayout(this);
        face.setGravity(Gravity.CENTER_VERTICAL);
        TextView initial = ui.text(who.substring(0, 1).toUpperCase(java.util.Locale.ROOT), 24, 0xFFFFFFFF, true);
        initial.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(FACES[Math.abs(who.hashCode()) % FACES.length]);
        initial.setBackground(circle);
        face.addView(initial, new LinearLayout.LayoutParams(ui.px(52), ui.px(52)));
        LinearLayout nm = new LinearLayout(this);
        nm.setOrientation(LinearLayout.VERTICAL);
        nm.addView(ui.line(who, 24, LibraryUi.TEXT, true));
        TextView dot = ui.line("●  Playing now", 15, LibraryUi.GREEN, false);
        LinearLayout.LayoutParams dl = LibraryUi.wrap();
        dl.topMargin = ui.px(4);
        nm.addView(dot, dl);
        LinearLayout.LayoutParams nml = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        nml.leftMargin = ui.px(14);
        face.addView(nm, nml);
        info.addView(face);

        TextView title = ui.text(game, 26, LibraryUi.TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(22);
        info.addView(title, tl);
        String console = g != null && !g.platformName.isEmpty() ? g.platformName : "";
        if (!console.isEmpty()) {
            TextView c = ui.line(console, 16, LibraryUi.MUTED, false);
            LinearLayout.LayoutParams cl = LibraryUi.wrap();
            cl.topMargin = ui.px(6);
            info.addView(c, cl);
        }
        View gap = new View(this);
        info.addView(gap, new LinearLayout.LayoutParams(1, 0, 1));
        final boolean ask = PlayingWatch.canAsk(p);
        TextView act = ui.line(p.joinable ? "Join" : ask ? "Ask to join" : "Not open to others  ·  game page", p.joinable || ask ? 19 : 16,
                p.joinable ? LibraryUi.DARK_TEXT : ask ? 0xFFFFFFFF : LibraryUi.MUTED, p.joinable || ask);
        act.setGravity(Gravity.CENTER);
        act.setPadding(ui.px(22), 0, ui.px(22), 0);
        act.setBackground(ui.round(p.joinable ? LibraryUi.GREEN : ask ? LibraryUi.ACCENT : LibraryUi.CHIP, 22));
        info.addView(act, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(44)));
        card.addView(info, new LinearLayout.LayoutParams(ui.px(360), ui.px(280)));

        ui.clickable(card, () -> {
            if (p.joinable) PlayingWatch.join(this, p, base);
            else if (ask) PlayingWatch.ask(this, p);
            else Library.openPage(this, p.romId);
        });
        ui.lift(card, 1.03f);
        ids.put(card, "p" + p.key());
        card.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(560), ui.px(280)));
        return card;
    }

    /** Someone with Arcade TV open who isn't playing: a message, or an invite to your party. */
    private View online(final String who) {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.px(22), 0, ui.px(22), 0);
        card.setBackground(ui.round(LibraryUi.CARD, 20));
        card.setForeground(ui.ring(20));
        TextView initial = ui.text(who.substring(0, 1).toUpperCase(java.util.Locale.ROOT), 22, 0xFFFFFFFF, true);
        initial.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(FACES[Math.abs(who.hashCode()) % FACES.length]);
        initial.setBackground(circle);
        card.addView(initial, new LinearLayout.LayoutParams(ui.px(52), ui.px(52)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(ui.line(who, 22, LibraryUi.TEXT, true));
        LinearLayout.LayoutParams dl = LibraryUi.wrap();
        dl.topMargin = ui.px(6);
        t.addView(ui.line("●  On Arcade TV", 15, LibraryUi.GREEN, false), dl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(14);
        card.addView(t, tl);
        ui.clickable(card, () -> {
            String[] what = {"Send a message", Party.in() ? "Invite to the party" : "Start a party with " + who};
            Ui.dialog(this, who).setItems(what, (d, w) -> {
                if (w == 0) { Messages.message(this, base, who); return; }
                if (!Party.in()) { if (!Hangout.on()) return; Party.create(this); }
                Party.invite(java.util.Collections.singletonList(who));
                Toast.makeText(getApplicationContext(), "Invited " + who + " to the party", Toast.LENGTH_SHORT).show();
                startActivity(Party.screen(this));
            }).show();
        });
        ui.lift(card, 1.04f);
        ids.put(card, "o" + who);
        card.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(330), ui.px(110)));
        return card;
    }

    /** An open party someone else hosts: OK joins it. */
    private View openParty(final org.json.JSONObject p) {
        final String host = p.optString("host");
        int n = p.optInt("count", 1);
        String what = p.optString("playing").isEmpty() ? (p.optString("next").isEmpty() ? "picking a game" : "up next: " + p.optString("next"))
                : "playing " + p.optString("playing");
        View card = tile("p" + host, Icons.USER, host + "'s party", n + " in it", true, what, () -> {
            if (Party.in() && !Party.hosting && Party.host.equalsIgnoreCase(host)) { startActivity(Party.screen(this)); return; }
            Runnable go = () -> {
                Party.joinOpen(this, p);
                Toast.makeText(getApplicationContext(), "Joining " + host + "'s party", Toast.LENGTH_SHORT).show();
                startActivity(Party.screen(this));
            };
            if (!Party.in()) { go.run(); return; }
            Ui.dialog(this, Party.hosting ? "End your party and join " + host + "'s?" : "Leave your party and join " + host + "'s?")
                    .setPositiveButton("Join", (d, w) -> go.run()).setNegativeButton("Stay", null).show();
        });
        return card;
    }

    private final Runnable refresh = () -> { if (!isFinishing()) render(false); };

    @Override
    protected void onResume() {
        super.onResume();
        Hangout.watch(refresh);
        Party.openChanged = refresh;
        Hangout.retry(); // (back from a website sign-in: now this TV can open the hangout)
        render(false); // back from the party or a game: the party tile and who's on may have changed
    }

    @Override
    protected void onPause() {
        Hangout.unwatch(refresh);
        if (Party.openChanged == refresh) Party.openChanged = null;
        super.onPause();
    }

    /** The empty spot where people would be. */
    private View nobody() {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = ui.round(0xFF120920, 20);
        bg.setStroke(ui.px(2), LibraryUi.KEY);
        card.setBackground(bg);
        card.setPadding(ui.px(36), 0, ui.px(36), 0);
        ImageView pad = new ImageView(this);
        pad.setImageDrawable(Icons.line(Icons.USER, LibraryUi.MUTED, 1.8f));
        pad.setBackground(ui.round(LibraryUi.KEY, 36));
        pad.setPadding(ui.px(18), ui.px(18), ui.px(18), ui.px(18));
        card.addView(pad, new LinearLayout.LayoutParams(ui.px(72), ui.px(72)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(ui.text(asked ? "It's quiet on your server" : "Looking who's on…", 26, LibraryUi.TEXT, true));
        TextView s = ui.text("When someone plays, they show up here with their game. If it's open to others you can join "
                + "from here, from Home, or from the card that pops up in the corner.", 18, LibraryUi.MUTED, false);
        s.setLineSpacing(ui.px(5), 1f);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(8);
        t.addView(s, sl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(26);
        card.addView(t, tl);
        card.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(1000), ui.px(150)));
        return card;
    }

    /** A big tile: icon, name, a line about it; a switch shows On / Off in the corner. */
    private View tile(String tag, String icon, String name, String state, boolean on, String about, Runnable click) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(ui.round(LibraryUi.CARD, 20));
        box.setForeground(ui.ring(20));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(ui.px(24), ui.px(24), ui.px(24), ui.px(20));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.line(icon, on ? LibraryUi.DARK_TEXT : 0xFFE2CCFF, 2f));
        iv.setBackground(ui.round(on ? LibraryUi.GREEN : LibraryUi.KEY, 16));
        iv.setPadding(ui.px(13), ui.px(13), ui.px(13), ui.px(13));
        t.addView(iv, new LinearLayout.LayoutParams(ui.px(56), ui.px(56)));
        TextView n = ui.text(name, 21, LibraryUi.TEXT, true);
        n.setMaxLines(2);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(18);
        t.addView(n, nl);
        TextView a = ui.text(about, 15, LibraryUi.DIM, false);
        a.setMaxLines(2);
        a.setLineSpacing(ui.px(3), 1f);
        LinearLayout.LayoutParams al = LibraryUi.wrap();
        al.topMargin = ui.px(8);
        t.addView(a, al);
        box.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (state != null) {
            TextView s = ui.text(state, 16, on ? LibraryUi.DARK_TEXT : LibraryUi.MUTED, true);
            s.setGravity(Gravity.CENTER);
            s.setPadding(ui.px(16), 0, ui.px(16), 0);
            s.setBackground(ui.round(on ? LibraryUi.GREEN : LibraryUi.CHIP, 16));
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(32), Gravity.TOP | Gravity.END);
            sl.topMargin = ui.px(24);
            sl.rightMargin = ui.px(24);
            box.addView(s, sl);
        }
        ui.clickable(box, () -> { PlayingWatch.now(); click.run(); });
        // the last row: scroll right to the end, so its focus ring isn't cut by the screen edge
        box.setOnFocusChangeListener((x, has) -> {
            x.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f).setDuration(120).start();
            if (has) sc.post(() -> sc.smoothScrollTo(0, col.getHeight()));
        });
        ids.put(box, tag);
        box.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(330), ui.px(210)));
        return box;
    }
}
