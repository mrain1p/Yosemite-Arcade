package com.yosemite.arcade;

/**
 * Phone mode, the game screen's own pages upright: where the loading steps and a problem put their parts
 * (Device.launchPlaces). Sideways they are the boards' places; upright one column inside the edges, each cover
 * centred above the words, never overlapping them.
 */
public class ALoadingPageStandsUpright {
    static final int PILL = 0, COVER = 1, COL = 2, P_COVER = 3, P_COL = 4;

    public static void testSidewaysIsTheBoard() {
        float[][] p = Device.launchPlaces(false, 1920);
        T.eq(96f, p[COVER][2], "the cover 96 in");
        T.eq(196f, p[COVER][3], "the cover 196 down");
        T.eq(444f, p[COL][2], "the steps beside the cover");
        T.eq(1400f, p[COL][0], "the steps' column 1400 wide");
        T.eq(404f, p[P_COL][2], "the problem beside its cover");
    }

    public static void testUprightTheCoverIsCentredAboveTheSteps() {
        int w = 864; // a 20:9 phone held upright, in the game screen's design px
        float[][] p = Device.launchPlaces(true, w);
        T.eq(w / 2f, p[COVER][2] + p[COVER][0] / 2, "the cover is centred");
        T.yes(p[COL][3] >= p[COVER][3] + p[COVER][1], "the steps start below the cover");
        T.eq(w / 2f, p[P_COVER][2] + p[P_COVER][0] / 2, "the problem's cover is centred");
        T.yes(p[P_COL][3] >= p[P_COVER][3] + p[P_COVER][1], "the problem starts below its cover");
    }

    public static void testUprightTheWordsStayInsideTheEdges() {
        for (int w : new int[]{700, 864, 1200}) {
            float[][] p = Device.launchPlaces(true, w);
            for (int i : new int[]{COL, P_COL}) {
                T.eq(40f, p[i][2], "40 in from the left at " + w);
                T.eq((float) w - 40, p[i][2] + p[i][0], "40 in from the right at " + w);
            }
            T.eq(40f, p[PILL][2], "the status pill on the same edge at " + w);
        }
    }
}
