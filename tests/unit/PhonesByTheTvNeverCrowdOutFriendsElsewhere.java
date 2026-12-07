package com.yosemite.arcade;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RoomMedia.giveWay: with every camera tile taken, a friend who isn't by this TV (seen only through these tiles) takes
 * the place of the phone by this TV shown longest; a phone by this TV never pushes anyone out. "By this TV" is having
 * scanned its own code: on a guest TV a phone by the host's TV is someone seen only here.
 */
public final class PhonesByTheTvNeverCrowdOutFriendsElsewhere {

    // local: by some TV (RoomLink.byTheTv); scanned: by this one (RoomLink.scannedHere)
    private static final RoomMedia.Person COUCH = new RoomMedia.Person("couch", true, true);
    private static final RoomMedia.Person FAR = new RoomMedia.Person("far", false, false);
    private static final RoomMedia.Person HOSTS_COUCH = new RoomMedia.Person("by the host's TV", true, false);

    private static Map<String, RoomMedia.Person> shown(Object... idAndPerson) {
        Map<String, RoomMedia.Person> m = new LinkedHashMap<>();
        for (int i = 0; i < idAndPerson.length; i += 2) m.put((String) idAndPerson[i], (RoomMedia.Person) idAndPerson[i + 1]);
        return m;
    }

    public static void testRoomLeftNobodyGivesWay() {
        T.eq(null, RoomMedia.giveWay(shown("a", COUCH, "b", COUCH), FAR, 4), "two of four taken: the newcomer just gets a tile");
    }

    public static void testAFriendElsewhereTakesTheOldestCouchPhonesPlace() {
        Map<String, RoomMedia.Person> m = shown("far1", FAR, "couch1", COUCH, "couch2", COUCH, "far2", FAR);
        T.eq("couch1", RoomMedia.giveWay(m, FAR, 4), "the phone by the TV shown longest goes");
    }

    public static void testACouchPhonePushesNobodyOut() {
        Map<String, RoomMedia.Person> m = shown("far1", FAR, "couch1", COUCH, "couch2", COUCH, "far2", FAR);
        T.eq(null, RoomMedia.giveWay(m, COUCH, 4), "another phone by the TV waits for a free tile");
    }

    public static void testFriendsElsewhereKeepTheirTiles() {
        Map<String, RoomMedia.Person> m = shown("far1", FAR, "far2", FAR, "far3", FAR, "far4", FAR);
        T.eq(null, RoomMedia.giveWay(m, FAR, 4), "all four are friends elsewhere: the fifth waits");
    }

    public static void testOnAGuestTvTheHostsPhonesAreFriendsElsewhere() {
        // a guest TV: the oldest tile is a phone by the host's TV, then one by this TV
        Map<String, RoomMedia.Person> m = shown("hostPhone", HOSTS_COUCH, "myCouch", COUCH, "far1", FAR, "far2", FAR);
        T.eq("myCouch", RoomMedia.giveWay(m, FAR, 4), "the phone by this TV goes, not the host's, seen only here");
        T.eq("myCouch", RoomMedia.giveWay(m, HOSTS_COUCH, 4), "a phone by the host's TV is a newcomer from elsewhere here");
    }

    public static void testSomeoneGoneFromTheRoomIsNotTakenForACouchPhone() {
        Map<String, RoomMedia.Person> m = shown("gone", null, "far1", FAR, "far2", FAR, "far3", FAR);
        T.eq(null, RoomMedia.giveWay(m, FAR, 4), "nobody by this TV to give way");
    }
}
