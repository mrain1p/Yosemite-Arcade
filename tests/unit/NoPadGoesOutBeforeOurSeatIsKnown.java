package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * StreamInput sends no pad message until the stream server has named our seat (AUTH_SUCCESS / ROLE_UPDATE). Before,
 * a joined TV seated as player 2 announced its pads on its own numbering first; the seat refused them ("DENIED
 * gamepad input"), which broke rule 10 (a guest only uses the gamepad index of the seat it was given).
 */
public final class NoPadGoesOutBeforeOurSeatIsKnown {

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

    public static void testAPhoneBeforeTheSeatSendsNothingThenJoinsOnTheSeat() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.externalConnect(0, "Ana");             // a phone carried over from before the reconnect
        in.externalInput(0, true, 0, 1f);
        in.keepAlive();
        T.eq(new ArrayList<String>(), line.sent(), "no js message before the server names our seat");
        T.no(in.seated(), "not seated yet");

        in.setAllowed(new int[]{1});              // AUTH_SUCCESS: a guest seated as player 2
        List<String> sent = line.sent();
        T.yes(sent.contains(connect(1, "Phone: Ana")), "the phone joins on gamepad 1, sent " + sent);
        for (String m : sent) if (m.startsWith("js,")) T.eq("1", m.split(",")[2], "nothing on index 0 (" + m + ")");
        T.yes(in.seated(), "seated");
    }

    public static void testTheHostsFirstSeatMessageAnnouncesEvenWithEveryIndex() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.externalConnect(2, "Bo");
        T.eq(new ArrayList<String>(), line.sent(), "nothing before");
        in.setAllowed(null);                      // the controller with no slot: every index ours (equal to the start value)
        T.eq(Arrays.asList(connect(2, "Phone: Bo")), line.sent(), "announced on the first seat message all the same");
        in.setAllowed(null);
        T.eq(new ArrayList<String>(), line.sent(), "the same seat again changes nothing");
    }

    public static void testWatchingAfterTheSeatStillSendsNothing() throws Exception {
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.externalConnect(0, "Ana");
        in.setAllowed(new int[0]);                // in the room, no player seat
        in.externalInput(0, true, 0, 1f);
        in.keepAlive();
        for (String m : line.sent()) T.no(m.startsWith("js,"), "a watcher sends no pad message (" + m + ")");
    }
}
