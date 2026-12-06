package com.yosemite.arcade;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The party screen (board "Party"): who is in (a tile each, with their camera picture, mic and ready state), the
 * chat with quick lines, the game up next with Start for everyone, and Pick a game (Good for N / Your recent /
 * Search). Party has the logic. Back leaves the screen, not the party: Play together brings you back to it.
 *
 * Camera pictures sit inside the member tiles (PartyCall.cards): on this screen the tile IS the person, so a
 * picture floating in the corner would show the same people twice and cover the header buttons.
 */
public class PartyActivity extends TvActivity {

    private static final float LEFT_X = 96, TILE_W = 302, TILE_H = 262, STAGE_H = 178, GAP = 16, TOP_Y = 200;
    private static final float RIGHT_X = 752, RIGHT_W = 1072;

    private LibraryUi ui;
    private int in;
    private FrameLayout root, page;
    private Map<View, String> ids = new HashMap<>();
    private boolean resumed;                  // in front: only then is the page built (onResume builds it anyway)
    private boolean askingMedia;              // Android's mic / camera question is up: not a leaving of this screen
    private final Runnable refresh = () -> { if (!isFinishing() && resumed) render(); };
    private int pickTab = -1;                 // 0 suggested, 1 good for N, 2 your recent, 3 search; -1: not chosen yet
    private List<Library.Game> found;         // the last search (null: none yet)
    private String query = "";
    private HorizontalScrollView picks;
    private int picksScroll;
    private String cardsSent = "";

    /** The people tiles, for updates without building the page again (lower-case name, "@me" for this TV). */
    private static final class Tile {
        String name;
        boolean me, host;
        int seat;
        float x, y;
        View talkRing, halo;
        ImageView mic;
        TextView sub;
    }

    private final Map<String, Tile> tiles = new HashMap<>();

    /** When each chat line was first seen here (Party's lines carry no time). */
    private static final Map<String[], Long> SEEN = new java.util.WeakHashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Party.in()) {
            if (!Hangout.on()) { // nobody to have a party with until this TV is in the hangout
                Toasts.show(this, "Still connecting to the other Yosemite Arcade devices on your server. Try again in a moment.", Toasts.WARN, 3500);
                finish();
                return;
            }
            Party.create(this);
        }
        ui = new LibraryUi(this);
        in = ui.inset();
        Ui.immersive(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        setContentView(root);
        // Good for N and Your recent: RomM queries that can take minutes, kept and asked once at a time
        Store.Server s = new Store(this).active();
        TogetherData.FRIENDS.want(s, base(), this::slowArrived);
        if (LibraryActivity.lastData() == null) TogetherData.RECENT.want(s, base(), this::slowArrived);
    }

    private void slowArrived() { if (!isFinishing()) fillPicks(false); }

    @Override
    public void finish() {
        if (Party.untouched()) Party.leave(); // only looked in: no party was meant, so none is left running
        super.finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (!Party.in() || ui == null) { finish(); return; }
        Party.onChange(refresh);
        Hangout.watch(refresh);
        PartyCall.peopleChanged = people;
        Phones.onChange = refresh; // a phone joins or leaves: its seat tile
        render();
        askingMedia = false;
        // back from Home or a game (neither is a screen of ours that asks): now Android's notifications question.
        // On joining the flag is down, so nothing pops up over the party.
        PartyService.afterPartyScreen(this);
    }

    @Override
    protected void onPause() {
        resumed = false;
        // still in the party and really leaving (not our own mic or camera question, not a rotation): the next
        // screen to come up asks for notifications, this one included when Home or a game comes first
        if (Party.in() && !askingMedia && !isChangingConfigurations()) PartyService.leftPartyScreen = true;
        if (ui != null) {
            Party.onChange(null);
            Hangout.unwatch(refresh);
            if (Phones.onChange == refresh) Phones.onChange = null;
            if (PartyCall.peopleChanged == people) PartyCall.peopleChanged = null;
            PartyCall.cards(this, null); // the other screens show the pictures floating again
            cardsSent = "";
        }
        super.onPause();
    }

    @Override
    protected boolean keys(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BUTTON_Y || k == KeyEvent.KEYCODE_BUTTON_X) {
            if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0) {
                if (k == KeyEvent.KEYCODE_BUTTON_X) say();
                else if (LocalMedia.hasMic(this)) toggleMedia(false);
            }
            return true;
        }
        return super.keys(e);
    }

    // ---- the page ----------------------------------------------------------------------------------

    private void render() {
        if (!Party.in()) { finish(); return; }
        View had = getCurrentFocus();
        String hadTag = had == null ? null : ids.get(had);
        if (picks != null) picksScroll = picks.getScrollX();
        ids = new HashMap<>();
        tiles.clear();
        root.removeAllViews();
        page = new FrameLayout(this);
        page.setClipChildren(false);

        header();
        members();
        chat();
        upNext();
        pickRow();
        View inv = find(page, "invite"); // Up from the Up next button: the header above it, not the seat tiles beside
        if (inv != null) {
            if (inv.getId() == View.NO_ID) inv.setId(View.generateViewId());
            for (String k : new String[]{"start", "follow", "ready"}) {
                View b = find(page, k);
                if (b != null) b.setNextFocusUpId(inv.getId());
            }
        }

        boolean mic = LocalMedia.hasMic(this);
        String ok = Party.hosting ? "Put up next" : "Suggest it";
        if (mic) ui.mountHints(root, page, "OK", ok, "Y", "Mic on / off", "X", "Say something", "Back", Party.untouched() ? "Close" : "Close (you stay in)");
        else ui.mountHints(root, page, "OK", ok, "X", "Say something", "Back", Party.untouched() ? "Close" : "Close (you stay in)");

        View again = hadTag == null ? null : find(page, hadTag);
        View f = again;
        if (f == null) f = Party.game != null && !Party.inGame ? find(page, "follow") : firstPick;
        if (f == null) f = find(page, "start");
        if (f == null) f = find(page, "invite");
        if (f != null) f.requestFocus();
        if (picks != null) {
            final HorizontalScrollView hs = picks;
            final int x = picksScroll;
            hs.post(() -> hs.scrollTo(x, 0));
        }
        page.post(this::sendCards);
    }

    private void header() {
        int n = Party.members.size();
        String eb = "Party  ·  " + (n <= 4 ? n + " of 4 here" : n + " here") + (Party.open ? "  ·  open" : "  ·  invited people only");
        TogetherUi.put(ui, page, ui.eyebrow(eb), LEFT_X, 52, 0, 0, false);
        TextView h1 = ui.text(Party.hosting ? "Your party" : Party.host + "’s party", 56, Look.TEXT, 700);
        h1.setSingleLine(true);
        h1.setEllipsize(TextUtils.TruncateAt.END);
        TogetherUi.put(ui, page, h1, LEFT_X, 76, 1000, 0, false);
        boolean on = Hangout.on();
        // who may do what: the host picks the game, starts it for everyone and can end the party; everyone suggests
        String roles = Party.hosting ? "You’re the host: you pick the game and start it for everyone. Anyone can suggest one."
                : Party.host + " is the host: picks the game and starts it for everyone. You can suggest one.";
        TextView sub = ui.text(on ? roles : "Reconnecting to the other Yosemite Arcade devices…", 21, on ? Look.MUTED : Look.AMBER, 400);
        TogetherUi.put(ui, page, sub, LEFT_X, 150, 1100, 0, false);

        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        btns.setClipChildren(false);
        if (Party.hosting) {
            final boolean open = Party.open;
            TextView o = ui.button(LibraryUi.SECONDARY, open ? "Party: Open" : "Party: Invite only", open ? Icons.I.PEOPLE : Icons.I.LOCK,
                    LibraryUi.S_56, () -> { Party.setOpen(!Party.open); render(); });
            ids.put(o, "open");
            btns.addView(o);
        }
        // the board's accent chip: flat purple, 20/700 (Start for everyone stays the one big call to action)
        TextView inv = ui.button(LibraryUi.SECONDARY, "Invite", Icons.I.PLUS, LibraryUi.S_56, () -> pickInvite(this));
        inv.setTextColor(Look.WHITE);
        inv.setCompoundDrawables(Icons.draw(Icons.I.PLUS, Look.WHITE, ui.px(20)), null, null, null);
        inv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(20));
        inv.setPadding(ui.px(22) + in, 0, ui.px(22) + in, 0);
        inv.setBackground(Look.control(this, ui.round(Look.ACCENT, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(inv);
        ids.put(inv, "invite");
        addGap(btns, inv, 14);
        TextView leave = ui.button(LibraryUi.SECONDARY, Party.hosting ? "End party" : "Leave party", null, LibraryUi.S_56, () ->
                Dlg.confirm(this, Party.hosting ? "End the party for everyone?" : "Leave the party?",
                        Party.hosting ? "Everyone goes back to their own screens." : "You can be invited again.",
                        "Stay", Party.hosting ? "End the party" : "Leave the party", Party.hosting, () -> { Party.leave(); finish(); }));
        ids.put(leave, "leave");
        addGap(btns, leave, 14);
        View first = btns.getChildAt(0), last = btns.getChildAt(btns.getChildCount() - 1); // Left / Right stay in the header
        if (first.getId() == View.NO_ID) first.setId(View.generateViewId());
        if (last.getId() == View.NO_ID) last.setId(View.generateViewId());
        first.setNextFocusLeftId(first.getId());
        last.setNextFocusRightId(last.getId());
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        bl.topMargin = ui.px(118) - in;
        bl.rightMargin = ui.px(96) - in;
        page.addView(btns, bl);
    }

    private void addGap(LinearLayout row, View v, float gap) {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
        if (row.getChildCount() > 0) lp.leftMargin = ui.px(gap) - 2 * in;
        row.addView(v, lp);
    }

    // ---- people --------------------------------------------------------------------------------------

    private void members() {
        String me = Hangout.me();
        List<String> all = new ArrayList<>(Party.members);
        int shown = all.size() > 4 ? 3 : all.size();
        // phones that are controllers on this TV sit in the free tiles (they play on this TV's stream)
        // (this TV's first, then the others'); with no tile free they are named on their person's tile instead
        List<String[]> phones = new ArrayList<>(); // {phone's name, whose TV}
        for (String n : Party.phonesOf(me)) phones.add(new String[]{n, me});
        for (String m : all) if (!m.equalsIgnoreCase(me)) for (String n : Party.phonesOf(m)) phones.add(new String[]{n, m});
        int free = all.size() > 4 ? 0 : 4 - all.size();
        noTile.clear();
        for (int i = free; i < phones.size(); i++) {
            String k = phones.get(i)[1].toLowerCase(java.util.Locale.ROOT);
            noTile.put(k, (noTile.containsKey(k) ? noTile.get(k) + ", " : "") + phones.get(i)[0]);
        }
        for (int i = 0; i < 4; i++) {
            float x = LEFT_X + (i % 2) * (TILE_W + GAP), y = TOP_Y + (i / 2) * (TILE_H + GAP);
            View v;
            if (i < shown) {
                String m = all.get(i);
                v = member(m, i, m.equalsIgnoreCase(Party.host), m.equalsIgnoreCase(me), x, y);
            } else if (i == 3 && all.size() > 4) {
                v = more(all.subList(3, all.size()));
            } else if (all.size() <= 4 && i - shown < phones.size()) {
                v = phoneSeat(phones.get(i - shown)[0], phones.get(i - shown)[1], i);
            } else {
                v = emptyPlace(i + 1);
            }
            TogetherUi.put(ui, page, v, x, y, TILE_W, TILE_H, true);
        }
    }

    /** The seat colours as text colours (P1 lavender, P2 blue, P3 green, P4 amber): names in the chat. */
    private static final int[] SEAT_TEXT = {Look.LAVENDER, Look.BLUE, Look.GREEN, Look.AMBER};

    private int seatOf(String name) {
        for (int i = 0; i < Party.members.size(); i++) if (Party.members.get(i).equalsIgnoreCase(name)) return i;
        return -1;
    }

    private View member(final String name, int seat, boolean host, final boolean me, float x, float y) {
        int color = Look.SEATS[seat % 4];
        TogetherUi.Card c = TogetherUi.card(ui, TILE_W, TILE_H, 22, TogetherUi.cardFace(ui, 22), () -> memberMenu(name, me));
        c.outer.setOnLongClickListener(v -> { memberMenu(name, me); return true; });
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        FrameLayout stage = new FrameLayout(this);
        GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{(color & 0x00FFFFFF) | 0x55000000, Look.CARD});
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientRadius(ui.px(200));
        glow.setGradientCenter(.5f, .55f);
        stage.setBackground(glow);
        Tile t = new Tile();
        t.name = name;
        t.me = me;
        t.host = host;
        t.seat = seat;
        t.x = x;
        t.y = y;
        // talking: two soft green rings around the big initial
        FrameLayout halo = new FrameLayout(this);
        View halo2 = new View(this);
        halo2.setBackground(Look.oval(0x263DDC97));
        halo.addView(halo2, new FrameLayout.LayoutParams(ui.px(120), ui.px(120), Gravity.CENTER));
        View halo1 = new View(this);
        halo1.setBackground(Look.oval(0x593DDC97));
        halo.addView(halo1, new FrameLayout.LayoutParams(ui.px(108), ui.px(108), Gravity.CENTER));
        stage.addView(halo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        t.halo = halo;
        TextView big = ui.avatar(name, color, 96, 40, 0);
        stage.addView(big, new FrameLayout.LayoutParams(ui.px(96), ui.px(96), Gravity.CENTER));
        ImageView mic = new ImageView(this);
        int mp = (ui.px(36) - ui.px(18)) / 2; // icons have no size of their own: the padding sets it
        mic.setPadding(mp, mp, mp, mp);
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(ui.px(36), ui.px(36), Gravity.TOP | Gravity.END);
        ml.topMargin = ui.px(12);
        ml.rightMargin = ui.px(12);
        stage.addView(mic, ml);
        t.mic = mic;
        col.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(STAGE_H)));

        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(ui.px(18), 0, ui.px(16), 0);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(TogetherUi.one(ui, name, 22, Look.TEXT, 700));
        TextView sub = TogetherUi.one(ui, "", 15, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(3);
        names.addView(sub, sl);
        t.sub = sub;
        foot.addView(names, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView pill = readyPill(name, host);
        if (pill != null) {
            LinearLayout.LayoutParams pl = (LinearLayout.LayoutParams) pill.getLayoutParams();
            pl.leftMargin = ui.px(10);
            foot.addView(pill, pl);
        }
        col.addView(foot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View ring = new View(this);
        GradientDrawable rd = new GradientDrawable();
        rd.setColor(0);
        rd.setCornerRadius(ui.px(22));
        rd.setStroke(ui.px(4), Look.GREEN);
        ring.setBackground(rd);
        c.inner.addView(ring, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        t.talkRing = ring;

        tiles.put(me ? "@me" : name.toLowerCase(java.util.Locale.ROOT), t);
        showTile(t);
        ui.lift(c.outer, 1f); // no growing: the camera picture over it stays lined up
        ids.put(c.outer, "m" + name);
        return c.outer;
    }

    /** "Ready" (green) / "Not ready" (amber) before the game; nothing while it runs. */
    private TextView readyPill(String name, boolean host) {
        if (Party.game != null) return null;
        boolean r = host ? Party.next != null : Party.isReady(name);
        if (host && Party.next == null) return null;
        TextView p = TogetherUi.pill(ui, r ? "Ready" : "Not ready", r ? Look.GREEN_BG : Look.AMBER_BG, r ? Look.GREEN : Look.AMBER, 36, 16, false);
        p.setPadding(ui.px(14), 0, ui.px(14), 0);
        return p;
    }

    private PartyCall.Person person(Tile t) {
        return PartyCall.people.get(t.me ? "@me" : t.name.toLowerCase(java.util.Locale.ROOT));
    }

    /** Talking, mic and the line under the name, from the call. */
    private void showTile(Tile t) {
        PartyCall.Person p = person(t);
        Store st = new Store(this);
        boolean mic = t.me ? LocalMedia.micOn(this) : p != null && p.mic;
        boolean cam = p != null && p.cam;
        boolean talk = p != null && p.talk && !PartyCall.isMuted(t.name);
        boolean muted = !t.me && PartyCall.isMuted(t.name);
        t.talkRing.setVisibility(talk ? View.VISIBLE : View.GONE);
        t.halo.setVisibility(talk && !cam ? View.VISIBLE : View.GONE);
        t.mic.setBackground(Look.oval(mic && !muted ? Look.GREEN : 0x990C0A10));
        t.mic.setImageDrawable(Icons.draw(muted ? Icons.I.MUTE : Icons.I.MIC, mic && !muted ? Look.GREEN_TEXT : Look.MUTED, ui.px(18)));
        List<String> bits = new ArrayList<>();
        bits.add(t.host ? "Host" : "Member");
        if (t.me) bits.add(Device.here(this));
        if (muted) bits.add("Muted for you");
        else if (talk) bits.add("Talking");
        else if (cam) bits.add("Camera on");
        else if (mic) bits.add("Mic on");
        if (Party.game != null && t.name.equalsIgnoreCase(Party.host)) bits.add("playing");
        String withPhones = noTile.get(t.name.toLowerCase(java.util.Locale.ROOT));
        if (withPhones != null) bits.add("+ " + withPhones + " on a phone");
        // the camera switch lives in your tile's menu (Y is the mic): say so where you look for it
        if (t.me && !cam && !talk && LocalMedia.hasCamera(this)) bits.add("OK: camera");
        t.sub.setText(TextUtils.join("  ·  ", bits));
    }

    private final Runnable people = () -> {
        if (isFinishing()) return;
        for (Tile t : tiles.values()) showTile(t);
        sendCards();
    };

    /** The camera pictures go into the tiles' top part (only resent when something they show changed). */
    private void sendCards() {
        if (!resumed || isFinishing()) return; // (PartyCall keeps the screen it lays into: only the one in front)
        JSONObject l = new JSONObject();
        try {
            for (Map.Entry<String, Tile> e : tiles.entrySet()) {
                Tile t = e.getValue();
                PartyCall.Person p = person(t);
                boolean mic = t.me ? LocalMedia.micOn(this) : p != null && p.mic;
                l.put(e.getKey(), new JSONObject().put("x", Math.round(t.x)).put("y", Math.round(t.y)).put("w", Math.round(TILE_W))
                        .put("h", Math.round(STAGE_H)).put("c", TogetherUi.hex(Look.SEATS[t.seat % 4]))
                        .put("i", TogetherUi.initial(t.name)).put("m", mic));
            }
        } catch (Exception ignored) { }
        String s = l.toString();
        if (s.equals(cardsSent)) return;
        cardsSent = s;
        PartyCall.cards(this, l);
    }

    /** OK on a tile: your own mic, camera and ready; someone else: a message, mute them for you. */
    private void memberMenu(final String name, boolean me) {
        List<String> items = new ArrayList<>();
        List<Icons.Icon> icons = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (me) {
            Store st = new Store(this);
            if (LocalMedia.hasMic(this)) {
                boolean m = LocalMedia.micOn(this);
                items.add(m ? "Turn your mic off" : "Turn your mic on");
                icons.add(m ? Icons.I.MUTE : Icons.I.MIC);
                acts.add(() -> toggleMedia(false));
            }
            if (LocalMedia.hasCamera(this)) {
                boolean c = st.sendCam() && LocalMedia.allowed(this, android.Manifest.permission.CAMERA);
                items.add(c ? "Turn your camera off" : "Turn your camera on");
                icons.add(Icons.I.CAMERA);
                acts.add(() -> toggleMedia(true));
            }
            if (!Party.hosting && Party.game == null) {
                final boolean r = Party.isReady(Hangout.me());
                items.add(r ? "Not ready after all" : "I’m ready");
                icons.add(Icons.I.PLAY);
                acts.add(() -> Party.setReady(!r));
            }
            if (items.isEmpty()) {
                Toasts.show(this, Device.hereCap(this) + " has no mic or camera. Phones and TVs with one show their picture here.", Toasts.INFO, 3500);
                return;
            }
        } else {
            items.add("Send " + name + " a message");
            icons.add(Icons.I.CHAT);
            acts.add(() -> Messages.message(this, base(), name));
            final boolean muted = PartyCall.isMuted(name);
            items.add(muted ? "Hear " + name + " again" : "Mute " + name + " for you");
            icons.add(muted ? Icons.I.MIC : Icons.I.MUTE);
            acts.add(() -> { PartyCall.mute(name, !muted); people.run(); });
        }
        Ui.dialog(this, me ? "You" : name).setItems(items.toArray(new String[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> acts.get(w).run()).show();
    }

    /** Phone players with no tile of their own: lower-case name of their TV's person -> "Sam, Ana". */
    private final java.util.Map<String, String> noTile = new java.util.HashMap<>();

    /** A phone that is a controller on a TV in the party: a tile of its own, in the look of a person's tile. OK on
     *  one of this TV's opens Players & controllers, where its seat can be changed. */
    private View phoneSeat(String name, final String whose, int seat) {
        int color = Look.SEATS[seat % 4];
        final boolean here = whose.equalsIgnoreCase(Hangout.me());
        TogetherUi.Card c = TogetherUi.card(ui, TILE_W, TILE_H, 22, TogetherUi.cardFace(ui, 22), () -> {
            if (here) startActivity(new android.content.Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "players"));
            else memberMenu(whose, false); // someone else's phone: its TV's person is who you can reach
        });
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout stage = new FrameLayout(this);
        GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{(color & 0x00FFFFFF) | 0x55000000, Look.CARD});
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientRadius(ui.px(200));
        glow.setGradientCenter(.5f, .55f);
        stage.setBackground(glow);
        stage.addView(ui.avatar(name, color, 96, 40, 0), new FrameLayout.LayoutParams(ui.px(96), ui.px(96), Gravity.CENTER));
        ImageView ph = new ImageView(this);
        ph.setImageDrawable(Icons.draw(Icons.I.PHONE, Look.MUTED, ui.px(18)));
        int pp = (ui.px(36) - ui.px(18)) / 2;
        ph.setPadding(pp, pp, pp, pp);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(ui.px(36), ui.px(36), Gravity.TOP | Gravity.END);
        pl.topMargin = ui.px(12);
        pl.rightMargin = ui.px(12);
        stage.addView(ph, pl);
        col.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(STAGE_H)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setGravity(Gravity.CENTER_VERTICAL);
        names.setPadding(ui.px(18), 0, ui.px(16), 0);
        names.addView(TogetherUi.one(ui, name, 22, Look.TEXT, 700));
        TextView sub = TogetherUi.one(ui, here ? "Phone controller  ·  plays on " + Device.here(this) : (Device.tv(this) ? "Phone controller  ·  on " + whose + "’s TV" : "Phone controller  ·  with " + whose), 15, Look.MUTED, 400);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(3);
        names.addView(sub, sl);
        col.addView(names, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.lift(c.outer, 1f);
        ids.put(c.outer, "ph" + whose + "/" + name);
        return c.outer;
    }

    /**
     * A free place in the party (tile n of four). Worded without a number: a party place is not a player number,
     * and "Seat 3" next to the game's "P2 free" chips read as one.
     */
    private View emptyPlace(int n) {
        GradientDrawable face = new GradientDrawable();
        face.setColor(0);
        face.setCornerRadius(ui.px(22));
        face.setStroke(ui.px(2), Look.KEY);
        TogetherUi.Card c = TogetherUi.card(ui, TILE_W, TILE_H, 22, face, () -> pickInvite(this));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(ui.px(24), 0, ui.px(24), 0);
        ImageView plus = new ImageView(this);
        plus.setImageDrawable(Icons.draw(Icons.I.PLUS, Look.LAVENDER, ui.px(34)));
        int pp = (ui.px(72) - ui.px(34)) / 2;
        plus.setPadding(pp, pp, pp, pp);
        plus.setBackground(Look.oval(Look.CARD));
        col.addView(plus, new LinearLayout.LayoutParams(ui.px(72), ui.px(72)));
        TextView t = ui.text("Room for one more", 22, Look.LAVENDER, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(12);
        col.addView(t, tl);
        TextView s = ui.text("Invite someone who has Yosemite Arcade open", 16, Look.MUTED, 400);
        s.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(6);
        col.addView(s, sl);
        c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.lift(c.outer, 1f);
        ids.put(c.outer, "place" + n);
        return c.outer;
    }

    /** More than four in the party: the rest in one tile (a list to message them). */
    private View more(final List<String> rest) {
        final List<String> names = new ArrayList<>(rest);
        TogetherUi.Card c = TogetherUi.card(ui, TILE_W, TILE_H, 22, TogetherUi.cardFace(ui, 22), () ->
                Ui.dialog(this, "Also in the party").setItems(names.toArray(new String[0]), (d, w) ->
                        Messages.message(this, base(), names.get(w))).show());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        LinearLayout faces = new LinearLayout(this);
        for (int i = 0; i < names.size() && i < 4; i++) {
            TextView av = ui.avatar(names.get(i), Look.face(names.get(i)), 56, 24, 3, Look.CARD);
            LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) av.getLayoutParams();
            if (i > 0) al.leftMargin = -ui.px(14);
            faces.addView(av, al);
        }
        col.addView(faces);
        TextView t = ui.text("+" + names.size() + " more", 24, Look.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(14);
        col.addView(t, tl);
        TextView s = TogetherUi.one(ui, TextUtils.join(", ", names), 16, Look.MUTED, 400);
        s.setPadding(ui.px(20), 0, ui.px(20), 0);
        col.addView(s, LibraryUi.wrap());
        c.inner.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.lift(c.outer, 1f);
        ids.put(c.outer, "more");
        return c.outer;
    }

    // ---- chat ----------------------------------------------------------------------------------------

    private void chat() {
        float x = LEFT_X, y = TOP_Y + 2 * TILE_H + 2 * GAP, w = 2 * TILE_W + GAP, h = 990 - y;
        View box = new View(this);
        box.setBackground(TogetherUi.cardFace(ui, 22));
        TogetherUi.put(ui, page, box, x, y, w, h, false);

        LinearLayout lines = new LinearLayout(this);
        lines.setOrientation(LinearLayout.VERTICAL);
        List<String[]> all = Party.chat;
        if (all.isEmpty()) lines.addView(ui.text("Nothing said yet. Say hi!", 18, Look.DIM, 400));
        long now = System.currentTimeMillis();
        for (int i = Math.max(0, all.size() - 3); i < all.size(); i++) {
            String[] c = all.get(i);
            Long at = SEEN.get(c);
            if (at == null) { at = now; SEEN.put(c, at); }
            SpannableStringBuilder sb = new SpannableStringBuilder();
            if (!c[0].isEmpty()) {
                int seat = seatOf(c[0]);
                sb.append(c[0]).append(": ");
                sb.setSpan(new ForegroundColorSpan(seat >= 0 ? SEAT_TEXT[seat % 4] : Look.MUTED), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(18)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            int st = sb.length();
            sb.append(c[1]);
            if (c[0].isEmpty()) sb.setSpan(new ForegroundColorSpan(Look.DIM), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("  ");
            int ts = sb.length();
            long min = (now - at) / 60_000L;
            sb.append(min < 1 ? "now" : min < 60 ? min + " min" : (min / 60) + " h");
            sb.setSpan(new ForegroundColorSpan(Look.DIM), ts, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new Look.FontSpan(Look.font(400), ui.px(15)), ts, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            TextView l = TogetherUi.one(ui, "", 18, Look.TEXT, 400);
            l.setText(sb);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(22));
            if (lines.getChildCount() > 0) ll.topMargin = ui.px(9);
            lines.addView(l, ll);
        }
        TogetherUi.put(ui, page, lines, x + 20, y + 18, w - 40, 0, false);

        // quick lines
        LinearLayout quick = new LinearLayout(this);
        quick.setClipChildren(false);
        String[] q = {"Ready", "One more?", "Brb", "GG", Messages.REACTIONS[0], Messages.REACTIONS[1], Messages.REACTIONS[2], Messages.REACTIONS[4]};
        for (int i = 0; i < q.length; i++) {
            final String line = q[i];
            final boolean ready = i == 0;
            TextView chip = ui.chipI(null, line, LibraryUi.C_46, () -> {
                if (ready && !Party.hosting && Party.game == null) Party.setReady(true);
                Party.say(line);
            });
            chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(17));
            ids.put(chip, "q" + i);
            addGap(quick, chip, 10);
        }
        TogetherUi.put(ui, page, quick, x + 20, y + h - 18 - 50 - 10 - 46, 0, 46, true);

        // say something (your mic state next to it)
        Store st = new Store(this);
        boolean micOn = LocalMedia.micOn(this);
        TextView say = ui.text("", 18, Look.MUTED, 400);
        SpannableStringBuilder sb = new SpannableStringBuilder("Say something");
        if (LocalMedia.hasMic(this)) {
            sb.append("  ·  ");
            int s0 = sb.length();
            sb.append(micOn ? "mic on" : "mic off");
            sb.setSpan(new ForegroundColorSpan(micOn ? Look.GREEN : Look.DIM), s0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        say.setText(sb);
        say.setSingleLine(true);
        say.setGravity(Gravity.CENTER_VERTICAL);
        say.setCompoundDrawables(Icons.draw(Icons.I.MIC, Look.MUTED, ui.px(20)), null, null, null);
        say.setCompoundDrawablePadding(ui.px(10));
        say.setPadding(in + ui.px(18), 0, in + ui.px(18), 0);
        say.setBackground(Look.control(this, ui.round(Look.RAISED, 25), 25));
        Look.noShadow(say);
        ui.clickable(say, this::say);
        ui.lift(say, 1.01f);
        ids.put(say, "say");
        TogetherUi.put(ui, page, say, x + 20, y + h - 18 - 50, w - 40, 50, true);
    }

    private void say() { Messages.pickText(this, "Say what?", Party::say); }

    // ---- the game ----------------------------------------------------------------------------------------

    private void upNext() {
        final JSONObject g = Party.game != null ? Party.game : Party.next;
        final boolean running = Party.game != null;
        FrameLayout card = new FrameLayout(this);
        card.setClipChildren(false);
        card.setBackground(TogetherUi.cardFace(ui, 24));
        FrameLayout clip = new FrameLayout(this);
        clip.setClipToOutline(true);
        clip.setOutlineProvider(ui.outline(24));
        card.addView(clip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        int romId = g == null ? 0 : g.optInt("rom_id");
        String cover = g == null ? "" : g.optString("cover");
        Library.Game known = TogetherData.GAMES.get(romId);
        if (cover.isEmpty() && known != null) cover = known.cover;
        if (romId > 0 && (known == null || TogetherData.maxPlayers(romId) == 0)) {
            List<Integer> want = new ArrayList<>();
            want.add(romId);
            TogetherData.art(this, base(), want, refresh); // the cover and how many can play
        }
        if (!cover.isEmpty()) {
            ImageView bg = TogetherUi.backdrop(ui, .3f);
            clip.addView(bg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            Library.picture(this, bg, cover, ui.px(RIGHT_W) / 3, ui.px(300) / 3);
        }
        TogetherUi.put(ui, page, card, RIGHT_X, TOP_Y, RIGHT_W, 300, false);

        FrameLayout art = new FrameLayout(this);
        art.setBackground(ui.round(Look.RAISED, 14));
        art.setClipToOutline(true);
        art.setOutlineProvider(ui.outline(14));
        art.setElevation(ui.px(10));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (!cover.isEmpty()) Library.cover(this, iv, cover, ui.px(180), ui.px(252));
        else {
            ImageView pad = new ImageView(this);
            pad.setImageDrawable(Icons.draw(Icons.I.PAD, Look.DIM, ui.px(56)));
            pad.setPadding(ui.px(62), ui.px(98), ui.px(62), ui.px(98)); // a 56 icon in the 180 x 252 art
            art.addView(pad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        TogetherUi.put(ui, page, art, RIGHT_X + 24, TOP_Y + 24, 180, 252, false);

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setClipChildren(false);
        tx.setClipToPadding(false);
        tx.setGravity(Gravity.CENTER_VERTICAL);
        String idea = !running && g != null && g.optJSONArray("by") != null ? Party.byLine(g) : "";
        String eb = running ? "Playing now" : g == null ? "Up next"
                : !idea.isEmpty() ? "Up next  ·  suggested by " + idea : Party.hosting ? "Up next  ·  your pick" : "Up next  ·  the host’s pick";
        TextView ebv = ui.eyebrow(eb);
        if (running) ebv.setTextColor(Look.GREEN);
        tx.addView(ebv, padded(0));
        String name = g != null ? g.optString("rom_name", "A game") : Party.hosting ? "Pick a game below" : "The host is picking";
        TextView title = TogetherUi.one(ui, name, 42, Look.TEXT, 800);
        tx.addView(title, padded(10));
        String line;
        if (g == null) {
            int ns = Party.suggested.size();
            line = Party.hosting ? (ns > 0 ? (ns == 1 ? "1 game suggested" : ns + " games suggested") + ": pick one under Suggested, or any cover below."
                    : "OK on a cover puts it up next. Everyone gets ready, then you start it for everyone.")
                    : "Suggest one: any game in your library (hold OK on it, or its game page), or a cover below. The host picks.";
        }
        else {
            List<String> bits = new ArrayList<>();
            String console = g.optString("console");
            if (console.isEmpty() && known != null) console = known.platformName;
            if (!console.isEmpty()) bits.add(console);
            int max = TogetherData.maxPlayers(romId);
            if (max > 1) bits.add("up to " + max + " players");
            bits.add("streamed from your server");
            line = TextUtils.join("  ·  ", bits);
        }
        TextView lv = TogetherUi.one(ui, line, 19, Look.SOFT, 400);
        tx.addView(lv, padded(10));
        if (g != null) tx.addView(seats(romId), padded(12));

        LinearLayout go = new LinearLayout(this);
        go.setGravity(Gravity.CENTER_VERTICAL);
        go.setClipChildren(false);
        if (running) {
            if (!Party.inGame) {
                TextView b = ui.button(LibraryUi.JOIN, "Join the game", Icons.I.PLAY, LibraryUi.S_64, () -> Party.follow(this));
                startSize(b);
                ids.put(b, "follow");
                go.addView(b);
                go.addView(note("You join as another player", Look.MUTED), noteLp());
            } else go.addView(note("You’re in the game", Look.GREEN));
        } else if (Party.hosting) {
            if (Party.next != null) {
                TextView b = ui.button(LibraryUi.JOIN, "Start for everyone", Icons.I.PLAY, LibraryUi.S_64, () -> Party.start(this));
                startSize(b);
                ids.put(b, "start");
                go.addView(b);
                go.addView(readyLine(), noteLp());
            }
        } else if (Party.next != null) {
            final boolean r = Party.isReady(Hangout.me());
            TextView b = ui.button(r ? LibraryUi.SECONDARY : LibraryUi.JOIN, r ? "Not ready after all" : "I’m ready", r ? null : Icons.I.PLAY,
                    LibraryUi.S_64, () -> Party.setReady(!r));
            startSize(b);
            ids.put(b, "ready");
            go.addView(b);
            go.addView(note(r ? "The host starts it for everyone" : "Tell the host you’re set", Look.MUTED), noteLp());
        }
        if (go.getChildCount() > 0) {
            LinearLayout.LayoutParams gl = padded(8);
            gl.leftMargin = -in;
            gl.topMargin = ui.px(8) - in;
            gl.bottomMargin = -in;
            tx.addView(go, gl);
        }
        float tx0 = RIGHT_X + 24 + 180 + 30;
        // the phone code, always here: someone whose phone lost its page scans again without leaving the party
        String url = Phones.start(this);
        float codeW = url == null ? 0 : 372;
        TogetherUi.put(ui, page, tx, tx0, TOP_Y + 24, RIGHT_X + RIGHT_W - 24 - tx0 - (codeW > 0 ? codeW + 24 : 0), 252, false);
        if (url == null) return;
        if (phoneCode == null || !url.equals(phoneCodeUrl)) { phoneCode = Ui.qr(url, 420); phoneCodeUrl = url; }
        LinearLayout pc = new LinearLayout(this);
        pc.setGravity(Gravity.CENTER_VERTICAL);
        pc.setBackground(ui.round(Look.RAISED, 18));
        pc.setPadding(ui.px(14), ui.px(14), ui.px(14), ui.px(14));
        android.widget.ImageView q = new android.widget.ImageView(this);
        q.setImageBitmap(phoneCode);
        q.setBackground(ui.round(Look.WHITE, 10));
        q.setPadding(ui.px(6), ui.px(6), ui.px(6), ui.px(6));
        pc.addView(q, new LinearLayout.LayoutParams(ui.px(132), ui.px(132)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(ui.px(14), 0, 0, 0);
        TextView eb2 = ui.text("Phones", 15, Look.LAVENDER, 700);
        Look.caps(eb2, .14f);
        words.addView(eb2);
        words.addView(ui.text("Scan to play or talk", 20, Look.TEXT, 700));
        words.addView(ui.text("Lost the page? Scan again.", 17, Look.MUTED, 400));
        pc.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TogetherUi.put(ui, page, pc, RIGHT_X + RIGHT_W - 24 - codeW, TOP_Y + 24 + 45, codeW, 162, false);
    }

    private android.graphics.Bitmap phoneCode; // the phones' code on the Up next card
    private String phoneCodeUrl;

    /** The board's .startall: 64 high, 22 px words, 30 at the sides. */
    private void startSize(TextView b) {
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(22));
        b.setPadding(ui.px(30) + in, 0, ui.px(30) + in, 0);
    }

    private LinearLayout.LayoutParams padded(float top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.px(top);
        return lp;
    }

    private TextView note(String s, int color) {
        return TogetherUi.one(ui, s, 18, color, 400);
    }

    private LinearLayout.LayoutParams noteLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.leftMargin = ui.px(18) - in;
        return lp;
    }

    /** "2 of 3 ready · waiting on Alex" (the host counts as ready once a game is up). */
    private TextView readyLine() {
        String me = Hangout.me();
        List<String> waiting = new ArrayList<>();
        int ready = 0;
        for (String m : Party.members) {
            if (m.equalsIgnoreCase(me) || Party.isReady(m)) ready++;
            else waiting.add(m);
        }
        int n = Party.members.size();
        TextView t = note("", Look.AMBER);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (n == 1) sb.append("Just you so far: invite people, or start it alone");
        else if (waiting.isEmpty()) sb.append("Everyone’s ready");
        else {
            sb.append(ready + " of " + n + " ready");
            sb.setSpan(new ForegroundColorSpan(Look.TEXT), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new Look.FontSpan(Look.font(700), ui.px(18)), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("  ·  waiting on ").append(TextUtils.join(", ", waiting));
        }
        t.setText(sb);
        boolean all = n > 1 && waiting.isEmpty();
        t.setTextColor(all ? Look.GREEN : Look.AMBER);
        t.setCompoundDrawables(Icons.draw(Icons.I.CLOCK, all ? Look.GREEN : Look.AMBER, ui.px(20)), null, null, null);
        t.setCompoundDrawablePadding(ui.px(8));
        return t;
    }

    /** Seat chips P1..P4 as the game will seat people: a host with only the remote watches, the first member is P1. */
    private View seats(int romId) {
        LinearLayout row = new LinearLayout(this);
        int max = TogetherData.maxPlayers(romId);
        int count = max >= 2 ? Math.min(4, max) : 4;
        java.util.List<String> order = Party.seatChips();
        if (Party.hostSeats.isEmpty() && Party.members.size() > 1) { // the host watches: say so, in front of the seats
            TextView w = ui.text(Party.hosting ? (Device.tv(this) ? "You watch with the remote  ·  connect a controller to play"
                    : "You watch  ·  connect a controller to play")
                    : Party.host + " watches", 16, Look.MUTED, 500);
            LinearLayout.LayoutParams wl = LibraryUi.wrap();
            wl.rightMargin = ui.px(14);
            wl.gravity = Gravity.CENTER_VERTICAL;
            row.addView(w, wl);
        }
        for (int i = 0; i < count; i++) {
            String who = i < order.size() ? order.get(i) : null;
            LinearLayout chip = new LinearLayout(this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(ui.px(who != null ? 8 : 14), 0, ui.px(14), 0);
            chip.setBackground(ui.round(0x800C0A10, 18));
            if (who != null) {
                TextView av = ui.avatar(who, Look.SEATS[i % 4], 22, 12, 0);
                chip.addView(av);
            }
            TextView l = ui.text("P" + (i + 1) + (who == null ? " free" : ""), 16, Look.TEXT, 700);
            LinearLayout.LayoutParams ll = LibraryUi.wrap();
            if (who != null) ll.leftMargin = ui.px(8);
            chip.addView(l, ll);
            if (who == null) chip.setAlpha(.55f);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(36));
            if (i > 0) cl.leftMargin = ui.px(10);
            row.addView(chip, cl);
        }
        return row;
    }

    // ---- pick a game -------------------------------------------------------------------------------------

    private void pickRow() {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        TextView t = ui.text("Pick a game", 28, Look.TEXT, 700);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = in;
        head.addView(t, tl);
        int n = Math.max(2, Party.members.size());
        int ns = Party.suggested.size();
        if (pickTab < 0) pickTab = ns > 0 ? 0 : 1; // the suggestions first when there are some
        LinearLayout seg = ui.seg(new String[]{ns > 0 ? "Suggested · " + ns : "Suggested", "Good for " + n, "Your recent", "Search"}, pickTab,
                LibraryUi.SEG_TABS, i -> {
            pickTab = i;
            if (i == 3) askSearch(); else fillPicks(true);
        });
        for (int i = 0; i < seg.getChildCount(); i++) ids.put(seg.getChildAt(i), "tab" + i);
        LinearLayout.LayoutParams gl = LibraryUi.wrap();
        gl.leftMargin = ui.px(18);
        head.addView(seg, gl);
        TextView hint = TogetherUi.one(ui, Party.hosting ? "OK: up next" : "OK: suggest it", 18, Look.DIM, 400);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.leftMargin = ui.px(18);
        head.addView(hint, hl);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lp.leftMargin = ui.px(RIGHT_X) - in;
        lp.topMargin = ui.px(524) - in;
        page.addView(head, lp);

        picks = new HorizontalScrollView(this);
        picks.setHorizontalScrollBarEnabled(false);
        picks.setFocusable(false); // an empty row (only words in it) must not take the focus itself: no ring, OK does nothing
        picks.setFadingEdgeLength(0);
        picks.setClipToPadding(false);
        picks.setPadding(in, ui.px(18), ui.px(96), ui.px(10));
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        picks.addView(row);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        pl.leftMargin = ui.px(RIGHT_X) - in;
        pl.topMargin = ui.px(590);
        page.addView(picks, pl);
        fillPicks(false);
    }

    /** ask: the tab was picked (asks RomM again after a lookup that got no answer). */
    private void fillPicks(boolean ask) {
        if (picks == null) return;
        LinearLayout row = (LinearLayout) picks.getChildAt(0);
        View had = getCurrentFocus();
        boolean wasHere = had != null && isIn(had, row);
        row.removeAllViews();
        firstPick = null;
        int n = Math.max(2, Party.members.size());
        List<Library.Game> games = new ArrayList<>();
        String empty;
        TogetherData.Slow slow = null;
        if (pickTab == 0) {
            for (JSONObject o : Party.suggested) games.add(Party.gameOf(o));
            empty = Party.hosting ? "Nobody has suggested a game yet. Pick any cover in the other tabs."
                    : "Nobody has suggested a game yet. OK on a cover in the other tabs suggests it.";
        } else if (pickTab == 1) {
            slow = TogetherData.FRIENDS;
            List<Library.Game> fit = new ArrayList<>(), unknown = new ArrayList<>();
            List<Library.Game> friends = TogetherData.FRIENDS.games;
            if (friends != null) for (Library.Game g : friends) {
                if (!Library.isStreamed(g.platform)) continue;
                int max = TogetherData.maxPlayers(g.id);
                if (max >= n) fit.add(g); else if (max == 0) unknown.add(g);
            }
            games.addAll(fit);
            if (games.size() < 5) games.addAll(unknown);
            empty = "No multiplayer games for " + n + " on your streamed consoles. Try Your recent.";
        } else if (pickTab == 2) {
            LibraryActivity.Data d = LibraryActivity.lastData();
            List<Library.Game> all = new ArrayList<>();
            if (d != null) {
                all.addAll(d.played);
                all.addAll(d.favorites);
            } else {
                slow = TogetherData.RECENT; // the library hasn't loaded its rows: ask RomM here
                if (TogetherData.RECENT.games != null) all.addAll(TogetherData.RECENT.games);
            }
            for (Library.Game g : all) {
                if (!Library.isStreamed(g.platform)) continue;
                boolean dup = false;
                for (Library.Game x : games) dup |= x.id == g.id;
                if (!dup) games.add(g);
                if (games.size() >= 25) break;
            }
            empty = "Play a streamed game once (or mark one as a favourite) and it shows up here.";
        } else {
            if (found != null) games.addAll(found);
            empty = found == null ? "OK on Search to look for a game by name." : "Nothing streamed matches “" + query + "”.";
        }
        if (slow != null && slow.games == null) {
            if (slow.failed && !slow.asking() && !ask) { // RomM didn't answer: picking the tab again asks again
                empty = "RomM didn’t answer in time. Pick the tab again to try once more.";
            } else {
                empty = pickTab == 1 ? "Looking for games to play together…" : "Looking for your recent games…";
                slow.want(new Store(this).active(), base(), this::slowArrived);
            }
        }
        if (games.isEmpty()) {
            TextView t = ui.text(empty, 20, Look.MUTED, 400);
            t.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(t, new LinearLayout.LayoutParams(ui.px(1000), ui.px(120)));
            return;
        }
        for (int i = 0; i < games.size(); i++) {
            final Library.Game g = games.get(i);
            int max = TogetherData.maxPlayers(g.id);
            String sub = pickTab == 0 ? "by " + Party.byLine(Party.suggestion(g.id)) : TogetherUi.sub(this, g);
            View c = TogetherUi.cover(ui, g, 194, 272, sub, () -> choose(g), max >= 2 ? max + "P" : null);
            View box = ((ViewGroup) c).getChildAt(0);
            ids.put(box, "g" + g.id);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
            if (i > 0) lp.leftMargin = ui.px(26);
            row.addView(c, lp);
            if (i == 0) firstPick = box;
        }
        linkPicks();
        if (wasHere && firstPick != null) firstPick.requestFocus();
    }

    /**
     * The board's third focus row is the quick lines, then the covers: Left from the first cover goes to GG and
     * Right from GG to the first cover (Android's own search would pick the Seat 4 tile, which overlaps more).
     */
    private void linkPicks() {
        View gg = find(page, "q3");
        if (gg == null || firstPick == null) return;
        if (firstPick.getId() == View.NO_ID) firstPick.setId(View.generateViewId());
        if (gg.getId() == View.NO_ID) gg.setId(View.generateViewId());
        firstPick.setNextFocusLeftId(gg.getId());
        gg.setNextFocusRightId(firstPick.getId());
    }

    private View firstPick;

    /** Host: up next. Others: a suggestion (on the party's Suggested list, and in the chat). */
    private void choose(Library.Game g) {
        if (Party.hosting) {
            Party.pick(g);
            Toasts.show(this, g.name + " is up next", Toasts.OK);
        } else if (Party.suggestedBy(g.id, Hangout.me())) {
            Toasts.show(this, "You already suggested " + g.name + ". The host picks.", Toasts.INFO);
        } else {
            boolean listed = Party.isSuggested(g.id);
            Party.suggest(g);
            Toasts.show(this, listed ? "You’re in for " + g.name + " too" : "Suggested " + g.name + ": the host sees it under Suggested", Toasts.OK);
        }
    }

    private void askSearch() {
        final EditText field = Ui.input(this, "Game name", query);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        LinearLayout box = Ui.dialogBox(this);
        box.addView(field);
        Ui.dialog(this, "Search your streamed games").setView(box)
                .setPositiveButton("Search", (d, w) -> {
                    final String q = field.getText().toString().trim();
                    if (q.isEmpty()) return;
                    query = q;
                    final String base = base();
                    Library.WORK.execute(() -> {
                        final List<Library.Game> got = TogetherData.search(base, q);
                        runOnUiThread(() -> {
                            if (isFinishing()) return;
                            found = got;
                            if (pickTab == 3) fillPicks(false);
                        });
                    });
                })
                .setNegativeButton("Cancel", null).show();
        field.requestFocus();
        fillPicks(false);
    }

    // ---- helpers -----------------------------------------------------------------------------------------

    private boolean isIn(View v, View parent) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (p == parent) return true;
        return false;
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

    private String base() {
        Store.Server s = new Store(this).active();
        return s == null ? null : Library.known(s);
    }

    // ---- actions -----------------------------------------------------------------------------------------

    /** Your mic / camera to the party (and in games): asks Android the first time. */
    private void toggleMedia(boolean cam) {
        Store st = new Store(this);
        String perm = cam ? android.Manifest.permission.CAMERA : android.Manifest.permission.RECORD_AUDIO;
        boolean on = !((cam ? st.sendCam() : st.sendMic()) && LocalMedia.allowed(this, perm));
        if (on && !LocalMedia.allowed(this, perm)) { askingMedia = true; requestPermissions(new String[]{perm}, cam ? 42 : 41); return; }
        if (cam) st.setSendCam(on); else st.setSendMic(on);
        DebugLog.add(this, DebugLog.EVENT, (cam ? "Your camera " : "Your mic ") + (on ? "on" : "off") + " (party)");
        Toasts.show(this, (cam ? "Your camera is " : "Your mic is ") + (on ? "on" : "off"), Toasts.INFO);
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
        else Toasts.show(this, "Without that, the party can't " + (code == 42 ? "see" : "hear") + " you", Toasts.WARN, 3500);
    }

    /** Anyone with Yosemite Arcade open on the server, not in the party yet (also from the game menu). */
    static void pickInvite(final android.app.Activity a) {
        if (!Party.in() && !Hangout.on()) {
            Toasts.show(a, Hangout.needsWebSignIn() ? "Inviting needs a sign-in with your password once: see “Turn on messages and parties” on Play together."
                    : "Still connecting to the other Yosemite Arcade devices on your server. Try again in a moment.", Toasts.WARN, 3500);
            return;
        }
        final List<String> can = new ArrayList<>();
        for (String n : Hangout.names()) {
            boolean in = false;
            for (String m : Party.members) in |= m.equalsIgnoreCase(n);
            if (!in) can.add(n);
        }
        if (can.isEmpty()) {
            Toasts.show(a, "Nobody else has Yosemite Arcade open on your server right now.", Toasts.INFO, 3500);
            return;
        }
        final String[] names = can.toArray(new String[0]);
        final boolean[] on = new boolean[names.length];
        if (names.length == 1) on[0] = true; // the only one who can come: Invite just works
        Ui.dialog(a, Party.in() ? "Invite who to the party?" : "Invite who?")
                .setSubtitle(Party.in() ? null : "They join your party: the group that stays together between games.")
                .setMultiChoiceItems(names, on, (d, w, c) -> on[w] = c)
                .setPositiveButton("Invite", (d, w) -> {
                    List<String> to = new ArrayList<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) to.add(names[i]);
                    if (to.isEmpty()) { Toasts.show(a, "Nobody picked."); return; } // as Messages says it
                    List<String> old = new ArrayList<>();
                    for (String n : to) if (Hangout.tooOld(n)) old.add(n);
                    to.removeAll(old);
                    boolean fresh = !to.isEmpty() && !Party.in(); // the first invite makes the party
                    if (fresh) Party.create(a);
                    if (!to.isEmpty()) Party.invite(to);
                    if (fresh) a.startActivity(Party.screen(a));
                    String said = to.isEmpty() ? "" : "Invited " + android.text.TextUtils.join(", ", to) + ". ";
                    Toasts.show(a, old.isEmpty() ? said.trim() : said + Messages.needsUpdate(old), Toasts.INFO, old.isEmpty() ? 3000 : 3500);
                })
                .setNegativeButton("Cancel", null).show();
    }
}
