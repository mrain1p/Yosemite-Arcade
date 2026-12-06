package com.yosemite.arcade;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Settings › Players & controllers (board SettingsPlayers, then the logo canvas's "Players page"): the logo's
 * mountain with the four seats on its slope, four seat cards, under them the chosen seat's controller options beside
 * "Add a player" (the phone page's code, pairing), and what every controller can do. OK on an empty seat (or Change seat › an empty one) waits for A on
 * the controller that should take it; whoever had that seat moves to the controller's old one (Store.assignPlayer).
 * The wait is shown in the page, not in a dialog: dialogs take a controller's A for themselves.
 */
final class SettingsPlayers implements InputManager.InputDeviceListener {

    private final SettingsActivity a;
    private final SettingsKit kit;
    private final LibraryUi ui;
    private final Store store;
    private int selected = -1;     // the seat whose options show (0-3)
    private int waitingSlot = -1;  // waiting for A on a controller for this seat
    private boolean listening;

    SettingsPlayers(SettingsActivity a) {
        this.a = a;
        kit = a.kit != null ? a.kit : new SettingsKit(a);
        ui = kit.ui;
        store = new Store(a);
    }

    boolean waiting() { return waitingSlot >= 0; }

    /** The section was left: stop waiting. */
    void leave() { waitingSlot = -1; }

    /** Back while waiting: stop waiting (true), else nothing to do here. */
    boolean cancelWait() {
        if (waitingSlot < 0) return false;
        int s = waitingSlot;
        waitingSlot = -1;
        a.renderBody("seat_" + s, false);
        return true;
    }

    void start() {
        if (listening) return;
        InputManager im = (InputManager) a.getSystemService(Context.INPUT_SERVICE);
        if (im != null) { im.registerInputDeviceListener(this, null); listening = true; }
        Phones.onChange = this::changed; // a phone joins, leaves or changes seat
        Party.seatsChanged = this::changed; // someone joins or leaves the party
    }

    void stop() {
        if (!listening) return;
        InputManager im = (InputManager) a.getSystemService(Context.INPUT_SERVICE);
        if (im != null) im.unregisterInputDeviceListener(this);
        listening = false;
        Phones.onChange = null;
        Party.seatsChanged = null;
        Phones.nextSeat = -1; // a seat picked for "a phone" here holds only while this screen is up
    }

    @Override public void onInputDeviceAdded(int id) { changed(); }
    @Override public void onInputDeviceRemoved(int id) { changed(); }
    @Override public void onInputDeviceChanged(int id) { }

    private void changed() {
        a.runOnUiThread(() -> { if (a.section == SettingsActivity.PLAYERS && !a.isFinishing()) a.renderBody(a.focusedKey(), false); });
    }

    /** A on a phone's pad (between games): takes the seat that waits. True = used (also the press going down). */
    boolean phoneA(int phoneSlot, String name, boolean down) {
        if (waitingSlot < 0 || phoneSlot < 0 || !onSeatCard()) return false;
        if (down) return true;
        int slot = waitingSlot;
        if (slot != phoneSlot && !Phones.move(phoneSlot, slot)) return false;
        // a controller remembered in that seat (switched on or not) waits without one; its options are kept
        Seat[] raw = seats();
        Seat off = offIn(slot);
        if (raw[slot] != null) SettingsKit.freeSeat(a, raw[slot].descriptor);
        waitingSlot = -1;
        selected = slot;
        a.renderBody("seat_" + slot, false);
        Toasts.show(a, (name == null ? "The phone" : name) + " is player " + (slot + 1) + bumped(off, -1), Toasts.OK);
        return true;
    }

    /** While waiting: A on a controller takes the seat, B stops waiting. */
    boolean key(KeyEvent e) {
        if (waitingSlot < 0) return false;
        InputDevice dev = e.getDevice();
        if (!PadBridge.isFromController(dev, e.getSource())) return false;
        int k = e.getKeyCode();
        // A on a button of the waiting panel (Use a phone, Pair, Cancel...) presses that button: only A while a seat
        // card has the focus takes the seat. Before, every A did, so a controller couldn't press anything there.
        if (k == KeyEvent.KEYCODE_BUTTON_A && !onSeatCard()) return false;
        if (k == KeyEvent.KEYCODE_BUTTON_A) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                String name = dev.getName() == null ? "Controller" : dev.getName();
                int slot = waitingSlot;
                Seat off = offIn(slot);
                JSONObject was = store.players().optJSONObject(dev.getDescriptor());
                int oldSeat = was == null ? -1 : was.optInt("slot", -1);
                // a controller without a seat of its own: whoever sits here has no old seat to move to. Store.assignPlayer
                // would forget them (options too), so they keep their entry without a seat instead.
                JSONObject mine = store.players().optJSONObject(dev.getDescriptor());
                if (mine == null || mine.optInt("slot", -1) < 0) {
                    Seat[] now = seats();
                    if (now[slot] != null && !now[slot].descriptor.equals(dev.getDescriptor())) SettingsKit.freeSeat(a, now[slot].descriptor);
                }
                store.assignPlayer(dev.getDescriptor(), slot, name);
                waitingSlot = -1;
                selected = slot;
                a.renderBody("seat_" + slot, false);
                Toasts.show(a, name + " is player " + (slot + 1)
                        + (off != null && !off.descriptor.equals(dev.getDescriptor()) ? bumped(off, oldSeat) : ""), Toasts.OK);
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_BUTTON_B) {
            if (e.getAction() == KeyEvent.ACTION_UP) cancelWait();
            return true;
        }
        return false;
    }

    private View[] cardViews = new View[0];

    /** The focus is on one of the four seat cards. */
    private boolean onSeatCard() {
        View f = a.getCurrentFocus();
        if (f == null) return true; // nothing focused: the wait is all there is
        for (View c : cardViews) if (c == f) return true;
        return false;
    }

    // ---- what is in each seat --------------------------------------------------------------------------------

    private static final class Seat {
        String descriptor, name;
        InputDevice device; // null: not connected now
        int options;
        boolean phone;      // a phone on the app's phone page (name only)
    }

    /**
     * What the seat cards show: controllers that are switched on (one that's off keeps its seat and options out of
     * sight and comes back to its card when it's on again), then phones in the seats left.
     */
    private Seat[] shown() {
        Seat[] out = seats();
        for (int i = 0; i < out.length; i++) if (out[i] != null && out[i].device == null) out[i] = null;
        for (java.util.Map.Entry<Integer, String> e : Phones.players().entrySet()) {
            int slot = e.getKey();
            if (slot < 0 || slot >= out.length || out[slot] != null) continue;
            Seat s = new Seat();
            s.descriptor = "phone:" + slot;
            s.name = e.getValue();
            s.phone = true;
            out[slot] = s;
        }
        return out;
    }

    /** Phones whose seat a switched-on controller holds (they get another seat when a game starts). */
    private static List<String> phonesAside(Seat[] shown) {
        List<String> out = new ArrayList<>();
        for (java.util.Map.Entry<Integer, String> e : Phones.players().entrySet()) {
            int slot = e.getKey();
            if (slot >= 0 && slot < shown.length && shown[slot] != null && !shown[slot].phone) out.add(e.getValue() + " (phone)");
        }
        return out;
    }

    private Seat[] seats() {
        Seat[] out = new Seat[PadBridge.SLOTS];
        JSONObject all = store.players();
        Iterator<String> it = all.keys();
        while (it.hasNext()) {
            String d = it.next();
            JSONObject o = all.optJSONObject(d);
            int slot = o == null ? -1 : o.optInt("slot", -1);
            if (slot < 0 || slot >= out.length) continue;
            Seat s = new Seat();
            s.descriptor = d;
            s.name = o.optString("name", "Controller");
            s.options = store.padOptions(d);
            out[slot] = s;
        }
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice dev = InputDevice.getDevice(id);
            // debug mode: the seat a computer's fake controller took is drawn too, so it can be freed again
            if (dev == null || !(PadBridge.isController(dev) || PadBridge.fakePads && dev.isVirtual())) continue;
            for (Seat s : out) if (s != null && s.descriptor.equals(dev.getDescriptor())) s.device = dev;
        }
        return out;
    }

    /** Connected controllers without a seat: they take the next free one when they're used. */
    private List<String> unseated(Seat[] seats) {
        List<String> out = new ArrayList<>();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice dev = InputDevice.getDevice(id);
            if (dev == null || !PadBridge.isController(dev)) continue;
            // the TV's own helpers (Google TV's phone remote "virtual-remote"): not a controller anyone holds
            if (dev.getName() != null && dev.getName().startsWith("virtual-")) continue;
            boolean seated = false;
            for (Seat s : seats) if (s != null && s.descriptor.equals(dev.getDescriptor())) seated = true;
            if (!seated && !out.contains(dev.getName())) out.add(dev.getName() == null ? "Controller" : dev.getName());
        }
        return out;
    }

    private static int battery(InputDevice dev) {
        if (dev == null || Build.VERSION.SDK_INT < 31) return -1;
        try {
            android.hardware.BatteryState b = dev.getBatteryState();
            if (b == null || !b.isPresent()) return -1;
            float c = b.getCapacity();
            return Float.isNaN(c) || c < 0 ? -1 : Math.round(c * 100);
        } catch (Exception e) {
            return -1;
        }
    }

    // ---- the page --------------------------------------------------------------------------------------------

    /** Builds the section into col; returns the key of the view to focus first. */
    String build(SettingsKit.Col col) {
        Seat[] seats = shown();
        if (selected < 0 || seats[selected] == null) {
            selected = -1;
            for (int i = 0; i < seats.length; i++) if (seats[i] != null) { selected = i; break; }
        }
        View[] cards = new View[seats.length];
        boolean[] taken = new boolean[seats.length];
        int chosenCard = waitingSlot >= 0 ? waitingSlot : selected; // the card of the chosen seat (its place in the row)
        Seats.Seat[] game = inParty(seats);
        if (game == null) {
            for (int i = 0; i < seats.length; i++) {
                cards[i] = a.key("seat_" + i, seats[i] == null ? emptySeat(i, i) : seatCard(i, i, seats[i], false));
                taken[i] = seats[i] != null;
            }
        } else {
            // in a party the cards are the game's seats (as the party screen's chips): this TV's players packed in
            // order, friends after them. Each card of ours still knows which player it is here (its options, its key)
            kit.add(col, partyChip(), true);
            int free = 0;
            for (int i = 0; i < game.length; i++) {
                Seats.Seat g = game[i];
                taken[i] = g != null && !g.spare;
                if (g != null && g.slot >= 0) {
                    cards[i] = a.key("seat_" + g.slot, seatCard(g.slot, i, seats[g.slot], g.spare));
                    if (g.slot == chosenCard) chosenCard = i;
                } else if (g != null) {
                    cards[i] = a.key("seat_p" + i, personCard(i, g));
                } else {
                    while (free < seats.length && seats[free] != null) free++;
                    int slot = Math.min(free++, seats.length - 1);
                    cards[i] = a.key("seat_" + slot, emptySeat(slot, i));
                    if (slot == chosenCard) chosenCard = i;
                }
            }
        }
        cardViews = cards;
        // the logo's mountain with the four seats on its slope, then the seats themselves
        // upright on a phone: the seats two by two across the page, without the mountain (no room beside them)
        boolean narrow = Look.narrow(a);
        LinearLayout top = kit.hrow();
        top.setGravity(Gravity.TOP);
        if (!narrow) {
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(kit.px(CARD_H), kit.px(CARD_H));
            ml.leftMargin = ml.topMargin = kit.in; // beside the cards' visible edges, not their ring room
            ml.rightMargin = kit.px(16) - kit.in;
            top.addView(new SeatMountain(a, taken), ml);
        }
        top.addView(kit.grid(16, 4, 2, cards), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        kit.add(col, top, true);

        List<String> loose = unseated(seats());
        loose.addAll(phonesAside(seats));
        if (!loose.isEmpty()) {
            TextView t = ui.text("Also connected: " + TextUtils.join(", ", loose) + ". "
                    + (loose.size() == 1 ? "It takes" : "They take") + " the next free seat when used, or "
                    + Device.say(a, "OK on a seat to place it.", "tap a seat to place it."), 17, Look.MUTED, 400);
            kit.add(col, t, false, 14);
        }

        firstBtn = secondBtn = pairBtn = null;
        upToFirst = upToSecond = rightEnd = bottomRow = null;
        // the chosen seat at the left, how a new player gets in at the right (always there: the phone code, pairing)
        View left = waitingSlot >= 0 ? waitPanel(waitingSlot, seats[waitingSlot])
                : selected >= 0 && seats[selected].phone ? phoneOptions(selected, seats[selected])
                : selected >= 0 ? options(selected, seats[selected]) : nobody();
        LinearLayout low = kit.hrow();
        low.setGravity(Gravity.TOP);
        if (narrow) { // upright: the chosen seat, then how a new player gets in, under it
            low.setOrientation(LinearLayout.VERTICAL);
            low.addView(left, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            al.topMargin = kit.px(16);
            low.addView(addPanel(), al);
        } else {
            low.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            // both MATCH_PARENT: a row of only such children takes the taller one's height and gives it to both
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(kit.px(372), ViewGroup.LayoutParams.MATCH_PARENT);
            al.leftMargin = kit.px(16);
            low.addView(addPanel(), al);
        }
        kit.add(col, low, false);
        linkFocus(cards, chosenCard);

        if (Device.tv(a)) kit.add(col, legend(), false); // controller buttons on a TV; a phone's are in its game menu
        View forget = a.key("forget", ui.button(LibraryUi.DANGER, "Forget all controllers", null, () ->
                Dlg.confirm(a, "Forget all controllers?", "Every controller loses its seat and its options. They take free seats again when used.",
                        "Cancel", "Forget all", true, () -> {
                            store.forgetPlayers();
                            selected = -1;
                            waitingSlot = -1;
                            Toasts.show(a, "Controllers forgotten", Toasts.OK);
                            a.renderBody("seat_0", false);
                        })));
        kit.add(col, kit.controls(16, forget), true, 6);
        linkSides(cards, forget);
        return "seat_" + (waitingSlot >= 0 ? waitingSlot : Math.max(0, selected));
    }

    // the board's focus rows: seats -> the panel's buttons (at its right end) -> the option rows. Android's own search
    // would go from a seat straight past those buttons to the option row under it, so the steps are named here.
    private View firstBtn, secondBtn;          // the panel header's buttons (Change seat, Test / Cancel)
    private View[] upToFirst, upToSecond;      // option controls whose Up goes to those buttons
    private View pairBtn;                      // "Pair a controller", in the Add a player panel at the right
    private View[] rightEnd, bottomRow;        // the chosen seat's controls at its panel's right edge / in its last row

    /**
     * The two panels side by side: Right from the left panel's edge is "Pair a controller", Down from its last row is
     * "Forget all controllers". Android's own search took the nearest view instead (Right from a button went up to a
     * seat, Down from the last row went across to Pair).
     */
    private void linkSides(View[] cards, View forget) {
        if (pairBtn == null) return;
        int pair = idOf(pairBtn), last = idOf(forget);
        View edge = null, low = null;
        if (rightEnd != null) for (View v : rightEnd) if (v != null) { v.setNextFocusRightId(pair); edge = v; }
        if (bottomRow != null) for (View v : bottomRow) if (v != null) { v.setNextFocusDownId(last); if (low == null) low = v; }
        pairBtn.setNextFocusUpId(idOf(cards[cards.length - 1]));
        pairBtn.setNextFocusDownId(last);
        pairBtn.setNextFocusRightId(pair); // nothing is to its right (the search went up to a seat)
        if (edge != null) pairBtn.setNextFocusLeftId(idOf(edge));
        if (low != null) forget.setNextFocusUpId(idOf(low));
    }

    private static int idOf(View v) {
        if (v.getId() == View.NO_ID) v.setId(View.generateViewId());
        return v.getId();
    }

    private void linkFocus(View[] cards, int seat) {
        if (firstBtn == null) return;
        int first = idOf(firstBtn);
        for (View c : cards) c.setNextFocusDownId(first);
        // back up to the chosen seat; with no seat chosen, to the first (the search alone would pick the rail: the
        // mountain, not a seat, is straight above the panel's left end)
        int back = idOf(cards[seat >= 0 && seat < cards.length ? seat : 0]);
        firstBtn.setNextFocusUpId(back);
        if (secondBtn != null) secondBtn.setNextFocusUpId(back);
        if (upToFirst != null) for (View v : upToFirst) if (v != null) v.setNextFocusUpId(first);
        if (upToSecond != null && secondBtn != null) {
            int second = idOf(secondBtn);
            for (View v : upToSecond) if (v != null) v.setNextFocusUpId(second);
        }
    }

    private static View[] children(LinearLayout seg) {
        View[] out = new View[seg.getChildCount()];
        for (int i = 0; i < out.length; i++) out[i] = seg.getChildAt(i);
        return out;
    }

    private static final int CARD_H = 208; // the seat cards and the mountain beside them

    private Drawable seatFace(int slot, boolean sel) {
        GradientDrawable g = ui.round(Look.CARD, 24);
        if (sel) g.setStroke(kit.px(3), Look.SEATS[slot]);
        else g.setStroke(Math.max(1, kit.px(1)), Look.KEY);
        return g;
    }

    /** A seat card: its number (and how it's doing) at the top, who sits there at the bottom. */
    private LinearLayout seatBase(int slot, boolean sel, View number, View status, String title, String sub, Runnable click) {
        LinearLayout c = kit.vcol();
        c.setBackground(Look.control(a, seatFace(slot, sel), 24));
        Look.noShadow(c);
        c.setPadding(kit.px(26) + kit.in, kit.px(22) + kit.in, kit.px(22) + kit.in, kit.px(22) + kit.in);
        c.setMinimumHeight(kit.px(CARD_H) + 2 * kit.in);
        LinearLayout top = kit.hrow();
        top.addView(number, new LinearLayout.LayoutParams(kit.px(56), kit.px(56)));
        top.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        if (status != null) top.addView(status);
        c.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        c.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        TextView who = ui.text(title, 24, Look.TEXT, 700);
        who.setSingleLine(true);
        who.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(who);
        TextView sv = ui.text(sub, 17, Look.MUTED, 400);
        sv.setSingleLine(true);
        sv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams svl = LibraryUi.wrap();
        svl.topMargin = kit.px(4);
        c.addView(sv, svl);
        ui.clickable(c, click);
        ui.lift(c);
        return c;
    }

    /** The seat's number in a circle: its colour when someone sits there, dashed when it's free. */
    private TextView number(int slot, boolean free) {
        TextView t = ui.text(String.valueOf(slot + 1), 26, free ? Look.MUTED : Look.WHITE, 700);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = Look.oval(free ? 0 : Look.SEATS[slot]);
        if (free) g.setStroke(kit.px(2), Look.FAINT, kit.px(6), kit.px(5));
        t.setBackground(g);
        return t;
    }

    /** The game's seats while a party is on (Seats), else null: the cards then show this TV's own player numbers. */
    private static Seats.Seat[] inParty(Seat[] shown) {
        java.util.List<String> order = Seats.party();
        if (order == null) return null;
        String[] names = new String[shown.length];
        boolean[] phone = new boolean[shown.length];
        for (int i = 0; i < shown.length; i++) if (shown[i] != null) { names[i] = shown[i].name; phone[i] = shown[i].phone; }
        return Seats.arrange(names, phone, order, Hangout.me(), Party.hosting);
    }

    /** "Your party · 2 here · invited people only ›": green (people who are here), opens the party screen. */
    private View partyChip() {
        int n = Party.members.size();
        TextView t = ui.text((Party.hosting ? "Your party" : Party.host + "'s party") + "  ·  " + n + " here  ·  "
                + (Party.open ? "open" : "invited people only") + "  ›", 17, Look.GREEN, 700);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(kit.px(18) + kit.in, 0, kit.px(18) + kit.in, 0);
        t.setBackground(Look.control(a, ui.round(Look.GREEN_BG, 999), 999));
        Look.noShadow(t);
        ui.clickable(t, () -> a.startActivity(Party.screen(a)));
        ui.lift(t);
        t.setContentDescription("Your party");
        LinearLayout row = kit.hrow();
        row.setGravity(Gravity.END);
        row.addView(a.key("party_chip", t), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, kit.px(44) + 2 * kit.in));
        return row;
    }

    /** A seat someone holds who isn't a controller or phone here: a friend in the party, or your own seat on a member's
     *  TV (or a phone's finger controller) before a controller is here. The remote is never a player. */
    private View personCard(final int at, Seats.Seat g) {
        TextView tag = ui.text(g.friend ? "PARTY" : "YOU", 15, Look.LAVENDER, 700);
        Look.caps(tag, .12f);
        tag.setPadding(kit.px(10), kit.px(3), kit.px(10), kit.px(3));
        tag.setBackground(ui.round(Look.tint(Look.LAVENDER), 999));
        TextView face = ui.avatar(g.friend ? g.name : Hangout.me(), Look.SEATS[at], 56, 24, 0);
        LinearLayout c = seatBase(at, false, face, tag, g.friend ? g.name : "You",
                "Player " + (at + 1) + (Device.tv(a) ? (g.friend ? " · on their TV" : " · no controller yet") : g.friend ? " · on their own" : " · " + Device.here(a)), () -> a.startActivity(Party.screen(a)));
        c.setContentDescription("Player " + (at + 1) + ": " + (g.friend ? g.name : "you"));
        return c;
    }

    /** slot: which player here; at: the card's place in the row (the same unless a party is on). */
    private View seatCard(final int slot, int at, Seat s, boolean spare) {
        boolean sel = selected == slot && waitingSlot < 0 || waitingSlot == slot;
        boolean on = s.device != null || s.phone;
        LinearLayout st = kit.hrow();
        if (on) st.addView(kit.dot(Look.GREEN, 9));
        TextView stt = ui.text(on ? "Connected" : "Not connected", 17, on ? Look.GREEN : Look.DIM, 700);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.leftMargin = kit.px(6);
        st.addView(stt, sl);
        int pct = battery(s.device);
        String sub = spare ? (Device.tv(a) ? "Sits out · one player per TV in someone else's game" : "Sits out · one player per device in someone else's game") : s.phone ? "Phone · next game" : !on ? "Keeps its seat"
                : pct >= 0 ? "Controller · battery " + pct + "%" : "Controller";
        LinearLayout c = seatBase(at, sel, number(at, spare), st, s.name, sub, () -> {
            if (waitingSlot >= 0) { waitingSlot = slot; a.renderBody("seat_" + slot, false); return; }
            selected = slot;
            a.renderBody("seat_" + slot, false);
        });
        c.setContentDescription("Player " + (at + 1) + ": " + s.name);
        return c;
    }

    private View emptySeat(final int slot, int at) {
        boolean wait = waitingSlot == slot;
        LinearLayout c = seatBase(at, wait, number(at, true), null,
                wait ? "Press A" : "Add player " + (at + 1), wait ? "On a controller or phone" : "Controller, phone or invite", () -> {
            if (waitingSlot >= 0) { waitingSlot = slot; a.renderBody("seat_" + slot, false); return; }
            addPlayer(slot);
        });
        c.setContentDescription("Add player " + (at + 1));
        return c;
    }

    /** OK on an empty seat: how the new player plays. Only "A controller" waits for A (in the page, see waitPanel). */
    private void addPlayer(final int slot) {
        String[] labels = {"A controller · press A on it", "A phone · scan a code", "Someone on your server · invite them to play", "Pair a new controller"};
        Icons.Icon[] icons = {Icons.I.PAD, Icons.I.PHONE, Icons.I.PEOPLE, Icons.I.PAD};
        Ui.dialog(a, "Add player " + (slot + 1)).setSubtitle("How do they play?")
                .setItems(labels, icons, (d, w) -> {
                    d.dismiss();
                    if (w == 0) {
                        waitingSlot = slot;
                        a.renderBody("seat_" + slot, false);
                    } else if (w == 1) {
                        Phones.nextSeat = slot; // the next phone to join sits here
                        usePhone();
                    } else if (w == 2) {
                        PartyActivity.pickInvite(a); // into the party (the first invite makes it); they take a seat when a game starts
                    } else pairController();
                }).show();
    }

    /** Here in the app where Android allows it (12 and later); else the TV's own Bluetooth settings. */
    private void pairController() {
        Pairing.start(a, () -> {
            try { a.startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); }
            catch (Exception e) { Toasts.show(a, Device.tv(a) ? "Pair it in the TV's own settings: Remotes & accessories" : "Pair it in " + Device.here(a) + "'s Bluetooth settings", Toasts.WARN); }
        });
    }

    /** A controller that's switched off but keeps this seat (not drawn on the cards), or null. */
    private Seat offIn(int slot) {
        Seat s = seats()[slot];
        return s != null && s.device == null ? s : null;
    }

    /** "... · 8BitDo Lite 2 (off) takes a free seat when it's on" for a toast, or "" when nobody was there. */
    private static String bumped(Seat off, int movedTo) {
        if (off == null) return "";
        return " · " + off.name + " (off) " + (movedTo >= 0 ? "moves to player " + (movedTo + 1) : "takes a free seat when it's on");
    }

    private LinearLayout panel() {
        LinearLayout p = kit.vcol();
        GradientDrawable g = ui.round(Look.CARD, 24);
        g.setStroke(Math.max(1, kit.px(1)), Look.KEY);
        p.setBackground(g);
        p.setPadding(kit.px(24), kit.px(20), kit.px(24), kit.px(20));
        return p;
    }

    private TextView smallChip(int slot) {
        TextView t = ui.text("P" + (slot + 1), 17, Look.WHITE, 800);
        t.setGravity(Gravity.CENTER);
        t.setPadding(kit.px(12), 0, kit.px(12), 0);
        t.setBackground(ui.round(Look.SEATS[slot], 12));
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, kit.px(36)));
        return t;
    }

    /** The header row of a panel: seat chip, name + line, then buttons at the right. */
    private LinearLayout head(int slot, String title, String sub, View... buttons) {
        LinearLayout hd = kit.hrow();
        hd.addView(smallChip(slot));
        LinearLayout t = kit.vcol();
        TextView tt = ui.text(title, 24, Look.TEXT, 700);
        if (Look.narrow(a)) tt.setMaxLines(2); // upright: "Press A on a controller or phone for player 2" needs two lines
        else tt.setSingleLine(true);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(tt);
        if (sub != null) {
            TextView st = ui.text(sub, 16, Look.MUTED, 400);
            LinearLayout.LayoutParams sl = LibraryUi.wrap();
            sl.topMargin = kit.px(2);
            t.addView(st, sl);
        }
        LinearLayout.LayoutParams tl = SettingsKit.weight();
        tl.leftMargin = kit.px(14);
        hd.addView(t, tl);
        if (Look.narrow(a)) { // upright: the buttons under the name, wrapping when they need two lines
            LinearLayout both = kit.vcol();
            both.addView(hd, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            ViewGroup act = kit.buttons(12, buttons);
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            al.topMargin = kit.px(14) - kit.in;
            al.leftMargin = -kit.in;
            both.addView(act, al);
            return both;
        }
        LinearLayout act = kit.controls(12, buttons);
        LinearLayout.LayoutParams al = LibraryUi.wrap();
        al.leftMargin = kit.px(16);
        al.rightMargin = -kit.in;
        hd.addView(act, al);
        return hd;
    }

    private View options(final int slot, final Seat s) {
        LinearLayout p = panel();
        // as on the board: waits for A on the controller that should sit here; the panel also frees the seat or moves it
        View move = a.key("move", ui.button(LibraryUi.SECONDARY, "Change seat", null, LibraryUi.S_60S, () -> {
            waitingSlot = slot;
            a.renderBody("cancel", false);
        }));
        View test = a.key("test", ui.button(LibraryUi.PRIMARY, "Test this controller", Icons.I.PAD, LibraryUi.S_60P,
                () -> a.startActivity(new Intent(a, ControllerTestActivity.class))));
        String what = "Player " + (slot + 1) + (s.device == null ? " · not connected, its options are kept" : " · options stay with this controller");
        p.addView(head(slot, s.name, what, move, test));

        final String d = s.descriptor;
        LinearLayout labels = ui.seg(new String[]{"Xbox", "Nintendo"}, (s.options & Store.OPT_SWAP_FACE) != 0 ? 1 : 0, LibraryUi.SEG_COMPACT,
                i -> store.setPadOption(d, Store.OPT_SWAP_FACE, i == 1));
        keySeg("labels", labels);
        LinearLayout left = ui.seg(new String[]{"Normal", "Inverted"}, (s.options & Store.OPT_INVERT_LEFT_Y) != 0 ? 1 : 0, LibraryUi.SEG_COMPACT,
                i -> store.setPadOption(d, Store.OPT_INVERT_LEFT_Y, i == 1));
        keySeg("invl", left);
        LinearLayout right = ui.seg(new String[]{"Normal", "Inverted"}, (s.options & Store.OPT_INVERT_RIGHT_Y) != 0 ? 1 : 0, LibraryUi.SEG_COMPACT,
                i -> store.setPadOption(d, Store.OPT_INVERT_RIGHT_Y, i == 1));
        keySeg("invr", right);

        View rumble = rumble();
        firstBtn = move;
        secondBtn = test;
        upToFirst = null;
        upToSecond = children(labels); // the first row's control sits under "Test this controller"
        rightEnd = new View[]{test, labels.getChildAt(labels.getChildCount() - 1), rumble, left.getChildAt(left.getChildCount() - 1),
                right.getChildAt(right.getChildCount() - 1)};
        bottomRow = children(right);
        LinearLayout rows = kit.vcol();
        View[] each = {kit.orow("Button labels", "Which face buttons are A and B", labels), kit.orow("Rumble", "On all controllers", rumble),
                kit.orow("Left stick", "Up and down", left), kit.orow("Right stick", "Camera up and down", right)};
        for (int i = 0; i < each.length; i++) {
            LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) el.topMargin = kit.px(6);
            rows.addView(each[i], el);
        }
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = kit.px(14) - kit.in;
        p.addView(rows, rl);
        return p;
    }

    private void keySeg(String prefix, LinearLayout seg) {
        for (int i = 0; i < seg.getChildCount(); i++) a.key(prefix + "_" + i, seg.getChildAt(i));
    }

    /** The rumble switch inside its option row: focusable, OK flips it. */
    private View rumble() {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(Look.control(a, ui.round(0, 22), 22));
        Look.noShadow(f);
        int in = kit.in;
        f.setPadding(kit.px(10) + in, kit.px(6) + in, kit.px(10) + in, kit.px(6) + in);
        final LibraryUi.OnOff sw = (LibraryUi.OnOff) ui.onOff("On", "Off", store.rumble());
        f.addView(sw, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, kit.px(34)));
        ui.clickable(f, () -> {
            boolean now = !sw.isOn();
            sw.show(now, true);
            store.setRumble(now);
        });
        ui.lift(f);
        return a.key("rumble", f);
    }

    private void changeSeat(final int from, final Seat s) {
        Seat[] seats = shown();
        CharSequence[] items = new CharSequence[seats.length];
        for (int i = 0; i < seats.length; i++) {
            items[i] = "Player " + (i + 1) + "  ·  " + (i == from ? "now" : seats[i] == null ? "free" : "swaps with " + seats[i].name);
        }
        Ui.dialog(a, "Move " + s.name).setSubtitle("Whoever is in the seat you pick moves to player " + (from + 1) + ".")
                .setSingleChoiceItems(items, from, (dlg, w) -> {
                    dlg.dismiss();
                    if (w == from) return;
                    Seat off = offIn(w);
                    if (Phones.inGame() && (s.phone || seats[w] != null && seats[w].phone)) {
                        // the running game seats the phones: nothing is moved (or freed) now
                        Toasts.show(a, "Phones change seats after the game", Toasts.WARN);
                        return;
                    }
                    if (s.phone) {
                        if (seats[w] != null && !seats[w].phone) SettingsKit.freeSeat(a, seats[w].descriptor);
                        if (off != null) SettingsKit.freeSeat(a, off.descriptor);
                        if (!Phones.move(from, w)) { Toasts.show(a, s.name + " left", Toasts.WARN); a.renderBody("seat_" + from, false); return; }
                    } else if (seats[w] != null && seats[w].phone) {
                        Phones.move(w, from); // the phone takes the controller's old seat
                        store.assignPlayer(s.descriptor, w, s.name);
                    } else store.assignPlayer(s.descriptor, w, s.name);
                    selected = w;
                    a.renderBody("seat_" + w, false);
                    Toasts.show(a, s.name + " is player " + (w + 1) + bumped(off, s.phone ? -1 : from), Toasts.OK);
                }).show();
    }

    private View waitPanel(final int slot, final Seat s) {
        LinearLayout p = panel();
        View cancel = a.key("cancel", ui.button(LibraryUi.SECONDARY, "Cancel", null, LibraryUi.S_60S, this::cancelWait));
        p.addView(head(slot, "Press A on a controller or phone for player " + (slot + 1),
                s == null ? "Turn it on and press A. One that already has a seat moves here, a phone too."
                        : "Whoever presses A takes it. " + s.name + " moves to their old seat, or waits without one.",
                cancel));

        View moveTo = s == null || s.phone ? null : a.key("moveto", ui.button(LibraryUi.SECONDARY, "Move to another seat", null, LibraryUi.S_60S, () -> {
            waitingSlot = -1;
            selected = slot;
            a.renderBody("move", false); // the waiting panel goes now, also when the picker is backed out of
            changeSeat(slot, s);
        }));
        View free = s == null || s.phone ? null : a.key("free", ui.button(LibraryUi.DANGER, "Free this seat", null, LibraryUi.S_60S, () -> {
            SettingsKit.freeSeat(a, s.descriptor);
            waitingSlot = -1;
            selected = -1;
            a.renderBody("seat_" + slot, false);
            Toasts.show(a, "Player " + (slot + 1) + " is free", Toasts.OK);
        }));
        firstBtn = moveTo != null ? moveTo : cancel; // Down from the seats lands here
        upToFirst = null;
        rightEnd = new View[]{cancel, free};
        bottomRow = moveTo != null ? new View[]{moveTo, free} : new View[]{cancel};
        if (moveTo != null) {
            LinearLayout acts = kit.controls(12, moveTo, free);
            LinearLayout.LayoutParams al = LibraryUi.wrap();
            al.topMargin = kit.px(16) - kit.in;
            al.leftMargin = -kit.in;
            p.addView(acts, al);
        }
        return p;
    }

    /** The app's phone page as a big code: a phone joins now and plays in the next game (or this one). */
    void usePhone() {
        String url = Phones.start(a);
        if (url == null) { Toasts.show(a, Device.hereCap(a) + " isn't on a network phones can reach right now", Toasts.WARN); return; }
        android.widget.ImageView q = new android.widget.ImageView(a);
        q.setImageBitmap(Ui.qr(url, 700));
        q.setBackground(Look.round(a, Look.WHITE, 18));
        int p = Look.px(a, 18);
        q.setPadding(p, p, p, p);
        LinearLayout box = new LinearLayout(a);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(q, new LinearLayout.LayoutParams(Look.px(a, 460), Look.px(a, 460)));
        Ui.dialog(a, "Use a phone as a controller")
                .setSubtitle("Scan with the phone's camera. It has to be on the same Wi-Fi as " + Device.here(a) + ". The phone gets a touch pad "
                        + "and keeps its player number from game to game.")
                .setView(box).setPositiveButton("Done", (d, w) -> a.renderBody(a.focusedKey(), false)).show();
    }

    /** A phone's seat: change its seat, show the code again, or drop the phones. */
    private View phoneOptions(final int slot, final Seat s) {
        LinearLayout p = panel();
        View move = a.key("move", ui.button(LibraryUi.SECONDARY, "Change seat", null, LibraryUi.S_60S, () -> changeSeat(slot, s)));
        View code = a.key("test", ui.button(LibraryUi.SECONDARY, "Bigger code", Icons.I.PHONE, LibraryUi.S_60S, this::usePhone));
        View drop = a.key("drop", ui.button(LibraryUi.DANGER, "Remove the phones", null, LibraryUi.S_60S, () ->
                Dlg.confirm(a, "Remove the phone players?", "Every phone drops, and the code changes: to play again a phone scans the new one.",
                        "Cancel", "Remove the phones", true, () -> {
                            Phones.restart(a);
                            selected = -1;
                            a.renderBody("seat_" + slot, false);
                            Toasts.show(a, "Phones removed", Toasts.OK);
                        })));
        p.addView(head(slot, s.name, "Phone · plays in the next game. Until then its pad works these menus.", move, code));
        LinearLayout acts = kit.controls(12, drop);
        LinearLayout.LayoutParams al = LibraryUi.wrap();
        al.topMargin = kit.px(16) - kit.in;
        al.leftMargin = -kit.in;
        p.addView(acts, al);
        firstBtn = move;
        secondBtn = code;
        rightEnd = new View[]{code, drop};
        bottomRow = new View[]{drop};
        return p;
    }

    /** No controller has a seat yet. */
    private View nobody() {
        LinearLayout p = panel();
        p.addView(ui.text("No controllers switched on", 24, Look.TEXT, 700));
        TextView t = ui.text("Turn one on (one that played here before gets its seat back), pair a new one, or scan the code with a "
                + "phone. " + (Device.tv(a) && Seats.party() != null && Party.hosting && Party.members.size() > 1
                ? "Without one you watch the party's game: the first other player is player 1."
                : Device.tv(a) && Seats.party() != null
                ? "The remote works the menus. Your first controller or phone takes your seat in the party's game."
                : Device.tv(a) ? "The remote works the menus. The first controller or phone is player 1."
                : "In a game, the touch controls work as player 1 when no controller has that seat."), 17, Look.MUTED, 400);
        Look.lineHeight(t, 1.4f);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = kit.px(6);
        p.addView(t, tl);
        View test = a.key("test", ui.button(LibraryUi.SECONDARY, "Test a controller", null, LibraryUi.S_60S,
                () -> a.startActivity(new Intent(a, ControllerTestActivity.class))));
        firstBtn = test;
        rightEnd = bottomRow = new View[]{test};
        LinearLayout acts = kit.controls(12, test);
        LinearLayout.LayoutParams al = LibraryUi.wrap();
        al.topMargin = kit.px(16) - kit.in;
        al.leftMargin = -kit.in;
        p.addView(acts, al);
        return p;
    }

    private android.graphics.Bitmap code;   // the phone page's code as drawn in the Add a player panel
    private String codeUrl;

    /**
     * How a new player gets in, always beside the chosen seat: the phone page's code (the page starts when this
     * screen opens and stays up as after "Use a phone") and pairing a controller.
     */
    private View addPanel() {
        LinearLayout p = panel();
        p.addView(ui.eyebrow("Add a player"));
        String url = Phones.start(a);
        LinearLayout mid = kit.vcol();
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        if (url != null) {
            if (code == null || !url.equals(codeUrl)) { code = Ui.qr(url, 520); codeUrl = url; }
            ImageView q = new ImageView(a);
            q.setImageBitmap(code);
            q.setBackground(ui.round(Look.WHITE, 14));
            q.setPadding(kit.px(10), kit.px(10), kit.px(10), kit.px(10));
            q.setContentDescription("A code to scan with a phone");
            mid.addView(q, new LinearLayout.LayoutParams(kit.px(196), kit.px(196)));
        }
        TextView h = ui.text(url != null ? "Scan to join on a phone" : "Phones can't join right now", 20, Look.TEXT, 700);
        h.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = kit.px(14);
        mid.addView(h, hl);
        TextView t = ui.text(url != null ? "On the same Wi-Fi as " + Device.here(a) : Device.hereCap(a) + " isn't on a network phones can reach", 17, Look.MUTED, 400);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = kit.px(2);
        mid.addView(t, tl);
        View line = new View(a);
        line.setBackgroundColor(Look.KEY);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, kit.px(1)));
        ll.topMargin = kit.px(16);
        ll.bottomMargin = kit.px(14) - kit.in;
        mid.addView(line, ll);
        pairBtn = a.key("pair", ui.button(LibraryUi.SECONDARY, "Pair a controller", Icons.I.PAD, LibraryUi.S_60S, this::pairController));
        mid.addView(pairBtn);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ml.topMargin = kit.px(14);
        p.addView(mid, ml);
        return p;
    }

    /** The logo's mountain with the four seats on its slope: a seat that's taken in its colour, a free one dashed. */
    private static final class SeatMountain extends View {
        private static final float[][] AT = {{51.5f, 53}, {43, 68.5f}, {34.5f, 84}, {26, 99.5f}}; // in the picture's 108 units, top at 4
        private static final int[] ON_WHITE = {Look.P1, Look.P2, Look.P3, 0xFFF08A24};            // P4 darker: it sits on white
        private final boolean[] taken;
        private final android.graphics.Bitmap scene;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);

        SeatMountain(Context c, boolean[] taken) {
            super(c);
            this.taken = taken;
            scene = android.graphics.BitmapFactory.decodeResource(c.getResources(), R.drawable.players_mountain);
            StringBuilder on = new StringBuilder(), free = new StringBuilder();
            for (int i = 0; i < taken.length; i++) {
                StringBuilder to = taken[i] ? on : free;
                to.append(to.length() == 0 ? "" : ", ").append(i + 1);
            }
            setContentDescription("Seats taken: " + (on.length() == 0 ? "none" : on) + ". Free: " + (free.length() == 0 ? "none" : free) + ".");
        }

        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            float w = getWidth(), u = w / 108f;
            if (scene != null) cv.drawBitmap(scene, null, new android.graphics.RectF(0, 0, w, getHeight()), paint);
            for (int i = 0; i < AT.length && i < taken.length; i++) {
                float x = AT[i][0] * u, y = (AT[i][1] - 4) * u;
                if (taken[i]) {
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    paint.setPathEffect(null);
                    paint.setColor(ON_WHITE[i]);
                    cv.drawCircle(x, y, 7.3f * u, paint);
                } else {
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                    paint.setStrokeWidth(1.3f * u);
                    paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{2.6f * u, 2.2f * u}, 0));
                    paint.setColor(0xFFA48FCB);
                    cv.drawCircle(x, y, 6.6f * u, paint);
                }
            }
            paint.setPathEffect(null);
        }
    }

    private View legend() {
        LinearLayout l = kit.hrow();
        l.setBackground(ui.round(0x9918151D, 20));
        l.setPadding(kit.px(24), kit.px(16), kit.px(24), kit.px(16));
        TextView head = ui.text("On any controller", 16, Look.TEXT, 700);
        Look.caps(head, .06f);
        l.addView(head);
        String[][] keys = {{"Hold Select", "Game menu"}, {"L3", "Yosemite Arcade menu"}, {"Select + Start", "RomM's own exit"}};
        for (String[] k : keys) {
            LinearLayout item = kit.hrow();
            TextView cap = ui.key(k[0], 34, 16);
            ((LinearLayout.LayoutParams) cap.getLayoutParams()).rightMargin = kit.px(8);
            item.addView(cap);
            item.addView(ui.text(k[1], 18, Look.MUTED, 400));
            LinearLayout.LayoutParams il = LibraryUi.wrap();
            il.leftMargin = kit.px(34);
            l.addView(item, il);
        }
        return l;
    }
}
