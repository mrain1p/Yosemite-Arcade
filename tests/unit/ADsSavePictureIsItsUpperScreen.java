package com.yosemite.arcade;

/**
 * The game's last picture for a DS or 3DS save is its upper screen alone (StreamActivity.takePicture asks
 * StreamTouchPad.shape for the main screen). Both screens stacked made a tall picture, and the game page's wide save
 * tile (cropped to its middle) showed only the bar between the screens (review of save-shots, 2026-12-07).
 */
public class ADsSavePictureIsItsUpperScreen {

    public static void testADsOr3dsPictureIsTheUpperHalfOfTheGame() {
        for (String slug : new String[]{"nds", "nintendo-dsi", "3ds", "new-nintendo-3ds"}) {
            float[] main = StreamTouchPad.shape(slug, true);
            T.eq(0f, main[1], slug + ": from the top");
            T.eq(0.5f, main[2], slug + ": to the join of the two screens");
        }
    }

    public static void testAnyOtherConsoleIsTheWholeGame() {
        for (String slug : new String[]{"gba", "n64", "switch", ""}) {
            float[] main = StreamTouchPad.shape(slug, true);
            T.eq(0f, main[1], slug + ": from the top");
            T.eq(1f, main[2], slug + ": to the bottom");
        }
    }
}
