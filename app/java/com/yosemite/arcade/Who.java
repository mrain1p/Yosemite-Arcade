package com.yosemite.arcade;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/**
 * Who is here: the one home for "the person, or the server, on this device changed".
 *
 * The app keeps a good deal in memory between screens (covers' facts by game id, who is playing, the hangout,
 * favourites, the server card), and only a profile switch starts a new process. Every other change comes through
 * here, so nothing of the last person or the last server is shown to, or acted on for, the next:
 *   server(...)   another server is the one in use (Settings, Add a server, Remove a server, first-run setup)
 *   person(...)   another person on the same server (a sign-in, a sign-out, a sync that found someone else)
 * A game id means nothing on another server, and a list of favourites is one person's: anything new that is
 * kept by id or by person belongs in forgetKept().
 */
final class Who {
    private Who() { }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /**
     * Makes a server the one in use (id null: whichever the store says now, after a removal). Its own sign-in is
     * picked up, what was kept of the last server is forgotten and the hangout moves to it. Nothing when it is in
     * use already. On the main thread.
     */
    static void server(Context c, Store store, String id) {
        Store.Server was = store.active();
        if (id != null) store.setActive(id);
        Store.Server now = store.active();
        if (was != null && now != null && was.id.equals(now.id) && id != null) return;
        Auth.load(c);
        forgetKept();
        Hangout.server(now == null ? null : Library.known(now)); // the hangout is that server's
    }

    /**
     * Another person on the server in use, or nobody (signedOut). What was kept of the last one is forgotten and
     * the hangout, which carries a name, is left and come back to as whoever is signed in now. From any thread.
     */
    static void person(boolean signedOut) {
        if (Looper.myLooper() == Looper.getMainLooper()) forgetKept();
        else MAIN.post(Who::forgetKept);
        Hangout.whoChanged(signedOut);
    }

    /** Everything kept in memory by game id, by person or by server. On the main thread. */
    static void forgetKept() {
        Presence.forgetMe();
        QuickActions.forget(); // (and the favourites)
        SettingsKit.forget();
        HomeFeed.forgetAll();
        TogetherData.forget();
        PlayingWatch.forget();
        SearchFilters.forget();
        Outbox.whoChanged(); // (the next person's waiting messages go when their people are on)
    }
}
