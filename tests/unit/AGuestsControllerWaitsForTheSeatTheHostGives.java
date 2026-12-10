package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * StreamInput.slotFor: the seat the finger controller on a phone's screen takes. A guest's connection starts watching
 * (AUTH_SUCCESS with no slot) and the host's app hands it a seat a few seconds later. Before (0.27.47, seen twice on
 * 2026-12-09) a guest whose game ran before that seat came asked once, was told "Every player seat is in use", and never
 * got its controller when the server then said "player 1". Now a guest that only watches waits (WAIT, nothing said),
 * the controller takes the seat once it is given (StreamTouchPad.seatsChanged), and its presses go on that seat.
 */
public final class AGuestsControllerWaitsForTheSeatTheHostGives {

    /** A stream connection that never connects; what the app sent on it waits in its outbox. */
    private static final class Line {
        final SelkiesSocket socket = new SelkiesSocket(null);
        List<String> sent() throws Exception {
            Field f = SelkiesSocket.class.getDeclaredField("outbox");
            f.setAccessible(true);
            List<String> out = new ArrayList<>();
            for (Object o; (o = ((BlockingQueue<?>) f.get(socket)).poll()) != null; ) if (o instanceof String) out.add((String) o);
            return out;
        }
    }

    private static final Seats.SeatTest NOBODY = s -> false;

    private static boolean anyOn(List<String> sent, String prefix) {
        for (String m : sent) if (m.startsWith(prefix)) return true;
        return false;
    }

    public static void testAGuestWithoutASeatWaitsAndIsNotToldEverySeatIsInUse() {
        android.os.Handler.forget();
        StreamInput in = new StreamInput(new Line().socket);
        in.setAllowed(new int[0]);                // AUTH_SUCCESS {"role":"viewer","slot":null}
        T.yes(in.watching(), "a guest with no seat watches");
        T.eq(StreamInput.WAIT, in.slotFor(NOBODY), "its controller waits for the host's seat");
    }

    public static void testTheSeatTheHostGivesIsTakenAndPressesGoOnIt() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[0]);
        T.eq(StreamInput.WAIT, in.slotFor(NOBODY), "watching first");
        in.setAllowed(new int[]{0});              // ROLE_UPDATE: player 1
        T.no(in.watching(), "seated now");
        int s = in.slotFor(NOBODY);
        T.eq(0, s, "the controller takes our seat");
        in.externalConnect(s, "Me");
        line.sent();
        in.externalInput(s, true, 0, 1f);
        List<String> sent = line.sent();
        T.yes(sent.contains("js,b,0,0,1"), "a press goes on player 1's gamepad (" + sent + ")");
        T.eq(1, in.gameSeat(s), "and the controller says player 1");
        T.eq(StreamInput.FULL, in.slotFor(NOBODY), "our one seat has its player now: no second one");
    }

    public static void testAGuestOnPlayerTwoPressesOnGamepadTwo() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{1});              // a two-player game whose host plays player 1
        int s = in.slotFor(NOBODY);
        T.eq(0, s, "our first local slot");
        in.externalConnect(s, "Me");
        line.sent();
        in.externalInput(s, true, 0, 1f);
        List<String> sent = line.sent();
        T.yes(sent.contains("js,b,1,0,1"), "the press goes on the seat the server gave us (" + sent + ")");
        T.no(anyOn(sent, "js,b,0,"), "never on the host's gamepad");
        T.eq(2, in.gameSeat(s), "player 2");
    }

    public static void testAGuestsOneSeatHeldByAControllerHereIsFull() {
        android.os.Handler.forget();
        StreamInput in = new StreamInput(new Line().socket);
        in.setAllowed(new int[]{0});
        T.eq(StreamInput.FULL, in.slotFor(s -> s == 0), "a controller on this phone plays our seat: every seat is in use");
    }

    public static void testAHostIsNeverWatching() {
        android.os.Handler.forget();
        StreamInput before = new StreamInput(new Line().socket);
        T.no(before.watching(), "before the server's seat message");
        T.eq(0, before.slotFor(NOBODY), "player 1 for the host's controller");

        StreamInput gaveAway = new StreamInput(new Line().socket);
        gaveAway.setOwnRoom(new StreamInput.OwnRoom() {
            @Override public void claim(String forWhom) { }
            @Override public void release(int slot) { }
        });
        gaveAway.setAllowed(new int[0]);          // the host's own slot went to a guest
        T.no(gaveAway.watching(), "a host whose slot went to a guest is no watcher");
        T.eq(0, gaveAway.slotFor(NOBODY), "its controller takes one more slot for the host's connection");
        T.eq(1, gaveAway.slotFor(s -> s == 0), "the next slot when the first is a controller's");
    }
}
