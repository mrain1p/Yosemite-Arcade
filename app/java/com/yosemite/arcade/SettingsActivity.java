package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings (boards Settings, SettingsHome, SettingsPlayers, SettingsStreaming, SettingsWebsite, SettingsUpdates): a
 * rail of six sections on the left, the section on the right. LB / RB switch sections; focus on a rail item shows
 * its section, Right (or OK) goes into it. Changes are saved as they're made; the website view rebuilds itself on
 * return when something it depends on changed (Store.revision).
 */
public class SettingsActivity extends TvActivity {

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        Pairing.onPermission(this, code, results);
    }

    static final String EXTRA_SECTION = "section";
    /** What Back returns to, for the hints bar (the screen that opened Settings); none: "Leave Settings". */
    static final String EXTRA_BACK = "back";

    /** The Back label for Settings opened from a: the library's own screens name themselves. */
    static String backFrom(android.app.Activity a) {
        if (a instanceof LibraryActivity) return "Your library";
        if (a instanceof SearchActivity) return "Search";
        if (a instanceof TogetherActivity) return "Play together";
        return null;
    }

    static final int SERVER = 0, HOME = 1, PLAYERS = 2, STREAMING = 3, WEB = 4, ABOUT = 5;
    private static final String[] IDS = {"server", "home", "controller", "streaming", "web", "about"};
    private static final String[] NAMES = {"Server & sign-in", "Home & library", "Players & controllers",
            "Streaming & picture", "RomM website", "Updates & about"};
    private static final Icons.Icon[] ICONS = {Icons.I.SERVER, Icons.I.HOME, Icons.I.PAD, Icons.I.STREAM, Icons.I.WEB, Icons.I.INFO};

    Store store;
    SettingsKit kit;
    LibraryUi ui;
    int section;

    private FrameLayout root;
    private LinearLayout rail;
    private final LinearLayout[] railItems = new LinearLayout[IDS.length];
    private final TextView[] railNames = new TextView[IDS.length], railWhat = new TextView[IDS.length];
    private final View[] railChevs = new View[IDS.length];
    private TextView railTitle;
    private SettingsKit.Scroll scroll;
    private View hints;
    private final Map<String, View> keyed = new HashMap<>();
    private String startKey;
    private SettingsPlayers players;
    private boolean built;
    private LinearLayout content;
    private View railFoot;
    /**
     * Upright on a phone the rail and a section don't fit side by side: the rail is a list of the sections, one tap
     * opens a section full width, Back returns to the list. True while the list shows.
     */
    private boolean listShown;
    /** Opened on a section (the Update chip, Players & controllers): upright, Back leaves instead of showing the list. */
    private boolean openedOnSection;
    /**
     * A section was picked on this visit (or Settings opened on one). Upright the list marks only a picked section:
     * the one shown sideways by default (Server & sign-in) is not a choice the player made.
     */
    private boolean picked;

    /** The section shown when the intent names none (PlayersActivity opens on Players & controllers). */
    protected String defaultSection() { return "server"; }

    static int sectionOf(String s) {
        if (s == null) return -1;
        switch (s) {
            case "display": return STREAMING; // the old Picture page is part of Streaming & picture
            case "sound": return WEB;
            case "players": return PLAYERS;
            default:
                for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(s)) return i;
                return -1;
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        kit = new SettingsKit(this);
        ui = kit.ui;
        int s = sectionOf(getIntent().getStringExtra(EXTRA_SECTION));
        section = s >= 0 ? s : Math.max(0, sectionOf(defaultSection()));
        players = new SettingsPlayers(this);
        openedOnSection = s >= 0 || getClass() != SettingsActivity.class;
        listShown = !openedOnSection;
        picked = openedOnSection;
        buildFrame();
        // came here from the library's "Update" chip: show the new version and what's in it right away
        if (section == ABOUT && !store.updateFound().isEmpty() && Updates.compare(store.updateFound(), BuildInfo.VERSION) > 0) checkUpdates();
    }

    private String signInSeen; // active server + its code sign-in, as last shown

    @Override
    protected void onResume() {
        super.onResume();
        // signed in or out, or another server, elsewhere: the server card asks again instead of showing old answers
        Store.Server act = store.active();
        String now = act == null ? "" : act.id + "|" + store.token(act.id);
        if (signInSeen != null && !signInSeen.equals(now)) SettingsKit.forget();
        signInSeen = now;
        // reflect changes made on other screens (server edited, signed in, Play together switches)
        renderBody(built ? focusedKey() : null, !built || getCurrentFocus() == null);
        built = true;
        resumed = true;
        if (section == PLAYERS && pageShown()) players.start();
    }

    private boolean resumed;

    @Override
    public boolean turns() { return true; }

    /** A section is on screen: always on a TV and sideways; upright, unless the list of sections shows. */
    private boolean pageShown() { return !Look.narrow(this) || !listShown; }

    /**
     * The phone turned: the rail and the section take the form's arrangement, and the section is laid out again from
     * what it holds (renderBody, as on every return to the screen), the same item kept in view. A wait for a
     * controller's A carries on.
     */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (scroll == null) return;
        if (!newForm && !Look.narrow(this)) return; // wide: the page as built, scaled to the window
        Look.Anchor at = Look.anchor(scroll);
        arrange();
        if (section == PLAYERS) { // controllers are watched while their section shows
            if (!pageShown()) { players.leave(); players.stop(); }
            else if (resumed) players.start();
        }
        renderBody(focusedKey(), false);
        Look.restore(scroll, at);
    }

    @Override
    protected void onPause() {
        resumed = false;
        players.stop();
        super.onPause();
    }

    /** A on a phone's pad between games (Phones): takes the seat that waits for a controller. True = used here. */
    boolean phoneA(int phoneSlot, String name, boolean down) {
        return section == PLAYERS && players.phoneA(phoneSlot, name, down);
    }

    @Override
    public void onBackPressed() {
        if (section == PLAYERS && players.cancelWait()) return;
        // upright: Back from a section goes to the list of sections (unless Settings was opened on that section)
        if (Look.narrow(this) && !listShown && !openedOnSection) { showList(); return; }
        // sideways the list stands beside the section already (however the section was opened): a Back that only
        // marked it "shown" changed nothing on screen and took a second Back to leave, so Back leaves here
        // opened as the start screen (nothing under it): Back goes to the library, the app's home
        if (isTaskRoot()) startActivity(new Intent(this, LibraryActivity.class));
        super.onBackPressed();
    }

    // ---- frame: rail + section + hints bar ---------------------------------------------------------------

    private void buildFrame() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        root.setClipChildren(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(kit.px(96), 0, 0, 0);

        rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setClipChildren(false);
        rail.setClipToPadding(false);
        rail.setPadding(0, kit.px(72), 0, kit.px(36));
        TextView eye = ui.eyebrow("Yosemite Arcade " + BuildInfo.VERSION);
        eye.setPadding(kit.px(20), 0, kit.px(20), kit.px(6));
        rail.addView(eye);
        TextView title = ui.text("Settings", 44, Look.TEXT, 700);
        title.setPadding(kit.px(20), 0, kit.px(20), kit.px(24));
        rail.addView(title);
        railTitle = title;
        int in = kit.in;
        for (int i = 0; i < IDS.length; i++) {
            final int idx = i;
            LinearLayout item = kit.hrow();
            item.setPadding(kit.px(20) + in, 0, kit.px(20) + in, 0);
            ImageView ic = new ImageView(this);
            item.addView(ic, new LinearLayout.LayoutParams(kit.px(26), kit.px(26)));
            LinearLayout words = kit.vcol();
            TextView t = ui.text(NAMES[i], 23, Look.MUTED, 500);
            t.setSingleLine(true);
            words.addView(t);
            // upright on a phone the list is a page of its own: each row also says what is set there, and opens (a chevron)
            TextView what = ui.line("", 17, Look.MUTED, false);
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wl.topMargin = kit.px(4);
            words.addView(what, wl);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            tl.leftMargin = kit.px(18);
            item.addView(words, tl);
            ImageView chev = ui.iconView(Icons.I.CHEV, Look.MUTED, 24);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(kit.px(24), kit.px(24));
            cl.leftMargin = kit.px(12);
            item.addView(chev, cl);
            railNames[i] = t;
            railWhat[i] = what;
            railChevs[i] = chev;
            // a section opens on OK (or Right), not on focus: as the board and the library's tabs do
            ui.clickable(item, () -> { if (Look.narrow(this)) openFromList(idx); else show(idx, true); });
            ui.lift(item);
            Look.noShadow(item);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.px(72) + 2 * in);
            il.leftMargin = -in;
            il.rightMargin = -in;
            il.topMargin = i == 0 ? -in : kit.px(6) - 2 * in;
            rail.addView(item, il);
            railItems[i] = item;
        }
        rail.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout foot = kit.hrow();
        foot.setPadding(kit.px(20), kit.px(28), kit.px(20), 0);
        foot.addView(ui.key("LB RB", 30, 15));
        foot.addView(ui.text("switch sections", 16, Look.DIM, 400));
        rail.addView(foot);
        railFoot = foot;
        styleRail();
        content.addView(rail, new LinearLayout.LayoutParams(kit.px(420), ViewGroup.LayoutParams.MATCH_PARENT));

        scroll = new SettingsKit.Scroll(this);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        sl.leftMargin = kit.px(64);
        content.addView(scroll, sl);
        SettingsKit.follow(this, scroll);

        ui.mountHints(root, content, hintPairs());
        hints = root.getChildAt(root.getChildCount() - 1);
        arrange();
        setContentView(root);
    }

    /**
     * Sideways and on a TV: the rail beside the section. Upright: one of them across the page, the rail's rows a
     * finger's height and without its LB RB line. Only sizes and which half shows change; nothing is built again.
     */
    private void arrange() {
        boolean n = Look.narrow(this);
        int in = kit.in;
        content.setPadding(n ? 0 : kit.px(96), 0, 0, 0);
        int side = n ? kit.px(Look.edge(this) - 20) : 0;
        rail.setPadding(side, kit.px(n ? 20 : 72), side, kit.px(36));
        railTitle.setVisibility(n ? View.GONE : View.VISIBLE); // (upright the Back bar says Settings)
        rail.setVisibility(!n || listShown ? View.VISIBLE : View.GONE);
        scroll.setVisibility(!n || !listShown ? View.VISIBLE : View.GONE);
        railFoot.setVisibility(n || Device.touch(this) ? View.GONE : View.VISIBLE); // LB RB: no shoulder buttons by finger
        LinearLayout.LayoutParams rl = (LinearLayout.LayoutParams) rail.getLayoutParams();
        rl.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : kit.px(420);
        rail.setLayoutParams(rl);
        for (LinearLayout item : railItems) {
            LinearLayout.LayoutParams il = (LinearLayout.LayoutParams) item.getLayoutParams();
            il.height = kit.px(n ? 144 : 72) + 2 * in;
            item.setLayoutParams(il);
        }
        for (int i = 0; i < IDS.length; i++) {
            railWhat[i].setVisibility(n ? View.VISIBLE : View.GONE);
            railChevs[i].setVisibility(n ? View.VISIBLE : View.GONE);
            if (n) railWhat[i].setText(whatIsSet(i));
            railNames[i].setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, kit.px(n ? 30 : 23));
            ViewGroup.LayoutParams icl = railItems[i].getChildAt(0).getLayoutParams();
            icl.width = icl.height = kit.px(n ? 40 : 26);
        }
        backBar(); // its name: Settings, or the open section's
        LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) scroll.getLayoutParams();
        sl.leftMargin = n ? 0 : kit.px(64);
        scroll.setLayoutParams(sl);
        styleRail(); // upright the list marks a section only once one was picked
    }

    /** Upright on a phone the Back bar names where you are: Settings (the list), or the section that is open. */
    @Override
    String backTitle() { return listShown ? "Settings" : NAMES[section]; }

    /** The list's line under a section's name: what is set there now, or what it holds. */
    private String whatIsSet(int s) {
        switch (s) {
            case SERVER: { Store.Server act = store.active(); return act == null ? "No server yet" : act.inSentence().equals("your server") ? "Your server and sign-in" : act.name.trim(); }
            case HOME: return "Rows, covers and colours";
            case PLAYERS: return "Seats, controllers and phones";
            case STREAMING: return store.playWithOthers() ? "Others can join your games" : "Closed: nobody can join your games";
            case WEB: return "How the website view looks";
            default: {
                boolean update = !store.updateFound().isEmpty() && Updates.compare(store.updateFound(), BuildInfo.VERSION) > 0;
                return "Version " + BuildInfo.VERSION + (update ? " \u00B7 " + store.updateFound() + " is ready" : "");
            }
        }
    }

    /** Upright: a section was picked in the list; it opens across the page. */
    private void openFromList(int idx) {
        listShown = false;
        picked = true;
        arrange();
        scroll.scrollTo(0, 0);
        if (idx != section) { show(idx, true); return; }
        renderBody(null, true); // the same section again: built afresh, as a section opened from the list is
        if (section == PLAYERS) players.start();
    }

    /** Upright: back from a section to the list of sections. Waiting for a controller stops, as leaving a section does. */
    private void showList() {
        if (section == PLAYERS) { players.leave(); players.stop(); }
        listShown = true;
        arrange();
        railItems[section].requestFocus();
    }

    private void styleRail() {
        for (int i = 0; i < railItems.length; i++) {
            LinearLayout item = railItems[i];
            boolean n = Look.narrow(this);
            boolean on = i == section && (picked || !n); // (a TV is never narrow: as before)
            // upright each row is a card of its own (a list to tap); beside a section only the open one is filled
            Drawable face = on || n ? ui.round(Look.CARD, n ? 24 : 16) : new GradientDrawable();
            item.setBackground(Look.control(this, face, n ? 24 : 16));
            // a background swapped on a shown view fades in from nothing and that fade never runs (the view doesn't
            // know the new drawable yet when it starts): show the current state at once
            item.getBackground().jumpToCurrentState();
            ((ImageView) item.getChildAt(0)).setImageDrawable(Icons.draw(ICONS[i], on ? Look.LAVENDER : Look.DIM));
            railNames[i].setTextColor(on || n ? Look.TEXT : Look.MUTED);
            railNames[i].setTypeface(Look.font(n ? 700 : 500));
        }
    }

    private String[] hintPairs() {
        String ok = section == SERVER ? "Open" : section == ABOUT ? "Choose" : section == PLAYERS
                ? (players.waiting() ? "Pick a seat · A on a controller takes it" : "Pick a seat · OK on an empty one adds a player") : "Change";
        // Back goes to whatever opened Settings (the library, the website view, Play together): say so plainly
        String back = getIntent().getStringExtra(EXTRA_BACK);
        return new String[]{"OK", ok, "LB RB", "Sections", "Back", players.waiting() ? "Cancel" : isTaskRoot() ? "Your library"
                : back != null ? back : "Leave Settings"};
    }

    private void updateHints() {
        int at = root.indexOfChild(hints);
        if (at >= 0) root.removeViewAt(at);
        hints = ui.hints(hintPairs());
        root.addView(hints, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.px(85), Gravity.BOTTOM));
    }

    /** Shows another section; focusIt: focus its first item (else focus stays where it is, e.g. on the rail). */
    private void show(int s, boolean focusIt) {
        if (!Look.narrow(this)) listShown = false; // a section picked sideways stays open when the phone turns upright
        picked = true;
        if (s == section) { if (focusIt) focusStart(); return; }
        if (section == PLAYERS) players.leave();
        section = s;
        styleRail();
        backBar();
        scroll.scrollTo(0, 0);
        renderBody(null, focusIt);
        if (section == PLAYERS && pageShown()) players.start();
    }

    private void switchSection(int by) {
        boolean inRail = getCurrentFocus() != null && SettingsKit.inside(getCurrentFocus(), rail);
        int s = (section + by + IDS.length) % IDS.length;
        show(s, !inRail);
        if (inRail) railItems[s].requestFocus();
    }

    private void focusStart() {
        View v = startKey == null ? null : keyed.get(startKey);
        if (v == null) for (View k : keyed.values()) { v = k; break; }
        if (v != null) v.requestFocus();
    }

    /** Remembers a focusable view of the section under a name, so a rebuild can put focus back on it. */
    <T extends View> T key(String k, T v) {
        keyed.put(k, v);
        if (Device.touch(this)) Look.mark(v, k); // a turn keeps this item in view (Look.anchor)
        return v;
    }

    String focusedKey() {
        View f = getCurrentFocus();
        if (f == null) return null;
        for (Map.Entry<String, View> e : keyed.entrySet()) if (e.getValue() == f) return e.getKey();
        for (Map.Entry<String, View> e : keyed.entrySet()) if (SettingsKit.inside(f, e.getValue())) return e.getKey();
        return null;
    }

    /** Builds the section again. focusKey: put focus there; else focusStart: the section's first item. */
    void renderBody(String focusKey, boolean focusStart) {
        keyed.clear();
        startKey = null;
        SettingsKit.Col col = kit.column(22);
        boolean n = Look.narrow(this);
        int edge = Look.edge(this);
        if (n) col.v.setPadding(kit.px(edge), kit.px(12), kit.px(edge), kit.px(90));
        else col.v.setPadding(0, kit.px(72), kit.px(96), kit.px(90));
        LinearLayout head = kit.vcol();
        // (upright on a phone the Back bar carries the section's name, and Back goes to the list of sections)
        if (!n) head.addView(ui.text(NAMES[section], 48, Look.TEXT, 700));
        String intro = intro(section);
        if (!intro.isEmpty()) {
            TextView t = ui.text(intro, 22, Look.MUTED, 400);
            t.setMaxWidth(kit.px(n ? Look.dw(this) - 2 * edge : 1000));
            LinearLayout.LayoutParams tl = LibraryUi.wrap();
            tl.topMargin = n ? 0 : kit.px(8);
            head.addView(t, tl);
        }
        if (head.getChildCount() > 0) kit.add(col, head, false);
        switch (section) {
            case SERVER: buildServer(col); break;
            case HOME: buildHome(col); break;
            case PLAYERS: startKey = players.build(col); break;
            case STREAMING: buildStreaming(col); break;
            case WEB: buildWeb(col); break;
            default: buildAbout(col); break;
        }
        // no scrollTo here: the new content has no height yet, so ScrollView would clamp to 0 (jump to the top).
        // Its own layout keeps the old scroll position, clamped to the new content.
        scroll.removeAllViews();
        scroll.addView(col.v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateHints();
        View want = focusKey == null ? null : keyed.get(focusKey);
        if (want != null) want.requestFocus();
        else if (focusStart || focusKey != null) focusStart(); // the item that had focus is gone (a server removed)
        else if (getCurrentFocus() == null || !getCurrentFocus().isAttachedToWindow()) railItems[section].requestFocus();
        // once laid out, keep the focused item in the band (scrollIntoView does nothing before layout)
        scroll.post(() -> {
            View f = getCurrentFocus();
            if (f != null && SettingsKit.inside(f, scroll)) Look.scrollIntoView(scroll, f);
        });
    }

    /** A card's button: at its right end sideways, under its text upright (the update card). */
    private void under(LinearLayout.LayoutParams bl, boolean narrow) {
        if (narrow) { bl.leftMargin = -kit.in; bl.topMargin = kit.px(16) - kit.in; }
        else { bl.leftMargin = kit.px(28); bl.rightMargin = -kit.in; }
    }

    private static String intro(int s) {
        switch (s) {
            case SERVER: return "Where your games live and who you are there. One sign-in works at home and away.";
            case HOME: return "How Home is laid out and what the covers show.";
            case PLAYERS: return "Four seats, like the console. A controller keeps its seat; a new player takes the next free one.";
            case STREAMING: return "Games on streamed consoles run on your server and arrive as video.";
            case WEB: return "Shapes the website view; the library screens are not affected.";
            default: return "";
        }
    }

    // ---- keys: rail, LB / RB, waiting for a controller ---------------------------------------------------------

    @Override
    protected boolean keys(KeyEvent e) {
        if (section == PLAYERS && players.key(e)) return true;
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1 || k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_PAGE_DOWN) {
            if (down && e.getRepeatCount() == 0) switchSection(k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_PAGE_UP ? -1 : 1);
            return true;
        }
        View f = getCurrentFocus();
        if (down && f != null) {
            boolean inRail = SettingsKit.inside(f, rail);
            if (inRail) {
                int at = -1;
                for (int i = 0; i < railItems.length; i++) if (railItems[i] == f) at = i;
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT) { show(at >= 0 ? at : section, true); return true; }
                if (k == KeyEvent.KEYCODE_DPAD_UP && at == 0) return true;
                if (k == KeyEvent.KEYCODE_DPAD_DOWN && at == railItems.length - 1) return true;
            } else if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                int dir = k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : View.FOCUS_DOWN;
                View next = f.focusSearch(dir);
                boolean toRail = next == null || SettingsKit.inside(next, rail);
                if (k == KeyEvent.KEYCODE_DPAD_LEFT && toRail) { railItems[section].requestFocus(); return true; }
                if (k != KeyEvent.KEYCODE_DPAD_LEFT && next != null && SettingsKit.inside(next, rail)) return true; // up / down stay in the section
            }
        }
        return super.keys(e);
    }

    // ---- Server & sign-in ------------------------------------------------------------------------------------

    private void buildServer(SettingsKit.Col col) {
        final Store.Server active = store.active();
        List<Store.Server> all = store.servers();
        if (active != null) SettingsKit.refresh(this, active, () -> { if (section == SERVER || section == STREAMING || section == ABOUT) renderBody(focusedKey(), false); });
        if (all.isEmpty()) {
            LinearLayout c = kit.card(28, 30, () -> startActivity(new Intent(this, ServersActivity.class).putExtra(ServersActivity.EXTRA_ADD, true)));
            c.setOrientation(LinearLayout.HORIZONTAL);
            c.setGravity(Gravity.CENTER_VERTICAL);
            c.addView(kit.iconTile(Icons.I.SERVER, 96, 48));
            LinearLayout t = kit.titled("No server yet", 28, "Add your RomM server: Yosemite Arcade finds it on this network, or you type its address.", 19, 8);
            LinearLayout.LayoutParams tl = SettingsKit.weight();
            tl.leftMargin = kit.px(28);
            c.addView(t, tl);
            c.addView(ui.iconView(Icons.I.CHEV, Look.MUTED, 32));
            kit.add(col, key("srv_add_card", c), true);
            startKey = "srv_add_card";
        }
        View lastCard = null;
        if (active != null) { kit.add(col, lastCard = serverCard(active, true), true); startKey = "srv_" + active.id; }
        for (Store.Server s : all) if (active == null || !s.id.equals(active.id)) {
            kit.add(col, lastCard = serverCard(s, false), true);
            if (startKey == null) startKey = "srv_" + s.id;
        }

        View people = active == null ? null : key("profiles", ui.button(LibraryUi.SECONDARY, "Who's playing", null, LibraryUi.S_64,
                () -> startActivity(new Intent(this, ProfilesActivity.class))));
        View signIn = active == null ? null : key("signin", ui.button(LibraryUi.SECONDARY, "Sign in", null, LibraryUi.S_64,
                () -> Party.askFirst(this, "Signing in as someone else", "sign in",
                        () -> startActivity(new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Server & sign-in")))));
        // with no server yet the "No server yet" card above already adds one: no second control for the same thing
        // a new server becomes the one in use: a party on this one can't come along
        View add = all.isEmpty() ? null : key("srv_add", ui.button(LibraryUi.SECONDARY, "Add a server", null, LibraryUi.S_64,
                () -> Party.askFirst(this, "Adding a server switches " + Device.here(this) + " to it, which", "add a server", () -> {
                    if (Party.in()) Party.leave();
                    startActivity(new Intent(this, ServersActivity.class).putExtra(ServersActivity.EXTRA_ADD, true));
                })));
        View out = active == null ? null : key("signout", ui.button(LibraryUi.DANGER, "Sign out", null, LibraryUi.S_64, () ->
                Party.askFirst(this, "Signing out", "sign out", () -> Dlg.confirm(this, "Sign out of RomM?", "The server stays; " + Device.say(this, "you sign in again with your phone. ", "you sign in again. ")
                        + "The sign-in screen opens next.", "Cancel", "Sign out", true, () -> {
                    if (Party.in()) Party.leave();
                    Auth.signOut(this); // RomM's web sign-in and this TV's code sign-in
                    Who.person(true); // out of the hangout too: it carries that person's name
                    Profiles.forgetActive(this); // and that person's profile on this TV
                    store.touch(); // the website view reloads on return
                    Toasts.show(this, "Signed out", Toasts.OK);
                    startActivity(new Intent(this, SignInActivity.class));
                }))));
        // "Forget this TV's code sign-in" is folded into Sign out (gaps.md §9): it ends both sign-ins
        kit.add(col, kit.buttons(16, people, signIn, add, out), true);
        // Down from the wide card lands on the row's first button, as on the board: Android's own pick is the button
        // nearest the card's middle, which is Sign out
        View firstBtn = people != null ? people : signIn != null ? signIn : add;
        if (lastCard != null && firstBtn != null) {
            if (firstBtn.getId() == View.NO_ID) firstBtn.setId(View.generateViewId());
            lastCard.setNextFocusDownId(firstBtn.getId());
        }

        String[] starts = {"Your library", "The RomM website", "Settings"};
        LinearLayout seg = ui.seg(starts, store.startScreen(), i -> store.setStartScreen(i));
        keySeg("start", seg);
        kit.add(col, kit.sideCard("When Yosemite Arcade starts", Device.tv(this) ? "Where the TV lands when you open the app" : "What you see first when you open the app", seg), false);

        LinearLayout reset = kit.card(28, 30, null);
        GradientDrawable rb = ui.round(Look.CARD, 24);
        rb.setStroke(Math.max(1, kit.px(1)), Look.RED_LINE);
        reset.setBackground(rb);
        boolean n = Look.narrow(this);
        reset.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        reset.setGravity(n ? Gravity.START : Gravity.CENTER_VERTICAL);
        LinearLayout rt = kit.titled("Reset Yosemite Arcade", 24, "Erases " + Device.here(this) + "'s servers, sign-ins, players and settings, as if just installed. "
                + "Your games, saves and RomM account are not touched.", 18, 4);
        ((TextView) rt.getChildAt(1)).setMaxWidth(kit.px(760));
        reset.addView(rt, n ? LibraryUi.wrap() : SettingsKit.weight());
        TextView rbtn = key("reset", ui.button(LibraryUi.DANGER, "Reset…", null, LibraryUi.S_56, () -> {
            Party.askFirst(this, "Resetting Yosemite Arcade", "reset", () -> {
                Dlg d = Dlg.confirm(this, "Reset Yosemite Arcade?", "Forgets your servers, players and settings on " + Device.here(this) + ". Nothing on your server changes.",
                        "Cancel", "Reset", true, this::reset);
                View cancel = d.getButton(android.content.DialogInterface.BUTTON_NEGATIVE);
                if (cancel != null) cancel.requestFocus(); // a stray OK must not wipe the TV
            });
        }));
        LinearLayout.LayoutParams rbl = (LinearLayout.LayoutParams) rbtn.getLayoutParams();
        if (n) { rbl.leftMargin = -kit.in; rbl.topMargin = kit.px(16) - kit.in; } // under the text upright
        else { rbl.rightMargin = -kit.in; rbl.leftMargin = kit.px(24); }
        reset.addView(rbtn, rbl);
        kit.add(col, reset, false);
    }

    private View serverCard(final Store.Server s, final boolean isActive) {
        // OK on the server in use edits it; OK on another switches to it (gaps.md §9), then OK again edits it
        LinearLayout c = kit.card(28, 30, () -> {
            if (isActive) { startActivity(new Intent(this, ServersActivity.class).putExtra(ServersActivity.EXTRA_EDIT, s.id)); return; }
            Party.askFirst(this, "Using " + s.displayName() + " instead", "switch servers", () -> useServer(s));
        });
        c.setOrientation(LinearLayout.HORIZONTAL);
        return serverCardBody(c, s, isActive);
    }

    /** Switches this TV to another of its servers (a party on the last one can't come along). */
    private void useServer(Store.Server s) {
        if (Party.in()) Party.leave();
        Who.server(this, store, s.id); // (that server's own code sign-in, before the card asks who is signed in)
        Store.Server act = store.active();
        signInSeen = act == null ? "" : act.id + "|" + store.token(act.id);
        Toasts.show(this, "Using " + s.displayName() + " · " + Device.say(this, "OK again to edit it", "Tap again to edit it"), Toasts.OK);
        renderBody("srv_" + s.id, false);
    }

    private View serverCardBody(LinearLayout c, final Store.Server s, final boolean isActive) {
        c.setGravity(Gravity.TOP);
        boolean n = Look.narrow(this); // upright: no icon tile, and the state under the name (no room beside it)
        if (!n) c.addView(kit.iconTile(Icons.I.SERVER, 96, 48));

        SettingsKit.ServerStatus st = isActive ? SettingsKit.status(s) : null;
        boolean checked = st != null && st.checkedAt > 0;
        LinearLayout info = kit.vcol();
        LinearLayout head = kit.hrow();
        int dotColor, stateColor;
        String state;
        if (!isActive) { dotColor = Look.FAINT; stateColor = Look.DIM; state = "· saved, not in use"; }
        else if (!checked) { dotColor = Look.DIM; stateColor = Look.DIM; state = "· checking…"; }
        else if (st.homeMs >= 0) { dotColor = Look.GREEN; stateColor = Look.GREEN; state = "· connected at home"; }
        else if (st.awayMs >= 0) { dotColor = Look.GREEN; stateColor = Look.GREEN; state = "· connected away from home"; }
        else { dotColor = Look.RED; stateColor = Look.RED; state = "· can't be reached right now"; }
        head.addView(kit.dot(dotColor, 14));
        TextView name = ui.text(s.displayName(), 28, Look.TEXT, 700);
        name.setSingleLine(true);
        if (n) name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = n ? SettingsKit.weight() : LibraryUi.wrap();
        nl.leftMargin = kit.px(12);
        head.addView(name, nl);
        TextView stt = ui.text(n ? state.replaceFirst("^· ", "") : state, 19, stateColor, 400);
        LinearLayout.LayoutParams stl = LibraryUi.wrap();
        if (n) stl.leftMargin = kit.px(26); // under the name, past the dot
        else stl.leftMargin = kit.px(12);
        if (!n) head.addView(stt, stl);
        info.addView(head);
        if (n) info.addView(stt, stl);

        LinearLayout det = kit.vcol();
        String when = checked ? " · checked " + SettingsKit.time(this, st.checkedAt) : "";
        det.addView(addressDetail("Home", s.local, st == null ? -2 : st.homeMs, when, true));
        det.addView(gapped(addressDetail("Away", s.remote, st == null ? -2 : st.awayMs, when, false), 10));
        if (isActive) {
            boolean code = store.token(s.id) != null;
            String who, meta;
            int wc = Look.TEXT;
            if (st == null || !checked) { who = "…"; meta = ""; }
            else if (st.user != null) {
                who = st.user + (st.role != null && !st.role.isEmpty() ? " · " + st.role : "");
                boolean web = Auth.webSignedIn(s);
                meta = web ? "fully signed in" + (code ? " · " + Device.here(this) + " is approved too" : "")
                        : Device.say(this, "with a code · sign in again with your phone for messages and parties",
                                "with a code · sign in again with your username and password for messages and parties");
            } else if (st.meKnown) { who = "Not signed in"; meta = "Sign in below"; wc = Look.AMBER; }
            else { who = "Unknown"; meta = "the server didn't answer"; wc = Look.DIM; }
            det.addView(gapped(kit.detail("Signed in", who, meta, wc), 10));
            String ver = st != null && !st.version.isEmpty() ? "RomM " + st.version : "RomM";
            String counts = st != null && st.consoles >= 0 ? st.consoles + " consoles" + (st.games >= 0 ? " · " + SettingsKit.count(st.games) + " games" : "") : "";
            det.addView(gapped(kit.detail("Server", ver, counts, Look.TEXT), 10));
        }
        LinearLayout.LayoutParams dl = LibraryUi.wrap();
        dl.topMargin = kit.px(16);
        info.addView(det, dl);
        LinearLayout.LayoutParams il = SettingsKit.weight();
        il.leftMargin = n ? 0 : kit.px(28);
        c.addView(info, il);
        ImageView chev = ui.iconView(Icons.I.CHEV, Look.MUTED, 32);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(kit.px(32), kit.px(32));
        cl.gravity = Gravity.CENTER_VERTICAL;
        cl.leftMargin = kit.px(16);
        c.addView(chev, cl);
        return key("srv_" + s.id, c);
    }

    /** ms: -2 not checked, -1 didn't answer. */
    private View addressDetail(String label, String address, int ms, String when, boolean home) {
        if (address == null) return kit.detail(label, "Not set", Device.say(this, "OK on the card to add one", "Tap the card to add one"), Look.DIM);
        String meta = ms == -2 ? "" : ms >= 0 ? ms + " ms" + when : (home ? "didn't answer (normal away from home)" : "didn't answer") + when;
        return kit.detail(label, address, meta, Look.TEXT);
    }

    private View gapped(View v, float top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = kit.px(top);
        v.setLayoutParams(l);
        return v;
    }

    /**
     * "Are you still playing?": how long a game may go untouched before it asks (IdleWatch). On by default; Never
     * needs a second yes, and falls back to the choice before when that is not given. Debug mode adds 1 minute.
     */
    private void stillPlayingCard(SettingsKit.Col col) {
        final boolean debug = store.debug();
        final int[] minutes = new int[IdleWatch.MINUTES.length + (debug ? 1 : 0)];
        final String[] names = new String[minutes.length];
        if (debug) { minutes[0] = 1; names[0] = "1 min (test)"; }
        System.arraycopy(IdleWatch.MINUTES, 0, minutes, debug ? 1 : 0, IdleWatch.MINUTES.length);
        System.arraycopy(IdleWatch.NAMES, 0, names, debug ? 1 : 0, IdleWatch.NAMES.length);
        int at = Store.indexOf(minutes, store.stillPlayingMinutes(), debug ? 1 : 0);
        final int[] was = {at};
        final LinearLayout[] seg = new LinearLayout[1];
        seg[0] = ui.seg(names, at, i -> {
            if (i == was[0]) return;
            if (minutes[i] != 0) { was[0] = i; store.setStillPlayingMinutes(minutes[i]); return; }
            final int back = was[0];
            // (child i of a seg is option i: pressing the old one puts the choice back)
            final Runnable undo = () -> { View old = seg[0].getChildAt(back); if (old != null) old.performClick(); };
            Ui.dialog(this, "Never ask?")
                    .setMessage("A game left running keeps its console busy until someone closes it: nobody else on your "
                            + "server can play there meanwhile, also after " + (Device.tv(this) ? "the TV" : Device.here(this)) + " is switched off.")
                    .setPositiveButton("Keep asking", (d, w) -> undo.run())
                    .setNegativeButton("Never ask", (d, w) -> { was[0] = i; store.setStillPlayingMinutes(0); })
                    .setOnCancelListener(d -> undo.run())
                    .setPrimaryFirst(true)
                    .show();
        });
        keySeg("stillplaying", seg[0]);
        kit.add(col, kit.sideCard("Are you still playing?", "A game nobody has touched for this long asks, then saves and closes two minutes "
                + "later. Not asked while someone else is in your game.", seg[0]), false);
    }

    /** Names a segmented control's options "<prefix>_<n>" so a rebuild can return focus there. */
    private void keySeg(String prefix, LinearLayout seg) {
        for (int i = 0; i < seg.getChildCount(); i++) key(prefix + "_" + i, seg.getChildAt(i));
    }

    private void reset() {
        if (Party.in()) Party.leave();
        Who.person(true); // (out of the hangout, which carries the last person's name)
        store.resetAll();
        ChatStore.forgetAll(this); // (a phone's chat history; nothing on a TV)
        Outbox.forgetAll(this);    // (and its messages that wait)
        // what else the app wrote down about this library and what was done here
        getSharedPreferences("game_counts", MODE_PRIVATE).edit().clear().commit();
        getSharedPreferences("setup_tips", MODE_PRIVATE).edit().clear().commit();
        DebugLog.clear(this);
        ImageCache.shared(this).clear();
        CoreCache.shared(this).clear();
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        WebStorage.getInstance().deleteAllData();
        // in a new process, as a profile switch does: nothing kept in memory outlives the reset. With no server
        // left the library opens the first-run setup.
        Profiles.restart(this);
    }

    // ---- Home & library --------------------------------------------------------------------------------------

    private View[] swatches;

    private void buildHome(SettingsKit.Col col) {
        LinearLayout two = kit.hrow();
        two.setGravity(Gravity.TOP);
        boolean n = Look.narrow(this); // upright: the rows card, then the cards beside it, one under the other
        if (n) two.setOrientation(LinearLayout.VERTICAL);

        // rows on Home: show / hide / move
        LinearLayout rows = kit.card(28, 30, null);
        rows.addView(kit.title("Rows on Home", 24));
        TextView rs = kit.sub(Device.say(this, "OK on a row: show or hide it, move it up or down. Home follows this order.",
                "Tap a row: show or hide it, move it up or down. Home follows this order."), 18);
        LinearLayout.LayoutParams rsl = LibraryUi.wrap();
        rsl.topMargin = kit.px(10);
        rows.addView(rs, rsl);
        SettingsKit.Col list = kit.column(10);
        LinearLayout fixed = kit.hrow();
        GradientDrawable fb = ui.round(0, 16);
        fb.setStroke(Math.max(1, kit.px(1)), Look.RAISED);
        fixed.setBackground(fb);
        fixed.setPadding(kit.px(20), 0, kit.px(20), 0);
        fixed.setMinimumHeight(kit.px(62));
        fixed.addView(ui.iconView(Icons.I.HISTORY, Look.MUTED, 22));
        TextView ft = ui.text("Continue playing + Jump back in", 21, Look.MUTED, 500);
        ft.setSingleLine(true);
        ft.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ftl = SettingsKit.weight();
        ftl.leftMargin = kit.px(16);
        fixed.addView(ft, ftl);
        fixed.addView(ui.text("always first", 17, Look.DIM, 400));
        kit.add(list, fixed, false);
        List<String> order = UiPrefs.homeRows(this);
        for (int i = 0; i < order.size(); i++) {
            final String id = order.get(i);
            final int at = i;
            final int count = order.size();
            LinearLayout r = kit.hrow();
            r.setBackground(Look.control(this, ui.round(Look.CARD, 16), 16));
            Look.noShadow(r);
            r.setPadding(kit.px(20) + kit.in, 0, kit.px(20) + kit.in, 0);
            r.setMinimumHeight(kit.px(62) + 2 * kit.in);
            r.addView(ui.iconView(Icons.I.MENU, Look.DIM, 22));
            TextView t = ui.text(UiPrefs.homeRowName(id), 21, Look.TEXT, 500);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tl = SettingsKit.weight();
            tl.leftMargin = kit.px(16);
            r.addView(t, tl);
            r.addView(ui.onOff("On", "Off", UiPrefs.homeRowShown(this, id)));
            ui.clickable(r, () -> homeRow(id, at, count));
            ui.lift(r);
            kit.add(list, key("hr_" + id, r), true);
            if (i == 0) startKey = "hr_" + id;
        }
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = kit.px(18);
        ll.width = ViewGroup.LayoutParams.MATCH_PARENT;
        rows.addView(list.v, ll);
        two.addView(rows, new LinearLayout.LayoutParams(n ? ViewGroup.LayoutParams.MATCH_PARENT : kit.px(560), ViewGroup.LayoutParams.WRAP_CONTENT));

        // what the covers show, the look of Home
        SettingsKit.Col right = kit.column(14);
        SpannableStringBuilder sample = new SpannableStringBuilder("Under each cover, from RomM's file names. Looks like: ");
        int st = sample.length();
        sample.append("🇺🇸 EN · Streamed");
        sample.setSpan(new ForegroundColorSpan(Look.SOFT), st, sample.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        LinearLayout lang = ui.seg(UiPrefs.LANG_NAMES, UiPrefs.coverLanguage(this), i -> UiPrefs.setCoverLanguage(this, i));
        keySeg("lang", lang);
        LinearLayout langCard = kit.stackCard("Region and language on covers", null, lang);
        TextView ls = kit.sub("", 17);
        ls.setText(sample);
        LinearLayout.LayoutParams lsl = LibraryUi.wrap();
        lsl.topMargin = kit.px(4);
        ((LinearLayout) langCard.getChildAt(0)).addView(ls, lsl);
        kit.add(right, langCard, false);
        LinearLayout reg = ui.seg(UiPrefs.REGION_NAMES, UiPrefs.preferredRegion(this), i -> UiPrefs.setPreferredRegion(this, i));
        keySeg("reg", reg);
        kit.add(right, kit.stackCard("Preferred version", "When a game comes in several regions, this one is shown first. Off: RomM's own pick", reg), false);
        LinearLayout bd = ui.seg(UiPrefs.BACKDROP_NAMES, UiPrefs.homeBackdrop(this), i -> UiPrefs.setHomeBackdrop(this, i));
        keySeg("bd", bd);
        kit.add(right, kit.stackCard("Backdrop on Home", "Artwork behind the top of Home", bd), false);
        LinearLayout shape = ui.seg(UiPrefs.SHAPE_NAMES, UiPrefs.coverShape(this), i -> { UiPrefs.setCoverShape(this, i); Library.trimMemory(); });
        keySeg("shape", shape);
        kit.add(right, kit.stackCard("Cover shape", "Box's own shape: same height, as wide as each console's box art. Same size: equal tiles, the whole cover inside", shape), false);
        kit.add(right, key("ttitles", kit.tog("Titles under covers", "Name, language and how it plays", UiPrefs.coverTitles(this), 80,
                on -> UiPrefs.setCoverTitles(this, on))), true);
        kit.add(right, key("tbadge", kit.tog("Console on covers", "The small badge on the art", UiPrefs.coverConsole(this), 80,
                on -> UiPrefs.setCoverConsole(this, on))), true, 10);
        kit.add(right, key("tbar", kit.tog("Completion bars", "On your recent games", UiPrefs.completionBars(this), 80,
                on -> UiPrefs.setCompletionBars(this, on))), true, 10);
        int idleAt = 0;
        for (int i = 0; i < UiPrefs.IDLE_MINUTES.length; i++) if (UiPrefs.IDLE_MINUTES[i] == UiPrefs.idleMinutes(this)) idleAt = i;
        LinearLayout idle = ui.seg(UiPrefs.IDLE_NAMES, idleAt, i -> UiPrefs.setIdleMinutes(this, UiPrefs.IDLE_MINUTES[i]));
        keySeg("idle", idle);
        kit.add(right, kit.stackCard("Idle screen", Device.tv(this) ? "Slowly shows artwork from your library when nobody touches the TV"
                : "Slowly shows artwork from your library when nobody has used the app for a while", idle), false);
        LinearLayout acc = kit.hrow();
        swatches = new View[UiPrefs.ACCENT_COLORS.length];
        for (int i = 0; i < swatches.length; i++) {
            final int idx = i;
            View sw = new View(this);
            sw.setContentDescription(UiPrefs.ACCENT_NAMES[i]);
            Look.noShadow(sw);
            ui.clickable(sw, () -> {
                UiPrefs.setAccent(this, idx);
                // Ui.applyDisplayMode also applies the accent setting (Look.applyAccent on main); then the whole frame is
                // built again so the rail, eyebrow and buttons show the new colour at once
                Ui.applyDisplayMode(this);
                buildFrame();
                renderBody("acc_" + idx, false);
                Toasts.show(this, "Accent colour: " + UiPrefs.ACCENT_NAMES[idx].toLowerCase(java.util.Locale.ROOT) + " (buttons, selected tabs)");
            });
            ui.lift(sw);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(kit.px(68) + 2 * kit.in, kit.px(68) + 2 * kit.in);
            if (i > 0) sl.leftMargin = kit.px(2) - 2 * kit.in;
            acc.addView(key("acc_" + i, sw), sl);
            swatches[i] = sw;
        }
        styleSwatches();
        LinearLayout accCard = kit.stackCard("Accent colour", "Buttons and the selected tab", acc);
        ((LinearLayout.LayoutParams) acc.getLayoutParams()).leftMargin = -kit.in - kit.px(6); // the 56 px circles line up with the text
        kit.add(right, accCard, false);
        LinearLayout.LayoutParams rl = n ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : SettingsKit.weight();
        if (n) rl.topMargin = kit.px(14);
        else rl.leftMargin = kit.px(28);
        two.addView(right.v, rl);
        kit.add(col, two, false);
    }

    private void styleSwatches() {
        if (swatches == null) return;
        int on = UiPrefs.accent(this);
        for (int i = 0; i < swatches.length; i++) {
            Drawable colour = Look.oval(UiPrefs.ACCENT_COLORS[i]);
            Drawable face;
            if (i == on) {
                LayerDrawable l = new LayerDrawable(new Drawable[]{Look.oval(Look.TEXT), Look.oval(Look.CARD), colour});
                l.setLayerInset(1, kit.px(3), kit.px(3), kit.px(3), kit.px(3));
                l.setLayerInset(2, kit.px(6), kit.px(6), kit.px(6), kit.px(6));
                face = l;
            } else {
                LayerDrawable l = new LayerDrawable(new Drawable[]{colour});
                l.setLayerInset(0, kit.px(6), kit.px(6), kit.px(6), kit.px(6));
                face = l;
            }
            swatches[i].setBackground(Look.control(this, face, 34, Look.CARD, kit.px(3), kit.px(4)));
        }
    }

    private void homeRow(final String id, final int at, final int count) {
        final boolean shown = UiPrefs.homeRowShown(this, id);
        final String name = UiPrefs.homeRowName(id);
        Ui.dialog(this, name).setMessage("Rows show on Home in the order of this list.")
                .setItems(new CharSequence[]{shown ? "Hide from Home" : "Show on Home", "Move up", "Move down"}, (d, w) -> {
                            if (w == 0) {
                                UiPrefs.setHomeRowShown(this, id, !shown);
                                Toasts.show(this, name + (shown ? " is hidden from Home" : " is back on Home"), Toasts.OK);
                            } else if (UiPrefs.moveHomeRow(this, id, w == 1 ? -1 : 1)) {
                                Toasts.show(this, name + " moved " + (w == 1 ? "up" : "down"), Toasts.OK);
                            } else {
                                Toasts.show(this, name + " is already " + (w == 1 ? "first" : "last"));
                            }
                            renderBody("hr_" + id, false);
                        }).show();
    }

    // ---- Streaming & picture -----------------------------------------------------------------------------------

    private void buildStreaming(SettingsKit.Col col) {
        Store.Server active = store.active();
        if (active != null) SettingsKit.refresh(this, active, () -> { if (section == SERVER || section == STREAMING || section == ABOUT) renderBody(focusedKey(), false); });

        final LibraryUi.OnOff[] own = new LibraryUi.OnOff[1];
        LinearLayout ownCard = kit.card(28, 30, () -> {
            boolean now = !own[0].isOn();
            own[0].show(now, true);
            store.setNativeStreams(now);
        });
        ownCard.setOrientation(LinearLayout.HORIZONTAL);
        ownCard.setGravity(Gravity.CENTER_VERTICAL);
        ownCard.addView(kit.iconTile(Icons.I.STREAM, 96, 48));
        LinearLayout ot = kit.titled("Yosemite Arcade's own stream player", 26, "Less delay, sound in step with the picture and a smoother picture than "
                + "RomM's web player. Off: streamed games open in RomM's own web player instead.", 18, 6);
        LinearLayout.LayoutParams otl = SettingsKit.weight();
        otl.leftMargin = kit.px(28);
        ownCard.addView(ot, otl);
        own[0] = (LibraryUi.OnOff) ui.onOff("On", "Off", store.nativeStreams());
        LinearLayout.LayoutParams ool = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, kit.px(34));
        ool.leftMargin = kit.px(24);
        ownCard.addView(own[0], ool);
        kit.add(col, key("own", ownCard), true);
        startKey = "own";

        boolean visible = !store.hidden(), open = store.playWithOthers();
        SpannableStringBuilder v = new SpannableStringBuilder();
        span(v, visible ? "Visible" : "Hidden", visible ? Look.GREEN : Look.MUTED);
        span(v, "  ·  ", Look.FAINT);
        span(v, "Others can join: " + (open ? "Open" : "Closed"), open ? Look.GREEN : Look.MUTED);
        kit.add(col, key("together", kit.link("Play together", "Visibility and who can join your games are set there, on your profile card",
                v, 84, () -> startActivity(new Intent(this, TogetherActivity.class)))), true);

        if (Device.tv(this)) { // a TV's own picture mode: a phone or tablet has none to switch (Ui.applyDisplayMode)
            String[] modes = {"1080p, quicker menus", "4K, the TV's own"};
            LinearLayout mode = ui.seg(modes, store.hd1080() ? 0 : 1, i -> {
                store.setHd1080(i == 0);
                Ui.applyDisplayMode(this);
            });
            keySeg("mode", mode);
            kit.add(col, kit.sideCard(is4k() ? "Picture on this 4K TV" : "Picture on 4K TVs", "Streams arrive at 1080p or 720p either way. "
                    + "1080p keeps the menus at 60 fps.", mode), false);
        }

        LinearLayout stream = ui.seg(new String[]{"1080p, sharpest", "720p, half the data"}, store.streamHeight() == 720 ? 1 : 0,
                i -> store.setStreamHeight(i == 1 ? 720 : 1080));
        keySeg("streampic", stream);
        kit.add(col, kit.sideCard("Stream picture", "For games you start. 720p helps on weak Wi-Fi and slow connections; "
                + "the picture is a little softer. In someone else's game their choice counts. Used from the next game.", stream), false);

        LinearLayout quality = ui.seg(new String[]{"Lighter", "Standard", "Sharper"}, store.streamQuality(), i -> store.setStreamQuality(i));
        keySeg("streamq", quality);
        kit.add(col, kit.sideCard("Picture quality", "How much data the picture gets, for games you start. Sharper shows more detail "
                + "in fast scenes and needs " + (Device.tv(this) ? "strong Wi-Fi or a network cable" : "strong Wi-Fi")
                + "; Lighter helps when the picture stutters. In someone else's game their choice counts. "
                + (Device.touch(this) ? "Not used on mobile data. " : "") + "Used from the next game.", quality), false);

        if (Device.touch(this)) { // a phone or tablet can be on mobile data; a TV never is
            LinearLayout mobile = ui.seg(new String[]{"720p, about 3.6 GB an hour", "1080p, about 7 GB an hour"},
                    store.mobileHeight() == 1080 ? 1 : 0, i -> store.setMobileHeight(i == 1 ? 1080 : 720));
            keySeg("mobilepic", mobile);
            kit.add(col, kit.sideCard("On mobile data", "Used on mobile data and other metered connections, such as a "
                    + "phone's hotspot. Used from the next game.", mobile), false);
        }

        LinearLayout resume = ui.seg(new String[]{"Go straight in", "Always ask"}, store.resumeAsks() ? 1 : 0, i -> store.setResumeAsks(i == 1));
        keySeg("resume", resume);
        kit.add(col, kit.sideCard("When you press Resume", "Straight in: the newest save state, and the start screen only "
                + "when there's a choice (a newer in-game save). Always ask: pick a save state, an in-game save or a fresh start each time.", resume), false);

        stillPlayingCard(col);

        LinearLayout stats = ui.seg(new String[]{"Off", "Simple", "Detailed"}, Math.max(0, Math.min(2, store.statsLevel())), i -> store.setStatsLevel(i));
        keySeg("stats", stats);
        kit.add(col, kit.sideCard("Stats on screen while you play", "A pill top left, or the full panel", stats), false);

        SettingsKit.ServerStatus st = SettingsKit.status(active);
        LinearLayout conn = kit.card(28, 30, () -> startActivity(new Intent(this, ConnectionTestActivity.class)));
        boolean n = Look.narrow(this); // upright: the numbers under the title, "Details" under them
        conn.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        conn.setGravity(n ? Gravity.START : Gravity.CENTER_VERTICAL);
        conn.addView(kit.titled("Connection", 24, st != null && st.checkedAt > 0 ? "Checked " + SettingsKit.time(this, st.checkedAt) : "Not checked yet", 18, 4));
        LinearLayout nums = kit.hrow();
        if (active != null && active.local != null) nums.addView(metric("Home", st, true));
        if (active != null && active.remote != null) nums.addView(metric("Away", st, false));
        String net = SettingsKit.networkWord(this);
        nums.addView(metricView(SettingsKit.wired(this) ? "Network" : "Wi-Fi", net, net.equals("weak") || net.equals("offline") ? Look.AMBER : Look.TEXT));
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        if (n) nl.topMargin = kit.px(14);
        else nl.leftMargin = kit.px(40);
        conn.addView(nums, nl);
        LinearLayout more = n ? kit.hrow() : conn;
        if (!n) conn.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        more.addView(ui.text("Details", 18, Look.MUTED, 400));
        LinearLayout.LayoutParams chl = new LinearLayout.LayoutParams(kit.px(22), kit.px(22));
        chl.leftMargin = kit.px(8);
        more.addView(ui.iconView(Icons.I.CHEV, Look.MUTED, 22), chl);
        if (n) {
            LinearLayout.LayoutParams ml = LibraryUi.wrap();
            ml.topMargin = kit.px(12);
            conn.addView(more, ml);
        }
        kit.add(col, key("test", conn), true);
    }

    private View metric(String label, SettingsKit.ServerStatus st, boolean home) {
        int ms = st == null || st.checkedAt == 0 ? -2 : home ? st.homeMs : st.awayMs;
        String v = ms == -2 ? "…" : ms < 0 ? "no answer" : ms + " ms";
        int c = ms == -2 ? Look.DIM : ms < 0 ? Look.MUTED : ms > 100 ? Look.AMBER : Look.GREEN;
        return metricView(label, v, c);
    }

    private View metricView(String label, String value, int color) {
        LinearLayout m = kit.vcol();
        TextView l = ui.text(label, 14, Look.LAVENDER, 700);
        Look.caps(l, .14f);
        m.addView(l);
        TextView v = ui.text(value, 28, color, 700);
        LinearLayout.LayoutParams vl = LibraryUi.wrap();
        vl.topMargin = kit.px(6);
        m.addView(v, vl);
        LinearLayout.LayoutParams p = LibraryUi.wrap();
        p.rightMargin = kit.px(40);
        m.setLayoutParams(p);
        return m;
    }

    private static void span(SpannableStringBuilder b, String s, int color) {
        int st = b.length();
        b.append(s);
        b.setSpan(new ForegroundColorSpan(color), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new StyleSpan(Typeface.BOLD), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private boolean is4k() {
        try {
            for (android.view.Display.Mode m : getWindowManager().getDefaultDisplay().getSupportedModes())
                if (m.getPhysicalWidth() > 1920) return true;
        } catch (Exception ignored) { }
        return false;
    }

    // ---- RomM website ----------------------------------------------------------------------------------------------

    private void buildWeb(SettingsKit.Col col) {
        Store.Server sv = store.active();
        LinearLayout open = kit.card(28, 30, () ->
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
        open.setOrientation(LinearLayout.HORIZONTAL);
        open.setGravity(Gravity.CENTER_VERTICAL);
        open.addView(kit.iconTile(Icons.I.WEB, 96, 48));
        LinearLayout tt = kit.titled("Open the " + (sv == null ? "RomM" : sv.displayName()) + " website", 26,
                "Admin, uploads, metadata editing. " + (Device.tv(this) ? "Games on the TV itself also run in this view. " : "In-browser games also run in this view. ")
                        + Device.say(this, "Hold Back there (Hold Select on a controller) for the Yosemite Arcade menu.",
                        "Back opens a game's menu there; Hold Select on a controller opens the Yosemite Arcade menu."), 18, 6);
        LinearLayout.LayoutParams tl = SettingsKit.weight();
        tl.leftMargin = kit.px(28);
        open.addView(tt, tl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(kit.px(32), kit.px(32));
        cl.leftMargin = kit.px(16);
        open.addView(ui.iconView(Icons.I.CHEV, Look.MUTED, 32), cl);
        kit.add(col, key("open", open), true);
        startKey = "open";

        LinearLayout size = ui.seg(new String[]{"Extra large", "Large", "Standard", "Small"},
                Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2), i -> store.setLayoutWidth(Store.LAYOUTS[i]));
        keySeg("size", size);
        kit.add(col, kit.sideCard("Page size", "Standard fits 8 covers a row", size), false);

        String music = store.musicUrl();
        // the sub-line names the stream only when one is set (the board has none)
        LinearLayout musicRow = kit.tog("Background music", music.isEmpty() ? null : Romm.shortForm(music),
                !music.isEmpty(), 80, null);
        musicRow.setOnClickListener(x -> editMusic());
        View gameSound = PageAudio.supported() ? key("gamesound", kit.tog("Game sound through Yosemite Arcade", Device.tv(this) ? "Lower delay on the TV, no crackle" : "Lower delay, no crackle",
                store.nativeGameSound(), 80, store::setNativeGameSound)) : null;
        kit.add(col, kit.grid(12, 3,
                key("effects", kit.tog("Lighter effects", "Fewer blurs and animations", store.perf(), 80, store::setPerf)),
                key("sounds", kit.tog("Sounds", "Moving, pressing and pop-ups, on every screen", store.sounds(), 80, store::setSounds)),
                key("music", musicRow),
                gameSound,
                key("pads", kit.tog("Controllers in the website", "Yosemite Arcade's bridge: in-browser games and RomM's player", store.bridge(), 80, store::setBridge))), true);

        int keepAt = 2;
        for (int i = 0; i < UiPrefs.KEEP_PAGE_MINUTES.length; i++) if (UiPrefs.KEEP_PAGE_MINUTES[i] == UiPrefs.keepPageMinutes(this)) keepAt = i;
        LinearLayout keep = ui.seg(UiPrefs.KEEP_PAGE_NAMES, keepAt, i -> UiPrefs.setKeepPageMinutes(this, UiPrefs.KEEP_PAGE_MINUTES[i]));
        keySeg("bg", keep);
        kit.add(col, kit.sideCard("Keep the page in the background", "So coming back is instant", keep), false);

        if (!store.nativeStreams()) { // only matters with RomM's own stream player
            String[] grace = {"1 min", "3 min", "10 min", "30 min", "Never"};
            LinearLayout g = ui.seg(grace, Store.indexOf(Store.GRACE, store.graceMinutes(), 1), i -> store.setGraceMinutes(Store.GRACE[i]));
            keySeg("grace", g);
            kit.add(col, kit.sideCard("RomM's stream player: keep a game running", "Leave the app mid-game and RomM saves and frees the "
                    + "server after this long", g), false);
        }
    }

    private void editMusic() {
        final android.widget.EditText in = Ui.input(this, "https://… (leave empty for off)", store.musicUrl());
        LinearLayout box = Ui.dialogBox(this);
        box.addView(Ui.note(this, "An internet radio or audio stream address. Plays quietly while you browse the website, never during a game. "
                + "Leave empty to turn music off."));
        box.addView(in);
        Ui.dialog(this, "Background music").setView(box)
                .setPositiveButton("Save", (d, w) -> { store.setMusicUrl(in.getText().toString()); renderBody("music", false); })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
    }

    // ---- Updates & about -----------------------------------------------------------------------------------------

    private Updates.Result upd;     // the last check made on this screen (null: none yet, or it failed)
    private String updError;        // that check failed: why
    private boolean checking;
    private static volatile boolean downloading; // one download at a time, also across screens
    private String updStatus = "";
    private TextView updStatusView, cacheSub;
    private View cacheBar;
    private TextView installButton;

    private void buildAbout(SettingsKit.Col col) {
        Store.Server active = store.active();
        // an update is known from this screen's check, or from the daily check (the library's Update chip)
        boolean own = Updates.own(this); // false in a store's copy: the store updates it
        String found = own ? store.updateFound() : "";
        boolean knownNewer = upd == null && !found.isEmpty() && Updates.compare(found, BuildInfo.VERSION) > 0;
        if (knownNewer && !checking && updError == null) scroll.post(() -> { if (section == ABOUT && !isFinishing()) checkUpdates(); });
        if (!own) {
            LinearLayout c = kit.card(28, 30, null);
            c.addView(kit.title("Yosemite Arcade " + BuildInfo.VERSION, 26));
            LinearLayout.LayoutParams l2 = LibraryUi.wrap();
            l2.topMargin = kit.px(6);
            c.addView(kit.sub("Updates come from the app store on this " + (DeviceCheckActivity.isFireTv(this) ? "Fire TV" : "device") + ".", 18), l2);
            kit.add(col, c, false);
        } else if (upd != null && upd.newer || knownNewer) {
            String latest = upd != null ? upd.latest : found;
            LinearLayout c = kit.card(28, 30, null);
            c.setBackground(kit.striped(Look.GREEN, 6, 24));
            c.setPadding(kit.px(36), kit.px(28), kit.px(30), kit.px(28));
            boolean n = Look.narrow(this); // upright: the button (or code) under the notes
            c.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            c.setGravity(n ? Gravity.START : Gravity.CENTER_VERTICAL);
            LinearLayout left = kit.vcol();
            TextView eye = ui.eyebrow("Update ready · " + latest);
            eye.setTextColor(Look.GREEN);
            left.addView(eye);
            String[] notes = splitNotes(upd != null ? upd.notes : null);
            TextView t = ui.text(notes[0].isEmpty() ? "Yosemite Arcade " + latest + " is ready" : notes[0], 26, Look.TEXT, 700);
            Look.lineHeight(t, 1.25f);
            LinearLayout.LayoutParams l1 = LibraryUi.wrap();
            l1.topMargin = kit.px(6);
            left.addView(t, l1);
            // (the release doesn't say the download's size, so the board's "9 MB · about 20 seconds" is left out)
            String plain = upd != null ? "You have " + BuildInfo.VERSION + (Device.tv(this) ? " · the TV asks once to allow it" : " · " + Device.here(this) + " asks once to allow it")
                    : updError != null ? updError : "You have " + BuildInfo.VERSION + " · getting the download…";
            updStatusView = kit.sub(updStatus.isEmpty() ? plain : updStatus, 18);
            LinearLayout.LayoutParams l2 = LibraryUi.wrap();
            l2.topMargin = kit.px(6);
            left.addView(updStatusView, l2);
            if (!notes[1].isEmpty()) {
                TextView more = ui.text(notes[1], 17, Look.MUTED, 400);
                Look.lineHeight(more, 1.45f);
                more.setMaxLines(8);
                more.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams l3 = LibraryUi.wrap();
                l3.topMargin = kit.px(12);
                left.addView(more, l3);
            }
            c.addView(left, n ? LibraryUi.wrap() : SettingsKit.weight());
            if (upd == null) {
                // known from the daily check: this screen asks GitHub for the notes and the download by itself
                installButton = null;
                if (updError != null) {
                    TextView again = key("install", ui.button(LibraryUi.PRIMARY, "Try again", null, this::checkUpdates));
                    LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) again.getLayoutParams();
                    under(bl, n);
                    c.addView(again, bl);
                    startKey = "install";
                }
            } else if (upd.apkUrl != null) {
                final Updates.Result r = upd;
                installButton = key("install", ui.button(LibraryUi.PRIMARY, downloading ? "Downloading…" : readyApk != null && upd.latest.equals(readyFor)
                        ? "Install " + upd.latest : "Download and install", null, () -> install(r)));
                installButton.setEnabled(!downloading);
                LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) installButton.getLayoutParams();
                under(bl, n);
                c.addView(installButton, bl);
                startKey = "install";
            } else {
                String url = upd.pageUrl;
                ImageView qr = new ImageView(this);
                qr.setImageBitmap(Ui.qr(url, kit.px(200)));
                LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(kit.px(200), kit.px(200));
                if (n) ql.topMargin = kit.px(16);
                else ql.leftMargin = kit.px(28);
                c.addView(qr, ql);
                if (updStatus.isEmpty()) updStatusView.setText("Scan to download it, or open " + url + " in the Downloader app.");
            }
            kit.add(col, c, false);
        } else {
            LinearLayout c = kit.card(28, 30, null);
            long last = store.lastUpdateCheck();
            // "newest" only from a check that worked (this one, or an earlier one that found nothing newer)
            boolean failed = updError != null;
            boolean newest = !failed && (upd != null ? !upd.newer : last > 0 && found.isEmpty());
            c.addView(kit.title(failed ? "Couldn't check for updates" : newest ? "You have the newest version" : "Yosemite Arcade " + BuildInfo.VERSION, 26));
            String sub = !updStatus.isEmpty() ? updStatus : failed ? updError
                    : newest ? "Yosemite Arcade " + BuildInfo.VERSION + (last > 0 ? " · checked " + SettingsKit.time(this, last) : "")
                    : "Not checked yet: Check for updates asks GitHub for a newer version";
            updStatusView = kit.sub(sub, 18);
            LinearLayout.LayoutParams l2 = LibraryUi.wrap();
            l2.topMargin = kit.px(6);
            c.addView(updStatusView, l2);
            kit.add(col, c, false);
        }

        long last = store.lastUpdateCheck();
        String wv = webViewVersion();
        String tv = Build.MODEL + " · " + (Build.SUPPORTED_64_BIT_ABIS.length > 0 ? "64-bit" : "32-bit") + (wv.isEmpty() ? "" : " · Chrome " + wv);
        int errors = DebugLog.errorCount(this);
        View check = !own ? null : key("check", kit.link("Check for updates", last > 0 ? "Last checked " + SettingsKit.time(this, last) : "Not checked yet",
                null, 84, this::checkUpdates));
        if (startKey == null) startKey = own ? "check" : "thistv";
        View thisTv = key("thistv", kit.link(Device.hereCap(this), tv, null, 84, () -> startActivity(new Intent(this, DeviceCheckActivity.class))));
        View errorsLink = key("errors", kit.link("Recent errors & events", errors == 0 ? "No errors" : errors + (errors == 1 ? " error" : " errors"), null, 84,
                () -> startActivity(new Intent(this, DebugActivity.class))));
        View debug = key("debug", kit.tog("Debug mode", "Logs presses and page changes", store.debug(), 84, on -> {
            store.setDebug(on);
            DebugLog.shareCopy(this, on); // the adb-readable copy of the event log follows Debug mode
            renderBody("debug", false);
        }));
        kit.add(col, own ? kit.grid(16, 2, check, thisTv, errorsLink, debug) : kit.grid(16, 2, thisTv, errorsLink, debug), true);

        if (store.debug()) {
            boolean fire = DeviceCheckActivity.isFireTv(this);
            LinearLayout help = kit.card(24, 30, null);
            help.addView(kit.title("Debug mode is on", 22));
            TextView ht = kit.sub("Records every press and page change in Recent errors & events, and lets a computer on your network "
                    + "inspect RomM running on " + Device.here(this) + ". Slows things a little: turn it off when you're done.\n"
                    + (!Device.tv(this)
                    ? "1. On the " + Device.kind(this) + ": Settings › About " + Device.kind(this) + ", tap Build number 7 times; then "
                    + "Settings › System › Developer options › Wireless debugging: On (or USB debugging).\n"
                    + "2. On the computer: adb pair / adb connect with the address shown there, and allow it on the " + Device.kind(this) + ".\n"
                    : fire
                    ? "1. On the Fire TV: Settings › My Fire TV › About, press OK on the device name 7 times; then "
                    + "Settings › My Fire TV › Developer options › ADB debugging: On.\n"
                    + "2. On the computer: adb connect <Fire TV address>:5555 (Settings › My Fire TV › About › Network "
                    + "shows the address), and allow it on the TV.\n"
                    : "1. On the TV: Settings › System › About, press OK on \"Android TV OS build\" 7 times; then "
                    + "Settings › System › Developer options › Wireless debugging: On (or USB debugging).\n"
                    + "2. On the computer: adb pair / adb connect with the address shown there, and allow it on the TV.\n")
                    + "3. Open chrome://inspect in Chrome: Yosemite Arcade's page appears under the " + Device.kind(this) + ".\n"
                    + "Controller buttons sent from the computer (adb shell input gamepad keyevent) count as a controller's.", 18);
            LinearLayout.LayoutParams hl = LibraryUi.wrap();
            hl.topMargin = kit.px(8);
            help.addView(ht, hl);
            kit.add(col, help, false);
        }

        // picture cache: how full, a size choice, Clear
        LinearLayout cache = kit.card(28, 30, null);
        LinearLayout top = kit.hrow();
        LinearLayout ct = kit.titled("Picture cache", 24, "Box art and screenshots kept on " + (Device.tv(this) ? "the TV" : Device.here(this)) + ", shared by your home and away addresses", 18, 4);
        cacheSub = (TextView) ct.getChildAt(1);
        top.addView(ct, SettingsKit.weight());
        TextView clear = key("clear", ui.button(LibraryUi.SECONDARY, "Clear", null, LibraryUi.S_56, this::clearCache));
        LinearLayout.LayoutParams cbl = (LinearLayout.LayoutParams) clear.getLayoutParams();
        cbl.rightMargin = -kit.in;
        top.addView(clear, cbl);
        cache.addView(top);
        cacheBar = kit.bar(0, 12, Look.RAISED, Look.ACCENT, 0);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.px(12));
        bl.topMargin = kit.px(18);
        cache.addView(cacheBar, bl);
        LinearLayout sizeRow = kit.hrow();
        boolean narrow = Look.narrow(this); // upright: the sizes under "Keep up to"
        if (narrow) {
            sizeRow.setOrientation(LinearLayout.VERTICAL);
            sizeRow.setGravity(Gravity.START);
        }
        sizeRow.addView(ui.text("Keep up to", 19, Look.MUTED, 400));
        LinearLayout sizes = ui.seg(Store.PICTURE_CACHE_NAMES, Store.indexOf(Store.PICTURE_CACHE, store.pictureCacheMb(), 3), i -> {
            store.setPictureCacheMb(Store.PICTURE_CACHE[i]);
            ImageCache.shared(this);
            CoreCache.shared(this); // Off keeps no emulator files either
            showCacheUse();
        });
        keySeg("cache", sizes);
        LinearLayout.LayoutParams szl = LibraryUi.wrap();
        if (narrow) { szl.leftMargin = -kit.in; szl.topMargin = kit.px(10) - kit.in; }
        else szl.leftMargin = kit.px(16);
        sizeRow.addView(sizes, szl);
        LinearLayout.LayoutParams srl = LibraryUi.wrap();
        srl.topMargin = kit.px(16);
        cache.addView(sizeRow, srl);
        kit.add(col, cache, false);
        showCacheUse();

        SettingsKit.ServerStatus st = SettingsKit.status(active);
        String romm = st != null && !st.version.isEmpty() ? " · RomM " + st.version + " on your server" : "";
        TextView foot = ui.text("Yosemite Arcade " + BuildInfo.VERSION + " · unofficial community player for RomM" + romm
                + " · Reset lives under Server & sign-in.", 17, Look.DIM, 400);
        Look.lineHeight(foot, 1.5f);
        kit.add(col, foot, false);
    }

    /** First line of the release notes as the title, the rest under it. */
    private static String[] splitNotes(String notes) {
        if (notes == null) return new String[]{"", ""};
        String[] lines = notes.trim().split("\n");
        String first = "";
        StringBuilder rest = new StringBuilder();
        for (String l : lines) {
            String t = l.trim().replaceFirst("^[#*\\-•\\s]+", "");
            if (t.isEmpty()) continue;
            if (first.isEmpty()) { first = t; continue; }
            if (rest.length() > 0) rest.append('\n');
            rest.append(t);
        }
        return new String[]{first, rest.toString()};
    }

    private String webViewVersion() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                android.content.pm.PackageInfo p = android.webkit.WebView.getCurrentWebViewPackage();
                if (p != null && p.versionName != null) return p.versionName.split("\\.")[0];
            }
        } catch (Exception ignored) { }
        return "";
    }

    private void showCacheUse() {
        if (cacheSub == null) return;
        final TextView sub = cacheSub;
        final View bar = cacheBar;
        final int maxMb = store.pictureCacheMb();
        SettingsKit.BG.execute(() -> {
            final long mb = ImageCache.shared(this).usedBytes() / (1024 * 1024);
            runOnUiThread(() -> {
                String max = maxMb == 0 ? "off" : Store.PICTURE_CACHE_NAMES[Store.indexOf(Store.PICTURE_CACHE, maxMb, 3)];
                sub.setText("Box art and screenshots kept on " + (Device.tv(this) ? "the TV" : Device.here(this)) + " · " + mb + " MB of " + max);
                SettingsKit.setBar(bar, maxMb <= 0 ? 0 : mb / (float) maxMb);
            });
        });
    }

    private void clearCache() {
        SettingsKit.BG.execute(() -> {
            final long mb = ImageCache.shared(this).usedBytes() / (1024 * 1024);
            // the emulator cores in-browser games start with (CoreCache) go with it
            final long coreMb = CoreCache.shared(this).usedBytes() / (1024 * 1024);
            String what = mb + " MB of box art and screenshots" + (coreMb > 0 ? ", and " + coreMb
                    + " MB of emulator files for in-browser games" : "") + ". They load again as you browse.";
            runOnUiThread(() -> Dlg.confirm(this, "Clear the picture cache?", what,
                    "Cancel", "Clear", false, () -> SettingsKit.BG.execute(() -> {
                        ImageCache.shared(this).clear();
                        CoreCache.shared(this).clear();
                        runOnUiThread(() -> { Toasts.show(this, "Picture cache cleared", Toasts.OK); showCacheUse(); });
                    })));
        });
    }

    private void setUpdStatus(String s) {
        updStatus = s == null ? "" : s;
        if (updStatusView != null) updStatusView.setText(updStatus);
    }

    private void checkUpdates() {
        if (!Updates.own(this)) return;
        if (section != ABOUT) show(ABOUT, false);
        if (checking) return;
        checking = true;
        setUpdStatus("Checking…");
        new Thread(() -> {
            Updates.Result r = Updates.check();
            if (r.error == null) store.setLastUpdateCheck(System.currentTimeMillis()); // (a check that failed is not a check)
            runOnUiThread(() -> {
                checking = false;
                if (r.error != null) {
                    upd = null;
                    updError = r.error;
                    updStatus = "";
                    if (section == ABOUT) renderBody(focusedKey(), false);
                    return;
                }
                updError = null;
                upd = r;
                if (!r.newer) {
                    store.setUpdateFound("");
                    updStatus = "";
                    if (section == ABOUT) renderBody(focusedKey(), false);
                    Toasts.show(this, "You have the newest version (" + BuildInfo.VERSION + ")", Toasts.OK);
                    return;
                }
                store.setUpdateFound(r.latest);
                updStatus = "";
                if (section == ABOUT) renderBody(r.apkUrl != null ? "install" : focusedKey(), false);
            });
        }, "arcade-updates").start();
    }

    /** Download the release APK and hand it to Android's installer. */
    private java.io.File readyApk;   // downloaded and checked, waiting for the installer
    private String readyFor;

    private void install(Updates.Result r) {
        if (readyApk != null && readyApk.exists() && r.latest.equals(readyFor)) { openInstaller(r, readyApk); return; }
        if (downloading) return; // a rebuilt screen's button, or another Settings screen, is already downloading it
        downloading = true;
        if (installButton != null) { installButton.setEnabled(false); installButton.setText("Downloading…"); }
        setUpdStatus("Downloading " + r.latest + "…");
        new Thread(() -> {
            java.io.File apk;
            String problem;
            try {
                apk = Updates.download(r.apkUrl, new java.io.File(getCacheDir(), "updates"),
                        pct -> runOnUiThread(() -> setUpdStatus("Downloading " + r.latest + "…  " + pct + "%")));
                problem = apk == null ? null : Updates.verify(this, apk, r.sumUrl);
                if (problem != null) apk.delete();
            } finally {
                downloading = false;
            }
            final java.io.File got = apk;
            final String bad = problem;
            runOnUiThread(() -> {
                if (installButton != null) { installButton.setEnabled(true); installButton.setText("Download and install"); }
                if (got == null) { setUpdStatus("The download didn't finish. Try again."); return; }
                if (bad != null) { setUpdStatus(bad); return; }
                readyApk = got; readyFor = r.latest;
                if (installButton != null) installButton.setText("Install " + r.latest);
                openInstaller(r, got);
            });
        }, "arcade-update-dl").start();
    }

    private void openInstaller(Updates.Result r, java.io.File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            // Android asks once per app: let Yosemite Arcade install its own updates, then come back
            setUpdStatus("Checked and ready. Allow Yosemite Arcade to install apps on the next screen, then press Back and choose Install " + r.latest + ".");
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        android.net.Uri.parse("package:" + getPackageName())));
                return;
            } catch (Exception ignored) { /* some TVs have no such screen: the installer asks instead */ }
        }
        setUpdStatus("Checked: genuine Yosemite Arcade " + r.latest + ". Opening the installer…");
        android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); }
        catch (Exception e) { setUpdStatus(Device.hereCap(this) + " couldn't open the installer: " + e.getMessage()); }
    }
}
