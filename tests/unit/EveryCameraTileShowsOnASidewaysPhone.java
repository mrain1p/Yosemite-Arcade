package com.yosemite.arcade;

/**
 * CameraPlace.columnFit: the camera tiles in the top-right corner always end above the bottom of the screen. A TV
 * keeps them at their size; a phone held sideways (under 900 design px high) shrinks the column instead of cutting
 * off the last tile.
 */
public final class EveryCameraTileShowsOnASidewaysPhone {

    /** Where the column ends (px) for these tiles at scale s. */
    private static float bottom(int friends, boolean self, float k, float s) {
        int n = friends + (self ? 1 : 0);
        return CameraPlace.TOP * k + s * (friends + (self ? CameraPlace.SELF : 0)) * CameraPlace.TILE_H * k + (n - 1) * CameraPlace.GAP * k;
    }

    public static void testATvShowsItsTilesAtTheirSize() {
        float f = CameraPlace.size(4, true);
        T.yes(CameraPlace.columnFit(1080, 1f, 4, true) >= f, "1080p: You and four friends");
        T.yes(CameraPlace.columnFit(2160, 2f, 4, true) >= f, "a 4K TV is the same in design px");
        T.eq(1f, CameraPlace.columnFit(1080, 1f, 2, false), "two friends at full size");
    }

    public static void testASidewaysPhoneShrinksTheColumnToFit() {
        float k = 2400 / 1920f; // a 20:9 phone held sideways: 1080 px high, 864 design px
        float s = CameraPlace.columnFit(1080, k, 6, false);
        T.yes(s < CameraPlace.size(6, false) + 1f, "a scale");
        T.yes(bottom(6, false, k, Math.min(s, 1f)) <= 1080 + 0.5f, "the last tile ends on the screen");
    }

    public static void testTheCornerColumnEndsOnTheScreen() {
        float k = 2400 / 1920f;
        CameraPlace.Plan p = CameraPlace.side(2400, 1080, new float[]{0, 0, 2400, 1080}, k, 4, true, true);
        T.eq(CameraPlace.CORNER, p.where, "a 20:9 game fills the screen: over its corner");
        int last = p.y.length - 1;
        T.yes(p.y[last] + p.s[last] * CameraPlace.TILE_H * k <= 1080 + 0.5f, "\"You\", last, ends on the screen");
    }

    public static void testNoTilesIsNoScale() {
        T.eq(1f, CameraPlace.columnFit(500, 1f, 0, false), "nothing to fit");
    }
}
