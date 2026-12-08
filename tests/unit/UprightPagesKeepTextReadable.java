package com.yosemite.arcade;

/**
 * Phone mode, upright screens: a page held upright on a phone brings small TV text up to a size a hand can read
 * (Device.handText: 15-27 design px land between 24 and 28, in the same order; headings and tiny badge numbers stay),
 * and a grid by finger held sideways counts its columns from its width (Device.grid: at least two).
 */
public class UprightPagesKeepTextReadable {
    public static void testSmallTextComesUpToTheFloor() {
        T.eq(24f, Device.handText(15), "the smallest text that is raised: to 24 (12 dp)");
        T.yes(Device.handText(17) >= 24 && Device.handText(17) < 28, "a TV's 17 reads between 24 and 28");
        T.yes(Device.handText(24) > 26 && Device.handText(24) < 28, "a TV's body text comes up too");
        T.eq(28f, Device.handText(28), "from 28 up a size stays");
    }

    public static void testHeadingsAndBadgesStayAsTheyAre() {
        T.eq(13f, Device.handText(13), "a badge's number");
        T.eq(56f, Device.handText(56), "a title");
    }

    public static void testSizesKeepTheirOrder() {
        float was = 0;
        for (int s = 10; s <= 30; s++) {
            float now = Device.handText(s);
            T.yes(now >= was, "size " + s + " is not smaller than " + (s - 1));
            was = now;
        }
    }

    public static void testAGridByFingerHasAtLeastTwoColumns() {
        T.eq(3, Device.grid(1000, 300, 20, 2)[0], "three of 300 fit in 1000");
        T.eq(7, Device.grid(2300, 300, 20, 2)[0], "sideways: seven");
        int[] g = Device.grid(300, 200, 20, 2);
        T.eq(2, g[0], "narrower than two: still two");
        T.yes(2 * g[1] + 20 <= 300, "and then they share the line instead of overlapping, got " + g[1]);
    }
}
