package com.yosemite.arcade;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RoomMedia.giveWay: with every camera tile taken, a friend who isn't by the TV (seen only through these tiles) takes
 * the place of the phone by the TV shown longest; a phone by the TV never pushes anyone out.
 */
public final class PhonesByTheTvNeverCrowdOutFriendsElsewhere {

    private static Map<String, Boolean> shown(Object... idAndLocal) {
        Map<String, Boolean> m = new LinkedHashMap<>();
        for (int i = 0; i < idAndLocal.length; i += 2) m.put((String) idAndLocal[i], (Boolean) idAndLocal[i + 1]);
        return m;
    }

    public static void testRoomLeftNobodyGivesWay() {
        T.eq(null, RoomMedia.giveWay(shown("a", true, "b", true), false, 4), "two of four taken: the newcomer just gets a tile");
    }

    public static void testAFriendElsewhereTakesTheOldestCouchPhonesPlace() {
        Map<String, Boolean> m = shown("far1", false, "couch1", true, "couch2", true, "far2", false);
        T.eq("couch1", RoomMedia.giveWay(m, false, 4), "the phone by the TV shown longest goes");
    }

    public static void testACouchPhonePushesNobodyOut() {
        Map<String, Boolean> m = shown("far1", false, "couch1", true, "couch2", true, "far2", false);
        T.eq(null, RoomMedia.giveWay(m, true, 4), "another phone by the TV waits for a free tile");
    }

    public static void testFriendsElsewhereKeepTheirTiles() {
        Map<String, Boolean> m = shown("far1", false, "far2", false, "far3", false, "far4", false);
        T.eq(null, RoomMedia.giveWay(m, false, 4), "all four are friends elsewhere: the fifth waits");
    }
}
