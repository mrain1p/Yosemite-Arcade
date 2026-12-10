package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * The pointer a phone's trackpad moves on a console's touch screen (3DS lower screen, the Switch picture), drawn over
 * the game by the app. The seat draws no pointer into its picture, so a player on a TV would point blind: the app keeps
 * where the pointer is itself, sends it to the seat as an absolute point (StreamInput.mouse with a touch zone), and
 * shows this ring there for a few seconds after it last moved. Filled while the touch is held. Main thread.
 */
final class SeatPointer extends View {
    /** How long the ring stays after the pointer last moved or clicked. */
    static final long SHOW_MS = 3000;
    /**
     * A trackpad's movement across this many of its units crosses the whole touch screen. The pads send 2.2 per design
     * px (pad_touch.js): one swipe across the Switch face's pad (136) or most of the 3DS one (220) crosses the screen.
     */
    static final float ACROSS = 360f;

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG),
            fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float r;
    private float cx = -1, cy = -1;
    private boolean down;
    private final Runnable hide = () -> setVisibility(GONE);

    SeatPointer(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        r = 11 * d;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3 * d);
        ring.setColor(0xFFFFFFFF);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(6 * d);
        edge.setColor(0x99000000);
        fill.setColor(0xCCFFFFFF);
        setVisibility(GONE);
        setFocusable(false);
        setClickable(false);
    }

    /** The pointer is at x, y (px in this view), the touch held or not: shown there, hidden SHOW_MS after. */
    void at(float x, float y, boolean held) {
        cx = x;
        cy = y;
        down = held;
        setVisibility(VISIBLE);
        invalidate();
        removeCallbacks(hide);
        postDelayed(hide, SHOW_MS);
    }

    @Override protected void onDraw(Canvas c) {
        if (cx < 0) return;
        c.drawCircle(cx, cy, r, edge);
        if (down) c.drawCircle(cx, cy, r, fill);
        c.drawCircle(cx, cy, r, ring);
    }

    /**
     * The pointer at x, y (seat px; x below 0: not placed yet, it starts in the middle) moved by a trackpad's dx, dy,
     * kept inside the touch zone {left, top, right, bottom} (seat px, right and bottom included): the new {x, y}.
     */
    static float[] step(float x, float y, int dx, int dy, int[] zone) {
        float w = zone[2] - zone[0], h = zone[3] - zone[1];
        if (x < 0) { x = zone[0] + w / 2; y = zone[1] + h / 2; }
        float g = Math.max(1f, w) / ACROSS;
        x = Math.max(zone[0], Math.min(zone[2], x + dx * g));
        y = Math.max(zone[1], Math.min(zone[3], y + dy * g));
        return new float[]{x, y};
    }
}
