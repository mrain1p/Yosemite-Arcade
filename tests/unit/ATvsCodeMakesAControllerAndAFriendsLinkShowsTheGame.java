package com.yosemite.arcade;

/**
 * Join with a link on a phone: a TV's own controller code (it carries the TV's number, or it is the TV's Wi-Fi page)
 * opens the controller screen, with no picture; a friend's link joins with the picture, also in the phone page's
 * form without a TV's number, since a friend far away has no TV of that game in front of them.
 * Review of the controller-only plan (2026-12-06): sending every phone-page link to the controller would have left
 * a far-away friend without the game's picture.
 */
public final class ATvsCodeMakesAControllerAndAFriendsLinkShowsTheGame {

    private static final String PAGE = "https://romm.example.com/arcade-tv/phone.html?v=1#i=abc123&s=/streaming2&g=nes&n=Mario";

    public static void testTheTvsOwnCodeMakesAController() {
        PadLink p = PadLink.controllerCode(PAGE + "&tv=4321");
        T.yes(p != null && p.kind == PadLink.DIRECT, "the code from the TV's screen");
        T.yes(InviteLinks.find(PAGE + "&tv=4321") == null, "and it is no friend's invite");
    }

    public static void testTheTvsWifiPageMakesAController() {
        PadLink p = PadLink.controllerCode("http://192.168.0.10:8123/0123456789abcdef01234567/");
        T.yes(p != null && p.kind == PadLink.LAN, "the TV's local code");
    }

    public static void testAFriendsLinkShowsTheGame() {
        T.yes(PadLink.controllerCode(PAGE) == null, "the phone page's form without a TV's number is a friend's link");
        T.eq("https://romm.example.com/streaming2/?invite=abc123&console=nes", InviteLinks.find(PAGE), "joined with the picture");
        T.yes(PadLink.controllerCode("Join me: https://romm.example.com/streaming/?invite=abc123") == null, "a plain player link");
    }

    public static void testAnythingElseIsNeither() {
        T.yes(PadLink.controllerCode("hello") == null, "words");
        T.yes(PadLink.controllerCode(null) == null, "nothing");
    }
}
