package com.yosemite.arcade;

import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * The TV serves its phone page to the room. A phone that opened connections and said nothing held them all, and the
 * other phones waited (0.27.77). Lan.Doors gives each address a share and the page a total; Lan.readHead drops a
 * connection whose first byte doesn't come.
 */
public final class OnePhoneCannotTakeEveryPlaceOnTheTvsPage {

    public static void testOneAddressGetsItsShareAndNoMore() {
        Lan.Doors doors = new Lan.Doors(8, 24);
        for (int i = 0; i < 8; i++) T.yes(doors.in("10.0.0.5") != null, "place " + (i + 1) + " of its 8");
        T.yes(doors.in("10.0.0.5") == null, "a ninth from the same phone is turned away");
        T.yes(doors.in("10.0.0.6") != null, "another phone still gets in");
    }

    public static void testThePageHasATotal() {
        Lan.Doors doors = new Lan.Doors(8, 24);
        Lan.Doors.Pass last = null;
        for (int i = 0; i < 24; i++) last = doors.in("10.0.0." + (i % 6));
        T.yes(last != null, "24 from six phones fit");
        T.yes(doors.in("10.0.0.99") == null, "the 25th waits, whoever it is");
        last.out();
        last.out(); // (handed back twice: counted once)
        T.yes(doors.in("10.0.0.99") != null, "one left, one gets in");
        T.yes(doors.in("10.0.0.98") == null, "and only one");
    }

    public static void testAConnectionThatSaysNothingIsDropped() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress());
             Socket silent = new Socket(server.getInetAddress(), server.getLocalPort());
             Socket taken = server.accept()) {
            taken.setSoTimeout(45_000);
            InputStream in = taken.getInputStream();
            long t0 = System.currentTimeMillis();
            boolean dropped = false;
            try { Lan.readHead(taken, in, 8192); } catch (SocketTimeoutException e) { dropped = true; }
            long took = System.currentTimeMillis() - t0;
            T.yes(dropped, "no first byte: given up on");
            T.yes(took >= Lan.FIRST_BYTE_MS - 200 && took < Lan.FIRST_BYTE_MS + 4000, "after about " + Lan.FIRST_BYTE_MS + " ms (took " + took + ")");
        }
    }

    public static void testAConnectionThatSpeaksIsReadAndKeepsItsOwnPatience() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress());
             Socket phone = new Socket(server.getInetAddress(), server.getLocalPort());
             Socket taken = server.accept()) {
            taken.setSoTimeout(45_000);
            phone.getOutputStream().write("GET / HTTP/1.1\r\nHost: tv\r\n\r\n".getBytes("UTF-8"));
            phone.getOutputStream().flush();
            String head = Lan.readHead(taken, taken.getInputStream(), 8192);
            T.yes(head != null && head.startsWith("GET / HTTP/1.1"), "the request is read");
            T.eq(45_000, taken.getSoTimeout(), "the short wait was for the first byte only");
        }
    }
}
