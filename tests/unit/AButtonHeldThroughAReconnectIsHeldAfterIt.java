package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * Review 2026-12-10 (phone game screen, 4): a button held on the on-screen controller while the stream connected
 * again was no longer held afterwards, and its lift was not sent either: the new connection's input counted nothing
 * as pressed while the controller still thought the button down. Now a controller that knows what it holds is asked
 * to say it again each time its pad is new to the seat (StreamInput.externalConnect with `held`).
 */
public final class AButtonHeldThroughAReconnectIsHeldAfterIt {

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

    /** A controller holding button 0 (what TouchFace.sayHeld and PadSeat.heldAgain do with what they hold). */
    private static Runnable holdsButton0(final StreamInput in, final int[] asked) {
        return () -> { asked[0]++; in.externalInput(0, true, 0, 1f); };
    }

    public static void testTheHeldButtonIsSaidAgainOnceTheNewConnectionKnowsItsSeat() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket); // the connection after the drop
        int[] asked = {0};
        in.externalConnect(0, "Me", holdsButton0(in, asked));
        android.os.Handler.runPosted();
        T.eq(0, asked[0], "not asked before the seat is known (nothing can be sent yet)");
        in.setAllowed(new int[]{0});              // AUTH_SUCCESS: player 1 again
        android.os.Handler.runPosted();
        T.eq(1, asked[0], "asked once its pad is announced");
        List<String> sent = line.sent();
        int pad = -1, press = -1;
        for (int i = 0; i < sent.size(); i++) {
            if (sent.get(i).startsWith("js,c,0,")) pad = i;
            if (sent.get(i).equals("js,b,0,0,1")) press = i;
        }
        T.yes(pad >= 0 && press > pad, "the press goes out again, after the pad (" + sent + ")");
    }

    public static void testItsLiftIsSentAfterwards() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.externalConnect(0, "Me", holdsButton0(in, new int[1]));
        in.setAllowed(new int[]{0});
        android.os.Handler.runPosted();
        line.sent();
        in.externalInput(0, true, 0, 0f);
        android.os.Handler.runPosted();           // (a quick tap's release waits a moment)
        List<String> sent = line.sent();
        T.yes(sent.contains("js,b,0,0,0"), "the lift reaches the seat (" + sent + ")");
    }

    public static void testAPressSaidBeforeTheSeatWasKnownCountsForNothing() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.externalConnect(0, "Me", null);        // a phone that can't say what it holds: as before
        in.externalInput(0, true, 0, 1f);         // pressed while the connection had no seat yet: never sent
        in.setAllowed(new int[]{0});
        android.os.Handler.runPosted();
        line.sent();
        in.externalInput(0, true, 0, 1f);         // the same press said again is new to this seat
        List<String> sent = line.sent();
        T.yes(sent.contains("js,b,0,0,1"), "it goes out (" + sent + ")");
    }

    public static void testAControllerThatLeftIsNotAsked() {
        android.os.Handler.forget();
        StreamInput in = new StreamInput(new Line().socket);
        int[] asked = {0};
        in.setAllowed(new int[]{0});
        in.externalConnect(0, "Me", holdsButton0(in, asked));
        android.os.Handler.runPosted();
        T.eq(1, asked[0], "asked as it takes its seat");
        in.externalGone(0);
        in.externalConnect(0, "Sam's phone");     // a phone on the TV's Wi-Fi takes the seat
        android.os.Handler.runPosted();
        T.eq(1, asked[0], "the one that left is not asked for the newcomer's pad");
    }
}
