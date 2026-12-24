package com.yosemite.arcade;

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * First run, step 3: Check (design/first-run-build.md, Piece 3; boards Check and PhoneCheck). What the app found about
 * the server, its streamed games, this device and its network, and on a TV the picture and sound and the controllers:
 * <ul>
 * <li>A TV: six cards in a grid under the heading, Check again and Continue on the heading's right. Nothing on the
 *     cards takes the focus.</li>
 * <li>A phone or tablet: one card of four rows, then "Connect a controller" (Settings, Players &amp; controllers), and
 *     Continue pinned at the foot with Check again under it.</li>
 * </ul>
 * The server's check is the host's (WelcomeActivity, ServerCheck); the streamed consoles are asked here on Work.SOON
 * and kept for the run, so Back from Make it yours shows them again without asking the server (rule 16 for a turn,
 * the same for a step back). Check again asks both again (ServerCheck's 20 s wait passed by the host's recheck).
 * A warning is an amber stripe down the card's left edge, never a red one: nothing here is lost.
 * Back leaves the app with Check still owed (never back over the sign-in, rule 12).
 */
final class WelcomeCheck implements WelcomePage {

    private static final int CHECKING = 0, OK = 1, WARN = 2, QUIET = 3;
    /** The amber "!" of a warning row upright (board PhoneCheck). */
    private static final Icons.Icon NOTE = new Icons.Icon("M12 7v6M12 17h.01", null, 3, false, false);

    /** The streamed consoles found for a server in this run (null slugs: not known, the server didn't answer). */
    private static final class Streams {
        final String serverId;
        final List<String> names; // (by name, the best known first; a console with no short name is only counted)
        final int count;
        final boolean elsewhere; // they stream, but not at the address this device would use (Library.streamsElsewhere)
        Streams(String serverId, List<String> names, int count, boolean elsewhere) { this.serverId = serverId; this.names = names; this.count = count; this.elsewhere = elsewhere; }
    }
    private static volatile Streams kept;

    private WelcomeActivity a;
    private LibraryUi ui;
    private boolean tv, left;
    private int asked;

    private FrameLayout page;
    private ScrollView scroll;
    private LinearLayout col, list, link;
    private View buttons;
    private TextView eyebrow, h1, lede, go, again;
    private Item server, streams, device, network, picture, pads;
    private final List<Item> items = new ArrayList<>();
    private android.hardware.input.InputManager im;
    private android.hardware.input.InputManager.InputDeviceListener padsChanged;

    // ---- building -----------------------------------------------------------------------------------------------------

    @Override
    public View build(WelcomeActivity a) {
        this.a = a;
        ui = a.ui;
        tv = Device.tv(a);
        items.clear();
        page = new FrameLayout(a);
        page.setClipChildren(false);
        col = a.column();
        col.addView(a.steps.bar(SetupSteps.CHECK, a.serverName, a.person));
        eyebrow = ui.eyebrow(greeting());
        h1 = ui.text(Device.hereCap(a) + " is ready to play", 64, Look.TEXT, 700);
        Look.lineHeight(h1, 1.05f);
        go = ui.button(LibraryUi.PRIMARY, "Continue", null, LibraryUi.S_76, () -> a.step(FirstRun.YOURS));
        again = ui.button(LibraryUi.TERTIARY, "Check again", null, LibraryUi.S_76, this::again);
        a.primary(go);
        if (tv) buildTv(go, again);
        else buildHand(go, again);
        fillAll();
        Streams s = kept;
        if (s != null && a.server != null && a.server.id.equals(s.serverId)) showStreams(); // (back from Make it yours)
        else loadStreams();
        return page;
    }

    /** A TV (board Check): the heading with its two buttons on the right, six cards under it, the footer bottom right. */
    private void buildTv(TextView go, TextView again) {
        // heading row: top 178, items on the bottom line, gap 40
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.BOTTOM);
        row.setClipChildren(false);
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(eyebrow);
        words.addView(h1, ToolsUi.top(ui.px(12)));
        lede = ui.text("", 23, Look.MUTED, 400);
        Look.lineHeight(lede, 1.45f);
        words.addView(lede, ToolsUi.top(ui.px(14)));
        row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        int in = ui.inset();
        // Check again: text only, 68 high, 22 bold; Continue: 76 high, 26 bold, 48 at the sides
        again.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(22));
        again.setTypeface(Look.font(700));
        again.setPadding(ui.px(30) + in, 0, ui.px(30) + in, 0);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(68) + 2 * in);
        al.leftMargin = ui.px(40) - in;
        al.bottomMargin = ui.px(4); // (centred on Continue's line)
        row.addView(again, al);
        go.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(26));
        go.setPadding(ui.px(48) + in, 0, ui.px(48) + in, 0);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(76) + 2 * in);
        gl.leftMargin = ui.px(16) - 2 * in;
        row.addView(go, gl);
        // the header is 56 high at the top of the safe area (54): the heading starts at 178
        col.addView(row, ToolsUi.top(ui.px(178 - Look.SAFE_Y - 56)));

        // the cards: 3 columns, gap 22, top 420
        server = new Item(Icons.I.SERVER, "Server");
        streams = new Item(Icons.I.STREAM, "Streamed games");
        device = new Item(Icons.here(a), Device.hereCap(a));
        network = new Item(Icons.I.WIFI, "Network");
        picture = new Item(Icons.I.PICTURE, "Picture and sound");
        pads = new Item(Icons.I.PAD, "Controllers");
        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.addView(cardRow(server, streams, device));
        grid.addView(cardRow(network, picture, pads), ToolsUi.top(ui.px(22)));
        col.addView(grid, ToolsUi.top(ui.px(95)));
        page.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // (the footer, "All of this is in Settings", is on the hints line: hintsNote)

        // controllers switched on and off while the page shows (never the remote: Seats.controllersOn)
        im = (android.hardware.input.InputManager) a.getSystemService(android.content.Context.INPUT_SERVICE);
        padsChanged = new android.hardware.input.InputManager.InputDeviceListener() {
            @Override public void onInputDeviceAdded(int id) { padsNow(); }
            @Override public void onInputDeviceRemoved(int id) { padsNow(); }
            @Override public void onInputDeviceChanged(int id) { padsNow(); }
        };
        if (im != null) im.registerInputDeviceListener(padsChanged, new android.os.Handler(android.os.Looper.getMainLooper()));
    }

    private LinearLayout cardRow(Item x, Item y, Item z) {
        LinearLayout r = new LinearLayout(a);
        Item[] three = {x, y, z};
        for (int i = 0; i < 3; i++) {
            // children as tall as the row (LinearLayout evens them out): a row's cards share one height
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) l.leftMargin = ui.px(22);
            r.addView(three[i].box, l);
        }
        return r;
    }

    /**
     * A phone or tablet (board PhoneCheck): the four rows in one card, "Connect a controller", Continue pinned at the
     * foot with Check again under it. The page scrolls above the buttons.
     */
    private void buildHand(TextView go, TextView again) {
        col.addView(eyebrow);
        col.addView(h1, ToolsUi.top(ui.px(12)));
        server = new Item(Icons.I.SERVER, null);
        streams = new Item(Icons.I.STREAM, null);
        device = new Item(Icons.here(a), null);
        network = new Item(Icons.I.WIFI, null);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setBackground(ui.round(Look.CARD, 40));
        list.setClipToOutline(true);
        Item[] rows = {server, streams, device, network};
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) {
                View line = new View(a);
                line.setBackgroundColor(Look.HBAR_LINE);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.px(1)));
                ll.leftMargin = ll.rightMargin = ui.px(36);
                list.addView(line, ll);
            }
            list.addView(rows[i].box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        col.addView(list, ToolsUi.top(ui.px(40)));

        // Connect a controller: optional, the touch controls are a player already
        link = new LinearLayout(a);
        link.setGravity(Gravity.CENTER_VERTICAL);
        int in = ui.inset();
        link.setPadding(ui.px(36) + in, ui.px(32) + in, ui.px(36) + in, ui.px(32) + in);
        link.setBackground(Look.control(a, ui.round(Look.CARD, 40), 40));
        link.addView(ui.iconView(Icons.I.PAD, Look.LAVENDER, 52));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ui.text("Connect a controller", 34, Look.TEXT, 700));
        TextView optional = ui.text("Optional: the touch controls are ready", 30, Look.MUTED, 400);
        Look.lineHeight(optional, 1.35f);
        words.addView(optional, ToolsUi.top(ui.px(4)));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = wl.rightMargin = ui.px(28);
        link.addView(words, wl);
        link.addView(ui.iconView(Icons.I.CHEV, Look.MUTED, 40));
        ui.clickable(link, () -> a.startActivity(SettingsActivity.players(a)));
        LinearLayout.LayoutParams kl = ToolsUi.top(ui.px(28) - in);
        kl.leftMargin = kl.rightMargin = -in;
        col.addView(link, kl);

        scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        scroll.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buttons = SetupSteps.pinned(a, ui, go, again);
        page.addView(buttons);
        // the list scrolls clear of the pinned buttons, whatever their form
        buttons.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int room = Math.max(0, page.getHeight() - t) + ui.px(24);
            if (scroll.getPaddingBottom() != room) scroll.post(() -> scroll.setPadding(0, 0, 0, room));
        });
        place();
    }

    /** In the hand: the places that differ upright and sideways (rule 16: the same views, re-arranged). */
    private void place() {
        if (tv || col == null) return;
        boolean n = Look.narrow(a);
        // the sizes under the hand's text floor, for the form it is in now (built sideways, then turned upright)
        size(eyebrow, 18);
        size(go, 24);
        size(again, 21);
        LinearLayout.LayoutParams el = (LinearLayout.LayoutParams) eyebrow.getLayoutParams();
        el.topMargin = ui.px(n ? 56 : 68);
        eyebrow.setLayoutParams(el);
        // sideways a row of text stays readable: the card keeps to a column, not the whole width
        int w = n ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(1100);
        LinearLayout.LayoutParams ll = (LinearLayout.LayoutParams) list.getLayoutParams();
        ll.width = w;
        list.setLayoutParams(ll);
        LinearLayout.LayoutParams kl = (LinearLayout.LayoutParams) link.getLayoutParams();
        kl.width = n ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(1100) + 2 * ui.inset();
        link.setLayoutParams(kl);
    }

    private void size(TextView t, float design) {
        if (t != null) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(Look.text(a, design)));
    }

    // ---- one card (a TV) or one row (in the hand) ------------------------------------------------------------------------

    private final class Item {
        final View box;
        final ImageView icon;
        final FrameLayout mark;
        final TextView value, sub;
        final View stripe;
        FlowRow chips;
        final Icons.Icon glyph;
        final String title; // a TV card's header; null for a row (its value is the title)
        int state = CHECKING;

        Item(Icons.Icon glyph, String title) {
            this.glyph = glyph;
            this.title = title;
            if (tv) {
                LinearLayout card = new LinearLayout(a);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(ui.px(30), ui.px(28), ui.px(30), ui.px(28));
                card.setMinimumHeight(ui.px(200));
                LinearLayout head = new LinearLayout(a);
                head.setGravity(Gravity.CENTER_VERTICAL);
                icon = ui.iconView(glyph, Look.LAVENDER, 22);
                head.addView(icon);
                TextView t = ui.text(title, 17, Look.MUTED, 700);
                Look.caps(t, .12f);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                tl.leftMargin = ui.px(12);
                head.addView(t, tl);
                mark = new FrameLayout(a);
                head.addView(mark, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(30)));
                card.addView(head);
                value = ui.text("", 34, Look.TEXT, 700);
                value.setMaxLines(2);
                value.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(value, ToolsUi.top(ui.px(18)));
                sub = ui.text("", 19, Look.MUTED, 400);
                Look.lineHeight(sub, 1.4f);
                card.addView(sub, ToolsUi.top(ui.px(8)));
                stripe = null;
                box = card;
            } else {
                FrameLayout row = new FrameLayout(a);
                stripe = new View(a);
                stripe.setBackgroundColor(Look.AMBER);
                stripe.setVisibility(View.GONE);
                row.addView(stripe, new FrameLayout.LayoutParams(ui.px(6), ViewGroup.LayoutParams.MATCH_PARENT));
                LinearLayout in = new LinearLayout(a);
                in.setGravity(Gravity.CENTER_VERTICAL);
                in.setPadding(ui.px(36), ui.px(32), ui.px(36), ui.px(32));
                icon = null;
                mark = new FrameLayout(a);
                in.addView(mark, new LinearLayout.LayoutParams(ui.px(60), ui.px(60)));
                LinearLayout words = new LinearLayout(a);
                words.setOrientation(LinearLayout.VERTICAL);
                value = ui.text("", 34, Look.TEXT, 700);
                value.setMaxLines(2);
                value.setEllipsize(TextUtils.TruncateAt.END);
                words.addView(value);
                sub = ui.text("", 30, Look.MUTED, 400);
                Look.lineHeight(sub, 1.35f);
                words.addView(sub, ToolsUi.top(ui.px(4)));
                LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                wl.leftMargin = ui.px(28);
                in.addView(words, wl);
                row.addView(in, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                box = row;
            }
            items.add(this);
        }

        /** The chips of the streamed consoles (a TV's Streamed games card), under the value in place of the line. */
        void chips(List<String> names, int count) {
            if (chips == null) {
                chips = new FlowRow(a, ui.px(8), ui.px(8));
                ((LinearLayout) box).addView(chips, ToolsUi.top(ui.px(12)));
            }
            chips.removeAllViews();
            int shown = Math.min(3, names.size());
            for (int i = 0; i < shown; i++) chips.addView(chip(names.get(i), Look.TEXT));
            if (count > shown) chips.addView(chip("+ " + (count - shown), Look.MUTED));
            chips.setVisibility(View.VISIBLE);
            sub.setVisibility(View.GONE);
        }

        private TextView chip(String s, int color) {
            TextView c = ui.text(s, 17, color, 400);
            c.setSingleLine(true);
            c.setPadding(ui.px(12), ui.px(5), ui.px(12), ui.px(5));
            c.setBackground(ui.round(Look.RAISED, 14));
            return c;
        }

        void set(int state, String v, String line) {
            this.state = state;
            value.setText(v);
            value.setTextColor(state == QUIET || (tv && state == CHECKING && this == streams) ? Look.MUTED
                    : tv && state == WARN ? Look.AMBER : Look.TEXT); // (a TV card's warning value in amber, as on the board)
            sub.setText(line == null ? "" : line);
            sub.setVisibility(line == null || line.isEmpty() ? View.GONE : View.VISIBLE);
            if (chips != null) chips.setVisibility(View.GONE);
            mark.removeAllViews();
            if (tv) {
                // a warning is the amber stripe down the left edge (the design system), and "Could be better"
                box.setBackground(state == WARN ? StreamScreens.stripeCard(a, Look.CARD, 22) : ui.round(Look.CARD, 22));
                icon.setImageDrawable(Icons.draw(glyph, state == WARN ? Look.AMBER : Look.LAVENDER));
                if (state == OK) {
                    FrameLayout c = new FrameLayout(a);
                    c.setBackground(Look.oval(0x293DDC97)); // green at .16
                    c.addView(ui.iconView(Icons.I.CHECK, Look.GREEN, 16), new FrameLayout.LayoutParams(ui.px(16), ui.px(16), Gravity.CENTER));
                    mark.addView(c, new FrameLayout.LayoutParams(ui.px(30), ui.px(30), Gravity.CENTER_VERTICAL));
                } else if (state == WARN || state == CHECKING) {
                    TextView w = ui.text(state == WARN ? "Could be better" : "Checking…", 17, state == WARN ? Look.AMBER : Look.MUTED, state == WARN ? 700 : 400);
                    w.setSingleLine(true);
                    mark.addView(w, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
                }
            } else {
                stripe.setVisibility(state == WARN ? View.VISIBLE : View.GONE);
                int fill = state == OK ? 0x293DDC97 : state == WARN ? 0x2EFFB86B : Look.RAISED; // green .16, amber .18
                mark.setBackground(Look.oval(fill));
                if (state == OK || state == WARN) {
                    mark.addView(ui.iconView(state == OK ? Icons.I.CHECK : NOTE, state == OK ? Look.GREEN : Look.AMBER, 32),
                            new FrameLayout.LayoutParams(ui.px(32), ui.px(32), Gravity.CENTER));
                }
            }
        }
    }

    // ---- what the cards say ----------------------------------------------------------------------------------------------

    /** Every card from what is known now (no request: the server's check is the host's, the consoles are kept). */
    private void fillAll() {
        fillServer();
        fillDevice();
        fillNetwork();
        if (tv) {
            fillPicture();
            fillPads();
        }
        words();
    }

    private String greeting() { return a.person != null ? "Hi, " + a.person : "Check"; }

    /** The server's own check: the newest one (Check again forgot the last), else what the host was told. */
    private ServerCheck.Status status() {
        ServerCheck.Status st = a.server == null ? null : ServerCheck.status(a.server);
        return st != null ? st : a.status;
    }

    /** RomM didn't answer on either address (once the check has ended). */
    private boolean unreached() {
        ServerCheck.Status st = status();
        return st != null && !st.running && st.homeMs < 0 && st.awayMs < 0;
    }

    /** Streamed games said "not at this address" for this server: nothing here may call the device ready to play. */
    private boolean elsewhere() {
        Streams s = kept;
        return s != null && s.elsewhere && a.server != null && a.server.id.equals(s.serverId);
    }

    private void fillServer() {
        ServerCheck.Status st = status();
        String title = a.serverName;
        if (st == null || st.running) server.set(CHECKING, title, tv ? null : "Checking…"); // (a TV card says it on its right)
        else if (unreached()) server.set(WARN, title, Reach.message(a));
        else {
            String ver = Romm.shortVersion(st.version);
            String where = st.homeMs >= 0 ? "At home · " + st.homeMs + " ms" : "Over the internet · " + st.awayMs + " ms";
            server.set(OK, title, where + (ver.isEmpty() ? "" : " · RomM " + ver));
        }
    }

    private void fillDevice() {
        boolean nothing = Library.streamsNothing();
        boolean notHere = elsewhere(); // (the device is fine; what it can play from this address is less)
        String line = !Library.worksOnThisTv("n64") ? (notHere ? Device.hereCap(a) + " runs 32-bit apps only: the bigger consoles can't run in its "
                        + "browser. They have to stream, and can't at this address yet." : DeviceCheckActivity.only32Bit(a))
                : nothing ? "Plays smaller consoles here"
                : notHere ? "Plays smaller consoles here · the rest can't stream yet" : "Plays smaller consoles here · streams the rest";
        device.set(OK, tv ? (notHere ? "Ready for smaller consoles" : "Ready to play") : Device.hereCap(a), line);
    }

    private void fillNetwork() {
        ConnectionTestActivity.Net net = ConnectionTestActivity.network(a);
        NetState now = NetState.now(a);
        if (!now.connected && !now.failed) network.set(WARN, net.label, net.advice);
        else if (now.wired) network.set(OK, net.label, "Wired");
        else if (now.wifi && now.wifiKnown && now.slowWifi()) network.set(WARN, net.label, SetupTips.slowWifi(a));
        else if (now.wifi && now.wifiKnown && !NetState.steady(now.rssi)) network.set(WARN, net.label, net.advice);
        else if (now.wifi) {
            String band = now.wifiKnown ? NetState.band(now.mhz) : "";
            network.set(OK, net.label, now.wifiKnown ? (band.isEmpty() ? "Steady Wi-Fi" : "Steady " + band + " Wi-Fi") : "Connected");
        } else if (now.cellular) network.set(WARN, "Mobile data", "Streams work, but use a lot of data. Wi-Fi is smoother.");
        else network.set(OK, net.label, "Connected");
    }

    /** A TV only: the screen, then sound a box re-encodes for surround, then the TV's own Game mode. */
    private void fillPicture() {
        String line;
        int state = OK;
        if (SetupTips.surroundEncoded(a)) {
            state = WARN;
            boolean fire = DeviceCheckActivity.isFireTv(a);
            line = fire ? "Sound may run late on this Fire TV. " + SetupTips.soundFix(true)
                    : "This TV box may make sound late. " + SetupTips.soundFix(false);
        } else if (!SetupTips.tvSwitchesGameMode(a)) line = "Turn on your TV's Game mode for the quickest response";
        else line = "Your TV switches to Game mode by itself";
        picture.set(state, DeviceCheckActivity.screenLine(a), line);
    }

    /** A TV only: the controllers switched on now, never the remote (it moves around menus and holds no seat). */
    private void fillPads() {
        Map<String, InputDevice> on = Seats.controllersOn();
        if (on.isEmpty()) {
            pads.set(QUIET, "Only the remote", "The remote moves around menus. Switch on a controller to play, or use a phone as one.");
            return;
        }
        InputDevice first = on.values().iterator().next();
        String name = first == null || first.getName() == null || first.getName().trim().isEmpty() ? "A controller" : first.getName().trim();
        int more = on.size() - 1;
        pads.set(OK, name + (more > 0 ? " and " + more + " more" : ""),
                "Each one is a player. Anyone here can also play with their phone: scan the code on a game's page.");
    }

    private void padsNow() {
        if (left || pads == null || !a.alive()) return;
        fillPads();
        words();
    }

    // ---- the streamed consoles ------------------------------------------------------------------------------------------

    /** Asks the server which consoles stream (Work.SOON: the address may be worked out first), and keeps the answer. */
    private void loadStreams() {
        final Store.Server s = a.server;
        if (s == null) return;
        final int my = ++asked;
        streams.set(CHECKING, tv ? "Asking your server" : "Streamed games", tv ? null : "Checking…");
        Work.SOON.execute(() -> {
            List<String> names = null;
            int count = 0;
            boolean elsewhere = false;
            String base = Library.base(s);
            if (base != null) {
                Set<String> slugs = Library.streamed(base);
                if (Library.streamsKnown()) {
                    names = Consoles.named(slugs); // (the best known first, never a raw slug)
                    count = slugs.size();
                    elsewhere = count > 0 && Library.streamsElsewhere(s, base);
                }
            }
            kept = new Streams(s.id, names, count, elsewhere);
            a.runOnUiThread(() -> {
                if (left || my != asked || !a.alive()) return;
                showStreams();
            });
        });
    }

    private void showStreams() {
        Streams s = kept;
        List<String> names = s == null ? null : s.names;
        if (names == null) {
            streams.set(QUIET, tv ? "Not known yet" : "Streamed games", "Your server didn't answer. Check again once it's back.");
        } else if (s.count == 0) {
            String hint = How.noStreamsHint(Store.Server.inSentence(a.server)).trim();
            streams.set(QUIET, tv ? "Nothing streams" : "Streamed games · nothing streams", hint);
        } else if (s.elsewhere) {
            // the consoles stream, but a game started from this address would end in "The stream isn't at this address"
            streams.set(WARN, tv ? "Not at this address" : "Streamed games · not at this address",
                    "Games stream through " + Store.Server.inSentence(a.server) + "'s proxy, and this address goes straight to RomM. "
                    + "In Settings › Server & sign-in, add an address that goes through the proxy. Not your server? Ask whoever runs it for that address.");
        } else {
            String count = s.count == 1 ? "1 console" : s.count + " consoles";
            if (tv) {
                streams.set(OK, count, null);
                streams.chips(names, s.count);
            } else {
                StringBuilder b = new StringBuilder();
                int shown = Math.min(3, names.size());
                for (int i = 0; i < shown; i++) b.append(i > 0 ? ", " : "").append(names.get(i));
                if (s.count > shown) b.append(shown > 0 ? " + " : "").append(s.count - shown).append(shown > 0 ? "" : " consoles");
                streams.set(OK, "Streamed games · " + count, b.toString());
            }
        }
        fillDevice();
        words();
    }

    // ---- the heading -----------------------------------------------------------------------------------------------------

    /** The greeting, the headline (the server's trouble first) and on a TV the lede that counts the cards. */
    private void words() {
        eyebrow.setText(greeting());
        int warn = 0, good = 0;
        boolean checking = false;
        for (Item i : items) {
            if (i.state == WARN) warn++;
            if (i.state == OK) good++; // (a quiet card, "Only the remote" or "Nothing streams", is not judged either way)
            if (i.state == CHECKING) checking = true;
        }
        // never "ready to play" before the cards have answered: OK on Continue would leave on a promise (review 2026-12-24, 23)
        h1.setText(unreached() ? Reach.heading(a) : checking ? "Checking " + Device.here(a)
                : Device.hereCap(a) + (elsewhere() ? " is almost ready" : " is ready to play"));
        if (lede == null) return;
        String what = "your server, its streamed games, " + Device.here(a) + " and your controllers.";
        // counted over the cards that were judged: with a quiet one in the row "5 of 6 look good" sent a first-time
        // player looking for a problem no card shows (review 2026-12-24, 26)
        lede.setText(checking ? "We're checking " + what
                : "We checked " + what + " " + (warn > 0 ? good + " of " + (good + warn) + " look good."
                : good == items.size() ? "All of it looks good." : "Nothing needs fixing."));
    }

    /** Check again: what this device knows at once, the server and its consoles in the background. */
    private void again() {
        if (a.server == null) return;
        a.recheck(null); // the host hears the answer and tells changed()
        fillAll(); // (the server's check just started: Checking…)
        loadStreams();
        words();
    }

    // ---- WelcomePage --------------------------------------------------------------------------------------------------

    @Override
    public void arrange(int form, boolean newForm) {
        if (col != null) a.placeColumn(col);
        place();
        if (buttons != null) SetupSteps.arrangePinned(a, ui, buttons);
    }

    @Override
    public boolean key(KeyEvent e) { return false; }

    /** Leaves the app, Check still owed: never back over a finished sign-in (rule 12). */
    @Override
    public boolean back() { return false; }

    @Override
    public String[] hints() { return new String[]{"OK", "Continue", "Back", "Leave"}; }

    @Override
    public String hintsNote() { return tv ? "All of this is in Settings › Streaming & picture › Connection later" : null; }

    /** The server's check answered, or the person's name came. */
    @Override
    public void changed() {
        if (left || server == null) return;
        fillServer();
        words();
    }

    @Override
    public void gone() {
        left = true;
        if (im != null && padsChanged != null) im.unregisterInputDeviceListener(padsChanged);
        im = null;
        padsChanged = null;
    }
}
