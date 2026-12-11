package com.yosemite.arcade;

/** A friend's invite link is found inside a chat message, a shared text or a paste (InviteLinks); a TV's controller
 *  code and junk are not. */
public class AnInviteLinkIsFoundInAnyText {

    public static void testALinkInsideASentence() {
        T.eq("https://romm.example.com/streaming/?invite=abc123",
                InviteLinks.find("Join me in Mario Kart: https://romm.example.com/streaming/?invite=abc123 see you"), "the link alone");
        T.eq("https://romm.example.com/streaming/?invite=abc123",
                InviteLinks.find("Join me (https://romm.example.com/streaming/?invite=abc123)."), "the sentence's own punctuation is left out");
    }

    public static void testANameBeforeTheHostIsNoInviteAndAHugeRunIsSkipped() {
        T.eq(null, InviteLinks.find("https://friend.example@evil.example/streaming/?invite=abc123"), "name@host shows one host and opens another");
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < 60_000; i++) run.append("http");
        long t0 = System.nanoTime();
        T.eq("https://romm.example.com/streaming/?invite=abc123", InviteLinks.find(run + " https://romm.example.com/streaming/?invite=abc123"), "the link after the run");
        T.yes(ServerInvite.find(run.toString()) == null, "no server invite in the run");
        T.yes((System.nanoTime() - t0) / 1_000_000 < 2000, "quick");
    }

    public static void testAPortAndAnotherSeat() {
        T.eq("http://192.168.0.10:8080/streaming2/?invite=x-y",
                InviteLinks.find("http://192.168.0.10:8080/streaming2/?invite=x-y"), "port and second seat kept");
    }

    public static void testAServerInASubFolder() {
        T.eq("https://romm.example.com/games/streaming/?invite=q",
                InviteLinks.find("https://romm.example.com/games/streaming/?invite=q"), "any station path");
    }

    public static void testThePhonePageBecomesThePlainLink() {
        T.eq("https://romm.example.com/streaming2/?invite=pl%20ay&console=n64",
                InviteLinks.find("Play with us https://romm.example.com/arcade-tv/phone.html?v=0.27.16#i=pl%20ay&w=wt&g=n64&s=/streaming2"),
                "the phone page's invite, seat and console, as a player link");
        T.eq("https://romm.example.com/streaming/?invite=abc",
                InviteLinks.find("https://romm.example.com/assets/romm/resources/arcade-tv/phone.html#i=abc"), "the other place it lives; no seat: the first");
    }

    public static void testThePhonePagesConsoleGoesWithIt() {
        String form = "Play https://romm.example.com/arcade-tv/phone.html?v=1#i=abc&w=wt&g=psx&n=2Xtreme&c=PlayStation&s=%2Fstreaming2";
        T.eq("psx", InviteLinks.console(form), "its console, for the controller face");
        T.eq("psx", InviteLinks.console(InviteLinks.find(form)), "kept by the player link made from it (the field, a paste)");
        T.eq("", InviteLinks.console("https://romm.example.com/streaming/?invite=abc"), "a plain player link names none");
        T.eq("https://romm.example.com/streaming/?invite=abc", InviteLinks.find("https://romm.example.com/arcade-tv/phone.html#i=abc&g=../x"),
                "nothing that isn't a slug goes along");
        T.eq("", InviteLinks.console("no link"), "no link, no console");
    }

    public static void testATvsControllerCodeIsNotAJoin() {
        T.yes(InviteLinks.find("https://romm.example.com/arcade-tv/phone.html?v=1#i=abc&s=/streaming&tv=12345") == null, "phone page with tv=");
        T.yes(InviteLinks.find("https://romm.example.com/streaming/?invite=abc&tv=1234") == null, "player link with tv=");
    }

    public static void testJunkIsNothing() {
        T.yes(InviteLinks.find("no link here") == null, "words");
        T.yes(InviteLinks.find("https://romm.example.com/streaming/") == null, "no invite");
        T.yes(InviteLinks.find("https://romm.example.com/streaming/?invite=") == null, "an empty invite");
        T.yes(InviteLinks.find("ftp://romm.example.com/streaming/?invite=a") == null, "not the web");
        T.yes(InviteLinks.find(null) == null, "nothing");
    }

    public static void testTheFirstRealLinkWins() {
        T.eq("https://romm.example.com/streaming/?invite=b",
                InviteLinks.find("see https://example.com/page then https://romm.example.com/streaming/?invite=b"), "skips a plain web link");
    }
}
