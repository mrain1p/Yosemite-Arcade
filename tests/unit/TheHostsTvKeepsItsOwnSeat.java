package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * A TV with only its remote plays on no seat (the remote is no player), so a guest is given its player 1, by this TV
 * or elsewhere (RoomLink.guestSlot): the host watches and the friend plays, as the party's seats say. While someone
 * plays at the TV its seats are taken and the guest gets the next one. A host left with no seat and nobody there asks
 * for its own again once nobody in the room holds player 1 (StreamInput.seatMap, OWN_SEAT); until 2026-12-10 nothing
 * asked, and after the guest left the host held no seat at all. From 12-10 to 12-11 a guest elsewhere was kept off the
 * TV's seat instead: with a remote-only host nobody was player 1 and a one-player game was nobody's (two-TV pass
 * 2026-12-11; the owner's call the same day).
 */
public final class TheHostsTvKeepsItsOwnSeat {

    private static HashSet<Integer> set(Integer... s) { return new HashSet<>(Arrays.asList(s)); }

    public static void testAGuestTakesPlayerOneFromATvWithOnlyItsRemote() {
        T.eq(1, RoomLink.guestSlot(set()), "nobody plays at the TV: the guest is player 1");
        T.eq(2, RoomLink.guestSlot(set(1)), "a first guest has 1: the next is player 2");
    }

    public static void testWhileSomeonePlaysAtTheTvItsSeatsAreNotAGuests() {
        T.eq(2, RoomLink.guestSlot(set(1)), "a controller plays player 1 at the TV: the guest is player 2");
        T.eq(3, RoomLink.guestSlot(set(1, 2)), "the TV holds two: player 3");
        T.eq(0, RoomLink.guestSlot(set(1, 2, 3, 4)), "all four held: the guest watches");
    }

    /** What the TV calls its own (RoomLink.Events.localSlots): nothing with only the remote, every slot it holds with a player. */
    public static void testATvCountsItsSeatsOnlyWhileSomeonePlaysThere() throws Exception {
        try {
            android.os.Handler.forget();
            android.os.SystemClock.set(10_000);
            StreamInput in = new StreamInput(new SelkiesSocket(null));
            in.setAllowed(new int[]{0});                          // AUTH_SUCCESS {"slot":1}: the TV's own seat
            T.eq(set(), in.heldSlots(), "only the remote: no seat counts as played here, a guest may have player 1");
            in.externalConnect(0, "Sam");                         // a phone by the TV plays
            T.eq(set(1), in.heldSlots(), "someone plays here: player 1 is the TV's");
        } finally { android.os.SystemClock.set(-1); }
    }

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
        final List<String> claims = new ArrayList<>();
        @Override public void claim(String forWhom) { claims.add(forWhom); }
        @Override public void release(int slot) { }
    }

    public static void testAHostLeftWithNoSeatAsksForItsOwnBack() throws Exception {
        try {
            android.os.Handler.forget();
            android.os.SystemClock.set(10_000);
            Line line = new Line();
            Room room = new Room();
            StreamInput in = new StreamInput(line.socket);
            in.setOwnRoom(room);
            in.setGuestP1(true);                                  // a phone by this TV plays player 1
            in.setAllowed(new int[0]);                            // ROLE_UPDATE {"slot":null}: it took ours
            T.eq(new ArrayList<String>(), room.claims, "no ask while someone in the room holds player 1");
            in.setGuestP1(false);                                 // that phone left
            T.eq(Arrays.asList(StreamInput.OWN_SEAT), room.claims, "the TV asks for its own seat again");
            in.claimAnswer(1);
            in.setAllowed(new int[]{0});                          // ROLE_UPDATE {"slot":[1]}
            android.os.SystemClock.set(20_000);
            in.roomChanged();
            T.eq(1, room.claims.size(), "it has it: nothing more asked");
            in.remoteKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER, true, 0);
            T.yes(line.sent().contains("js,b,0,0,1"), "the remote moves player 1 again");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testAGuestsTvNeverAsksForASeatOfItsOwn() throws Exception {
        try {
            android.os.Handler.forget();
            android.os.SystemClock.set(10_000);
            final List<String> asks = new ArrayList<>();
            StreamInput in = new StreamInput(new SelkiesSocket(null));
            in.setOwnRoom(new StreamInput.OwnRoom() {
                @Override public void claim(String forWhom) { asks.add(forWhom); }
                @Override public void release(int slot) { }
                @Override public boolean asksHost() { return true; }
            });
            in.setAllowed(new int[0]);                            // a guest not seated yet
            in.setGuestP1(false);
            T.eq(new ArrayList<String>(), asks, "its first seat is the host's doing (seatGuests)");
        } finally { android.os.SystemClock.set(-1); }
    }
}
