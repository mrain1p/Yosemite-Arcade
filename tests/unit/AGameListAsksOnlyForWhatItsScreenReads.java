package com.yosemite.arcade;

/**
 * RommApi.lean: RomM's list of games adds the A to Z positions and every provider's raw data unless told not to.
 * Measured on the server 2026-12-07: a Home row of 40 games was 507 KB with the providers' data and 157 KB without.
 * Every list goes out without them unless its caller names what it reads; nothing else is touched.
 */
public class AGameListAsksOnlyForWhatItsScreenReads {
    private static final String B = "http://romm.test:7777";

    public static void testAListGoesOutWithoutTheExtras() {
        T.eq(B + "/api/roms?limit=40&group_by_meta_id=true&with_char_index=false&with_provider_metadata=false",
                RommApi.lean(B + "/api/roms?limit=40&group_by_meta_id=true"), "a row");
        T.eq(B + "/api/roms?with_char_index=false&with_provider_metadata=false", RommApi.lean(B + "/api/roms?"), "no query yet");
    }

    public static void testACallerThatNamesOneKeepsIt() {
        String grid = B + "/api/roms?platform_ids=4&order_by=name&with_char_index=true";
        T.eq(grid + "&with_provider_metadata=false", RommApi.lean(grid), "the A to Z grid keeps its letters");
        String row = RommApi.withProviders(B + "/api/roms?limit=30");
        T.eq(B + "/api/roms?limit=30&with_provider_metadata=true&with_char_index=false", RommApi.lean(row),
                "a row that reads LaunchBox's player count keeps the providers' data");
    }

    public static void testNothingButTheListIsTouched() {
        for (String u : new String[]{B + "/api/roms/123", B + "/api/roms/filter-values?platform_ids=4", B + "/api/roms/random?x=1",
                B + "/api/collections?a=1", B + "/api/roms", B + "/api/platforms", "?", ""}) {
            T.eq(u, RommApi.lean(u), u);
        }
        T.eq(null, RommApi.lean(null), "null");
    }

    public static void testAskedTwiceIsTheSame() {
        String once = RommApi.lean(B + "/api/roms?limit=1");
        T.eq(once, RommApi.lean(once), "a request asked again after a refused CSRF check");
    }
}
