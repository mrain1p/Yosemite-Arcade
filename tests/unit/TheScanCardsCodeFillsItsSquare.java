package com.yosemite.arcade;

/** The scan card's code is drawn at whole pixels a square, as near its size as that allows (Ui.QrSize.scale). */
public class TheScanCardsCodeFillsItsSquare {
    public static void testALongLinkRoundsToTheNearestWholeSquare() {
        // a 260-letter link: 61 squares plus a 2-square edge each side = 65; 258 px wanted
        T.eq(4, Ui.QrSize.scale(65, 258), "3.97 px a square rounds up to 4, not down to 3");
        T.yes(65 * Ui.QrSize.scale(65, 258) >= 258 * 0.9, "the code fills at least nine tenths of the size asked");
    }

    public static void testNeverBelowOnePixel() {
        T.eq(1, Ui.QrSize.scale(65, 10), "a tiny size still draws one pixel a square");
        T.eq(1, Ui.QrSize.scale(0, 100), "no squares: one pixel");
    }
}
