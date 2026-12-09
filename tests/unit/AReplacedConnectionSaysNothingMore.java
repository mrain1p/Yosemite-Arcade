package com.yosemite.arcade;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * WsSlot, the one rule for retiring a websocket connection (review 2026-12-08, stream-pipeline K16): a new connection
 * closes the one before, and only the current one's events reach the owner, each saying which socket it came from.
 * (A connection to no address ends at once on its own reading thread, like any that can't be made.)
 */
public final class AReplacedConnectionSaysNothingMore {

    private static final class Heard implements WsSlot.Listener {
        final LinkedBlockingQueue<Object[]> ends = new LinkedBlockingQueue<>();
        @Override public void onText(SelkiesSocket from, String text) { }
        @Override public void onClosed(SelkiesSocket from, String why) { ends.add(new Object[] { from, why }); }
        Object[] next(long ms) throws InterruptedException { return ends.poll(ms, TimeUnit.MILLISECONDS); }
    }

    private static void connect(SelkiesSocket s) { s.connect((WsRoute) null, "/x", new String[0]); }

    public static void testTheCurrentConnectionsEndReachesItsOwnerSayingWhich() throws Exception {
        WsSlot slot = new WsSlot();
        Heard h = new Heard();
        SelkiesSocket s = slot.open(h);
        connect(s);
        Object[] end = h.next(5000);
        T.yes(end != null, "its end arrives");
        T.yes(end[0] == s, "from this connection");
        T.eq("no address", end[1], "with why");
        T.yes(slot.current(s), "it stays the slot's until replaced or closed");
    }

    public static void testANewConnectionClosesTheOneBefore() throws Exception {
        WsSlot slot = new WsSlot();
        Heard h = new Heard();
        SelkiesSocket old = slot.open(h);
        SelkiesSocket now = slot.open(h);
        T.no(slot.current(old), "the old one is not the slot's");
        T.yes(slot.current(now), "the new one is");
        T.yes(slot.socket() == now, "and is the one to send on");
        T.no(old.sendBinary(new byte[1]), "the old one is closed: it takes nothing more to send");
        connect(old);
        connect(now);
        Object[] end = h.next(5000);
        T.yes(end != null && end[0] == now, "the new one's end arrives");
        T.eq(null, h.next(300), "the old one's never does");
    }

    public static void testAClosedSlotHearsNothing() throws Exception {
        WsSlot slot = new WsSlot();
        Heard h = new Heard();
        SelkiesSocket s = slot.open(h);
        slot.close();
        T.eq(null, slot.socket(), "no connection now");
        T.no(slot.current(s), "the closed one is not current");
        connect(s);
        T.eq(null, h.next(300), "and its end says nothing");
    }
}
