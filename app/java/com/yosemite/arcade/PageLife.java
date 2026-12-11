package com.yosemite.arcade;

import android.os.Bundle;

/**
 * Where the website view's page is in its life, as one state (plain Java; the main thread only). It was ten loose
 * fields that each place re-checked in its own subset (review 2026-12-08, WL-C3).
 *
 * <pre>
 *   CONNECTING --connected--> LIVE --recycling(kept)--> RECYCLING --processGone--> LIVE (rebuilt on its history)
 *                              |  --parking(kept, url)-> PARKING --processGone / parked--> PARKED --unpark--> LIVE
 * </pre>
 * Beside the phase, two things wait for a safe moment (no menu up, no game running): a restart of the page process
 * after an in-browser game ({@link #gameEnded}), which also applies a waiting rebuild, and a rebuild for changed
 * settings ({@link #settingChanged}). {@link #settle} says which one is next. The route the library asked for waits
 * here too until there is a page to open it on.
 */
final class PageLife {

    enum Phase { CONNECTING, LIVE, RECYCLING, PARKING, PARKED }

    /** What to do now that it is safe: restart the page process, rebuild the view, or nothing. */
    enum Next { NOTHING, RECYCLE, REBUILD }

    /** How the page process came to end: parked for a stream, restarted after a game, or a crash. */
    enum Gone { PARKED, RECYCLED, CRASHED }

    private Phase phase = Phase.LIVE;
    private boolean recycleDue, rebuildDue;
    private int builtRevision = -1;
    /** The page's history kept over a restart or while parked (null: none to restore). */
    private Bundle kept;
    private String parkedUrl;
    private String pendingRoute, routeAsked;

    Phase phase() { return phase; }

    // ---- connecting and building -----------------------------------------------------------------

    void connecting() { phase = Phase.CONNECTING; }

    boolean isConnecting() { return phase == Phase.CONNECTING; }

    /** A view was built with the settings at this revision: nothing waits for a rebuild any more. */
    void built(int revision) {
        if (phase == Phase.CONNECTING) phase = Phase.LIVE;
        builtRevision = revision;
        rebuildDue = false;
    }

    /** Settings or servers changed since the view was built (and no connection is under way that will build it). */
    boolean stale(int revision) { return phase != Phase.CONNECTING && builtRevision != revision; }

    /** Settings changed: the server's view must be built again from scratch (connect). */
    void forget() { builtRevision = -1; }

    // ---- waiting for a safe moment -------------------------------------------------------------------

    /** A setting the view is built with changed (Quick settings, or while a game ran). */
    void settingChanged() { rebuildDue = true; }

    boolean rebuildDue() { return rebuildDue; }

    /** An in-browser game ended on RomM's pages: its page process is restarted once it is safe. */
    void gameEnded() { recycleDue = true; }

    boolean recycleDue() { return recycleDue; }

    /** The restart is being done: no longer due. True when it was. */
    boolean takeRecycle() {
        boolean was = recycleDue;
        recycleDue = false;
        return was;
    }

    /**
     * What to do next, now that it is safe or not (safe: no menu over the page, no game on it). A restart comes first:
     * the new process is built with the current settings, so it applies a waiting rebuild too.
     */
    Next settle(boolean safe) {
        if (!safe) return Next.NOTHING;
        if (recycleDue) return Next.RECYCLE;
        if (rebuildDue) return Next.REBUILD;
        return Next.NOTHING;
    }

    // ---- the page process ended on purpose ----------------------------------------------------------

    /** The page process is being ended after a game; its history comes back on the new view. */
    void recycling(Bundle history) {
        phase = Phase.RECYCLING;
        kept = empty(history) ? null : history;
    }

    /** The page steps aside while a native stream plays: its history and address, kept for coming back. */
    void parking(Bundle history, String url) {
        phase = Phase.PARKING;
        kept = empty(history) ? null : history;
        parkedUrl = url;
    }

    boolean isParked() { return phase == Phase.PARKED; }

    /** The address the parked page was on (null: none parked). */
    String parkedUrl() { return phase == Phase.PARKED ? parkedUrl : null; }

    /**
     * The page process ended: what that was. Also called when a process the app meant to end couldn't be (an older
     * WebView, another web view sharing it): the view is replaced all the same, so it comes to the same.
     */
    Gone processGone() {
        if (phase == Phase.PARKING) { phase = Phase.PARKED; return Gone.PARKED; }
        if (phase == Phase.RECYCLING) { phase = Phase.LIVE; return Gone.RECYCLED; }
        return Gone.CRASHED;
    }

    /** The history kept over a restart or a park, handed over once (null: none). */
    Bundle takeKept() {
        Bundle k = kept;
        kept = null;
        return k;
    }

    /** Coming back from a park: the page is built again (on {@link #takeKept} at the parked address). */
    String unpark() {
        String url = parkedUrl;
        parkedUrl = null;
        if (phase == Phase.PARKED) phase = Phase.LIVE;
        return url;
    }

    /** A parked page that won't come back (another server came into use meanwhile). */
    void dropParked() {
        kept = null;
        parkedUrl = null;
        if (phase == Phase.PARKED) phase = Phase.LIVE;
    }

    // ---- the route the library asked for -------------------------------------------------------------

    /** A route to open once there is a page (the first load, or after connecting). */
    void routeLater(String route) { pendingRoute = route; }

    /** The route waiting for a page, left waiting. */
    String route() { return pendingRoute; }

    /** The route waiting for a page, handed over once. */
    String takeRoute() {
        String r = pendingRoute;
        pendingRoute = null;
        return r;
    }

    /** The route onNewIntent just opened: the resume that follows builds straight onto it if it rebuilds. */
    void asked(String route) { routeAsked = route; }

    /** That route, handed over once (onResume forgets it either way). */
    String takeAsked() {
        String r = routeAsked;
        routeAsked = null;
        return r;
    }

    private static boolean empty(Bundle b) { return b == null || b.isEmpty(); }
}
