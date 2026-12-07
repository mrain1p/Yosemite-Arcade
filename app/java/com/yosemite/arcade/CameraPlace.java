package com.yosemite.arcade;

/**
 * Where the camera tiles go on the game screen, how big and how see-through (plain Java; RoomMedia puts the tiles
 * there, the game screen moves its picture when they need a strip). Settings per device, in Store: Others' cameras
 * (Auto, Over the game, In a strip), Camera opacity over the game, Fade quiet cameras.
 *
 * Free space comes first, whatever the setting: upright on a phone the room under the picture at the top (on an
 * open Fold the gap under a wide game), on a TV and a phone held sideways the empty bar beside a 4:3 picture, right
 * side. Only where there is none does the setting decide: Over the game puts them in the top-right corner over the
 * picture, see-through at the chosen opacity; In a strip shrinks the picture just enough for a column at the right
 * (a TV, sideways) or a strip under it (upright). Auto is over the game while one player plays on this device and a
 * strip as soon as two or more play on it, so no one's part of a split screen is covered. Tiles in free space or a
 * strip are solid.
 *
 * Tiles get smaller as more people show: all of them together never take more room than two tiles at full size
 * (256 x 192 design px). Your own picture, "You", is the smallest and the last, and shows only while someone else is
 * in the game.
 */
final class CameraPlace {
    private CameraPlace() { }

    /** Others' cameras: the setting's values (Store.camLayout) and their words, in this order. */
    static final int AUTO = 0, OVER = 1, STRIP = 2;
    static final String[] LAYOUT_NAMES = {"Auto", "Over the game", "In a strip"};
    /** Camera opacity over the game: the choices in percent, and the default. */
    static final int[] OPACITY = {100, 75, 50, 25};
    static final int OPACITY_DEFAULT = 75;

    /** Where the tiles are: none to show, in free space, in the corner over the picture, in a strip made for them. */
    static final int NONE = 0, FREE = 1, CORNER = 2, IN_STRIP = 3;

    /** A friend's tile at full size, the gap between tiles and around them, the corner's margins (design px). */
    static final float TILE_W = 256, TILE_H = 192, GAP = 14, TOP = 28, RIGHT = 32;
    /** "You" beside a friend's tile. */
    static final float SELF = 0.6f;
    /** Free space that only fits tiles smaller than this (of full size) is no room for them. */
    static final float MIN = 0.4f;
    /** Quiet: nothing said by that person for this long (ms). An open mic that only sends silence is quiet too. */
    static final long QUIET_MS = 4000;
    /** The most an Opus voice bit carries while nobody talks: variable-rate silence is a few bytes, speech tens. */
    static final int OPUS_QUIET_BYTES = 16;
    /** A 16-bit PCM voice bit's level (root mean square) under which nobody talks: about -42 dBFS, a quiet room. */
    static final int PCM_QUIET_RMS = 260;

    /**
     * Does this voice bit carry someone talking (a tile back to its opacity, the talking ring)? Opus (type 2) by its size,
     * PCM 16 kHz (type 4, little-endian) by its level: a mic left on in silence keeps sending bits, and those don't count.
     */
    static boolean talking(int type, byte[] b, int off, int n) {
        if (b == null || n <= 0 || off < 0 || off + n > b.length) return false;
        if (type == 2) return n > OPUS_QUIET_BYTES;
        if (type != 4) return false;
        long sum = 0;
        int count = 0;
        for (int i = off; i + 1 < off + n; i += 2, count++) {
            int v = (short) ((b[i] & 0xFF) | (b[i + 1] << 8));
            sum += (long) v * v;
        }
        return count > 0 && sum > (long) PCM_QUIET_RMS * PCM_QUIET_RMS * count;
    }

    /** One placing: where (alpha() says how see-through that is), each tile's place and size, the picture's place. */
    static final class Plan {
        int where = NONE;
        /** Per tile, the friends first (oldest first), then "You": left, top (px), scale of a full-size tile. */
        float[] x = new float[0], y = new float[0], s = new float[0];
        /** The game's picture {left, top, width, height} (px): as given, or moved and shrunk for a strip. */
        float[] picture;
    }

    /** The setting says over the game for playersHere players on this device (Auto: one at most). */
    static boolean overGame(int layout, int playersHere) {
        return layout == OVER || layout != STRIP && playersHere < 2;
    }

    /** A friend's tile's size (of full size) for this many friends' tiles and "You" or not: two full tiles' room at most. */
    static float size(int friends, boolean self) {
        float n = friends + (self ? SELF : 0);
        return n <= 0 ? 0 : Math.min(1f, 2f / n);
    }

    /** A tile's opacity: where says; opacity in percent; fade: Fade quiet cameras; quiet: that person says nothing now. */
    static float alpha(int where, int opacity, boolean fade, boolean quiet) {
        if (where != CORNER) return 1f;
        float a = Math.max(0, Math.min(100, opacity)) / 100f;
        return fade && quiet ? a / 2 : a;
    }

    /** A valid opacity setting: one of OPACITY, else the default. */
    static int opacity(int pct) {
        for (int o : OPACITY) if (o == pct) return pct;
        return OPACITY_DEFAULT;
    }

    // ---- the screens -------------------------------------------------------------------------------------

    /**
     * Stacked (a phone upright, an open Fold): the picture at the top of a w x h px screen below top px (the camera
     * cut-out), under px kept for the controller under it (StreamTouchPad.under: it never changes for the menu), now
     * px taken at the bottom right now (the controller, or the game menu over its place), the picture of shape
     * (width over height). k: px per design px.
     */
    static Plan stacked(int w, int h, int top, int under, int now, float shape, float k, int friends, boolean self, boolean overGame) {
        return stacked(w, h, top, under, now, shape, k, friends, self, overGame, 0);
    }

    /**
     * The same, with strip px at the foot of the room under the picture left for the message strip (it sits just above
     * the controller's bar) whenever the tiles still fit beside it at MIN or more; else they take the whole room.
     */
    static Plan stacked(int w, int h, int top, int under, int now, float shape, float k, int friends, boolean self, boolean overGame,
                        int strip) {
        float[] p = StreamTouchPad.place(w, h, top, under, shape);
        Plan out = new Plan();
        out.picture = p;
        if (friends + (self ? 1 : 0) == 0) return out;
        float f0 = size(friends, self), g = GAP * k;
        // what kind of place is decided without the game menu (under never changes for it), so opening or closing the
        // menu never moves the picture; where the menu covers the tiles' room for now, they wait in the corner
        float kept = h - under, bottom = h - Math.max(now, under);
        float foot = p[1] + p[3];
        int where = FREE;
        if (rowFit(w, kept - foot, k, friends, self, f0) < MIN) {
            where = CORNER;
            if (!overGame) {
                // a strip under the picture: the picture shrinks just enough for a row of tiles at their size
                float[] q = StreamTouchPad.place(w, h, top, Math.round(under + f0 * TILE_H * k + 2 * g), shape);
                if (q[3] > 0 && rowFit(w, kept - (q[1] + q[3]), k, friends, self, f0) >= MIN) {
                    out.picture = q;
                    foot = q[1] + q[3];
                    where = IN_STRIP;
                }
            }
        }
        float fit = rowFit(w, bottom - foot, k, friends, self, f0);
        if (where != CORNER && strip > 0) {
            float clear = rowFit(w, bottom - strip - foot, k, friends, self, f0);
            if (clear >= MIN) return row(out, where, 0, foot, w, bottom - strip - foot, k, friends, self, clear);
        }
        if (where != CORNER && fit >= MIN) return row(out, where, 0, foot, w, bottom - foot, k, friends, self, fit);
        return corner(out, w, h, top, k, friends, self, f0);
    }

    /**
     * Side by side (a TV; a phone held sideways): the game's picture at game {left, top, width, height} px on a w x h
     * px screen, nothing under it. The empty bar beside it at the right is free space; a strip is a column at the
     * right with the picture shrunk and moved left just enough.
     */
    static Plan side(int w, int h, float[] game, float k, int friends, boolean self, boolean overGame) {
        Plan out = new Plan();
        out.picture = game;
        if (friends + (self ? 1 : 0) == 0) return out;
        float f0 = size(friends, self), g = GAP * k;
        float fc = Math.min(f0, columnFit(h, k, friends, self));
        float bar = w - (game[0] + game[2]);
        float ff = Math.min(fc, (bar - 2 * g) / (TILE_W * k));
        if (ff >= MIN) return column(out, FREE, game[0] + game[2] + bar / 2, k, friends, self, ff, true);
        if (!overGame) {
            float col = fc * TILE_W * k + g + RIGHT * k;
            float aspect = game[2] / game[3];
            float gw = Math.min(game[2], w - col), gh = gw / aspect;
            if (gh > h) { gh = h; gw = gh * aspect; }
            out.picture = new float[]{(w - col - gw) / 2, (h - gh) / 2, gw, gh};
            return column(out, IN_STRIP, w - RIGHT * k, k, friends, self, fc, false);
        }
        return corner(out, w, h, 0, k, friends, self, fc);
    }

    /**
     * No game picture (the controller screen): the box {left, top, width, height} px between its header and the
     * controller, else (too small) the top-right corner of a w x h px screen, solid either way.
     */
    static Plan box(int w, int h, float[] b, float k, int friends, boolean self) {
        Plan out = new Plan();
        if (friends + (self ? 1 : 0) == 0) return out;
        float f0 = size(friends, self);
        float fit = b == null ? 0 : rowFit(b[2], b[3], k, friends, self, f0);
        if (fit >= MIN) return row(out, FREE, b[0], b[1], b[2], b[3], k, friends, self, fit);
        corner(out, w, h, 0, k, friends, self, Math.min(f0, columnFit(h, k, friends, self)));
        out.where = FREE; // nothing under it to see through to: solid
        return out;
    }

    // ---- pieces ------------------------------------------------------------------------------------------

    /** The friends' tiles and "You" in a line: their length at full size in design px (gaps not counted). */
    private static float units(int friends, boolean self) { return friends + (self ? SELF : 0); }

    /** The largest scale (at most f0) at which the tiles fit in a row across a box bw x bh px, with gaps around. */
    static float rowFit(float bw, float bh, float k, int friends, boolean self, float f0) {
        int n = friends + (self ? 1 : 0);
        float g = GAP * k;
        float byH = (bh - 2 * g) / (TILE_H * k), byW = (bw - (n + 1) * g) / (units(friends, self) * TILE_W * k);
        return Math.max(0, Math.min(f0, Math.min(byH, byW)));
    }

    /** The largest scale at which the tiles fit in a column down a screen h px high from the corner's top. */
    static float columnFit(float h, float k, int friends, boolean self) {
        int n = friends + (self ? 1 : 0);
        float room = h - TOP * k - (n - 1) * GAP * k - GAP * k;
        return n == 0 ? 1f : Math.max(0.1f, Math.min(1f, room / (units(friends, self) * TILE_H * k)));
    }

    /** A row of tiles at scale f in the middle of the box (bx, by, bw, bh px). */
    private static Plan row(Plan p, int where, float bx, float by, float bw, float bh, float k, int friends, boolean self, float f) {
        int n = friends + (self ? 1 : 0);
        p.where = where;
        p.x = new float[n]; p.y = new float[n]; p.s = new float[n];
        float g = GAP * k, len = f * units(friends, self) * TILE_W * k + (n - 1) * g;
        float x = bx + (bw - len) / 2;
        for (int i = 0; i < n; i++) {
            float s = i < friends ? f : f * SELF;
            p.s[i] = s;
            p.x[i] = x;
            p.y[i] = by + (bh - s * TILE_H * k) / 2;
            x += s * TILE_W * k + g;
        }
        return p;
    }

    /** A column of tiles at scale f from the corner's top: centred on x (centre) or ending at x (its right edge). */
    private static Plan column(Plan p, int where, float x, float k, int friends, boolean self, float f, boolean centre) {
        int n = friends + (self ? 1 : 0);
        p.where = where;
        p.x = new float[n]; p.y = new float[n]; p.s = new float[n];
        float y = TOP * k;
        for (int i = 0; i < n; i++) {
            float s = i < friends ? f : f * SELF, tw = s * TILE_W * k;
            p.s[i] = s;
            p.x[i] = centre ? x - tw / 2 : x - tw;
            p.y[i] = y;
            y += s * TILE_H * k + GAP * k;
        }
        return p;
    }

    /** The top-right corner over the picture, a column at f (shrunk to end on the screen), see-through. */
    private static Plan corner(Plan p, int w, int h, int top, float k, int friends, boolean self, float f) {
        float fc = Math.min(f, columnFit(h - top, k, friends, self));
        column(p, CORNER, w - RIGHT * k, k, friends, self, fc, false);
        for (int i = 0; i < p.y.length; i++) p.y[i] += top;
        return p;
    }
}
