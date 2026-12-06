package com.yosemite.arcade;

import java.lang.ref.WeakReference;

/**
 * Which screen holds the game keeper (PartyService.holdGame): the one that held last, a game screen or a controller
 * screen. Only it may count the player away or back, or let go; a screen left behind (its own 2-minute wait still
 * running) can't drop a newer screen's game. Weak, so a screen that is gone counts as no owner and anyone may let go
 * then. Plain Java (the unit tests read it).
 */
final class KeeperOwner {

    private WeakReference<Object> who;

    /** who holds the keeper from now on (it took it over from whoever held it before). */
    synchronized void take(Object w) { who = w == null ? null : new WeakReference<>(w); }

    /** Nobody holds it. */
    synchronized void clear() { who = null; }

    /** Whether w is the screen that holds it. */
    synchronized boolean is(Object w) { return w != null && held() == w; }

    /** Whether w may change it: its owner, or anyone when there is none (never held, let go, or the screen is gone). */
    synchronized boolean mayChange(Object w) {
        Object h = held();
        return h == null || h == w;
    }

    private Object held() { return who == null ? null : who.get(); }
}
