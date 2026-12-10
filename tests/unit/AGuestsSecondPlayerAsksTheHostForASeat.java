package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * StreamInput on a guest's TV or phone: a second controller or phone there plays on the guest's own stream connection,
 * on one more slot the host gives it. Only the host may give or take a slot, so the guest asks it (OwnRoom.claim with
 * asksHost: RoomLink.askSeat over the room), and only once it holds a seat (its first is the host's own doing,
 * RoomLink.seatGuests). Its player plays once ROLE_UPDATE names the longer list; a slot nobody there played for 30 s
 * goes back through the host (OwnRoom.release: RoomLink.giveBack). A host that never answers (an older app, RomM's web
 * player) leaves the player waiting, asked again a minute later. Until this change a guest's TV had one seat: its
 * second player got nothing.
 */
public final class AGuestsSecondPlayerAsksTheHostForASeat {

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

    /** The host as the guest's input sees it: what it was asked for (by player name) and given back. */
    private static final class Host implements StreamInput.OwnRoom {
        final List<String> asks = new ArrayList<>();
        final List<Integer> givenBack = new ArrayList<>();
        @Override public void claim(String forWhom) { asks.add(forWhom); }
        @Override public void release(int slot) { givenBack.add(slot); }
        @Override public boolean asksHost() { return true; }
    }

    private static String connect(int index, String name) {
        return "js,c," + index + "," + Base64.getEncoder().encodeToString(name.getBytes(StandardCharsets.ISO_8859_1)) + ",4,17";
    }

    private static final List<String> NOTHING = new ArrayList<>();

    private static StreamInput guest(Line line, Host host, long now, int... slots) {
        android.os.Handler.forget();
        android.os.SystemClock.set(now);
        StreamInput in = new StreamInput(line.socket);
        in.setOwnRoom(host);
        in.setAllowed(slots);
        return in;
    }

    public static void testASecondPlayerPlaysOnASlotTheHostGives() throws Exception {
        try {
            Line line = new Line();
            Host host = new Host();
            StreamInput in = guest(line, host, 10_000, 1);       // the host seated us as player 2
            in.externalConnect(0, "Ana");
            T.eq(Arrays.asList(connect(1, "Phone: Ana")), line.sent(), "Ana plays our seat, player 2");
            T.yes(in.roomForOne(), "room for one more: the host can be asked");
            in.externalConnect(1, "Bo");
            T.eq(Arrays.asList("Phone: Bo"), host.asks, "the host is asked for one more, for Bo");
            T.eq(NOTHING, line.sent(), "nothing of Bo's before the server names his slot (rule 10)");
            T.eq(0, in.seatNow(1), "Bo has no player number yet");

            T.no(in.claimAnswer(1), "the ask went out");
            in.setAllowed(new int[]{1, 2});                        // the host's assign_slot: ROLE_UPDATE {"slot":[2,3]}
            in.externalInput(1, true, 0, 1f);
            T.eq(Arrays.asList(connect(2, "Phone: Bo"), "js,b,2,0,1"), line.sent(), "Bo on gamepad 2 of the same connection; Ana untouched");
            T.eq(2, in.seatNow(0), "Ana is player 2");
            T.eq(3, in.seatNow(1), "Bo is player 3");
            T.eq(1, host.asks.size(), "nothing more asked");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testAGuestWithoutASeatWatchesAndAsksNothing() throws Exception {
        try {
            Line line = new Line();
            Host host = new Host();
            StreamInput in = guest(line, host, 10_000);           // AUTH_SUCCESS {"slot":null}: not seated yet
            T.yes(in.watching(), "it watches");
            T.eq(0, in.seats(), "no seat to put anyone on");
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            T.eq(NOTHING, host.asks, "no ask: the host seats a guest itself (seatGuests)");
            in.setAllowed(new int[]{1});                           // seated as player 2
            T.eq(2, in.seatNow(0), "Ana takes it");
            T.eq(Arrays.asList("Phone: Bo"), host.asks, "then Bo asks for one more");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testTheSecondPlayersSlotGoesBackThirtySecondsAfterHeLeft() throws Exception {
        try {
            Line line = new Line();
            Host host = new Host();
            StreamInput in = guest(line, host, 10_000, 1, 2);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            line.sent();
            android.os.SystemClock.set(20_000);
            in.externalGone(1);
            T.eq(Arrays.asList("js,d,2"), line.sent(), "Bo's phone leaves gamepad 2");
            android.os.SystemClock.set(49_999);
            android.os.Handler.runPosted();
            T.eq(NOTHING, host.givenBack, "not before 30 s");
            android.os.SystemClock.set(50_000);
            android.os.Handler.runPosted();
            T.eq(Arrays.asList(3), host.givenBack, "player 3 goes back through the host");
            in.setAllowed(new int[]{1});                           // the host's release_slot: ROLE_UPDATE {"slot":2}
            T.eq(NOTHING, line.sent(), "Ana plays on untouched");
            T.eq(2, in.seatNow(0), "Ana is still player 2");
        } finally { android.os.SystemClock.set(-1); }
    }

    public static void testNobodyHereKeepsTheSeatTheHostGave() throws Exception {
        try {
            Line line = new Line();
            Host host = new Host();
            StreamInput in = guest(line, host, 10_000, 1, 2);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            android.os.SystemClock.set(20_000);
            in.externalGone(0);
            in.externalGone(1);
            android.os.SystemClock.set(60_000);
            android.os.Handler.runPosted();
            T.eq(Arrays.asList(3), host.givenBack, "player 3 goes; player 2, our seat, stays");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** A host that skips the ask (an older app, RomM's web player): three asks, then a minute's wait. */
    public static void testAHostThatNeverAnswersIsAskedAgainOnlyAMinuteLater() throws Exception {
        try {
            Line line = new Line();
            Host host = new Host();
            StreamInput in = guest(line, host, 10_000, 1);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            T.no(in.claimAnswer(1), "the first ask");
            android.os.SystemClock.set(13_000);
            android.os.Handler.runPosted();
            T.eq(2, host.asks.size(), "asked again 3 s later");
            T.no(in.claimAnswer(1), "the second");
            android.os.SystemClock.set(16_000);
            android.os.Handler.runPosted();
            T.eq(3, host.asks.size(), "and again");
            T.yes(in.claimAnswer(1), "three without an answer: the event log says why Bo waits");
            android.os.SystemClock.set(70_000);
            android.os.Handler.runPosted();
            T.eq(3, host.asks.size(), "nothing for a minute");
            T.eq(0, in.seatNow(1), "Bo still waits");
            android.os.SystemClock.set(76_000);
            android.os.Handler.runPosted();
            T.eq(4, host.asks.size(), "then asked again");
        } finally { android.os.SystemClock.set(-1); }
    }

    /** The host has no slot (all four held, or the game takes no more): a minute's rest, unless someone frees one. */
    public static void testTheHostsNoneWaitsUntilASeatComesFree() throws Exception {
        try {
            Line line = new Line();
            Host host = new Host();
            StreamInput in = guest(line, host, 10_000, 1);
            in.externalConnect(0, "Ana");
            in.externalConnect(1, "Bo");
            in.claimAnswer(1);
            in.claimAnswer(0);                                     // SEAT_NONE from the host
            android.os.SystemClock.set(20_000);
            in.roomChanged();
            T.eq(1, host.asks.size(), "no ask after the host said none");
            in.seatFreed();                                        // someone in the room left
            in.roomChanged();
            T.eq(2, host.asks.size(), "asked again at once");
        } finally { android.os.SystemClock.set(-1); }
    }
}
