package com.yosemite.arcade;

/**
 * A TV that zooms its picture (overscan) cuts what lies near the screen's edges: on the owner's TV the other player's
 * camera tile in the top-right corner of a game sat against the panel's edge. So on a TV everything that must be seen
 * or pressed keeps inside one safe area, Look.SAFE_X / SAFE_Y (measured: Michael's LG cuts 16 to 24 px; 40 / 32 by default,
 * and a player may move it: Settings › Streaming & picture › Screen edges), held in one place
 * and used by the shared pieces: the hints bar, the top bar, corner cards, the scan card, the stream's stats, the game
 * menu, dialogs in the corner, and the camera tiles (CameraPlace.onTv). Phones and tablets keep their own margins.
 */
public final class TvScreensKeepEverythingInsideTheSafeArea {

    private static String src(String file) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + file);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testTheSafeAreaIsFivePercentOfTheScreen() {
        T.eq(40, Look.EDGE_X, "the measured cut (24) and a buffer, not 5% (96: every page lost room)");
        T.eq(32, Look.EDGE_Y, "the measured cut (24) and a buffer, not 5% (54)");
        T.eq(Look.EDGE_X, Look.SAFE_X, "in force until a player moves it");
        T.eq(Look.EDGE_Y, Look.SAFE_Y, "in force until a player moves it");
        T.eq(100, Look.HINTS_H, "the hints bar keeps its height at the standard line");
        keysAndRowsInside("the standard line");
    }

    /** The hints bar's keys and the focused row's band inside the line now in force. */
    private static void keysAndRowsInside(String what) {
        T.yes((Look.HINTS_H - 38) / 2 >= Look.SAFE_Y - 1, what + ": the hints bar's keys (38 high), centred, end inside the safe line");
        T.yes(Look.SCROLL_BOTTOM <= 1080 - Look.HINTS_H, what + ": a focused row stays above the hints bar");
        T.yes(Look.SCROLL_TOP >= Look.SAFE_Y, what + ": and below the safe area's top");
    }

    /** Screen edges: what a player may set, in steps, and where it starts. */
    public static void testScreenEdgesKeepsTheLineInItsRange() {
        T.eq(Look.EDGE_MIN, Look.edgeX(-40), "never nearer the side than a focus ring's room");
        T.eq(Look.EDGE_MIN, Look.edgeY(0), "nor the top or bottom");
        T.eq(96, Look.edgeX(500), "at most 96 from the sides (Google's 5%): the pages' own side margin, so the setting never promises more than they move");
        T.eq(72, Look.edgeY(500), "at most 72 from the top and bottom (5% is 54)");
        T.eq(Look.EDGE_X, Look.edgeX(Look.EDGE_X), "the standard line is inside the range");
        T.eq(Look.EDGE_Y, Look.edgeY(Look.EDGE_Y), "both of it");
        for (int v : new int[]{Look.EDGE_X, Look.EDGE_Y, Look.EDGE_MIN, Look.EDGE_X_MAX, Look.EDGE_Y_MAX})
            T.eq(0, v % Look.EDGE_STEP, v + ": reached from the standard line in whole steps");
        T.yes(Look.EDGE_MIN > 7, "the marks lie a focus ring (Look.inset: 7) and a pixel outside the line");
    }

    /** At either end of the range, the hints bar, the focused row's band and every camera tile keep inside the line. */
    public static void testTheWholeAppFollowsTheLineAtItsExtremes() {
        int[][] ends = {{Look.EDGE_MIN, Look.EDGE_MIN}, {Look.EDGE_X_MAX, Look.EDGE_Y_MAX}, {Look.EDGE_X_MAX, Look.EDGE_MIN}, {Look.EDGE_MIN, Look.EDGE_Y_MAX}};
        try {
            for (int[] e : ends) {
                Look.setEdges(e[0], e[1]);
                String what = "the line at " + e[0] + " / " + e[1];
                T.eq(e[0], Look.SAFE_X, what + ": in force");
                T.eq(e[1], Look.SAFE_Y, what + ": in force");
                keysAndRowsInside(what);
                CameraPlace.Edges tv = CameraPlace.tv();
                T.eq((float) e[0], tv.right, what + ": a TV's camera tiles read the same line");
                T.eq((float) e[1], tv.top, what + ": and its top");
                allCameraPlans(what);
            }
            Look.setEdges(-1, 9999);
            T.eq(Look.EDGE_MIN, Look.SAFE_X, "a stored value out of range is brought into it");
            T.eq(Look.EDGE_Y_MAX, Look.SAFE_Y, "both ways");
        } finally {
            Look.setEdges(Look.EDGE_X, Look.EDGE_Y);
        }
        T.eq(100, Look.HINTS_H, "back at the standard line, the bar is as it was");
    }

    /** One source: the line is set in Look alone, stored and put in force together, loaded once at the start. */
    public static void testTheLineHasOneSource() throws Exception {
        String look = src("Look.java");
        T.yes(look.contains("static int SAFE_X = EDGE_X, SAFE_Y = EDGE_Y;"), "Look holds the line in force");
        T.yes(src("Store.java").contains("Look.setEdges(x, y);"), "saving the setting puts it in force (Store.setEdges)");
        T.yes(src("ArcadeApp.java").contains("Look.loadEdges(this);"), "the process starts with the stored line");
        T.yes(src("SettingsStreaming.java").contains("ScreenEdgesActivity.class"), "Settings opens Screen edges");
        T.no(src("CameraPlace.java").contains("static final Edges TV"), "the camera tiles never keep a copy of an old line");
        java.io.File dir = new java.io.File(T.repo(), "app/java/com/yosemite/arcade");
        java.io.File[] files = dir.listFiles((d, n) -> n.endsWith(".java"));
        T.yes(files != null && files.length > 50, "the app's sources are there");
        java.util.regex.Pattern copy = java.util.regex.Pattern.compile("static final[^;(]*=[^;]*\\b(SAFE_X|SAFE_Y|HINTS_H|SCROLL_BOTTOM)\\b");
        java.util.regex.Pattern set = java.util.regex.Pattern.compile("\\b(SAFE_X|SAFE_Y|HINTS_H|SCROLL_BOTTOM)\\s*=[^=]");
        for (java.io.File f : files) {
            String s = src(f.getName());
            T.no(copy.matcher(s).find(), f.getName() + ": a static final copy of the safe line (it can move)");
            if (!f.getName().equals("Look.java")) T.no(set.matcher(s).find(), f.getName() + ": the line is set in Look only (Look.setEdges)");
        }
        T.no(new java.io.File(dir, "EdgeRulerActivity.java").exists(), "one edges screen, not two");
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

    public static void testCameraTilesOnATvStayInsideTheSafeArea() { allCameraPlans("the standard line"); }

    private static void allCameraPlans(String line) {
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
                            String what = line + ", " + w + "x" + h + ", game " + Math.round(game[2]) + " wide, " + friends + " friends"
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

    /**
     * A 4:3 game's bar beside it on a TV: the tile there, big enough to see a face (GOOD), clear of the edge by the
     * safe line (0.27.48 put it 14 px from the edge, under the LG's cut; 0.27.49's 96 px squeezed it to half size).
     */
    public static void testA43GameOnATvKeepsItsBarTileBigAndClearOfTheEdge() {
        float[] game = {240, 0, 1440, 1080};
        CameraPlace.Plan p = CameraPlace.onTv(1920, 1080, game, 1f, 1, false, true);
        T.eq(CameraPlace.FREE, p.where, "the bar beside the picture");
        T.yes(p.s[0] >= CameraPlace.GOOD, "big enough to see a face");
        T.eq(game, p.picture, "the picture stays centred");
        T.yes(p.x[0] + p.s[0] * CameraPlace.TILE_W <= 1920 - Look.SAFE_X + 0.5f, "inside the safe line");
        T.yes(p.x[0] >= 1680, "beside the picture, not over it");
    }

    /** A bar too narrow for a good tile, with room to slide: the picture slides aside at its size for a full tile. */
    public static void testATightBarSlidesThePictureForAFullTile() {
        float[] game = {200, 0, 1520, 1080}; // a wider picture: its bar fits only a small tile
        CameraPlace.Plan p = CameraPlace.onTv(1920, 1080, game, 1f, 1, false, true);
        T.eq(CameraPlace.IN_STRIP, p.where, "a column beside the picture");
        T.eq(1f, p.s[0], "the tile at full size");
        T.eq(1520f, p.picture[2], "the picture keeps its size");
        T.yes(p.picture[0] + p.picture[2] <= p.x[0] + 0.5f, "beside the picture, not over it");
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
        T.yes(hints.contains("bar.setPadding(px(Look.safeX(a, 96)), Math.max(1, px(1)), px(Look.safeX(a, 96)), 0);"),
                "the hints bar's keys centred, from its design margin");
        T.yes(src("LibraryBar.java").contains("ui.px(2 * Math.max(0, Look.SAFE_Y - 45))"), "the top bar comes down to the safe line on a TV if it must");
        T.yes(src("PlayingWatch.java").contains("Look.safeX(a, 48)"), "a corner card (PLAYING NOW, an invite, a message)");
        String ov = src("Overlays.java");
        T.yes(ov.contains("Look.px(a, Look.safeX(a, 48))"), "the scan card in a game");
        T.yes(ov.contains("Look.px(a, Look.safeX(a, 0))") && ov.contains("Look.px(a, Look.safeY(a, 0))"), "the controller badge");
        T.yes(src("StreamActivity.java").contains("Look.safeX(this, 32) * k), Math.round(Look.safeY(this, 28) * k)"), "the stream's stats");
        T.yes(src("StreamActivity.java").contains("rm.onTv(w, h, game, playersHere())"), "a TV's camera tiles: CameraPlace.onTv");
        T.yes(src("PageNotes.java").contains("Look.safeY(a, 24)), Look.px(a, Look.safeX(a, 48))"), "the website's notes");
        T.yes(src("PartyCall.java").contains("Look.safeX(a, 56)"), "the party call's tiles on a TV");
        T.yes(src("Dlg.java").contains("lp.rightMargin = px(Look.safeX(c, 48));"), "a corner dialog, at the corner cards' margin");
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
