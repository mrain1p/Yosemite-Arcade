package com.yosemite.arcade;

/**
 * The number in a TV's own code proves a phone sits by that TV (it works the TV's game menu, and can be given the
 * keyboard and mouse). A seat got three wrong tries, but a new seat got three more, and a guest's device counted
 * none (review 2026-12-26, 10). Now the room counts every different wrong number: phones by the other TVs of a game
 * say a handful, someone trying says many, and past sixteen no further phone is taken as by this TV for that game.
 */
public class ATvsNumberIsNotFoundByTrying {
    public static void testAFullGamesOtherTvsAreNoGuessing() {
        T.no(RoomLink.guessing(0), "nobody said a wrong number");
        T.no(RoomLink.guessing(RoomLink.WRONG_NUMBERS_MAX), "four TVs with their kept numbers fit");
    }

    public static void testManyDifferentWrongNumbersAre() {
        T.yes(RoomLink.guessing(RoomLink.WRONG_NUMBERS_MAX + 1), "one more than any real game says");
    }

    public static void testTheRoomCountsWhateverSeatSaysThem() {
        String marker = Src.part(Src.read("RoomLink.java"), "private void marker(String id, int w, int h, boolean live)", "\n    }\n");
        T.yes(marker.contains("if (live && h != 1 && h != mine && wrongNumbers.size() <= WRONG_NUMBERS_MAX)"), "counted on a host and a guest's device, by number, not by seat");
        T.yes(marker.contains("&& (here.contains(id) || !guessing(wrongNumbers.size()))"), "the phones already taken stay");
    }

    public static void testTheChanceLeftIsSmall() {
        // 1000..16384: 15385 numbers; sixteen tries and three more on the last seat
        T.yes((RoomLink.WRONG_NUMBERS_MAX + 3) / 15385.0 < 0.002, "under two in a thousand a game");
    }
}
