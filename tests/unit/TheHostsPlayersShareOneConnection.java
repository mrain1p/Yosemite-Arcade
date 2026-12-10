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
 * StreamInput on the host's TV: a second controller or phone here plays on the TV's own stream connection. It asks
 * our room for one more gamepad slot (OwnRoom.claim: assign_slot with our own publicId), plays on it once the server's
 * ROLE_UPDATE names it, and a slot nobody here has played for 30 s goes back (OwnRoom.release: release_slot).
 * Until 0.27.64 each extra player opened a connection of its own (ExtraSeat): a second stream socket and a second room
 * member, downloading the game's sound and everyone's voices and cameras again, and coming back by itself after a
 * drop. Proven on a seat 2026-12-10: "slot change: 1 -> [1,2]", both pads moved, release_slot gave it back.
 *
 * Players here are phones (externalConnect): a real controller needs Android's input devices. Both go through the
 * same seat map (StreamInput.active).
 */
public final class TheHostsPlayersShareOneConnection {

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

    /** Our room as StreamInput sees it: what it was asked to claim (by player name) and to give back. */
    private static final class Room implements StreamInput.OwnRoom {
        final List<String> claims = new ArrayList<>();
        final List<Integer> released = new ArrayList<>();
        @Override public void claim(String forWhom) { claims.add(forWhom); }
        @Override public void release(int slot) { released.add(slot); }
    }

    private static String connect(int index, String name) {
        return "js,c," + index + "," + Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.ISO_8859_1)) + ",4,17";
    }

    private static final List<String> NOTHING = new ArrayList<>();

    /** A host's input at `now` ms with our room hooked up and the server's first answer. */
    private static StreamInput host(Line line, Room room, long now, int... slots) {
        android.os.Handler.forget();
        android.os.SystemClock.set(now);
        StreamInput in = new StreamInput(line.socket);
        in.setOwnRoom(room);
        in.setAllowed(slots);
        return in;
    }

    public static void testASecondPlayerTakesOneMoreSlotOnTheSameConnection() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0);       // AUTH_SUCCESS {"role":"controller","slot":1}
            T.eq(4, in.seats(), "the host can seat four");
            in.externalConnect(1, "Ana");
            T.eq(Arrays.asList(connect(0, "Phone: Ana")), line.sent(), "Ana has our own seat");
            T.eq(NOTHING, room.claims, "one player, one slot: nothing asked");

            in.externalConnect(2, "Bo");
            T.eq(Arrays.asList("Phone: Bo"), room.claims, "one more slot asked for, for Bo");
            T.eq(NOTHING, line.sent(), "Ana's controller doesn't blink, and nothing of Bo's before the server says the slot");
            T.eq(0, in.gameSeat(2), "Bo has no player number yet");

            in.claimAnswer(2);                                    // the room asked for player 2
            in.setAllowed(new int[]{0, 1});                       // ROLE_UPDATE {"slot":[1,2]}
            in.externalInput(2, true, 0, 1f);
            T.eq(Arrays.asList(connect(1, "Phone: Bo"), "js,b,1,0,1"), line.sent(), "Bo joins gamepad 1 on the same connection; Ana untouched");
            T.eq(2, in.gameSeat(2), "Bo is player 2 in the game");
            T.eq(1, in.gameSeat(1), "Ana is still player 1");
            T.eq(new HashSet<>(Arrays.asList(1, 2)), in.heldSlots(), "this TV holds players 1 and 2");
            T.eq(2, in.localFor(1), "rumble for gamepad 1 finds Bo");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** seatMap runs on every press: the ask goes out once, and again only when no answer came within 3 s. */
    public static void testOneAskAtATime() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            in.externalConnect(2, "Cy");
            T.eq(Arrays.asList("Phone: Bo"), room.claims, "the first one left over asks; Cy waits his turn");
            in.claimAnswer(2);
            android.os.SystemClock.set(11_000);
            in.roomChanged();                                     // the room's list came, no ROLE_UPDATE yet
            T.eq(1, room.claims.size(), "no second ask while the first waits for its answer");
            in.setAllowed(new int[]{0, 1});                       // Bo's slot
            T.eq(Arrays.asList("Phone: Bo", "Phone: Cy"), room.claims, "then Cy's");
            T.eq(2, in.gameSeat(1), "Bo is player 2");
            in.setAllowed(new int[]{0, 1, 2});
            T.eq(3, in.gameSeat(2), "Cy is player 3");
            T.eq(2, room.claims.size(), "everyone has a slot: nothing more asked");

            in.externalConnect(3, "Di");
            in.claimAnswer(-1);                                   // the room wasn't open
            android.os.SystemClock.set(12_000);
            in.roomChanged();
            T.eq(3, room.claims.size(), "not asked again at once");
            android.os.SystemClock.set(14_100);
            in.roomChanged();
            T.eq(Arrays.asList("Phone: Bo", "Phone: Cy", "Phone: Di", "Phone: Di"), room.claims, "asked again after 3 s");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** A phone's presses don't remap: a player left waiting (the room wasn't open) is looked at again by itself. */
    public static void testAWaitingPlayerAsksAgainByItself() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            in.claimAnswer(-1);                                   // the room hadn't listed us yet
            android.os.SystemClock.set(13_000);
            android.os.Handler.runPosted();
            T.eq(Arrays.asList("Phone: Bo", "Phone: Bo"), room.claims, "asked again 3 s later, nothing pressed");
            in.setAllowed(new int[]{0, 1});
            android.os.SystemClock.set(16_000);
            android.os.Handler.runPosted();
            T.eq(2, room.claims.size(), "seated: no more asks");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** "All four are taken" (guests hold the rest): no ask for a minute, unless a guest gives one back. */
    public static void testNoFreeSlotWaitsUntilOneComesFree() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            T.eq(1, room.claims.size(), "asked");
            in.claimAnswer(0);
            android.os.SystemClock.set(20_000);
            in.roomChanged();
            T.eq(1, room.claims.size(), "no ask for a while after every slot was taken");
            in.seatFreed();                                       // a guest gave one back
            in.roomChanged();
            T.eq(2, room.claims.size(), "asked again at once");
        } finally { android.os.SystemClock.set(-1); }
    }

    /**
     * Until 2026-12-06 the next player moved up onto the seat of one who left, and so took over that player's
     * character in the game. Now everyone already playing keeps their seat; one who comes back takes the free one.
     */
    public static void testWhenAPlayerLeavesNobodyElseMoves() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0, 1);
            in.externalConnect(1, "Ana");
            in.externalConnect(2, "Bo");
            line.sent();

            in.externalGone(1);
            T.eq(Arrays.asList("js,d,0"), line.sent(), "Ana leaves our first seat, and nobody takes her character");
            T.eq(2, in.gameSeat(2), "Bo is still player 2");
            T.eq(1, in.gameSeat(1), "Ana's last number is kept for the \"left\" notice");

            in.externalConnect(1, "Ana");                         // back: the free seat is her own
            T.eq(Arrays.asList(connect(0, "Phone: Ana")), line.sent(), "Ana is player 1 again, and Bo doesn't blink");
            T.eq(2, in.gameSeat(2), "Bo is still player 2");
            T.eq(NOTHING, room.claims, "two players, two slots: nothing asked");
        } finally { android.os.SystemClock.set(-1); }
    }

    /**
     * Until 2026-12-06 a phone joining on a lower number here took our seat from the player on it: the newcomer drove
     * their character. Now the player keeps it; the newcomer gets one more slot.
     */
    public static void testAPhoneJoiningOnALowerNumberTakesNobodysSeat() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0);
            in.externalConnect(3, "Dee");                         // alone, kept as player 4: player 1 in the game
            line.sent();
            in.externalConnect(1, "Ana");                         // player 2 here, a lower number than Dee's
            T.eq(NOTHING, line.sent(), "Dee's controller doesn't blink");
            T.eq(1, in.gameSeat(3), "Dee is still player 1 in the game");
            T.eq(Arrays.asList("Phone: Ana"), room.claims, "Ana asks for one more slot");
            in.setAllowed(new int[]{0, 1});
            T.eq(Arrays.asList(connect(1, "Phone: Ana")), line.sent(), "Ana on gamepad 1; Dee untouched");
            T.eq(2, in.gameSeat(1), "Ana is player 2 in the game");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** A Wi-Fi blink keeps a player's slot; 30 s without them gives it back, and nobody else moves. */
    public static void testASlotNobodyPlaysForThirtySecondsGoesBack() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0, 1);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            line.sent();
            android.os.SystemClock.set(20_000);
            in.externalGone(1);                                   // Bo's phone dropped
            line.sent();
            android.os.SystemClock.set(49_999);
            android.os.Handler.runPosted();
            T.eq(NOTHING, room.released, "not before 30 s");
            android.os.SystemClock.set(50_000);
            android.os.Handler.runPosted();
            T.eq(Arrays.asList(2), room.released, "player 2 goes back to the room");
            android.os.SystemClock.set(54_999);
            android.os.Handler.runPosted();
            T.eq(Arrays.asList(2), room.released, "and is never given back twice while the server's answer is on its way");
            in.setAllowed(new int[]{0});                          // ROLE_UPDATE {"slot":1}
            T.eq(NOTHING, line.sent(), "Ana plays on untouched");
            T.eq(1, in.gameSeat(0), "Ana is still player 1");
            T.eq(NOTHING, room.claims, "nothing asked");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testAPlayerBackWithinThirtySecondsKeepsTheSlot() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0, 1);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            android.os.SystemClock.set(20_000);
            in.externalGone(1);
            android.os.SystemClock.set(45_000);
            in.externalConnect(1, "Bo");                          // back after 25 s
            android.os.SystemClock.set(60_000);
            android.os.Handler.runPosted();
            android.os.SystemClock.set(90_000);
            android.os.Handler.runPosted();
            T.eq(NOTHING, room.released, "Bo's slot stays");
            T.eq(2, in.gameSeat(1), "Bo is player 2 again");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** With nobody here one slot stays: the TV's own seat (the remote's fallback pad; a guest may be given it). */
    public static void testNobodyHereKeepsOneSlot() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0, 1);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            android.os.SystemClock.set(20_000);
            in.externalGone(0);
            in.externalGone(1);
            android.os.SystemClock.set(60_000);
            android.os.Handler.runPosted();
            T.eq(Arrays.asList(2), room.released, "player 2 goes back, player 1 stays");
            T.eq(new HashSet<Integer>(), in.heldSlots(), "nobody plays here: a guest may be seated on player 1");
        } finally { android.os.SystemClock.set(-1); }
    }

    /**
     * The host's slots outlive its connection and its app (the server keeps them for its token). After a reconnect the
     * players here find their slots in AUTH_SUCCESS and nothing is asked; after the app died and came back, the slots
     * nobody here plays go back 30 s later.
     */
    public static void testAfterAReconnectPlayersKeepTheirSlotsAndUnusedOnesGoBack() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0, 1, 2);  // AUTH_SUCCESS {"slot":[1,2,3]}
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            T.eq(Arrays.asList(connect(0, "Phone: Ana"), connect(1, "Phone: Bo")), line.sent(), "both on the slots they find");
            T.eq(NOTHING, room.claims, "nothing asked");
            android.os.SystemClock.set(40_000);
            android.os.Handler.runPosted();
            T.eq(Arrays.asList(3), room.released, "player 3, which nobody here plays, goes back");
            in.close();
            room.released.clear();
            android.os.SystemClock.set(80_000);
            android.os.Handler.runPosted();
            T.eq(NOTHING, room.released, "a closed input gives nothing back (the new connection's input judges)");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** A slot taken from us (a guest was given it): no js,d there (the server already let that pad go), and one more asked. */
    public static void testALostSlotIsAskedForAgain() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000, 0, 1);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            line.sent();
            in.setAllowed(new int[]{0});                          // ROLE_UPDATE {"slot":1}: player 2 went to someone else
            T.eq(NOTHING, line.sent(), "nothing on gamepad 1 (it would be refused), and Ana doesn't blink");
            T.eq(Arrays.asList("Phone: Bo"), room.claims, "Bo asks for one more");
            in.setAllowed(new int[]{0, 2});                       // player 3
            T.eq(Arrays.asList(connect(2, "Phone: Bo")), line.sent(), "Bo plays on gamepad 2");
            T.eq(3, in.gameSeat(1), "Bo is player 3 now");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** A host whose own slot went to a guest (a phone took player 1) holds none: its player asks for one. */
    public static void testAHostWithNoSlotAsksForOne() throws Exception {
        try {
            Line line = new Line();
            Room room = new Room();
            StreamInput in = host(line, room, 10_000);           // slot null on a server that gave hosts a slot
            T.eq(Arrays.asList(StreamInput.OWN_SEAT), room.claims, "no seat and nobody holds player 1: the TV asks for its own");
            in.externalConnect(0, "Ana");
            T.eq(NOTHING, line.sent(), "nothing before a slot");
            T.eq(Arrays.asList(StreamInput.OWN_SEAT), room.claims, "one ask at a time: Ana plays on the seat it brings");
            in.setAllowed(new int[]{1});
            T.eq(Arrays.asList(connect(1, "Phone: Ana")), line.sent(), "player 2, the one the room had free");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** A guest's TV has no room of its own to ask: a second player there gets no seat and nothing is asked (point 10). */
    public static void testAGuestAsksForNothing() throws Exception {
        android.os.Handler.forget();
        Line line = new Line();
        StreamInput in = new StreamInput(line.socket);
        in.setAllowed(new int[]{1});
        in.externalConnect(0, "Ana");
        in.externalConnect(1, "Bo");
        T.eq(1, in.seats(), "one player can sit here");
        T.eq(0, in.gameSeat(1), "Bo has no seat");
        android.os.Handler.runPosted();                        // (nothing to give back either)
    }
}
