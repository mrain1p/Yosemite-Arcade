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
 *     at what was there a moment ago (a page filling in, a turn) never starts a game.</li>
 * </ul>
 * The timing is plain logic, tested on the PC (tests/unit/AStartButtonTakesNoTapItWasNotThereFor).
 */
final class Hands {
    private Hands() { }

    /** After the last finger lifts, how long a held page update waits (a fling's start, a second tap). */
    static final long QUIET_MS = 400;

    /** How long a start control has to have stood still before a touch on it counts (the corner card's too). */
    static final long GRACE_MS = 600;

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

    /** Where one start control was last drawn on its page, and since when it has stood there. */
    static final class Still {
        private int x, y, w, h;
        private boolean seen;
        private long since;

        /** Each frame: where it is on the page now. True when that is new (it appeared, moved or changed size). */
        boolean at(int x, int y, int w, int h, long now) {
            if (seen && x == this.x && y == this.y && w == this.w && h == this.h) return false;
            this.x = x; this.y = y; this.w = w; this.h = h;
            seen = true;
            since = now;
            return true;
        }

        /** Not on screen now (hidden, or gone from the window): when it shows again it counts as new. */
        void gone() { seen = false; }

        /** A finger came down at downAt: true when the control had stood still GRACE_MS by then. */
        boolean takes(long downAt) { return seen && downAt - since >= GRACE_MS; }
    }

    /**
     * Makes v (a control that starts a game) ignore a touch that comes down within GRACE_MS of it appearing or
     * moving on its page. Its place is counted on the page, not the window, so scrolling it by hand doesn't
     * count as moving. Keys (a controller on a phone) are never held back. Does nothing on a TV. what: for the
     * event log ("Resume on Home").
     */
    static void guard(final View v, final String what) {
        if (!Device.touch(v.getContext())) return;
        final Still still = new Still();
        final int[] at = new int[2];
        final ViewTreeObserver.OnPreDrawListener watch = () -> {
            if (v.isShown() && v.getWidth() > 0) {
                onPage(v, at);
                still.at(at[0], at[1], v.getWidth(), v.getHeight(), android.os.SystemClock.uptimeMillis());
            } else still.gone();
            return true;
        };
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) { x.getViewTreeObserver().addOnPreDrawListener(watch); }
            @Override public void onViewDetachedFromWindow(View x) {
                x.getViewTreeObserver().removeOnPreDrawListener(watch);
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
