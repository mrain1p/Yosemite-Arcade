package com.yosemite.arcade;

/** Review L24: a download whose body ends before the length the server named is not taken as the file. */
public final class ADownloadCutShortIsNoFile {
    public static void testTheNamedLengthIsChecked() {
        T.yes(RommApi.wholeBody(1000, 1000), "all of it");
        T.no(RommApi.wholeBody(1000, 600), "cut short");
        T.yes(RommApi.wholeBody(-1, 600), "no length named: as it came");
    }
}
