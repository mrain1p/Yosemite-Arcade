package com.yosemite.arcade;

/**
 * Right at the end of a row (Left at its start) does nothing: the focus stays on the row's last tile. 0.27.19 on a
 * Fire TV: Right on the All tile of Home's consoles row, at the bottom of the screen, went to the last tile of a row
 * two further down (Android's own search over the whole page). Every row of the library is a HomeTiles.Strip, and a
 * console's page stops its own rows' ends (GamesActivity.atRowEnd).
 */
public final class TheEndOfARowKeepsTheFocus {

    private static String read(String name) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + name);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testTheLibrarysRowsSearchOnlyThemselvesSideways() throws Exception {
        String tiles = read("HomeTiles.java");
        int at = tiles.indexOf("Strip strip(float sidePad, float gap)");
        T.yes(at > 0, "the row's maker found");
        String strip = tiles.substring(at, tiles.indexOf("\n    }\n", at));
        T.yes(strip.contains("public View focusSearch(View focused, int direction)"), "the row answers Left / Right itself");
        T.yes(strip.contains("findNextFocus(this, focused, direction)"), "only among its own tiles");
        T.yes(strip.contains("next != null ? next : focused"), "and at its end the focus stays");
    }

    public static void testEveryLibraryRowIsAStrip() throws Exception {
        String lib = read("LibraryActivity.java");
        T.no(lib.contains("new HorizontalScrollView("), "no row of its own making that would miss the stop");
    }

    public static void testAConsolesPageStopsItsRowsEnds() throws Exception {
        String page = read("GamesActivity.java");
        T.yes(page.contains("atRowEnd(k == KeyEvent.KEYCODE_DPAD_RIGHT)"), "its rows (BrowseUi.rowItems) stop too");
    }
}
