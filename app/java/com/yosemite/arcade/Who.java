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
 * kept by id or by person belongs in forgetKept(), and a person's own setting in Prefs.PERSON.
 * Left on purpose: Lockout's recent ends (by claim, which another server never has) and ChatStore / Outbox (kept
 * per server and person already).
 */
final class Who {
    private Who() { }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /**
     * Another server from a screen that the person asked for (Add a server, an invite, Settings' server cards; rule 12):
     * never under a game of ours (Notify.game: said, not switched), and a party is asked about first (Party.askFirst),
     * then left. switched runs once s is the one in use (at once when it already is or none was); stayed (may be null)
     * when a game kept it from switching. "Stay" leaves everything as it was. Main thread.
     */
    private static java.lang.ref.WeakReference<StreamActivity> stream;
    private static java.lang.ref.WeakReference<MainActivity> page;

    /** A stream screen opened (it counts as a game until it is gone). Main thread. */
    static void streamUp(StreamActivity s) { stream = new java.lang.ref.WeakReference<>(s); }

    /** RomM's website view opened (a game while its page is a player). Main thread. */
    static void pageUp(MainActivity m) { page = new java.lang.ref.WeakReference<>(m); }

    /** A game is held on this device: a stream screen, an in-browser game, or a seat on the controller screen. */
    /** Who and where this device is now, as one word: the server in use and the person on it. Any thread. */
    static String mark(Context c) {
        Store.Server s = new Store(c).active();
        if (s == null) return "";
        String p = Profiles.activeId(c, s.id);
        return s.id + "|" + (p == null ? "" : p);
    }

    static boolean gameHere() {
        if (Notify.game() != null) return true;
        StreamActivity s = stream == null ? null : stream.get();
        if (Ui.alive(s)) return true;
        MainActivity m = page == null ? null : page.get();
        return Ui.alive(m) && m.inGameNow();
    }

    /**
     * Before anything that changes who or where this device is (a server or person switched, added or removed, sign
     * out, Reset): with a game held it says so and answers true, and nothing is changed under the game.
     */
    static boolean stillInGame(android.app.Activity a, String then) {
        if (gameHere()) {
            Toasts.show(a, "You're still in a game. Leave it first, then " + then + ".", Toasts.WARN, 5000);
            return true;
        }
        // the game's screen is gone but its save is still on its way (Save and quit that got no answer yet and is
        // tried again): a new sign-in, or the restart that follows, would end those tries and lose the save
        if (Lockout.anyEnding()) {
            Toasts.show(a, "Your game is still being saved. Wait a moment, then " + then + ".", Toasts.WARN, 5000);
            return true;
        }
        return false;
    }

    static void serverAsked(android.app.Activity a, Store store, final Store.Server s, final Runnable switched, Runnable stayed) {
        Store.Server now = store.active();
        if (now == null || now.id.equals(s.id)) {
            server(a, store, s.id);
            if (switched != null) switched.run();
            return;
        }
        if (stillInGame(a, "switch to " + s.displayName())) {
            if (stayed != null) stayed.run();
            return;
        }
        Party.askFirst(a, "Switching to " + s.displayName(), "switch", () -> {
            if (Party.in()) Party.leave();
            server(a, store, s.id);
            if (switched != null) switched.run();
        });
    }

    /**
     * Makes a server the one in use (id null: whichever the store says now, after a removal). Its own sign-in is
     * picked up, what was kept of the last server is forgotten and the hangout moves to it. Nothing when it is in
     * use already. On the main thread.
     */
    static void server(Context c, Store store, String id) {
        Store.Server was = store.active();
        if (id != null) store.setActive(id);
        // none named and none in use (the one in use was just removed): the next one saved, if any
        else if (was == null && !store.servers().isEmpty()) store.setActive(store.servers().get(0).id);
        Store.Server now = store.active();
        if (was != null && now != null && was.id.equals(now.id) && id != null) return;
        // the person's own settings (inbox, Visibility, searches) are theirs on the server left (ST-D1, TG-D4)
        Profiles.serverChanged(c, was == null ? null : was.id, now == null ? null : now.id);
        Auth.load(c);
        forgetKept();
        Library.forgetServer();
        Covers.forgetServer();
        Hangout.server(now == null ? null : Library.known(now)); // the hangout is that server's
    }

    /**
     * Another person on the server in use, or nobody (signedOut). What was kept of the last one is forgotten and
     * the hangout, which carries a name, is left and come back to as whoever is signed in now. From any thread.
     */
    static void person(boolean signedOut) {
        if (Looper.myLooper() == Looper.getMainLooper()) forgetKept();
        else MAIN.post(Who::forgetKept);
        // RomM's live feed is signed in as whoever opened it: the next screen opens it again as this person (CL-D5)
        MAIN.post(Presence::quiet);
        Hangout.whoChanged(signedOut);
    }

    /** Everything kept in memory by game id, by person or by server. On the main thread. */
    static void forgetKept() {
        Presence.forgetMe();
        Faces.forget();
        QuickActions.forget(); // (and the favourites)
        ServerCheck.forget();
        LibraryFeed.forgetAll();
        TogetherData.forget();
        PlayingWatch.forget();
        SearchFilters.forget();
        LibraryActivity.forgetLast();
        IdleScreen.forget();
        Hangout.forgetKept();
        Friends.forget(); // (friends on other servers are one person's on one server: the rooms close)
        Party.openParties.clear();
        Party.forgetOwedEnd(); // (an end owed to the last server's or person's party is not said as this one)
        Outbox.whoChanged(); // (the next person's waiting messages go when their people are on)
    }
}
