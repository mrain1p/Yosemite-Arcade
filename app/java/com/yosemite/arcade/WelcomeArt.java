package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * The first-run screen's background on a TV (board "Main", design/first-run-build.md, Piece 1): twelve game-box-like
 * tiles in four columns, tilted, on the right of the screen, faded into the page by a scrim from the left so the text
 * there stays clear. Purely decorative: it fills the screen (full-bleed art may, rule 13), takes no focus and no touch,
 * and is drawn once (nothing in it moves). Sizes are design px at 1920 wide (Look.k).
 */
final class WelcomeArt extends View {

    /** The tiles' colours, in the board's order (each fades to the card colour). Art, not roles: no Look token. */
    private static final int[] HUES = {0xFF3B1F7A, 0xFF7A2E2E, 0xFF1F5A4A, 0xFF2A3F8F, 0xFF8F6A1F, 0xFF5B2A8F,
            0xFF1F4F7A, 0xFF7A1F5A, 0xFF2E6A2E, 0xFF4A2A7A, 0xFF7A4A1F, 0xFF1F3F5A};
    /** The board's box: 1060 x 1200, 120 past the right edge, 60 above the top, turned -9 degrees, at .55. */
    private static final float BOX_W = 1060, BOX_H = 1200, BOX_RIGHT = -120, BOX_TOP = -60, TURN = -9, ALPHA = .55f;
    private static final int COLUMNS = 4;
    private static final float GAP = 26, TILE_H = 300, RADIUS = 16, ANGLE = 160;
    /** Columns 2 and 4 start lower (index 1 and 3). */
    private static final float[] DROP = {0, 120, 0, 80};

    private final Paint tile = new Paint(Paint.ANTI_ALIAS_FLAG), scrim = new Paint();
    /** Worked out for the view's size (onSizeChanged): each tile's place and gradient, and the turn's middle. */
    private final RectF[] places = new RectF[HUES.length];
    private final Shader[] faces = new Shader[HUES.length];
    private float turnX, turnY, radius;

    WelcomeArt(Context c) {
        super(c);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.setAlpha(Math.round(ALPHA * 255));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        float k = Look.k(getContext());
        float boxW = BOX_W * k, boxH = BOX_H * k;
        float left = w - BOX_RIGHT * k - boxW, top = BOX_TOP * k;
        turnX = left + boxW / 2f; // (CSS turns about the box's middle)
        turnY = top + boxH / 2f;
        radius = RADIUS * k;
        float colW = (boxW - (COLUMNS - 1) * GAP * k) / COLUMNS;
        // a grid's row is as tall as its tallest item: a tile and the largest drop above it
        float rowH = (TILE_H + max(DROP)) * k;
        double a = Math.toRadians(ANGLE); // CSS: 0deg points up, 90deg right
        float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
        for (int i = 0; i < HUES.length; i++) {
            int col = i % COLUMNS, row = i / COLUMNS;
            float x = left + col * (colW + GAP * k);
            float y = top + row * (rowH + GAP * k) + DROP[col] * k;
            RectF r = new RectF(x, y, x + colW, y + TILE_H * k);
            // the gradient line of a CSS angle: through the middle, as long as the box seen along that angle
            float half = (Math.abs(colW * dx) + Math.abs(TILE_H * k * dy)) / 2f;
            float cx = r.centerX(), cy = r.centerY();
            places[i] = r;
            faces[i] = new LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half,
                    HUES[i], Look.CARD, Shader.TileMode.CLAMP);
        }
        // the scrim: the page colour across the left 44%, then .82 at 62%, .35 at the right edge
        int page = Look.PAGE & 0x00FFFFFF;
        scrim.setShader(new LinearGradient(0, 0, Math.max(1, w), 0,
                new int[]{page | 0xFF000000, page | 0xFF000000, page | 0xD1000000, page | 0x59000000},
                new float[]{0f, .44f, .62f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        if (places[0] == null) return;
        c.save();
        c.rotate(TURN, turnX, turnY);
        for (int i = 0; i < places.length; i++) {
            tile.setShader(faces[i]);
            c.drawRoundRect(places[i], radius, radius, tile);
        }
        c.restore();
        c.drawRect(0, 0, getWidth(), getHeight(), scrim);
    }

    private static float max(float[] v) {
        float m = v[0];
        for (float x : v) m = Math.max(m, x);
        return m;
    }
}
