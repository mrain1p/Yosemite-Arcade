package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * Settings (boards Settings, SettingsHome, SettingsPlayers, SettingsStreaming, SettingsWebsite, SettingsUpdates): a
 * rail of seven sections on the left, the section on the right. LB / RB switch sections; focus on a rail item shows
 * its section, Right (or OK) goes into it. Changes are saved as they're made; the website view rebuilds itself on
 * return when something it depends on changed (Store.revision).
 * This class is the frame: the rail, keys, focus and rebuilding. Each section is a page of its own (SettingsProfile, SettingsServer,
 * SettingsHome, SettingsPlayers, SettingsStreaming, SettingsWeb, SettingsAbout), built with SettingsKit.
 */
public class SettingsActivity extends TvActivity {

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        Pairing.onPermission(this, code, results);
    }

    static final String EXTRA_SECTION = "section";

    /**
     * Settings opened on Players & controllers: the top bar's controllers button, the game menus, Play together and the
     * party screen. Back leaves (upright too: it was opened on that section).
     */
    static Intent players(android.content.Context c) { return new Intent(c, SettingsActivity.class).putExtra(EXTRA_SECTION, "players"); }
    /** What Back returns to, for the hints bar (the screen that opened Settings); none: "Leave Settings". */
    static final String EXTRA_BACK = "back";

    /** The Back label for Settings opened from a: the library's own screens name themselves. */
    static String backFrom(android.app.Activity a) {
        if (a instanceof LibraryActivity) return "Your library";
        if (a instanceof SearchActivity) return "Search";
        if (a instanceof TogetherActivity) return "Play together";
        return null;
    }

    static final int PROFILE = 0, SERVER = 1, HOME = 2, PLAYERS = 3, STREAMING = 4, WEB = 5, ABOUT = 6;
    /** The sections' names for EXTRA_SECTION, by index. */
    private static final String[] IDS = {"profile", "server", "home", "players", "streaming", "web", "about"};
    private static final String[] NAMES = {"Your profile", "Server & sign-in", "Home & library", "Players & controllers",
            "Streaming & picture", "RomM website", "Updates & about"};
    private static final Icons.Icon[] ICONS = {Icons.I.USER, Icons.I.SERVER, Icons.I.HOME, Icons.I.PAD, Icons.I.STREAM, Icons.I.WEB, Icons.I.INFO};

    /** Settings opened on Your profile: the face at the top right of the library's screens. Back returns there. */
    static Intent profile(android.app.Activity c) {
        return new Intent(c, SettingsActivity.class).putExtra(EXTRA_SECTION, "profile").putExtra(EXTRA_BACK, backFrom(c));
    }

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
    /** The pages by section (PLAYERS is players, with its own life). */
    private final SettingsPage[] pages = new SettingsPage[IDS.length];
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

    /** A section's index by its name in IDS, or -1. */
    static int sectionOf(String s) {
        for (int i = 0; s != null && i < IDS.length; i++) if (IDS[i].equals(s)) return i;
        return -1;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        kit = new SettingsKit(this, this::key);
        ui = kit.ui;
        int s = sectionOf(getIntent().getStringExtra(EXTRA_SECTION));
        section = s >= 0 ? s : SERVER; // (none named: Server & sign-in)
        players = new SettingsPlayers(this);
        pages[PROFILE] = new SettingsProfile(this);
        pages[SERVER] = new SettingsServer(this);
        pages[HOME] = new SettingsHome(this);
        pages[STREAMING] = new SettingsStreaming(this);
        pages[WEB] = new SettingsWeb(this);
        pages[ABOUT] = new SettingsAbout(this);
        openedOnSection = s >= 0;
        listShown = !openedOnSection;
        picked = openedOnSection;
        buildFrame();
        // came here from the library's "Update" chip: show the new version and what's in it right away
        if (section == ABOUT && Updates.newer(store.updateFound())) about().checkUpdates();
    }

    private String signInSeen; // active server + its code sign-in, as last shown
    private int edgesBuilt; // the TV's safe line the frame was built to (Look.edges)

    private SettingsAbout about() { return (SettingsAbout) pages[ABOUT]; }

    @Override
    protected void onResume() {
        super.onResume();
        for (SettingsPage p : pages) if (p != null) p.resumed();
        // signed in or out, or another server, elsewhere: the server card asks again instead of showing old answers
        String now = signInNow();
        if (signInSeen != null && !signInSeen.equals(now)) ServerCheck.forget();
        signInSeen = now;
        // reflect changes made on other screens (server edited, signed in, Play together switches)
        String was = built ? focusedKey() : null;
        boolean noFocus = getCurrentFocus() == null;
        // Screen edges moved a TV's safe line: the frame again (its hints bar, and the page's height above it)
        int edges = Look.edges();
        if (built && edges != edgesBuilt) buildFrame();
        edgesBuilt = edges;
        renderBody(was, !built || noFocus);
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
            if (i == ABOUT && Updates.own(this) && Updates.newer(store.updateFound())) {
                // a newer version waits: a green dot before the chevron, as on the top bar's Settings button
                View dot = new View(this);
                dot.setBackground(Look.oval(Look.GREEN));
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(kit.px(14), kit.px(14));
                dl.leftMargin = kit.px(12);
                item.addView(dot, dl);
            }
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
            if (n) railWhat[i].setTextColor(i == ABOUT && Updates.newer(store.updateFound()) ? Look.GREEN : Look.MUTED);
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
            case PROFILE: { Profiles.Profile me = store.active() == null ? null : Profiles.active(this); return me == null ? "Nobody signed in" : me.name + (me.pin != null ? " · PIN on" : ""); }
            case SERVER: { Store.Server act = store.active(); return act == null ? "No server yet" : act.inSentence().equals("your server") ? "Your server and sign-in" : act.name.trim(); }
            case HOME: return "Rows, covers and colors";
            case PLAYERS: return "Seats, controllers and phones";
            case STREAMING: return store.playWithOthers() ? "Others can join your games" : "Closed: nobody can join your games";
            case WEB: return "How the website view looks";
            default: {
                return Updates.newer(store.updateFound()) ? "Update ready: " + store.updateFound() + " (you have " + BuildInfo.VERSION + ")" : "Version " + BuildInfo.VERSION;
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
        String ok = section == SERVER || section == PROFILE ? "Open" : section == ABOUT ? "Choose" : section == PLAYERS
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
        root.addView(hints, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.px(Look.HINTS_H), Gravity.BOTTOM));
    }

    /** Shows another section; focusIt: focus its first item (else focus stays where it is, e.g. on the rail). */
    void show(int s, boolean focusIt) {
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
        startKey = section == PLAYERS ? players.build(col) : pages[section].build(col);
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

    private static String intro(int s) {
        switch (s) {
            case PROFILE: return "Who you are here, who else plays, and where your account is signed in.";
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
                if (k != KeyEvent.KEYCODE_DPAD_LEFT) { // up / down go by rows of the column you are in
                    View own = SettingsKit.ownColumn(f, dir);
                    if (own != null && own != next) { own.requestFocus(dir); return true; }
                }
                boolean toRail = next == null || SettingsKit.inside(next, rail);
                if (k == KeyEvent.KEYCODE_DPAD_LEFT && toRail) { railItems[section].requestFocus(); return true; }
                if (k != KeyEvent.KEYCODE_DPAD_LEFT && next != null && SettingsKit.inside(next, rail)) return true; // up / down stay in the section
            }
        }
        return super.keys(e);
    }

    // ---- what the pages ask of the frame -------------------------------------------------------------------

    /** Checks the server in use in the background (ServerCheck); its pages are drawn again when the answer lands. */
    void checkServer(Store.Server active) {
        ServerCheck.refresh(this, active, () -> { if (section == PROFILE || section == SERVER || section == STREAMING || section == ABOUT) renderBody(focusedKey(), false); });
    }

    /** The server or its sign-in was changed here: a return to the screen doesn't count it as changed elsewhere. */
    void signInShown() { signInSeen = signInNow(); }

    private String signInNow() {
        Store.Server act = store.active();
        return act == null ? "" : act.id + "|" + store.token(act.id);
    }

    /** The whole frame again (a new accent colour on the rail, eyebrow and buttons), focus on focusKey. */
    void rebuild(String focusKey) {
        buildFrame();
        renderBody(focusKey, false);
    }
}
