package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * GameData.shots: the game page's Screenshots are RomM's own, then the title screen RomM keeps in its picture folder,
 * then the player's own gallery screenshots, each picture once. Up to 0.27.19 only RomM's own showed. The JSON reading
 * in front of it (which of user_screenshots are gallery ones, ss_metadata before gamelist_metadata) needs org.json
 * and isn't run here.
 */
public final class AGamesScreenshotsAreRommsThenTheTitleScreenThenYours {

    private static List<String> l(String... s) { return Arrays.asList(s); }

    private static List<String> paths(List<GameData.Shot> shots) {
        List<String> out = new ArrayList<>();
        for (GameData.Shot s : shots) out.add(s.path);
        return out;
    }

    private static List<String> tags(List<GameData.Shot> shots) {
        List<String> out = new ArrayList<>();
        for (GameData.Shot s : shots) out.add(s.tag);
        return out;
    }

    public static void testRommsFirstThenTheTitleScreenThenYours() {
        List<GameData.Shot> s = GameData.shots(l("/assets/romm/resources/roms/1/2/screenshots/0.jpg"),
                "roms/1/2/title_screen/title_screen.png", l("/api/screenshots/7/content?timestamp=x"));
        T.eq(l("/assets/romm/resources/roms/1/2/screenshots/0.jpg", "/assets/romm/resources/roms/1/2/title_screen/title_screen.png",
                "/api/screenshots/7/content?timestamp=x"), paths(s), "in that order, the title screen under RomM's picture folder");
        T.eq(Arrays.asList(null, "Title screen", "Yours"), tags(s), "RomM's own carry no tag");
    }

    public static void testATitleScreenAloneStillMakesAGallery() {
        T.eq(l("/assets/romm/resources/roms/1/2/title_screen/title_screen.png"),
                paths(GameData.shots(l(), "roms/1/2/title_screen/title_screen.png", l())), "no screenshots, one title screen");
        T.eq(l("/already/absolute.png"), paths(GameData.shots(l(), "/already/absolute.png", l())), "an absolute path is kept");
    }

    public static void testNothingMeansNoGallery() {
        T.eq(l(), paths(GameData.shots(l(), null, l())), "no section");
        T.eq(l(), paths(GameData.shots(l(null, "", "null"), "null", l("", null))), "empty and \"null\" are not pictures");
    }

    /** A save or state tile with no picture of its own shows the game's: RomM's first, else the title screen, never yours. */
    public static void testASaveWithoutAPictureShowsTheGamesFirstOne() {
        T.eq("/a.jpg", GameData.standIn(GameData.shots(l("/a.jpg", "/b.jpg"), "t.png", l("/api/screenshots/5/content"))), "RomM's first screenshot");
        T.eq("/assets/romm/resources/t.png", GameData.standIn(GameData.shots(l(), "t.png", l("/api/screenshots/5/content"))), "else the title screen");
        T.eq(null, GameData.standIn(GameData.shots(l(), null, l("/api/screenshots/5/content"))), "never one of yours: the cover stands in");
        T.eq(null, GameData.standIn(GameData.shots(l(), null, l())), "nothing at all");
    }

    public static void testAPictureShowsOnce() {
        List<GameData.Shot> s = GameData.shots(l("/a.jpg", "/a.jpg?ts=2", "/assets/romm/resources/t.png"), "t.png",
                l("/api/screenshots/5/content?timestamp=1", "/api/screenshots/5/content?timestamp=2"));
        T.eq(l("/a.jpg", "/assets/romm/resources/t.png", "/api/screenshots/5/content?timestamp=1"), paths(s),
                "the same file (whatever its ?...) once, the first kept");
        T.eq(Arrays.asList(null, null, "Yours"), tags(s), "a title screen RomM already lists keeps RomM's place");
    }
}
