package com.yosemite.arcade;

/**
 * A TV's controller code makes this phone a controller, and gives the address in the code this person's name. A code
 * that came in through the phone page went straight there; a game's link from the same page was already shown with
 * its address first (review 2026-12-26, 15). And an address with a name before '@' reads as one host and opens another.
 */
public class AControllerCodeShowsWhereItLeads {
    public static void testACodeFromThePhonePageIsAskedAbout() {
        T.yes(JoinActivity.asksFirst(true), "sent from a phone on the Wi-Fi");
        T.no(JoinActivity.asksFirst(false), "typed, pasted or scanned on this device by its own user");
        String join = Src.part(Src.read("JoinActivity.java"), "private String join(String raw, final boolean fromPhone)", "String found = InviteLinks.find(raw);");
        T.yes(Src.before(join, "if (!asksFirst(fromPhone)) { main.post(go); return null; }", "askFirst(\"Be a controller at \""), "the controller's way in has the question too");
    }

    public static void testANameBeforeTheAddressIsNoCode() {
        T.eq(null, PadLink.parse("https://romm.example.org@other.example.net/arcade-tv/#i=abc&tv=1234"), "it shows one address and opens another");
    }
}
