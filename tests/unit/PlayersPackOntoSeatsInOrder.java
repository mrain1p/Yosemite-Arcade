package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * StreamInput: under the stream server's seat list, this TV's players fill its free seats in order, whatever player
 * number each is remembered as here, and keep them while they play; players beyond our seats get an extra seat (host)
 * or nothing (guest).
 * Incident (0.24.2, 2026-12-03): the stream server began giving the host one slot. A lone controller remembered as
 * player 2 sent on gamepad index 1 and had every input refused ("DENIED gamepad input ... does not match slot 1").
 *
 * Players here are phones (externalConnect): a real controller needs Android's input devices. Both go through the
 * same seat map (StreamInput.active).
 */
public final class PlayersPackOntoSeatsInOrder {

    /** A stream connection that never connects; what the app sent on it waits in its outbox. */
    private static final class Line {
        final SelkiesSocket socket = new SelkiesSocket(null);
        /** The text messages sent since the last call. */
        List<String> sent() throws Exception {
            Field f = SelkiesSocket.class.getDeclaredField("outbox");
            f.setAccessible(true);
            List<String> out = new ArrayList<>();
            for (Object o; (o = ((BlockingQueue<?>) f.get(socket)).poll()) != null; ) if (o instanceof String) out.add((String) o);
            return out;
        }
    }

    /** "js,c,<index>,<name>,4,17": a pad called `name` connects on gamepad `index`. */
    private static String connect(int index, String name) {
        return "js,c," + index + "," + Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.ISO_8859_1)) + ",4,17";
    }

    /** An extra seat that isn't on the network, with a line of its own to read (its SeatLink's connection). */
    private static ExtraSeat seat(String name, Line line) throws Exception {
        ExtraSeat e = new ExtraSeat("http://stream.test", null, name, null);
        SeatLink link = new SeatLink(WsRoute.of("http://stream.test", null), "/streaming", e);
        Field slot = SeatLink.class.getDeclaredField("slot");
        slot.setAccessible(true);
        Field s = WsSlot.class.getDeclaredField("socket");
        s.setAccessible(true);
        s.set(slot.get(link), line.socket);
        Field f = ExtraSeat.class.getDeclaredField("link");
        f.setAccessible(true);
        f.set(e, link);
        return e;
    }

    // ---- no seat list: we are the controller, every index is ours ---------------------------------

    public static void testWithoutASeatListPlayersKeepTheirOwnNumber() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);                      // AUTH_SUCCESS as the controller: every index is ours
        in.externalConnect(3, "Bo");
        in.externalInput(3, true, 0, 1f);
        T.eq(Arrays.asList(connect(3, "Phone: Bo"), "js,b,3,0,1"), line.sent(), "player 4 is gamepad 3");
        T.eq(4, in.gameSeat(3), "the game's player number");
        T.eq(4, in.seats(), "all four seats are ours");
    }

    // ---- one seat (what the stream server gives every connection since December 2026) -------------

    public static void testALonePlayerKeptAsPlayerTwoDrivesOurOneSeat() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});              // "slot": 1
        in.externalConnect(1, "Ana");             // remembered here as player 2
        in.externalInput(1, true, 0, 1f);         // A down
        in.externalInput(1, false, 1, -0.5f);     // left stick up a little
        in.keepAlive();
        List<String> sent = line.sent();
        T.eq(Arrays.asList(connect(0, "Phone: Ana"), "js,b,0,0,1", "js,a,0,1,-0.5000", "js,h,0"), sent, "everything goes out on gamepad 0");
        for (String m : sent) T.eq("0", m.split(",")[2], "no message on an index the server refuses (" + m + ")");
        T.eq(1, in.gameSeat(1), "player 1 in the game");
        T.eq(1, in.localFor(0), "rumble for gamepad 0 finds our player 2");
    }

    /** 0.26.9: labels show the game's seat. A lone phone kept as player 4 is player 1 in the game. */
    public static void testALonePlayerKeptAsPlayerFourIsPlayerOneInTheGame() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        in.externalConnect(3, "Dee");
        T.eq(1, in.gameSeat(3), "the game's player number");
        T.yes(in.anyPlayers(), "someone plays here (the remote is never a player)");
        T.eq(new HashSet<>(Arrays.asList(1)), in.heldSlots(), "the server seats this TV holds");
    }

    public static void testOurSeatCanBeAnyNumber() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{2});              // a guest seated as player 3
        in.externalConnect(0, "Ana");
        in.externalInput(0, true, 9, 1f);
        T.eq(Arrays.asList(connect(2, "Phone: Ana"), "js,b,2,9,1"), line.sent(), "our player 1 is the game's gamepad 2");
        T.eq(3, in.gameSeat(0), "player 3 in the game");
    }

    public static void testANewSeatFromTheServerMovesThePlayerThere() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        in.externalConnect(1, "Ana");
        line.sent();
        in.setAllowed(new int[]{2});              // ROLE_UPDATE: now player 3
        T.eq(Arrays.asList("js,d,0", connect(2, "Phone: Ana")), line.sent(), "leaves gamepad 0, then joins gamepad 2");
        T.eq(3, in.gameSeat(1), "player 3 in the game");
    }

    // ---- more players than seats ------------------------------------------------------------------

    /** A guest's TV has the one seat the host gave it: the first player here gets it, the next gets none. */
    public static void testAGuestsSecondPlayerGetsNoSeatAndSendsNothing() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{1});
        T.eq(1, in.seats(), "one player can sit here");
        in.externalConnect(0, "Ana");
        in.externalConnect(1, "Bo");
        in.externalInput(1, true, 0, 1f);
        in.keepAlive();
        T.eq(Arrays.asList(connect(1, "Phone: Ana"), "js,h,1"), line.sent(), "only Ana reaches the server");
        T.eq(2, in.gameSeat(0), "Ana is player 2 in the game");
        T.eq(0, in.gameSeat(1), "Bo has no seat");
    }

    public static void testWatchingOnlySendsNothing() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[0]);                // in the room, no player seat yet
        in.externalConnect(0, "Ana");
        in.externalInput(0, true, 0, 1f);
        in.keepAlive();
        T.eq(new ArrayList<String>(), line.sent(), "nothing the server would refuse");
        T.eq(0, in.seats(), "no seat");
        T.eq(0, in.gameSeat(0), "no player number");
    }

    /** 0.24.3: on the host's TV a second player gets a seat of their own, on a connection of its own. */
    public static void testTheHostsSecondPlayerPlaysThroughAnExtraSeat() throws Exception {
        Line line = new Line(), extraLine = new Line();
        List<ExtraSeat> opened = new ArrayList<>();
        StreamInput in = new StreamInput(line.socket);
        in.setSeatMaker(name -> { try { ExtraSeat e = seat(name, extraLine); opened.add(e); return e; } catch (Exception e) { return null; } }, null);
        in.setAllowed(new int[]{0});
        T.eq(4, in.seats(), "the host can seat four");
        in.externalConnect(1, "Ana");
        T.eq(Arrays.asList(connect(0, "Phone: Ana")), line.sent(), "Ana has our own seat");

        in.externalConnect(2, "Bo");
        T.eq(1, opened.size(), "one extra seat was asked for");
        T.eq("Phone: Bo", opened.get(0).name, "under the player's name");
        T.eq(new ArrayList<String>(), line.sent(), "Ana's controller doesn't blink when Bo joins");
        T.eq(new ArrayList<String>(), extraLine.sent(), "nothing for Bo until the room seats the extra seat");
        T.eq(0, in.gameSeat(2), "Bo has no player number yet");

        opened.get(0).index = 1;                  // the host's room made the extra seat player 2
        in.seatChanged();
        in.externalInput(2, true, 0, 1f);
        T.eq(Arrays.asList(connect(1, "Phone: Bo"), "js,b,1,0,1"), extraLine.sent(), "Bo goes out on the extra seat's connection");
        T.eq(new ArrayList<String>(), line.sent(), "and nothing of Bo's on ours");
        T.eq(2, in.gameSeat(2), "Bo is player 2 in the game");
        T.eq(new HashSet<>(Arrays.asList(1, 2)), in.heldSlots(), "this TV holds players 1 and 2");
        T.eq(new HashSet<>(Arrays.asList(2)), in.extraSlots(), "player 2 through an extra seat");
    }

    /**
     * Until 2026-12-06 the next player moved up onto the seat of one who left, and so took over that player's
     * character in the game. Now everyone already playing keeps their seat; one who comes back takes the free one.
     */
    public static void testWhenAPlayerLeavesNobodyElseMoves() throws Exception {
        Line line = new Line(), extraLine = new Line();
        StreamInput in = new StreamInput(line.socket);
        ExtraSeat[] extra = new ExtraSeat[1];
        in.setSeatMaker(name -> { try { return extra[0] = seat(name, extraLine); } catch (Exception e) { return null; } }, null);
        in.setAllowed(new int[]{0});
        in.externalConnect(1, "Ana");
        in.externalConnect(2, "Bo");
        extra[0].index = 1;
        in.seatChanged();
        line.sent();
        extraLine.sent();

        in.externalGone(1);
        T.eq(Arrays.asList("js,d,0"), line.sent(), "Ana leaves our seat, and nobody takes her character");
        T.eq(new ArrayList<String>(), extraLine.sent(), "Bo stays where he is");
        T.eq(2, in.gameSeat(2), "Bo is still player 2");
        T.eq(1, in.gameSeat(1), "Ana's last number is kept for the \"left\" notice");

        in.externalConnect(1, "Ana");             // back: the free seat is her own
        T.eq(Arrays.asList(connect(0, "Phone: Ana")), line.sent(), "Ana is player 1 again");
        T.eq(new ArrayList<String>(), extraLine.sent(), "and Bo doesn't blink");
        T.eq(2, in.gameSeat(2), "Bo is still player 2");
        android.os.Handler.forget();
    }

    /**
     * Until 2026-12-06 a phone joining on a lower number here took our seat from the player on it, who was moved to
     * an extra seat: the newcomer drove their character. Now the player keeps it; the newcomer gets a seat of their own.
     */
    public static void testAPhoneJoiningOnALowerNumberTakesNobodysSeat() throws Exception {
        Line line = new Line(), extraLine = new Line();
        List<ExtraSeat> opened = new ArrayList<>();
        StreamInput in = new StreamInput(line.socket);
        in.setSeatMaker(name -> { try { ExtraSeat e = seat(name, extraLine); opened.add(e); return e; } catch (Exception e) { return null; } }, null);
        in.setAllowed(new int[]{0});
        in.externalConnect(3, "Dee");             // alone, kept as player 4: player 1 in the game
        line.sent();

        in.externalConnect(1, "Ana");             // player 2 here, a lower number than Dee's
        T.eq(new ArrayList<String>(), line.sent(), "Dee's controller doesn't blink");
        T.eq(1, in.gameSeat(3), "Dee is still player 1 in the game");
        T.eq(1, opened.size(), "Ana gets an extra seat");
        opened.get(0).index = 1;
        in.seatChanged();
        T.eq(Arrays.asList(connect(1, "Phone: Ana")), extraLine.sent(), "on its own connection");
        T.eq(2, in.gameSeat(1), "Ana is player 2 in the game");
        android.os.Handler.forget();
    }

    /** A seat list from the server that changed: nobody's old seat is in it, so everyone fills the new one in order. */
    public static void testANewSeatListSeatsEveryoneInOrder() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0, 1});
        in.externalConnect(2, "Bo");
        in.externalConnect(0, "Ana");
        T.eq(1, in.gameSeat(2), "Bo came first: player 1");
        T.eq(2, in.gameSeat(0), "Ana: player 2, Bo keeps his");
        in.setAllowed(new int[]{2, 3});
        T.eq(3, in.gameSeat(0), "the new list in order: Ana first");
        T.eq(4, in.gameSeat(2), "then Bo");
    }

    // ---- presses ----------------------------------------------------------------------------------

    /** A tap shorter than a game frame is never seen by the game: a phone's release waits until 80 ms are over. */
    public static void testAQuickTapIsHeldLongEnoughForTheGame() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);                      // AUTH_SUCCESS as the controller: every index is ours
        in.externalConnect(1, "Ana");
        line.sent();
        try {
            android.os.SystemClock.set(5_000);
            in.externalInput(1, true, 0, 1f);
            android.os.SystemClock.set(5_010);    // let go 10 ms later
            in.externalInput(1, true, 0, 0f);
            T.eq(Arrays.asList("js,b,1,0,1"), line.sent(), "only the press went out so far");
            android.os.Handler.runPosted();       // ...the 70 ms that were missing are over
            T.eq(Arrays.asList("js,b,1,0,0"), line.sent(), "then the release");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testAPressOfNormalLengthIsLetGoAtOnce() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);                      // AUTH_SUCCESS as the controller: every index is ours
        in.externalConnect(1, "Ana");
        line.sent();
        try {
            android.os.SystemClock.set(5_000);
            in.externalInput(1, true, 0, 1f);
            android.os.SystemClock.set(5_080);
            in.externalInput(1, true, 0, 0f);
            T.eq(Arrays.asList("js,b,1,0,1", "js,b,1,0,0"), line.sent(), "no added delay after 80 ms");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testATapPressedAgainInTimeStaysDown() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);                      // AUTH_SUCCESS as the controller: every index is ours
        in.externalConnect(1, "Ana");
        try {
            android.os.SystemClock.set(5_000);
            in.externalInput(1, true, 0, 1f);
            in.externalInput(1, true, 0, 0f);
            in.externalInput(1, true, 0, 1f);     // down again before the held release went out
            line.sent();
            android.os.Handler.runPosted();
            T.eq(new ArrayList<String>(), line.sent(), "no late release for a button that is down");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testTheSameValueIsNotSentTwice() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);                      // AUTH_SUCCESS as the controller: every index is ours
        in.externalConnect(1, "Ana");
        line.sent();
        in.externalInput(1, false, 0, 0.25f);
        in.externalInput(1, false, 0, 0.25f);
        in.externalInput(1, false, 9, 1f);        // no such axis
        in.externalInput(1, true, 17, 1f);        // no such button
        in.externalInput(2, true, 0, 1f);         // no phone on that seat
        T.eq(Arrays.asList("js,a,1,0,0.2500"), line.sent(), "one message");
    }

    /** 0.17.1: nothing stays pressed in the game when a phone drops (lost Wi-Fi, asleep, removed). */
    public static void testADroppedPhoneLetsGoOfItsKeysAndMouse() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);                      // AUTH_SUCCESS as the controller: every index is ours
        in.externalConnect(1, "Ana");
        in.key("space", true);
        in.key("a", true);
        in.key("a", false);
        in.mouseButtons(1);
        T.eq(Arrays.asList(connect(1, "Phone: Ana"), "kd,32", "kd,97", "ku,97", "m2,0,0,1,0"), line.sent(), "while playing");
        in.externalGone(1);
        T.eq(Arrays.asList("ku,32", "m2,0,0,0,0", "js,d,1"), line.sent(), "space up, mouse button up, pad gone");
        in.externalInput(1, true, 0, 1f);
        T.eq(new ArrayList<String>(), line.sent(), "and nothing more from that seat");
    }
}
