package com.yosemite.arcade;

/**
 * PadLan (this phone as one of the TV's own phones on its Wi-Fi): it reads what the TV's page (PhoneHub) says and
 * sends presses the way the phone page's LAN mode does, so the TV needs nothing new for it.
 */
public final class APhoneOnTheTvsWifiSpeaksThePhonePagesWords {

    public static void testThePlayerNumberIsTheOneTheGameShows() {
        LanWords.Heard m = LanWords.Heard.read("slot,2");
        T.eq(LanWords.Heard.SLOT, m.kind, "a seat");
        T.eq(2, m.n, "player 2");
        T.eq(0, LanWords.Heard.read("slot,0").n, "no seat");
        T.eq(-1, m.seat, "an older TV names no seat index");
    }

    public static void testTheTvsSeatIndexIsKeptForAReconnect() {
        LanWords.Heard m = LanWords.Heard.read("slot,3,1");
        T.eq(LanWords.Heard.SLOT, m.kind, "a seat");
        T.eq(3, m.n, "player 3, as the game shows it");
        T.eq(1, m.seat, "the TV's seat index");
        T.eq(1, LanWords.helloSeat("Sam," + m.seat), "the TV reads it back from hello");
        T.eq(-1, LanWords.helloSeat("Sam,-1"), "no seat yet");
    }

    public static void testTheTvsOtherWords() {
        T.eq(LanWords.Heard.WAIT, LanWords.Heard.read("wait").kind, "between games");
        T.eq(LanWords.Heard.GAME, LanWords.Heard.read("game").kind, "a game started");
        T.eq(LanWords.Heard.FULL, LanWords.Heard.read("full").kind, "every seat taken");
        T.eq(LanWords.Heard.BYE, LanWords.Heard.read("bye").kind, "the TV let go");
        T.eq(120, LanWords.Heard.read("rumble,120").n, "a buzz this long");
        T.eq(LanWords.Heard.OTHER, LanWords.Heard.read("pong").kind, "anything else is nothing");
        T.eq(LanWords.Heard.OTHER, LanWords.Heard.read(null).kind, "nothing at all");
    }

    public static void testAChatLineKeepsItsCommas() {
        LanWords.Heard m = LanWords.Heard.read("chat,Sam,hi, there, GG");
        T.eq(LanWords.Heard.CHAT, m.kind, "a chat line");
        T.eq("Sam", m.from, "who");
        T.eq("hi, there, GG", m.text, "the whole line");
        T.eq(LanWords.Heard.OTHER, LanWords.Heard.read("chat,nobody").kind, "a line without words is nothing");
    }

    public static void testPressesAreThePhonePagesText() {
        T.eq("b,0,1", LanWords.press(true, 0, 1f), "A down");
        T.eq("b,0,0", LanWords.press(true, 0, 0f), "A up");
        T.eq("a,1,-0.5", LanWords.press(false, 1, -0.5f), "half up on the left stick");
        T.eq("b,16,1", LanWords.press(true, 16, 1f), "Home goes to the TV like any button");
    }

    public static void testTheSocketIsUnderTheSecret() {
        T.eq("/0123456789abcdef01234567/ws", PadLan.wsPath("http://192.168.0.10:8123/0123456789abcdef01234567/"), "the TV's page");
        T.eq("/0123456789abcdef01234567/ws", PadLan.wsPath("http://192.168.0.10:8123/0123456789abcdef01234567"), "without the last slash");
    }
}
