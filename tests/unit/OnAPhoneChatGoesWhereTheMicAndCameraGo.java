package com.yosemite.arcade;

/**
 * GameChat: a line said in a game goes to the party, else to everyone in the game when someone else shares it, else
 * to whoever wrote last. On a phone alone in its game the game's room still takes it (the mic and camera go there), so
 * Chat always has a field; a TV keeps the rule it had.
 */
public final class OnAPhoneChatGoesWhereTheMicAndCameraGo {

    public static void testThePartyComesFirst() {
        T.eq(GameChat.PARTY, GameChat.to(true, true, true, true, true), "the party's game");
        T.eq(GameChat.PARTY, GameChat.to(true, false, false, false, false), "a TV in a party");
    }

    public static void testOthersInTheGameHearTheRoom() {
        T.eq(GameChat.ROOM, GameChat.to(false, true, true, true, true), "a phone, someone wrote too");
        T.eq(GameChat.ROOM, GameChat.to(false, true, true, false, false), "a TV");
    }

    public static void testAloneWithSomeoneWhoWroteAnswersThem() {
        T.eq(GameChat.WRITER, GameChat.to(false, true, false, true, true), "a phone");
        T.eq(GameChat.WRITER, GameChat.to(false, true, false, false, true), "a TV");
    }

    public static void testAPhoneAloneTalksToItsGamesRoom() {
        T.eq(GameChat.ROOM, GameChat.to(false, true, false, true, false), "the room is joined");
    }

    public static void testAloneTheChatSaysNobodyElseIsHereYet() {
        T.eq("everyone in this game", GameChat.roomName(true), "someone else is in it");
        T.eq("everyone in this game: nobody else is here yet", GameChat.roomName(false), "a line alone reaches nobody");
    }

    public static void testATvAloneHasNobodyToWriteTo() {
        T.eq(GameChat.NOBODY, GameChat.to(false, true, false, false, false), "as it always was");
    }

    public static void testBeforeTheRoomIsJoinedThereIsNobody() {
        T.eq(GameChat.NOBODY, GameChat.to(false, false, false, true, false), "a phone, the room not in yet");
    }
}
