package com.yosemite.arcade;

import android.app.Activity;

import org.json.JSONObject;

/**
 * The small check of the server in use that Settings shows (the server card, the Connection card, the RomM version
 * under Updates & about): how quickly each address answers, who is signed in, how many consoles and games. One check
 * at a time, kept for 20 s; the Settings screen in front hears when it ends.
 */
final class ServerCheck {

    private ServerCheck() { }

    /** The last check of the active server. */
    static final class Status {
        String serverId;
        long checkedAt;
        int homeMs = -1, awayMs = -1;   // -1: didn't answer (or not set)
        String version = "";
        String user, role;              // null: not signed in (or unknown)
        boolean meKnown;
        int consoles = -1, games = -1;
        boolean running;
    }

    private static volatile Status last;

    /** A server was edited or removed, or someone else signed in: the next look asks again. */
    static void forget() {
        last = null;
    }

    static Status status(Store.Server s) {
        Status st = last;
        return st != null && s != null && s.id.equals(st.serverId) ? st : null;
    }

    // who hears when a check ends: always the screen that asked last (a check started by a screen that has since
    // closed still reaches the one showing now)
    private static volatile java.lang.ref.WeakReference<Activity> doneAt;
    private static volatile Runnable doneRun;

    /** Checks the server again in the background (at most every 20 s); done runs on the main thread. */
    static void refresh(final Activity a, final Store.Server s, final Runnable done) {
        if (s == null) return;
        doneAt = new java.lang.ref.WeakReference<>(a);
        doneRun = done;
        Status had = status(s);
        if (had != null && (had.running || System.currentTimeMillis() - had.checkedAt < 20_000)) return;
        final Status st = new Status();
        st.serverId = s.id;
        st.running = true;
        if (had != null) { // keep showing the last numbers while asking again
            st.homeMs = had.homeMs; st.awayMs = had.awayMs; st.version = had.version; st.user = had.user; st.role = had.role;
            st.meKnown = had.meKnown; st.consoles = had.consoles; st.games = had.games; st.checkedAt = had.checkedAt;
        }
        last = st;
        Work.SOON.execute(() -> {
            try {
                String[] version = {""};
                int home = s.local == null ? -1 : timed(s.local, version);
                int away = s.remote == null ? -1 : timed(s.remote, version);
                st.homeMs = home;
                st.awayMs = away;
                if (!version[0].isEmpty()) st.version = version[0];
                String base = home >= 0 || away >= 0 ? Library.base(s) : null;
                if (base != null) {
                    RommApi.Reply me = RommApi.get(base + "/api/users/me");
                    st.meKnown = me.code > 0;
                    JSONObject o = me.code == 200 ? me.json() : null;
                    st.user = o == null ? null : o.optString("username", null);
                    st.role = o == null ? null : o.optString("role", null);
                    JSONObject stats = Library.json(base + "/api/stats");
                    if (stats != null) {
                        st.consoles = stats.optInt("PLATFORMS", -1);
                        st.games = stats.optInt("ROMS", -1);
                    }
                }
            } catch (Exception e) {
                // what was learned stays; the card shows the rest as unknown
                DebugLog.add(a, DebugLog.ERROR, "Server check stopped part way: " + e);
            } finally {
                st.checkedAt = System.currentTimeMillis();
                st.running = false; // never stuck "running": the next look can ask again
            }
            java.lang.ref.WeakReference<Activity> ref = doneAt;
            final Activity to = ref == null ? null : ref.get();
            final Runnable run = doneRun;
            if (to != null && run != null) to.runOnUiThread(() -> { if (Ui.alive(to)) run.run(); });
        });
    }

    /** How long the address takes to answer RomM's heartbeat (after a first call that opens the connection), or -1. */
    private static int timed(String base, String[] version) {
        Romm.Probe p = Romm.probe(base, 3000);
        if (!p.isRomm) return -1;
        if (version != null && version[0].isEmpty()) version[0] = p.version;
        long t = android.os.SystemClock.elapsedRealtime();
        Romm.Probe q = Romm.probe(base, 3000);
        int ms = (int) (android.os.SystemClock.elapsedRealtime() - t);
        return q.isRomm ? Math.max(1, ms) : -1;
    }
}
