package com.yosemite.arcade;

/**
 * GameLayout.plan: a phone or tablet's game screen is laid out by one plan, and nothing on it moves for something
 * else. Each case here was once a bug, fixed in a different class before the plan was one (2026-12-06 to 12-08):
 * opening the game menu moved the picture (0f0a068) or, with the controller hidden, shrank it (ff7c9d5); half folded
 * it slid across the fold (bb28ac6); a tablet's menu was two rows (89b1d0b); typing moved the picture (70cf109) and
 * the chat covered it (5ec64ab); camera tiles lay over the chat (a12cba8); a message overlapped a tile (287a1d7); a
 * tile covered a button (85fd614). A 1080 x 2400 phone at density 2.625 with a punch-hole camera, as on the emulator.
 */
public final class NothingOnAPhonesGameScreenMovesForSomethingElse {
    private static final int W = 1080, H = 2400, TOP = 100, NES = 272;
    private static final float D = 2.625f, K = 2400 / 1920f, WIDE = 16 / 9f, SQUARE = 4 / 3f;

    /** The game's part of a 16:9 stream picture, as StreamActivity.gamePart works it out: {x0, y0, x1, y1, shape, game}. */
    private static float[] part(float game, float y0, float y1) {
        float f = 16 / 9f, cw = game < f ? game / f : 1f, ch = game > f ? f / game : 1f;
        float x0 = (1 - cw) / 2, x1 = x0 + cw, top = (1 - ch) / 2 + y0 * ch, bottom = (1 - ch) / 2 + y1 * ch;
        return new float[]{x0, top, x1, bottom, (x1 - x0) * f / (bottom - top), game};
    }

    /** A phone upright playing a game of this shape with the controller up (face design px tall). */
    private static GameLayout.In upright(int w, int h, float d, int top, int face, float game) {
        GameLayout.In in = new GameLayout.In();
        in.w = w; in.h = h; in.top = top; in.d = d; in.k = Math.max(w, h) / 1920f;
        in.live = true; in.pad = true; in.shown = true;
        in.partUnder = part(game, 0, 1);
        in.partAlone = in.partUnder;
        in.room = TouchFace.stackedHeight(d, w, h, top, face, game);
        in.kb = Math.round(TouchFace.KEYBOARD_DP * d);
        return in;
    }

    private static GameLayout.In phone(float game) { return upright(W, H, D, TOP, NES, game); }

    /** The same screen with the upright game menu opened now, at the height it opens with. */
    private static GameLayout.In withMenu(GameLayout.In in) {
        int sheet = GameLayout.menuHeight(in);
        in.menu = true;
        in.menuSheet = true;
        in.sheetH = sheet;
        return in;
    }

    private static void same(float[] a, float[] b, String why) {
        for (int i = 0; i < 4; i++) T.yes(Math.abs(a[i] - b[i]) < .01f, why + " (" + i + "): " + a[i] + " against " + b[i]);
    }

    private static float foot(GameLayout.Plan p) { return p.picture[1] + p.picture[3]; }

    private static float tileBottom(CameraPlace.Plan t, int i, float k) { return t.y[i] + t.s[i] * CameraPlace.TILE_H * k; }

    // ---- the menu -----------------------------------------------------------------------------------------

    /** 0f0a068: upright on a phone, opening the game menu no longer moves the picture. */
    public static void testOpeningTheGameMenuNeverMovesThePicture() {
        int[][] phones = {{1080, 2400}, {1080, 2520}, {720, 1600}, {1440, 3120}};
        float[] dens = {2.625f, 2.8f, 2f, 3.5f};
        for (int i = 0; i < phones.length; i++) for (int face : new int[]{262, 390, 460}) for (float game : new float[]{WIDE, SQUARE}) {
            String what = phones[i][0] + "x" + phones[i][1] + ", face " + face + ", shape " + game;
            GameLayout.Plan closed = GameLayout.plan(upright(phones[i][0], phones[i][1], dens[i], 0, face, game));
            GameLayout.Plan open = GameLayout.plan(withMenu(upright(phones[i][0], phones[i][1], dens[i], 0, face, game)));
            same(closed.picture, open.picture, what + ": the picture stays");
            T.yes(open.barOnly, what + ": the bar alone stays, on the menu");
            T.eq(closed.faceTop, open.faceTop, what + ": the bar is where it was, on the menu's sheet");
        }
        // with friends' cameras in a strip (two players here): the strip's picture stays too
        GameLayout.In in = phone(WIDE);
        in.cameras = true; in.k = K; in.friends = 2; in.overGame = false;
        GameLayout.Plan closed = GameLayout.plan(in);
        GameLayout.In open = phone(WIDE);
        open.cameras = true; open.k = K; open.friends = 2; open.overGame = false;
        same(closed.picture, GameLayout.plan(withMenu(open)).picture, "a strip of cameras: the picture stays");
    }

    /** ff7c9d5: with the controller hidden, opening the game menu no longer shrinks the picture. */
    public static void testWithTheControllerHiddenOpeningTheMenuNeverShrinksThePicture() {
        // the open Fold on its side, the NES face at its minimum: hidden, the picture is wider than with the controller
        GameLayout.In in = upright(2184, 1968, D, 0, NES, SQUARE);
        in.shown = false;
        GameLayout.Plan hidden = GameLayout.plan(in);
        GameLayout.In shownIn = upright(2184, 1968, D, 0, NES, SQUARE);
        T.yes(hidden.picture[2] > GameLayout.plan(shownIn).picture[2] + 1, "(hiding does make the picture larger here)");
        GameLayout.In menu = upright(2184, 1968, D, 0, NES, SQUARE);
        menu.shown = false;
        same(hidden.picture, GameLayout.plan(withMenu(menu)).picture, "hidden, the menu leaves the picture as it is");
        // a DS hidden shows both screens; the menu keeps them both
        GameLayout.In ds = upright(W, H, D, TOP, 420, 256 / 384f);
        ds.shown = false;
        ds.partUnder = part(256 / 384f, 0, .5f);
        ds.partAlone = part(256 / 384f, 0, 1);
        GameLayout.Plan dsHidden = GameLayout.plan(ds);
        T.eq(ds.partAlone[1], 0f, "(both screens)");
        GameLayout.In dsMenu = upright(W, H, D, TOP, 420, 256 / 384f);
        dsMenu.shown = false;
        dsMenu.partUnder = ds.partUnder;
        dsMenu.partAlone = ds.partAlone;
        GameLayout.Plan dsOpen = GameLayout.plan(withMenu(dsMenu));
        same(dsHidden.picture, dsOpen.picture, "a DS hidden: the menu keeps both screens where they were");
        T.eq(dsHidden.surface[3], dsOpen.surface[3], "and the stream's picture the same size");
    }

    /** bb28ac6: half folded with the screen upright, opening the game menu keeps the picture above the fold. */
    public static void testHalfFoldedTheMenuKeepsThePictureAboveTheFold() {
        int w = 1840, h = 2208;
        for (float game : new float[]{WIDE, SQUARE}) {
            GameLayout.In in = upright(w, h, D, 0, NES, game);
            in.folded = true;
            in.room = h - h / 2; // StreamTouchPad.room half folded
            GameLayout.Plan closed = GameLayout.plan(in);
            GameLayout.In m = upright(w, h, D, 0, NES, game);
            m.folded = true;
            m.room = h - h / 2;
            GameLayout.Plan open = GameLayout.plan(withMenu(m));
            T.yes(foot(open) <= h / 2f + .01f, "shape " + game + ": the picture is above the fold: " + foot(open));
            same(closed.picture, open.picture, "shape " + game + ": and where it was");
            T.eq(h - h / 2, open.faceBelow + open.faceHeight, "the menu and its bar are the half below the fold");
        }
        T.yes(GameLayout.stacked(2208, 1840, true), "half folded with the screen sideways: stacked too");
    }

    /** 89b1d0b: on a tablet held upright, the game menu shows a usable list again, and never over the picture. */
    public static void testOnATabletTheMenuIsAUsableListUnderThePicture() {
        int w = 1600, h = 2560;
        GameLayout.In in = upright(w, h, 2f, 0, NES, SQUARE);
        in.tablet = true;
        GameLayout.Plan closed = GameLayout.plan(in);
        T.yes(in.room < h * .3f, "the controller's room alone is under a third of the screen: " + in.room);
        GameLayout.In m = upright(w, h, 2f, 0, NES, SQUARE);
        m.tablet = true;
        GameLayout.Plan open = GameLayout.plan(withMenu(m));
        T.eq(h / 2, open.faceBelow + open.faceHeight, "the menu and its bar take half the screen");
        T.yes(open.faceTop >= foot(open) - .01f, "under the picture: " + open.faceTop + " against " + foot(open));
        same(closed.picture, open.picture, "and the picture stays");
        // a phone keeps the menu the controller's own room
        GameLayout.In p = phone(SQUARE);
        T.eq(p.room, GameLayout.menuHeight(p) + GameLayout.barPx(D), "a phone: the menu and the bar are the controller's room");
    }

    // ---- the chat -----------------------------------------------------------------------------------------

    /** 70cf109: typing in the chat never moves the game picture; the keyboard slides over the chat's quick pad. */
    public static void testTypingInTheChatNeverMovesThePicture() {
        for (float game : new float[]{WIDE, SQUARE, 10 / 9f, 5 / 6f}) for (int kbDp : new int[]{TouchFace.KEYBOARD_DP, 332}) {
            GameLayout.In in = phone(game);
            GameLayout.Plan play = GameLayout.plan(in);
            GameLayout.In typing = phone(game);
            typing.chat = true;
            typing.kb = Math.round(kbDp * D);
            GameLayout.Plan chat = GameLayout.plan(typing);
            same(play.picture, chat.picture, "shape " + game + ", keyboard " + kbDp + " dp: the picture stays");
            T.eq(play.surface[2], chat.surface[2], "and the same size");
            T.yes(chat.faceHeight >= play.faceHeight, "the chat's sheet is never shorter than the controller");
        }
    }

    /** 5ec64ab: typing upright, the chat fits between the picture and the keyboard. */
    public static void testTheChatFitsBetweenThePictureAndTheKeyboard() {
        int fixed = Math.round((TouchFace.BAR_DP + TouchFace.CHAT_TO_DP + TouchFace.CHAT_FIELD_DP) * D);
        for (float game : new float[]{WIDE, SQUARE}) {
            GameLayout.In in = phone(game);
            in.chat = true;
            GameLayout.Plan p = GameLayout.plan(in);
            T.yes(p.faceTop >= Math.round(foot(p)), "shape " + game + ": the chat starts under the picture: " + p.faceTop + " against " + foot(p));
            T.yes(p.faceHeight - in.kb >= fixed + Math.round(TouchFace.CHAT_LINES_MIN_DP * D),
                    "shape " + game + ": above the keyboard the bar, the field and some lines said");
        }
        // a picture taller than wide leaves little room: the sheet reaches over its foot only as far as the least needs
        GameLayout.In tall = upright(W, H, D, TOP, 240, 5 / 6f);
        tall.chat = true;
        GameLayout.Plan t = GameLayout.plan(tall);
        T.yes(t.faceHeight <= Math.max(tall.room, fixed + Math.round(TouchFace.CHAT_LINES_MIN_DP * D) + tall.kb),
                "a Vectrex: no more than the least over the picture");
        T.yes(t.faceHeight <= Math.max(tall.room, Math.round(H * TouchFace.CHAT_MOST)), "never more than its share of the screen");
    }

    /** a12cba8: typing in the chat upright, friends' camera tiles move to the corner instead of covering the chat. */
    public static void testWhileTypingTheTilesWaitInTheCornerNotOverTheChat() {
        GameLayout.In in = phone(SQUARE);
        in.cameras = true; in.k = K; in.friends = 1; in.overGame = true;
        GameLayout.Plan play = GameLayout.plan(in);
        T.eq(CameraPlace.FREE, play.tiles.where, "playing: the room under the picture");
        GameLayout.In typing = phone(SQUARE);
        typing.cameras = true; typing.k = K; typing.friends = 1; typing.overGame = true; typing.chat = true;
        GameLayout.Plan p = GameLayout.plan(typing);
        T.eq(CameraPlace.CORNER, p.tiles.where, "typing: the corner");
        for (int i = 0; i < p.tiles.s.length; i++) T.yes(tileBottom(p.tiles, i, K) <= p.faceTop, "tile " + i + " above the chat");
        same(play.picture, p.picture, "the picture stays");
        // the menu over the same room: the corner too
        GameLayout.In menu = phone(SQUARE);
        menu.cameras = true; menu.k = K; menu.friends = 1; menu.overGame = true;
        GameLayout.Plan m = GameLayout.plan(withMenu(menu));
        for (int i = 0; i < m.tiles.s.length; i++) T.yes(tileBottom(m.tiles, i, K) <= m.faceTop, "menu: tile " + i + " above the bar");
    }

    // ---- the message strip --------------------------------------------------------------------------------

    /** 287a1d7: a message no longer overlaps a friend's camera tile under the picture (nor beside the bar sideways). */
    public static void testAMessageNeverOverlapsACameraTile() {
        for (float game : new float[]{WIDE, SQUARE}) for (int friends = 1; friends <= 3; friends++) {
            GameLayout.In in = phone(game);
            in.cameras = true; in.k = K; in.friends = friends; in.self = true; in.overGame = true;
            GameLayout.Plan p = GameLayout.plan(in);
            int stripTop = p.note[2] - GameLayout.dp(D, GameLayout.NOTE_DP);
            T.eq(PhoneNotes.BOTTOM, p.note[3], "upright: the strip stands above what is at the bottom");
            T.yes(p.note[2] <= H - p.bottom, "and never over the controller's bar");
            for (int i = 0; i < p.tiles.s.length; i++)
                T.yes(tileBottom(p.tiles, i, K) <= stripTop + .5f, "shape " + game + ", " + friends + " friends: tile " + i + " ends above the strip: "
                        + tileBottom(p.tiles, i, K) + " against " + stripTop);
        }
        // sideways: the strip at the top, beside the bar, left of the tiles at the top right
        GameLayout.In side = new GameLayout.In();
        side.w = H; side.h = W; side.d = D; side.k = K; side.live = true; side.pad = true; side.shown = true;
        side.partUnder = side.partAlone = part(SQUARE, 0, 1);
        side.barRight = 900;
        side.cameras = true; side.friends = 1; side.overGame = true;
        GameLayout.Plan s = GameLayout.plan(side);
        T.no(s.stacked, "a phone held sideways");
        T.eq(PhoneNotes.TOP, s.note[3], "the strip at the top");
        T.yes(s.note[0] >= 900, "right of the bar");
        T.yes(s.note[0] + s.note[1] <= s.tiles.x[0], "left of the tile: " + (s.note[0] + s.note[1]) + " against " + s.tiles.x[0]);
        side.menu = true;
        T.eq(null, GameLayout.plan(side).note, "the menu's sidebar over the game: no strip (its Party tab has the lines)");
        side.menu = false;
        side.barRight = -1;
        T.eq(null, GameLayout.plan(side).note, "the bar not laid out yet: nowhere to put it");
    }

    // ---- the controller's buttons -------------------------------------------------------------------------

    /** 85fd614: others' camera tiles never cover a button of the on-screen controller, sideways or upright. */
    public static void testCameraTilesNeverCoverAButton() {
        // the PSP's sideways face on that phone (px): the bar, L, R in the cameras' corner, the buttons, the D-pad, Start
        float[][] psp = {{0, 0, 900, 120}, {77, 127, 586, 260}, {1814, 127, 2323, 260},
                {1844, 324, 2038, 517}, {1994, 473, 2188, 667}, {1844, 623, 2038, 816}, {1695, 473, 1889, 667},
                {200, 380, 700, 880}, {960, 800, 1440, 900}};
        for (int friends = 1; friends <= 3; friends++) for (boolean self : new boolean[]{false, true}) {
            GameLayout.In in = new GameLayout.In();
            in.w = H; in.h = W; in.d = D; in.k = K; in.live = true; in.pad = true; in.shown = true;
            in.partUnder = in.partAlone = part(WIDE, 0, 1);
            in.barRight = 900;
            in.keep = psp;
            in.cameras = true; in.friends = friends; in.self = self; in.overGame = true;
            GameLayout.Plan p = GameLayout.plan(in);
            T.yes(p.tiles.s.length >= 1, friends + " friends: at least one tile has room");
            for (int i = 0; i < p.tiles.s.length; i++) {
                float x = p.tiles.x[i], y = p.tiles.y[i], r = x + p.tiles.s[i] * CameraPlace.TILE_W * K, b = tileBottom(p.tiles, i, K);
                for (float[] k : psp) T.no(x < k[2] && r > k[0] && y < k[3] && b > k[1], friends + " friends, tile " + i + ": clear of every control");
            }
        }
        // upright, an open Fold with many people: the corner column never reaches the face below
        GameLayout.In fold = upright(2208, 1840, D, 0, NES, WIDE);
        fold.keep = new float[][]{{0, 0, 2208, fold.room}}; // (px from the face's view, which starts at 1840 - room)
        fold.cameras = true; fold.k = 2208 / 1920f; fold.friends = 6; fold.self = true; fold.overGame = true;
        GameLayout.Plan f = GameLayout.plan(fold);
        for (int i = 0; i < f.tiles.s.length; i++) T.yes(tileBottom(f.tiles, i, fold.k) <= 1840 - fold.room + .5f, "tile " + i + " ends above the face");
    }

    // ---- the rest of the plan -----------------------------------------------------------------------------

    public static void testADsTouchZoneLiesOnTheLowerScreenAndGoesForTheMenuAndTheChat() {
        GameLayout.In in = upright(W, H, D, TOP, 420, 256 / 384f);
        in.touchScreen = StreamTouchPad.touchScreen("nds");
        in.touchOn = true;
        in.partUnder = in.partAlone = part(256 / 384f, 0, 1); // Touch on: both screens, nothing cut
        GameLayout.Plan p = GameLayout.plan(in);
        T.yes(p.zone != null, "Touch on: a zone");
        float mid = p.picture[1] + p.picture[3] / 2;
        T.yes(Math.abs(p.zone[1] - mid) <= 1, "it starts where the lower screen does: " + p.zone[1] + " against " + mid);
        T.yes(Math.abs(p.zone[1] + p.zone[3] - foot(p)) <= 1, "and ends with the picture");
        int strip = GameLayout.dp(D, GameLayout.NOTE_DP);
        T.yes(p.note[2] <= p.zone[1] || p.note[2] - strip >= p.zone[1] + p.zone[3], "the message strip never lies on it");
        in.chat = true;
        T.eq(null, GameLayout.plan(in).zone, "the chat open: no zone");
        in.chat = false;
        in.menu = true;
        T.eq(null, GameLayout.plan(in).zone, "the menu open: no zone");
        in.menu = false;
        in.touchOn = false;
        T.eq(null, GameLayout.plan(in).zone, "Touch off: no zone");
    }

    public static void testASwitchTouchZoneIsTheWholePictureAndTheStripKeepsOffIt() {
        GameLayout.In in = upright(W, H, D, TOP, 420, WIDE);
        in.touchScreen = StreamTouchPad.touchScreen("switch");
        in.touchOn = true;
        GameLayout.Plan p = GameLayout.plan(in);
        T.yes(p.zone != null, "Touch on: a zone");
        T.yes(Math.abs(p.zone[0] - p.picture[0]) <= 1 && Math.abs(p.zone[1] - p.picture[1]) <= 1, "from the picture's corner");
        T.yes(Math.abs(p.zone[2] - p.picture[2]) <= 1 && Math.abs(p.zone[3] - p.picture[3]) <= 1, "as large as the picture");
        int strip = GameLayout.dp(D, GameLayout.NOTE_DP);
        T.yes(p.note != null && p.note[2] - strip >= p.zone[1] + p.zone[3], "a tall phone: the strip under the picture, off it");
        same(GameLayout.plan(phone(WIDE)).picture, p.picture, "Touch on doesn't move the picture");
        // a squat window where the picture reaches the controller: no room above the zone either, so no strip
        GameLayout.In squat = upright(1080, 1500, D, 0, 420, WIDE);
        squat.touchScreen = in.touchScreen;
        squat.touchOn = true;
        GameLayout.Plan q = GameLayout.plan(squat);
        if (q.note != null) T.yes(q.note[2] <= q.zone[1] || q.note[2] - strip >= q.zone[1] + q.zone[3], "squat: never on the zone");
    }

    public static void testTheStreamsPictureIsPlacedSoTheGameIsWhereThePlanSays() {
        GameLayout.Plan p = GameLayout.plan(phone(SQUARE));
        T.yes(Math.abs(p.picture[2] - W) < .01f && Math.abs(p.picture[1] - TOP) < .01f, "a 4:3 game: full width, under the cut-out");
        T.eq(Math.round(W / .75f), p.surface[2], "the 16:9 stream's picture is wider, its bars off the screen");
        T.eq(Math.round(-(W / .75f - W) / 2), p.surface[0], "and the game in the middle of it");
        T.yes(p.face && p.tall && !p.barOnly, "the upright face under it");
        T.eq(H - p.faceHeight, p.faceTop, "at the bottom");
        GameLayout.In hidden = phone(SQUARE);
        hidden.shown = false;
        T.no(GameLayout.plan(hidden).face, "hidden: no face");
        GameLayout.In side = phone(SQUARE);
        side.w = H; side.h = W;
        GameLayout.Plan s = GameLayout.plan(side);
        T.yes(s.face && !s.tall && s.faceHeight == -1, "sideways: the face over the whole screen");
        same(GameLayout.middle(H, W, SQUARE), s.picture, "the picture in the middle");
    }
}
