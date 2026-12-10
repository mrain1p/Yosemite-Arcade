package com.yosemite.arcade;

/**
 * A TV that zooms its picture (overscan) cuts what lies near the screen's edges: on the owner's TV the other player's
 * camera tile in the top-right corner of a game sat against the panel's edge. So on a TV everything that must be seen
 * or pressed keeps inside one safe area, Look.SAFE_X / SAFE_Y (Google's TV guidance: 5% of 1920 x 1080), defined once
 * and used by the shared pieces: the hints bar, the top bar, corner cards, the scan card, the stream's stats, the game
 * menu, dialogs in the corner, and the camera tiles (CameraPlace.onTv). Phones and tablets keep their own margins.
 */
public final class TvScreensKeepEverythingInsideTheSafeArea {

    private static String src(String file) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + file);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testTheSafeAreaIsFivePercentOfTheScreen() {
        T.eq(96, Look.SAFE_X, "5% of 1920");
        T.eq(54, Look.SAFE_Y, "5% of 1080");
        T.yes(Look.HINTS_H - Look.SAFE_Y >= 38 + 10, "the hints bar's keys (38 high) fit above the safe line, with room above them");
        T.yes(Look.HINTS_H - Look.SAFE_Y <= 38 + 14, "and stand on it: no empty band under them wider than the safe area");
        T.yes(Look.SCROLL_BOTTOM <= 1080 - Look.HINTS_H, "a focused row stays above the hints bar");
        T.yes(Look.SCROLL_TOP >= Look.SAFE_Y, "and below the safe area's top");
    }

    /** Every tile of the plan inside the TV-safe area of a w x h px screen at k px per design px. */
    private static void inside(CameraPlace.Plan p, int w, int h, float k, String what) {
        float x0 = Look.SAFE_X * k, y0 = Look.SAFE_Y * k, x1 = w - x0, y1 = h - y0;
        for (int i = 0; i < p.s.length; i++) {
            float tw = p.s[i] * CameraPlace.TILE_W * k, th = p.s[i] * CameraPlace.TILE_H * k;
            String t = what + ", tile " + i;
            T.yes(p.x[i] >= x0 - 0.5f, t + ": left of the safe area (" + p.x[i] + ")");
            T.yes(p.x[i] + tw <= x1 + 0.5f, t + ": right of the safe area (" + (p.x[i] + tw) + " > " + x1 + ")");
            T.yes(p.y[i] >= y0 - 0.5f, t + ": above the safe area (" + p.y[i] + ")");
            T.yes(p.y[i] + th <= y1 + 0.5f, t + ": below the safe area (" + (p.y[i] + th) + " > " + y1 + ")");
            T.yes(p.s[i] > 0, t + ": shown");
        }
    }

    public static void testCameraTilesOnATvStayInsideTheSafeArea() {
        int[][] screens = {{1920, 1080}, {3840, 2160}, {1280, 720}};
        for (int[] sc : screens) {
            int w = sc[0], h = sc[1];
            float k = w / 1920f;
            // a 16:9 game (fills the screen), a 4:3 one (bars beside it), a narrow one (a handheld's)
            float[][] games = {{0, 0, w, h}, {(w - h * 4f / 3) / 2, 0, h * 4f / 3, h}, {(w - h * 10f / 9) / 2, 0, h * 10f / 9, h}};
            for (float[] game : games) {
                for (int friends = 0; friends <= 5; friends++) {
                    for (int self = 0; self < 2; self++) {
                        for (int over = 0; over < 2; over++) {
                            String what = w + "x" + h + ", game " + Math.round(game[2]) + " wide, " + friends + " friends"
                                    + (self == 1 ? " and You" : "") + (over == 1 ? ", over the game" : ", in a strip");
                            CameraPlace.Plan p = CameraPlace.onTv(w, h, game, k, friends, self == 1, over == 1);
                            T.eq(friends + self, p.s.length, what + ": every tile has a place");
                            inside(p, w, h, k, what);
                        }
                    }
                }
            }
        }
    }

    /** The safe line left a 4:3 game's bar 130 px wide: half a tile (Michael: "the player camera boxes are too small"). */
    public static void testA43GameOnATvSlidesAsideForAFullSizeTile() {
        float[] game = {240, 0, 1440, 1080};
        CameraPlace.Plan p = CameraPlace.onTv(1920, 1080, game, 1f, 1, false, true);
        T.eq(1f, p.s[0], "the friend's tile at full size, not squeezed into the bar");
        T.eq(CameraPlace.IN_STRIP, p.where, "a column beside the picture, solid");
        T.eq(1440f, p.picture[2], "the picture keeps its size");
        T.eq(1080f, p.picture[3], "and its height");
        T.yes(p.picture[0] + p.picture[2] <= p.x[0] + 0.5f, "beside the picture, not over it");
        T.yes(p.x[0] + p.s[0] * CameraPlace.TILE_W <= 1920 - Look.SAFE_X + 0.5f, "inside the safe line");
        // two friends: both still beside it, at the size two may have
        CameraPlace.Plan two = CameraPlace.onTv(1920, 1080, game, 1f, 2, false, true);
        T.eq(CameraPlace.size(2, false), two.s[0], "two friends: two tiles' room");
        T.yes(two.picture[0] + two.picture[2] <= two.x[0] + 0.5f, "beside the picture");
    }

    public static void testABarWideEnoughStaysTheBarAndThePictureStays() {
        float[] game = {360, 0, 1200, 1080}; // a narrower picture: its bar fits a tile at GOOD or more
        CameraPlace.Plan p = CameraPlace.onTv(1920, 1080, game, 1f, 1, false, true);
        T.eq(CameraPlace.FREE, p.where, "the right-hand bar, up to the safe line");
        T.yes(p.s[0] >= CameraPlace.GOOD, "at a size a face can be seen");
        T.eq(game, p.picture, "the picture stays");
    }

    public static void testAWideGameOnATvKeepsTheCornerInside() {
        float[] game = {0, 0, 1920, 1080};
        CameraPlace.Plan p = CameraPlace.onTv(1920, 1080, game, 1f, 1, false, true);
        T.eq(CameraPlace.CORNER, p.where, "over the game");
        T.eq(1920f - Look.SAFE_X, p.x[0] + p.s[0] * CameraPlace.TILE_W, "its right edge on the safe line");
        T.eq((float) Look.SAFE_Y, p.y[0], "its top on the safe line");
        CameraPlace.Plan s = CameraPlace.onTv(1920, 1080, game, 1f, 2, false, false);
        T.eq(CameraPlace.IN_STRIP, s.where, "In a strip");
        T.yes(s.picture[0] + s.picture[2] <= s.x[0], "the picture shrinks beside the column");
    }

    public static void testAPhoneHeldSidewaysKeepsItsOwnCorner() {
        float[] game = {0, 0, 2400, 1080};
        float k = 2400 / 1920f;
        CameraPlace.Plan p = CameraPlace.side(2400, 1080, game, k, 1, false, true);
        T.eq(CameraPlace.CORNER, p.where, "over the game");
        T.eq(2400 - CameraPlace.RIGHT * k, p.x[0] + p.s[0] * CameraPlace.TILE_W * k, "the corner's own margin, not a TV's");
        T.eq(CameraPlace.TOP * k, p.y[0], "the corner's own top");
    }

    public static void testTheSharedPiecesTakeTheTvFloor() throws Exception {
        T.yes(src("Look.java").contains("static int safeX(Context c, float m) { return Math.round(Device.tv(c) ? Math.max(m, SAFE_X) : m); }"),
                "Look.safeX: the TV's floor, on a TV only");
        String hints = src("LibraryUi.java");
        T.yes(hints.contains("bar.setPadding(px(Look.SAFE_X), Math.max(1, px(1)), px(Look.SAFE_X), px(Look.SAFE_Y));")
                && hints.contains("bar.setGravity(Gravity.BOTTOM);"), "the hints bar's keys stand on the safe line");
        T.yes(hints.contains("px(2 * (Look.SAFE_Y - 45))"), "the top bar comes down to the safe line on a TV");
        T.yes(src("PlayingWatch.java").contains("Look.safeX(a, 48)"), "a corner card (PLAYING NOW, an invite, a message)");
        String ov = src("Overlays.java");
        T.yes(ov.contains("Look.px(a, Look.safeX(a, 48))"), "the scan card in a game");
        T.yes(ov.contains("Look.px(a, Look.safeX(a, 0))") && ov.contains("Look.px(a, Look.safeY(a, 0))"), "the controller badge");
        T.yes(src("StreamActivity.java").contains("Look.safeX(this, 32) * k), Math.round(Look.safeY(this, 28) * k)"), "the stream's stats");
        T.yes(src("StreamActivity.java").contains("rm.onTv(w, h, game, playersHere())"), "a TV's camera tiles: CameraPlace.onTv");
        T.yes(src("PageNotes.java").contains("Look.safeY(a, 24)), Look.px(a, Look.safeX(a, 48))"), "the website's notes");
        T.yes(src("PartyCall.java").contains("Look.safeX(a, 56)"), "the party call's tiles on a TV");
        T.yes(src("Dlg.java").contains("lp.rightMargin = px(Look.safeX(c, 60));"), "a corner dialog");
        String menu = src("PlayMenu.java");
        T.yes(menu.contains("int left = Device.tv(a) ? px(Look.SAFE_X) - Look.inset(a) : px(17);")
                && menu.contains("side.setPadding(left, px(Look.safeY(a, 40))"),
                "the game menu's rows start on the safe line on a TV (their faces, not further in by their ring room)");
    }

    public static void testNoHintsBarKeepsAnOldHeight() throws Exception {
        java.io.File dir = new java.io.File(T.repo(), "app/java/com/yosemite/arcade");
        java.io.File[] files = dir.listFiles((d, n) -> n.endsWith(".java"));
        T.yes(files != null && files.length > 50, "the app's sources are there");
        for (java.io.File f : files) {
            String s = src(f.getName());
            T.no(s.contains("px(85), Gravity.BOTTOM"), f.getName() + ": a hints bar 85 high (its keys below the safe line): Look.HINTS_H");
            T.no(s.contains("contentHeight() { return Device.tv(a) ? px(995)"), f.getName() + ": the page above an 85 high bar");
        }
        T.no(src("StreamScreens.java").contains("px(100), Gravity.BOTTOM"), "the stream screens' hints bars: Look.HINTS_H");
    }
}
