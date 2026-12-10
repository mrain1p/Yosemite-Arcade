package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;

/**
 * A pad's mouse wheel (buttons 8 up, 16 down, as phone.html sends them in direct mode) reaches the seat on every
 * path. Review C12 (2026-12-08): the TV's phones, a controller-only phone's seat and the phone's own face cut the
 * mask to left, middle and right (`mask & 7`), so a wheel never arrived; no face uses the wheel yet.
 */
public final class AMouseWheelReachesTheSeat {

    private static List<String> sent(SelkiesSocket socket) throws Exception {
        Field f = SelkiesSocket.class.getDeclaredField("outbox");
        f.setAccessible(true);
        List<String> out = new ArrayList<>();
        for (Object o; (o = ((BlockingQueue<?>) f.get(socket)).poll()) != null; ) if (o instanceof String) out.add((String) o);
        return out;
    }

    public static void testTheWheelGoesOutWithItsFlag() throws Exception {
        SelkiesSocket socket = new SelkiesSocket(null);
        StreamInput in = new StreamInput(socket);
        sent(socket);
        in.mouseButtons(8 | 1);
        in.mouseButtons(16);
        in.mouseButtons(0xFF);
        T.eq("[m2,0,0,9,1, m2,0,0,16,1, m2,0,0,31,1]", sent(socket).toString(), "wheel up with left, wheel down, then only the five buttons");
    }

    public static void testNoPathCutsTheMask() throws Exception {
        for (String f : new String[]{"PadSeat.java", "StreamParty.java", "StreamTouchPad.java"}) {
            String src = new String(java.nio.file.Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + f).toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            T.no(src.contains("mouseButtons(mask & 7)"), f + " hands the whole mask on");
        }
        LanWords.Said b = LanWords.Said.read(LanWords.mouseButtons(16));
        T.eq(16, b.i, "a phone on the TV's Wi-Fi says the wheel too");
    }
}
