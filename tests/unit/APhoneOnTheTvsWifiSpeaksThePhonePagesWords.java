package com.yosemite.arcade;

/**
 * PadLan (this phone as one of the TV's own phones on its Wi-Fi): it reads what the TV's page (PhoneHub) says and
 * sends presses the way the phone page's LAN mode does, so the TV needs nothing new for it.
 */
public final class APhoneOnTheTvsWifiSpeaksThePhonePagesWords {

    public static void testThePlayerNumberIsTheOneTheGameShows() {
        PadLan.Msg m = PadLan.Msg.read("slot,2");
        T.eq(PadLan.Msg.SLOT, m.kind, "a seat");
        T.eq(2, m.n, "player 2");
        T.eq(0, PadLan.Msg.read("slot,0").n, "no seat");
        T.eq(-1, m.seat, "an older TV names no seat index");
    }

    public static void testTheTvsSeatIndexIsKeptForAReconnect() {
        PadLan.Msg m = PadLan.Msg.read("slot,3,1");
        T.eq(PadLan.Msg.SLOT, m.kind, "a seat");
        T.eq(3, m.n, "player 3, as the game shows it");
        T.eq(1, m.seat, "the TV's seat index");
        T.eq(1, PhoneHub.helloSeat("Sam," + m.seat), "the TV reads it back from hello");
        T.eq(-1, PhoneHub.helloSeat("Sam,-1"), "no seat yet");
    }

    public static void testTheTvsOtherWords() {
        T.eq(PadLan.Msg.WAIT, PadLan.Msg.read("wait").kind, "between games");
        T.eq(PadLan.Msg.GAME, PadLan.Msg.read("game").kind, "a game started");
        T.eq(PadLan.Msg.FULL, PadLan.Msg.read("full").kind, "every seat taken");
        T.eq(PadLan.Msg.BYE, PadLan.Msg.read("bye").kind, "the TV let go");
        T.eq(120, PadLan.Msg.read("rumble,120").n, "a buzz this long");
        T.eq(PadLan.Msg.OTHER, PadLan.Msg.read("pong").kind, "anything else is nothing");
        T.eq(PadLan.Msg.OTHER, PadLan.Msg.read(null).kind, "nothing at all");
    }

    public static void testAChatLineKeepsItsCommas() {
        PadLan.Msg m = PadLan.Msg.read("chat,Sam,hi, there, GG");
        T.eq(PadLan.Msg.CHAT, m.kind, "a chat line");
        T.eq("Sam", m.from, "who");
        T.eq("hi, there, GG", m.text, "the whole line");
        T.eq(PadLan.Msg.OTHER, PadLan.Msg.read("chat,nobody").kind, "a line without words is nothing");
    }

    public static void testPressesAreThePhonePagesText() {
        T.eq("b,0,1", PadLan.pressText(true, 0, 1f), "A down");
        T.eq("b,0,0", PadLan.pressText(true, 0, 0f), "A up");
        T.eq("a,1,-0.5", PadLan.pressText(false, 1, -0.5f), "half up on the left stick");
        T.eq("b,16,1", PadLan.pressText(true, 16, 1f), "Home goes to the TV like any button");
    }

    public static void testTheSocketIsUnderTheSecret() {
        T.eq("/0123456789abcdef01234567/ws", PadLan.wsPath("http://192.168.0.10:8123/0123456789abcdef01234567/"), "the TV's page");
        T.eq("/0123456789abcdef01234567/ws", PadLan.wsPath("http://192.168.0.10:8123/0123456789abcdef01234567"), "without the last slash");
    }
}
