package com.yosemite.arcade;

/**
 * PadLink: a code scanned off the TV (or a link pasted) says which game's seat this phone takes as a controller, and
 * only plain values pass: the seat's path, the TV's number, the console's slug, the host's device word.
 * The rules are the phone page's own (phone.html reads the same link after '#').
 */
public final class ATvsCodeTellsThePhoneWhereToSit {

    private static final String PAGE = "https://romm.example.com/arcade-tv/phone.html?v=0.27.0";

    public static void testAFullTvCodeIsReadWhole() {
        PadLink l = PadLink.parse(PAGE + "#i=Zm9v%2Bbar%3D&w=d2F0Y2g&g=snes&n=Super%20Mario%20World&c=Super%20Nintendo"
                + "&s=%2Fstreaming2&d=phone&a=roms%2Fsnes%2Fcover.png&tv=12345");
        T.yes(l != null, "a TV code is a controller code");
        T.eq(PadLink.DIRECT, l.kind, "the phone page's code is a direct seat");
        T.eq("https://romm.example.com", l.origin, "the stream server");
        T.eq("/streaming2", l.station, "the game's own seat");
        T.eq("Zm9v+bar=", l.invite, "the invite, decoded, '+' kept");
        T.eq("snes", l.slug, "the console");
        T.eq("Super Mario World", l.game, "the game's name");
        T.eq("Super Nintendo", l.console, "the console's name");
        T.eq("roms/snes/cover.png", l.cover, "the cover");
        T.eq("12345", l.tv, "the TV's number");
        T.yes(l.byTheTv(), "a code with the TV's number proves the phone is by the TV");
        T.eq("phone", l.dev, "the host's device word");
        T.eq(null, l.lanUrl, "no LAN page");
    }

    public static void testTheOlderPathIsReadToo() {
        PadLink l = PadLink.parse("https://romm.example.com/assets/romm/resources/arcade-tv/phone.html#i=abc&g=nes");
        T.yes(l != null && l.kind == PadLink.DIRECT, "the page in RomM's resources folder");
        T.eq("nes", l.slug, "its console");
    }

    public static void testWithoutASeatItIsTheFirstSeat() {
        PadLink l = PadLink.parse(PAGE + "#i=abc");
        T.eq("/streaming", l.station, "no s=");
        T.eq("", l.slug, "no console: the Default face");
        T.eq(null, l.tv, "no TV number");
        T.no(l.byTheTv(), "not proven by the TV");
        T.eq("", l.dev, "no device word");
    }

    public static void testASeatThatIsNoSeatIsNotTaken() {
        T.eq("/streaming", PadLink.parse(PAGE + "#i=abc&s=%2F..%2Fx").station, "s=/../x");
        T.eq("/streaming", PadLink.parse(PAGE + "#i=abc&s=/streaming/../api").station, "a path after the seat");
        T.eq("/streaming", PadLink.parse(PAGE + "#i=abc&s=streaming2").station, "no leading slash");
    }

    /** The server names its seats (never assume /streaming): until 2026-12-06 any other name fell back to /streaming. */
    public static void testAnySeatPathTheServerNamesIsTaken() {
        T.eq("/stream-gc", PadLink.parse(PAGE + "#i=abc&s=%2Fstream-gc").station, "a seat not called /streaming");
        T.eq("/games/seat_2", PadLink.parse(PAGE + "#i=abc&s=/games/seat_2").station, "a seat in a sub-folder");
        PadLink l = PadLink.parse("https://romm.example.com/stream-gc/?invite=x");
        T.yes(l != null, "a player link on such a seat");
        T.eq(PadLink.INVITE, l.kind, "is a player link");
        T.eq("/stream-gc", l.station, "on that seat");
        T.eq("/streaming", PadLink.parse(PAGE + "#i=abc&s=//evil").station, "s=//evil: never another host");
        T.eq("/streaming", PadLink.parse(PAGE + "#i=abc&s=/a/../b").station, "s=/a/../b");
        T.eq("/streaming", PadLink.parse(PAGE + "#i=abc&s=/.hidden").station, "a segment starting with a dot");
        T.eq(null, PadLink.parse("https://romm.example.com/stream-gc/"), "a seat path without an invite is no code");
    }

    public static void testOnlyAFourOrFiveDigitNumberIsTheTvs() {
        T.eq(null, PadLink.parse(PAGE + "#i=abc&tv=12").tv, "tv=12");
        T.eq(null, PadLink.parse(PAGE + "#i=abc&tv=123456").tv, "six digits");
        T.eq(null, PadLink.parse(PAGE + "#i=abc&tv=12a4").tv, "a letter");
        T.eq("1000", PadLink.parse(PAGE + "#i=abc&tv=1000").tv, "the smallest the TV makes");
    }

    public static void testABadConsoleGivesTheDefaultFace() {
        T.eq("", PadLink.parse(PAGE + "#i=abc&g=..%2Fusers").slug, "a path");
        T.eq("", PadLink.parse(PAGE + "#i=abc&g=a%20b").slug, "a space");
    }

    public static void testACoverOutsideTheResourcesIsDropped() {
        T.eq("", PadLink.parse(PAGE + "#i=abc&a=..%2F..%2Fsecret").cover, "a= with ..");
    }

    public static void testOnlyThreeDeviceWords() {
        T.eq("tablet", PadLink.parse(PAGE + "#i=abc&d=tablet").dev, "tablet");
        T.eq("TV", PadLink.parse(PAGE + "#i=abc&d=TV").dev, "TV");
        T.eq("", PadLink.parse(PAGE + "#i=abc&d=%3Cb%3E").dev, "anything else");
    }

    public static void testACodeWithoutAnInviteIsNoCode() {
        T.eq(null, PadLink.parse(PAGE), "no '#'");
        T.eq(null, PadLink.parse(PAGE + "#g=snes"), "no i=");
        T.eq(null, PadLink.parse(PAGE + "#i="), "an empty i=");
    }

    public static void testThePhonePageOverPlainHttpIsNoCode() {
        T.eq(null, PadLink.parse("http://romm.example.com/arcade-tv/phone.html#i=abc"), "the page's direct mode needs https");
    }

    public static void testAPlayerLinkInASentenceIsRead() {
        PadLink l = PadLink.parse("Join me in Mario as a player: https://romm.example.com/streaming2/?invite=Zm9v%3D%3D and have fun");
        T.yes(l != null, "the link in the sentence");
        T.eq(PadLink.INVITE, l.kind, "a plain player link");
        T.eq("https://romm.example.com", l.origin, "its server");
        T.eq("/streaming2", l.station, "its seat");
        T.eq("Zm9v==", l.invite, "its invite");
        T.eq("", l.slug, "no console in it: the Default face");
        T.no(l.byTheTv(), "a link from far away never proves 'by the TV'");
    }

    public static void testAViewerLinkReadsAsAnInviteTheServerRefusesLater() {
        PadLink l = PadLink.parse("https://romm.example.com/streaming/?invite=d2F0Y2g");
        T.eq(PadLink.INVITE, l.kind, "a viewer link has the same shape");
        T.eq("/streaming", l.station, "seat 1");
    }

    public static void testALinkWithoutTheSlashOrWithAPortIsRead() {
        PadLink l = PadLink.parse("https://romm.example.com:8443/streaming?invite=abc");
        T.eq("https://romm.example.com:8443", l.origin, "the port is kept");
        T.eq("/streaming", l.station, "no trailing slash");
    }

    public static void testAPhonePageCodeGivesBackItsPlayerLink() {
        PadLink l = PadLink.parse(PAGE + "#i=Zm9v%2B&s=%2Fstreaming2");
        T.eq("https://romm.example.com/streaming2/?invite=Zm9v%2B", l.playerLink(), "the same seat with the picture");
    }

    public static void testATvsOwnPageOnItsWifiIsALanCode() {
        PadLink l = PadLink.parse("http://192.168.0.10:47123/0123456789abcdef01234567/");
        T.yes(l != null, "the TV's own page");
        T.eq(PadLink.LAN, l.kind, "a LAN code");
        T.eq("http://192.168.0.10:47123/0123456789abcdef01234567/", l.lanUrl, "the page to ask");
        T.eq(null, l.invite, "no invite");
        T.eq(null, l.playerLink(), "no player link");
        T.yes(PadLink.parse("http://10.1.2.3:5000/0123456789abcdef01234567/") != null, "10/8");
        T.yes(PadLink.parse("http://172.20.0.5:5000/0123456789abcdef01234567/") != null, "172.16/12");
    }

    public static void testALanShapedLinkOnAPublicAddressIsNoCode() {
        T.eq(null, PadLink.parse("http://8.8.8.8:5000/0123456789abcdef01234567/"), "a public address");
        T.eq(null, PadLink.parse("http://172.32.0.5:5000/0123456789abcdef01234567/"), "just outside 172.16/12");
        T.eq(null, PadLink.parse("http://tv.example.com:5000/0123456789abcdef01234567/"), "a name");
        T.eq(null, PadLink.parse("http://192.168.0.10/0123456789abcdef01234567/"), "no port");
        T.eq(null, PadLink.parse("https://192.168.0.10:5000/0123456789abcdef01234567/"), "https");
    }

    public static void testTheSignInPageIsNoLanCode() {
        // the phone sign-in page uses a 32-hex secret (Lan.secret(16)), the controller page 24 (Lan.secret(12))
        T.eq(null, PadLink.parse("http://192.168.0.10:47123/0123456789abcdef0123456789abcdef/"), "32 hex");
    }

    public static void testAnythingElseIsNoCode() {
        T.eq(null, PadLink.parse(null), "nothing");
        T.eq(null, PadLink.parse(""), "empty");
        T.eq(null, PadLink.parse("hello there"), "plain text");
        T.eq(null, PadLink.parse("https://romm.example.com/"), "the server's home");
        // (an invite on any other path is read as a seat there: the server names its seats, and says when it is none)
        T.eq("/login", PadLink.parse("https://romm.example.com/login?invite=abc").station, "an invite on another path: that path");
        T.eq(null, PadLink.parse("ftp://romm.example.com/streaming/?invite=abc"), "not http");
        T.eq(null, PadLink.parse("https://romm.example.com/streaming/?invite="), "an empty invite");
        T.eq(null, PadLink.parse("http://"), "no host");
    }
}
