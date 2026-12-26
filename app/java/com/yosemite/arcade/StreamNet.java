package com.yosemite.arcade;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;

/**
 * Android's default network during a phone or tablet's game (a TV never watches, rule 16): each change reaches the
 * game screen on the main thread (StreamActivity.networkChanged / networkLost), which decides whether its stream moves
 * (NetSwitch). One per game screen, from its onCreate to its onDestroy. Its questions to the system are binder calls,
 * never network traffic, so they are fine on the main thread.
 */
final class StreamNet extends ConnectivityManager.NetworkCallback {
    private final StreamActivity a;
    private final ConnectivityManager cm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean on;
    private boolean registered;

    StreamNet(StreamActivity a) {
        this.a = a;
        cm = (ConnectivityManager) a.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    void start() {
        try {
            cm.registerDefaultNetworkCallback(this); // (API 24; the Handler overload is 26)
            registered = true;
            on = true;
        } catch (RuntimeException e) {
            DebugLog.add(a, DebugLog.NETWORK, "Native stream: network changes not watched (" + e + ")");
        }
    }

    void stop() {
        on = false;
        main.removeCallbacksAndMessages(null);
        if (registered) try { cm.unregisterNetworkCallback(this); } catch (RuntimeException ignored) { }
        registered = false;
    }

    /** A new default network (also the one there at start, which the screen ignores before its first connect). */
    @Override public void onAvailable(Network n) { main.post(() -> { if (on) a.netMove.networkChanged(n); }); }

    /** The default network went, with none to take its place. */
    @Override public void onLost(Network n) { main.post(() -> { if (on) a.netMove.networkLost(n); }); }

    /** The default network now (null: none). */
    Network now() {
        try { return cm.getActiveNetwork(); } catch (RuntimeException e) { return null; }
    }

    /** That network is still up (the default or not). */
    boolean present(Network n) {
        try { return n != null && cm.getNetworkCapabilities(n) != null; } catch (RuntimeException e) { return false; }
    }

    /** A network's kind in words (NetState.kind): Wi-Fi, mobile data, ... "no network" for none. */
    String kind(Network n) { return NetState.on(a, n).kind(); }
}
