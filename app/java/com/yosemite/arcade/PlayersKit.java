package com.yosemite.arcade;

import android.app.Activity;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * The game menu's Players panels, one kit for both game menus: a stream's (StreamParty) and an in-browser game's
 * (PageGameMenu), each a {@link PlayMenu}. It builds what the two share: the empty seats to add a player to, a panel
 * that waits for a controller and its pairing note, removing the phone players, and a player taking a seat while the
 * menu waits for one. What differs is the host's: whether leaving the screen (Android's Bluetooth settings) ends the
 * game. Which panel is open is its {@link PlayMenu.Kind}, never its title. Main thread. Review 2026-12-08, K8 / WL-C8.
 */
final class PlayersKit {

    /** What the panels need from the game screen they are drawn over. */
    interface Host {
        /** The game menu while it is open, else null. */
        PlayMenu menu();
        /** Closes the game menu: back to the game. */
        void backToGame();
        /** A short note over the game. */
        void notice(String text);

        /** A note about a controller (it dropped out, its battery): with the controller's mark where the screen has one. */
        default void padNotice(String text) { notice(text); }
        /** Leaving this screen ends the game: a stream saves and quits as it goes; an in-browser game stays. */
        boolean leavingEndsGame();
    }

    /** The bigger code's title ("Show bigger" on a phone code). */
    static final String SCAN = "Scan to join on a phone";

    private final Activity a;
    private final Host h;

    PlayersKit(Activity a, Host h) {
        this.a = a;
        this.h = h;
    }

    /** A panel for adding a player (Add player 2, Add a controller): a seat taken while it is open closes the menu. */
    PlayMenu.Panel adding(PlayMenu m, String title, String sub) {
        return m.panel(title, sub).kind(PlayMenu.Kind.ADD_PLAYER);
    }

    /** The Players & invites panel (the one a change of who is here draws again). */
    PlayMenu.Panel players(PlayMenu m, String sub) {
        return m.panel("Players & invites", sub).kind(PlayMenu.Kind.PLAYERS);
    }

    /** "Add player N" for each empty seat, with how ("controller or phone"); the first one's row, or null with none. */
    PlayMenu.Row seats(PlayMenu.Panel p, Iterable<Integer> free, String how, IntConsumer add) {
        PlayMenu.Row first = null;
        for (final int seat : free) {
            PlayMenu.Row r = p.row(Icons.I.PLUS, "Add player " + seat, how, true, LibraryUi.ROW_PLAIN, () -> add.accept(seat));
            if (first == null) first = r;
        }
        return first;
    }

    /**
     * A controller this device hasn't met yet: the note and "Pair a new controller". Android 12+ pairs it in a dialog
     * (Pairing), so the game runs on; older ones open Android's Bluetooth settings, which a stream leaves only after
     * asking (it saves and quits as it goes: StreamActivity.onStop).
     */
    void pairing(PlayMenu.Panel p) {
        final boolean here = Pairing.here(a), ends = h.leavingEndsGame();
        p.note(here ? "A controller " + Device.here(a) + " hasn't met yet needs pairing first. The game keeps running."
                : "A controller " + Device.here(a) + " hasn't met yet needs pairing first, in "
                + (Device.tv(a) ? "the TV's" : "its") + " Bluetooth settings." + (ends ? " That closes the game: it saves first." : ""));
        p.row(Icons.I.PAD, "Pair a new controller", here ? null : ends ? "saves and quits" : "opens settings", false,
                LibraryUi.ROW_PLAIN, () -> Pairing.start(a, ends ? this::saveAndPair : this::bluetoothSettings));
    }

    private void saveAndPair() {
        Dlg.confirm(a, "Save and pair a controller?", "The game saves and closes, then "
                + (Device.tv(a) ? "the TV's" : Device.here(a) + "'s") + " Bluetooth settings open. Start the game again once the controller is paired.",
                "Cancel", "Save and pair", false, this::bluetoothSettings);
    }

    private void bluetoothSettings() {
        if (!Pairing.systemScreen(a)) h.notice(Device.hereCap(a) + " has no Bluetooth settings screen");
    }

    /**
     * "Remove a phone player" (asks first): every phone drops and scans a new code to come back; controllers keep
     * their seats. A phone page can't drop one phone alone. remove makes the new code (false: there were none to
     * remove after all); the note follows it.
     */
    void removePhones(PlayMenu.Panel p, BooleanSupplier remove) {
        p.row(Icons.I.PHONE, "Remove a phone player", "new code", false, LibraryUi.ROW_DANGER, () ->
                Dlg.confirm(a, "Remove a phone player?",
                        "Every phone is dropped and gets a new code to scan. Controllers keep their seats.",
                        "Cancel", "Remove and make a new code", true, () -> {
                            if (remove.getAsBoolean()) h.notice("Phones removed · scan the new code to come back");
                        }));
    }

    /**
     * Someone took seat `seat` (1-based): says so over the game, and a menu waiting on one of `closes` (an Add player
     * panel; a stream's Players & invites too) goes, back to the game. True when it closed.
     */
    boolean joined(int seat, String name, boolean rejoined, PlayMenu.Kind... closes) {
        h.notice(name + (rejoined ? " is back" : " joined") + "  ·  player " + seat);
        return seatTaken(closes);
    }

    /**
     * A seat was taken where the room says so itself (a phone or person on a seat of their own in the stream room:
     * the room's own line names them): only the menu waiting on one of `closes` goes, back to the game. True when it
     * closed.
     */
    boolean seatTaken(PlayMenu.Kind... closes) {
        PlayMenu m = h.menu();
        if (m == null || !m.topIs(closes)) return false;
        PlayMenu.closeBigQr(); // (the bigger code shown from that menu: its player is in)
        h.backToGame();
        return true;
    }

    /** The controller on seat `seat` (1-based) went: says so over the game; the seat stays its own. */
    void left(int seat) {
        h.padNotice("Player " + seat + "\u2019s controller disconnected  \u00b7  press a button on it to come back");
    }
}
