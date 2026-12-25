package com.yosemite.arcade;

import android.view.KeyEvent;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * StreamInput while the people at a device chose to watch (sitOut): nothing they hold reaches the game, the remote
 * moves nothing in it, no seat is asked for, and the seats they had are free for others. What was held goes up on the
 * seat before the pad leaves. Take a seat puts the same pads back without anyone pressing, and a reconnect in between
 * changes nothing. (The slots going back: WatchingFreesEverySeatAtOnce.)
 */
public final class AWatchersControllerNeverReachesTheGame {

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

    private static String connect(int index, String name) {
        return "js,c," + index + "," + Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.ISO_8859_1)) + ",4,17";
    }

    private static void noJs(List<String> sent, String why) {
        for (String m : sent) T.no(m.startsWith("js,"), why + " (" + m + ")");
    }

    public static void testWhatIsHeldGoesUpThenThePadLeaves() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{1});                 // a guest on player 2
        in.externalConnect(0, "Bo");
        in.externalInput(0, true, 0, 1f);            // holds A
        in.externalInput(0, false, 0, -1f);          // and the stick left
        line.sent();
        in.sitOut(true);
        T.eq(Arrays.asList("js,b,1,0,0", "js,a,1,0,0", "js,d,1"), line.sent(), "A up, the stick centred, then the pad leaves player 2");
        T.yes(in.sittingOut(), "watching");
        T.eq(0, in.playersHere(), "nobody plays here now");
        T.eq(0, in.heldSlots().size(), "and no seat counts as this device's");
        T.eq(0, in.seatNow(0), "Bo has no seat in the game");
    }

    public static void testNothingPressedWhileWatchingGoesOut() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        in.externalConnect(0, "Bo");
        in.sitOut(true);
        line.sent();
        in.externalInput(0, true, 0, 1f);
        in.externalInput(0, true, 0, 0f);
        in.keepAlive();
        android.os.Handler.runPosted();
        T.eq(new ArrayList<String>(), line.sent(), "a press, its lift and the keep-alive: nothing");
        T.yes(in.remoteKey(KeyEvent.KEYCODE_DPAD_UP, true, 0), "the remote's key stays off the screen's focus");
        in.remoteKey(KeyEvent.KEYCODE_DPAD_UP, false, 0);
        noJs(line.sent(), "and moves nothing in the game: the seat is someone else's to take");
    }

    public static void testAPhoneThatComesWhileWatchingWaits() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        in.sitOut(true);
        in.externalConnect(0, "Bo");
        T.eq(new ArrayList<String>(), line.sent(), "known, not announced");
        in.externalGone(0);
        noJs(line.sent(), "and leaving says nothing either: it never was in the game");
    }

    public static void testTakingASeatPutsTheSamePadBack() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{1});
        in.externalConnect(0, "Bo");
        in.sitOut(true);
        in.setAllowed(new int[0]);                   // the host took the seat back
        line.sent();
        in.sitOut(false);
        noJs(line.sent(), "no seat yet: nothing goes out");
        in.setAllowed(new int[]{2});                 // the host seats us again, on player 3
        T.eq(Arrays.asList(connect(2, "Phone: Bo")), line.sent(), "Bo is announced on the new seat without pressing");
        in.externalInput(0, true, 0, 1f);
        T.eq(Arrays.asList("js,b,2,0,1"), line.sent(), "and plays");
        T.eq(3, in.gameSeat(0), "as player 3");
    }

    public static void testWithEveryIndexOursThePadComesBackOnItsOwn() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(null);                         // no seat list: every index is ours
        in.externalConnect(1, "Bo");
        in.sitOut(true);
        T.eq(Arrays.asList(connect(1, "Phone: Bo"), "js,d,1"), line.sent(), "joined, then left to watch");
        in.sitOut(false);
        T.eq(Arrays.asList(connect(1, "Phone: Bo")), line.sent(), "back on the same gamepad");
    }

    public static void testAReconnectKeepsWatching() throws Exception {
        android.os.Handler.forget();
        Line line = new Line(), next = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{0});
        in.sitOut(true);
        StreamInput again = new StreamInput(next.socket);
        again.takeOver(in);
        again.setAllowed(new int[]{0});
        again.externalConnect(0, "Bo");
        again.externalInput(0, true, 0, 1f);
        T.yes(again.sittingOut(), "the choice is the device's, not a connection's");
        T.eq(new ArrayList<String>(), next.sent(), "so the new connection sends nothing either");
    }

    public static void testTheHostWatchingAsksForNoSeatOfItsOwn() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        final List<String> asked = new ArrayList<>();
        in.setOwnRoom(new StreamInput.OwnRoom() {
            @Override public void claim(String who) { asked.add(who); }
            @Override public void release(int slot) { }
        });
        in.setAllowed(new int[]{0});
        in.externalConnect(0, "Bo");
        in.sitOut(true);
        in.setAllowed(new int[0]);                   // the slot went back
        in.roomChanged();
        T.eq(new ArrayList<String>(), asked, "no seat is asked for while watching, this device's own neither");
        in.sitOut(false);
        T.eq(1, asked.size(), "taking a seat asks at once");
    }
}
