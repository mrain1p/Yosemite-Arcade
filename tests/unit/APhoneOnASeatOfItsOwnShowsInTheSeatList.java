package com.yosemite.arcade;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 0.27.58 (2026-12-10, the Fire TV's Party tab with the phone emulator as a controller only): the tab said
 * "Free seat 1" while that phone played player 1. The phone was added from Add player 1 → A phone, which a phone on a
 * seat of its own in the stream room never closed (only a controller or a phone on the TV's Wi-Fi did, onPlayerJoined),
 * and the Party tab under an open panel is never drawn again (StreamActivity.peopleChanged waits for no panel), nor was
 * it once Back closed the panel. Now a seat taken in the room closes a menu that waits for a player (StreamParty.tookSeat,
 * PlayersKit.seatTaken), and Back to the sidebar looks again (PlayMenu.onSide).
 */
public final class APhoneOnASeatOfItsOwnShowsInTheSeatList {

    private static String src(String file) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + file);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    private static Set<Integer> seats(Integer... s) { return new HashSet<>(Arrays.asList(s)); }

    public static void testANewSeatInTheRoomIsATakenSeat() {
        T.yes(StreamParty.tookSeat(seats(), seats(1)), "a phone took player 1");
        T.yes(StreamParty.tookSeat(seats(2), seats(1, 2)), "another one took player 1 beside player 2");
        T.yes(StreamParty.tookSeat(null, seats(3)), "the first word from the room");
    }

    public static void testTheSameSeatsOrFewerAreNot() {
        T.no(StreamParty.tookSeat(seats(1), seats(1)), "every state update: nobody new");
        T.no(StreamParty.tookSeat(seats(1, 2), seats(1)), "someone left");
        T.no(StreamParty.tookSeat(seats(1), null), "no list");
    }

    public static void testTheTabIsLookedAtAgainWhenThePanelGoes() throws Exception {
        String menu = src("PlayMenu.java");
        int back = menu.indexOf("boolean back() {");
        T.yes(back > 0 && menu.indexOf("onSide.run()", back) > back && menu.indexOf("onSide.run()", back) < menu.indexOf("return true;", back),
                "Back that empties the panels runs onSide");
        T.yes(src("StreamActivity.java").contains("m.onSide = this::peopleChanged"), "the stream's menu draws its Party tab again then");
        T.yes(src("StreamParty.java").contains("kit().seatTaken(PlayMenu.Kind.ADD_PLAYER, PlayMenu.Kind.PLAYERS)"),
                "a seat taken in the room closes Add player and Players & invites");
    }
}
