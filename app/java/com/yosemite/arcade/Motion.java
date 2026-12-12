package com.yosemite.arcade;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

/**
 * How everything that pops up arrives and goes, in one place, so a question, a note and a card move alike: they fade
 * in while settling into place (a card or a note rises a little into its corner, a question's card grows the last few
 * per cent while the dark behind it fades in) and fade out again, never just appear or vanish. Short on purpose: a
 * pop-up is read, not watched. A device set to show no animations (Android's "Remove animations") gets none.
 * Main thread.
 */
final class Motion {
    /** Arriving and going, ms. Arrival slows into place; going is quicker. */
    static final int IN_MS = 220, OUT_MS = 160, SCRIM_MS = 180, PUSH_MS = 180;
    /** How far a note or a card rises into its place, and how small a question's card starts (design px; a share). */
    static final float RISE = 24, GROW_FROM = 0.94f;

    private static final android.animation.TimeInterpolator SETTLE = new DecelerateInterpolator(1.6f);

    private Motion() { }

    /** False when the device is set to show no animations. */
    static boolean on(Context c) {
        try { return Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f; }
        catch (RuntimeException e) { return true; }
    }

    /** A note or a card arriving in its corner: fades in, rising the last bit. */
    static void in(View v) { in(v, true); }

    /** rise false: fades in where it is (it takes the place of one that was just there). */
    static void in(View v, boolean rise) {
        if (!on(v.getContext())) return;
        v.animate().cancel();
        v.setAlpha(0f);
        if (rise) v.setTranslationY(Look.px(v.getContext(), RISE));
        v.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(rise ? IN_MS : OUT_MS).setInterpolator(SETTLE).withEndAction(null).start();
    }

    /** A note or a card going: fades out sinking a little, then is taken off its screen (then, when given, runs). */
    static void out(final View v, final Runnable then) {
        final Runnable gone = () -> {
            if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
            if (then != null) then.run();
        };
        if (!on(v.getContext()) || !v.isAttachedToWindow() || !v.isShown()) { gone.run(); return; }
        v.animate().cancel();
        v.animate().alpha(0f).translationYBy(Look.px(v.getContext(), RISE / 2)).setStartDelay(0).setDuration(OUT_MS).setInterpolator(Look.EASE).withEndAction(gone).start();
    }

    /**
     * A card arriving under others that are up: they move up first (moved), then it fades into the room they left, so
     * the new one never shows through the old.
     */
    static void inAfterPush(View v) {
        if (!on(v.getContext())) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(Look.px(v.getContext(), RISE));
        v.animate().alpha(1f).translationY(0f).setStartDelay(PUSH_MS).setDuration(IN_MS).setInterpolator(SETTLE)
                .withEndAction(() -> v.animate().setStartDelay(0)).start();
    }

    /** A note or a card that was pushed up by a newer one, or let down when one went (by: px upwards): it glides there. */
    static void moved(View v, int by) {
        if (by == 0 || !on(v.getContext()) || !v.isLaidOut()) return;
        v.setTranslationY(v.getTranslationY() + by);
        v.animate().translationY(0f).setStartDelay(0).setDuration(by > 0 ? PUSH_MS : IN_MS).setInterpolator(SETTLE).start();
    }

    /**
     * A question arriving: the dark behind it fades in (scrim: the drawable, null for none) and its card fades in,
     * growing the last few per cent (grow) or rising into its corner (a corner card, or a sheet that slides by itself:
     * grow false).
     */
    static void dialogIn(Drawable scrim, View card, boolean grow, boolean rise) {
        if (card == null || !on(card.getContext())) return;
        if (scrim != null) {
            ObjectAnimator a = ObjectAnimator.ofInt(scrim, "alpha", 0, 255);
            a.setDuration(SCRIM_MS);
            a.start();
        }
        card.animate().cancel();
        card.setAlpha(0f);
        if (grow) { card.setScaleX(GROW_FROM); card.setScaleY(GROW_FROM); }
        if (rise) card.setTranslationY(Look.px(card.getContext(), RISE));
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(IN_MS).setInterpolator(SETTLE).start();
    }
}
