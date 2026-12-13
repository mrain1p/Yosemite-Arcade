package com.yosemite.arcade;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

/**
 * By finger, nothing moves under a hand and a start control never takes a tap it was not in view for. Two parts,
 * both for a phone or tablet only (a TV never gets here):
 * <ul>
 * <li>Late data that moves a page (a row, a Resume button, a game's saves arriving) is drawn while no finger is on
 *     the glass and a moment after the last one lifted (TvActivity.afterHandsOff, timing in {@link #quietIn}).</li>
 * <li>A control that starts a game (Resume, Play, a save to start from, a game to host) ignores a touch that came
 *     down before it had stood still in its place on the page for {@link #GRACE_MS} ({@link #guard}): a tap aimed
 *     at what was there a moment ago (a page filling in, a turn) never starts a game. A page drawn again around it
 *     (late data) that puts the same control for the same thing (game, save, person) back in the same place doesn't
 *     start its wait again; one for something else (a newer save in the first tile, another person's card in the
 *     slot, Resume now for another game) starts it, though it looks the same and stands in the same place.</li>
 * </ul>
 * The timing is plain logic, tested on the PC (tests/unit/AStartButtonTakesNoTapItWasNotThereFor).
 */
final class Hands {
    private Hands() { }

    /** After the last finger lifts, how long a held page update waits (a fling's start, a second tap). */
    static final long QUIET_MS = 400;

    /** How long a start control has to have stood still before a touch on it counts (the corner card's too). */
    static final long GRACE_MS = 600;

    /** How long a pop-up or corner card takes to arrive (Motion), before the GRACE_MS of standing still starts. */
    static final long ARRIVE_MS = 220;

    /**
     * A pop-up that came up at shownAt (uptime) takes a touch or key whose press began at downAt only once it had
     * arrived and stood ARRIVE_MS + GRACE_MS: thumbs still on a game's pad as it ended never press or close it.
     */
    static boolean settled(long downAt, long shownAt) { return downAt - shownAt >= ARRIVE_MS + GRACE_MS; }

    /** A finger "down" longer than this is taken as gone (a lift that never reached us): held updates run. */
    static final long STUCK_MS = 8000;

    /**
     * How long held page updates wait from now: -1 while a finger is on the glass (the lift runs them), else the
     * ms left until QUIET_MS after the last lift (0: now). Times in the same clock (uptime).
     */
    static long quietIn(boolean down, long downAt, long upAt, long now) {
        if (down && now - downAt < STUCK_MS) return -1;
        if (down) return 0;
        return Math.max(0, upAt + QUIET_MS - now);
    }

    /**
     * Where one start control was last drawn on its page, what it starts there, and since when it has stood there.
     * who: the control and what it starts ("a save state|412"), so another game, save or person under the same
     * place and size counts as new.
     */
    static final class Still {
        private int x, y, w, h;
        private String who = "";
        private boolean seen;
        private long since;

        /** Each frame: where it is on the page now and what it starts. True when that is new (it appeared, moved, changed size or now starts something else). */
        boolean at(String who, int x, int y, int w, int h, long now) {
            if (seen && who.equals(this.who) && x == this.x && y == this.y && w == this.w && h == this.h) return false;
            this.who = who; this.x = x; this.y = y; this.w = w; this.h = h;
            seen = true;
            since = now;
            return true;
        }

        /** Not on screen now (hidden, or gone from the window): when it shows again it counts as new. */
        void gone() { seen = false; }

        /** A finger came down at downAt: true when the control had stood still GRACE_MS by then. */
        boolean takes(long downAt) { return seen && downAt - since >= GRACE_MS; }

        /** Taken off its page at now: what a control drawn in its place may carry on from (null: it wasn't showing). */
        Left left(long now) { return seen ? new Left(who, x, y, w, h, since, now) : null; }

        /**
         * First drawn at now in l's place (the page was drawn again with late data around it, the same control for
         * the same game, save or person at the same place and size, within HANDOVER_MS): it has stood there since the
         * one before. False otherwise.
         */
        boolean carriesOn(Left l, String who, int x, int y, int w, int h, long now) {
            if (seen || l == null || !l.who.equals(who) || now - l.at > HANDOVER_MS
                    || x != l.x || y != l.y || w != l.w || h != l.h) return false;
            this.who = who; this.x = x; this.y = y; this.w = w; this.h = h;
            seen = true;
            since = l.since;
            return true;
        }
    }

    /** A start control that was just taken off its page: what it started, and where and since when it had stood. */
    static final class Left {
        final String who;
        final int x, y, w, h;
        final long since, at;

        Left(String who, int x, int y, int w, int h, long since, long at) {
            this.who = who; this.x = x; this.y = y; this.w = w; this.h = h; this.since = since; this.at = at;
        }
    }

    /**
     * How soon after one is taken off its page a control drawn in its place still counts as the same one: a page
     * drawn again takes it off and puts the new one in before the next frame.
     */
    static final long HANDOVER_MS = 250;

    /** Controls just taken off their pages, per screen (main thread only); a few at most, kept HANDOVER_MS. */
    private static final java.util.WeakHashMap<android.content.Context, java.util.List<Left>> LEFT = new java.util.WeakHashMap<>();

    private static java.util.List<Left> left(android.content.Context c, long now) {
        java.util.List<Left> l = LEFT.get(c);
        if (l == null) LEFT.put(c, l = new java.util.ArrayList<>());
        for (java.util.Iterator<Left> it = l.iterator(); it.hasNext(); ) if (now - it.next().at > HANDOVER_MS) it.remove();
        return l;
    }

    /** What a guarded control starts right now (a game's, save's or person's id), asked on every frame. */
    interface For { Object id(); }

    /**
     * Makes v (a control that starts a game) ignore a touch that comes down within GRACE_MS of it appearing,
     * moving on its page or starting something else (forWhat's answer changed). Its place is counted on the page,
     * not the window, so scrolling it by hand doesn't count as moving. Keys (a controller on a phone) are never held
     * back. Does nothing on a TV. what: the kind of control, for the event log ("Resume on Home").
     */
    static void guard(final View v, final String what, final For forWhat) {
        if (!Device.touch(v.getContext())) return;
        final Still still = new Still();
        final int[] at = new int[2];
        final ViewTreeObserver.OnPreDrawListener watch = () -> {
            if (v.isShown() && v.getWidth() > 0) {
                onPage(v, at);
                long now = android.os.SystemClock.uptimeMillis();
                int w = v.getWidth(), h = v.getHeight();
                String who = what + '|' + forWhat.id();
                boolean carried = false;
                for (java.util.Iterator<Left> it = left(v.getContext(), now).iterator(); !carried && it.hasNext(); ) {
                    carried = still.carriesOn(it.next(), who, at[0], at[1], w, h, now);
                    if (carried) it.remove();
                }
                if (!carried) still.at(who, at[0], at[1], w, h, now);
            } else still.gone();
            return true;
        };
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) { x.getViewTreeObserver().addOnPreDrawListener(watch); }
            @Override public void onViewDetachedFromWindow(View x) {
                x.getViewTreeObserver().removeOnPreDrawListener(watch);
                long now = android.os.SystemClock.uptimeMillis();
                Left l = still.left(now);
                if (l != null) left(x.getContext(), now).add(l); // a page drawn again: the same control in its place carries on
                still.gone();
            }
        });
        if (v.isAttachedToWindow()) v.getViewTreeObserver().addOnPreDrawListener(watch);
        final boolean[] refused = {false};
        v.setOnTouchListener((x, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                refused[0] = !still.takes(e.getDownTime());
                if (refused[0]) DebugLog.add(x.getContext(), DebugLog.EVENT, "Touch on " + what + " ignored: it had only just come into place");
            }
            return refused[0]; // the whole touch: no press, no click, no hold (scrolling the page still works)
        });
    }

    /** v's place in the window with the scrolling of every scroller around it taken back out: its place on the page. */
    private static void onPage(View v, int[] at) {
        v.getLocationInWindow(at);
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            at[0] += ((View) p).getScrollX();
            at[1] += ((View) p).getScrollY();
        }
    }
}
