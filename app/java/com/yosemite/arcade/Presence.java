package com.yosemite.arcade;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * RomM's "who is playing what" (its activity feature), read side.
 *
 * RomM itself announces every streamed game to the other people on the server (handler/streaming/lifecycle), and
 * its web page announces in-browser games. So this app sends nothing of its own: it reads the list of everyone
 * playing right now, and listens on RomM's live socket, which says so the moment someone starts or stops. The
 * socket is only the nudge to ask RomM again, so nothing breaks when it is unavailable (the 40 second check stays).
 * (Privacy: in-browser games are kept quiet in tv.js unless the user switched sharing on; streams can't be hidden
 * from here, RomM has no per-user setting for it.)
 */
final class Presence {

    private Presence() { }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // ---- who else is playing -----------------------------------------------------------------------------

    private static volatile String meBase, meName;

    /** The signed-in user's name on this server ("" when unknown). Blocking the first time. */
    static String me(String base) {
        if (base.equals(meBase) && meName != null) return meName;
        JSONObject o = Library.json(base + "/api/users/me");
        String n = o == null ? "" : RommApi.str(o, "username");
        if (o != null) { meBase = base; meName = n; }
        return n;
    }

    /** Everyone else playing right now and sharing it, plus the games open to others. Blocking. */
    static List<LibraryActivity.Playing> everyone(String base) {
        List<LibraryActivity.Playing> out = new ArrayList<>();
        String me = me(base);
        JSONArray a = Library.array(base + "/api/activity");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optInt("rom_id") <= 0) continue;
            String who = RommApi.str(o, "username");
            if (who.equalsIgnoreCase(me)) continue; // that's us (this TV, or our own phone or handheld)
            LibraryActivity.Playing p = new LibraryActivity.Playing();
            p.host = who;
            p.game = RommApi.str(o, "rom_name");
            p.romId = o.optInt("rom_id");
            p.platform = RommApi.str(o, "platform_slug");
            p.container = "";
            if (!has(out, p)) out.add(p);
        }
        for (LibraryActivity.Playing j : LibraryActivity.playingNow(base)) { // open to others: can be joined
            LibraryActivity.Playing same = null;
            for (LibraryActivity.Playing p : out) if (p.romId == j.romId && p.host.equalsIgnoreCase(j.host)) same = p;
            if (same == null) { j.joinable = true; out.add(0, j); }
            else { same.joinable = true; same.platform = j.platform; same.container = j.container; }
        }
        return out;
    }

    private static boolean has(List<LibraryActivity.Playing> list, LibraryActivity.Playing p) {
        for (LibraryActivity.Playing x : list) if (x.romId == p.romId && x.host.equalsIgnoreCase(p.host)) return true;
        return false;
    }

    // ---- RomM's live socket (Socket.IO over a websocket): "something changed, ask again" ---------------------

    private static SelkiesSocket feed;
    private static String feedBase;
    private static Runnable onChange;
    private static int retries;
    private static final Runnable reconnect = Presence::open;

    /** Starts (or keeps) the live feed for this server. changed runs on the main thread, at most every 2 s. */
    static void listen(String base, Runnable changed) {
        onChange = changed;
        MAIN.removeCallbacks(reconnect);
        if (feed != null && base.equals(feedBase)) return;
        close();
        feedBase = base;
        retries = 0;
        open();
    }

    static void quiet() {
        onChange = null;
        MAIN.removeCallbacks(reconnect);
        close();
        feedBase = null;
    }

    private static void close() {
        SelkiesSocket f = feed;
        feed = null;
        if (f != null) f.close();
    }

    private static long lastNudge;
    private static final Runnable nudge = () -> { Runnable r = onChange; if (r != null) r.run(); };

    private static void open() {
        final String base = feedBase;
        if (base == null || onChange == null) return;
        Uri u = Uri.parse(base);
        boolean tls = "https".equals(u.getScheme());
        int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        String host = u.getHost();
        if (host == null) return;
        final SelkiesSocket[] mine = new SelkiesSocket[1];
        SelkiesSocket s = new SelkiesSocket(new SelkiesSocket.Listener() {
            @Override public void onOpen(String protocol) { }
            @Override public void onText(String t) {
                SelkiesSocket me = mine[0];
                if (me == null || feed != me) return;
                if (t.startsWith("0")) me.sendText("40");            // engine open -> join the default namespace
                else if (t.equals("2")) me.sendText("3");             // ping -> pong
                else if (t.startsWith("40")) retries = 0;             // connected
                else if (t.startsWith("42[\"activity:")) {            // someone started, is still, or stopped playing
                    long now = System.currentTimeMillis();
                    MAIN.removeCallbacks(nudge);
                    MAIN.postDelayed(nudge, now - lastNudge > 2000 ? 300 : 2000);
                    lastNudge = now;
                }
            }
            @Override public void onBinary(byte[] data, int len) { }
            @Override public void onClosed(String why) {
                if (feed != mine[0]) return;
                feed = null;
                if (onChange == null) return;
                MAIN.postDelayed(reconnect, Math.min(120_000, 5000L << Math.min(retries++, 5)));
            }
        });
        mine[0] = s;
        feed = s;
        s.silenceTimeoutMs = 90_000; // RomM pings well inside that
        s.extraHeaders = Auth.headers(base);
        s.connect(host, port, tls ? host : null, host + (u.getPort() > 0 ? ":" + u.getPort() : ""),
                "/ws/socket.io/?EIO=4&transport=websocket", new String[0], base);
    }
}
