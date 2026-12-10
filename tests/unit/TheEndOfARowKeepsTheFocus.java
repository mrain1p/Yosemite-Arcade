package com.yosemite.arcade;

/**
 * Right at the end of a row (Left at its start) does nothing: the focus stays on the row's last tile. 0.27.19 on a
 * Fire TV: Right on the All tile of Home's consoles row, at the bottom of the screen, went to the last tile of a row
 * two further down (Android's own search over the whole page). Every row of the library is a LibraryTiles.Strip, every
 * line of its grids (the Consoles tab, More ways to browse) a LibraryTiles.line(): on a TV with 12 consoles, Right on the
 * 12th (a last line of 2 under lines of 5) went to the 8th, on the line above. A console's page stops its own rows'
 * ends (GamesActivity.atRowEnd).
 */
public final class TheEndOfARowKeepsTheFocus {

    private static String read(String name) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + name);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    private static String body(String src, String head) {
        int at = src.indexOf(head);
        T.yes(at > 0, head + " found");
        return src.substring(at, src.indexOf("\n    }\n", at));
    }

    public static void testOneRowsSearchStaysInTheRow() throws Exception {
        String in = body(read("LibraryTiles.java"), "static View inRow(ViewGroup row, View focused, int direction)");
        T.yes(in.contains("findNextFocus(row, focused, direction)"), "only among the row's own tiles");
        T.yes(in.contains("next != null ? next : focused"), "and at its end the focus stays");
    }

    public static void testRowsAndGridLinesBothUseIt() throws Exception {
        String tiles = read("LibraryTiles.java");
        String ask = "sideways(direction) ? inRow(this, focused, direction) : super.focusSearch(focused, direction)";
        T.yes(body(tiles, "Strip strip(float sidePad, float gap)").contains(ask), "a row answers Left / Right itself");
        T.yes(body(tiles, "LinearLayout line()").contains(ask), "a grid's line answers Left / Right itself");
    }

    public static void testSidewaysIsLeftAndRightOnly() {
        T.yes(LibraryTiles.sideways(android.view.View.FOCUS_LEFT), "Left");
        T.yes(LibraryTiles.sideways(android.view.View.FOCUS_RIGHT), "Right");
        T.no(LibraryTiles.sideways(android.view.View.FOCUS_UP), "Up goes on to the row above");
        T.no(LibraryTiles.sideways(android.view.View.FOCUS_DOWN), "Down goes on to the row below");
    }

    public static void testEveryLibraryRowIsAStrip() throws Exception {
        for (String part : new String[]{"LibraryActivity.java", "HomePage.java", "HomeRows.java", "LibraryConsoles.java", "LibraryCollections.java"}) {
            T.no(read(part).contains("new HorizontalScrollView("), part + ": no row of its own making that would miss the stop");
        }
    }

    public static void testTheLibrarysGridsAreMadeOfLines() throws Exception {
        T.yes(body(read("LibraryConsoles.java"), "private View fillConsoles(LinearLayout col)").contains("line = a.tiles.line();"), "the Consoles tab's lines");
        String lib = read("LibraryCollections.java");
        String coll = lib.substring(lib.indexOf("\"More ways to browse\", null"));
        coll = coll.substring(0, coll.indexOf("\n    }\n"));
        T.yes(coll.contains("LinearLayout cards = a.tiles.line();") && coll.contains("cards = a.tiles.line();"), "More ways to browse's lines");
    }

    public static void testAConsolesPageStopsItsRowsEnds() throws Exception {
        String page = read("GamesActivity.java");
        T.yes(page.contains("atRowEnd(k == KeyEvent.KEYCODE_DPAD_RIGHT)"), "its rows (BrowseUi.rowItems) stop too");
    }
}
