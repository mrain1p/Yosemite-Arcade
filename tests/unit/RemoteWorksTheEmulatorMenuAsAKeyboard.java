package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * In RetroArch's own menu the remote's D-pad and OK go as keyboard arrows and Return (StreamInput.remoteMenuKey).
 * Before, with a controller connected the remote's keys were dropped there (history 0.9.4), and as player 1's pad
 * its OK was the bottom face button, Cancel in that menu.
 */
public final class RemoteWorksTheEmulatorMenuAsAKeyboard {

    private static List<String> sent(SelkiesSocket socket) throws Exception {
        Field f = SelkiesSocket.class.getDeclaredField("outbox");
        f.setAccessible(true);
        List<String> out = new ArrayList<>();
        for (Object o; (o = ((LinkedBlockingQueue<?>) f.get(socket)).poll()) != null; ) if (o instanceof String) out.add((String) o);
        return out;
    }

    public static void testArrowsAndReturnGoAsKeys() throws Exception {
        SelkiesSocket socket = new SelkiesSocket(null);
        StreamInput in = new StreamInput(socket);
        in.setAllowed(new int[]{0});
        sent(socket);
        in.remoteMenuKey("down", true);
        in.remoteMenuKey("down", true);           // a second down (no repeat goes out)
        in.remoteMenuKey("down", false);
        in.remoteMenuKey("return", true);
        in.remoteMenuKey("return", false);
        in.remoteMenuKey("up", false);            // an up for a key that isn't down
        T.eq(Arrays.asList("kd,65364", "ku,65364", "kd,65293", "ku,65293"), sent(socket), "X11 Down and Return, once each");
    }

    public static void testAHeldKeyIsLetGoWhenTheMenuCloses() throws Exception {
        SelkiesSocket socket = new SelkiesSocket(null);
        StreamInput in = new StreamInput(socket);
        in.setAllowed(new int[]{0});
        sent(socket);
        in.remoteMenuKey("left", true);
        sent(socket);
        in.releaseRemote();                       // the game menu opened (or the app paused)
        T.eq(Arrays.asList("ku,65361"), sent(socket), "Left let go");
        in.releaseRemoteMenuKeys();
        T.eq(new ArrayList<String>(), sent(socket), "and only once");
    }
}
