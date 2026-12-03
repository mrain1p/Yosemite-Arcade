package com.yosemite.arcade;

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

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The party screen: who is in, the game up next, chat, and Start for everyone (Party has the logic). Back leaves
 * the screen, not the party: Play together brings you back to it.
 */
public class PartyActivity extends TvActivity {

    private LibraryUi ui;
    private LinearLayout col;
    private ScrollView sc;
    private Map<View, String> ids = new HashMap<>();
    private final Runnable refresh = () -> { if (!isFinishing()) render(); };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Party.in()) {
            if (!Hangout.on()) { // nobody to have a party with until this TV is in the hangout
                Toast.makeText(getApplicationContext(), "Still connecting to the other Arcade TVs on your server. Try again in a moment.", Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            Party.create(this);
        }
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
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Party.in() || ui == null) { finish(); return; }
        Party.onChange(refresh);
        Hangout.watch(refresh);
        render();
    }

    @Override
    protected void onPause() {
        Party.onChange(null);
        Hangout.unwatch(refresh);
        super.onPause();
    }

    private void render() {
        if (!Party.in()) { finish(); return; }
        View had = getCurrentFocus();
        String hadTag = had == null ? null : ids.get(had);
        ids = new HashMap<>();
        col.removeAllViews();
        String me = Hangout.me();
        JSONObject next = Party.next, game = Party.game;

        // ---- heading
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(Icons.line(Icons.USER, 0xFFFFFFFF, 2f));
        logo.setBackground(ui.round(LibraryUi.ACCENT, 20));
        logo.setPadding(ui.px(16), ui.px(16), ui.px(16), ui.px(16));
        head.addView(logo, new LinearLayout.LayoutParams(ui.px(72), ui.px(72)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(ui.text(Party.hosting ? "Your party" : Party.host + "'s party", 44, LibraryUi.TEXT, true));
        int n = Party.members.size();
        String sub = (n == 1 ? "Just you so far: invite people" : n + " people") + (Party.open ? "  ·  open party" : "  ·  invited people only")
                + (Hangout.on() ? "" : "  ·  reconnecting…");
        TextView s = ui.text(sub, 20, Hangout.on() ? LibraryUi.GREEN : LibraryUi.MUTED, false);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(6);
        names.addView(s, sl);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        nl.leftMargin = ui.px(22);
        head.addView(names, nl);
        head.addView(ui.text("Back: leave this screen, stay in the party", 17, LibraryUi.DIM, false));
        col.addView(head);

        // ---- people
        LibraryUi.Row people = ui.row("In the party", "", 22);
        for (String m : Party.members) ui.add(people, member(m, m.equalsIgnoreCase(Party.host), m.equalsIgnoreCase(me)));
        ui.add(people, member(null, false, false));
        section(people.section, 36);

        // ---- the game: running, or up next
        LibraryUi.Row g = ui.row(game != null ? "Playing now" : "Up next", game != null ? "" : Party.hosting ? "you pick, everyone gets ready, you start it for everyone" : "the host picks", 22);
        JSONObject shown = game != null ? game : next;
        if (shown != null) ui.add(g, gameCard(shown, game != null));
        if (game != null && !Party.inGame) ui.add(g, tile("follow", Icons.PLAY, "Join the game", "You join as another player", true, () -> Party.follow(this)));
        if (game == null && Party.hosting) {
            ui.add(g, tile("pick", Icons.GAMEPAD, next == null ? "Pick a game" : "Pick another", "Your played and favourite streamed games", false, this::pick));
            int ready = 0;
            for (String m : Party.members) if (!m.equalsIgnoreCase(me) && Party.isReady(m)) ready++;
            ui.add(g, tile("start", Icons.PLAY, "Start for everyone", next == null ? "Pick a game first"
                    : ready + " of " + (n - 1) + " ready  ·  their TVs join by themselves", next != null, () -> {
                if (Party.next == null) { pick(); return; }
                Party.start(this);
            }));
        }
        if (game == null && !Party.hosting) {
            boolean r = Party.isReady(me);
            ui.add(g, tile("ready", Icons.PLAY, r ? "Ready" : "I'm ready", r ? "OK: not ready after all" : "Tell the host you're set", r,
                    () -> Party.setReady(!Party.isReady(Hangout.me()))));
        }
        if (shown == null && !Party.hosting) ui.add(g, note("No game picked yet. When the host starts one, this TV joins it by itself."));
        section(g.section, 30);

        // ---- chat
        LibraryUi.Row chat = ui.row("Chat", "", 22);
        ui.add(chat, tile("say", "M4 5h16v11H10l-5 4v-4H4z", "Say something", "Quick lines or your own words", false,
                () -> Messages.pickText(this, "Say what?", Party::say)));
        // talk and show yourself (phones; a TV with a USB mic or webcam): the same switches as in games
        Store st = new Store(this);
        if (LocalMedia.hasMic(this)) {
            boolean m = st.sendMic() && LocalMedia.allowed(this, android.Manifest.permission.RECORD_AUDIO);
            ui.add(chat, tile("mic", "M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5 11a7 7 0 0 0 14 0M12 18v3",
                    m ? "Your mic: On" : "Your mic: Off", m ? "The party hears you" : "Talk to the party", m, () -> toggleMedia(false)));
        }
        if (LocalMedia.hasCamera(this)) {
            boolean c = st.sendCam() && LocalMedia.allowed(this, android.Manifest.permission.CAMERA);
            ui.add(chat, tile("cam", "M3 7h4l2-3h6l2 3h4v12H3zM12 10a3 3 0 1 0 0 6 3 3 0 0 0 0-6z",
                    c ? "Your camera: On" : "Your camera: Off", c ? "The party sees you" : "Show yourself to the party", c, () -> toggleMedia(true)));
        }
        ui.add(chat, chatLog());
        section(chat.section, 30);

        // ---- leave
        LibraryUi.Row out = ui.row("", "", 22);
        if (Party.hosting) {
            final boolean open = Party.open;
            ui.add(out, tile("open", Icons.USER, open ? "Party: Open" : "Party: Private",
                    open ? "Anyone on Arcade TV sees it and can join" : "Only people you invite", open,
                    () -> Party.setOpen(!Party.open)));
        }
        ui.add(out, tile("leave", "M15 4h4v16h-4M10 8l-4 4 4 4M6 12h11", Party.hosting ? "End the party" : "Leave the party",
                Party.hosting ? "Everyone goes back to their own screens" : "You can be invited again", false, () ->
                        Ui.dialog(this, Party.hosting ? "End the party for everyone?" : "Leave the party?")
                                .setPositiveButton(Party.hosting ? "End it" : "Leave", (d, w) -> { Party.leave(); finish(); })
                                .setNegativeButton("Stay", null).show()));
        section(out.section, 20);

        View again = hadTag == null ? null : find(col, hadTag);
        View f = again != null ? again : firstOf(col, game != null && !Party.inGame ? "follow" : Party.hosting ? (next == null ? "pick" : "start") : "ready");
        if (f == null) f = firstOf(col, "say");
        if (f != null && (had == null || again != null || !ids.containsKey(had))) f.requestFocus();
    }

    // ---- pieces ----------------------------------------------------------------------------------

    private static final int[] FACES = {0xFF9205F2, 0xFF2F7BF6, 0xFFE0457B, 0xFF1FA97A, 0xFFE38B1E, 0xFF6C5CE7};

    /** A person in the party; name null: the empty seat that invites more people. */
    private View member(final String name, boolean host, boolean me) {
        boolean seat = name == null;
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.px(22), 0, ui.px(22), 0);
        GradientDrawable bg = ui.round(seat ? 0xFF120920 : LibraryUi.CARD, 20);
        if (seat) bg.setStroke(ui.px(2), LibraryUi.KEY, ui.px(10), ui.px(8));
        card.setBackground(bg);
        card.setForeground(ui.ring(20));
        TextView initial = ui.text(seat ? "+" : name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(java.util.Locale.ROOT), seat ? 30 : 24,
                seat ? LibraryUi.MUTED : 0xFFFFFFFF, true);
        initial.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        if (seat) { circle.setColor(0); circle.setStroke(ui.px(2), LibraryUi.MUTED, ui.px(6), ui.px(5)); }
        else circle.setColor(FACES[Math.abs(name.toLowerCase(java.util.Locale.ROOT).hashCode()) % FACES.length]);
        initial.setBackground(circle);
        card.addView(initial, new LinearLayout.LayoutParams(ui.px(56), ui.px(56)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(ui.line(seat ? "Invite people" : name + (me ? " (you)" : ""), 23, LibraryUi.TEXT, true));
        boolean ready = !seat && Party.isReady(name);
        String state = seat ? "Anyone with Arcade TV open" : Party.game != null ? "●  In the game" : host ? "Host" : ready ? "●  Ready" : "Not ready yet";
        TextView st = ui.line(state, 16, !seat && (Party.game != null || ready) ? LibraryUi.GREEN : host ? LibraryUi.EYEBROW : LibraryUi.MUTED, false);
        LinearLayout.LayoutParams stl = LibraryUi.wrap();
        stl.topMargin = ui.px(6);
        t.addView(st, stl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = ui.px(16);
        card.addView(t, tl);
        ui.clickable(card, () -> {
            if (seat) invite();
            else if (!me) Messages.message(this, base(), name);
        });
        ui.lift(card, 1.04f);
        ids.put(card, seat ? "invite" : "m" + name);
        card.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(330), ui.px(120)));
        return card;
    }

    private View gameCard(JSONObject g, boolean running) {
        LinearLayout card = new LinearLayout(this);
        card.setBackground(ui.round(LibraryUi.CARD, 20));
        card.setForeground(ui.ring(20));
        card.setClipToOutline(true);
        card.setOutlineProvider(ui.outline(20));
        FrameLayout art = new FrameLayout(this);
        art.setBackgroundColor(LibraryUi.CHIP);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(iv, new FrameLayout.LayoutParams(ui.px(150), ui.px(210)));
        String cover = g.optString("cover");
        if (!cover.isEmpty()) Library.picture(this, iv, cover, ui.px(150), ui.px(210));
        card.addView(art, new LinearLayout.LayoutParams(ui.px(150), ui.px(210)));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(ui.px(24), ui.px(22), ui.px(24), ui.px(22));
        TextView eb = ui.line(running ? "PLAYING NOW" : "UP NEXT", 15, running ? LibraryUi.GREEN : LibraryUi.EYEBROW, true);
        eb.setLetterSpacing(0.14f);
        info.addView(eb);
        TextView title = ui.text(g.optString("rom_name", "A game"), 26, LibraryUi.TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(12);
        info.addView(title, tl);
        String console = g.optString("console");
        if (!console.isEmpty()) {
            LinearLayout.LayoutParams cl = LibraryUi.wrap();
            cl.topMargin = ui.px(6);
            info.addView(ui.line(console, 16, LibraryUi.MUTED, false), cl);
        }
        card.addView(info, new LinearLayout.LayoutParams(ui.px(380), ui.px(210)));
        final int rom = g.optInt("rom_id");
        ui.clickable(card, () -> { if (rom > 0) Library.openPage(this, rom); });
        ui.lift(card, 1.03f);
        ids.put(card, "game");
        card.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(530), ui.px(210)));
        return card;
    }

    private View tile(String tag, String icon, String name, String about, boolean on, Runnable click) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(ui.round(on ? 0xFF1E3A2E : LibraryUi.CARD, 20));
        box.setForeground(ui.ring(20));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(ui.px(24), ui.px(22), ui.px(24), ui.px(18));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.line(icon, on ? LibraryUi.DARK_TEXT : 0xFFE2CCFF, 2f));
        iv.setBackground(ui.round(on ? LibraryUi.GREEN : LibraryUi.KEY, 16));
        iv.setPadding(ui.px(12), ui.px(12), ui.px(12), ui.px(12));
        t.addView(iv, new LinearLayout.LayoutParams(ui.px(52), ui.px(52)));
        TextView nm = ui.text(name, 21, LibraryUi.TEXT, true);
        nm.setMaxLines(2);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(16);
        t.addView(nm, nl);
        TextView a = ui.text(about, 15, LibraryUi.DIM, false);
        a.setMaxLines(2);
        LinearLayout.LayoutParams al = LibraryUi.wrap();
        al.topMargin = ui.px(6);
        t.addView(a, al);
        box.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.clickable(box, click);
        ui.lift(box, 1.04f);
        ids.put(box, tag);
        box.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(300), ui.px(210)));
        return box;
    }

    private View note(String text) {
        TextView t = ui.text(text, 18, LibraryUi.MUTED, false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(700), ui.px(210)));
        return t;
    }

    private View chatLog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.px(26), ui.px(20), ui.px(26), ui.px(20));
        box.setBackground(ui.round(0xFF120920, 20));
        List<String[]> all = Party.chat;
        if (all.isEmpty()) box.addView(ui.text("Nothing said yet.", 17, LibraryUi.DIM, false));
        for (int i = Math.max(0, all.size() - 6); i < all.size(); i++) {
            String[] c = all.get(i);
            TextView l = c[0].isEmpty() ? ui.line(c[1], 17, LibraryUi.DIM, false)
                    : ui.line(c[0] + ":  " + c[1], 18, LibraryUi.SOFT, false);
            LinearLayout.LayoutParams ll = LibraryUi.wrap();
            if (box.getChildCount() > 0) ll.topMargin = ui.px(8);
            box.addView(l, ll);
        }
        box.setLayoutParams(new ViewGroup.MarginLayoutParams(ui.px(1100), ui.px(210)));
        return box;
    }

    private void section(View v, float top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.px(top);
        col.addView(v, lp);
    }

    private View find(View v, String tag) {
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

    private View firstOf(View v, String tag) { return find(v, tag); }

    private String base() {
        Store.Server s = new Store(this).active();
        return s == null ? null : Library.known(s);
    }

    // ---- actions ---------------------------------------------------------------------------------

    private void invite() { pickInvite(this); }

    /** Your mic / camera to the party (and in games): asks Android the first time. */
    private void toggleMedia(boolean cam) {
        Store st = new Store(this);
        String perm = cam ? android.Manifest.permission.CAMERA : android.Manifest.permission.RECORD_AUDIO;
        boolean on = !((cam ? st.sendCam() : st.sendMic()) && LocalMedia.allowed(this, perm));
        if (on && !LocalMedia.allowed(this, perm)) { requestPermissions(new String[]{perm}, cam ? 42 : 41); return; }
        if (cam) st.setSendCam(on); else st.setSendMic(on);
        DebugLog.add(this, DebugLog.EVENT, (cam ? "Your camera " : "Your mic ") + (on ? "on" : "off") + " (party)");
        PartyCall.refresh();
        render();
    }

    /** The call couldn't start your mic or camera: show the switch as it really is. */
    void mediaChanged() { render(); }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != 41 && code != 42) return;
        if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) toggleMedia(code == 42);
        else Toast.makeText(getApplicationContext(), "Without that, the party can't " + (code == 42 ? "see" : "hear") + " you", Toast.LENGTH_LONG).show();
    }

    /** Anyone with Arcade TV open on the server, not in the party yet (also from the game menu). */
    static void pickInvite(final android.app.Activity a) {
        final List<String> can = new ArrayList<>();
        for (String n : Hangout.names()) {
            boolean in = false;
            for (String m : Party.members) in |= m.equalsIgnoreCase(n);
            if (!in) can.add(n);
        }
        if (can.isEmpty()) {
            Toast.makeText(a.getApplicationContext(), "Nobody else has Arcade TV open on your server right now.", Toast.LENGTH_LONG).show();
            return;
        }
        final String[] names = can.toArray(new String[0]);
        final boolean[] on = new boolean[names.length];
        android.app.AlertDialog dlg = Ui.dialog(a, "Invite who to the party?")
                .setMultiChoiceItems(names, on, (d, w, c) -> on[w] = c)
                .setPositiveButton("Invite", (d, w) -> {
                    List<String> to = new ArrayList<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) to.add(names[i]);
                    if (to.isEmpty()) return;
                    List<String> old = new ArrayList<>();
                    for (String n : to) if (Hangout.tooOld(n)) old.add(n);
                    to.removeAll(old);
                    if (!to.isEmpty()) Party.invite(to);
                    String said = to.isEmpty() ? "" : "Invited " + android.text.TextUtils.join(", ", to) + ". ";
                    Toast.makeText(a.getApplicationContext(), old.isEmpty() ? said.trim() : said + Messages.needsUpdate(old),
                            old.isEmpty() ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Cancel", null).show();
        if (dlg.getListView() != null) dlg.getListView().setNextFocusDownId(android.R.id.button1);
    }

    /** Host: the game up next, from the streamed games you played or marked as favourites. */
    private void pick() {
        LibraryActivity.Data d = LibraryActivity.lastData();
        final List<Library.Game> games = new ArrayList<>();
        if (d != null && d.streamed != null) {
            List<Library.Game> all = new ArrayList<>(d.played);
            all.addAll(d.favorites);
            for (Library.Game g : all) {
                if (!d.streamed.contains(g.platform)) continue;
                boolean dup = false;
                for (Library.Game x : games) dup |= x.id == g.id;
                if (!dup) games.add(g);
                if (games.size() >= 25) break;
            }
        }
        if (games.isEmpty()) {
            Toast.makeText(getApplicationContext(), "Play a streamed game once (or mark one as a favourite) and it shows up here.", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[games.size()];
        for (int i = 0; i < names.length; i++) {
            Library.Game g = games.get(i);
            names[i] = g.name + (g.platformName.isEmpty() ? "" : "   ·  " + g.platformName);
        }
        Ui.dialog(this, "Up next").setItems(names, (dd, w) -> Party.pick(games.get(w))).show();
    }
}
