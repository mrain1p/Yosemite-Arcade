package com.yosemite.arcade;

/**
 * A phone or tablet's network changes during a game, one per StreamActivity: the stream follows Android's default
 * network (StreamNet tells it of each change; NetSwitch decides when a move is due). Onto Wi-Fi or a cable once it
 * settled; onto mobile data only once the old network stops delivering or goes. The game's room follows the stream.
 * A TV never watches its network (rule 16), so nothing here runs on one. Main thread.
 */
final class StreamNetMove {
    private StreamActivity a; // (not final: a listener below is made before the constructor sets this, and reads it only when it runs)

    StreamNetMove(StreamActivity a) { this.a = a; }

    /** The network the latest connect went out on (null: a TV, or no default then). Main thread. */
    android.net.Network linkNetwork;
    /** The network a move waits to settle on (settleMove), null: none. Main thread. */
    private android.net.Network settleTo;
    /** When the stream moves to a new default network (NetSwitch). Main thread. */
    private final NetSwitch netSwitch = new NetSwitch();
    boolean stallWatching;
    /** The kind of network the stall watch stays on (a network that went says "no network" by then). Main thread. */
    String stallFromKind;

    /**
     * Android has a new default network (StreamNet: a phone or tablet only). Main thread. When it isn't the one the
     * stream's connection was made on, the stream moves onto it, and the game's room with it: onto Wi-Fi or a cable
     * once it settled; onto mobile data while the old network is still there only once that stops delivering
     * (stallWatch) or goes (onClosed), and never while stepped away without the picture. A move that settles comes no
     * sooner than NetSwitch.GAP_MS after the last one; a move off a stalled or gone connection goes at once (waiting
     * would freeze the game). A stream between tries tries again on it at once. A Wi-Fi that Android keeps as the
     * default while it carries nothing is still only noticed after the connection's 15 s of silence.
     */
    void networkChanged(android.net.Network n) {
        if (a.link.socket() == null) return; // no connect yet (the claim, the launch): the first one goes out on the default by itself
        if (a.game.ending() || a.game.endedByRomm() || a.gameOver.over() || a.phase() == StreamPhase.PROBLEM) return;
        a.main.removeCallbacks(settleMove);
        stopStallWatch();
        settleTo = null;
        android.net.Network on = linkNetwork;
        if (n.equals(on)) {
            if (a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Native stream: back on " + a.net.kind(n) + ", the network the stream uses");
            return;
        }
        String from = on == null ? "no network" : a.net.kind(on), to = a.net.kind(n);
        a.work.post(() -> { if (!a.game.ending()) a.apiElsewhere(); }); // the heartbeat, save and quit and the hangout go where RomM answers from here
        if (!a.linkUp) { retryOn(to); return; } // between tries, waiting for a network, or a try under way on the old one
        boolean ontoMobile = "mobile data".equals(to);
        if (ontoMobile && a.net.present(on)) { // the old network is still up: move only once it stops delivering
            if (a.away() && !a.stepAway.watching()) { // (coming back reconnects anyway, on the default then)
                if (a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Native stream: mobile data took over from " + from + " while away: staying until back");
                return;
            }
            DebugLog.add(a, DebugLog.EVENT, "Native stream: mobile data took over from " + from + "; the stream stays on " + from + " while it still delivers");
            SelkiesSocket s = a.link.socket();
            netSwitch.watchFrom(s == null ? -1 : s.bytesIn, android.os.SystemClock.uptimeMillis());
            stallFromKind = from;
            stallWatching = true;
            a.main.postDelayed(stallWatch, 250);
            return;
        }
        long now = android.os.SystemClock.uptimeMillis(), gap = netSwitch.waitBeforeMove(now), settle = NetSwitch.settle(ontoMobile);
        if (gap > settle && a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Native stream: a network change "
                + (NetSwitch.GAP_MS - gap) / 1000 + " s after the last one: waiting " + (gap + 999) / 1000 + " s more");
        settleTo = n;
        a.main.postDelayed(settleMove, Math.max(settle, gap));
    }

    /**
     * The default network went with none in its place (StreamNet). Its sockets went with it, so onClosed's ladder runs
     * (waiting for a network: Reach.offline). Main thread.
     */
    void networkLost(android.net.Network n) {
        if (n.equals(settleTo)) { a.main.removeCallbacks(settleMove); settleTo = null; }
    }

    /** The new default network has settled: the stream moves onto it, unless it changed back meanwhile. */
    private final Runnable settleMove = () -> {
        android.net.Network n = settleTo, d = a.net.now();
        settleTo = null;
        if (n == null) return;
        String stay = a.game.ending() ? "the game is ending" : n.equals(linkNetwork) ? "the stream is on " + a.net.kind(n) + " already"
                : !n.equals(d) ? "the default network changed again (now " + a.net.kind(d) + ")" : null;
        if (stay != null) {
            if (a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Native stream: no network move: " + stay);
            return;
        }
        if (!a.linkUp) { retryOn(a.net.kind(n)); return; } // (the old network's connection dropped meanwhile)
        moveNetwork(a.net.kind(linkNetwork), a.net.kind(n), "");
    };

    /**
     * Every 250 ms while mobile data is the default and the stream still on the old network: the stream moves once
     * that stops delivering (NetSwitch.stalled). Stops when the old one is the default again, its connection drops, or
     * the stream connects again (connect: linkNetwork stays the watch's own network meanwhile).
     */
    private final Runnable stallWatch = new Runnable() {
        @Override public void run() {
            if (!stallWatching) return;
            android.net.Network d = a.net.now();
            if (a.game.ending() || !a.linkUp || d == null || d.equals(linkNetwork) || (a.away() && !a.stepAway.watching())) {
                stopStallWatch();
                if (d != null && d.equals(linkNetwork) && a.store.debug())
                    DebugLog.add(a, DebugLog.EVENT, "Native stream: back on " + a.net.kind(d) + ", staying");
                return;
            }
            SelkiesSocket s = a.link.socket();
            long seen = a.lastVideoAt, sincePic = seen == 0 ? 0 : (System.nanoTime() - seen) / 1_000_000;
            // a picture is expected only from an emulator that draws every frame (ScummVM sends none on a still scene)
            boolean pic = (!a.away() || a.stepAway.watching()) && EmulatorStop.drawsEveryFrame(a.session.emulator);
            if (s != null && netSwitch.stalled(s.bytesIn, android.os.SystemClock.uptimeMillis(), sincePic, pic)) {
                stopStallWatch();
                String from = a.net.kind(linkNetwork);
                moveNetwork(from, "mobile data", pic && sincePic >= NetSwitch.NO_PICTURE_MS ? ": no picture came on " + from + " for 3 s"
                        : ": nothing came on " + from + " for 1 s");
            } else a.main.postDelayed(this, 250);
        }
    };

    void stopStallWatch() {
        stallWatching = false;
        a.main.removeCallbacks(stallWatch);
    }

    /** A new default network while the stream is between tries: the next try goes now, on it; and the room's. Main thread. */
    private void retryOn(String to) {
        DebugLog.add(a, DebugLog.EVENT, "Native stream: " + to + " came up while reconnecting: trying on it now");
        a.reconnects = 0;
        a.main.removeCallbacks(a.connectTask);
        { WsRoute w = a.route; if (w != null) w.networkChanged("mobile data".equals(to)); } // (home Wi-Fi again: the home route again)
        a.connect();
        RoomLink r = a.party.room;
        if (r != null) r.networkMoved(to, false);
    }

    /**
     * The stream moves onto the default network now: reconnectNow's teardown without its full-screen "Reconnecting…"
     * (the picture is back in a moment; one that doesn't come goes through onClosed's ladder), and the game's room
     * follows. A phone says so while playing, only when the kind of network changed. Main thread.
     */
    void moveNetwork(String from, String to, String why) {
        SelkiesSocket s = a.link.socket();
        if (s == null || a.game.ending()) return;
        netSwitch.moved(android.os.SystemClock.uptimeMillis());
        DebugLog.add(a, DebugLog.EVENT, "Native stream: the network changed (" + from + " to " + to + ")" + why + ": reconnecting on " + to + " now");
        { WsRoute w = a.route; if (w != null) w.networkChanged("mobile data".equals(to)); }
        a.pads.setDirect(null);
        a.outage.mark(System.nanoTime());
        s.close(); // (it stays in the slot, closed, until connect replaces it)
        a.newAudio();
        a.reconnects = 0;
        a.offlineSince = 0;
        a.outage.fresh();
        a.main.removeCallbacks(a.connectTask);
        a.connect(); // at once: the new network is already the validated default
        RoomLink r = a.party.room;
        if (r != null) r.networkMoved(to, true);
        if (a.game.ran() && !a.away() && !from.equals(to) && a.notes != null) {
            String w = "mobile data".equals(to) ? "Switched to mobile data" : "Wi-Fi".equals(to) ? "Switched to Wi-Fi" : null;
            if (w != null) a.notes.notice(w, 3000, "network");
        }
    }
}
