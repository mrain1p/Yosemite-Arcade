package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * The host's TV keeps its own seat (player 1, the one its remote's fallback pad moves) while nobody plays there: a
 * guest elsewhere is given the next free one, never the TV's (RoomLink.guestSlot). Only a phone by this TV (it scanned
 * this TV's code: it plays on this screen) may take it. Until 2026-12-10 (0.27.65 and before) a guest joining a TV with
 * only its remote was seated as player 1, assign_slot took the slot from the host, the TV said "watching (no player
 * seat yet)", and nothing ever asked for it back: after the guest left the host held no seat at all. Now a host with no
 * seat and nobody here asks for its own again once nobody in the room holds player 1 (StreamInput.seatMap, OWN_SEAT).
 */
public final class TheHostsTvKeepsItsOwnSeat {

    private static HashSet<Integer> set(Integer... s) { return new HashSet<>(Arrays.asList(s)); }

    public static void testAGuestElsewhereNeverGetsTheTvsOwnSeat() {
        T.eq(2, RoomLink.guestSlot(set(), Arrays.asList(1), false), "nobody plays at the TV: the guest is player 2, not 1");
        T.eq(3, RoomLink.guestSlot(set(2), Arrays.asList(1), false), "another guest has 2: player 3");
        T.eq(0, RoomLink.guestSlot(set(2, 3, 4), Arrays.asList(1), false), "the rest held: the guest watches, the TV keeps its seat");
        T.eq(1, RoomLink.guestSlot(set(), Arrays.asList(1), true), "a phone by this TV may take player 1 (it plays on this screen)");
        T.eq(1, RoomLink.guestSlot(set(), new ArrayList<Integer>(), false), "a TV that holds no seat (a server with none for hosts): the lowest");
        T.eq(3, RoomLink.guestSlot(set(), Arrays.asList(1, 2), false), "the TV holds two: the guest gets player 3");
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
