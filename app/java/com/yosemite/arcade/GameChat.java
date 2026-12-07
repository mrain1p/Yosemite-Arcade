package com.yosemite.arcade;

/**
 * Where a line said in a game goes, on the controller's Chat and in the game menu's Party tab (plain Java): the party,
 * else everyone in this game (the stream room) when someone else shares it, else whoever wrote to you last. On a phone
 * or tablet, with none of those, the game's room still takes it: your mic and camera go there too, so Chat is never
 * the one of the three with no way to say something. A TV keeps the rule it had.
 */
final class GameChat {
    private GameChat() { }

    static final int NOBODY = 0, PARTY = 1, ROOM = 2, WRITER = 3;

    /**
     * partyTalk: the party's chat is this game's; room: the game's room is joined; others: someone else is in it;
     * hand: a phone or tablet; writer: someone wrote to you and you can write back.
     */
    static int to(boolean partyTalk, boolean room, boolean others, boolean hand, boolean writer) {
        if (partyTalk) return PARTY;
        if (room && others) return ROOM;
        if (writer) return WRITER;
        return room && hand ? ROOM : NOBODY;
    }

    /**
     * The game's room as Chat names it. others: someone else is in it. Alone, a line reaches nobody (the room keeps
     * no history for whoever joins later), so the name says so instead of looking sent.
     */
    static String roomName(boolean others) {
        return others ? "everyone in this game" : "everyone in this game: nobody else is here yet";
    }
}
