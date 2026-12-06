package com.yosemite.arcade;

import java.util.Arrays;
import java.util.List;

/**
 * CollectionsActivity.distinctCovers: a collection's banner or tile shows each picture once. Up to 0.27.16 RomM's
 * cover list was used as it came, and developer banners (and the Favorites tile) showed one cover two or three
 * times. The JSON reading in front of it (large covers, else small ones) needs org.json and isn't run here.
 */
public final class ACollectionShowsEachCoverOnce {

    private static List<String> l(String... s) { return Arrays.asList(s); }

    public static void testARepeatedPathShowsOnce() {
        T.eq(l("/a.png", "/b.png"), CollectionsActivity.distinctCovers(l("/a.png", "/a.png", "/b.png", "/a.png"), 3), "a, b");
        T.eq(l("/a.png"), CollectionsActivity.distinctCovers(l("/a.png", "/a.png", "/a.png"), 3), "one picture: one cover, not three");
    }

    public static void testTheSameFileWithAnotherTimestampIsTheSamePicture() {
        T.eq(l("/a.png?ts=1", "/b.png?ts=1"),
                CollectionsActivity.distinctCovers(l("/a.png?ts=1", "/a.png?ts=2", "/b.png?ts=1"), 3), "the first of each kept");
    }

    public static void testEmptyAndNullAreSkipped() {
        T.eq(l("/a.png", "/b.png"), CollectionsActivity.distinctCovers(l("", null, "null", "/a.png", "", "/b.png"), 3), "only pictures");
        T.eq(l(), CollectionsActivity.distinctCovers(l(null, "", "null"), 3), "none at all");
    }

    public static void testAtMostMaxInServerOrder() {
        List<String> five = l("/e.png", "/d.png", "/c.png", "/b.png", "/a.png");
        T.eq(l("/e.png", "/d.png", "/c.png"), CollectionsActivity.distinctCovers(five, 3), "banner: three");
        T.eq(l("/e.png", "/d.png", "/c.png", "/b.png"), CollectionsActivity.distinctCovers(five, 4), "library tile: four");
        T.eq(l("/a.png", "/b.png", "/c.png"),
                CollectionsActivity.distinctCovers(l("/a.png", "/a.png", "/b.png", "/b.png", "/c.png", "/d.png"), 3),
                "repeats don't use up the places");
    }

    /** The library tile's mosaic: every cover it has, each once (it used to fill 2x2 as a,b,a,b and a,b,c,a). */
    public static void testTheLibraryMosaicDrawsEachCoverOnce() {
        for (int n = 2; n <= 4; n++) {
            List<Integer> drawn = new java.util.ArrayList<>();
            for (int[] col : CollectionsActivity.mosaic(n)) for (int i : col) drawn.add(i);
            java.util.Collections.sort(drawn);
            List<Integer> want = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) want.add(i);
            T.eq(want, drawn, n + " covers: each drawn once");
        }
        T.eq(2, CollectionsActivity.mosaic(4)[0].length, "four: 2x2");
        T.eq(1, CollectionsActivity.mosaic(3)[0].length, "three: one tall on the left");
        T.eq(2, CollectionsActivity.mosaic(3)[1].length, "three: two stacked on the right");
    }
}
