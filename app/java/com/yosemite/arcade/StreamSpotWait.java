package com.yosemite.arcade;

import android.view.View;

/**
 * No free spot: every console that runs this game is being played (RomM answered the start with "busy" for a game
 * that isn't ours), one per StreamActivity. Nothing is wrong: the page says a spot frees up when someone quits, names
 * what holds the consoles as far as the app knows (ClaimAnswer.holders: the game RomM's answer names, and who RomM's
 * activity says plays it, never someone hidden), and offers to wait for one. "Wait for a free spot" asks the same
 * start again every EVERY_MS for up to WAIT_MS while the page is in front; nothing is claimed meanwhile, so Back leaves
 * nothing behind, and a look that gets a spot after the waiting was stopped gives it straight back (came). Whether it
 * waits is the game's phase (GamePhase.waitForSpot). Main thread unless said.
 */
final class StreamSpotWait {
    /** Waiting for a free spot looks again this often, for at most this long. */
    private static final long EVERY_MS = 10_000, WAIT_MS = 30 * 60_000L;

    private final StreamActivity a;
    private volatile long from;  // when the waiting began (elapsedRealtime ms)
    private Runnable again;      // the start to ask again (it runs on the work thread)
    private Runnable posted;     // the look that waits on the work thread now, or null
    private String held = "";    // what holds the consoles, as the last look found it
    /**
     * The waiting was stopped (Stop waiting, the app went behind, half an hour passed) and nothing was started since:
     * a look still on its way that gets a spot gives it back (came).
     */
    private volatile boolean stopped;

    StreamSpotWait(StreamActivity a) { this.a = a; }

    /**
     * The start found no free spot. holders: what holds the consoles, one line ("" says nothing). again: the same
     * start, for the work thread. While waiting it is asked every EVERY_MS; each "still busy" comes back here. A game of
     * our own found on the way still gets its own page.
     */
    void none(boolean draining, String holders, Runnable again) {
        if (!Ui.alive(a) || a.game.ending()) return;
        this.again = again;
        held = holders == null ? "" : holders;
        if (a.game.waitingForSpot()) {
            boolean over = android.os.SystemClock.elapsedRealtime() - from >= WAIT_MS;
            if (a.inFront && !over) { // still none: look again soon
                if (!a.launch.showingProblem()) showWaiting(); // (a question on the way took the page: it is back)
                lookLater();
                return;
            }
            a.game.stopWaiting(); // the app went behind, or half an hour passed: the page with the choices again
            stopped = true;
            DebugLog.add(a, DebugLog.EVENT, "Native stream: stopped waiting for a free spot (" + (over ? "30 minutes" : "the app is behind") + ")");
        }
        String what = a.platformName.isEmpty() ? "this game" : a.platformName + " games";
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        labels.add("Wait for a free spot");
        actions.add(this::start);
        labels.add("Pick another game");
        actions.add(a::pickAnother);
        if (a.romJson != null && Library.worksOnThisTv(StreamActivity.str(a.romJson, "platform_slug"))) {
            labels.add("Play on " + Device.here(a) + " instead");
            actions.add(a::playOnTvInstead);
        }
        labels.add("Back");
        actions.add(a::leave);
        a.launch.setVisibility(View.VISIBLE);
        a.statsShown();
        a.launch.showProblem("No free spot right now", draining
                        ? "A game that just ended is still shutting down on your server. A spot frees up in a moment."
                        : "Everything on your server that runs " + what + " is being played. Nothing is wrong: a spot frees up when someone quits."
                                + (held.isEmpty() ? "" : "\n" + held),
                labels.toArray(new String[0]), actions.toArray(new Runnable[0]));
    }

    /**
     * The start got a console (work thread). False: the waiting had been stopped while this look was on its way, and
     * the spot is given back. Waiting for it: the loading page again, and the start goes on.
     */
    /** "Stop waiting" was pressed and no new wait began. */
    boolean stopped() { return stopped; }

    boolean came() {
        if (stopped) { // nobody asked for the spot any more
            DebugLog.add(a, DebugLog.EVENT, "Native stream: a spot came free after the waiting was stopped, given back");
            a.endLateClaim(); // (the one way a claim is given back: asked again until answered, review L17)
            return false;
        }
        if (a.game.waitingForSpot()) {
            a.game.stopWaiting();
            DebugLog.add(a, DebugLog.EVENT, "Native stream: a spot is free after " + (android.os.SystemClock.elapsedRealtime() - from) / 1000 + " s of waiting");
            a.main.post(() -> {
                if (!Ui.alive(a) || a.game.ending()) return;
                a.launch.step(0, null);
                UiSounds.popup(a, true);
                Overlays.notice(a, a.root, "A spot is free: starting " + (a.gameName.isEmpty() ? "your game" : a.gameName));
            });
        }
        return true;
    }

    /** "Wait for a free spot": the page says it is waiting, and the start is asked again until it goes through. */
    private void start() {
        if (again == null || a.game.ending() || !Ui.alive(a)) return;
        a.game.waitForSpot();
        stopped = false;
        from = android.os.SystemClock.elapsedRealtime();
        DebugLog.add(a, DebugLog.EVENT, "Native stream: waiting for a free spot");
        showWaiting();
        lookLater();
    }

    private void showWaiting() {
        a.launch.setVisibility(View.VISIBLE);
        a.launch.showProblem("Waiting for a free spot", (a.gameName.isEmpty() ? "Your game" : a.gameName) + " starts by itself as soon as one frees up. "
                        + "Looking again every few seconds, for up to 30 minutes, while this page is open.",
                new String[]{"Stop waiting", "Pick another game"},
                new Runnable[]{() -> {
                    a.game.stopWaiting();
                    stopped = true;
                    if (posted != null) a.work.removeCallbacks(posted);
                    posted = null;
                    DebugLog.add(a, DebugLog.EVENT, "Native stream: stopped waiting for a free spot (Stop waiting)");
                    if (again != null) none(false, held, again);
                }, a::pickAnother});
    }

    /** The next look for a free spot, EVERY_MS from now, on the work thread. */
    private void lookLater() {
        final Runnable look = again;
        if (posted != null) a.work.removeCallbacks(posted);
        posted = () -> {
            if (a.game.waitingForSpot() && !a.game.ending()) look.run(); // (not when it was stopped meanwhile)
        };
        a.work.postDelayed(posted, EVERY_MS);
    }
}
