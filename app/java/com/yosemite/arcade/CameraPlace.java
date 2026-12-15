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
 * Wherever that is, a tile never lies over the controller on the screen (a phone's face held sideways lies over the
 * whole screen): what its page says a finger works (TouchFace.keep) is kept clear, the tiles moved, made smaller or,
 * short of room, left out (clearOf). The phone page keeps the same rule in words by a method of its own (phone.html
 * placeCams: a grid of free cells searched from the middle), and the two differ on purpose: each is tuned to its own
 * screen (here the cameras keep to the top-right corner beside or over a game picture; the page has no picture, only
 * a face, and keeps them near the middle), so the same face may get its tiles in different spots. Neither is to be
 * ported to the other.
 *
 * On a phone or tablet's game screen this is one part of GameLayout's plan (stackedPicture, then stackedTiles, there).
 * On a TV every tile stays inside the TV-safe area (onTv; Look.SAFE_X, SAFE_Y): an overscanned TV cuts what lies nearer.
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

    /**
     * How far the tiles keep from the screen's edges, design px: right and top (the corner's margins), bottom (where a
     * column ends), bar (how much of the free bar beside the picture, at the screen's edge, is no room for them).
     */
    static final class Edges {
        final float right, top, bottom, bar;

        Edges(float right, float top, float bottom, float bar) {
            this.right = right;
            this.top = top;
            this.bottom = bottom;
            this.bar = bar;
        }
    }

    /** A phone held sideways: the corner's own margins, a gap at the bottom, the bar beside the picture all of it. */
    static final Edges HAND = new Edges(RIGHT, TOP, GAP, 0);
    /**
     * A TV: its safe area on every side (Look.SAFE_X, SAFE_Y; an overscanned TV cuts what lies nearer), the bar's too.
     * Asked each time: the player may have moved the line (Screen edges).
     */
    static Edges tv() { return new Edges(Look.SAFE_X, Look.SAFE_Y, Look.SAFE_Y, Look.SAFE_X); }

    /** "You" beside a friend's tile. */
    static final float SELF = 0.6f;
    /** Free space that only fits tiles smaller than this (of full size) is no room for them. */
    static final float MIN = 0.4f;
    /**
     * A tile in the bar beside the picture smaller than this (of full size) is too small to see a face across a room:
     * on a TV, when the picture can slide aside, unshrunk, for full-size tiles, it does (sideOnly). 0.27.49's 96 px safe area left a 4:3
     * game's bar 130 px wide, half a tile.
     */
    static final float GOOD = 0.7f;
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
        /** Stacked: the picture sits on the controller (stackedPicture's sits), so the tiles' room is above it. */
        boolean above;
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
     * cut-out), under px kept for the controller under it (GameLayout.under: it never changes for the menu), now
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
        return stacked(w, h, top, under, now, shape, k, friends, self, overGame, strip, null);
    }

    /** The same, never over the controller (keep: clearOf; the corner's column could reach down to it). */
    static Plan stacked(int w, int h, int top, int under, int now, float shape, float k, int friends, boolean self, boolean overGame,
                        int strip, float[][] keep) {
        return stackedTiles(stackedPicture(w, h, top, under, shape, k, friends, self, overGame, false), w, h, top, under, now, k,
                friends, self, strip, keep);
    }

    /**
     * Stacked, the first half: what kind of place the tiles get (where: FREE, CORNER or IN_STRIP; NONE without tiles)
     * and where the picture goes (it moves only for a strip). Decided without what lies at the bottom now (the game
     * menu, the chat: under never changes for them), so opening or closing either never moves the picture; where they
     * cover the tiles' room for now, the tiles wait in the corner (stackedTiles). No tiles placed yet. sits: the
     * picture sits on the controller rather than at the top (a DS / 3DS's upper screen alone: GameLayout), and the
     * tiles' room, or strip, is above it.
     */
    static Plan stackedPicture(int w, int h, int top, int under, float shape, float k, int friends, boolean self, boolean overGame,
                               boolean sits) {
        return stackedPicture(w, h, top, under, shape, k, friends, self, overGame, sits ? AT_BOTTOM : AT_TOP);
    }

    /** Where the picture goes in the room above the controller: at the top, in the middle, or down on the controller. */
    static final int AT_TOP = 0, AT_MIDDLE = 1, AT_BOTTOM = 2;
    /** The player's words for it (Store.picPlace; the controller's settings, pad_touch.js PadTouch.VALUES.pic). */
    static final String[] AT_NAMES = {"Top", "Middle", "Bottom"};

    /**
     * The same with the picture at the player's place (at: AT_TOP, AT_MIDDLE, AT_BOTTOM; Michael, 2026-12-15). In the middle the
     * tiles keep to the room under it; at the bottom, to the room above it.
     */
    static Plan stackedPicture(int w, int h, int top, int under, float shape, float k, int friends, boolean self, boolean overGame,
                               int at) {
        boolean sits = at == AT_BOTTOM;
        float[] p = sat(GameLayout.place(w, h, top, under, shape), h, top, under, at);
        Plan out = new Plan();
        out.picture = p;
        out.above = sits;
        if (friends + (self ? 1 : 0) == 0) return out;
        float f0 = size(friends, self), g = GAP * k;
        int where = FREE;
        if (rowFit(w, free(p, h, top, under, sits), k, friends, self, f0) < MIN) {
            where = CORNER;
            if (!overGame) {
                // a strip beside the picture: the picture shrinks just enough for a row of tiles at their size
                float[] q = sat(GameLayout.place(w, h, top, Math.round(under + f0 * TILE_H * k + 2 * g), shape), h, top, under, at);
                if (q[3] > 0 && rowFit(w, free(q, h, top, under, sits), k, friends, self, f0) >= MIN) {
                    out.picture = q;
                    where = IN_STRIP;
                }
            }
        }
        out.where = where;
        return out;
    }

    /** The picture p moved down to sit on the under px at the screen's foot (AT_BOTTOM), halfway there (AT_MIDDLE), else as it is. */
    private static float[] sat(float[] p, int h, int top, int under, int at) {
        float low = h - under - p[3];
        if (at == AT_BOTTOM) p[1] = Math.max(p[1], low);
        else if (at == AT_MIDDLE) p[1] = Math.max(p[1], Math.round((top + low) / 2));
        return p;
    }

    /** Stacked: the px free for a row of tiles: above the picture p where it sits on the controller (above), else under it. */
    private static float free(float[] p, int h, int top, int under, boolean above) {
        return above ? p[1] - top : h - under - (p[1] + p[3]);
    }

    /**
     * Stacked, the second half: the tiles for the place stackedPicture chose (p, its picture kept), now px taken at the
     * bottom right now (the controller, the chat's sheet, or the game menu over its place), strip px left at the foot
     * of the room for the message strip, never over the controller (keep: clearOf).
     */
    static Plan stackedTiles(Plan p, int w, int h, int top, int under, int now, float k, int friends, boolean self, int strip,
                             float[][] keep) {
        if (friends + (self ? 1 : 0) == 0) return p;
        return clearOf(stackedRow(p, w, h, top, under, now, k, friends, self, strip), keep, w, h, top, k, friends, self);
    }

    private static Plan stackedRow(Plan out, int w, int h, int top, int under, int now, float k, int friends, boolean self, int strip) {
        float f0 = size(friends, self);
        int where = out.where;
        if (out.above) { // the room above a picture sitting on the controller: nothing at the bottom reaches it
            float room = out.picture[1] - top, fit = rowFit(w, room, k, friends, self, f0);
            if (where != CORNER && fit >= MIN) return row(out, where, 0, top, w, room, k, friends, self, fit);
            return corner(out, w, h, top, k, friends, self, f0, HAND);
        }
        float bottom = h - Math.max(now, under), foot = out.picture[1] + out.picture[3];
        float fit = rowFit(w, bottom - foot, k, friends, self, f0);
        if (where != CORNER && strip > 0) {
            float clear = rowFit(w, bottom - strip - foot, k, friends, self, f0);
            if (clear >= MIN) return row(out, where, 0, foot, w, bottom - strip - foot, k, friends, self, clear);
        }
        if (where != CORNER && fit >= MIN) return row(out, where, 0, foot, w, bottom - foot, k, friends, self, fit);
        return corner(out, w, h, top, k, friends, self, f0, HAND);
    }

    /**
     * Side by side (a TV; a phone held sideways): the game's picture at game {left, top, width, height} px on a w x h
     * px screen, nothing under it. The empty bar beside it at the right is free space; a strip is a column at the
     * right with the picture shrunk and moved left just enough.
     */
    static Plan side(int w, int h, float[] game, float k, int friends, boolean self, boolean overGame) {
        return side(w, h, game, k, friends, self, overGame, null);
    }

    /**
     * The same, never over the controller lying over the screen (keep: clearOf). A strip whose column has no room
     * clear of it is no strip: the picture stays as it was and the tiles go where clearOf finds room.
     */
    static Plan side(int w, int h, float[] game, float k, int friends, boolean self, boolean overGame, float[][] keep) {
        Plan p = sideOnly(w, h, game, k, friends, self, overGame, HAND);
        Plan q = clearOf(p, keep, w, h, 0, k, friends, self);
        if (q != p && p.where == IN_STRIP && q.where != IN_STRIP) {
            Plan over = sideOnly(w, h, game, k, friends, self, true, HAND);
            q = clearOf(over, keep, w, h, 0, k, friends, self);
            q.picture = game;
        }
        return q;
    }

    /**
     * A TV: as side (nothing on its screen takes a finger), every tile inside the TV-safe area (tv()): the bar beside a
     * 4:3 picture up to the safe line, the corner and the strip that far in from the right and the top, a column ending
     * that far above the bottom. The picture itself still fills the screen (a strip only shrinks it, as before).
     */
    static Plan onTv(int w, int h, float[] game, float k, int friends, boolean self, boolean overGame) {
        return sideOnly(w, h, game, k, friends, self, overGame, tv());
    }

    private static Plan sideOnly(int w, int h, float[] game, float k, int friends, boolean self, boolean overGame, Edges e) {
        Plan out = new Plan();
        out.picture = game;
        if (friends + (self ? 1 : 0) == 0) return out;
        float f0 = size(friends, self), g = GAP * k;
        float fc = Math.min(f0, columnFit(h, k, friends, self, e));
        // the free bar beside the picture, up to the screen's edge (a TV: its safe line, room enough on that side)
        float bar = w - e.bar * k - (game[0] + game[2]), outer = e.bar > 0 ? 0 : g, room = bar - g - outer;
        float ff = Math.min(fc, room / (TILE_W * k));
        float col = fc * TILE_W * k + g + e.right * k;
        // a TV whose bar fits only small tiles, while the picture can slide aside at its own size: a column at fc beside
        // it (a phone keeps its picture where its controller lies around it)
        boolean slide = e != HAND && ff < Math.min(GOOD, fc) && game[2] <= w - col;
        if (ff >= MIN && !slide) return column(out, FREE, game[0] + game[2] + g + room / 2, e.top * k, k, friends, self, ff, true);
        if (!overGame || slide) {
            float aspect = game[2] / game[3];
            float gw = Math.min(game[2], w - col), gh = gw / aspect;
            if (gh > h) { gh = h; gw = gh * aspect; }
            out.picture = new float[]{(w - col - gw) / 2, (h - gh) / 2, gw, gh};
            return column(out, IN_STRIP, w - e.right * k, e.top * k, k, friends, self, fc, false);
        }
        return corner(out, w, h, 0, k, friends, self, fc, e);
    }

    /**
     * No game picture (the controller screen): the box {left, top, width, height} px between its header and the
     * controller, else (too small) the top-right corner of a w x h px screen, solid either way.
     */
    static Plan box(int w, int h, float[] b, float k, int friends, boolean self) {
        return box(w, h, b, k, friends, self, null);
    }

    /** The same, never over the controller (keep: clearOf). */
    static Plan box(int w, int h, float[] b, float k, int friends, boolean self, float[][] keep) {
        Plan out = new Plan();
        if (friends + (self ? 1 : 0) == 0) return out;
        float f0 = size(friends, self);
        float fit = b == null ? 0 : rowFit(b[2], b[3], k, friends, self, f0);
        if (fit >= MIN) return clearOf(row(out, FREE, b[0], b[1], b[2], b[3], k, friends, self, fit), keep, w, h, 0, k, friends, self);
        corner(out, w, h, 0, k, friends, self, Math.min(f0, columnFit(h, k, friends, self)), HAND);
        out.where = FREE; // nothing under it to see through to: solid
        return clearOf(out, keep, w, h, 0, k, friends, self);
    }

    // ---- the controller's own room ----------------------------------------------------------------------

    /**
     * Never over the controller: keep holds where a finger works the controller on the screen now, {left, top,
     * right, bottom} px (every control's touch area and drawing, and its bar: the face page says, TouchFace.keep),
     * null or empty for none. A plan whose tiles touch none of it stays as it is. Otherwise the tiles move to the
     * top-most clear spot (the right-most of those: the cameras' side), as a column or a row, at the largest size
     * that has one, down to MIN; short of room for every tile, "You" gives way first, then the last friends'; with
     * room for none, none shows. Over the picture they are see-through (CORNER); clear of it as solid as before.
     * picture: the game's picture {left, top, width, height} px, or null (none: the controller screen); top: px kept
     * clear at the screen's top (the camera cut-out).
     */
    static Plan clearOf(Plan p, float[][] keep, int w, int h, int top, float k, int friends, boolean self) {
        if (keep == null || keep.length == 0 || p.s.length == 0 || clear(p, keep, k)) return p;
        int n = friends + (self ? 1 : 0);
        float f0 = friends > 0 ? p.s[0] : p.s[0] / SELF;
        for (int m = n; m > 0; m--) {
            boolean sf = self && m == n; // "You" gives way first, then the last friends'
            int fr = sf ? friends : Math.min(friends, m);
            if (fr + (sf ? 1 : 0) == 0) break;
            for (float f = Math.min(f0, size(fr, sf)); ; f = Math.max(MIN, f * 0.9f)) {
                Plan q = spot(p, keep, w, h, top, k, fr, sf, f);
                if (q != null) return q;
                if (f <= MIN) break;
            }
        }
        Plan none = new Plan();
        none.where = p.where;
        none.picture = p.picture;
        return none;
    }

    /** No tile of the plan reaches into keep (with half a gap around it). */
    static boolean clear(Plan p, float[][] keep, float k) {
        for (int i = 0; i < p.s.length; i++) {
            float tw = p.s[i] * TILE_W * k, th = p.s[i] * TILE_H * k;
            if (!clear(p.x[i], p.y[i], tw, th, keep, k)) return false;
        }
        return true;
    }

    private static boolean clear(float x, float y, float bw, float bh, float[][] keep, float k) {
        float m = GAP * k / 2;
        for (float[] r : keep) {
            if (r == null || r.length < 4) continue;
            if (x < r[2] + m && x + bw > r[0] - m && y < r[3] + m && y + bh > r[1] - m) return false;
        }
        return true;
    }

    /**
     * The tiles (fr friends' at f, "You" or not) as a column or a row at the top-most clear spot, the right-most
     * of those, inside the screen below top; null when there is none at this size. The spots tried are the
     * corner's and those just beside or under each piece of keep (one of them is the top-most, right-most one).
     */
    private static Plan spot(Plan p, float[][] keep, int w, int h, int top, float k, int fr, boolean sf, float f) {
        int cnt = fr + (sf ? 1 : 0);
        float g = GAP * k, m = g / 2 + 1, units = units(fr, sf);
        float[][] shapes = {
                {f * TILE_W * k, f * units * TILE_H * k + (cnt - 1) * g},  // a column
                {f * units * TILE_W * k + (cnt - 1) * g, f * TILE_H * k}}; // a row
        float bestX = 0, bestY = Float.MAX_VALUE;
        int best = -1;
        float lo = RIGHT * k, y0 = top + TOP * k;
        for (int s = 0; s < (cnt > 1 ? 2 : 1); s++) {
            float bw = shapes[s][0], bh = shapes[s][1], hi = w - RIGHT * k - bw;
            java.util.List<Float> xs = new java.util.ArrayList<>(), ys = new java.util.ArrayList<>();
            xs.add(hi);
            ys.add(y0);
            for (float[] r : keep) {
                if (r == null || r.length < 4) continue;
                xs.add(r[0] - m - bw);
                xs.add(r[2] + m);
                ys.add(r[3] + m);
            }
            for (float y : ys) {
                if (y < y0 || y + bh > h - g || y > bestY + 0.5f) continue;
                for (float x : xs) {
                    if (x < lo || x > hi || !clear(x, y, bw, bh, keep, k)) continue;
                    if (y < bestY - 0.5f || x > bestX) { bestX = x; bestY = y; best = s; }
                }
            }
        }
        if (best < 0) return null;
        Plan q = new Plan();
        q.picture = p.picture;
        float bw = shapes[best][0], bh = shapes[best][1];
        float[] pic = p.picture;
        boolean over = pic != null && bestX < pic[0] + pic[2] && bestX + bw > pic[0] && bestY < pic[1] + pic[3] && bestY + bh > pic[1];
        int where = over ? CORNER : p.where == CORNER ? FREE : p.where;
        if (best == 0) column(q, where, bestX + bw, bestY, k, fr, sf, f, false);
        else row(q, where, bestX, bestY, bw, bh, k, fr, sf, f);
        return q;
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

    /** The largest scale at which the tiles fit in a column down a screen h px high from the corner's top (a phone's). */
    static float columnFit(float h, float k, int friends, boolean self) { return columnFit(h, k, friends, self, HAND); }

    /** The same, keeping e's margins at the top and bottom. */
    static float columnFit(float h, float k, int friends, boolean self, Edges e) {
        int n = friends + (self ? 1 : 0);
        float room = h - e.top * k - (n - 1) * GAP * k - e.bottom * k;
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

    /** A column of tiles at scale f from y px down: centred on x (centre) or ending at x (its right edge). */
    private static Plan column(Plan p, int where, float x, float y, float k, int friends, boolean self, float f, boolean centre) {
        int n = friends + (self ? 1 : 0);
        p.where = where;
        p.x = new float[n]; p.y = new float[n]; p.s = new float[n];
        for (int i = 0; i < n; i++) {
            float s = i < friends ? f : f * SELF, tw = s * TILE_W * k;
            p.s[i] = s;
            p.x[i] = centre ? x - tw / 2 : x - tw;
            p.y[i] = y;
            y += s * TILE_H * k + GAP * k;
        }
        return p;
    }

    /** The top-right corner over the picture below top px, e's margins in, a column at f (shrunk to end on the screen), see-through. */
    private static Plan corner(Plan p, int w, int h, int top, float k, int friends, boolean self, float f, Edges e) {
        float fc = Math.min(f, columnFit(h - top, k, friends, self, e));
        return column(p, CORNER, w - e.right * k, top + e.top * k, k, friends, self, fc, false);
    }
}
