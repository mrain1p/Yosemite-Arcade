package com.yosemite.arcade;

/**
 * Where everything goes on a phone or tablet's game screen (never a TV's): one plan, worked out at once from plain
 * values (In), with every place in it (Plan): the game's picture and the stream's view behind it, the controller's
 * view (the face, its bar, the chat's sheet in its place), what the game menu's sheet leaves, others' camera tiles
 * (CameraPlace), the message strip's slot (PhoneNotes) and a DS / 3DS / Switch's touch zone. Plain Java. The game
 * screen fills In (StreamActivity.layoutIn) and its views only apply the plan (StreamActivity.placePicture,
 * StreamTouchPad.apply, RoomMedia.apply, PhoneNotes.Host.slot).
 *
 * Stacked (upright on a phone, an open Fold either way up, half folded like a laptop): the picture sits at the top
 * below the camera cut-out, as wide as the screen where the controller's room allows (place), the controller at the
 * bottom, others' cameras between. Sideways on a phone the picture is in the middle (middle) with the see-through
 * face over it.
 *
 * What never moves for something else (each was once a bug; each is a test, NothingOnAPhonesGameScreenMovesForSomethingElse):
 * - The picture never moves or changes size for the game menu (under: with the menu open it keeps what it had
 *   without), nor for the chat or the keyboard (the chat's sheet is sized from the picture's foot, never the other
 *   way round). Where the whole sheet doesn't fit under the picture the chat is brief and lies over the picture only
 *   while the keyboard is up (chatSheet).
 * - The upright menu is exactly the controller's room on a phone, the half below the fold half folded, and up to half
 *   the screen on a tablet out of the empty room under the picture (menuSheet).
 * - Camera tiles keep to the room the picture leaves, wait in the corner while the menu or the chat takes that room,
 *   leave the message strip its band (noteBand) and never lie over a control of the face (CameraPlace.clearOf).
 * - The message strip never lies over the controller, its bar, a touch screen worked by finger or a camera tile.
 */
final class GameLayout {
    private GameLayout() { }

    /** The message strip's height for one line (dp; as the bar's buttons). PhoneNotes draws it this tall. */
    static final int NOTE_DP = 36;
    /** The gap around the strip, its side margin, the most it is wide, its foot with nothing under it, its least width sideways (dp). */
    private static final int NOTE_GAP_DP = 8, NOTE_EDGE_DP = 16, NOTE_WANT_DP = 560, NOTE_FOOT_DP = 48, NOTE_LEAST_DP = 120;

    /** What the game screen is now: plain values, px unless said. */
    static final class In {
        /** The window. */
        int w, h;
        /** How far the camera cut-out reaches down at the top (StreamActivity.topInset). */
        int top;
        /** px per dp, and px per design px of others' camera tiles (RoomMedia). */
        float d = 1, k = 1;
        /** Half folded like a laptop (Hinge): the controller takes the half below the fold. */
        boolean folded;
        /** Device.tablet: the upright menu may take half the screen. */
        boolean tablet;
        /** The game shows: it ran, it isn't ending, no loading page lies over it. */
        boolean live;
        /**
         * The game's part of the stream's picture {x0, y0, x1, y1 (0..1), its shape, the game's own shape}
         * (StreamActivity.gamePart) with something under the picture, and with nothing under it (a DS's lower screen is
         * cut off only while the controller sits there, Touch is off and the upper screen alone fills the room: bothFit).
         */
        float[] partUnder = {0, 0, 1, 1, 16 / 9f, 16 / 9f}, partAlone = {0, 0, 1, 1, 16 / 9f, 16 / 9f};
        /** A DS / 3DS's lower screen, or the whole Switch picture, inside the game {left, top, right, bottom} (StreamTouchPad.touchScreen), or null. */
        float[] touchScreen;
        /** Touch is on: a finger on the lower screen is the seat's mouse. */
        boolean touchOn;
        /** Stacked: where the player wants the picture in the room above the controller (CameraPlace.AT_TOP, AT_MIDDLE, AT_BOTTOM; Store.picPlace). */
        int picAt;
        /** There is a finger controller (StreamTouchPad), shown (not hidden). */
        boolean pad, shown;
        /** Stacked: what its bar and face take under the picture when shown (StreamTouchPad.room). */
        int room;
        /**
         * The bar's chat is open on screen, the keyboard's height its quick pad is sized for, and the keyboard over the
         * screen's foot now while the chat is brief (TouchFace.chatBrief; 0: down, or a whole sheet).
         */
        boolean chat;
        int kb, kbUp;
        /** Sideways: where the bar ends on the right (0: no bar, -1: there but not laid out yet). */
        int barRight;
        /**
         * Where a finger works the face {left, top, right, bottom}, px from its view's top left (TouchFace.keep), or
         * null (hidden); and where that view started as last placed (under the game menu the face keeps the places it
         * had, so the tiles don't move for the menu).
         */
        float[][] keep;
        int keepTop;
        /** The game menu is open, as the upright sheet (else the sidebar), the sheet this many px tall. */
        boolean menu, menuSheet;
        int sheetH;
        /** The screen has others' camera tiles (RoomMedia): friends' and "You"; over the game when there is no free room (CameraPlace.overGame). */
        boolean cameras;
        int friends;
        boolean self, overGame;
    }

    /** One plan: every place on the screen at once. */
    static final class Plan {
        /** The picture is above the controller (else in the middle, the face over it). */
        boolean stacked;
        /** The game's picture {left, top, width, height}. */
        float[] picture;
        /** The stream's whole picture (bars and all) that puts the game there: {left, top, width, height}. */
        int[] surface;
        /** The room kept under the picture (never changes for the menu), and what lies at the bottom now. */
        int under, bottom;
        /** The controller's view shows, upright (else sideways over the screen), only its bar on the menu's sheet. */
        boolean face, tall, barOnly;
        /** Its chat's sheet is brief (TouchFace.chatBrief): the whole one doesn't fit under the picture. */
        boolean chatBrief;
        /** Its height (-1: the whole screen), what is left under it (the menu's sheet), where it starts. */
        int faceHeight, faceBelow, faceTop;
        /** Others' camera tiles, or null for none. */
        CameraPlace.Plan tiles;
        /** The lower screen's touch zone {left, top, width, height}, and the game inside the stream's picture; null: none. */
        int[] zone;
        float[] zoneGame;
        /** The message strip's slot {left, width, y, PhoneNotes.TOP or BOTTOM}; null: nowhere to show it now. */
        int[] note;
    }

    /** The plan for the screen as In says it is. */
    static Plan plan(In in) {
        Plan p = new Plan();
        int w = in.w, h = in.h, bar = barPx(in.d);
        boolean stack = stacked(w, h, in.folded);
        p.stacked = stack;
        // the controller: up while shown over a live game; its face (or the chat in its place) while no menu is open;
        // under the open upright menu, its bar alone stays, on top of the menu's sheet
        boolean up = in.pad && in.shown && in.live, visible = up && !in.menu, sheet = in.menu && in.menuSheet;
        p.barOnly = up && sheet;
        int room = in.pad ? in.room : 0;
        int height = visible && stack ? room : 0;
        // what lies at the bottom: the menu's sheet with the bar on it, or the controller (0: hidden, or sideways)
        int padH = sheet ? in.sheetH + (p.barOnly ? bar : 0) : height;
        // the room the picture leaves under it: the controller's when shown, also while the menu is open over where it
        // was; none when hidden, menu or not. The picture never moves for the menu
        p.under = !stack ? 0 : !in.pad ? padH : under(in.menu, in.shown, room, padH);
        float[] part = part(in, stack, p.under);
        // stacked: the picture first, with others' cameras' kind of place (a strip is the one thing that moves it; never
        // what lies at the bottom now), then the chat's sheet from its foot, then the tiles around both
        CameraPlace.Plan pic = stack ? stackedPicture(in, p.under, part) : null;
        float[] at = stack ? pic.picture : middle(w, h, part[4]);
        int foot = stack ? Math.round(at[1] + at[3]) : 0;
        // the chat upright: a sheet in the controller's place and the empty room above it, sized for the keyboard;
        // brief where the whole sheet doesn't fit under the picture
        // (known with the chat closed too, so the page has its form before it opens)
        int taken = height;
        p.chatBrief = stack && foot > 0 && TouchFace.chatBrief(in.d, in.kb, h - foot);
        if (height > 0 && in.chat) taken = chatSheet(in.d, h, in.kb, height, foot, in.top, p.chatBrief ? in.kbUp : 0);
        p.bottom = sheet || !in.pad ? padH : taken;
        // the controller's view: the upright face (or the chat's sheet) at the bottom, the bar alone on the menu's
        // sheet, or the sideways face over the whole screen
        p.face = p.barOnly || visible;
        if (p.face) {
            p.tall = p.barOnly || stack;
            p.faceHeight = p.barOnly ? bar : p.tall ? taken : -1;
            p.faceBelow = p.barOnly ? in.sheetH : 0;
            p.faceTop = p.tall ? h - p.faceHeight - p.faceBelow : 0;
        }
        if (in.cameras) {
            // never over the controller, counted from where its view is now (under the menu: where it was)
            float[][] keep = keepAt(in.keep, p.face && !p.barOnly ? p.faceTop : in.keepTop);
            p.tiles = stack ? CameraPlace.stackedTiles(pic, w, h, in.top, p.under, p.bottom, in.k, in.friends, in.self, noteBand(in.d), keep)
                    : CameraPlace.side(w, h, at, in.k, in.friends, in.self, in.overGame, keep);
            at = p.tiles.picture;
        }
        p.picture = at;
        // the stream's whole picture, bars and all, that puts the game's part where the plan says
        float x0 = part[0], y0 = part[1], fw = at[2] / (part[2] - x0), fh = at[3] / (part[3] - y0);
        float left = at[0] - x0 * fw, top = at[1] - y0 * fh;
        p.surface = new int[]{Math.round(left), Math.round(top), Math.round(fw), Math.round(fh)};
        // a touch screen by finger (DS / 3DS lower screen, Switch): over it while nothing lies over it
        if (in.pad && in.touchScreen != null && in.touchOn && in.live && !in.menu && !in.chat && fw > 0 && fh > 0) {
            float[] g = gameIn(part[5], fw / fh), s = in.touchScreen;
            float gw = g[2] - g[0], gh = g[3] - g[1];
            int l = Math.round(left + (g[0] + s[0] * gw) * fw), t = Math.round(top + (g[1] + s[1] * gh) * fh);
            p.zone = new int[]{l, t, Math.round(left + (g[0] + s[2] * gw) * fw) - l, Math.round(top + (g[1] + s[3] * gh) * fh) - t};
            p.zoneGame = g;
        }
        p.note = note(in, p);
        return p;
    }

    /**
     * Where the message strip goes. Stacked: just above what lies at the bottom (the controller's bar, the chat, the
     * game menu's sheet; with none, near the screen's foot), under the picture; never on a touch screen worked by finger
     * (a DS's lower screen: above it; a Switch's whole picture with no room above: none, the bar counts the unread).
     * Sideways: at the top in the middle, beside the bar and left of others' cameras (no face has a button that high);
     * none while the menu's sidebar lies over the game (its Party tab has the lines), or the bar isn't laid out yet.
     */
    private static int[] note(In in, Plan p) {
        int w = in.w, gap = dp(in.d, NOTE_GAP_DP), edge = dp(in.d, NOTE_EDGE_DP), want = dp(in.d, NOTE_WANT_DP);
        if (p.stacked) {
            int foot = in.h - (p.bottom > 0 ? p.bottom + gap : dp(in.d, NOTE_FOOT_DP));
            if (p.zone != null) { // (a finger on the touch screen is the game's) where it would lie on it: above it, or none
                int high = dp(in.d, NOTE_DP), zt = p.zone[1], zb = zt + p.zone[3];
                if (foot - high < zb && foot > zt) {
                    if (zt - gap - high < in.top) return null; // (a Switch: the zone is the whole picture, at the top)
                    foot = zt - gap;
                }
            }
            int[] x = NoteQueue.across(w, edge, w - edge, want);
            return new int[]{x[0], x[1], foot, PhoneNotes.BOTTOM};
        }
        if (in.menu) return null;
        int top = in.top + gap, from = edge, to = w - edge;
        int bar = in.pad ? in.barRight : 0;
        if (bar < 0) return null; // the bar is there, but not yet where (TouchFace.Sink.barMoved places it again)
        if (bar > 0) from = Math.max(from, bar + gap);
        if (p.tiles != null) to = Math.min(to, Math.round(leftOf(p.tiles, in.k, top, top + dp(in.d, NOTE_DP))) - gap);
        int[] x = NoteQueue.across(w, from, to, want);
        return x[1] < dp(in.d, NOTE_LEAST_DP) ? null : new int[]{x[0], x[1], top, PhoneNotes.TOP};
    }

    /**
     * Upright: the game menu's sheet height in px for a menu opened now (PlayMenu.sheet): the controller's room, shown
     * or hidden (menuSheet), out of the room under the picture as it stands with the menu closed. With the controller
     * up its bar stays, on top of the sheet: the sheet leaves it its room, so on a phone the bar is where it was.
     */
    static int menuHeight(In in) {
        int room = in.pad ? in.room : 0, under = in.pad && in.shown ? room : 0;
        float[] at = stackedPicture(in, under, part(in, true, under)).picture; // (where plan puts it)
        return menuSheet(room, in.h, at[1] + at[3], in.tablet) - (in.pad && in.shown && in.live ? barPx(in.d) : 0);
    }

    // ---- the picture's part and place: one home, for plan and menuHeight ----------------------------------

    /**
     * The game's part of the stream's picture that shows (In.partUnder or partAlone) with under px left under the picture
     * (stack: above the controller; sideways nothing is under it): a DS / 3DS's upper screen alone only where both screens
     * don't fit (bothFit).
     */
    static float[] part(In in, boolean stack, int under) {
        return under > 0 && !(stack && bothFit(in.w, in.h, in.top, under, in.partUnder[4], in.partAlone[4])) ? in.partUnder : in.partAlone;
    }

    /**
     * Stacked: where the picture of part goes with under px left under it, and others' cameras' kind of place
     * (CameraPlace.stackedPicture; none without cameras). The upper screen alone with the lower one under it in the
     * stream's picture sits on the controller, so no strip of the lower one shows (P24); the tiles then go above it.
     */
    private static CameraPlace.Plan stackedPicture(In in, int under, float[] part) {
        boolean sits = part == in.partUnder && in.partUnder[3] < in.partAlone[3] - 1e-4f;
        return CameraPlace.stackedPicture(in.w, in.h, in.top, under, part[4], in.k, in.cameras ? in.friends : 0, in.cameras && in.self,
                in.overGame, sits ? CameraPlace.AT_BOTTOM : in.picAt);
    }

    // ---- the pieces ---------------------------------------------------------------------------------------

    /**
     * The face goes under the picture (the upright face) rather than see-through over it: upright, and either way up
     * on a near-square window (an open Fold), where sideways would leave the picture too little room beside it; and
     * half folded like a laptop (Hinge).
     */
    static boolean stacked(int w, int h, boolean folded) {
        return h > w || Device.nearSquare(w, h) || folded;
    }

    /**
     * Upright on a screen h px tall: the game menu sheet's height in px. The picture sits at the top, its foot at
     * below px, and never moves for the menu. On a phone the sheet is exactly the controller's own room (the bar and
     * the face; half folded, the half below the fold), in its place; what doesn't fit scrolls inside the sheet. On a
     * tablet the face stops growing (TouchFace.MAX) while the screen doesn't, so its room can be a quarter of the
     * height, a list of two rows: there the sheet takes up to half the screen, but only out of the empty room between
     * the picture and the controller, never over the picture. Before there is a controller to measure (padRoom 0), a
     * bit over half of the screen (the picture is then placed above it).
     */
    static int menuSheet(int padRoom, int h, float below, boolean tablet) {
        if (padRoom <= 0) return Math.round(h * .55f);
        int s = Math.min(padRoom, h);
        if (!tablet) return s;
        int free = (int) Math.floor(h - below); // from the picture's foot to the bottom of the screen
        return Math.max(s, Math.min(h / 2, free));
    }

    /**
     * Stacked: the game's picture at the top of a w x h px screen, below its top px (the camera cut-out), with padH px
     * at the bottom taken (the controller, or the game menu sheet in its place; 0 for none), the picture of shape (its
     * width over its height): {left, top, width, height} in px. As wide as the screen unless that is too tall for the
     * room between; then as tall as that room, in the middle across. What is left between the picture and the
     * controller is the cameras' (or black).
     */
    static float[] place(int w, int h, int top, int padH, float shape) {
        float room = Math.max(0, h - top - padH), pw = w, ph = w / shape;
        if (ph > room) { ph = room; pw = ph * shape; }
        return new float[]{(w - pw) / 2, top, pw, ph};
    }

    /**
     * Stacked: a DS or 3DS's upper screen alone (of shape upper), as wide as the w x h px screen, leaves room under it
     * above the controller (padH px; top: the camera cut-out), and both screens (of shape both) fit there at least
     * BOTH_LEAST as wide: then both show, rather than the top of the lower screen cut off by the controller (P24,
     * 2026-12-10). Otherwise the upper screen shows alone, sitting on the controller (plan): nothing of the lower one
     * is left to see. A 20:9 phone shows both at about 96 % of the width, an 18:9 one at 78 %; a 16:9 one the upper alone.
     */
    static boolean bothFit(int w, int h, int top, int padH, float upper, float both) {
        float room = h - top - padH;
        if (upper <= 0 || both <= 0 || both >= upper || w / upper >= room - 1) return false;
        return Math.min(w, room * both) >= BOTH_LEAST * w;
    }

    /** Both screens of a DS / 3DS show upright only this wide at least, against the upper screen alone (bothFit). */
    static final float BOTH_LEAST = 0.75f;

    /**
     * Stacked: the px the picture leaves under it (place's padH). menu: a game menu is open (over where the controller
     * was); shown: the controller is shown (not hidden); room: its room; now: what the controller takes now (its room,
     * or 0 hidden). With a menu open the picture keeps what it had without: the controller's room when shown, nothing
     * when hidden (the menu then lies over the picture's foot where that reaches so far). So opening or closing the
     * menu never moves the picture or changes its size.
     */
    static int under(boolean menu, boolean shown, int room, int now) {
        return menu ? (shown ? room : 0) : now;
    }

    /**
     * Nothing under the picture (sideways on a phone or tablet, the face see-through over it): the picture as large as
     * the w x h px screen allows, in its middle: {left, top, width, height} in px.
     */
    static float[] middle(int w, int h, float shape) {
        float pw = w, ph = w / shape;
        if (ph > h) { ph = h; pw = ph * shape; }
        return new float[]{(w - pw) / 2, (h - ph) / 2, pw, ph};
    }

    /**
     * The game inside the stream's picture {left, top, right, bottom} (0..1): a game of shape game (width over height)
     * drawn as large as it fits, in the middle of a picture of shape picture.
     */
    static float[] gameIn(float game, float picture) {
        float cw = game < picture ? game / picture : 1f, ch = game > picture ? picture / game : 1f;
        return new float[]{(1 - cw) / 2, (1 - ch) / 2, (1 + cw) / 2, (1 + ch) / 2};
    }

    /**
     * Stacked with the chat open: the controller's view as tall as the chat's sheet (TouchFace.chatSheet), in px: in
     * the controller's place (pad px) and the empty room above it, up to the picture's foot (px from the top). The
     * picture never moves for it, and the keyboard then slides over the sheet's quick pad alone. Where the whole sheet
     * doesn't fit under the picture (TouchFace.chatBrief: an open Fold, a picture taller than wide) it is brief and
     * keeps to the room under the picture (TouchFace.briefSheet); only while the keyboard is up (up px) does it reach
     * over the picture's foot, ending above the keyboard.
     */
    static int chatSheet(float d, int h, int kb, int pad, int foot, int top, int up) {
        int free = foot > 0 ? h - foot : 0;
        int sheet = TouchFace.chatBrief(d, kb, free) ? TouchFace.briefSheet(d, pad, free, up) : TouchFace.chatSheet(d, h, kb, pad, free);
        return Math.max(pad, Math.min(sheet, h - top));
    }

    /** The band a one-line message strip takes just above the bar upright, with the gap under it (px): others' cameras leave it. */
    static int noteBand(float d) { return dp(d, NOTE_DP + NOTE_GAP_DP); }

    /** The controller's bar, in px. */
    static int barPx(float d) { return Math.round(TouchFace.BAR_DP * d); }

    /**
     * The left edge (px) of the tiles that reach into the band from top to bottom px, or Float.MAX_VALUE when none does
     * (the message strip keeps clear of them). k: px per design px.
     */
    static float leftOf(CameraPlace.Plan p, float k, float top, float bottom) {
        float left = Float.MAX_VALUE;
        if (p == null) return left;
        for (int i = 0; i < p.s.length; i++) {
            float y = p.y[i], hh = CameraPlace.TILE_H * k * p.s[i];
            if (y < bottom && y + hh > top) left = Math.min(left, p.x[i]);
        }
        return left;
    }

    /** The face's keep (px from its view's top left) on the screen, its view starting top px down; null stays null. */
    static float[][] keepAt(float[][] keep, int top) {
        if (keep == null) return null;
        float[][] out = new float[keep.length][];
        for (int i = 0; i < keep.length; i++) {
            float[] r = keep[i];
            out[i] = r == null || r.length < 4 ? r : new float[]{r[0], r[1] + top, r[2], r[3] + top};
        }
        return out;
    }

    /** dp to px, as Look.dp counts them. */
    static int dp(float d, float v) { return Math.round(v * d); }
}
