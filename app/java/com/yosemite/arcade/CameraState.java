package com.yosemite.arcade;

/**
 * Your camera's whole state, one machine (plain Java): the switch as asked, and the start that runs on the camera's
 * own thread (CameraSend). The switch only records a wish and returns at once; the camera thread opens or closes the
 * camera to match the latest wish, however quickly it changes, never two at a time, and asks this what to do next.
 *
 * Every field is under this object's one lock. Lock order: CameraSend's HOLDERS before this; this lock is never held
 * while waiting on anything, only while telling the sink what it just decided (so a switch-off is always said after a
 * first picture's "on", never before).
 *
 * The phases (phase()):
 *   IDLE         nothing runs, nothing is asked of Android.
 *   CLOSING      no start runs, but an older start's open is still with Android: it is closed as it opens, and a
 *                new open waits for that.
 *   WAIT_GATE    on, waiting for another game's camera to close (gate, at most GATE_CAP_MS).
 *   WAIT_FREE    on after a failure, waiting for Android to say the camera is free again (at most AVAILABLE_CAP_MS).
 *   OPENING      a start: its encoder made, Android asked to open the camera.
 *   CONFIGURING  opened; its capture is being set up.
 *   STARTING     capturing; no picture yet (FIRST_MS for one).
 *   LIVE         its pictures come out of the encoder (GAP_MS without one is a failure).
 * Each start is a Run of its own: a callback names its Run, and one that is no longer current() is stale.
 */
final class CameraState {

    static final int IDLE = 0, CLOSING = 1, WAIT_GATE = 2, WAIT_FREE = 3, OPENING = 4, CONFIGURING = 5, STARTING = 6, LIVE = 7;

    /** One start of the camera, from its open until it is closed. Its fields are the machine's (under its lock). */
    static final class Run {
        final int wish;      // the switch's change count when it began (afterFailure: switched since?)
        final long askedAt;  // when the open was asked for (uptime ms)
        private int phase = OPENING;
        private long configuredAt, lastPicAt; // capture asked for, last encoded picture (0: not yet)
        private long watchedAt, held;         // the last watch; how long this thread was held up since (watch)
        private int open = NOT_ASKED;         // Android's answer to its open
        private int saidFor = -1;             // the wish it last told the others "on" for (sayOnAgain)

        private Run(int wish, long askedAt) {
            this.wish = wish;
            this.askedAt = askedAt;
        }
    }

    /** A Run's open: not asked yet, Android hasn't answered, it has, or it was given up on (openOverdue). */
    private static final int NOT_ASKED = 0, WAITING = 1, ANSWERED = 2, GAVE_UP = 3;

    // the switch
    private boolean on, stopped; // on as asked (what the switch shows); stopped: for good, nothing starts again
    private int wish;            // counts the switch's changes
    private boolean ran;         // the camera ran (its pictures came) since it was last switched on
    private long lastReopen;     // when a failure last opened it again (uptime ms; 0: not since switched on)
    // the camera thread's
    private Run run;             // the start running now (null: none)
    private Run pending;         // the start whose open Android hasn't answered (current or older; null: none)
    private int strays;          // opens given up on whose answer may still come (each is closed then)
    private long gateSince;      // when the open due now began to wait for another camera (0: none waits)
    private long waited;         // how long the last open that passed the gate waited (ms)
    private boolean waitingFree; // after a failure: waiting for Android to say the camera is free

    // ---- the switch: any thread ----

    synchronized boolean on() { return on; }

    synchronized boolean stopped() { return stopped; }

    /** It ran since it was last switched on (a failure now is no failed start). */
    synchronized boolean ran() { return ran; }

    /** The switch moved to to (the caller checked it changed and may). On: a failure may open it again once more. */
    synchronized void switched(boolean to) {
        on = to;
        wish++;
        if (to) { lastReopen = 0; ran = false; }
    }

    /** For good: nothing starts again; the camera thread closes what runs and may end. */
    synchronized void stop() { stopped = true; }

    /** The running start's pictures come out of the encoder (from its first until it is closed). */
    synchronized boolean live() { return run != null && run.phase == LIVE; }

    /** What the camera is doing now (IDLE ... LIVE). */
    synchronized int phase() {
        if (run != null) return run.phase;
        if (pending != null) return CLOSING;
        if (waitingFree) return WAIT_FREE;
        if (gateSince != 0) return WAIT_GATE;
        return IDLE;
    }

    // ---- the camera thread ----

    synchronized boolean current(Run r) { return r != null && r == run; }

    /** Android still hasn't answered an open (this start's or an older one's): no camera is released yet. */
    synchronized boolean opening() { return pending != null; }

    /**
     * Switched off and on before the camera thread closed the start: it goes on, and says "on" again (true: the
     * caller tells the sink, under this lock). The off told the others "camera off" and hid "You".
     */
    synchronized boolean onAgain() {
        Run r = run;
        if (!sayOnAgain(on && !stopped, r != null, r != null && r.phase == LIVE, r == null ? -1 : r.saidFor, wish)) return false;
        r.saidFor = wish;
        ran = true;
        return true;
    }

    static final int NOTHING = 0, OPEN = 1, CLOSE = 2;

    /** What the camera thread does now for the switch: OPEN (through the gate), CLOSE or NOTHING. */
    synchronized int next() {
        int step = next(on && !stopped, run != null, pending != null);
        if (step != OPEN) gateSince = 0;
        if (step == OPEN && waitingFree) return NOTHING; // (opened once Android says the camera is free: freeAgain)
        return step;
    }

    /**
     * An open is due (next said OPEN); others: another camera is held now. GO, GO_LATE (waited past the cap) or WAIT
     * (ask again shortly). The caller holds HOLDERS, so passing the gate and taking it are one step.
     */
    synchronized int gate(long now, boolean others) {
        if (gateSince == 0) gateSince = now;
        int g = gate(others, now - gateSince);
        if (g != WAIT) {
            waited = now - gateSince;
            gateSince = 0;
        }
        return g;
    }

    /** How long the open that just passed the gate waited for it (ms). */
    synchronized long waited() { return waited; }

    /** A start begins (it passed the gate). */
    synchronized Run begin(long now) {
        run = new Run(wish, now);
        return run;
    }

    /** Android is asked to open r's camera now. */
    synchronized void asked(Run r) {
        r.open = WAITING;
        pending = r;
    }

    /** The ask itself failed: nothing is with Android for r. */
    synchronized void notAsked(Run r) {
        if (pending == r) pending = null;
        r.open = NOT_ASKED;
    }

    /** Android answered r's open (opened, or failed before it did). True: r is the current start. */
    synchronized boolean answered(Run r) {
        if (r.open == WAITING && pending == r) pending = null;
        else if (r.open == GAVE_UP) strays--; // its late answer: the caller closes the camera
        r.open = ANSWERED;
        return r == run;
    }

    /** r's camera is open: its capture is set up next. */
    synchronized void opened(Run r) { if (r == run) r.phase = CONFIGURING; }

    /** r's capture was asked for: its first picture is due within FIRST_MS. */
    synchronized void configured(Run r, long now) {
        if (r != run) return;
        r.configuredAt = now;
        r.held = 0;
        r.phase = STARTING;
    }

    static final int STALE = 0, MORE = 1, FIRST = 2, FIRST_UNSAID = 3;

    /**
     * An encoded picture of r is out. FIRST: its first, and the switch is on: the others are told (the caller tells
     * the sink under this lock) and it counts as having run. FIRST_UNSAID: its first, but switched off just now (the
     * close is on its way; switched on again first, onAgain says it). MORE: a later one. STALE: not the current start.
     */
    synchronized int pictured(Run r, long now) {
        if (r != run) return STALE;
        boolean first = r.lastPicAt == 0;
        r.lastPicAt = now;
        r.held = 0;
        r.watchedAt = now; // (its thread is running now: a watch right after counts nothing as held up)
        if (!first) return MORE;
        r.phase = LIVE;
        if (!on || stopped) return FIRST_UNSAID;
        ran = true;
        r.saidFor = wish;
        return FIRST;
    }

    static final int NOT_OPEN = 3; // (watch: beside picture's FINE, NO_FIRST, NO_MORE)

    /**
     * Is r getting pictures (picture)? NOT_OPEN: a NO_FIRST before its capture was even asked for. Asked every
     * WATCH_MS on the camera thread; one that comes HELD_MS or more later than that after the last (or after a picture,
     * which shows the thread running too), that thread was held up (a busy device): the same thread draws and takes out
     * each picture, so none could come out meanwhile. That time is not counted against the camera, up to HELD_CAP_MS
     * since its last picture (or its capture being asked for).
     */
    synchronized int watch(Run r, long now) {
        long late = now - r.watchedAt - WATCH_MS;
        if (r.watchedAt > 0 && late >= HELD_MS) r.held = Math.min(HELD_CAP_MS, r.held + late);
        r.watchedAt = now;
        int seen = picture(now - r.held, r.askedAt, r.configuredAt, r.lastPicAt);
        return seen == NO_FIRST && r.configuredAt == 0 ? NOT_OPEN : seen;
    }

    static final int ANSWERED_ALREADY = 0, LATER = 1, LET_GO = 2;

    /**
     * OPEN_MS after r's open was asked for. ANSWERED_ALREADY: nothing to do. LATER: Android hasn't answered and r is
     * still current (watch fails it): look again in a second. LET_GO: the start is over and Android never answered:
     * given up on, so it no longer holds the gate for others nor keeps the thread from ending; its answer, if it
     * ever comes, closes it.
     */
    synchronized int openOverdue(Run r) {
        if (r.open != WAITING) return ANSWERED_ALREADY;
        if (r == run) return LATER;
        r.open = GAVE_UP;
        strays++;
        if (pending == r) pending = null;
        return LET_GO;
    }

    /** The current start is over (its callbacks are stale from now on). True: its pictures had come ("You" goes). */
    synchronized boolean close() {
        Run r = run;
        run = null;
        return r != null && r.phase == LIVE;
    }

    /**
     * Start r failed and was closed: what now (afterFailure). REOPEN: opened once more once the camera is free; OFF:
     * the switch goes off (the caller tells the sink under this lock, and the player); FOLLOW: as the switch says.
     */
    synchronized int failed(Run r, long now) {
        int next = afterFailure(on, stopped, wish, r.wish, now, lastReopen);
        if (next == REOPEN) lastReopen = now;
        else if (next == OFF) {
            on = false;
            wish++;
        }
        return next;
    }

    /** Waiting for Android to say the camera is free again (true), or no longer. */
    synchronized void waitFree(boolean w) { waitingFree = w; }

    /** Stopped, and nothing runs or is still with Android: the camera thread may end. */
    synchronized boolean mayQuit() { return stopped && run == null && pending == null && strays == 0; }

    // ---- the rules, each on its own (plain functions) ----

    /**
     * want: the switch says on (and not stopped); running: a start is under way or running; opening: an older start's
     * camera is still being opened by Android (it closes as it opens, then this is asked again).
     */
    static int next(boolean want, boolean running, boolean opening) {
        if (want && !running) return opening ? NOTHING : OPEN;
        if (!want && running) return CLOSE;
        return NOTHING;
    }

    /**
     * The camera was switched off and on again before its thread closed it: the start running goes on (next says
     * NOTHING), but the switch-off told the others "camera off" and hid "You", and its first picture, which says "on",
     * is long past. So the camera thread says "on" again for it: want and a running start whose pictures come (live),
     * last said "on" for an older wish than the switch's now (saidFor: the wish its first picture or this said it for).
     */
    static boolean sayOnAgain(boolean want, boolean running, boolean live, int saidFor, int wish) {
        return want && running && live && saidFor != wish;
    }

    // ---- one camera at a time in the app: a new game's camera waits for the last game's to be closed ----

    /**
     * Each game has a LocalMedia of its own, and the last one's camera closes on its own thread after the game has
     * gone (an emulator's camera takes 6-13 s to close). An open while that close still runs can get a camera that
     * never sends a picture, so a new open waits for it, at most this long (a close that hangs can't keep your camera
     * off for good).
     */
    static final long GATE_CAP_MS = 15_000;

    static final int GO = 0, WAIT = 1, GO_LATE = 2;

    /**
     * An open is due. others: another LocalMedia's camera is open, opening or closing now; waited: how long this open
     * has waited for it so far (ms). GO: open now; WAIT: ask again shortly; GO_LATE: open anyway, the other one hangs.
     */
    static int gate(boolean others, long waited) {
        if (!others) return GO;
        return waited < GATE_CAP_MS ? WAIT : GO_LATE;
    }

    // ---- pictures: a camera that is open but sends none is opened again ----

    /** The first encoded picture comes within this long of the capture being asked for (setRepeatingRequest). */
    static final long FIRST_MS = 4_000;
    /** Once pictures came, a gap this long means they stopped. */
    static final long GAP_MS = 3_000;
    /** Android hasn't even opened the camera and set up its capture this long after it was asked to. */
    static final long OPEN_MS = 10_000;
    /**
     * How often the camera thread asks whether pictures come (watch). The pictures themselves come out as the encoder
     * has them (its callback, CameraSend), never by a poll: review 2026-12-08, RM-C12 (it was every 10 ms).
     */
    static final long WATCH_MS = 1_000;
    /**
     * A watch this late past its WATCH_MS: the camera thread was held up, and that time is no fault of the camera
     * (watch). At most HELD_CAP_MS of it is let off before a picture is due all the same.
     * 2026-12-09, an emulator on a busy computer: the camera thread ran 0.8 to 5.4 s late; the old and the new camera
     * code alike counted that as the camera sending nothing, and reopened it (and, twice in 30 s, switched it off).
     */
    static final long HELD_MS = 250, HELD_CAP_MS = 10_000;

    static final int FINE = 0, NO_FIRST = 1, NO_MORE = 2;

    /**
     * Is a running start getting pictures? Asked every WATCH_MS on the camera thread, the same whether the camera's
     * picture goes to the encoder as it comes or through the turn (CameraTurn): both are seen as encoded pictures. now, asked:
     * when the open was asked for; configured: when the capture was asked for (0: not yet); last: the last encoded
     * picture (0: none yet); all uptime ms. NO_FIRST: none came (or the camera never opened); NO_MORE: they stopped.
     * Either is a failure like any other (CameraSend.fail): opened again once, then off with a notice.
     */
    static int picture(long now, long asked, long configured, long last) {
        if (last > 0) return now - last >= GAP_MS ? NO_MORE : FINE;
        if (configured > 0) return now - configured >= FIRST_MS ? NO_FIRST : FINE;
        return now - asked >= OPEN_MS ? NO_FIRST : FINE;
    }

    // ---- after a failure ----

    static final int FOLLOW = 0, OFF = 1, REOPEN = 2;

    /** A camera opened again after a failure that fails again within this long is not opened a third time. */
    static final long REOPEN_GAP_MS = 30_000;

    /**
     * Before opening again after a failure, Android is asked to say the camera is free again (its camera service can
     * take ~8 s to come back after a crash); after this long it is tried once all the same.
     */
    static final long AVAILABLE_CAP_MS = 10_000;

    /** Android says camera c is free: is that the one waited for (want; null: any camera, none was chosen yet)? */
    static boolean freeAgain(String want, String c) { return c != null && (want == null || want.equals(c)); }

    /**
     * A start failed (it is closed already): its capture session, the camera itself, the encoder, or no pictures
     * (picture). on / stopped: the switch now; wish / startWish: the switch's change count now and when the start
     * began; lastReopen: when a failure last opened it again (uptime ms, 0: never). FOLLOW: it was switched meanwhile
     * (or is off): do as the switch says now. REOPEN: opened once more (once the camera is free again), the switch
     * staying on, so a failed restart never leaves the others without your picture. OFF: it failed again right after
     * that: the switch goes off, the others are told, and so are you.
     */
    static int afterFailure(boolean on, boolean stopped, int wish, int startWish, long now, long lastReopen) {
        if (!on || stopped || wish != startWish) return FOLLOW;
        return lastReopen == 0 || now - lastReopen >= REOPEN_GAP_MS ? REOPEN : OFF;
    }
}
