package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * A reconnect makes a new StreamInput (StreamActivity.connect). It takes over the one before's seat map
 * (StreamInput.takeOver), so each player here is announced on the seat it played on. A fresh map (every local slot on
 * its own index) made two players swap characters after a Wi-Fi blink: Ana on local slot 1 played gamepad 0 and Bo on
 * local slot 3 played gamepad 1, and after the reconnect Ana took gamepad 1 and Bo gamepad 0.
 */
public final class APlayerKeepsItsSeatThroughAReconnect {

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

    private static final class Room implements StreamInput.OwnRoom {
        @Override public void claim(String forWhom) { }
        @Override public void release(int slot) { }
    }

    private static String connect(int index, String name) {
        return "js,c," + index + "," + Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.ISO_8859_1)) + ",4,17";
    }

    /** What connect() does: the input before closed, a new one taking over, the phones again, then AUTH_SUCCESS. */
    private static StreamInput reconnect(StreamInput before, Line line, boolean takeOver, int... slots) {
        before.close();
        StreamInput in = new StreamInput(line.socket);
        if (takeOver) in.takeOver(before);
        in.setOwnRoom(new Room());
        in.externalConnect(1, "Ana");
        in.externalConnect(3, "Bo");
        in.setAllowed(slots);
        return in;
    }

    private static StreamInput playing(Line line) throws Exception {
        android.os.Handler.forget();
        android.os.SystemClock.set(10_000);
        StreamInput in = new StreamInput(line.socket);
        in.setOwnRoom(new Room());
        in.setAllowed(new int[]{0, 1});
        in.externalConnect(1, "Ana");
        in.externalConnect(3, "Bo");
        T.eq(1, in.gameSeat(1), "Ana is player 1");
        T.eq(2, in.gameSeat(3), "Bo is player 2");
        line.sent();
        return in;
    }

    public static void testEachPlayerKeepsItsSeat() throws Exception {
        try {
            StreamInput in = reconnect(playing(new Line()), new Line(), true, 0, 1);
            T.eq(1, in.gameSeat(1), "Ana is still player 1");
            T.eq(2, in.gameSeat(3), "Bo is still player 2");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testTheNewConnectionAnnouncesEachOnItsOwnGamepad() throws Exception {
        try {
            Line line = new Line();
            StreamInput in = reconnect(playing(new Line()), line, true, 0, 1);
            List<String> sent = line.sent();
            T.yes(sent.contains(connect(0, "Phone: Ana")), "Ana on gamepad 0 again: " + sent);
            T.yes(sent.contains(connect(1, "Phone: Bo")), "Bo on gamepad 1 again: " + sent);
        } finally { android.os.SystemClock.set(-1); }
    }

    /** What it was before: the fresh map swapped them (kept here so the test shows what takeOver is for). */
    public static void testWithoutTakingOverTheyWouldSwap() throws Exception {
        try {
            StreamInput in = reconnect(playing(new Line()), new Line(), false, 0, 1);
            T.eq(2, in.gameSeat(1), "Ana would be player 2");
            T.eq(1, in.gameSeat(3), "Bo would be player 1");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testASeatTheServerNoLongerGivesIsNotKept() throws Exception {
        try {
            StreamInput in = reconnect(playing(new Line()), new Line(), true, 0);
            T.eq(1, in.gameSeat(1), "Ana keeps player 1");
            T.eq(2, in.gameSeat(3), "Bo's last number is kept for the notice");
            T.eq(0, in.seatNow(3), "but Bo plays nowhere until one more slot comes (he asks)");
        } finally { android.os.SystemClock.set(-1); }
    }
}
