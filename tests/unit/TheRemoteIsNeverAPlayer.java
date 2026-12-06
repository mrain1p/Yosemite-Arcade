package com.yosemite.arcade;

import android.view.KeyEvent;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * StreamInput: the TV remote is never a player. It holds no seat, is never counted or named, and only while nobody
 * plays here (no controller, phone or finger pad) its D-pad and OK move this TV's own seat as a plain "Gamepad", so a
 * TV with only its remote is not stuck. The moment someone here drives player 1 that pad leaves the game (js,d,0)
 * before the newcomer's js,c, and the remote's keys stop going to the game.
 * Decision (2026-12-06): "P1 You · TV remote" made the remote a player; the first real controller or phone is player 1.
 */
public final class TheRemoteIsNeverAPlayer {

    /** A stream connection that never connects; what the app sent on it waits in its outbox. */
    private static final class Line {
        final SelkiesSocket socket = new SelkiesSocket(null);
        List<String> sent() throws Exception {
            Field f = SelkiesSocket.class.getDeclaredField("outbox");
            f.setAccessible(true);
            List<String> out = new ArrayList<>();
            for (Object o; (o = ((LinkedBlockingQueue<?>) f.get(socket)).poll()) != null; ) if (o instanceof String) out.add((String) o);
            return out;
        }
    }

    private static String connect(int index, String name) {
        return "js,c," + index + "," + Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.ISO_8859_1)) + ",4,17";
    }

    private static final int UP = KeyEvent.KEYCODE_DPAD_UP, OK = KeyEvent.KEYCODE_DPAD_CENTER;

    private static void noJs(List<String> sent, String why) {
        for (String m : sent) T.no(m.startsWith("js,"), why + " (" + m + ")");
    }

    public static void testWithNobodyHereTheRemoteMovesOurSeatAsAPlainPad() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        T.yes(in.remoteKey(UP, true, 0), "the key is the game's");
        in.keepAlive();
        List<String> sent = line.sent();
        T.eq(Arrays.asList(connect(0, "Gamepad"), "js,b,0,12,1", "js,h,0"), sent, "a plain pad on our seat, D-pad up");
        for (String m : sent) T.no(m.startsWith("js,c,") && m.contains(Base64.getEncoder().encodeToString("TV remote".getBytes(StandardCharsets.ISO_8859_1))),
                "never named as the TV remote");
        T.eq(0, in.heldSlots().size(), "it holds no seat: a phone may take player 1");
        T.no(in.anyPlayers(), "and is no player");
    }

    public static void testAPhoneOnPlayerOneTakesOverAndTheRemoteStops() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        in.remoteKey(UP, true, 0);
        line.sent();
        in.externalConnect(0, "Bo");
        T.eq(Arrays.asList("js,b,0,12,0", "js,d,0", connect(0, "Phone: Bo")), line.sent(),
                "the remote lets go and leaves before Bo's pad connects on the same gamepad");
        T.no(in.remoteKey(OK, true, 0), "the remote's keys are no longer the game's");
        in.keepAlive();
        T.eq(Arrays.asList("js,h,0"), line.sent(), "only Bo's keep-alive: nothing from the remote");
        T.eq(1, in.gameSeat(0), "Bo is player 1");
    }

    /**
     * With every index ours a player kept as player 2 sends on gamepad 1 and leaves player 1 empty: the remote keeps
     * player 1 until someone drives it, so a one-player game is not left with no input at all.
     */
    public static void testWithoutASeatListAPlayerOnPlayerTwoLeavesPlayerOneToTheRemote() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);                      // every index is ours
        in.remoteKey(OK, true, 0);
        in.remoteKey(OK, false, 0);
        line.sent();
        in.externalConnect(1, "Bo");
        T.eq(Arrays.asList(connect(1, "Phone: Bo")), line.sent(), "Bo joins on gamepad 1; the remote's pad stays");
        T.yes(in.remoteKey(UP, true, 0), "the remote still moves player 1");
        T.eq(Arrays.asList("js,b,0,12,1"), line.sent(), "on gamepad 0");
    }

    public static void testWithoutASeatListAPlayerOnPlayerOneStopsTheRemote() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);
        in.remoteKey(OK, true, 0);
        in.remoteKey(OK, false, 0);
        line.sent();
        in.externalConnect(0, "Bo");
        T.eq(Arrays.asList("js,d,0", connect(0, "Phone: Bo")), line.sent(), "the remote's pad leaves before Bo joins on gamepad 0");
        T.no(in.remoteKey(UP, true, 0), "the remote's keys are refused");
        T.eq(new ArrayList<String>(), line.sent(), "and send nothing");
        android.os.Handler.runPosted();           // the remote's held release must not come late on anyone's pad
        T.eq(new ArrayList<String>(), line.sent(), "no late release from the remote");
    }

    public static void testWithNoSeatAtAllTheRemoteSendsNothing() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[0]);                // a host whose slot went to a guest, or a guest only watching
        T.yes(in.remoteKey(UP, true, 0), "kept from the screen's focus all the same");
        in.remoteKey(UP, false, 0);
        in.keepAlive();
        noJs(line.sent(), "no seat: no pad message");
    }

    public static void testAGuestOnPlayerOneStopsTheRemote() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);
        in.remoteKey(OK, true, 0);
        line.sent();
        in.setGuestP1(true);                      // a phone on the https page took player 1
        T.eq(Arrays.asList("js,b,0,0,0", "js,d,0"), line.sent(), "the remote lets go and leaves");
        T.no(in.remoteKey(OK, true, 0), "and is refused while the guest holds player 1");
    }

    public static void testBeforeTheSeatIsKnownNothingGoesOut() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        T.yes(in.remoteKey(UP, true, 0), "the key is ours");
        in.keepAlive();
        noJs(line.sent(), "no seat known yet");
    }

    public static void testKeysThatAreNotTheGamesAreLeftAlone() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        T.no(in.remoteKey(KeyEvent.KEYCODE_BACK, true, 0), "Back opens the menu, never the game");
        T.yes(in.remoteKey(UP, true, 1), "a held key's repeat is still the game's");
        T.eq(new ArrayList<String>(), line.sent(), "but a repeat sends nothing");
    }

    /** Between games: a phone that scans with no controller switched on is player 1, not player 2 kept for the remote. */
    public static void testInTheLobbyTheFirstPhoneIsPlayerOne() throws Exception {
        Field g = Phones.class.getDeclaredField("game");
        g.setAccessible(true);
        Object before = g.get(null);
        int kept = Phones.nextSeat;
        g.set(null, null);
        Phones.nextSeat = -1;
        try {
            Field f = Phones.class.getDeclaredField("RELAY");
            f.setAccessible(true);
            PhoneHub.Host relay = (PhoneHub.Host) f.get(null);
            T.eq(0, relay.claimSlot("Ana", -1), "the first free seat is player 1");
            T.eq(1, relay.freeSeat(), "and the page's free seat says player 1");
        } finally {
            g.set(null, before);
            Phones.nextSeat = kept;
        }
    }

    public static void testTheRemoteIsBackWhenEveryoneLeft() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        in.externalConnect(0, "Bo");
        in.externalGone(0);
        line.sent();
        T.yes(in.remoteKey(UP, true, 0), "nobody here again: the fallback works");
        T.eq(Arrays.asList(connect(0, "Gamepad"), "js,b,0,12,1"), line.sent(), "on our seat");
    }
}
